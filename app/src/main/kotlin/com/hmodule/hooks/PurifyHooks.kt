package com.hmodule.hooks

import android.app.Activity
import android.app.Application
import android.app.Dialog
import android.content.Context
import android.content.pm.PackageManager
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import com.hmodule.LogUtil
import com.hmodule.controls.AdBlockHosts
import com.hmodule.controls.PermissionPolicy
import com.hmodule.controls.PurifyPolicy
import com.hmodule.controls.PurifyTarget
import com.hmodule.controls.SensitivePermission
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedInterface.Hooker
import io.github.libxposed.api.XposedModule
import java.net.InetAddress

/**
 * 净化层：弹窗 / 权限 / 广告域名 / 推送。
 *
 * Deliberately separate from [Hooks] (view-level 精简) because this layer works
 * on framework and SDK entry points, stays active even when the UI switches are
 * all off (permission + ad-host blocks default on), and must be cheap: every hook
 * here runs on a hot path, so each one is a single set-membership test.
 */
object PurifyHooks {
    private var module: XposedModule? = null

    @Volatile private var enabled: Set<PurifyTarget> = PurifyTarget.defaults
    @Volatile private var masterOn = false
    @Volatile private var allowedSensitive: Set<SensitivePermission> = emptySet()

    /** Dialog text markers per rule, lowercased. Kept short: matching is per-dialog. */
    private val dialogMarkers: Map<PurifyTarget, List<String>> = mapOf(
        PurifyTarget.BLOCK_PRIVACY_DIALOG to listOf(
            "个人信息保护", "隐私政策", "用户协议", "服务协议", "隐私协议", "权限说明",
        ),
        PurifyTarget.BLOCK_UPDATE_DIALOG to listOf(
            "立即更新", "发现新版本", "版本更新", "强制升级", "去评分", "给个好评", "喜欢就打个分",
        ),
        PurifyTarget.BLOCK_TEENAGER_DIALOG to listOf(
            "青少年模式", "未成年人模式", "防沉迷", "实名认证",
        ),
        PurifyTarget.BLOCK_LOGIN_DIALOG to listOf(
            "登录后", "请先登录", "绑定手机", "一键登录", "同意并登录",
        ),
        PurifyTarget.BLOCK_REWARD_DIALOG to listOf(
            "看广告得", "领取金币", "签到领", "开宝箱", "提现", "任务中心", "去赚钱",
        ),
        PurifyTarget.BLOCK_RATE_DIALOG to listOf(
            "五星好评", "应用评分", "去评价",
        ),
        PurifyTarget.BLOCK_PERMISSION_DIALOGS to listOf(
            "允许访问", "获取你的", "读取联系人", "读取手机", "通知权限", "位置信息",
        ),
    )

    fun configure(master: Boolean, targets: Set<PurifyTarget>, allowedPermissions: Set<SensitivePermission> = emptySet()) {
        masterOn = master
        enabled = targets
        allowedSensitive = allowedPermissions
    }

    fun isActive(target: PurifyTarget): Boolean = PurifyPolicy.isOn(target, enabled, masterOn)

    /** Entry point from [Hooks.installBusinessHooks]. Never throws: a broken purify
     *  hook must not take the module down. */
    fun install(m: XposedModule, classLoader: ClassLoader) {
        module = m
        val ok = mutableListOf<String>()
        fun attempt(name: String, block: () -> Unit) {
            try { block(); ok += name } catch (e: Throwable) {
                LogUtil.warn("净化 hook 跳过 $name: ${e.javaClass.simpleName}: ${e.message}")
            }
        }

        attempt("permission") { hookPermissionRequests(m, classLoader) }
        attempt("permission-check") { hookPermissionChecks(m, classLoader) }
        attempt("dialog") { hookDialogShow(classLoader) }
        attempt("notification") { hookNotificationPost(classLoader) }
        attempt("dns") { hookDns(classLoader) }
        attempt("splash") { hookSplashSkip(classLoader) }
        attempt("mine-entries") { hookMineEntries(m, classLoader) }
        attempt("mine-entries-data") { hookMineEntriesData(m, classLoader) }

        LogUtil.info("净化层就绪: ${ok.joinToString("/")} | 默认开启=${PurifyTarget.defaults.size}")
    }

    // ---------------------------------------------------------------- 权限

    /**
     * Two entry points matter: the activity API and the runtime helper. Denying
     * here prevents the *dialog* from ever being drawn, which is what the user
     * sees as "弹窗".
     */
    private fun hookPermissionRequests(m: XposedModule, cl: ClassLoader) {
        val activityClass = Activity::class.java
        val methods = activityClass.declaredMethods.filter {
            it.name == "requestPermissions" && it.parameterTypes.firstOrNull() == Array<String>::class.java
        }
        for ((i, method) in methods.withIndex()) {
            m.hook(method).setId("purifyPermActivity_$i")
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept(Hooker { chain ->
                    val requested = chain.getArg(0) as? Array<*>
                    val denials = activeDenials()
                    val allowed = PermissionPolicy.filterRequest(
                        requested?.filterIsInstance<String>()?.toTypedArray(), denials)
                    if (allowed.isEmpty() && !requested.isNullOrEmpty()) {
                        LogUtil.incr("purifyPermDenied")
                        // No super call: the host never gets the chance to prompt.
                        return@Hooker null
                    }
                    val args = chain.args.toTypedArray()
                    args[0] = allowed.toTypedArray()
                    chain.proceed(args)
                })
        }
        LogUtil.info("  ✓ Activity.requestPermissions (${methods.size})")

        // Android 6..10 also route through ActivityCompat → shadow, and some SDKs
        // call the framework helper directly.
        try {
            val shadow = Class.forName("androidx.core.app.ActivityCompat", false, cl)
            for ((i, method) in shadow.declaredMethods.filter {
                it.name == "requestPermissions" && it.parameterTypes.size == 3
            }.withIndex()) {
                m.hook(method).setId("purifyPermCompat_$i")
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept(Hooker { chain ->
                        val requested = (chain.getArg(1) as? Array<*>)?.filterIsInstance<String>()?.toTypedArray()
                        val allowed = PermissionPolicy.filterRequest(requested, activeDenials())
                        if (allowed.isEmpty() && !requested.isNullOrEmpty()) return@Hooker null
                        val args = chain.args.toTypedArray(); args[1] = allowed.toTypedArray()
                        chain.proceed(args)
                    })
            }
        } catch (_: Throwable) { /* androidx not bundled in every build */ }
    }

    private fun activeDenials(): Set<SensitivePermission> =
        SensitivePermission.entries.filter { it !in allowedSensitive }
            .toSet()

    /**
     * `checkSelfPermission` is the second half: even when a permission was
     * granted earlier, a purify-on user should see DENIED so the app takes its
     * non-permission code path instead of starting the ad/contact flow.
     */
    private fun hookPermissionChecks(m: XposedModule, cl: ClassLoader) {
        val clazz = Class.forName("android.content.ContextWrapper", false, cl)
        val method = clazz.getDeclaredMethod("checkPermission",
            String::class.java, Int::class.javaPrimitiveType, Int::class.javaPrimitiveType)
        m.hook(method).setId("purifyPermCheck")
            .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
            .intercept(Hooker { chain ->
                val name = chain.getArg(0) as? String
                if (PermissionPolicy.shouldDeny(name, activeDenials()))
                    return@Hooker PackageManager.PERMISSION_DENIED
                chain.proceed()
            })
    }

    // ---------------------------------------------------------------- 弹窗

    /**
     * A dialog is only dropped when its own text matches a rule the user turned
     * on. Text is read from the content view after `show()` so the title/body
     * exist; a miss costs one shallow walk, never a full-tree scan.
     */
    private fun hookDialogShow(cl: ClassLoader) {
        val m = module ?: return
        val dialogClass = Dialog::class.java
        val show = dialogClass.getDeclaredMethod("show")
        m.hook(show).setId("purifyDialogShow")
            .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
            .intercept(Hooker { chain ->
                val dialog = chain.thisObject as? Dialog
                if (dialog == null || !masterOn) return@Hooker chain.proceed()
                val result = chain.proceed()
                try {
                    val snapshot = dialog
                    matchedRule(snapshot)?.let { rule ->
                        LogUtil.incr("purifyDialog_${rule.key}")
                        LogUtil.info("净化弹窗: ${rule.key} ${dialogText(snapshot)?.take(48)}")
                        snapshot.dismiss()
                    }
                    if (isActive(PurifyTarget.PURIFY_SHARE_SHEET)) slimShareSheet(snapshot)
                } catch (_: Throwable) {}
                result
            })
    }

    /**
     * 精简分享面板：只保留“复制链接”和“更多/系统分享”，隐藏第三方渠道。
     * The share sheet is the Douyin share SDK panel; its rows carry the channel
     * name as text. Keep the in-app copy link and the "more" entry, drop the rest.
     */
    private val shareKeepMarkers = listOf("复制链接", "更多", "系统分享", "更多分享")

    private fun slimShareSheet(dialog: Dialog) {
        val text = dialogText(dialog) ?: return
        if (!text.contains("复制链接")) return
        val root = dialog.window?.peekDecorView() ?: return
        fun collectTexts(view: View?, out: MutableList<TextView>) {
            if (view == null || out.size > 64) return
            if (view is TextView && !view.text.isNullOrBlank()) out.add(view)
            if (view is ViewGroup) for (i in 0 until view.childCount) collectTexts(view.getChildAt(i), out)
        }
        val tvs = mutableListOf<TextView>()
        collectTexts(root, tvs)
        for (tv in tvs) {
            val label = tv.text.toString().trim()
            if (label.isEmpty() || shareKeepMarkers.any { label.contains(it) }) continue
            // Third-party channels are the labels we did not whitelist.
            hideMineRow(tv)
        }
        LogUtil.incr("purifyShareSheetSlimmed")
    }

    private fun matchedRule(dialog: Dialog?): PurifyTarget? {
        val text = dialogText(dialog) ?: return null
        val lower = text.lowercase()
        for ((rule, markers) in dialogMarkers) {
            if (!isActive(rule)) continue
            if (markers.any { lower.contains(it) }) return rule
        }
        return null
    }

    /** Title + first two text layers only. Never walks the whole hierarchy. */
    private fun dialogText(dialog: Dialog?): String? {
        val window = dialog?.window ?: return null
        val root = window.peekDecorView() ?: return null
        val parts = StringBuilder()
        fun read(view: View?, depth: Int) {
            if (view == null || depth > 3 || parts.length > 512) return
            if (view is TextView) parts.append(view.text).append(' ')
            if (view is ViewGroup) for (i in 0 until minOf(view.childCount, 6)) read(view.getChildAt(i), depth + 1)
        }
        read(root, 0)
        return parts.toString().ifBlank { null }
    }

    // ---------------------------------------------------------------- 推送

    private fun hookNotificationPost(cl: ClassLoader) {
        val m = module ?: return
        val manager = Class.forName("android.app.NotificationManager", false, cl)
        for ((i, method) in manager.declaredMethods.filter {
            it.name == "notify" && it.parameterTypes.any { t -> t == android.app.Notification::class.java }
        }.withIndex()) {
            m.hook(method).setId("purifyNotify_$i")
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept(Hooker { chain ->
                    if (isActive(PurifyTarget.BLOCK_NOTIFICATION_PUSH)) {
                        val ctx = chain.thisObject as? Context
                        // The module's own control notification must survive.
                        val pkg = try { ctx?.packageName } catch (_: Throwable) { null }
                        if (pkg == null || pkg != "com.hmodule") {
                            LogUtil.incr("purifyNotifyBlocked")
                            return@Hooker null
                        }
                    }
                    chain.proceed()
                })
        }
    }

    // ---------------------------------------------------------------- 广告域名

    /**
     * The Shadowrocket module relies on DNS REJECT + an HTTPS-decrypt rewrite.
     * Inside the process the equivalent is to make the lookup return nothing:
     * the ad SDK's connection attempt fails immediately instead of retrying over
     * the radio, which is also the biggest power win here.
     */
    private fun hookDns(cl: ClassLoader) {
        val m = module ?: return
        val inet = InetAddress::class.java
        val lookupAll = inet.getDeclaredMethod("getAllByName", String::class.java)
        m.hook(lookupAll).setId("purifyDnsAll")
            .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
            .intercept(Hooker { chain ->
                val host = chain.getArg(0) as? String
                if (PurifyPolicy.shouldBlockHost(host, enabled, masterOn)) {
                    LogUtil.incr("purifyDnsBlocked")
                    return@Hooker emptyArray<InetAddress>()
                }
                chain.proceed()
            })
        // Android 16 (API 36) removed the two-arg getByName(String, InetAddress).
        // The single-arg getAllByName above already covers the resolver path, so
        // this secondary hook is best-effort and must never fail the whole install.
        try {
            val lookupOne = inet.getDeclaredMethod("getByName", String::class.java, InetAddress::class.java)
            m.hook(lookupOne).setId("purifyDnsOne")
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept(Hooker { chain ->
                    val host = chain.getArg(0) as? String
                    if (PurifyPolicy.shouldBlockHost(host, enabled, masterOn))
                        return@Hooker null
                    chain.proceed()
                })
        } catch (_: NoSuchMethodException) {
            LogUtil.info("  DNS getByName(String,InetAddress) 不存在，仅用 getAllByName（主路径）")
        }
        LogUtil.info("  ✓ DNS 广告域名拦截 (${AdBlockHosts.exact.size} 精确 + ${AdBlockHosts.suffixes.size} 后缀)")
    }

    // ---------------------------------------------------------------- 开屏

    /**
     * Splash ads are a timed overlay window; dropping them is the difference
     * between "打开即看" and a 5s wait. Hook the ad-splash activity finish timer
     * rather than the launcher activity, so normal startup timing is untouched.
     */
    private fun hookSplashSkip(cl: ClassLoader) {
        val m = module ?: return
        val candidates = listOf(
            "com.dragon.read.pages.splash.SplashActivity",
            "com.dragon.read.pages.launch.SplashActivity",
            "com.bytedance.sdk.openadsdk.stub.activity.Stub_Standard_Portrait_Activity",
        )
        var hooked = 0
        for (name in candidates) {
            try {
                val c = Class.forName(name, false, cl)
                val onResume = c.getDeclaredMethod("onResume")
                m.hook(onResume).setId("purifySplash_$hooked")
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept(Hooker { chain ->
                        val result = chain.proceed()
                        if (isActive(PurifyTarget.BLOCK_SPLASH_AD)) {
                            val activity = chain.thisObject as? Activity
                            activity?.findViewById<View>(android.R.id.content)?.let { content ->
                                if (looksLikeAdOverlay(content)) {
                                    LogUtil.incr("purifySplashSkipped")
                                    activity.finish()
                                }
                            }
                        }
                        result
                    })
                hooked++
            } catch (_: Throwable) {}
        }
        if (hooked > 0) LogUtil.info("  ✓ 开屏广告入口 ($hooked)")
    }

    private fun looksLikeAdOverlay(root: View): Boolean {
        var markers = 0
        fun walk(view: View?, depth: Int) {
            if (view == null || depth > 4) return
            if (view is TextView) {
                val t = view.text?.toString()?.lowercase().orEmpty()
                if (t.contains("跳过") || t.contains("广告") || t.contains("skip")) markers++
            }
            if (view is ViewGroup) for (i in 0 until minOf(view.childCount, 8)) walk(view.getChildAt(i), depth + 1)
        }
        walk(root, 0)
        return markers > 0
    }

    // ------------------------------------------------------- "我的"页卡片

    /**
     * The mine page renders 预约 / 游戏中心 / 周末追剧社 as ordinary list rows with
     * no stable id, so they can only be recognised by their text. Hiding runs on
     * the page's own layout pass instead of a global timer: a hit is collapsed in
     * the same frame it is attached, so the row never flickers into view.
     */
    /**
     * Text-driven purification targets: every entry is recognised by its label,
     * because the mine/settings/share rows have no stable id. Matched rows are
     * collapsed the moment their label is bound.
     */
    private val textPurifyRules: Map<PurifyTarget, List<String>> = mapOf(
        PurifyTarget.PURIFY_MINE_ENTRIES to listOf("预约", "已预约", "游戏", "游戏中心", "周末追剧社", "追剧社", "新剧预约"),
        PurifyTarget.PURIFY_SETTINGS_ENTRIES to listOf(
            "广告偏好", "个性化广告", "个性化推荐", "兴趣标签", "第三方合作", "关于广告"),
        PurifyTarget.PURIFY_UPDATE_ENTRY to listOf("检查更新", "检查新版本", "版本更新"),
    )

    /** Host resource id of mine_page_auto_pager_container; 0 until resolved. */
    @Volatile private var autoPagerBannerId: Int = 0

    private fun hookMineEntries(m: XposedModule, cl: ClassLoader) {
        // 周末追剧社/运营活动轮播 banner：我的页头部 mine_page_auto_pager_container
        // （AutoViewPager 运营位）。它是纯图片轮播，没有 TextView，文本规则命中不了，
        // 所以在 TextView.setText 时顺带按 view id 定位隐藏。
        // 运行在宿主 classLoader，用资源名反射查 id，避免编译期硬编码。
        runCatching {
            val resId = try {
                // 编译期不能用隐藏 API：ActivityThread/AppGlobals 都不走。
                // 用 View 的 resources 反射调 getIdentifier（运行时才有宿主 Resources）。
                // 但 hook 安装时还没有 View，所以延迟到首个 setText 时机解析。
                Class.forName("com.dragon.read.R\$id", false, cl)
                    .getDeclaredField("mine_page_auto_pager_container").getInt(null)
            } catch (_: Throwable) { -1 }
            if (resId > 0) {
                // 记住目标 id，文本 hook 触发时（我的页必然渲染文本）顺带检查并隐藏
                autoPagerBannerId = resId
                LogUtil.info("  ✓ 运营 banner 定位：mine_page_auto_pager_container id=$resId")
            } else {
                // -1 = R$id 未命中，改用运行时 getIdentifier（首个 setText 时解析）
                autoPagerBannerId = resId
                LogUtil.info("  运营 banner：R\$id 未命中，等待运行时 getIdentifier")
            }
        }.onFailure { LogUtil.warn("运营 banner 定位失败: $it") }

        // TextView.setText is where the label becomes knowable. Hooking
        // onAttachedToWindow was wrong: the view is attached before the adapter
        // binds text, so every check saw an empty string and nothing ever hid.
        val tvClass = Class.forName("android.widget.TextView", false, cl)
        for ((i, method) in tvClass.declaredMethods.filter {
            it.name == "setText" && it.parameterCount == 1 && it.parameterTypes[0] == CharSequence::class.java
        }.withIndex()) {
            m.hook(method).setId("purifyText_$i")
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept(Hooker { chain ->
                    val result = chain.proceed()
                    try {
                        val view = chain.thisObject as? View
                        if (view is android.widget.TextView) {
                            val text = view.text?.toString()?.trim().orEmpty()
                            if (text.isNotEmpty()) {
                                for ((target, keywords) in textPurifyRules) {
                                    if (isActive(target) && keywords.any { text == it || text.startsWith(it) }) {
                                        hideMineRow(view)
                                        break
                                    }
                                }
                                // 运营轮播 banner：命中任意净化时机顺带隐藏一次
                                var bannerId = autoPagerBannerId
                                if (bannerId < 0) {
                                    // 运行时用宿主 resources 解析（-1 哨兵只解析一次）
                                    bannerId = try {
                                        val id = view.resources.getIdentifier(
                                            "mine_page_auto_pager_container", "id", view.context.packageName)
                                        autoPagerBannerId = if (id != 0) id else 0
                                        if (id != 0) LogUtil.info("  ✓ 运营 banner 运行时定位 id=$id")
                                        id
                                    } catch (_: Throwable) { autoPagerBannerId = 0; 0 }
                                }
                                if (bannerId > 0) {
                                    val root = view.rootView
                                    val banner = root.findViewById<View>(bannerId)
                                    if (banner != null && banner.visibility != View.GONE) {
                                        banner.visibility = View.GONE
                                        LogUtil.incr("purifyBannerHidden")
                                    }
                                }
                            }
                        }
                    } catch (_: Throwable) {}
                    result
                })
        }
        LogUtil.info("  ✓ 文本净化（我的页/设置项/更新入口）")
    }

    /**
     * Collapse the whole row, not just the label: walk up a few levels to the
     * container that also holds the icon and the arrow, then drop it from layout.
     */
    private fun hideMineRow(label: View) {
        var node: View? = label
        var best: View = label
        var depth = 0
        while (node != null && depth < 4) {
            val parent = node.parent as? View ?: break
            // A row is wide; stop as soon as the container spans the page.
            if (parent.width > 0 && parent.width >= label.rootView.width * 8 / 10) { best = parent; break }
            best = parent
            node = parent
            depth++
        }
        try {
            if (best.visibility != View.GONE) {
                best.visibility = View.GONE
                (best.layoutParams as? android.view.ViewGroup.LayoutParams)?.let {
                    it.height = 0
                    best.layoutParams = it
                }
                LogUtil.incr("purifyMineRowHidden")
            }
        } catch (_: Throwable) {}
    }

    // --------------------------------------------------- "我的"页入口（数据层）

    /**
     * 红果 7.4.x 的“我的”页用 Compose 渲染，没有 TextView，所以文本匹配
     * 永远命中不了。真正的入口开关在数据层 `NsMineImpl` 上：预约/游戏/心愿单
     * 各有返回“是否显示”的 getter，把它们压成空值即可在数据源上隐藏入口。
     * 周末追剧社是服务端动态入口，暂无法静态定位，留待真机 adb 确认。
     */
    private fun hookMineEntriesData(m: XposedModule, cl: ClassLoader) {
        // 周末追剧社 banner：HongguoMineFragmentV2 用 FollowUpdateGoldenLine.a.a()
        // 的返回值决定是否添加“周末追剧社”入口行（依赖 AB 开关
        // follow_update_golden_line + 短视频跟更配置）。压成 false 隐藏。
        runCatching {
            val gold = Class.forName("com.dragon.read.base.ssconfig.template.FollowUpdateGoldenLine\$a", false, cl)
            for ((i, method) in gold.declaredMethods.filter {
                it.name == "a" && it.parameterCount == 0 && it.returnType == Boolean::class.javaPrimitiveType
            }.withIndex()) {
                m.hook(method).setId("purifyWeekendDrama_$i")
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept(Hooker { chain ->
                        if (isActive(PurifyTarget.PURIFY_MINE_ENTRIES)) false else chain.proceed()
                    })
            }
            LogUtil.info("  ✓ 周末追剧社入口（数据层）")
        }.onFailure { LogUtil.warn("周末追剧社 Hook 不可用: $it") }

        val c = Class.forName("com.dragon.read.component.biz.impl.NsMineImpl", false, cl)

        // 预约入口：getMineAppointmentEntrance() 返回非空才显示，压成空串隐藏。
        for ((i, method) in c.declaredMethods.filter { it.name == "getMineAppointmentEntrance" &&
            it.parameterCount == 0 && it.returnType == String::class.java }.withIndex()) {
            m.hook(method).setId("purifyAppointment_$i")
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept(Hooker { chain ->
                    if (isActive(PurifyTarget.PURIFY_MINE_ENTRIES)) "" else chain.proceed()
                })
        }

        // 游戏入口：三个“是否显示游戏入口”的开关，压成 false。
        for (name in listOf("useNewStyleGameEntrance", "mineGameEntryWithSpecial", "showGameEntryInTreble")) {
            for ((i, method) in c.declaredMethods.filter { it.name == name &&
                it.parameterCount == 0 && it.returnType == Boolean::class.javaPrimitiveType }.withIndex()) {
                m.hook(method).setId("purifyGame_${name}_$i")
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept(Hooker { chain ->
                        if (isActive(PurifyTarget.PURIFY_MINE_ENTRIES)) false else chain.proceed()
                    })
            }
        }
        LogUtil.info("  ✓ 我的页入口数据层（预约/游戏）")
    }
}

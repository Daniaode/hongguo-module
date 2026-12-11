package com.hmodule.hooks

import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.hmodule.LogUtil
import com.hmodule.ui.FeatureSettings
import com.hmodule.ui.MiuixUi
import com.hmodule.ui.PurifySettings

/**
 * 宿主内设置面板（免 root 刚需）。
 *
 * 上游做法是模块自身 Activity 与宿主共享同一份 SharedPreferences，靠框架
 * 的跨进程通道。免 root 补丁环境（NPatch/LSPatch）下该通道不一定可用，因此这里
 * 直接在**宿主进程内**渲染同一套设置 UI：
 *
 * - prefs 用 [Hooks.currentPrefs]（宿主内是宿主自己的 SharedPreferences，
 *   与 Hook 读取的是同一份，写入立刻生效，不需要跨进程同步）；
 * - 面板是宿主 Activity 上的 Dialog，不依赖 com.hmodule.MainActivity 能否启动。
 *
 * 保存后调用 [Hooks.reloadPreferencesFromHost] 让 Hook 立即按新配置工作。
 */
internal object HostPanel {
    private var dialog: Dialog? = null

    fun isShowing(): Boolean = dialog?.isShowing == true

    /** 宿主内始终可用：设置 UI 与 Hook 同进程同 prefs。 */
    fun showAvailable(): Boolean = true

    fun show(activity: Activity?) {
        val act = activity ?: return
        if (act.isFinishing) return
        if (isShowing()) { dismiss(); return }
        try {
            dialog = Dialog(act).apply {
                requestWindowFeature(Window.FEATURE_NO_TITLE)
                val root = build(act)
                setContentView(root)
                window?.apply {
                    setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
                    setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                    addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
                    setDimAmount(0.45f)
                    setGravity(Gravity.CENTER)
                }
                setOnDismissListener { dialog = null }
            }
            dialog?.show()
            LogUtil.info("宿主内设置面板已打开（免 root 通道）")
        } catch (e: Throwable) {
            LogUtil.error("宿主内设置面板打开失败", e as? Exception)
            dialog = null
        }
    }

    fun dismiss() {
        runCatching { dialog?.dismiss() }
        dialog = null
    }

    private fun build(act: Activity): View {
        val ui = MiuixUi
        val p = ui.palette(act)
        val prefs = Hooks.currentPrefs() ?: act.getSharedPreferences("guoplus_configuration_cache", Context.MODE_PRIVATE)
        var page = 0
        val shell = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            background = ui.card(act).background
        }
        val tabBar = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(ui.dp(act, 12), ui.dp(act, 12), ui.dp(act, 12), ui.dp(act, 4))
        }
        val body = FrameLayout(act)
        shell.addView(tabBar, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        shell.addView(body, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        fun renderBody() {
            body.removeAllViews()
            val changed = { Hooks.reloadPreferencesFromHost() }
            val content: ScrollView = when (page) {
                0 -> FeatureSettings.content(act, prefs, changed)
                else -> PurifySettings.content(act, prefs, changed)
            }
            body.addView(content, FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }

        fun renderTabs() {
            tabBar.removeAllViews()
            val titles = listOf("功能", "净化")
            titles.forEachIndexed { index, title ->
                tabBar.addView(TextView(act).apply {
                    text = title
                    textSize = 15f
                    gravity = Gravity.CENTER
                    setTextColor(if (index == page) p.accent else p.secondary)
                    isClickable = true
                    setPadding(ui.dp(act, 14), ui.dp(act, 8), ui.dp(act, 14), ui.dp(act, 8))
                    setOnClickListener { page = index; renderTabs(); renderBody() }
                }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            }
            tabBar.addView(TextView(act).apply {
                text = "关闭"
                textSize = 14f
                gravity = Gravity.CENTER
                setTextColor(p.secondary)
                isClickable = true
                setPadding(ui.dp(act, 12), ui.dp(act, 8), ui.dp(act, 12), ui.dp(act, 8))
                setOnClickListener { dismiss() }
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }

        renderTabs()
        renderBody()

        // 限制面板最大高度，避免全屏遮挡
        return shell.apply {
            layoutParams = ViewGroup.LayoutParams(
                (act.resources.displayMetrics.widthPixels * 0.94f).toInt(),
                (act.resources.displayMetrics.heightPixels * 0.9f).toInt(),
            )
        }
    }
}

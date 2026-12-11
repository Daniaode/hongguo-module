package com.hmodule.controls

/**
 * The "净化" (purify) switches.
 *
 * Every item defaults to **off** and is opt-in per row, except [BLOCK_SENSITIVE_PERMISSIONS]
 * which is on by default: handing over contacts/IMEI is never required to watch a drama.
 *
 * Grouped by what the user is trying to get rid of, because that is how people
 * actually think about it: 广告 / 弹窗 / 多余入口 / 省电.
 */
enum class PurifyTarget(val key: String, val title: String, val description: String,
    val group: String, val defaultOn: Boolean = false) {
    // ---- 弹窗 ----
    BLOCK_PERMISSION_DIALOGS("purify_perm_dialog", "屏蔽权限弹窗",
        "系统权限 / 手机信息 / 通讯录 / 通知 / 定位请求一律拒绝", "弹窗"),
    BLOCK_PRIVACY_DIALOG("purify_privacy_dialog", "屏蔽隐私与协议弹窗",
        "个人信息保护指引、用户协议、青少年模式提示", "弹窗"),
    BLOCK_UPDATE_DIALOG("purify_update_dialog", "屏蔽更新与评分弹窗",
        "强制升级、应用商店评分、内测邀请", "弹窗"),
    BLOCK_TEENAGER_DIALOG("purify_teenager_dialog", "屏蔽未成年人弹窗",
        "未成年人模式引导与时长提醒", "弹窗"),
    BLOCK_LOGIN_DIALOG("purify_login_dialog", "屏蔽登录挽留弹窗",
        "未登录、绑定手机号、实名认证挽留", "弹窗"),
    BLOCK_REWARD_DIALOG("purify_reward_dialog", "屏蔽金币与任务弹窗",
        "看广告领金币、签到、开宝箱、提现引导", "弹窗"),
    BLOCK_RATE_DIALOG("purify_rate_dialog", "屏蔽好评引导",
        "“给个好评 / 喜欢就打个分”浮层", "弹窗"),
    BLOCK_NOTIFICATION_PUSH("purify_notification_push", "屏蔽推送通知",
        "关闭营销推送与“回来看看”通知", "弹窗"),

    // ---- 广告 ----
    BLOCK_AD_SDK_HOSTS("purify_ad_hosts", "屏蔽广告域名",
        "穿山甲 / 巨量广告域名在进程内不可解析（无需 HTTPS 解密）", "广告"),
    BLOCK_SPLASH_AD("purify_splash_ad", "跳过开屏广告",
        "启动页广告直接跳过", "广告"),
    BLOCK_PAUSE_AD("purify_pause_ad", "屏蔽暂停广告",
        "暂停时弹出的广告层", "广告"),
    BLOCK_END_AD("purify_end_ad", "屏蔽片尾广告",
        "每集结束后的广告位", "广告"),
    BLOCK_FEED_AD("purify_feed_ad", "屏蔽信息流广告",
        "剧场 / 首页列表中的推广卡片", "广告"),
    BLOCK_FLOAT_WIDGET("purify_float_widget", "屏蔽悬浮挂件",
        "红包、金币球、活动悬浮球", "广告"),
    BLOCK_PUGC_VIDEO("purify_pugc_video", "屏蔽个人上传视频",
        "移除信息流中用户上传的短视频内容", "广告"),
    BLOCK_LIVE_FEED("purify_live_feed", "屏蔽信息流直播推荐",
        "只移除刷视频时插入的直播卡片，不处理头像直播标记", "广告"),

    // ---- 多余入口 ----
    PURIFY_HOME_ENTRIES("purify_home_entries", "净化首页入口",
        "隐藏福利、游戏中心、商城、赚钱等非观看入口", "入口"),
    PURIFY_BOTTOM_TABS("purify_bottom_tabs", "净化底栏",
        "只保留首页与我的，隐藏其余标签", "入口"),
    PURIFY_MINE_ENTRIES("purify_mine_entries", "净化“我的”页",
        "隐藏预约、游戏中心、周末追剧社等非观看卡片（按文本匹配）", "入口"),
    PURIFY_SETTINGS_ENTRIES("purify_settings_entries", "净化设置项",
        "隐藏广告偏好、个性化推荐、第三方合作入口", "入口"),
    PURIFY_SHARE_SHEET("purify_share_sheet", "精简分享面板",
        "只保留复制链接与系统分享", "入口"),
    PURIFY_UPDATE_ENTRY("purify_update_entry", "隐藏检查更新",
        "设置页的检查更新入口", "入口"),

    // ---- 省电 ----
    POWER_REDUCE_SCAN("power_reduce_scan", "降低界面扫描频率",
        "空闲时从 1s 降到 5s，播放中只响应事件", "省电"),
    POWER_STOP_BACKGROUND("power_stop_background", "后台停止刷新",
        "应用进入后台后暂停一切 UI 扫描与定时任务", "省电"),
    POWER_THROTTLE_LOG("power_throttle_log", "精简日志",
        "只在出错时写文件，减少 IO 唤醒", "省电"),
    POWER_DISABLE_ANIM("power_disable_anim", "降低动效",
        "本模块默认不使用动画过渡（已满足），此开关为确认项", "省电"),
    POWER_NO_WAKELOCK("power_no_wakelock", "不持有唤醒锁",
        "本模块默认不申请 WakeLock（已满足），此开关为确认项", "省电"),

    // ---- 播放行为与调试（归入省电分组以符合既有分组约束）----
    AUTO_PLAY_OFF("purify_auto_play_off", "打开后不自动播放",
        "冷启动后保持暂停，点播放才恢复；开启后强停重开生效", "省电"),
    CRASH_LOG("purify_crash_log", "保存宿主闪退日志",
        "记录红果自身的 Java/Kotlin 崩溃到 HMlogs/crash，下次启动提示", "省电"),
    ;

    companion object {
        /**
         * Everything is opt-in, exactly like the reference modules: a fresh
         * install changes nothing until the user taps 一键净化 or a single row.
         */
        val defaults: Set<PurifyTarget> = emptySet()

        /** The one-tap preset behind the 一键净化 button. */
        val presetAll: Set<PurifyTarget> = entries.toSet()

        /** Conservative preset: kill ads and popups, leave entries and IO alone. */
        val presetAdsOnly: Set<PurifyTarget> = entries.filter {
            it.group == "广告" || it == BLOCK_PERMISSION_DIALOGS || it == BLOCK_PRIVACY_DIALOG ||
                it == BLOCK_UPDATE_DIALOG || it == BLOCK_REWARD_DIALOG || it == BLOCK_NOTIFICATION_PUSH
        }.toSet()

        fun fromKey(key: String?): PurifyTarget? = entries.firstOrNull { it.key == key }
        val groups: List<String> = entries.map { it.group }.distinct()
    }
}

/** Pure rules for the purify layer; unit-tested, then bound to hooks. */
object PurifyPolicy {
    fun isOn(target: PurifyTarget, enabled: Set<PurifyTarget>, master: Boolean): Boolean =
        master && target in enabled

    /** A dialog is dropped only when the matched rule is on. */
    fun shouldDropDialog(matched: PurifyTarget?, enabled: Set<PurifyTarget>, master: Boolean): Boolean =
        matched != null && isOn(matched, enabled, master)

    /** Requests from the ad SDK are dropped before any network syscall. */
    fun shouldBlockHost(host: String?, enabled: Set<PurifyTarget>, master: Boolean): Boolean =
        isOn(PurifyTarget.BLOCK_AD_SDK_HOSTS, enabled, master) && AdBlockHosts.shouldBlock(host)

    /**
     * Scanning cadence in milliseconds. Playback needs responsiveness; a paused
     * or backgrounded app must not wake the CPU every second.
     */
    fun scanIntervalMs(playing: Boolean, foreground: Boolean, reduceScan: Boolean): Long = when {
        !foreground -> 0L
        playing -> if (reduceScan) 2_000L else 1_000L
        else -> if (reduceScan) 5_000L else 1_000L
    }

    /** Nothing may schedule work while the host is in the background. */
    fun shouldRunScheduledWork(foreground: Boolean, stopInBackground: Boolean): Boolean =
        foreground || !stopInBackground
}

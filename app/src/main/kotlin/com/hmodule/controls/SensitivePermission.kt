package com.hmodule.controls

/**
 * Sensitive runtime permissions the host asks for on first launch or when a
 * feature is opened. Every one of them is a hard-deny with its own switch so a
 * user can opt in later from inside the module, never from a surprise dialog.
 *
 * Default is **deny everything**: the module's goal is watching short dramas,
 * not handing over contacts, call state, or the notification tray.
 */
enum class SensitivePermission(val key: String, val title: String, val description: String,
    val androidNames: List<String>) {
    PHONE_STATE("perm_phone_state", "读取手机信息",
        "设备标识 / IMEI / 运营商，用于广告归因", listOf(
            "android.permission.READ_PHONE_STATE",
            "android.permission.READ_PHONE_NUMBERS",
            "android.permission.READ_SMS",
            "android.permission.READ_CALL_LOG",
        )),
    CONTACTS("perm_contacts", "读取通讯录",
        "联系人与通话记录，用于“邀请好友”类弹窗", listOf(
            "android.permission.READ_CONTACTS",
            "android.permission.WRITE_CONTACTS",
            "android.permission.GET_ACCOUNTS",
        )),
    NOTIFICATION("perm_notification", "发送通知",
        "营销推送与“回来看看”提醒", listOf(
            "android.permission.POST_NOTIFICATIONS",
        )),
    LOCATION("perm_location", "获取位置",
        "精确 / 粗略定位，用于本地广告", listOf(
            "android.permission.ACCESS_FINE_LOCATION",
            "android.permission.ACCESS_COARSE_LOCATION",
            "android.permission.ACCESS_BACKGROUND_LOCATION",
        )),
    STORAGE("perm_storage", "读写存储",
        "相册与外部存储扫描", listOf(
            "android.permission.READ_EXTERNAL_STORAGE",
            "android.permission.WRITE_EXTERNAL_STORAGE",
            "android.permission.MANAGE_EXTERNAL_STORAGE",
            "android.permission.READ_MEDIA_IMAGES",
            "android.permission.READ_MEDIA_VIDEO",
            "android.permission.READ_MEDIA_AUDIO",
        )),
    CALENDAR("perm_calendar", "读写日历",
        "追剧提醒写入日历", listOf(
            "android.permission.READ_CALENDAR",
            "android.permission.WRITE_CALENDAR",
        )),
    MICROPHONE("perm_microphone", "麦克风",
        "语音搜索与录音", listOf(
            "android.permission.RECORD_AUDIO",
        )),
    CAMERA("perm_camera", "相机",
        "扫一扫 / 拍同款", listOf(
            "android.permission.CAMERA",
        ));

    companion object {
        private val byAndroidName: Map<String, SensitivePermission> =
            entries.flatMap { p -> p.androidNames.map { it to p } }.toMap()

        fun of(androidName: String?): SensitivePermission? =
            androidName?.let { byAndroidName[it] }

        /** Every permission string the module is allowed to gate. */
        val allAndroidNames: Set<String> = byAndroidName.keys
    }
}

/** Pure decision table, unit-tested without Android. */
object PermissionPolicy {
    /**
     * @param denials permissions the user left blocked (default: all)
     * @return true when the request must be answered DENIED without a dialog
     */
    fun shouldDeny(androidName: String?, denials: Set<SensitivePermission>): Boolean {
        val permission = SensitivePermission.of(androidName) ?: return false
        return permission in denials
    }

    /** Filter a batch request down to the permissions that may still prompt. */
    fun filterRequest(permissions: Array<out String>?, denials: Set<SensitivePermission>): List<String> {
        val list = permissions?.toList().orEmpty()
        if (denials.isEmpty()) return list
        return list.filterNot { shouldDeny(it, denials) }
    }

    /** grantResults must line up with the filtered request. */
    fun denyResults(size: Int): IntArray = IntArray(size) { android.content.pm.PackageManager.PERMISSION_DENIED }
}

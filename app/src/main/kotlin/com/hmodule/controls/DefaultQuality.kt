package com.hmodule.controls

enum class DefaultQuality(val key: String, val title: String, val rank: Int) {
    HIGHEST("highest", "最高可用画质（按宿主支持，最高 4K）", 0),
    UHD("2160", "超清 · 2160P / 4K", 4000),
    QHD("1440", "超清 · 1440P / 2K", 2000),
    FHD1080P("1080plus", "超清 · 1080P+", 1081),
    FHD("1080", "超清 · 1080P", 1080),
    HD("720", "高清 · 720P", 720),
    SD("540", "标清 · 540P", 540),
    LOW("480", "流畅 · 480P", 480),
    LOWEST("360", "流畅 · 360P", 360);

    /**
     * Pick a native resolution from what the host reports.
     *
     * HIGHEST must not clamp: the host can offer 4K/2K on some titles, and an
     * earlier `rank in 1..1080` filter silently dropped anything above 1080 so
     * "最高" collapsed onto a mid tier. Only AUTO/unknown (negative rank) is
     * excluded, because it is not a concrete stream.
     */
    fun <T> select(supported: List<T>, rankOf: (T) -> Int): T? {
        val ranked = supported.map { it to rankOf(it) }.filter { it.second > 0 }
        if (ranked.isEmpty()) return null
        if (this == HIGHEST) return ranked.maxByOrNull { it.second }?.first
        return ranked.filter { it.second <= rank }.maxByOrNull { it.second }?.first
            ?: ranked.minByOrNull { it.second }?.first
    }

    companion object {
        const val VALUE_KEY = "guoplus_default_quality"
        const val HIDE_TIP_KEY = "guoplus_hide_quality_tip"
        fun fromKey(key: String?): DefaultQuality = entries.firstOrNull { it.key == key } ?: HIGHEST
    }
}

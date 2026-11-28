package com.hmodule.controls

/**
 * Hosts that only serve ads, tracking, or promotion for 红果短剧.
 *
 * Derived from the Shadowrocket rule set
 * (akiralereal/shadowrocket-toolkit · hongguo-loading-experimental.module)
 * so the module gets the same effect **without** HTTPS decryption: the host
 * process simply cannot resolve these names, so the SDK fails fast instead of
 * burning radio time on retries.
 *
 * Rules that only worked at the DNS layer there (`DOMAIN,...,REJECT`) map 1:1.
 * Rules that needed a MITM URL rewrite are handled by [pathPrefixes].
 */
object AdBlockHosts {
    /** Exact hosts, matched case-insensitively. */
    val exact: Set<String> = linkedSetOf(
        // 穿山甲 / Pangolin ad delivery
        "ads3-normal.zijieapi.com",
        "ads5-normal.zijieapi.com",
        "ads3-normal-lf.zijieapi.com",
        "ads5-normal-lf.zijieapi.com",
        "api-access.pangolin-sdk-toutiao-b.com",
        "api-access.pangolin-sdk-toutiao.com",
        "api-access.pangolin-sdk-toutiao1.com",
        "api-access.pangolin-sdk-toutiao2.com",
        "api-access.pangolin-sdk-toutiao3.com",
        "api-access.pangolin-sdk-toutiao4.com",
        "api-access.pangolin-sdk-toutiao5.com",
        "gromore.pangolin-sdk-toutiao.com",
        "lf3-ad-union-sdk.pglstatp-toutiao.com",
        "lf6-ad-union-sdk.pglstatp-toutiao.com",
        "p3-ad-sign.byteimg.com",
        "p6-ad-sign.byteimg.com",
        "p9-ad-sign.byteimg.com",
    )

    /**
     * Suffix matches for the rotating CDN/telemetry families. Kept explicit
     * instead of a wildcard so a future legitimate domain cannot be swallowed.
     */
    val suffixes: Set<String> = linkedSetOf(
        ".pglstatp-toutiao.com",
        ".pangolin-sdk-toutiao.com",
    )

    /**
     * The numeric/lettered variants of the same families (`…-toutiao2.com`,
     * `…-toutiao-b.com`). Anchored so only the last label may carry the suffix.
     */
    private val familyPatterns: List<Regex> = listOf(
        Regex("""(^|\.)pangolin-sdk-toutiao[a-z0-9-]*\.com$"""),
        Regex("""(^|\.)pglstatp-toutiao[a-z0-9-]*\.com$"""),
    )

    /**
     * Query-path markers that only ever appear on ad requests. Used as a second
     * line of defence when a host rotates faster than the suffix list.
     */
    val pathPrefixes: List<String> = listOf(
        "/api/ad/",
        "/api/adx/",
        "/service/2/ad/",
        "/ad/union/",
        "/gromore/",
        "/api/pangolin/",
    )

    fun normalize(host: String): String = host.trim().lowercase().trimEnd('.')

    /** True when [host] must not be resolved by the host process. */
    fun isBlocked(host: String?): Boolean {
        val h = normalize(host ?: return false)
        if (h.isEmpty()) return false
        if (h in exact) return true
        // Family patterns first: they cover the numbered variants of a suffix
        // family, which a plain string suffix cannot express.
        if (familyPatterns.any { it.containsMatchIn(h) }) return true
        return suffixes.any { h.endsWith(it) }
    }

    /** Second-stage check once a request URL is visible. */
    fun isBlockedUrl(url: String?): Boolean {
        val value = url ?: return false
        val lower = value.lowercase()
        if (pathPrefixes.any { lower.contains(it) }) return true
        val host = runCatching { java.net.URI(value).host }.getOrNull()
        return isBlocked(host)
    }

    /** Domains that must stay resolvable even if a suffix rule is added later. */
    val allowlist: Set<String> = linkedSetOf(
        "api.zijieapi.com",
        "api5-normal-lf.zijieapi.com",
        "mon.zijieapi.com",
        "dig.zijieapi.com",
    )

    fun shouldBlock(host: String?): Boolean {
        val h = normalize(host ?: return false)
        if (h in allowlist) return false
        return isBlocked(h)
    }
}

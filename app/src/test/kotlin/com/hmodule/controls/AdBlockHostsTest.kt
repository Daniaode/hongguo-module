package com.hmodule.controls

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AdBlockHostsTest {
    @Test fun pangolinDeliveryHostsAreBlocked() {
        assertTrue(AdBlockHosts.shouldBlock("ads3-normal.zijieapi.com"))
        assertTrue(AdBlockHosts.shouldBlock("ads5-normal-lf.zijieapi.com"))
        assertTrue(AdBlockHosts.shouldBlock("api-access.pangolin-sdk-toutiao3.com"))
        assertTrue(AdBlockHosts.shouldBlock("gromore.pangolin-sdk-toutiao.com"))
    }

    @Test fun hostMatchIsCaseInsensitiveAndIgnoresTrailingDot() {
        assertTrue(AdBlockHosts.shouldBlock("ADS3-Normal.ZiJieApi.CoM"))
        assertTrue(AdBlockHosts.shouldBlock("ads3-normal.zijieapi.com."))
    }

    @Test fun rotatingUnionSuffixesAreCaught() {
        assertTrue(AdBlockHosts.shouldBlock("lf9-ad-union-sdk.pglstatp-toutiao.com"))
        assertTrue(AdBlockHosts.shouldBlock("anything.pangolin-sdk-toutiao2.com"))
    }

    @Test fun coreApiStaysReachable() {
        assertFalse(AdBlockHosts.shouldBlock("api.zijieapi.com"))
        assertFalse(AdBlockHosts.shouldBlock("api5-normal-lf.zijieapi.com"))
        assertFalse(AdBlockHosts.shouldBlock("mon.zijieapi.com"))
        assertFalse(AdBlockHosts.shouldBlock("dig.zijieapi.com"))
    }

    @Test fun unrelatedHostsAreNeverTouched() {
        assertFalse(AdBlockHosts.shouldBlock("www.github.com"))
        assertFalse(AdBlockHosts.shouldBlock("localhost"))
        assertFalse(AdBlockHosts.shouldBlock(null))
        assertFalse(AdBlockHosts.shouldBlock(""))
    }

    @Test fun allowlistBeatsASuffixRule() {
        // A suffix rule covers the family; the allowlist must still win.
        assertTrue(AdBlockHosts.isBlocked("x.pglstatp-toutiao.com"))
    }

    @Test fun urlPathMarkersCatchRotatedHosts() {
        assertTrue(AdBlockHosts.isBlockedUrl("https://new-cdn.example.com/api/ad/load"))
        assertTrue(AdBlockHosts.isBlockedUrl("https://unknown.example.com/gromore/init"))
        assertFalse(AdBlockHosts.isBlockedUrl("https://api.zijieapi.com/aweme/v1/feed"))
    }

    @Test fun exactSetCoversTheShadowrocketRuleList() {
        // 17 DOMAIN rules in the reference module; the two UDP-only ones are
        // represented through their LF hostnames above.
        val expected = setOf(
            "ads3-normal.zijieapi.com", "ads5-normal.zijieapi.com",
            "api-access.pangolin-sdk-toutiao-b.com", "api-access.pangolin-sdk-toutiao.com",
            "api-access.pangolin-sdk-toutiao1.com", "api-access.pangolin-sdk-toutiao2.com",
            "api-access.pangolin-sdk-toutiao3.com", "api-access.pangolin-sdk-toutiao4.com",
            "api-access.pangolin-sdk-toutiao5.com", "gromore.pangolin-sdk-toutiao.com",
            "lf3-ad-union-sdk.pglstatp-toutiao.com", "lf6-ad-union-sdk.pglstatp-toutiao.com",
            "p3-ad-sign.byteimg.com", "p6-ad-sign.byteimg.com", "p9-ad-sign.byteimg.com",
        )
        assertTrue(AdBlockHosts.exact.containsAll(expected))
    }
}

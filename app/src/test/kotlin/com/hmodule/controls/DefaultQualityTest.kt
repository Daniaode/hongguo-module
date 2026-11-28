package com.hmodule.controls

import org.junit.Assert.*
import org.junit.Test

class DefaultQualityTest {
    @Test fun highestPicksTheTopNativeResolutionIncludingAbove1080() {
        // Regression: an earlier `rank in 1..1080` filter dropped 4K/2K, so a host
        // that offered more than 1080 was silently clamped to a mid tier.
        assertEquals(4000, DefaultQuality.HIGHEST.select(listOf(360, 1080, 1081, 2000, 4000)) { it })
        assertEquals(4000, DefaultQuality.HIGHEST.select(listOf(1081, 2000, 4000)) { it })
        assertEquals(1080, DefaultQuality.HIGHEST.select(listOf(360, 720, 1080)) { it })
    }

    @Test fun fixedTiersNeverExceedTheirOwnRank() {
        assertEquals(720, DefaultQuality.HD.select(listOf(360, 720, 1080)) { it })
        assertEquals(720, DefaultQuality.FHD.select(listOf(360, 720, 1081)) { it })
        assertEquals(1081, DefaultQuality.FHD1080P.select(listOf(360, 1080, 1081)) { it })
        assertEquals(2000, DefaultQuality.QHD.select(listOf(1080, 2000, 4000)) { it })
        assertEquals(4000, DefaultQuality.UHD.select(listOf(2000, 4000)) { it })
    }

    @Test fun noLowerQualityFallsBackToTheLowestAvailable() {
        assertEquals(720, DefaultQuality.LOWEST.select(listOf(1080, 720)) { it })
    }

    @Test fun highestSkipsAutomaticAndUnknownEntries() {
        assertEquals(1080, DefaultQuality.HIGHEST.select(listOf(Int.MIN_VALUE, -9990, 360, 1080)) { it })
        assertNull(DefaultQuality.HIGHEST.select(listOf(Int.MIN_VALUE, -9990)) { it })
        assertNull(DefaultQuality.HD.select(emptyList<Int>()) { it })
    }

    @Test fun eachVideoGetsItsOwnFallbackWithoutLosingThePreferredQuality() {
        val quality = DefaultQuality.FHD
        assertEquals(720, quality.select(listOf(360, 720)) { it })
        assertNull(quality.select(emptyList<Int>()) { it })
        assertEquals(1080, quality.select(listOf(360, 720, 1080)) { it })
    }

    @Test fun oldAndInvalidKeysDefaultToHighestButRealTiersSurvive() {
        assertEquals(DefaultQuality.HIGHEST, DefaultQuality.fromKey(null))
        assertEquals(DefaultQuality.HIGHEST, DefaultQuality.fromKey("unsupported-key"))
        assertEquals(DefaultQuality.HD, DefaultQuality.fromKey("720"))
        // These used to be silently downgraded to 1080; they are distinct tiers now.
        assertEquals(DefaultQuality.UHD, DefaultQuality.fromKey("2160"))
        assertEquals(DefaultQuality.QHD, DefaultQuality.fromKey("1440"))
        assertEquals(DefaultQuality.FHD1080P, DefaultQuality.fromKey("1080plus"))
    }
}

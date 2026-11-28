package com.hmodule.controls

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PurifyPolicyTest {
    private val all = PurifyTarget.entries.toSet()

    @Test fun nothingIsOnWhenMasterIsOff() {
        for (target in PurifyTarget.entries) {
            assertFalse(PurifyPolicy.isOn(target, all, master = false))
        }
    }

    @Test fun everyTargetIsOffOnAFreshInstall() {
        // The reference modules also ship "all off"; only the user turns things on.
        assertTrue(PurifyTarget.defaults.isEmpty())
        for (target in PurifyTarget.entries) {
            assertFalse(PurifyPolicy.isOn(target, PurifyTarget.defaults, master = true))
        }
    }

    @Test fun oneTapPresetTurnsEverythingOn() {
        assertEquals(PurifyTarget.entries.size, PurifyTarget.presetAll.size)
        assertTrue(PurifyPolicy.isOn(PurifyTarget.BLOCK_AD_SDK_HOSTS, PurifyTarget.presetAll, true))
        assertTrue(PurifyPolicy.isOn(PurifyTarget.POWER_REDUCE_SCAN, PurifyTarget.presetAll, true))
    }

    @Test fun adsOnlyPresetTouchesNoEntryOrPowerSwitch() {
        for (target in PurifyTarget.presetAdsOnly) {
            assertTrue("unexpected $target", target.group == "广告" || target.group == "弹窗")
        }
        assertFalse(PurifyTarget.POWER_STOP_BACKGROUND in PurifyTarget.presetAdsOnly)
        assertFalse(PurifyTarget.PURIFY_MINE_ENTRIES in PurifyTarget.presetAdsOnly)
    }

    @Test fun hostsAreOnlyBlockedWhenTheAdRuleIsOn() {
        assertFalse(PurifyPolicy.shouldBlockHost("ads3-normal.zijieapi.com", all, master = false))
        assertFalse(PurifyPolicy.shouldBlockHost("ads3-normal.zijieapi.com", emptySet(), master = true))
        assertTrue(PurifyPolicy.shouldBlockHost("ads3-normal.zijieapi.com", all, master = true))
    }

    @Test fun dialogDropsOnlyForAMatchedEnabledRule() {
        assertFalse(PurifyPolicy.shouldDropDialog(null, all, true))
        assertFalse(PurifyPolicy.shouldDropDialog(PurifyTarget.BLOCK_UPDATE_DIALOG, emptySet(), true))
        assertTrue(PurifyPolicy.shouldDropDialog(PurifyTarget.BLOCK_UPDATE_DIALOG, all, true))
    }

    @Test fun scanStopsCompletelyInBackgroundWhenEnabled() {
        assertEquals(0L, PurifyPolicy.scanIntervalMs(playing = true, foreground = false, reduceScan = true))
        assertFalse(PurifyPolicy.shouldRunScheduledWork(foreground = false, stopInBackground = true))
        assertTrue(PurifyPolicy.shouldRunScheduledWork(foreground = false, stopInBackground = false))
    }

    @Test fun reduceScanSlowsIdleButKeepsPlaybackResponsive() {
        assertEquals(1_000L, PurifyPolicy.scanIntervalMs(playing = true, foreground = true, reduceScan = false))
        assertEquals(2_000L, PurifyPolicy.scanIntervalMs(playing = true, foreground = true, reduceScan = true))
        assertEquals(1_000L, PurifyPolicy.scanIntervalMs(playing = false, foreground = true, reduceScan = false))
        assertEquals(5_000L, PurifyPolicy.scanIntervalMs(playing = false, foreground = true, reduceScan = true))
    }

    @Test fun everyTargetHasAUniquePreferenceKeyAndKnownGroup() {
        val keys = PurifyTarget.entries.map { it.key }
        assertEquals(keys.size, keys.toSet().size)
        for (target in PurifyTarget.entries) {
            assertTrue(target.key.startsWith("purify_") || target.key.startsWith("power_"))
            assertTrue(target.group in setOf("弹窗", "广告", "入口", "省电"))
            assertTrue(target.title.isNotBlank() && target.description.isNotBlank())
        }
    }

    @Test fun lookupByKeyRoundTrips() {
        for (target in PurifyTarget.entries) {
            assertNotNull(PurifyTarget.fromKey(target.key))
            assertEquals(target, PurifyTarget.fromKey(target.key))
        }
        assertEquals(null, PurifyTarget.fromKey("nope"))
    }
}

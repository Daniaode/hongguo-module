package com.hmodule.controls

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenFillPolicyTest {
    @Test fun offNeverTouchesThePlayer() {
        assertFalse(ScreenFillPolicy.isActive(ScreenFill.OFF))
        assertNull(ScreenFillPolicy.displayMode(ScreenFill.OFF))
        assertEquals(1f, ScreenFillPolicy.viewScaleX(ScreenFill.OFF), 0f)
        assertEquals(1f, ScreenFillPolicy.viewScaleY(ScreenFill.OFF), 0f)
    }

    @Test fun fitRequestsTheExplicitFitMode() {
        // FIT is an opinion ("contain"), not "do nothing": the host may default to
        // crop on some pages, so the mode is requested explicitly.
        assertTrue(ScreenFillPolicy.isActive(ScreenFill.FIT))
        assertEquals(ScreenFillPolicy.DISPLAY_ASPECT_FIT, ScreenFillPolicy.displayMode(ScreenFill.FIT))
        assertFalse(ScreenFillPolicy.needsEngineMode(ScreenFill.FIT))
        assertFalse(ScreenFillPolicy.needsViewCrop(ScreenFill.FIT))
    }

    @Test fun fillRequestsTheCropMode() {
        assertEquals(ScreenFillPolicy.DISPLAY_ASPECT_FILL, ScreenFillPolicy.displayMode(ScreenFill.FILL))
        assertTrue(ScreenFillPolicy.needsEngineMode(ScreenFill.FILL))
    }

    @Test fun axisSpecificFillOnlyScalesThatAxis() {
        assertEquals(1.08f, ScreenFillPolicy.viewScaleX(ScreenFill.FILL_CROP_X), 0.001f)
        assertEquals(1f, ScreenFillPolicy.viewScaleY(ScreenFill.FILL_CROP_X), 0f)
        assertEquals(1f, ScreenFillPolicy.viewScaleX(ScreenFill.FILL_CROP_Y), 0f)
        assertEquals(1.08f, ScreenFillPolicy.viewScaleY(ScreenFill.FILL_CROP_Y), 0.001f)
    }

    @Test fun everyEntryHasUniqueKeyAndNonEmptyText() {
        val keys = ScreenFill.entries.map { it.key }
        assertEquals(keys.size, keys.toSet().size)
        for (entry in ScreenFill.entries) {
            assertTrue(entry.title.isNotBlank())
            assertTrue(entry.description.isNotBlank())
        }
    }

    @Test fun lookupRoundTripsAndFallsBackToOff() {
        for (entry in ScreenFill.entries) {
            assertEquals(entry, ScreenFill.fromKey(entry.key))
        }
        assertEquals(ScreenFill.OFF, ScreenFill.fromKey(null))
        assertEquals(ScreenFill.OFF, ScreenFill.fromKey("nonsense"))
    }

    @Test fun preferenceKeyIsStable() {
        // Changing this string silently resets every user's choice.
        assertEquals("guoplus_screen_fill", ScreenFill.PREF_KEY)
        assertNotNull(ScreenFill.fromKey("fill"))
    }
}

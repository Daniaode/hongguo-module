package com.hmodule.controls

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PermissionPolicyTest {
    @Test fun everySensitivePermissionMapsBackFromItsAndroidName() {
        for (permission in SensitivePermission.entries) {
            for (name in permission.androidNames) {
                assertEquals(permission, SensitivePermission.of(name))
            }
        }
    }

    @Test fun unknownPermissionIsNeverBlocked() {
        assertFalse(PermissionPolicy.shouldDeny("android.permission.VIBRATE", SensitivePermission.entries.toSet()))
        assertFalse(PermissionPolicy.shouldDeny(null, SensitivePermission.entries.toSet()))
    }

    @Test fun phoneStateAndContactsAreBlockedByDefaultSet() {
        val all = SensitivePermission.entries.toSet()
        assertTrue(PermissionPolicy.shouldDeny("android.permission.READ_PHONE_STATE", all))
        assertTrue(PermissionPolicy.shouldDeny("android.permission.READ_CONTACTS", all))
        assertTrue(PermissionPolicy.shouldDeny("android.permission.POST_NOTIFICATIONS", all))
    }

    @Test fun emptyDenialsLeaveTheRequestUntouched() {
        val requested = arrayOf("android.permission.CAMERA", "android.permission.RECORD_AUDIO")
        val filtered = PermissionPolicy.filterRequest(requested, emptySet())
        assertEquals(requested.toList(), filtered)
    }

    @Test fun onlyAllowedPermissionsSurviveFiltering() {
        val requested = arrayOf(
            "android.permission.READ_CONTACTS",
            "android.permission.CAMERA",
            "android.permission.RECORD_AUDIO",
        )
        val filtered = PermissionPolicy.filterRequest(requested, setOf(SensitivePermission.CAMERA))
        assertEquals(listOf("android.permission.READ_CONTACTS", "android.permission.RECORD_AUDIO"), filtered)
    }

    @Test fun fullyDeniedRequestsBecomeEmptySoNoDialogAppears() {
        val requested = arrayOf("android.permission.READ_PHONE_STATE", "android.permission.READ_CONTACTS")
        val filtered = PermissionPolicy.filterRequest(requested,
            setOf(SensitivePermission.PHONE_STATE, SensitivePermission.CONTACTS))
        assertTrue(filtered.isEmpty())
    }

    @Test fun denialResultsMatchFilteredLength() {
        val results = PermissionPolicy.denyResults(3)
        assertEquals(3, results.size)
        assertTrue(results.all { it == android.content.pm.PackageManager.PERMISSION_DENIED })
    }

    @Test fun androidNameLookupRejectsUnrelatedString() {
        assertNull(SensitivePermission.of("com.example.NOT_A_PERMISSION"))
    }
}

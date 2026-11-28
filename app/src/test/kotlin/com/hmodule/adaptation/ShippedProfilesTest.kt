package com.hmodule.adaptation

import android.app.Application
import com.hmodule.hooks.TargetNames
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * Guards the shipped adaptation assets: every file listed in index.json must
 * parse under the same strict rules the host process uses, and the repository
 * manifest must describe exactly those files.
 *
 * Runs under Robolectric because the real parser uses org.json.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ShippedProfilesTest {
    private val app: Application get() = RuntimeEnvironment.getApplication()

    private fun asset(name: String): String =
        app.assets.open("adaptation/$name").bufferedReader().use { it.readText() }

    private fun index(): List<String> =
        JSONArray(asset("index.json")).let { array -> (0 until array.length()).map { array.getString(it) } }

    @Test fun indexListsAllFourSupportedHosts() {
        assertEquals(setOf(
            "gp-7.3.2.32-h002.json", "gp-7.3.9.32-h003.json",
            "gp-7.4.7.32-h001.json", "gp-oversea-7.4.3.32-h001.json",
        ), index().toSet())
    }

    @Test fun everyProfileParsesUnderTheHostContract() {
        for (name in index()) {
            val profile = ProfileJson.parse(asset(name))
            assertNotNull("$name 未解析出 Names", profile.names)
            assertTrue("$name revision 非法", profile.revision > 0)
            assertTrue("$name 没有 feature", profile.features.isNotEmpty())
            assertEquals("$name packageName 与目标版本不符",
                if (name.contains("oversea")) TargetNames.OVERSEA_PACKAGE else TargetNames.CN_PACKAGE,
                profile.names.packageName)
        }
    }

    @Test fun profileFileNameMatchesItsTargetVersion() {
        for (name in index()) {
            val version = Regex("gp-(?:oversea-)?(\\d+\\.\\d+\\.\\d+\\.\\d+)-h\\d{3}\\.json")
                .find(name)?.groupValues?.get(1)
            assertNotNull("文件名格式异常: $name", version)
            assertEquals(name, version, ProfileJson.parse(asset(name)).names.versionName)
        }
    }

    /** A version profile must not claim PASS for a feature it mapped nothing into. */
    @Test fun profilesDoNotClaimPassWithoutAnyMapping() {
        for (name in index()) {
            val profile = ProfileJson.parse(asset(name))
            for (feature in profile.features) {
                val mapped = feature.mappings.keys().asSequence().any { key ->
                    when (val value = feature.mappings.get(key)) {
                        is String -> value.isNotEmpty()
                        is JSONArray -> value.length() > 0
                        is JSONObject -> value.length() > 0
                        is Boolean -> value
                        else -> false
                    }
                }
                if (!mapped) {
                    assertTrue("$name/${feature.id} 无任何映射却标为 PASS", feature.outcome != "PASS")
                }
            }
        }
    }

    @Test fun manifestDescribesEveryIndexedFileWithTheRightHash() {
        val manifest = JSONObject(asset("manifest.json"))
        val profiles = manifest.getJSONArray("profiles")
        val indexed = index().toSet()
        assertEquals(indexed.size, profiles.length())
        for (i in 0 until profiles.length()) {
            val entry = profiles.getJSONObject(i)
            val file = entry.getString("file")
            assertTrue("manifest 里有 index 未列出的文件: $file", file in indexed)
            val digest = java.security.MessageDigest.getInstance("SHA-256")
                .digest(asset(file).toByteArray()).joinToString("") { "%02x".format(it) }
            assertEquals(file, entry.getString("sha256"), digest)
            val parsed = ProfileJson.parse(asset(file))
            assertEquals(file, parsed.revision, entry.getInt("revision"))
            assertEquals(file, parsed.versionCode, entry.getLong("versionCode"))
        }
    }
}

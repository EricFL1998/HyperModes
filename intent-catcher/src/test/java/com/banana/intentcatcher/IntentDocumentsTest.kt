package com.banana.intentcatcher

import android.net.Uri
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37], manifest = Config.NONE)
class IntentDocumentsTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun `export preserves selected package and escapes user text`() {
        val actionName = "播放 \"A\" \\ B"
        val json = JSONObject(createExportDocument("测试", "com.example.player", actionName, listOf("vendor.PLAY")))
        val group = json.getJSONArray("intents").getJSONObject(0)
        assertEquals("com.example.player", json.getString("packageName"))
        assertEquals(actionName, group.getString("name"))
        assertEquals("vendor.PLAY", group.getJSONArray("intents").getString(0))
    }

    @Test
    fun `merge deduplicates actions in the same package`() {
        val first = document("first.json", "com.example.player", listOf("PLAY"))
        val second = document("second.json", "com.example.player", listOf("PLAY", "PAUSE"))
        val merged = JSONObject(mergeIntentDocuments(RuntimeEnvironment.getApplication(), listOf(first, second)))
        val actions = merged.getJSONArray("intents").getJSONObject(0).getJSONArray("intents")
        assertEquals(listOf("PLAY", "PAUSE"), List(actions.length(), actions::getString))
    }

    @Test
    fun `merge rejects files for different packages`() {
        val first = document("player.json", "com.example.player", listOf("PLAY"))
        val second = document("other.json", "com.example.other", listOf("PLAY"))
        assertThrows(ConflictingIntentPackagesException::class.java) {
            mergeIntentDocuments(RuntimeEnvironment.getApplication(), listOf(first, second))
        }
    }

    private fun document(name: String, appPackage: String, actions: List<String>): Uri {
        val source = temporaryFolder.newFile(name)
        source.writeText(createExportDocument("Player", appPackage, "Playback", actions))
        return Uri.fromFile(source)
    }
}

package com.banana.hypermodes.hook.modedisplay

import android.content.Context
import android.content.ContextWrapper
import android.content.res.Configuration
import android.provider.Settings
import com.banana.hypermodes.protocol.Protocol
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class ModeDisplayStateReaderTest {

    @Test
    fun `cinema uses the system display locale when module resources use English`() {
        val app = RuntimeEnvironment.getApplication()
        val module = app.createConfigurationContext(Configuration().apply { setLocale(Locale.US) })
        val display = app.createConfigurationContext(Configuration().apply { setLocale(Locale.SIMPLIFIED_CHINESE) })
        val host = object : ContextWrapper(display) {
            override fun createPackageContext(packageName: String, flags: Int): Context =
                if (packageName == Protocol.MODULE_PACKAGE) module else super.createPackageContext(packageName, flags)
        }
        val config = configJson(activeModeId = "cinema", statusIcon = "ic_stat_movie")
            .replace("\"work\"", "\"cinema\"").replace("\"Work\"", "\"Cinema\"")
        Settings.Global.putString(host.contentResolver, ModeDisplayStateReader.CONFIG_KEY, config)

        assertEquals("影院模式", ModeDisplayStateReader.read(host)?.name)
    }

    @Test
    fun `active mode becomes display state and explicit status icon wins`() {
        val state = ModeDisplayStateReader.fromJson(configJson(
            activeModeId = "work",
            statusIcon = "ic_stat_star"
        ))

        assertEquals(ModeDisplayState("Work", "ic_stat_star"), state)
    }

    @Test
    fun `blank status icon falls back to mapped mode icon`() {
        val state = ModeDisplayStateReader.fromJson(configJson(
            activeModeId = "work",
            statusIcon = "   "
        ))

        assertEquals(ModeDisplayState("Work", "ic_stat_work"), state)
    }

    @Test
    fun `missing active mode returns null`() {
        assertNull(ModeDisplayStateReader.fromJson(configJson(
            activeModeId = "missing",
            statusIcon = "ic_stat_work"
        )))
    }

    @Test
    fun `blank and malformed configs return null`() {
        assertNull(ModeDisplayStateReader.fromJson(null))
        assertNull(ModeDisplayStateReader.fromJson("   "))
        assertNull(ModeDisplayStateReader.fromJson("{not-json"))
    }

    @Test
    fun `injected resolver translates built-in mode names`() {
        val state = ModeDisplayStateReader.fromJson(
            configJson(activeModeId = "work", statusIcon = "ic_stat_star")
        ) { mode -> if (mode.id == "work") "工作" else mode.name }

        assertEquals(ModeDisplayState("工作", "ic_stat_star"), state)
    }

    private fun configJson(activeModeId: String, statusIcon: String): String = """
        {
          "activeModeId": "$activeModeId",
          "modes": [
            {
              "id": "work",
              "name": "Work",
              "icon": "💼",
              "statusIcon": "$statusIcon",
              "type": "SCHEDULED",
              "notification": { "dndLevel": "PRIORITY", "allowedApps": [] },
              "display": {},
              "pausedApps": []
            }
          ]
        }
    """.trimIndent()
}

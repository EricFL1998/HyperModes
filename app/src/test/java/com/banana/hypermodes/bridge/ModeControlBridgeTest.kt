package com.banana.hypermodes.bridge

import android.content.Context
import android.provider.Settings
import com.banana.hypermodes.data.DefaultModes
import com.banana.hypermodes.data.ModeConfigTestProvider
import com.banana.hypermodes.data.ModeStore
import com.banana.hypermodes.systemserver.config.ConfigParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class ModeControlBridgeTest {
    private val context: Context = RuntimeEnvironment.getApplication()
    private val provider = ModeConfigTestProvider(context)

    @Before
    fun installProvider() = provider.install()

    @Test
    fun `deactivating a different mode preserves the active mode`() {
        ModeStore.save(context, DefaultModes.get())
        ModeControlBridge.activateMode(context, "bedtime")

        ModeControlBridge.deactivateMode(context, "dnd")

        assertEquals("bedtime", ModeStore.getCurrentActiveModeId(context))
    }

    @Test
    fun `activating an unknown mode keeps the current mode`() {
        ModeStore.save(context, DefaultModes.get())
        ModeControlBridge.activateMode(context, "dnd")

        ModeControlBridge.activateMode(context, "missing")

        assertEquals("dnd", ModeStore.getCurrentActiveModeId(context))
    }

    @Test
    fun `first activation persists the builtin modes together with the active id`() {
        ModeControlBridge.activateMode(context, "dnd")

        val stored = Settings.Global.getString(context.contentResolver, ModeStore.CONFIG_KEY)
        val config = ConfigParser.parseConfig(stored)
        assertEquals("dnd", config.activeModeId)
        assertEquals(ModeStore.BUILT_IN_IDS, config.modes.map { it.id })
    }

    @Test
    fun `deactivating the current mode preserves the last mode`() {
        ModeStore.save(context, DefaultModes.get())
        ModeControlBridge.activateMode(context, "bedtime")
        val active = ConfigParser.parseConfig(Settings.Global.getString(context.contentResolver, ModeStore.CONFIG_KEY))

        ModeControlBridge.deactivateMode(context, "bedtime")

        val stored = Settings.Global.getString(context.contentResolver, ModeStore.CONFIG_KEY)
        val config = ConfigParser.parseConfig(stored)
        assertEquals(null, config.activeModeId)
        assertEquals("bedtime", config.lastModeId)
        assertEquals(active.revision + 1, config.revision)
        assertTrue(active.activeModeChangedAt != null)
        assertTrue(config.activeModeChangedAt != null && config.activeModeChangedAt >= active.activeModeChangedAt!!)
    }

    @Test
    fun `watch commands start and stop an existing mode`() {
        assertTrue(ModeStore.save(context, DefaultModes.get()))
        assertTrue(ModeControlBridge.applyWatchMode(context, "bedtime", true, System.currentTimeMillis()))
        assertEquals("bedtime", ModeStore.getCurrentActiveModeId(context))

        val active = ConfigParser.parseConfig(Settings.Global.getString(context.contentResolver, ModeStore.CONFIG_KEY))
        assertTrue(ModeControlBridge.applyWatchMode(context, "bedtime", false, active.activeModeChangedAt!! + 1))
        assertEquals(null, ModeStore.getCurrentActiveModeId(context))
    }

    @Test
    fun `watch commands reject old timestamps and unknown modes`() {
        assertTrue(ModeStore.save(context, DefaultModes.get()))
        assertTrue(ModeControlBridge.activateMode(context, "bedtime"))
        val now = System.currentTimeMillis()

        assertEquals(false, ModeControlBridge.applyWatchMode(context, "dnd", true, now - 31_000))
        assertEquals(false, ModeControlBridge.applyWatchMode(context, "dnd", true, now + 6_000))
        assertEquals(false, ModeControlBridge.applyWatchMode(context, "missing", true, now))
        assertEquals("bedtime", ModeStore.getCurrentActiveModeId(context))
    }

    @Test
    fun `watch command retries may not overwrite a newer phone activation`() {
        assertTrue(ModeStore.save(context, DefaultModes.get()))
        val issuedAt = System.currentTimeMillis()
        provider.beforeNextCommit = {
            assertTrue(ModeControlBridge.activateMode(context, "dnd"))
        }

        assertEquals(false, ModeControlBridge.applyWatchMode(context, "bedtime", true, issuedAt))
        assertEquals("dnd", ModeStore.getCurrentActiveModeId(context))
    }

    @Test
    fun `deactivating a stale mode preserves a concurrent activation`() {
        assertTrue(ModeStore.save(context, DefaultModes.get()))
        assertTrue(ModeControlBridge.activateMode(context, "bedtime"))
        provider.beforeNextCommit = {
            assertTrue(ModeControlBridge.activateMode(context, "dnd"))
        }

        assertTrue(ModeControlBridge.deactivateMode(context, "bedtime"))

        assertEquals("dnd", ModeStore.getCurrentActiveModeId(context))
    }

    @Test
    fun `settings provider watch_set_mode endpoint toggles cinema mode directly in system_server`() {
        assertTrue(ModeStore.save(context, DefaultModes.get()))
        val now = System.currentTimeMillis()
        val enableReq = android.os.Bundle().apply {
            putBoolean("active", true)
            putLong("issued_at", now)
        }
        val enableRes = com.banana.hypermodes.data.ModeConfigSettings.handleWatchSetMode(context, "cinema", enableReq)
        assertEquals(true, enableRes?.getBoolean("applied"))
        assertEquals("cinema", ModeStore.getCurrentActiveModeId(context))

        val active = ConfigParser.parseConfig(Settings.Global.getString(context.contentResolver, ModeStore.CONFIG_KEY))
        val disableReq = android.os.Bundle().apply {
            putBoolean("active", false)
            putLong("issued_at", active.activeModeChangedAt!! + 1)
        }
        val disableRes = com.banana.hypermodes.data.ModeConfigSettings.handleWatchSetMode(context, "cinema", disableReq)
        assertEquals(true, disableRes?.getBoolean("applied"))
        assertEquals(null, ModeStore.getCurrentActiveModeId(context))
    }
}

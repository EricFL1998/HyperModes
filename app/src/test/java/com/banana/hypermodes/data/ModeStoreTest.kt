package com.banana.hypermodes.data

import android.content.Context
import android.provider.Settings
import com.banana.hypermodes.bridge.ModeControlBridge
import com.banana.hypermodes.systemserver.config.ConfigParser
import com.banana.hypermodes.systemserver.config.FullConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class ModeStoreTest {

    private val context: Context = RuntimeEnvironment.getApplication()
    private val provider = ModeConfigTestProvider(context)

    @Before
    fun installProvider() = provider.install()

    private fun workMode() = Mode(
        id = "custom_work",
        name = "Work",
        icon = "💼",
        description = "",
        settings = ModeSettings()
    )

    private fun storedConfig() = Settings.Global.getString(context.contentResolver, "pixel_routines_full_config")

    @Test
    fun `cinema is a built in mode with a manual start and an inactive default`() {
        val cinema = DefaultModes.get().single { it.id == "cinema" }
        assertTrue("cinema" in ModeStore.BUILT_IN_IDS)
        assertFalse(cinema.enabled)
        assertTrue(cinema.settings.enableDnd)
        assertEquals(DndLevel.NONE, cinema.settings.dndLevel)
        assertEquals(false, cinema.settings.enableAod)
        assertEquals(false, cinema.settings.enableRaiseToWake)
        assertEquals(false, cinema.settings.enableWakeForNotifications)
        assertEquals(null, cinema.settings.schedule)
        assertTrue(cinema.settings.triggerGroups.isEmpty())
    }

    @Test
    fun `upgrading seeds cinema once and keeps the active mode`() {
        val work = workMode().toModeConfig()
        val old = FullConfig(activeModeId = work.id, lastModeId = work.id, modes = listOf(work))
        Settings.Global.putString(context.contentResolver, ModeStore.CONFIG_KEY, ConfigParser.serializeConfig(old))

        assertTrue(ModeStore.initializeCinemaMode(context))
        val migrated = ConfigParser.parseConfig(storedConfig())
        assertEquals(listOf("custom_work", "cinema"), migrated.modes.map { it.id })
        assertEquals(work.id, migrated.activeModeId)
        assertEquals(work.id, migrated.lastModeId)
        assertEquals(work, migrated.modes.first())

        assertTrue(ModeStore.save(context, listOf(workMode())))
        assertTrue(ModeStore.initializeCinemaMode(context))
        val remainingModes = ModeStore.load(context) { DefaultModes.get() }
        assertEquals(listOf("custom_work"), remainingModes.map { it.id })

        val cinema = DefaultModes.get().filter { builtIn -> remainingModes.none { it.id == builtIn.id } }
            .single { it.id == "cinema" }
        assertTrue(ModeStore.save(context, remainingModes + cinema))
        val restored = ConfigParser.parseConfig(storedConfig())
        assertEquals(listOf("custom_work", "cinema"), restored.modes.map { it.id })
        assertEquals(work.id, restored.activeModeId)
    }

    @Test
    fun `save overwrites unparseable stored config instead of aborting`() {
        // A stored config that can no longer be parsed (e.g. written by an
        // incompatible future/old schema) must not silently discard saves.
        Settings.Global.putString(context.contentResolver, "pixel_routines_full_config", "{ broken json")

        ModeStore.save(context, listOf(workMode()))

        val modes = ConfigParser.parseConfig(storedConfig()).modes
        assertEquals(1, modes.size)
        assertEquals("custom_work", modes[0].id)
    }

    @Test
    fun `save preserves active mode and dismissals from valid stored config`() {
        val existing = FullConfig(
            activeModeId = "bedtime",
            lastModeId = "bedtime",
            modes = emptyList(),
            dismissedModes = mapOf("custom_old" to 42L)
        )
        Settings.Global.putString(context.contentResolver, "pixel_routines_full_config", ConfigParser.serializeConfig(existing))

        ModeStore.save(context, listOf(workMode()))

        val parsed = ConfigParser.parseConfig(storedConfig())
        assertEquals("bedtime", parsed.activeModeId)
        assertEquals("bedtime", parsed.lastModeId)
        assertEquals(42L, parsed.dismissedModes["custom_old"])
        assertEquals("custom_work", parsed.modes.single().id)
    }

    @Test
    fun `save and load preserve existing and Miuix mode icon keys`() {
        val existing = workMode()
        val camera = existing.copy(id = "custom_camera", name = "Camera", icon = "miuix:camera")

        ModeStore.save(context, listOf(existing, camera))

        val restored = ModeStore.load(context) { emptyList() }
        assertEquals(listOf(existing.icon, camera.icon), restored.map { it.icon })
        assertEquals("ic_stat_movie", restored.last().statusIcon)
    }

    @Test
    fun `mode edits preserve activation and dismissal written between read and commit`() {
        assertTrue(ModeStore.save(context, listOf(workMode())))
        provider.beforeNextCommit = {
            val latest = ConfigParser.parseConfig(storedConfig())
            Settings.Global.putString(
                context.contentResolver,
                ModeStore.CONFIG_KEY,
                ConfigParser.serializeConfig(latest.copy(
                    activeModeId = "custom_work",
                    lastModeId = "custom_work",
                    dismissedModes = mapOf("bedtime" to 42L)
                ))
            )
        }

        assertTrue(ModeStore.save(context, listOf(workMode().copy(name = "Renamed Work"))))

        val stored = ConfigParser.parseConfig(storedConfig())
        assertEquals("custom_work", stored.activeModeId)
        assertEquals("custom_work", stored.lastModeId)
        assertEquals(mapOf("bedtime" to 42L), stored.dismissedModes)
        assertEquals("Renamed Work", stored.modes.single().name)
    }

    @Test
    fun `save reports a missing commit authority and preserves the stored config`() {
        assertTrue(ModeStore.save(context, listOf(workMode())))
        provider.available = false

        assertFalse(ModeStore.save(context, listOf(workMode().copy(name = "Renamed Work"))))

        assertEquals("Work", ConfigParser.parseConfig(storedConfig()).modes.single().name)
    }

    @Test
    fun `deleting a concurrently activated mode clears its active id`() {
        assertTrue(ModeStore.save(context, listOf(workMode())))
        provider.beforeNextCommit = {
            assertTrue(ModeControlBridge.activateMode(context, "custom_work"))
        }

        assertTrue(ModeStore.save(context, emptyList()))

        val stored = ConfigParser.parseConfig(storedConfig())
        assertEquals(emptyList<Mode>(), ModeStore.load(context) { listOf(workMode()) })
        assertEquals(null, stored.activeModeId)
        assertEquals("custom_work", stored.lastModeId)
    }

    @Test
    fun `migrates existing custom cinema mode with random uuid to fixed cinema id`() {
        val legacyCinema = Mode(
            id = "custom_uuid_cinema_123",
            name = "影院模式",
            icon = "🎬",
            description = "custom cinema",
            settings = ModeSettings(enableDnd = true, dndLevel = DndLevel.NONE)
        ).toModeConfig()
        val existing = FullConfig(
            activeModeId = legacyCinema.id,
            lastModeId = legacyCinema.id,
            modes = listOf(workMode().toModeConfig(), legacyCinema),
            dismissedModes = mapOf(legacyCinema.id to 99L),
            cinemaModeInitialized = true
        )
        Settings.Global.putString(context.contentResolver, ModeStore.CONFIG_KEY, ConfigParser.serializeConfig(existing))

        assertTrue(ModeStore.initializeCinemaMode(context))

        val migrated = ConfigParser.parseConfig(storedConfig())
        assertEquals(listOf("custom_work", "cinema"), migrated.modes.map { it.id })
        assertEquals("cinema", migrated.activeModeId)
        assertEquals("cinema", migrated.lastModeId)
        assertEquals(99L, migrated.dismissedModes["cinema"])
    }

    @Test
    fun `saving a newly created mode named cinema assigns fixed cinema id`() {
        val manualCinema = Mode(
            id = "random-uuid-456",
            name = "影院模式",
            icon = "🎬",
            description = "",
            settings = ModeSettings()
        )
        assertTrue(ModeStore.save(context, listOf(workMode(), manualCinema)))

        val stored = ConfigParser.parseConfig(storedConfig())
        assertEquals(listOf("custom_work", "cinema"), stored.modes.map { it.id })
    }
}

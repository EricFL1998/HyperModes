package com.banana.hypermodes.automation

import android.content.Context
import android.provider.Settings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class AutomationStoreTest {
    private val context: Context = RuntimeEnvironment.getApplication()
    private val automation = SavedAutomation(id = "example", name = "Original", blocks = emptyList())

    @Test
    fun `updates transform the latest stored automation without losing concurrent fields`() {
        assertTrue(AutomationStore.add(context, automation))
        assertFalse(AutomationStore.add(context, automation))
        assertTrue(AutomationStore.update(context, automation.id) { it.copy(name = "Renamed") })
        assertTrue(AutomationStore.update(context, automation.id) { it.copy(enabled = false) })
        assertFalse(AutomationStore.update(context, "missing") { it })

        val updated = AutomationStore.load(context).single()
        assertEquals("Renamed", updated.name)
        assertFalse(updated.enabled)
    }

    @Test
    fun `a failed read prevents mutations from replacing the stored config`() {
        val malformed = "{broken config"
        Settings.Global.putString(context.contentResolver, AutomationStore.CONFIG_KEY, malformed)

        assertFalse(AutomationStore.add(context, automation))
        assertFalse(AutomationStore.delete(context, automation.id))
        assertEquals(malformed, Settings.Global.getString(context.contentResolver, AutomationStore.CONFIG_KEY))
    }
}

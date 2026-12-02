package com.banana.hypermodes.ui

import com.banana.hypermodes.data.Mode
import com.banana.hypermodes.data.ModeSettings
import com.banana.hypermodes.data.ModeTrigger
import com.banana.hypermodes.data.ModeTriggerGroup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class TriggerGroupEditorTest {
    private val wifi = ModeTrigger.Wifi(setOf("Home"))
    private val app = ModeTrigger.App(setOf("com.example.reader"))
    private val battery = ModeTrigger.Battery(25)

    @Test
    fun addsAStandaloneTriggerOnce() {
        val updated = modeWithGroups().withStandaloneTriggers(listOf(app, app))

        assertEquals(listOf(ModeTriggerGroup.Single(app)), updated.settings.triggerGroups)
        assertSame(updated, updated.withStandaloneTriggers(listOf(app)))
    }

    @Test
    fun applyingAnEditedGroupReplacesTheOriginalAfterPickerNavigation() {
        val original = ModeTriggerGroup.Compound(listOf(wifi, battery), name = "Night")
        val otherGroup = ModeTriggerGroup.Single(ModeTrigger.Music)
        val mode = modeWithGroups(otherGroup, original)
        val draft = CompoundTriggerDraft(original = original, groupIndex = 1, triggers = original.triggers)
        val edited = draft.copy(triggers = draft.triggers - battery).adding(listOf(app))

        val updated = edited.applyTo(mode)

        assertEquals(
            listOf(otherGroup, ModeTriggerGroup.Compound(listOf(wifi, app), name = "Night")),
            updated.settings.triggerGroups
        )
    }

    @Test
    fun deletedOrEmptyGroupsAreNotRecreatedWhenAnEditFinishes() {
        val original = ModeTriggerGroup.Compound(listOf(wifi))
        val draft = CompoundTriggerDraft(original = original, groupIndex = 0, triggers = original.triggers)
        val mode = modeWithGroups()

        assertSame(mode, draft.applyTo(mode))
        assertEquals(
            listOf(original),
            draft.copy(triggers = emptyList()).applyTo(modeWithGroups(original)).settings.triggerGroups
        )
    }

    private fun modeWithGroups(vararg groups: ModeTriggerGroup) = Mode(
        id = "test",
        name = "Test",
        icon = "star",
        description = "",
        settings = ModeSettings(triggerGroups = groups.toList())
    )
}

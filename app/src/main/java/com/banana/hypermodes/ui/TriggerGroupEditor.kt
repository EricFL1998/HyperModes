package com.banana.hypermodes.ui

import com.banana.hypermodes.data.Mode
import com.banana.hypermodes.data.ModeTrigger
import com.banana.hypermodes.data.ModeTriggerGroup

internal data class CompoundTriggerDraft(
    val original: ModeTriggerGroup.Compound? = null,
    val groupIndex: Int? = null,
    val triggers: List<ModeTrigger> = emptyList()
) {
    fun adding(selected: List<ModeTrigger>): CompoundTriggerDraft =
        copy(triggers = triggers + selected.distinct().filterNot(triggers::contains))

    fun applyTo(mode: Mode): Mode {
        if (triggers.isEmpty()) return mode
        val groups = mode.settings.triggerGroups
        val replacement = ModeTriggerGroup.Compound(triggers, original?.name)
        val updated = if (groupIndex == null) {
            groups + replacement
        } else {
            if (groups.getOrNull(groupIndex) != original) return mode
            groups.toMutableList().apply { set(groupIndex, replacement) }
        }
        return mode.copy(settings = mode.settings.copy(triggerGroups = updated))
    }
}

internal fun Mode.withStandaloneTriggers(triggers: List<ModeTrigger>): Mode {
    val existing = settings.triggerGroups
    val newGroups = triggers.distinct().map { ModeTriggerGroup.Single(it) }.filterNot(existing::contains)
    return if (newGroups.isEmpty()) this
    else copy(settings = settings.copy(triggerGroups = existing + newGroups))
}

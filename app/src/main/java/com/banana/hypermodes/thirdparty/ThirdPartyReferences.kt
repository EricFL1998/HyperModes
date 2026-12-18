package com.banana.hypermodes.thirdparty

import android.content.Context
import com.banana.hypermodes.automation.AutomationBlock
import com.banana.hypermodes.automation.AutomationStore
import com.banana.hypermodes.automation.BlockParameter
import com.banana.hypermodes.automation.BlockType
import com.banana.hypermodes.data.DefaultModes
import com.banana.hypermodes.data.ModeStore

data class ThirdPartyReference(
    val kind: Kind,
    val name: String
) {
    enum class Kind { MODE, AUTOMATION }
}

object ThirdPartyReferences {
    fun find(context: Context, packageName: String, actionId: String): List<ThirdPartyReference> {
        val refs = mutableListOf<ThirdPartyReference>()
        val modes = runCatching { ModeStore.load(context) { DefaultModes.get() } }.getOrDefault(emptyList())
        for (mode in modes) {
            if (mode.settings.appActions.any { it.packageName == packageName && it.actionId == actionId }) {
                refs += ThirdPartyReference(ThirdPartyReference.Kind.MODE, mode.name)
            }
        }
        val automations = runCatching { AutomationStore.load(context) }.getOrDefault(emptyList())
        for (automation in automations) {
            if (containsAction(automation.blocks, packageName, actionId)) {
                refs += ThirdPartyReference(ThirdPartyReference.Kind.AUTOMATION, automation.name)
            }
        }
        return refs
    }

    private fun containsAction(
        blocks: List<AutomationBlock>,
        packageName: String,
        actionId: String
    ): Boolean = blocks.any { block ->
        if (block.type is BlockType.ThirdPartyAction) {
            val ref = (block.parameters.firstOrNull { it.key == "action" } as? BlockParameter.ActionRefParam)?.action
            if (ref != null && ref.packageName == packageName && ref.actionId == actionId) return@any true
        }
        containsAction(block.children, packageName, actionId) ||
            containsAction(block.elseChildren, packageName, actionId)
    }
}

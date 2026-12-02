package com.banana.hypermodes.controlcenter

import com.banana.hypermodes.data.ModeConfigSettings
import com.banana.hypermodes.data.ModeConfigWriteResult
import com.banana.hypermodes.systemserver.config.ConfigParser
import com.banana.hypermodes.systemserver.config.FullConfig
import com.banana.hypermodes.systemserver.config.ModeConfig

interface FocusCardConfigStore {
    fun read(): String?
    fun compareAndSet(expected: String?, json: String): ModeConfigWriteResult
}

interface ObservableFocusCardConfigStore : FocusCardConfigStore {
    fun observe(onChanged: () -> Unit): AutoCloseable
}

fun interface ModeIndexSelector {
    fun select(size: Int): Int
}

data class FocusCardSnapshot(
    val modes: List<ModeConfig>,
    val displayedMode: ModeConfig?,
    val activeModeId: String?,
    val isActive: Boolean,
    val configValid: Boolean
)

class FocusCardStateRepository(
    private val store: FocusCardConfigStore,
    private val selector: ModeIndexSelector
) {
    fun loadOrInitialize(): FocusCardSnapshot {
        val raw = store.read() ?: return unavailable(configValid = true)
        val config = parseConfig(raw) ?: return unavailable(configValid = false)

        val snapshot = snapshotFrom(config)
        if ((snapshot.activeModeId == null || config.lastModeId == snapshot.activeModeId) &&
            (snapshot.displayedMode != null || config.modes.isEmpty())
        ) {
            return snapshot
        }

        val committed = update { latest ->
            val latestSnapshot = snapshotFrom(latest)
            if (latestSnapshot.activeModeId != null) {
                latest.copy(lastModeId = latestSnapshot.activeModeId)
            } else if (latestSnapshot.displayedMode == null && latest.modes.isNotEmpty()) {
                val index = selector.select(latest.modes.size).coerceIn(0, latest.modes.lastIndex)
                latest.copy(lastModeId = latest.modes[index].id)
            } else {
                latest
            }
        }
        return if (committed) loadSnapshot() else snapshot
    }

    fun activate(modeId: String): Boolean = update { config ->
        if (config.modes.none { it.id == modeId }) null
        else config.copy(activeModeId = modeId, lastModeId = modeId)
    }

    fun deactivate(modeId: String? = store.read()?.let(::parseConfig)?.activeModeId): Boolean =
        update { config ->
            if (config.activeModeId == modeId) config.copy(activeModeId = null) else config
        }

    private fun update(transform: (FullConfig) -> FullConfig?): Boolean =
        ModeConfigSettings.update(store::read, store::compareAndSet) { raw ->
            val config = raw?.let(::parseConfig) ?: return@update null
            val updated = transform(config) ?: return@update null
            if (updated == config) raw else ConfigParser.serializeConfig(updated)
        }

    private fun loadSnapshot(): FocusCardSnapshot {
        val stored = store.read() ?: return unavailable(configValid = true)
        val config = parseConfig(stored) ?: return unavailable(configValid = false)
        return snapshotFrom(config)
    }

    private fun parseConfig(raw: String): FullConfig? = try {
        ConfigParser.parseConfig(raw)
    } catch (_: Exception) {
        null
    }

    private fun snapshotFrom(config: FullConfig): FocusCardSnapshot {
        val byId = config.modes.associateBy { it.id }
        val active = config.activeModeId?.let(byId::get)
        if (active != null) {
            return FocusCardSnapshot(config.modes, active, active.id, true, true)
        }

        val remembered = config.lastModeId?.let(byId::get)
        if (remembered != null) {
            return FocusCardSnapshot(config.modes, remembered, null, false, true)
        }

        return FocusCardSnapshot(config.modes, null, null, false, true)
    }

    private fun unavailable(configValid: Boolean): FocusCardSnapshot {
        return FocusCardSnapshot(
            modes = emptyList(),
            displayedMode = null,
            activeModeId = null,
            isActive = false,
            configValid = configValid
        )
    }
}

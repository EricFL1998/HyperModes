package com.banana.hypermodes.data

import android.content.Context
import android.provider.Settings

object ControlCenterSettings {
    const val KEY_TILE_ENABLED = "hypermodes_control_center_tile_enabled"

    fun isTileEnabled(context: Context): Boolean = runCatching {
        Settings.Global.getInt(context.contentResolver, KEY_TILE_ENABLED, 1) != 0
    }.getOrDefault(true)
}

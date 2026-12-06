package com.banana.hypermodes.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.banana.hypermodes.R
import com.banana.hypermodes.data.DefaultModes
import com.banana.hypermodes.data.Mode

private val defaultModeNames = mapOf(
    "dnd" to setOf("Do Not Disturb", "勿扰", "勿扰模式"),
    "bedtime" to setOf("Bedtime", "睡眠", "睡眠模式"),
    "driving" to setOf("Driving", "驾驶", "驾驶模式"),
    DefaultModes.CINEMA_ID to setOf("Cinema", "Cinema Mode", "Theater", "Theater Mode", "影院", "影院模式", "电影院", "剧场", "剧场模式")
)

@Composable
internal fun localizedModeName(mode: Mode): String {
    if (mode.name !in defaultModeNames[mode.id].orEmpty()) return mode.name
    return when (mode.id) {
        "dnd" -> stringResource(R.string.mode_dnd)
        "bedtime" -> stringResource(R.string.mode_bedtime)
        "driving" -> stringResource(R.string.mode_driving)
        DefaultModes.CINEMA_ID -> stringResource(R.string.mode_cinema)
        else -> mode.name
    }
}

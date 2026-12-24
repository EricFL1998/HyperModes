package com.banana.hypermodes.ui

import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.banana.hypermodes.R
import com.banana.hypermodes.automation.BridgeSystemOps
import com.banana.hypermodes.data.ControlCenterSettings
import com.banana.hypermodes.ui.components.GlassBackButton
import com.banana.hypermodes.ui.components.GlassPageScaffold
import com.banana.hypermodes.ui.components.LocalPageBackdrop
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.glass.GlassTopAppBar
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.utils.scrollEndHaptic

@Composable
fun AppSettingsScreen(
    onBack: () -> Unit,
    onOpenThirdPartyAccess: () -> Unit
) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val failureMessage = stringResource(R.string.control_center_tile_failed)
    var tileEnabled by remember { mutableStateOf(ControlCenterSettings.isTileEnabled(context)) }
    var saving by remember { mutableStateOf(false) }

    DisposableEffect(context) {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                tileEnabled = ControlCenterSettings.isTileEnabled(context)
            }
        }
        context.contentResolver.registerContentObserver(
            Settings.Global.getUriFor(ControlCenterSettings.KEY_TILE_ENABLED),
            false,
            observer
        )
        onDispose { context.contentResolver.unregisterContentObserver(observer) }
    }

    val scrollBehavior = MiuixScrollBehavior()
    GlassPageScaffold(
        topBar = {
            GlassTopAppBar(
                backdrop = LocalPageBackdrop.current,
                progressiveBlur = true,
                title = stringResource(R.string.automation_symbol_settings),
                scrollBehavior = scrollBehavior,
                navigationIcon = { GlassBackButton(onClick = onBack) }
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .scrollEndHaptic()
                .overScrollVertical()
                .nestedScroll(scrollBehavior.nestedScrollConnection),
            contentPadding = padding
        ) {
            item { Spacer(Modifier.height(12.dp)) }
            item {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp)
                        .padding(bottom = 12.dp),
                    insideMargin = PaddingValues(0.dp)
                ) {
                    Column {
                        SettingItem(
                            title = stringResource(R.string.control_center_tile_title),
                            subtitle = stringResource(R.string.control_center_tile_desc),
                            checked = tileEnabled,
                            onCheckedChange = { enabled ->
                                if (saving) return@SettingItem
                                saving = true
                                tileEnabled = enabled
                                scope.launch {
                                    val ok = runCatching {
                                        BridgeSystemOps(context).writeSetting(
                                            "global",
                                            ControlCenterSettings.KEY_TILE_ENABLED,
                                            if (enabled) "1" else "0"
                                        )
                                    }.getOrDefault(false)
                                    saving = false
                                    tileEnabled = ControlCenterSettings.isTileEnabled(context)
                                    if (!ok) {
                                        Toast.makeText(context, failureMessage, Toast.LENGTH_SHORT).show()
                                    }
                                }
                            },
                            onClick = null,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
            item {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp)
                        .padding(bottom = 12.dp),
                    insideMargin = PaddingValues(0.dp)
                ) {
                    SettingItem(
                        title = stringResource(R.string.third_party_access_title),
                        subtitle = stringResource(R.string.third_party_access_subtitle),
                        checked = false,
                        onCheckedChange = {},
                        onClick = onOpenThirdPartyAccess,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}

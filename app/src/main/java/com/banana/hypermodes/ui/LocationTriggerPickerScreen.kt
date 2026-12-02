package com.banana.hypermodes.ui

import com.banana.hypermodes.ui.components.GlassBackButton
import top.yukonga.miuix.kmp.glass.GlassDialog
import top.yukonga.miuix.kmp.glass.GlassTopAppBar
import com.banana.hypermodes.ui.components.LocalPageBackdrop
import com.banana.hypermodes.ui.components.GlassPageScaffold
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.banana.hypermodes.R
import com.banana.hypermodes.data.LocationTarget
import com.banana.hypermodes.data.LocationTransition
import com.banana.hypermodes.data.ModeTrigger
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.utils.scrollEndHaptic
import java.util.UUID

@Composable
fun LocationTriggerPickerScreen(
    onBack: () -> Unit,
    onSelect: (ModeTrigger.Location) -> Unit
) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    var selectedTransition by rememberSaveable { mutableStateOf(LocationTransition.ARRIVE) }
    var showTransitionDialog by remember { mutableStateOf(false) }

    val scrollBehavior = MiuixScrollBehavior()

    // Check if SecurityAdd is available
    val isSecurityAddAvailable = remember {
        try {
            context.packageManager.getPackageInfo("com.miui.securityadd", 0)
            true
        } catch (e: PackageManager.NameNotFoundException) {
            false
        }
    }

    // SecurityAdd map picker launcher
    val mapPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val data = result.data
            val latitude = data?.getDoubleExtra("latitude", Double.NaN) ?: Double.NaN
            val longitude = data?.getDoubleExtra("longitude", Double.NaN) ?: Double.NaN
            val cityName = data?.getStringExtra("cityName")
            val provinceName = data?.getStringExtra("provinceName")
            val addressName = data?.getStringExtra("addressName")

            val converted = XiaomiLocationCoordinates.toPolaris(latitude, longitude)
            if (converted != null) {
                val trigger = ModeTrigger.Location(
                    id = UUID.randomUUID().toString(),
                    target = LocationTarget(
                        latitude = converted.first,
                        longitude = converted.second,
                        radius = 500,
                        addressName = addressName,
                        cityName = cityName,
                        provinceName = provinceName
                    ),
                    transition = selectedTransition
                )

                onSelect(trigger)
            } else {
                Toast.makeText(context, R.string.location_picker_error, Toast.LENGTH_SHORT).show()
            }
        }
    }

    GlassPageScaffold(
        topBar = {
            GlassTopAppBar(
                backdrop = LocalPageBackdrop.current,
                progressiveBlur = true,
                title = stringResource(R.string.location_picker_title),
                scrollBehavior = scrollBehavior,
                navigationIcon = {
                    GlassBackButton(onClick = onBack)
                }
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
            if (!isSecurityAddAvailable) {
                item {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        insideMargin = PaddingValues(16.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.location_unsupported),
                            style = MiuixTheme.textStyles.body1,
                            color = MiuixTheme.colorScheme.error
                        )
                    }
                }
            } else {
                // Transition type selector
                item {
                    SmallTitle(
                        text = stringResource(R.string.trigger_location),
                        modifier = Modifier.padding(start = 28.dp, top = 16.dp, bottom = 8.dp)
                    )
                }

                item {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp)
                            .padding(bottom = 12.dp),
                        insideMargin = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                        onClick = { showTransitionDialog = true }
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = when (selectedTransition) {
                                    LocationTransition.ARRIVE -> stringResource(R.string.location_transition_arrive)
                                    LocationTransition.LEAVE -> stringResource(R.string.location_transition_leave)
                                },
                                style = MiuixTheme.textStyles.body1
                            )
                        }
                    }
                }

                // Select location button
                item {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp)
                            .padding(bottom = 12.dp),
                        insideMargin = PaddingValues(horizontal = 16.dp, vertical = 16.dp),
                        onClick = {
                            // Launch SecurityAdd map picker
                            val intent = Intent().apply {
                                setClassName(
                                    "com.miui.securityadd",
                                    "com.miui.auto_task.MapSelectActivity"
                                )
                            }
                            try {
                                mapPickerLauncher.launch(intent)
                            } catch (_: ActivityNotFoundException) {
                                Toast.makeText(context, R.string.location_unsupported, Toast.LENGTH_SHORT).show()
                            } catch (_: SecurityException) {
                                Toast.makeText(context, R.string.location_unsupported, Toast.LENGTH_SHORT).show()
                            }
                        }
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = "＋",
                                style = MiuixTheme.textStyles.title2,
                                color = MiuixTheme.colorScheme.onSurface
                            )
                            Spacer(modifier = Modifier.width(16.dp))
                            Text(
                                text = stringResource(R.string.location_picker_title),
                                style = MiuixTheme.textStyles.body1
                            )
                        }
                    }
                }
            }

            item {
                Spacer(modifier = Modifier.height(24.dp))
            }
        }

        // Transition selection dialog
        if (showTransitionDialog) {
            GlassDialog(
                backdrop = LocalPageBackdrop.current,
                show = showTransitionDialog,
                onDismissRequest = { showTransitionDialog = false }
            ) {
                Column {
                    listOf(
                        LocationTransition.ARRIVE to stringResource(R.string.location_transition_arrive),
                        LocationTransition.LEAVE to stringResource(R.string.location_transition_leave)
                    ).forEach { (transition, label) ->
                        val selected = selectedTransition == transition
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    selectedTransition = transition
                                    showTransitionDialog = false
                                }
                                .padding(vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (selected) {
                                Text(
                                    text = "✓",
                                    style = MiuixTheme.textStyles.body1,
                                    color = MiuixTheme.colorScheme.primary,
                                    modifier = Modifier.padding(end = 12.dp)
                                )
                            } else {
                                Spacer(modifier = Modifier.width(24.dp))
                            }
                            Text(
                                text = label,
                                style = MiuixTheme.textStyles.body1,
                                color = if (selected) MiuixTheme.colorScheme.primary
                                else MiuixTheme.colorScheme.onSurface
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    TextButton(
                        text = stringResource(R.string.cancel),
                        onClick = { showTransitionDialog = false },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }
}

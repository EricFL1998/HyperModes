package com.banana.hypermodes.ui

import com.banana.hypermodes.ui.components.GlassBackButton
import top.yukonga.miuix.kmp.glass.GlassTopAppBar
import com.banana.hypermodes.ui.components.LocalPageBackdrop
import com.banana.hypermodes.ui.components.GlassPageScaffold
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.banana.hypermodes.R
import com.banana.hypermodes.systemserver.trigger.PolarisProbeTestUtil
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.utils.scrollEndHaptic

/**
 * Diagnostic screen for Polaris geofencing capability probe.
 *
 * This screen allows on-device testing of the Polaris adapter to determine
 * whether location triggers can be implemented on the target device.
 *
 * Usage: Add this screen to the navigation flow or invoke via debug menu.
 */
@Composable
fun PolarisDiagnosticScreen(
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    var probeResult by remember { mutableStateOf<PolarisProbeTestUtil.ProbeResult?>(null) }
    var isProbing by remember { mutableStateOf(false) }

    val scrollBehavior = MiuixScrollBehavior()

    GlassPageScaffold(
        topBar = {
            GlassTopAppBar(
                backdrop = LocalPageBackdrop.current,
                progressiveBlur = true,
                title = stringResource(R.string.polaris_probe_title),
                scrollBehavior = scrollBehavior,
                navigationIcon = {
                    GlassBackButton(onClick = onBack)
                }
            )
        }
    ) { paddingValues ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .scrollEndHaptic()
                .overScrollVertical()
                .nestedScroll(scrollBehavior.nestedScrollConnection),
            contentPadding = PaddingValues(
                top = paddingValues.calculateTopPadding() + 16.dp,
                bottom = 16.dp,
                start = 16.dp,
                end = 16.dp
            )
        ) {
            // Instructions
            item {
                Card(
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(
                            text = stringResource(R.string.polaris_probe_geofencing),
                            style = MiuixTheme.textStyles.headline2
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = stringResource(R.string.polaris_probe_description),
                            style = MiuixTheme.textStyles.body2,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = stringResource(R.string.polaris_probe_requirements),
                            style = MiuixTheme.textStyles.body2,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                        )
                    }
                }
            }

            item { Spacer(modifier = Modifier.height(16.dp)) }

            // Run Probe Button
            item {
                TextButton(
                    text = stringResource(
                        if (isProbing) R.string.polaris_probe_running else R.string.polaris_probe_run
                    ),
                    onClick = {
                        isProbing = true
                        probeResult = null
                        PolarisProbeTestUtil.runProbe(context) { result ->
                            probeResult = result
                            isProbing = false
                        }
                    },
                    enabled = !isProbing,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.textButtonColorsPrimary()
                )
            }

            item { Spacer(modifier = Modifier.height(16.dp)) }

            // Result Display
            probeResult?.let { result ->
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Text(
                                text = stringResource(R.string.polaris_probe_result),
                                style = MiuixTheme.textStyles.headline2
                            )
                            Spacer(modifier = Modifier.height(12.dp))

                            // Formatted diagnostic report
                            Text(
                                text = localizedProbeReport(result),
                                style = MiuixTheme.textStyles.body2.copy(
                                    fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace
                                ),
                                color = when (result) {
                                    is PolarisProbeTestUtil.ProbeResult.Supported ->
                                        MiuixTheme.colorScheme.primary
                                    is PolarisProbeTestUtil.ProbeResult.Unsupported ->
                                        MiuixTheme.colorScheme.error
                                    is PolarisProbeTestUtil.ProbeResult.Error ->
                                        MiuixTheme.colorScheme.onSurfaceVariantSummary
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun localizedProbeReport(result: PolarisProbeTestUtil.ProbeResult): String {
    val report = when (result) {
        is PolarisProbeTestUtil.ProbeResult.Supported ->
            stringResource(R.string.polaris_report_supported, result.message)

        is PolarisProbeTestUtil.ProbeResult.Unsupported -> {
            val failureLine = result.failureReason?.let {
                stringResource(R.string.polaris_report_failure, it)
            }.orEmpty()
            stringResource(R.string.polaris_report_unsupported, result.resultType, failureLine, result.message)
        }

        is PolarisProbeTestUtil.ProbeResult.Error ->
            stringResource(R.string.polaris_report_error, result.message)
    }
    return stringResource(R.string.polaris_report_body, report)
}

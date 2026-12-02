package com.banana.hypermodes.ui

import com.banana.hypermodes.ui.components.GlassActionButton
import com.banana.hypermodes.ui.components.GlassBackButton
import com.banana.hypermodes.ui.components.ModeIcon
import top.yukonga.miuix.kmp.glass.GlassTopAppBar
import com.banana.hypermodes.ui.components.LocalPageBackdrop
import com.banana.hypermodes.ui.components.GlassPageScaffold
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.banana.hypermodes.R
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.utils.scrollEndHaptic

/**
 * Driving intro page (Pixel style): big car illustration, 行车时安全第一,
 * 设置Driving button. Shown until the driving mode is set up.
 */
@Composable
fun DrivingIntroScreen(
    onBack: () -> Unit,
    onSetup: () -> Unit
) {
    BackHandler(onBack = onBack)

    val scrollBehavior = MiuixScrollBehavior()

    GlassPageScaffold(
        topBar = {
            GlassTopAppBar(
                backdrop = LocalPageBackdrop.current,
                progressiveBlur = true,
                title = stringResource(R.string.mode_driving),
                scrollBehavior = scrollBehavior,
                navigationIcon = {
                    GlassBackButton(onClick = onBack)
                }
            )
        },
        bottomBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 24.dp)
                    .padding(bottom = 24.dp)
            ) {
                GlassActionButton(
                    text = stringResource(R.string.setup_driving),
                    modifier = Modifier.fillMaxWidth(),
                    backdrop = LocalPageBackdrop.current,
                    onClick = onSetup
                )
            }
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
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 48.dp, bottom = 32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    ModeIcon(
                        "🚗",
                        modifier = Modifier.size(96.dp)
                    )
                    Spacer(modifier = Modifier.height(32.dp))
                    Text(
                        text = stringResource(R.string.driving_intro_subtitle),
                        style = MiuixTheme.textStyles.body1,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 32.dp)
                    )
                }
            }

            item {
                Spacer(modifier = Modifier.height(24.dp))
            }
        }
    }
}

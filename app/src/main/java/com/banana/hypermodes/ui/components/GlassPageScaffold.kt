package com.banana.hypermodes.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.LayoutDirection
import com.banana.hypermodes.R
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.glass.GlassIconButton
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.ChevronBackward
import top.yukonga.miuix.kmp.symbol.rememberSymbolPainter
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal val LocalPageBackdrop = staticCompositionLocalOf<Backdrop?> { null }

@Composable
internal fun GlassPageScaffold(
    topBar: @Composable () -> Unit,
    bottomBar: @Composable () -> Unit = {},
    floatingActionButton: @Composable () -> Unit = {},
    overlay: @Composable BoxScope.() -> Unit = {},
    content: @Composable (PaddingValues) -> Unit
) {
    val contentBackdrop = rememberLayerBackdrop(backgroundColor = MiuixTheme.colorScheme.surface)
    val pageBackdrop = rememberLayerBackdrop(backgroundColor = MiuixTheme.colorScheme.surface)
    CompositionLocalProvider(LocalPageBackdrop provides pageBackdrop) {
        Box(Modifier.fillMaxSize()) {
            Scaffold(
                modifier = Modifier.layerBackdrop(pageBackdrop),
                topBar = {
                    CompositionLocalProvider(LocalPageBackdrop provides contentBackdrop, content = topBar)
                },
                bottomBar = {
                    CompositionLocalProvider(LocalPageBackdrop provides contentBackdrop, content = bottomBar)
                },
                floatingActionButton = {
                    CompositionLocalProvider(
                        LocalPageBackdrop provides contentBackdrop,
                        content = floatingActionButton
                    )
                }
            ) { padding ->
                Box(Modifier.fillMaxSize().layerBackdrop(contentBackdrop)) { content(padding) }
            }
            overlay()
        }
    }
}

@Composable
internal fun GlassBackButton(onClick: () -> Unit) {
    GlassIconButton(onClick = onClick) {
        Icon(
            painter = rememberSymbolPainter(MiuixIcons.Symbol.ChevronBackward),
            contentDescription = stringResource(R.string.back),
            modifier = Modifier.mirrorInRtl()
        )
    }
}

@Composable
private fun Modifier.mirrorInRtl(): Modifier =
    if (LocalLayoutDirection.current == LayoutDirection.Rtl) graphicsLayer { scaleX = -1f } else this

package com.banana.hypermodes.ui.components

import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.banana.hypermodes.R
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.glass.GlassIconButton
import top.yukonga.miuix.kmp.glass.GlassPopupAnchor
import top.yukonga.miuix.kmp.glass.GlassTopAppBarDefaults
import top.yukonga.miuix.kmp.glass.GlassTransformPopup
import top.yukonga.miuix.kmp.glass.glassPopupAnchor
import top.yukonga.miuix.kmp.glass.glassPopupAnchorContent
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.More
import top.yukonga.miuix.kmp.symbol.rememberSymbolPainter

@Composable
internal fun GlassOverflowButton(anchor: GlassPopupAnchor, onClick: () -> Unit) {
    GlassIconButton(
        onClick = onClick,
        modifier = Modifier.glassPopupAnchor(
            anchor = anchor,
            cornerRadius = GlassTopAppBarDefaults.ButtonSize / 2,
            floating = true
        )
    ) {
        Icon(
            painter = rememberSymbolPainter(MiuixIcons.Symbol.More),
            contentDescription = stringResource(R.string.more_settings),
            modifier = Modifier.size(28.dp).glassPopupAnchorContent(anchor)
        )
    }
}

@Composable
internal fun BoxScope.GlassOverflowMenu(
    anchor: GlassPopupAnchor,
    show: Boolean,
    onDismiss: () -> Unit,
    content: @Composable ColumnScope.() -> Unit
) {
    GlassTransformPopup(
        show = show,
        onDismissRequest = onDismiss,
        anchor = anchor,
        backdrop = LocalPageBackdrop.current,
        anchorContent = {
            Icon(
                painter = rememberSymbolPainter(MiuixIcons.Symbol.More),
                contentDescription = null,
                modifier = Modifier.size(28.dp)
            )
        },
        content = content
    )
}

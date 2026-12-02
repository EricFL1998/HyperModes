package com.banana.hypermodes.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.glass.GlassDialogButton
import top.yukonga.miuix.kmp.glass.GlassDialogButtonDefaults
import top.yukonga.miuix.kmp.glass.GlassDialogButtonRole
import top.yukonga.miuix.kmp.glass.glassPanel
import top.yukonga.miuix.kmp.material.GlassColorBlendMode
import top.yukonga.miuix.kmp.material.GlassColorLayer
import top.yukonga.miuix.kmp.material.GlassMaterial
import top.yukonga.miuix.kmp.material.GlassShape
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun GlassActionButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    active: Boolean? = null,
    destructive: Boolean = false,
    backdrop: Backdrop? = null,
    icon: Painter? = null,
) {
    val scheme = MiuixTheme.colorScheme
    val role = if (destructive) GlassDialogButtonRole.Destructive else GlassDialogButtonRole.Normal
    val colors = GlassDialogButtonDefaults.buttonColors(role)
    val selection = if (active == null) Modifier else Modifier.semantics { selected = active }
    val surface = if (backdrop == null) Modifier else Modifier.glassPanel(
        backdrop = backdrop,
        shape = GlassShape(16.dp),
        material = GlassMaterial(
            blurRadius = 14.dp,
            first = GlassColorLayer(scheme.surface.copy(alpha = 0.78f), GlassColorBlendMode.SrcOver),
        ),
        shadow = null,
        shading = false,
    )
    GlassDialogButton(
        onClick = onClick,
        modifier = modifier.then(selection).then(surface).border(
            width = 1.dp,
            brush = Brush.verticalGradient(
                listOf(scheme.onSurface.copy(alpha = 0.14f), scheme.onSurface.copy(alpha = 0.04f))
            ),
            shape = RoundedCornerShape(16.dp)
        ),
        enabled = enabled,
        role = role,
        colors = colors.copy(
            color = scheme.onSurface.copy(alpha = if (active == false) 0.05f else 0.11f),
            disabledColor = scheme.onSurface.copy(alpha = 0.05f),
            contentColor = if (destructive) scheme.error else scheme.onSurface,
        ),
        insideMargin = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
    ) {
        if (icon != null) {
            Icon(painter = icon, contentDescription = null, modifier = Modifier.padding(end = 6.dp).size(18.dp))
        }
        Text(text = text, style = MiuixTheme.textStyles.button, textAlign = TextAlign.Center)
    }
}

@Composable
internal fun Modifier.glassInlineControl(selected: Boolean = false): Modifier {
    val tint = MiuixTheme.colorScheme.onSurface
    val shape = RoundedCornerShape(12.dp)
    return clip(shape)
        .background(Brush.verticalGradient(listOf(tint.copy(alpha = if (selected) 0.17f else 0.09f), tint.copy(alpha = 0.04f))))
        .border(1.dp, tint.copy(alpha = if (selected) 0.20f else 0.07f), shape)
}

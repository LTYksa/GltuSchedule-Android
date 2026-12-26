package com.ltyksa.gltuschedule.ui.common

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import ui.feice.mochi.effect.glass.MochiGlassSurface
import ui.feice.mochi.shape.MochiRoundedRectangle
import ui.feice.mochi.theme.MochiTheme

/** A window keeps focus, back handling and IME resizing separate from the page. */
@Composable
fun GlassDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    dismissButton: (@Composable () -> Unit)? = null,
    title: (@Composable () -> Unit)? = null,
    text: (@Composable () -> Unit)? = null,
    origin: Rect? = null,
    closeRequested: Boolean = false,
) {
    val progress = remember { Animatable(0f) }
    var closing by remember { mutableStateOf(false) }
    val dismiss by rememberUpdatedState(onDismissRequest)
    LaunchedEffect(closing, closeRequested) {
        if (closing || closeRequested) {
            progress.animateTo(0f, tween(185))
            dismiss()
        } else progress.animateTo(1f, spring(dampingRatio = .88f, stiffness = 490f))
    }
    // A course can originate outside the normal dialog window, so give the transition
    // the full viewport. Only the surrounding area should handle outside taps.
    Dialog(
        onDismissRequest = { closing = true },
        properties = DialogProperties(usePlatformDefaultWidth = origin == null),
    ) {
        Box(if (origin != null) Modifier.fillMaxSize() else Modifier, contentAlignment = Alignment.Center) {
            if (origin != null) {
                Spacer(Modifier.matchParentSize().clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = { closing = true },
                ))
            }
            var bounds by remember { mutableStateOf(Rect.Zero) }
            Box(
                modifier = Modifier.widthIn(max = 420.dp).fillMaxWidth(if (origin == null) 1f else .88f)
                    .onGloballyPositioned { bounds = Rect(it.positionOnScreen(), it.size.toSize()) }
                    .graphicsLayer {
                        val remaining = 1f - progress.value
                        alpha = progress.value.coerceIn(0f, 1f)
                        scaleX = 1f - remaining * .08f
                        scaleY = scaleX
                        if (origin != null && size.width > 0 && size.height > 0) {
                            // Keep the layer opaque while it travels outside its final bounds.
                            // Software saveLayerAlpha clips translated content to the original rect.
                            alpha = 1f
                            val delta = origin.center - bounds.center
                            translationX = delta.x * remaining
                            translationY = delta.y * remaining
                            scaleX = 1f - remaining * (1f - origin.width / size.width)
                            scaleY = 1f - remaining * (1f - origin.height / size.height)
                        }
                    }.clip(MochiRoundedRectangle(30.dp)),
            ) {
                // Backdrop refraction needs a GPU canvas. A software canvas would replay
                // the source window unfiltered over the text.
                val surface = MaterialTheme.colorScheme.surface
                MochiGlassSurface(
                    material = MochiTheme.materials.alertGlass,
                    cornerRadius = 30.dp,
                    modifier = Modifier.matchParentSize().drawWithContent {
                        if (drawContext.canvas.nativeCanvas.isHardwareAccelerated) drawContent()
                        else drawRect(surface)
                    },
                ) {}
                Column(Modifier.fillMaxWidth().background(surface.copy(alpha = .62f)).padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    title?.let { ProvideTextStyle(MaterialTheme.typography.titleLarge, it) }
                    Box(Modifier.weight(1f, fill = false)) {
                        text?.let { ProvideTextStyle(MaterialTheme.typography.bodyMedium, it) }
                    }
                    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        dismissButton?.invoke()
                        confirmButton()
                    }
                }
            }
        }
    }
}

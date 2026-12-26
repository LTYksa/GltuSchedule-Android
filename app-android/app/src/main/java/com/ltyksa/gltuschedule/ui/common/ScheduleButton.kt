package com.ltyksa.gltuschedule.ui.common

import androidx.compose.foundation.layout.RowScope
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle

/** Material text and icons inside a Mochi button need its pressed/disabled foreground. */
@Composable
fun ScheduleButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    style: MochiButtonStyle = MochiButtonStyle.Filled,
    cornerRadius: Dp? = null,
    content: @Composable RowScope.() -> Unit,
) {
    MochiButton(onClick, modifier, enabled, style, cornerRadius = cornerRadius) {
        CompositionLocalProvider(LocalContentColor provides ui.feice.mochi.theme.LocalContentColor.current) {
            ProvideTextStyle(MaterialTheme.typography.labelLarge) { content() }
        }
    }
}

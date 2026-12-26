package com.ltyksa.gltuschedule.ui.theme

import androidx.compose.material3.Typography
import ui.feice.mochi.theme.MochiTextStyles

internal fun MochiTextStyles.appTypography() = Typography(
    headlineLarge = largeTitle,
    headlineSmall = headlineSmall,
    titleLarge = titleLarge,
    titleMedium = navTitle,
    titleSmall = titleSmall,
    bodyLarge = body,
    bodyMedium = subhead,
    bodySmall = footnote,
    labelLarge = labelLarge,
    labelMedium = labelMedium,
    labelSmall = labelSmall,
)

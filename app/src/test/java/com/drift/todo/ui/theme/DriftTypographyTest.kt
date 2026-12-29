package com.drift.todo.ui.theme

import org.junit.Assert.assertEquals
import org.junit.Test

class DriftTypographyTest {
    @Test
    fun allTypographyStylesUseBundledNotoSansScAndTabularNumbers() {
        val styles = listOf(
            DriftTypography.displayLarge,
            DriftTypography.displayMedium,
            DriftTypography.displaySmall,
            DriftTypography.headlineLarge,
            DriftTypography.headlineMedium,
            DriftTypography.headlineSmall,
            DriftTypography.titleLarge,
            DriftTypography.titleMedium,
            DriftTypography.titleSmall,
            DriftTypography.bodyLarge,
            DriftTypography.bodyMedium,
            DriftTypography.bodySmall,
            DriftTypography.labelLarge,
            DriftTypography.labelMedium,
            DriftTypography.labelSmall,
        )
        styles.forEach { style ->
            assertEquals(DriftFonts.Sans, style.fontFamily)
            assertEquals(DriftFonts.TABULAR_NUMBERS, style.fontFeatureSettings)
        }
    }
}

package com.kraat.lostfilmnewtv.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.tv.material3.MaterialTheme as TvMaterialTheme
import androidx.tv.material3.darkColorScheme as tvDarkColorScheme

internal data class AppearanceSelection(
    val value: LostFilmAppearance,
    val onSelected: (LostFilmAppearance) -> Unit,
)

internal val LocalAppearance = staticCompositionLocalOf {
    AppearanceSelection(LostFilmAppearance.CLASSIC) {}
}

@Composable
fun LostFilmTheme(content: @Composable () -> Unit) =
    LostFilmTheme(LostFilmAppearance.CLASSIC, {}, content)

@Composable
fun LostFilmTheme(
    appearance: LostFilmAppearance,
    onAppearanceSelected: (LostFilmAppearance) -> Unit,
    content: @Composable () -> Unit,
) {
    val palette = appearance.palette()
    val scheme = remember(palette) {
        darkColorScheme(
            primary = palette.accent,
            onPrimary = Color(0xFF0D1930),
            secondary = palette.accent,
            onSecondary = Color(0xFF07111B),
            background = palette.background,
            surface = palette.surface,
            surfaceVariant = palette.strongPanel,
            onBackground = palette.text,
            onSurface = palette.text,
            outline = palette.border,
        )
    }
    CompositionLocalProvider(
        LocalLostFilmPalette provides palette,
        LocalAppearance provides AppearanceSelection(appearance, onAppearanceSelected),
    ) {
        val classic = appearance == LostFilmAppearance.CLASSIC
        val base = MaterialTheme.typography
        val tvBase = TvMaterialTheme.typography
        val defaultTvScheme = TvMaterialTheme.colorScheme
        val heading = titleFont
        val tvScheme = remember(palette, classic, defaultTvScheme) {
            if (classic) defaultTvScheme else tvDarkColorScheme(
                primary = scheme.primary,
                onPrimary = scheme.onPrimary,
                background = scheme.background,
                surface = scheme.surface,
                surfaceVariant = scheme.surfaceVariant,
                onBackground = scheme.onBackground,
                onSurface = scheme.onSurface,
            )
        }
        val typography = remember(classic, base, heading) {
            if (classic) base else base.copy(
                bodyLarge = base.bodyLarge.copy(fontFamily = InterFamily),
                bodyMedium = base.bodyMedium.copy(fontFamily = InterFamily),
                bodySmall = base.bodySmall.copy(fontFamily = InterFamily),
                titleLarge = base.titleLarge.copy(fontFamily = heading),
                titleMedium = base.titleMedium.copy(fontFamily = heading),
                labelLarge = base.labelLarge.copy(fontFamily = InterFamily),
            )
        }
        val tvTypography = remember(classic, tvBase, heading) {
            if (classic) tvBase else tvBase.copy(
                bodyLarge = tvBase.bodyLarge.copy(fontFamily = InterFamily),
                bodyMedium = tvBase.bodyMedium.copy(fontFamily = InterFamily),
                bodySmall = tvBase.bodySmall.copy(fontFamily = InterFamily),
                titleLarge = tvBase.titleLarge.copy(fontFamily = heading),
                labelLarge = tvBase.labelLarge.copy(fontFamily = InterFamily),
            )
        }
        MaterialTheme(colorScheme = scheme, typography = typography) {
            TvMaterialTheme(colorScheme = tvScheme, typography = tvTypography, content = content)
        }
    }
}

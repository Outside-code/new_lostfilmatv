package com.kraat.lostfilmnewtv.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

enum class LostFilmAppearance(val label: String) {
    CLASSIC("Классическая"),
    NEON_NIGHT("Неоновая ночь"),
    RED_LABEL("Красный акцент"),
}

internal data class LostFilmPalette(
    val background: Color,
    val deep: Color,
    val surface: Color,
    val panel: Color,
    val strongPanel: Color,
    val border: Color,
    val selection: Color,
    val badge: Color,
    val focus: Color,
    val focusSurface: Color,
    val accent: Color,
    val focusGlow: Color,
    val text: Color,
    val secondaryText: Color,
    val mutedText: Color,
    val primaryButton: Color,
    val watched: Color,
    val posterRadius: Dp,
    val buttonRadius: Dp,
)

internal val ClassicPalette = LostFilmPalette(
    background = Color(0xFF080F1C),
    deep = Color(0xFF040A11),
    surface = Color(0xFF101D30),
    panel = Color(0xD00C1727),
    strongPanel = Color(0xF0121F31),
    border = Color(0x1FFFFFFF),
    selection = Color(0xFF16365F),
    badge = Color(0xEB315377),
    focus = Color(0xFF439CFF),
    focusSurface = Color(0xFF142843),
    accent = Color(0xFF65AEFF),
    focusGlow = Color(0xFFC7DDFF),
    text = Color(0xFFF3F6FC),
    secondaryText = Color(0xFFD2D9E2),
    mutedText = Color(0xFF8793A3),
    primaryButton = Color(0xFF65AEFF),
    watched = Color(0xFFC7DDFF),
    posterRadius = 12.dp,
    buttonRadius = 10.dp,
)

private val NeonPalette = ClassicPalette.copy(
    background = Color(0xFF070D1A),
    deep = Color(0xFF09091F),
    surface = Color(0xFF101D30),
    panel = Color(0xD10C1727),
    strongPanel = Color(0xF0171939),
    selection = Color(0xFF252451),
    badge = Color(0xFF6B4DFF),
    primaryButton = Color(0xFF2F7BEA),
    watched = Color(0xFF2B6FD6),
    posterRadius = 10.dp,
    buttonRadius = 8.dp,
)

private val RedPalette = ClassicPalette.copy(
    background = Color(0xFF0C0C0E),
    deep = Color(0xFF09090B),
    surface = Color(0xFF17171B),
    panel = Color(0xDD111114),
    strongPanel = Color(0xF017171B),
    border = Color(0x1AFFFFFF),
    selection = Color(0xFF351B1C),
    badge = Color(0xFFC53127),
    focus = Color(0xFFF4F1EC),
    focusSurface = Color(0xFF2B2323),
    accent = Color(0xFFE4372B),
    focusGlow = Color(0xFFF4F1EC),
    text = Color(0xFFF4F1EC),
    secondaryText = Color(0xFFC4BEB3),
    mutedText = Color(0xFFA8A39A),
    primaryButton = Color(0xFFE4372B),
    watched = Color(0xFF2FA85C),
    posterRadius = 4.dp,
    buttonRadius = 5.dp,
)

internal fun LostFilmAppearance.palette() = when (this) {
    LostFilmAppearance.CLASSIC -> ClassicPalette
    LostFilmAppearance.NEON_NIGHT -> NeonPalette
    LostFilmAppearance.RED_LABEL -> RedPalette
}

internal val LocalLostFilmPalette = staticCompositionLocalOf { ClassicPalette }

val HomeStatusError = Color(0xFFE07060)
internal val DetailsStatusError = HomeStatusError

val BackgroundPrimary: Color
    @Composable @ReadOnlyComposable get() = LocalLostFilmPalette.current.background

internal val BackgroundDeep: Color
    @Composable @ReadOnlyComposable get() = LocalLostFilmPalette.current.deep

val BackgroundSurface: Color
    @Composable @ReadOnlyComposable get() = LocalLostFilmPalette.current.surface

val TextPrimary: Color
    @Composable @ReadOnlyComposable get() = LocalLostFilmPalette.current.text

val HomePanelSurface: Color
    @Composable @ReadOnlyComposable get() = LocalLostFilmPalette.current.panel

val HomePanelSurfaceStrong: Color
    @Composable @ReadOnlyComposable get() = LocalLostFilmPalette.current.strongPanel

val HomePanelBorder: Color
    @Composable @ReadOnlyComposable get() = LocalLostFilmPalette.current.border

internal val SelectionSurface: Color
    @Composable @ReadOnlyComposable get() = LocalLostFilmPalette.current.selection

internal val BadgeSurface: Color
    @Composable @ReadOnlyComposable get() = LocalLostFilmPalette.current.badge

val FocusBorder: Color
    @Composable @ReadOnlyComposable get() = LocalLostFilmPalette.current.focus

val FocusBackground: Color
    @Composable @ReadOnlyComposable get() = LocalLostFilmPalette.current.focusSurface

val HomeAccentGold: Color
    @Composable @ReadOnlyComposable get() = LocalLostFilmPalette.current.accent

val HomeAccentGoldGlow: Color
    @Composable @ReadOnlyComposable get() = LocalLostFilmPalette.current.focusGlow

val HomeAccentBlue: Color
    @Composable @ReadOnlyComposable get() = LocalLostFilmPalette.current.accent

val HomeTextSecondary: Color
    @Composable @ReadOnlyComposable get() = LocalLostFilmPalette.current.secondaryText

val HomeTextMuted: Color
    @Composable @ReadOnlyComposable get() = LocalLostFilmPalette.current.mutedText

internal val DetailsAccentGold: Color
    @Composable @ReadOnlyComposable get() = LocalLostFilmPalette.current.accent

internal val DetailsAccentGoldFocus: Color
    @Composable @ReadOnlyComposable get() = LocalLostFilmPalette.current.focusGlow

internal val DetailsAccentBlue: Color
    @Composable @ReadOnlyComposable get() = LocalLostFilmPalette.current.accent

internal val DetailsSurfaceCard: Color
    @Composable @ReadOnlyComposable get() = LocalLostFilmPalette.current.panel

internal val DetailsSurfaceSoft: Color
    @Composable @ReadOnlyComposable get() = LocalLostFilmPalette.current.panel

internal val DetailsSurfaceFocused: Color
    @Composable @ReadOnlyComposable get() = LocalLostFilmPalette.current.focusSurface

internal val DetailsSurfaceReadable: Color
    @Composable @ReadOnlyComposable get() = LocalLostFilmPalette.current.strongPanel

internal val DetailsBorderDefault: Color
    @Composable @ReadOnlyComposable get() = LocalLostFilmPalette.current.border

internal val DetailsTextSecondary: Color
    @Composable @ReadOnlyComposable get() = LocalLostFilmPalette.current.secondaryText

internal val DetailsTextMuted: Color
    @Composable @ReadOnlyComposable get() = LocalLostFilmPalette.current.mutedText

internal val DetailsBackgroundTop: Color
    @Composable @ReadOnlyComposable get() = LocalLostFilmPalette.current.surface

internal val DetailsBackgroundMid: Color
    @Composable @ReadOnlyComposable get() = LocalLostFilmPalette.current.background

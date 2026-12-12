package com.kraat.lostfilmnewtv.ui.theme

import androidx.annotation.FontRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import com.kraat.lostfilmnewtv.R

@OptIn(ExperimentalTextApi::class)
private fun variableFamily(@FontRes resource: Int, vararg weights: FontWeight): FontFamily =
    FontFamily(weights.map { weight ->
        Font(resource, weight = weight, variationSettings = FontVariation.Settings(FontVariation.weight(weight.weight)))
    })

internal val InterFamily = variableFamily(
    R.font.inter,
    FontWeight.Normal, FontWeight.Medium, FontWeight.SemiBold, FontWeight.Bold,
)
private val UnboundedFamily = variableFamily(R.font.unbounded, FontWeight.Medium, FontWeight.Bold)
private val OswaldFamily = variableFamily(R.font.oswald, FontWeight.Medium, FontWeight.Bold)

internal val titleFont: FontFamily?
    @Composable @ReadOnlyComposable get() = when (LocalAppearance.current.value) {
        LostFilmAppearance.CLASSIC -> null
        LostFilmAppearance.NEON_NIGHT -> UnboundedFamily
        LostFilmAppearance.RED_LABEL -> OswaldFamily
    }

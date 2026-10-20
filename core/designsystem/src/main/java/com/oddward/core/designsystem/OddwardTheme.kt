package com.oddward.core.designsystem

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

object OddwardColors {
    val Porcelain = Color(0xFFF5F3EE)
    val Paper = Color(0xFFFBFAF7)
    val Ink = Color(0xFF1B2525)
    val Muted = Color(0xFF5F6862)
    val Line = Color(0xFFE2DED4)
    val Moss = Color(0xFF315C4E)
    val MossSoft = Color(0xFFE3EBE5)
    val Citron = Color(0xFFD8F26A)
    val Clay = Color(0xFFB4735A)
    val ClaySoft = Color(0xFFF3E6DF)
}

@OptIn(ExperimentalTextApi::class)
val Editorial = FontFamily(
    Font(R.font.fraunces, FontWeight.Normal, variationSettings = FontVariation.Settings(FontVariation.weight(400), FontVariation.Setting("SOFT", 40f))),
    Font(R.font.fraunces, FontWeight.Medium, variationSettings = FontVariation.Settings(FontVariation.weight(500), FontVariation.Setting("SOFT", 40f))),
    Font(R.font.fraunces, FontWeight.SemiBold, variationSettings = FontVariation.Settings(FontVariation.weight(600), FontVariation.Setting("SOFT", 40f))),
    Font(R.font.fraunces_italic, FontWeight.Medium, FontStyle.Italic, variationSettings = FontVariation.Settings(FontVariation.weight(500), FontVariation.Setting("SOFT", 80f), FontVariation.Setting("WONK", 1f))),
)
@OptIn(ExperimentalTextApi::class)
val Interface = FontFamily(
    // Manrope's variable font defaults to 200; bind the axis as well as the matching weight.
    Font(R.font.manrope, FontWeight.Normal, variationSettings = FontVariation.Settings(FontVariation.weight(400))),
    Font(R.font.manrope, FontWeight.Medium, variationSettings = FontVariation.Settings(FontVariation.weight(500))),
    Font(R.font.manrope, FontWeight.SemiBold, variationSettings = FontVariation.Settings(FontVariation.weight(600))),
    Font(R.font.manrope, FontWeight.Bold, variationSettings = FontVariation.Settings(FontVariation.weight(700))),
)

@Composable
fun OddwardTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = lightColorScheme(
            primary = OddwardColors.Moss,
            onPrimary = Color.White,
            background = OddwardColors.Porcelain,
            onBackground = OddwardColors.Ink,
            surface = OddwardColors.Paper,
            onSurface = OddwardColors.Ink,
            onSurfaceVariant = OddwardColors.Muted,
            outline = OddwardColors.Line,
        ),
        typography = Typography(
            bodyLarge = TextStyle(fontFamily = Interface, fontSize = 14.sp, lineHeight = 21.sp),
            bodyMedium = TextStyle(fontFamily = Interface, fontSize = 14.sp, lineHeight = 21.sp),
            labelLarge = TextStyle(fontFamily = Interface, fontWeight = FontWeight.Bold, fontSize = 14.sp),
            headlineLarge = TextStyle(fontFamily = Editorial, fontWeight = FontWeight.Medium, fontSize = 30.sp, lineHeight = 35.sp),
        ),
        content = content,
    )
}

package com.rheo.ultracast.ui

import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import com.rheo.ultracast.R

/**
 * Jost (a Futura-style face) for words and numbers. Open-source (SIL Open Font License).
 * Jost is one "variable" file that holds every weight. Numbers use its tabular figures ("tnum") so digits keep their width.
 */
@OptIn(ExperimentalTextApi::class)
val Jost = FontFamily(
    Font(R.font.jost, FontWeight.Normal, variationSettings = FontVariation.Settings(FontVariation.weight(400))),
    Font(R.font.jost, FontWeight.Medium, variationSettings = FontVariation.Settings(FontVariation.weight(500))),
    Font(R.font.jost, FontWeight.SemiBold, variationSettings = FontVariation.Settings(FontVariation.weight(600))),
    Font(R.font.jost, FontWeight.Bold, variationSettings = FontVariation.Settings(FontVariation.weight(700)))
)

package com.example.hamagicmirror.ui.compose

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import com.example.hamagicmirror.icons.MdiIconMapper
import com.example.hamagicmirror.ui.theme.MirrorColors

@Composable
fun MdiIcon(
    icon: String,
    iconMapper: MdiIconMapper?,
    fontFamily: FontFamily?,
    modifier: Modifier = Modifier,
    color: Color = MirrorColors.TextPrimary,
    fontSize: TextUnit = 22.sp,
    fallbackText: String? = null
) {
    val glyph = iconMapper?.resolve(icon).orEmpty()
    if (glyph.isNotEmpty() && fontFamily != null) {
        Text(
            text = glyph,
            color = color,
            fontSize = fontSize,
            fontFamily = fontFamily,
            modifier = modifier
        )
    } else if (!fallbackText.isNullOrEmpty()) {
        Text(
            text = fallbackText,
            color = color,
            fontSize = fontSize,
            modifier = modifier
        )
    }
}

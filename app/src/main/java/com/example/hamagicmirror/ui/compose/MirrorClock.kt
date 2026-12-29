package com.example.hamagicmirror.ui.compose

import android.text.format.DateFormat
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.hamagicmirror.model.WidgetTheme
import com.example.hamagicmirror.ui.theme.LocalWidgetTheme
import com.example.hamagicmirror.ui.theme.MirrorColors
import com.example.hamagicmirror.ui.theme.MirrorFonts
import com.example.hamagicmirror.ui.theme.MirrorTheme
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun MirrorClock(
    horizontalAlignment: Alignment.Horizontal,
    fontScale: Float,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }

    LaunchedEffect(Unit) {
        while (true) {
            nowMs = System.currentTimeMillis()
            val delayToNextSecond = (1000L - (nowMs % 1000L)).coerceAtLeast(250L)
            delay(delayToNextSecond)
        }
    }

    val is24Hour = remember(context) { DateFormat.is24HourFormat(context) }
    val timeFormatter = remember(is24Hour) {
        SimpleDateFormat(if (is24Hour) "HH:mm" else "hh:mm", Locale.getDefault())
    }
    val dateFormatter = remember {
        SimpleDateFormat("EEEE, dd. MMMM", Locale.getDefault())
    }
    val date = remember(nowMs / 1000L) { Date(nowMs) }
    val widgetTheme = LocalWidgetTheme.current

    if (widgetTheme == WidgetTheme.MATERIAL_EXPRESSIVE) {
        Column(
            modifier = modifier.padding(bottom = 16.dp),
            horizontalAlignment = horizontalAlignment
        ) {
            Text(
                text = timeFormatter.format(date),
                color = MirrorColors.TextPrimary,
                fontFamily = MirrorFonts.Light,
                fontWeight = FontWeight.Bold,
                fontSize = (80f * fontScale).sp,
                letterSpacing = (-2f).sp,
                style = TextStyle(
                    platformStyle = PlatformTextStyle(includeFontPadding = false)
                )
            )
            Box(
                modifier = Modifier
                    .padding(top = 6.dp)
                    .background(MirrorColors.ExpressiveSurfaceElevated, RoundedCornerShape(999.dp))
                    .border(1.dp, MirrorColors.ExpressiveOutline, RoundedCornerShape(999.dp))
                    .padding(horizontal = 14.dp, vertical = 5.dp)
            ) {
                Text(
                    text = dateFormatter.format(date),
                    color = MirrorColors.TextSecondary,
                    fontFamily = MirrorFonts.Light,
                    fontWeight = FontWeight.Medium,
                    fontSize = (15f * fontScale).sp
                )
            }
        }
        return
    }

    Column(
        modifier = modifier.padding(bottom = 14.dp),
        horizontalAlignment = horizontalAlignment
    ) {
        Text(
            text = timeFormatter.format(date),
            color = MirrorColors.TextPrimary,
            fontFamily = MirrorFonts.Thin,
            fontWeight = MirrorFonts.ThinWeight,
            fontSize = (76f * fontScale).sp,
            style = TextStyle(
                platformStyle = PlatformTextStyle(includeFontPadding = false)
            )
        )
        Text(
            text = dateFormatter.format(date),
            color = MirrorColors.TextSecondary,
            fontFamily = MirrorFonts.Light,
            fontWeight = MirrorFonts.LightWeight,
            fontSize = (20f * fontScale).sp,
            modifier = Modifier.padding(top = 4.dp)
        )
    }
}

@Preview(name = "Mirror Clock")
@Composable
private fun MirrorClockPreview() {
    MirrorTheme {
        MirrorClock(
            horizontalAlignment = Alignment.Start,
            fontScale = 1.0f,
            modifier = Modifier
                .background(MirrorColors.Background)
                .padding(16.dp)
        )
    }
}

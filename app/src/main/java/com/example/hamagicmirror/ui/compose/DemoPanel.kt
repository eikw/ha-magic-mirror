package com.example.hamagicmirror.ui.compose

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.hamagicmirror.icons.MdiIconMapper
import com.example.hamagicmirror.model.MirrorItemState
import com.example.hamagicmirror.ui.theme.MirrorColors
import com.example.hamagicmirror.ui.theme.MirrorFonts
import com.example.hamagicmirror.ui.theme.MirrorTheme

@Composable
fun DemoPanel(
    sampleItems: List<MirrorItemState>,
    iconMapper: MdiIconMapper?,
    mdiFontFamily: FontFamily?,
    fontScale: Float,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxSize()
            .padding(top = 160.dp, bottom = 16.dp),
        verticalAlignment = Alignment.Top
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
        ) {
            Text(
                text = "Sensoren & Status (Beispiel-Liste)",
                color = MirrorColors.TextSecondary,
                fontFamily = MirrorFonts.Light,
                fontWeight = MirrorFonts.LightWeight,
                fontSize = 15.sp,
                modifier = Modifier.padding(bottom = 8.dp)
            )
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) {
                itemsIndexed(
                    items = sampleItems,
                    key = { index, item -> "${index}_${item.text}" }
                ) { index, item ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        MdiIcon(
                            icon = item.icon,
                            iconMapper = iconMapper,
                            fontFamily = mdiFontFamily,
                            color = MirrorColors.TextPrimary,
                            fontSize = (22f * fontScale).sp,
                            modifier = Modifier.padding(end = 12.dp)
                        )
                        Text(
                            text = item.text,
                            color = MirrorColors.TextPrimary,
                            fontFamily = MirrorFonts.Light,
                            fontWeight = MirrorFonts.LightWeight,
                            fontSize = (18f * fontScale).sp
                        )
                    }
                    if (index < sampleItems.lastIndex) {
                        HorizontalDivider(
                            color = MirrorColors.Divider,
                            thickness = 1.dp
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.width(36.dp))

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight(),
            verticalArrangement = Arrangement.Center
        ) {
            Text(
                text = "Bewegter Graph (Animation)",
                color = MirrorColors.TextSecondary,
                fontFamily = MirrorFonts.Light,
                fontWeight = MirrorFonts.LightWeight,
                fontSize = 15.sp,
                modifier = Modifier.padding(bottom = 12.dp)
            )
            AnimatedGraphCanvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(200.dp)
            )
        }
    }
}

@Preview(name = "Demo Panel", widthDp = 800, heightDp = 500)
@Composable
private fun DemoPanelPreview() {
    MirrorTheme {
        DemoPanel(
            sampleItems = listOf(
                MirrorItemState("Wohnzimmer: 22.1 °C", "mdi:sofa"),
                MirrorItemState("Küche: 21.5 °C", "mdi:silverware-fork-knife"),
                MirrorItemState("PV-Anlage: 1.840 W", "mdi:solar-power")
            ),
            iconMapper = null,
            mdiFontFamily = null,
            fontScale = 1.0f,
            modifier = Modifier.background(MirrorColors.Background)
        )
    }
}

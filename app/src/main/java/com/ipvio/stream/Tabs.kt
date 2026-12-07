package com.ipvio.stream

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight

/** Red of the underline under the chosen tab (season tabs, genre tabs, sports tabs). */
val TabRed = Color(0xFFE50914)

/**
 * Text tab with a red underline under the chosen one (6 Dec 2026): one tab style for Movies / TV Shows genres, Sports
 * and the series page's seasons. The remote focus adds a soft glass capsule and a small lift, so the chosen tab and the
 * focused tab are always told apart. [modifier] comes first, so focus requesters and focus properties keep working.
 */
@Composable
fun UnderlineTab(label: String, selected: Boolean, modifier: Modifier = Modifier, raw: Boolean = true, onClick: () -> Unit) {
    var f by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(50)
    val sc by animateFloatAsState(if (f) focusScale(1.06f) else 1f, FocusMotion, label = "utab")
    val glass by animateColorAsState(if (f) Color(0x2EFFFFFF) else Color.Transparent, tween(160), label = "utabglass")
    Column(
        modifier.graphicsLayer { scaleX = sc; scaleY = sc }.clip(shape).background(glass)
            .onFocusChanged { f = it.isFocused }.clickable(onClick = onClick)
            .padding(start = dpx(16), end = dpx(16), top = dpx(8), bottom = dpx(6))
            // Bounded width inside a LazyRow, so the underline can size itself to the label
            .width(IntrinsicSize.Max),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(label, raw = raw, color = if (selected || f) Color.White else Color(0xFFB4B4BA), fontSize = spx(18),
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium, maxLines = 1)
        Box(Modifier.padding(top = dpx(5)).height(dpx(3)).fillMaxWidth(0.7f).clip(shape)
            .background(if (selected) TabRed else Color.Transparent))
    }
}

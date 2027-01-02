package com.ipvio.stream

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Premium look (T-315, Med 24 Dec 2026): Apple TV-style focus on cards. Speed rules of T-315: no blur, no elevation
 * shadows, no endless animation. The focused card grows (in its graphicsLayer, no recomposition per frame), gets a soft
 * shadow below it (four flat rounded rectangles), a still diagonal sheen and a thin light edge. Cards without focus draw
 * nothing extra. Lite uses the lift and a clearer rim only, without shadow or sheen. Switched in Settings → Look → "Premium look" ([FofPrefs.premium]).
 */
object Premium {
    /** On and only then: the new look's sizes and focus. */
    val on: Boolean get() = FofPrefs.premium

    /**
     * Scale of a focused card. Unlike [focusScale] it also applies on Lite (the growth is a layer transform, not a
     * redraw); animations "Off" still means no growth.
     */
    fun cardScale(): Float = ThemeMath.focusScale(if (Lite.on) 1.08f else 1.1f, Look.motion)

    /** One step of the soft shadow (four steps stacked give soft edges without blur). */
    private val shadowStep = Color(0x24000000)
    private val sheenStops = arrayOf(0f to Color(0x47FFFFFF), 0.22f to Color(0x14FFFFFF), 0.42f to Color(0x00FFFFFF))
    val edge: Color get() = if (Lite.on) Color(0xCCFFFFFF) else Color(0x3DFFFFFF)

    /** Soft shadow under a focused card. Put it before the card's graphicsLayer (it is drawn at the card's resting size). */
    fun Modifier.premiumShadow(focused: Boolean, radius: Dp): Modifier = if (!focused || Lite.on) this else drawBehind {
        // Four stacked rounded rectangles, each a little larger and lower: dark in the middle, soft at the edges.
        // Four flat fills on one card, no blur and no RenderEffect (Fire TV GPUs).
        val r = radius.toPx()
        val drop = size.height * 0.10f
        for (i in 0 until 4) {
            val spread = size.height * 0.035f * (i + 1)
            drawRoundRect(
                shadowStep, topLeft = Offset(-spread * 0.6f, drop + spread * 0.4f),
                size = Size(size.width + spread * 1.2f, size.height + spread * 0.6f),
                cornerRadius = CornerRadius(r + spread)
            )
        }
    }

    /** Still sheen over a focused card's picture; on Lite use only the more visible edge and lift. */
    fun Modifier.premiumSheen(focused: Boolean): Modifier = if (!focused || Lite.on) this else drawWithCache {
        val sheen = Brush.linearGradient(*sheenStops, start = Offset.Zero, end = Offset(size.width, size.height))
        onDrawWithContent {
            drawContent()
            drawRect(sheen, size = size)
        }
    }

    /** Edge width: thin light rim instead of the 3 dp white frame. */
    val edgeWidth: Dp = 1.dp
}

package com.midotheeng.tally

import android.content.Context
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * One set of colours for the whole app. [hero]: the big card, bright corner to dark corner. [glowA]/[glowB]: its two lights.
 * [ringA] to [ringB]: day-to-day part of the ring; [second]: the rest of it. [ink]: buttons and links. [tint]: soft card.
 */
class Palette(
    val name: String, val hero: List<Color>, val glowA: Color, val glowB: Color, val ringA: Color, val ringB: Color,
    val second: Color, val onHero: Color, val ink: Color, val deep: Color, val paper: Color, val tint: Color,
    /** Colour of the band behind cards (Investments header); soft tint when not set. */
    val band: Color = tint,
)

val PALETTES = listOf(
    // Cream page, orange accent, lavender bands: the look from the design video.
    Palette("Warm", listOf(Color(0xFFFF9459), Color(0xFFF26B2C), Color(0xFF9C3A12)), Color(0xFFFFD66B), Color(0xFF8E7CF6),
        Color(0xFFFFD27A), Color(0xFFFF7A3D), Color(0xFFB9C0F8), Color(0xFFFFE6D8), Color(0xFFF26B2C), Color(0xFF221E1B),
        Color(0xFFF7F3EC), Color(0xFFEFEAE2), band = Color(0xFFB3BCF6)),
    Palette("Sunset", listOf(Color(0xFFD9486A), Color(0xFF7A2468), Color(0xFF26103F)), Color(0xFFFF9A4D), Color(0xFF7B3FF2),
        Color(0xFFFFE08A), Color(0xFFFFB03A), Color(0xFFFF8FB8), Color(0xFFF6D3E0), Color(0xFFA82A66), Color(0xFF2B1242), Color(0xFFFBF4F5), Color(0xFFFFE1DC)),
    Palette("Aurora", listOf(Color(0xFF3D4FE0), Color(0xFF2B2A8F), Color(0xFF0D1140)), Color(0xFF2FE6C0), Color(0xFFB04BFF),
        Color(0xFF9BFFD6), Color(0xFF2FE0B4), Color(0xFFB79BFF), Color(0xFFD0D6FF), Color(0xFF3B3FC4), Color(0xFF12154D), Color(0xFFF3F4FC), Color(0xFFDDE3FF)),
    Palette("Ocean", listOf(Color(0xFF1583B8), Color(0xFF0B4A86), Color(0xFF061B44)), Color(0xFF37E0E0), Color(0xFF3E6BFF),
        Color(0xFFFFE59A), Color(0xFFFFC24D), Color(0xFF6FE3F2), Color(0xFFCBE6F7), Color(0xFF0B5C97), Color(0xFF07204D), Color(0xFFF1F6FA), Color(0xFFD5EEF8)),
    Palette("Rose", listOf(Color(0xFFC04E7C), Color(0xFF8A2F5C), Color(0xFF3F1533)), Color(0xFFFFC3B0), Color(0xFFE05A9B),
        Color(0xFFFFE6D6), Color(0xFFFFBFA6), Color(0xFFFF8DB4), Color(0xFFFADCE6), Color(0xFFA8386A), Color(0xFF431736), Color(0xFFFCF5F6), Color(0xFFFADFE7)),
    Palette("Emerald", listOf(Color(0xFF0F7A58), Color(0xFF0C4632), Color(0xFF06261C)), Color(0xFFC9F56B), Color(0xFF4CC9A0),
        Color(0xFFE2FF9C), Color(0xFFB6EE4B), Color(0xFF4CC9A0), Color(0xFFC3DCD0), Color(0xFF0C5A40), Color(0xFF06261C), Color(0xFFF1F5F1), Color(0xFFD9F2E3)),
    Palette("Midnight", listOf(Color(0xFF3A3D4A), Color(0xFF1C1E27), Color(0xFF0B0C11)), Color(0xFFE8B75A), Color(0xFF5566A8),
        Color(0xFFFFE3A3), Color(0xFFE0A63E), Color(0xFF93A2DC), Color(0xFFCFD2DC), Color(0xFF2A2D3A), Color(0xFF12131A), Color(0xFFF5F4F1), Color(0xFFF3E6CB)),
)

/** The chosen colours. Everything that draws reads this, so a change shows at once everywhere. */
object Colours {
    var now by mutableStateOf(PALETTES[0])
        private set

    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences("look", Context.MODE_PRIVATE)
    fun load(ctx: Context) {
        val p = prefs(ctx)
        // One-time: switch to the new Warm look (the palette picker can still change it after).
        if (!p.getBoolean("warm_v1", false)) p.edit().putString("palette", "Warm").putBoolean("warm_v1", true).apply()
        val n = p.getString("palette", null)
        now = PALETTES.firstOrNull { it.name == n } ?: PALETTES[0]
    }
    fun set(ctx: Context, p: Palette) { now = p; prefs(ctx).edit().putString("palette", p.name).apply() }
}

/** The hero's still picture of light, at any size. */
internal fun DrawScope.heroLight(p: Palette) {
    drawRect(Brush.linearGradient(p.hero, Offset.Zero, Offset(size.width, size.height)))
    drawRect(Brush.radialGradient(listOf(p.glowA.copy(alpha = 0.55f), Color.Transparent), Offset(size.width, 0f), size.width * 0.75f))
    drawRect(Brush.radialGradient(listOf(p.glowB.copy(alpha = 0.40f), Color.Transparent), Offset(0f, size.height), size.width * 0.85f))
}

/** Pick the colours: each choice is a small picture of the home card, and the app changes as you tap. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ColoursSheet(onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    ModalBottomSheet(
        onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Card,
        shape = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp), scrimColor = Color.Black.copy(alpha = 0.12f),
        dragHandle = { BottomSheetDefaults.DragHandle(color = Track) },
    ) {
        Column(Modifier.padding(start = 20.dp, end = 20.dp, bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("Colours", fontSize = 24.sp, fontWeight = FontWeight.ExtraBold)
            PALETTES.chunked(3).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    row.forEach { p -> Swatch(p, p === Colours.now, Modifier.weight(1f)) { Colours.set(ctx, p) } }
                }
            }
        }
    }
}

@Composable
private fun Swatch(p: Palette, chosen: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val edge by animateColorAsState(if (chosen) p.ink else Color.Transparent, label = "edge")
    Column(modifier.tappable(RoundedCornerShape(24.dp), Color.Transparent, onClick), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.fillMaxWidth().border(3.dp, edge, RoundedCornerShape(24.dp)).padding(6.dp)) {
            Box(Modifier.fillMaxWidth().height(92.dp).clip(RoundedCornerShape(18.dp)).drawBehind { heroLight(p) }, Alignment.Center) {
                Canvas(Modifier.size(50.dp)) {
                    drawArc(Color.White.copy(alpha = 0.16f), 0f, 360f, false, style = Stroke(6.dp.toPx()))
                    drawArc(p.second, -90f, 230f, false, style = Stroke(6.dp.toPx(), cap = StrokeCap.Round))
                    drawArc(p.ringB, -90f, 130f, false, style = Stroke(6.dp.toPx(), cap = StrokeCap.Round))
                }
            }
        }
        Text(p.name, Modifier.padding(bottom = 6.dp), fontSize = 14.sp, fontWeight = if (chosen) FontWeight.Bold else FontWeight.Medium)
    }
}

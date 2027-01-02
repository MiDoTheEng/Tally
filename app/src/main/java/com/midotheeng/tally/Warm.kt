package com.midotheeng.tally

import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/* The warm design: square action tiles, a floating pill bar, a cheerful "done" screen, and a band with a card. */

/** A square tile: the main one is filled with the accent colour. */
@Composable
internal fun ActionTile(label: String, @DrawableRes icon: Int, main: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Column(
        modifier.height(84.dp).tappable(RoundedCornerShape(24.dp), if (main) Ink else Tint, onClick).padding(10.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        Glyph(icon, null, if (main) Color.White else Body, 22.dp)
        Text(label, Modifier.padding(top = 8.dp), color = if (main) Color.White else Body, fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

internal class Tab(val id: String, val label: String, @DrawableRes val icon: Int)

internal val TABS = listOf(
    Tab("home", "Home", R.drawable.i_house), Tab("spends", "Activity", R.drawable.i_calendar),
    Tab("invest", "Invest", R.drawable.i_trending_up), Tab("plan", "Plan", R.drawable.i_settings_2),
)

/** The floating pill at the bottom; the open tab sits in a filled circle-pill. */
@Composable
internal fun BottomBar(current: String, onPick: (String) -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier.navigationBarsPadding().padding(horizontal = 20.dp, vertical = 12.dp).fillMaxWidth()
            .shadow(18.dp, CircleShape, ambientColor = Color.Black.copy(alpha = 0.10f), spotColor = Color.Black.copy(alpha = 0.12f))
            .clip(CircleShape).background(Card).padding(6.dp),
        horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically,
    ) {
        TABS.forEach { t ->
            val on = t.id == current
            val bg by animateColorAsState(if (on) Ink else Color.Transparent, tween(250), label = "tab")
            val fg by animateColorAsState(if (on) Color.White else Muted, tween(250), label = "tabText")
            Column(
                Modifier.weight(1f).height(58.dp).tappable(CircleShape, bg) { onPick(t.id) },
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
            ) {
                Glyph(t.icon, null, fg, 20.dp)
                Text(t.label, color = fg, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            }
        }
    }
}

/* ---------------------------------------------------------------- Done screen */

/** [spend]: shows the payment card instead of the coin. */
internal class Done(val title: String, val amount: String, val value: Double, val note: String, val spend: Txn? = null)

/** Set this to show the "done" screen over everything. */
internal object Celebration { var now by mutableStateOf<Done?>(null) }

@Composable
internal fun DoneScreen() {
    val d = Celebration.now
    AnimatedVisibility(
        d != null,
        enter = fadeIn(tween(200)) + slideInVertically(tween(380, easing = Smooth)) { it / 5 },
        exit = fadeOut(tween(200)) + slideOutVertically(tween(300, easing = Smooth)) { it / 6 },
    ) {
        val shown = remember { d } ?: return@AnimatedVisibility
        BackHandler { Celebration.now = null }
        val pop = remember { Animatable(0.4f) }
        val turn = remember { Animatable(-25f) }
        LaunchedEffect(Unit) {
            pop.animateTo(1f, spring(dampingRatio = 0.45f, stiffness = 260f))
        }
        LaunchedEffect(Unit) { turn.animateTo(0f, tween(900, easing = Smooth)) }
        val accent = Ink
        val deep = Deep
        val page = Paper
        Column(Modifier.fillMaxSize().background(page)) {
            Box(Modifier.fillMaxWidth().weight(1.15f).drawBehind {
                drawRect(accent)
                // The page curves up into the colour, like a hill.
                drawOval(page, Offset(-size.width * 0.3f, size.height * 0.84f), Size(size.width * 1.6f, size.height * 0.5f))
            }, Alignment.Center) {
                if (shown.spend != null) BankCard(shown.spend, Modifier.padding(start = 34.dp, end = 34.dp, bottom = 24.dp).widthIn(max = 360.dp).fillMaxWidth())
                else Canvas(Modifier.size(260.dp).graphicsLayer { scaleX = pop.value; scaleY = pop.value }) { coin(deep, turn.value) }
            }
            Column(
                Modifier.fillMaxWidth().weight(1f).padding(horizontal = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(shown.title, Modifier.padding(top = 12.dp), fontSize = 22.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
                Box(Modifier.padding(vertical = 6.dp)) { RollingText(shown.amount, shown.value, 46.sp, Body, FontWeight.ExtraBold) }
                Text(shown.note, color = Muted, fontSize = 14.sp, textAlign = TextAlign.Center)
                Spacer(Modifier.weight(1f))
                Box(
                    Modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = 16.dp).height(58.dp)
                        .tappable(RoundedCornerShape(29.dp), deep) { Celebration.now = null },
                    Alignment.Center,
                ) { Text("Done", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold) }
            }
        }
    }
}

/** A gold coin with a tick, a dotted ring and two sparkles. */
private fun DrawScope.coin(line: Color, turn: Float) {
    val c = Offset(size.width / 2, size.height / 2)
    val r = size.minDimension * 0.24f
    val w = 4.dp.toPx()
    drawCircle(Color.White.copy(alpha = 0.75f), r * 1.75f, c,
        style = Stroke(3.dp.toPx(), cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(1f, 11.dp.toPx()))))
    drawCircle(Color.White.copy(alpha = 0.18f), r * 1.35f, c)
    drawCircle(Color(0xFFFFD66B), r, c)
    drawCircle(line, r, c, style = Stroke(w))
    drawCircle(line.copy(alpha = 0.35f), r * 0.78f, c, style = Stroke(2.dp.toPx()))
    val tick = Path().apply {
        moveTo(c.x - r * 0.38f, c.y + r * 0.02f); lineTo(c.x - r * 0.08f, c.y + r * 0.30f); lineTo(c.x + r * 0.40f, c.y - r * 0.28f)
    }
    drawPath(tick, line, style = Stroke(9.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    fun spark(x: Float, y: Float, s: Float) {
        val p = Path().apply {
            moveTo(x, y - s); quadraticTo(x, y, x + s, y); quadraticTo(x, y, x, y + s)
            quadraticTo(x, y, x - s, y); quadraticTo(x, y, x, y - s); close()
        }
        drawPath(p, Color(0xFFFFF1B8))
        drawPath(p, line, style = Stroke(3.dp.toPx(), join = StrokeJoin.Round))
    }
    rotateAround(turn, c) {
        spark(c.x - r * 1.55f, c.y - r * 1.25f, r * 0.34f)
        spark(c.x + r * 1.5f, c.y - r * 1.5f, r * 0.42f)
        spark(c.x + r * 1.7f, c.y + r * 0.9f, r * 0.22f)
    }
}

private inline fun DrawScope.rotateAround(deg: Float, pivot: Offset, block: DrawScope.() -> Unit) {
    drawContext.transform.rotate(deg, pivot)
    block()
    drawContext.transform.rotate(-deg, pivot)
}

/* ---------------------------------------------------------------- Band with a card */

/** A coloured band with a card in it (Investments). The card has the palette's light, a sun and two hills. */
@Composable
internal fun BandCard(header: @Composable () -> Unit, card: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(34.dp)).background(Colours.now.band).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        header()
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp)).drawBehind {
                heroLight(Colours.now)
                drawCircle(Color(0xFFFFD66B).copy(alpha = 0.9f), size.height * 0.2f, Offset(size.width * 0.82f, size.height * 0.32f))
                drawOval(Color.Black.copy(alpha = 0.16f), Offset(-size.width * 0.15f, size.height * 0.66f), Size(size.width * 0.85f, size.height * 0.7f))
                drawOval(Color.Black.copy(alpha = 0.26f), Offset(size.width * 0.38f, size.height * 0.74f), Size(size.width * 0.9f, size.height * 0.6f))
            }.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp), content = card,
        )
    }
}

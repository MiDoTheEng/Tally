package com.midotheeng.tally

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit

/*
 * The app's one motion style. Everything here runs only when something changes and then stops: nothing loops,
 * so an idle screen draws nothing. Android's "remove animations" setting turns all of it off.
 */

/** Quick start, long soft landing. */
val Smooth = CubicBezierEasing(0.2f, 0f, 0f, 1f)

/** Remembers the last value so a change knows which way it went. */
private class Last(var v: Double)

/**
 * A number whose digits roll to their new value: up when it grows, down when it shrinks.
 * Digits are matched by place (units with units), and anything before the first digit ("AED ") stays still.
 */
@Composable
fun RollingText(text: String, value: Double, fontSize: TextUnit, color: Color, fontWeight: FontWeight = FontWeight.Bold) {
    val style = LocalTextStyle.current.merge(
        TextStyle(fontSize = fontSize, fontWeight = fontWeight, color = color, fontFeatureSettings = "tnum")
    )
    val last = remember { Last(value) }
    val up = remember(value) { (value >= last.v).also { last.v = value } }
    val opened = remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { opened.value = true }

    val start = text.indexOfFirst { it.isDigit() }.coerceAtLeast(0)
    val point = text.indexOf('.', start).let { if (it < 0) text.length else it }
    // Every place seen so far, left to right, with its latest character (a place that left keeps its last one).
    val seen = remember { java.util.TreeMap<Int, Char>(reverseOrder<Int>()) }
    for (i in start until text.length) seen[point - i] = text[i]
    val chars = seen.entries.map { it.key to it.value }

    // Digits always read left to right, also when the phone is in Arabic.
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Row(Modifier.clearAndSetSemantics { contentDescription = text }) {
            if (start > 0) Text(text.substring(0, start), style = style, maxLines = 1, softWrap = false)
            for ((place, char) in chars) key(place) {
                // Places that come or go (999 <-> 1,000) open and fold away instead of popping.
                val shown = remember { MutableTransitionState(!opened.value) }
                shown.targetState = place in point - text.length + 1..point - start
                AnimatedVisibility(
                    shown,
                    enter = fadeIn(tween(250)) + expandHorizontally(tween(350, easing = Smooth)),
                    exit = fadeOut(tween(150)) + shrinkHorizontally(tween(300, easing = Smooth)),
                ) {
                    AnimatedContent(
                        targetState = char,
                        transitionSpec = {
                            val slide = spring<IntOffset>(dampingRatio = 0.85f, stiffness = 260f)
                            val dir = if (up) 1 else -1
                            (slideInVertically(slide) { it * dir } + fadeIn(tween(200)))
                                .togetherWith(slideOutVertically(slide) { -it * dir } + fadeOut(tween(200)))
                        },
                        label = "digit",
                    ) { c -> Text(c.toString(), style = style, maxLines = 1, softWrap = false) }
                }
            }
        }
    }
}

/** Sinks slightly while pressed and springs back. */
@Composable
fun Modifier.pressScale(source: InteractionSource, to: Float = 0.97f): Modifier {
    val pressed by source.collectIsPressedAsState()
    val s = animateFloatAsState(if (pressed) to else 1f, spring(dampingRatio = 0.55f, stiffness = 500f), label = "press")
    return graphicsLayer { scaleX = s.value; scaleY = s.value }
}

/** A tappable card: press spring, shape, colour, ripple. */
@Composable
fun Modifier.tappable(shape: Shape, color: Color, onClick: () -> Unit): Modifier {
    val source = remember { MutableInteractionSource() }
    return pressScale(source).clip(shape).background(color).clickable(source, LocalIndication.current, onClick = onClick)
}

/** An empty circle that pops into a filled check. */
@Composable
fun Tick(done: Boolean, modifier: Modifier = Modifier) {
    AnimatedContent(
        targetState = done, modifier = modifier,
        transitionSpec = {
            (scaleIn(spring(dampingRatio = 0.5f, stiffness = 400f), initialScale = 0.3f) + fadeIn(tween(120)))
                .togetherWith(fadeOut(tween(120)))
        },
        label = "tick",
    ) { d ->
        Box(
            Modifier.size(24.dp).clip(CircleShape).background(if (d) Ink else Color.Transparent)
                .border(2.dp, if (d) Ink else Color(0xFFC9D3CC), CircleShape),
            Alignment.Center,
        ) { if (d) Glyph(R.drawable.i_check, "Done", Color.White, 14.dp) }
    }
}

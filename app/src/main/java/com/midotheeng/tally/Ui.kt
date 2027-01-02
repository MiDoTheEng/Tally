package com.midotheeng.tally

import androidx.annotation.DrawableRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

/* The look: a pale page, white cards, one glowing hero, and a colour for each category. The colours are in Colours.kt. */

internal val Ink get() = Colours.now.ink
internal val Deep get() = Colours.now.deep
internal val Lime get() = Colours.now.ringB
internal val Mint get() = Colours.now.second
internal val Paper get() = Colours.now.paper
internal val Soft get() = Colours.now.paper
internal val Tint get() = Colours.now.tint
internal val Card = Color(0xFFFFFFFF)
internal val Body = Color(0xFF1A1620)
internal val Muted = Color(0xFF6A6672)
internal val Warn = Color(0xFFD0342C)
internal val Track = Color(0xFFEAE8ED)

@OptIn(ExperimentalTextApi::class)
private fun figtree(w: Int) = Font(R.font.figtree, FontWeight(w), variationSettings = FontVariation.Settings(FontVariation.weight(w)))
private val Figtree = FontFamily(figtree(400), figtree(500), figtree(600), figtree(700), figtree(800))

@Composable
internal fun SpentTheme(page: Boolean = true, content: @Composable () -> Unit) {
    val base = Typography()
    fun TextStyle.f() = copy(fontFamily = Figtree, letterSpacing = 0.sp)
    MaterialTheme(
        colorScheme = lightColorScheme(
            primary = Ink, onPrimary = Color.White, background = Paper, surface = Card, onSurface = Body, onBackground = Body,
            secondaryContainer = Tint, onSecondaryContainer = Ink, surfaceContainerLow = Card, surfaceContainer = Card,
        ),
        typography = base.copy(
            bodyLarge = base.bodyLarge.f().copy(lineHeight = 21.sp), bodyMedium = base.bodyMedium.f(), bodySmall = base.bodySmall.f(),
            labelLarge = base.labelLarge.f().copy(fontWeight = FontWeight.SemiBold), labelMedium = base.labelMedium.f(), labelSmall = base.labelSmall.f(),
            titleLarge = base.titleLarge.f(), titleMedium = base.titleMedium.f(), headlineSmall = base.headlineSmall.f(),
        ),
    ) {
        // The payment card floats over other apps, so it has no page behind it.
        if (page) Surface(Modifier.fillMaxSize(), color = Paper, contentColor = Body, content = content) else content()
    }
}

/* ---------------------------------------------------------------- Category look */

internal class Look(@DrawableRes val icon: Int, val color: Color)

private val spare = listOf(Color(0xFF7A5AF8), Color(0xFF0E9384), Color(0xFFDD2590), Color(0xFF4E5BA6), Color(0xFFCA8504))

/** An icon and a colour from the category's name, so renamed and new categories get one too. */
internal fun look(name: String): Look {
    val n = name.lowercase()
    fun has(vararg w: String) = w.any { n.contains(it) }
    return when {
        has("food", "grocer", "restaurant", "coffee", "أكل", "طعام") -> Look(R.drawable.i_utensils, Color(0xFFFF7A45))
        has("fuel", "salik", "petrol", "transport", "taxi", "بنزين") -> Look(R.drawable.i_fuel, Color(0xFF2F8CFF))
        has("phone", "internet", "mobile", "etisalat", "du ") -> Look(R.drawable.i_smartphone, Color(0xFF8B5CF6))
        has("upkeep", "repair", "maint", "service") -> Look(R.drawable.i_wrench, Color(0xFF12B5A6))
        has("shop", "cloth") -> Look(R.drawable.i_shopping_bag, Color(0xFFF43F8E))
        has("rent", "home", "house", "إيجار") -> Look(R.drawable.i_house, Color(0xFF22B573))
        has("loan", "bank", "card") -> if (has("car")) Look(R.drawable.i_car, Color(0xFF4C6FFF)) else Look(R.drawable.i_landmark, Color(0xFF4C6FFF))
        has("car") -> Look(R.drawable.i_car, Color(0xFF4C6FFF))
        has("transfer", "egypt", "family", "send") -> Look(R.drawable.i_send, Color(0xFF06AED4))
        has("invest", "gold", "stock") -> Look(R.drawable.i_trending_up, Color(0xFF10B981))
        has("saving") -> Look(R.drawable.i_piggy_bank, Color(0xFFFF5FA2))
        has("health", "medic", "doctor", "pharm") -> Look(R.drawable.i_heart_pulse, Color(0xFFF0445A))
        has("travel", "flight", "trip") -> Look(R.drawable.i_plane, Color(0xFF2F8CFF))
        has("gift") -> Look(R.drawable.i_gift, Color(0xFFF43F8E))
        has("school", "study", "course") -> Look(R.drawable.i_graduation_cap, Color(0xFF8B5CF6))
        has("subscri") -> Look(R.drawable.i_repeat, Color(0xFF8B5CF6))
        else -> Look(R.drawable.i_tag, if (name == OTHER) Color(0xFF8A8594) else spare[Math.floorMod(n.hashCode(), spare.size)])
    }
}

@Composable
internal fun Glyph(@DrawableRes id: Int, label: String?, tint: Color, size: Dp = 22.dp) =
    Icon(painterResource(id), label, Modifier.size(size), tint)

/** The coloured icon tile of a category. */
@Composable
internal fun CatTile(name: String, size: Dp = 44.dp, round: Boolean = false) {
    val l = look(name)
    Box(Modifier.size(size).clip(if (round) CircleShape else RoundedCornerShape(size * 0.34f))
        .background(Brush.linearGradient(listOf(lerp(l.color, Color.White, 0.22f), l.color))), Alignment.Center) {
        Glyph(l.icon, null, Color.White, size * 0.5f)
    }
}

/* ---------------------------------------------------------------- Building blocks */

internal val CardShape = RoundedCornerShape(26.dp)

@Composable
internal fun Section(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(CardShape).background(Card).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        content = content,
    )
}

@Composable
internal fun Heading(text: String, modifier: Modifier = Modifier) =
    Text(text, modifier, fontWeight = FontWeight.Bold, fontSize = 18.sp)

/** Round icon button on the page. */
@Composable
internal fun RoundButton(@DrawableRes icon: Int, label: String, onClick: () -> Unit) {
    Box(Modifier.size(46.dp).tappable(CircleShape, Tint, onClick), Alignment.Center) { Glyph(icon, label, Body, 20.dp) }
}

/** Back arrow, title and an optional action: the top of every inner screen. */
@Composable
internal fun ScreenHeader(title: String, onBack: () -> Unit, action: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        RoundButton(R.drawable.i_chevron_left, "Back", onBack)
        Text(title, Modifier.weight(1f).padding(start = 14.dp), fontSize = 26.sp, fontWeight = FontWeight.ExtraBold)
        action()
    }
}

/** A bar that fills from empty each time the app is opened ([filled]) and glides to new values after that. */
@Composable
internal fun Bar(fraction: Float, over: Boolean, color: Color = Ink, filled: Boolean = true) {
    val f = animateFloatAsState(
        if (filled) fraction.coerceIn(0f, 1f) else 0f,
        if (filled) tween(900, easing = Smooth) else snap(), label = "bar",
    )
    val c = animateColorAsState(if (over) Warn else color, tween(400), label = "barColor")
    // Read only while drawing, so a moving bar redraws itself and nothing else.
    Box(Modifier.fillMaxWidth().height(8.dp).clip(CircleShape).background(Track).drawBehind {
        val w = size.width * f.value
        if (w > 0f) drawRoundRect(
            c.value, topLeft = Offset(if (layoutDirection == LayoutDirection.Rtl) size.width - w else 0f, 0f),
            size = Size(w, size.height), cornerRadius = CornerRadius(size.height / 2),
        )
    })
}

/** Cards rise into place one after the other, only the first time a screen is shown. */
@Composable
internal fun Modifier.rise(order: Int, play: Boolean): Modifier {
    val p = remember { Animatable(if (play) 0f else 1f) }
    LaunchedEffect(Unit) { p.animateTo(1f, tween(600, delayMillis = order * 80, easing = Smooth)) }
    return graphicsLayer { alpha = p.value; translationY = (1f - p.value) * 60.dp.toPx() }
}

/** A choice chip: fills with colour and springs when picked. */
@Composable
internal fun Pill(selected: Boolean, onClick: () -> Unit, label: @Composable () -> Unit) {
    val bg by animateColorAsState(if (selected) Ink else Soft, tween(220), label = "pill")
    val fg by animateColorAsState(if (selected) Color.White else Body, tween(220), label = "pillText")
    Box(Modifier.padding(vertical = 4.dp).tappable(CircleShape, bg, onClick).padding(horizontal = 16.dp, vertical = 11.dp)) {
        CompositionLocalProvider(LocalContentColor provides fg) {
            ProvideTextStyle(MaterialTheme.typography.labelLarge, label)
        }
    }
}

/** A category choice with its icon; takes the category's colour when picked. */
@Composable
internal fun CatPill(name: String, selected: Boolean, onClick: () -> Unit) {
    val l = look(name)
    val bg by animateColorAsState(if (selected) lerp(l.color, Color.Black, 0.12f) else Soft, tween(220), label = "cat")
    val fg by animateColorAsState(if (selected) Color.White else Body, tween(220), label = "catText")
    Row(
        Modifier.padding(vertical = 4.dp).tappable(CircleShape, bg, onClick).padding(start = 12.dp, end = 16.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Glyph(l.icon, null, if (selected) Color.White else l.color, 18.dp)
        Text(name, Modifier.padding(start = 8.dp), color = fg, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** Soft filled text box. */
@Composable
internal fun Field(
    value: String, onValueChange: (String) -> Unit, modifier: Modifier = Modifier,
    label: @Composable (() -> Unit)? = null, singleLine: Boolean = false,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
) {
    TextField(
        value, onValueChange, modifier, label = label, singleLine = singleLine, keyboardOptions = keyboardOptions,
        shape = RoundedCornerShape(18.dp),
        colors = TextFieldDefaults.colors(
            focusedContainerColor = Tint, unfocusedContainerColor = Soft,
            focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
            unfocusedLabelColor = Muted,
        ),
    )
}

/** The big main button. */
@Composable
internal fun MainButton(text: String, enabled: Boolean = true, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    Button(
        onClick, Modifier.fillMaxWidth().height(56.dp).pressScale(source), enabled = enabled, interactionSource = source,
        shape = RoundedCornerShape(20.dp),
    ) { Text(text, fontSize = 17.sp, fontWeight = FontWeight.Bold) }
}

/** Every form slides up from the bottom; Save stays in reach above the keyboard. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FormSheet(
    title: String, enabled: Boolean, onDismiss: () -> Unit, onSave: () -> Unit, content: @Composable ColumnScope.() -> Unit,
) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    var saving by remember { mutableStateOf(false) }
    ModalBottomSheet(
        onDismissRequest = onDismiss, sheetState = sheet, containerColor = Card,
        shape = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp),
        dragHandle = { BottomSheetDefaults.DragHandle(color = Track) },
    ) {
        Column(Modifier.padding(horizontal = 20.dp).imePadding()) {
            Text(title, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold)
            Column(
                Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp), content = content,
            )
            MainButton("Save", enabled) {
                if (saving) return@MainButton
                saving = true
                // Slide away first, so the change behind it is seen.
                scope.launch { sheet.hide() }.invokeOnCompletion { onSave() }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

/** The + button: springs when pressed. */
@Composable
internal fun AddButton(label: String, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    ExtendedFloatingActionButton(
        onClick = onClick, modifier = Modifier.pressScale(source, 0.9f).height(60.dp),
        containerColor = Deep, contentColor = Color.White, interactionSource = source, shape = RoundedCornerShape(22.dp),
    ) {
        Glyph(R.drawable.i_plus, null, Lime)
        Text(label, Modifier.padding(start = 10.dp), fontSize = 16.sp, fontWeight = FontWeight.Bold)
    }
}

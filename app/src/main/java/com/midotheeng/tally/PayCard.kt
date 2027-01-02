package com.midotheeng.tally

import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.PixelFormat
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.view.Gravity
import android.view.WindowManager
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * The card that comes up over whatever is on the screen when a payment is logged (from the bottom: the phone's own
 * notification takes the top).
 * It exists only for the few seconds it is shown: no service of its own, nothing running in between.
 */
internal object PayCard {
    private const val FRESH = 5 * 60_000L          // an older payment found while catching up gets no card
    private const val WAIT = 30 * 60_000L          // paid with the phone locked: shown at the next unlock, within this time
    private val main = Handler(Looper.getMainLooper())
    private class Show(val t: Txn, val from: String)
    private val queue = ArrayDeque<Show>()
    private var showing = false
    private var unlock: BroadcastReceiver? = null

    /** "Display over other apps" is allowed. Refreshed each time Spent comes to the front. */
    var allowed by mutableStateOf(false)
        private set

    fun refresh(ctx: Context) { allowed = Settings.canDrawOverlays(ctx) }

    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences("look", Context.MODE_PRIVATE)
    fun isOn(ctx: Context) = prefs(ctx).getBoolean("pay_card", true)
    fun turn(ctx: Context, on: Boolean) = prefs(ctx).edit().putBoolean("pay_card", on).apply()

    fun openPermission(ctx: Context) {
        runCatching { ctx.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + ctx.packageName))) }
            .onFailure { runCatching { ctx.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION)) } }
    }

    /** A payment was just logged from a notification; [title] is its title (the bank's name in an SMS). */
    fun paid(ctx: Context, t: Txn, title: String) {
        if (isOn(ctx) && abs(System.currentTimeMillis() - t.time) < FRESH) show(ctx, t, title)
    }

    fun show(ctx: Context, t: Txn, title: String = "") {
        val app = ctx.applicationContext
        main.post {
            if (!Settings.canDrawOverlays(app)) return@post
            if (queue.size < 3) queue.addLast(Show(t, sourceName(t, title)))
            next(app)
        }
    }

    private fun next(app: Context) {
        if (showing || queue.isEmpty()) return
        val locked = app.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == true
        val awake = app.getSystemService(PowerManager::class.java)?.isInteractive != false
        if (locked || !awake) { waitForUnlock(app); return }
        queue.removeAll { System.currentTimeMillis() - it.t.time > WAIT }
        val s = queue.removeFirstOrNull() ?: return
        showing = true
        if (!runCatching { put(app, s.t, s.from) }.isSuccess) showing = false
    }

    private fun waitForUnlock(app: Context) {
        if (unlock != null) return
        val r = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                runCatching { app.unregisterReceiver(this) }
                unlock = null
                main.postDelayed({ next(app) }, 400)
            }
        }
        unlock = r
        app.registerReceiver(r, IntentFilter(Intent.ACTION_USER_PRESENT))
    }

    private fun put(app: Context, t: Txn, from: String) {
        Store.load(app)
        Colours.load(app)
        val wm = app.getSystemService(WindowManager::class.java)
        val owner = WindowOwner()
        val view = ComposeView(app)
        view.setViewTreeLifecycleOwner(owner)
        view.setViewTreeSavedStateRegistryOwner(owner)
        fun gone() {
            if (!showing) return
            showing = false
            owner.end()
            runCatching { wm.removeView(view) }
            main.postDelayed({ next(app) }, 250)
        }
        view.setContent {
            SpentTheme(page = false) {
                DroppingCard(t, from, onGone = { main.post { gone() } }, onOpen = {
                    runCatching {
                        app.startActivity(Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP))
                    }
                })
            }
        }
        // Takes touches only on itself and never the keyboard, so the app behind keeps working.
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT,
        ).apply { gravity = Gravity.BOTTOM; title = "Spent payment card" }
        owner.start()
        wm.addView(view, lp)
        main.postDelayed({ gone() }, 12_000)   // whatever happens, it never stays
    }

    private class WindowOwner : LifecycleOwner, SavedStateRegistryOwner {
        private val reg = LifecycleRegistry(this)
        private val saved = SavedStateRegistryController.create(this)
        override val lifecycle: Lifecycle get() = reg
        override val savedStateRegistry get() = saved.savedStateRegistry
        fun start() { saved.performRestore(null); reg.currentState = Lifecycle.State.RESUMED }
        fun end() { reg.currentState = Lifecycle.State.DESTROYED }
    }
}

/* ---------------------------------------------------------------- What it looks like */

/** True once the first frames are really on the screen, so a slow start never eats the animation. */
@Composable
private fun rememberDrawn(): Boolean {
    var drawn by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { repeat(3) { withFrameNanos { } }; drawn = true }
    return drawn
}

/** Comes up, plays, and slides away. Tap opens Spent, a push down sends it off. */
@Composable
private fun DroppingCard(t: Txn, from: String, onGone: () -> Unit, onOpen: () -> Unit) {
    val y = remember { Animatable(1.1f) }
    val scope = rememberCoroutineScope()
    var leaving by remember { mutableStateOf(false) }
    suspend fun leave() {
        if (leaving) return
        leaving = true
        y.animateTo(1.15f, tween(320, easing = Smooth))
        onGone()
    }
    val drawn = rememberDrawn()
    LaunchedEffect(drawn) { if (drawn) y.animateTo(0f, spring(dampingRatio = 0.68f, stiffness = 170f)) }
    LaunchedEffect(drawn) { if (drawn) { delay(5200); leave() } }
    var drag by remember { mutableFloatStateOf(0f) }
    Column(
        Modifier.fillMaxWidth().graphicsLayer { translationY = y.value * size.height + drag }
            .draggable(rememberDraggableState { drag = (drag + it).coerceAtLeast(0f) }, Orientation.Vertical,
                onDragStopped = { if (drag > 60f) scope.launch { leave() } else drag = 0f })
            .padding(start = 16.dp, end = 16.dp, top = 40.dp, bottom = 40.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        BankCard(t, Modifier.widthIn(max = 400.dp).fillMaxWidth(), from) { onOpen(); scope.launch { leave() } }
        LeftStrip(t, Modifier.widthIn(max = 400.dp).fillMaxWidth())
    }
}

/** A payment card in the app's colours: flips to its front, the waves beat twice, light runs over it, the amount rolls, and it ticks. */
@Composable
internal fun BankCard(t: Txn, modifier: Modifier = Modifier, from: String = "Spent", onClick: (() -> Unit)? = null) {
    val turn = remember { Animatable(-200f) }
    val waves = remember { Animatable(0f) }
    val light = remember { Animatable(0f) }
    val tick = remember { Animatable(0f) }
    var counted by remember { mutableStateOf(false) }
    val drawn = rememberDrawn()
    LaunchedEffect(drawn) {
        if (!drawn) return@LaunchedEffect
        launch { turn.animateTo(0f, spring(dampingRatio = 0.72f, stiffness = 60f)) }
        launch { delay(650); counted = true; light.animateTo(1f, tween(900, easing = Smooth)) }
        launch { delay(600); repeat(2) { waves.snapTo(0f); waves.animateTo(1f, tween(620)) } }
        launch { delay(1650); tick.animateTo(1f, spring(dampingRatio = 0.45f, stiffness = 320f)) }
    }

    val shape = RoundedCornerShape(26.dp)
    val p = Colours.now
    Box(
        modifier.graphicsLayer { rotationY = turn.value; cameraDistance = 16f * density }
            .aspectRatio(1.586f)                     // the real proportions of a bank card
            .shadow(18.dp, shape).clip(shape)
            .drawBehind { heroLight(p) }
            .drawWithContent {
                drawContent()
                val x = light.value
                if (x > 0f && x < 1f) {
                    val w = size.width * 0.45f
                    val at = -w + (size.width + 2 * w) * x
                    drawRect(Brush.linearGradient(listOf(Color.Transparent, Color.White.copy(alpha = 0.38f), Color.Transparent),
                        Offset(at, 0f), Offset(at + w, size.height * 0.5f)))
                }
            }
            .border(1.dp, Brush.linearGradient(listOf(Color.White.copy(alpha = 0.5f), Color.White.copy(alpha = 0.06f))), shape)
            .then(if (onClick != null) Modifier.tappable(shape, Color.Transparent, onClick) else Modifier),
    ) {
        val back by remember { derivedStateOf { turn.value < -90f } }
        if (back) {
            // The back: just its dark stripe, seen for a moment as it turns.
            Box(Modifier.fillMaxWidth().padding(top = 26.dp).height(44.dp).background(Color.Black.copy(alpha = 0.55f)))
        } else Column(Modifier.fillMaxSize().padding(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(from, Modifier.weight(1f), color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold)
                Canvas(Modifier.size(30.dp)) {
                    // Contactless waves, lighting one after the other.
                    for (i in 0..3) {
                        val r = size.width * (0.16f + 0.2f * i)
                        val near = 1f - (abs(waves.value * 5f - 0.5f - i)).coerceIn(0f, 1f)
                        drawArc(Color.White.copy(alpha = 0.45f + 0.55f * near), -42f, 84f, false,
                            Offset(size.width * 0.1f - r, size.height / 2 - r), Size(2 * r, 2 * r),
                            style = Stroke((2.6f + 1.4f * near).dp.toPx(), cap = StrokeCap.Round))
                    }
                }
            }
            Canvas(Modifier.padding(top = 12.dp).size(42.dp, 31.dp)) {
                val c = CornerRadius(7.dp.toPx())
                drawRoundRect(Brush.linearGradient(listOf(Color(0xFFFFE9AE), Color(0xFFD9A441))), cornerRadius = c)
                val l = Color(0xFF8A6420).copy(alpha = 0.7f)
                val s = 1.2.dp.toPx()
                drawLine(l, Offset(0f, size.height * 0.36f), Offset(size.width * 0.34f, size.height * 0.36f), s)
                drawLine(l, Offset(0f, size.height * 0.68f), Offset(size.width * 0.34f, size.height * 0.68f), s)
                drawLine(l, Offset(size.width * 0.66f, size.height * 0.36f), Offset(size.width, size.height * 0.36f), s)
                drawLine(l, Offset(size.width * 0.66f, size.height * 0.68f), Offset(size.width, size.height * 0.68f), s)
                drawRoundRect(l, Offset(size.width * 0.34f, size.height * 0.2f), Size(size.width * 0.32f, size.height * 0.62f), CornerRadius(4.dp.toPx()), style = Stroke(s))
            }
            Spacer(Modifier.weight(1f))
            Row(verticalAlignment = Alignment.Bottom) {
                Column(Modifier.weight(1f)) {
                    val v = if (counted) t.amount else 0.0
                    RollingText("AED " + money(v), v, 34.sp, Color.White, FontWeight.ExtraBold)
                    Text(t.note.ifBlank { t.category }, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Box(
                    Modifier.size(44.dp).graphicsLayer { scaleX = tick.value; scaleY = tick.value; alpha = tick.value.coerceIn(0f, 1f) }
                        .clip(CircleShape).background(Color.White), Alignment.Center,
                ) { Glyph(R.drawable.i_check, "Logged", Color(0xFF17924F), 26.dp) }
            }
        }
    }
}

/** Where it went and what that leaves: the bar moves from before this payment to after it. */
@Composable
private fun LeftStrip(t: Txn, modifier: Modifier) {
    val plan = Store.plan.value
    val line = plan.categories.firstOrNull { it.name == t.category }
    val all = Store.txns.value
    val others = all.filter { it.id != t.id && it.category == t.category && monthKey(it.time) == monthKey(t.time) }.sumOf { it.amount }
    val after = others + t.amount
    var moved by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { delay(1500); moved = true }
    Row(
        modifier.shadow(12.dp, RoundedCornerShape(24.dp)).clip(RoundedCornerShape(24.dp)).background(Card).padding(14.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        CatTile(t.category, 44.dp, round = true)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row {
                Text(if (t.review) "Which category? Tap the card" else t.category, Modifier.weight(1f), color = Body, fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (line != null) {
                    val left = line.amount - after
                    Text(if (left < 0) "${money(-left)} over" else "${money(left)} left", color = if (left < 0) Warn else Muted, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                } else Text("Paid", color = Muted, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
            if (line != null) {
                val v = if (moved) after else others
                Bar(if (line.amount > 0) (v / line.amount).toFloat() else 1f, v > line.amount, look(t.category).color)
            }
        }
    }
}

private fun sourceName(t: Txn, title: String): String {
    val s = (t.src + " " + title).lowercase()
    return when {
        t.src == Parser.WALLET -> "Google Wallet"
        s.contains("adcb") -> "ADCB"
        s.contains("adib") -> "ADIB"
        s.contains("mashreq") -> "Mashreq"
        t.auto -> "Card payment"
        else -> "Spent"
    }
}

/** On the Plan screen: turn the card on or off, allow it, and try it. */
@Composable
internal fun PayCardSettings() {
    val ctx = LocalContext.current
    var on by remember { mutableStateOf(PayCard.isOn(ctx)) }
    Section {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Heading("Card when I pay")
                Text("An animated card comes up over the screen when a payment is logged.", fontSize = 13.sp, color = Muted)
            }
            Switch(on, { on = it; PayCard.turn(ctx, it) }, colors = SwitchDefaults.colors(checkedTrackColor = Ink))
        }
        if (on) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!PayCard.allowed) Button(onClick = { PayCard.openPermission(ctx) }) { Text("Allow it") }
            else Button(onClick = {
                PayCard.show(ctx, Txn(amount = 48.5, category = Store.plan.value.categories.firstOrNull()?.name ?: OTHER, note = "Example, not saved", auto = true))
            }) { Text("Try it") }
        }
    }
}

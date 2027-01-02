package com.midotheeng.tally

import android.content.Context
import android.content.Intent
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

internal val OnHero get() = Colours.now.onHero
private val HeroShape = RoundedCornerShape(34.dp)
private val Glass = Color.White.copy(alpha = 0.09f)

/** The dark glass card: a still picture of light (nothing in it moves or redraws by itself). */
@Composable
internal fun Hero(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(HeroShape).drawBehind {
            heroLight(Colours.now)
        }.border(1.dp, Brush.linearGradient(listOf(Color.White.copy(alpha = 0.35f), Color.White.copy(alpha = 0.04f))), HeroShape)
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp), content = content,
    )
}

@Composable
internal fun HomeScreen(
    listenerOn: Boolean, listState: LazyListState, key: Int, setKey: (Int) -> Unit, filled: Boolean, rise: Boolean,
    salaryOpen: MutableState<Boolean>,
    onPlan: () -> Unit, onInvest: () -> Unit, onSpends: () -> Unit,
) {
    val ctx = LocalContext.current
    val txns by Store.txns.collectAsState()
    val plan by Store.plan.collectAsState()
    val maybes by Store.maybes.collectAsState()
    val invs by Store.invs.collectAsState()
    val nowKey = monthKey(System.currentTimeMillis())
    var batteryHidden by remember { mutableStateOf(Store.flag(ctx, "battery_tip_hidden")) }
    val unrestricted = ctx.getSystemService(PowerManager::class.java)?.isIgnoringBatteryOptimizations(ctx.packageName) ?: true
    var cardTipHidden by remember { mutableStateOf(Store.flag(ctx, "card_tip_hidden")) }
    var editing by remember { mutableStateOf<Txn?>(null) }
    var adding by remember { mutableStateOf(false) }

    var colouring by remember { mutableStateOf(false) }
    val month = txns.filter { monthKey(it.time) == key }
    val variable = month.filterNot { plan.isFixed(it.category) }
    val spent = variable.sumOf { it.amount }
    // Everything that went out this month in dirhams: spends, fixed costs, savings, and dirhams invested.
    val total = month.filter { it.isAed }.sumOf { it.amount } + investedAed(invs, key)
    val cal = Calendar.getInstance()
    val daysLeft = if (key == nowKey) cal.getActualMaximum(Calendar.DAY_OF_MONTH) - cal.get(Calendar.DAY_OF_MONTH) + 1 else 0

    Scaffold(containerColor = Paper) { pad ->
        LazyColumn(
            Modifier.fillMaxSize().padding(pad),
            state = listState,
            contentPadding = PaddingValues(16.dp, 10.dp, 16.dp, 120.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item(key = "top") {
                Row(Modifier.rise(0, rise), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                    Box(Modifier.size(46.dp).clip(CircleShape).background(Brush.linearGradient(listOf(Colours.now.ringA, Ink))), Alignment.Center) {
                        Glyph(R.drawable.i_wallet, null, Color.White, 22.dp)
                    }
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.app_name), fontSize = 18.sp, fontWeight = FontWeight.Bold)
                        Text("Personal budget", fontSize = 13.sp, color = Muted)
                    }
                    RoundButton(R.drawable.i_palette, "Colours") { colouring = true }
                    SpendsPdfButton(key)
                }
            }
            item(key = "total") {
                Box(Modifier.animateItem().rise(1, rise)) { TotalBlock(total, key, nowKey, setKey, filled) }
            }
            item(key = "tiles") {
                Row(Modifier.rise(2, rise), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ActionTile("Add", R.drawable.i_plus, true, Modifier.weight(1f)) { adding = true }
                    ActionTile("Plan", R.drawable.i_settings_2, false, Modifier.weight(1f), onPlan)
                    ActionTile("Invest", R.drawable.i_trending_up, false, Modifier.weight(1f), onInvest)
                    ActionTile("All", R.drawable.i_calendar, false, Modifier.weight(1f), onSpends)
                }
            }
            item(key = "budget") {
                Box(Modifier.animateItem().rise(2, rise)) { BudgetStrip(plan, spent, daysLeft, filled) }
            }

            if (!listenerOn) item(key = "listener") {
                Box(Modifier.animateItem()) {
                    Tip("Turn on auto-tracking",
                        "Card payments from ADCB, ADIB, Google Wallet and bank SMS then log themselves. If Android says " +
                            "\"Restricted setting\": App info → ⋮ → Allow restricted settings, then try again.",
                        onOpen = { ctx.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) })
                }
            }
            if (listenerOn && !unrestricted && !batteryHidden) item(key = "battery") {
                Box(Modifier.animateItem().rise(2, rise)) {
                    Tip("Don't miss payments",
                        "Set Spent to \"Unrestricted\" in battery settings, so a battery saver can't switch tracking off.",
                        onOpen = { runCatching { ctx.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) } },
                        onHide = { Store.setFlag(ctx, "battery_tip_hidden"); batteryHidden = true })
                }
            }
            if (listenerOn && !PayCard.allowed && !cardTipHidden) item(key = "paycard") {
                Box(Modifier.animateItem().rise(2, rise)) {
                    Tip("See a card when you pay",
                        "Allow Spent to \"Display over other apps\" and an animated card drops down after each card payment. " +
                            "You can turn it off in Plan.",
                        onOpen = { PayCard.openPermission(ctx) },
                        onHide = { Store.setFlag(ctx, "card_tip_hidden"); cardTipHidden = true })
                }
            }
            if (maybes.isNotEmpty()) item(key = "maybes") { Box(Modifier.animateItem()) { MaybeCard(maybes) } }

            val review = month.count { it.review }
            item(key = "spends") {
                Row(Modifier.animateItem().rise(2, rise).padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Heading("Recent activity")
                        if (review > 0) Text("$review to sort: tap the highlighted ones", color = Ink, fontSize = 13.sp)
                    }
                    if (month.isNotEmpty()) TextButton(onClick = onSpends) { Text("View all", color = Ink, fontWeight = FontWeight.Bold) }
                }
            }
            if (month.isEmpty()) item(key = "none") {
                Text("Nothing yet this month.", Modifier.animateItem().rise(3, rise), color = Muted)
            }
            // The ones to sort come first, so none hides behind "See all".
            items(month.sortedBy { !it.review }.take(5), key = { it.id }) { t ->
                Box(Modifier.animateItem().rise(3, rise)) { TxnRow(t, showDay = true) { editing = t } }
            }

            item(key = "categories") { Box(Modifier.animateItem().rise(4, rise)) { CategoriesCard(plan, variable, filled) } }
            item(key = "invest") { Box(Modifier.animateItem()) { InvestCard(onInvest) } }
            item(key = "fixed") { Box(Modifier.animateItem()) { FixedCard(plan, month, key) } }
            item(key = "salary") { Box(Modifier.animateItem()) { SalaryCard(plan, spent, key, salaryOpen) } }
        }
    }
    TxnEditor(plan, key, adding, editing) { adding = false; editing = null }
    if (colouring) ColoursSheet { colouring = false }
}

/** All of the month's spends, grouped by day. */
@Composable
internal fun SpendsScreen(listState: LazyListState, key: Int, onBack: () -> Unit) {
    val txns by Store.txns.collectAsState()
    val plan by Store.plan.collectAsState()
    var editing by remember { mutableStateOf<Txn?>(null) }
    var adding by remember { mutableStateOf(false) }
    val month = txns.filter { monthKey(it.time) == key }.sortedByDescending { it.time }

    Scaffold(containerColor = Paper, floatingActionButton = {
        Box(Modifier.padding(bottom = 84.dp)) { AddButton("Add spend") { adding = true } }
    }) { pad ->
        LazyColumn(
            Modifier.fillMaxSize().padding(pad), state = listState,
            contentPadding = PaddingValues(16.dp, 10.dp, 16.dp, 190.dp), verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            item(key = "top") { ScreenHeader(monthName(key), onBack) { SpendsPdfButton(key) } }
            if (month.isEmpty()) item(key = "none") { Text("Nothing yet this month.", color = Muted) }
            month.groupBy { dayKey(it.time) }.forEach { (d, list) ->
                item(key = "d$d") {
                    Row(Modifier.animateItem().padding(top = 10.dp, start = 4.dp, end = 4.dp)) {
                        Text(dayName(list.first().time), Modifier.weight(1f), fontWeight = FontWeight.Bold)
                        Text(money(list.filter { it.isAed }.sumOf { it.amount }), color = Muted, fontWeight = FontWeight.SemiBold)
                    }
                }
                items(list, key = { it.id }) { t -> Box(Modifier.animateItem()) { TxnRow(t, showDay = false) { editing = t } } }
            }
        }
    }
    TxnEditor(plan, key, adding, editing) { adding = false; editing = null }
}

@Composable
private fun SpendsPdfButton(key: Int) {
    val ctx = LocalContext.current
    val pdf = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
        if (uri != null) savePdf(ctx, uri) { Reports.spends(key, Store.plan.value, Store.txns.value, Store.invs.value) }
    }
    RoundButton(R.drawable.i_file_down, "Save as PDF") {
        pdf.launch("spends-" + Reports.monthLabel(key).lowercase().replace(" ", "-") + ".pdf")
    }
}

/* ---------------------------------------------------------------- Hero */

@Composable
private fun SummaryHero(
    plan: Plan, total: Double, spent: Double, daysLeft: Int, key: Int, nowKey: Int, setKey: (Int) -> Unit, filled: Boolean,
) {
    val left = plan.spendTotal - spent
    val other = total - spent
    // The ring is the salary. If more went out than came in, it is simply full.
    val whole = maxOf(plan.income, total).takeIf { it > 0 } ?: 1.0
    val dayPart = sweep((spent / whole).toFloat(), filled)
    val allPart = sweep((total / whole).toFloat(), filled)
    Hero {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            GlassArrow(R.drawable.i_chevron_left, "Month before", true) { setKey(key - 1) }
            AnimatedContent(
                targetState = key, modifier = Modifier.weight(1f),
                transitionSpec = {
                    val dir = if (targetState > initialState) 1 else -1
                    (slideInHorizontally(tween(280, easing = Smooth)) { dir * it / 4 } + fadeIn(tween(200)))
                        .togetherWith(slideOutHorizontally(tween(280, easing = Smooth)) { -dir * it / 4 } + fadeOut(tween(120)))
                },
                label = "month",
            ) { k -> Text(monthName(k), Modifier.fillMaxWidth(), Color.White, 17.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center) }
            GlassArrow(R.drawable.i_chevron_right, "Month after", key < nowKey) { setKey(key + 1) }
        }
        Box(Modifier.fillMaxWidth().padding(vertical = 6.dp), Alignment.Center) {
            Canvas(Modifier.size(244.dp)) {
                val w = 18.dp.toPx()
                val box = Size(size.width - w, size.height - w)
                val at = Offset(w / 2, w / 2)
                val ringBrush = Brush.linearGradient(listOf(Colours.now.ringA, Colours.now.ringB), Offset(size.width / 2, 0f), Offset(size.width, size.height))
                val round = Stroke(w, cap = StrokeCap.Round)
                drawArc(Color.White.copy(alpha = 0.10f), 0f, 360f, false, at, box, style = Stroke(w))
                if (allPart.value > 0.002f) drawArc(Mint, -90f, 360f * allPart.value, false, at, box, style = round)
                if (dayPart.value > 0.002f) drawArc(ringBrush, -90f, 360f * dayPart.value, false, at, box, style = round)
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Total spent", color = OnHero, fontSize = 14.sp)
                val shown = if (filled) total else 0.0
                val size = when (money(total).length) { in 0..6 -> 48; in 7..8 -> 42; else -> 34 }
                RollingText(money(shown), shown, size.sp, Color.White, FontWeight.ExtraBold)
                Text(if (plan.income > 0) "of ${money(plan.income)} AED" else "AED", color = OnHero, fontSize = 14.sp)
            }
        }
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(18.dp, Alignment.CenterHorizontally)) {
            Legend(Lime, "Day-to-day", spent)
            Legend(Mint, "Fixed & savings", other)
        }
        Row(Modifier.padding(top = 4.dp).height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            GlassTile(if (left < 0) "Over budget by" else "Left to spend", kotlin.math.abs(left), "of ${money(plan.spendTotal)} day-to-day", left < 0, Modifier.weight(1f))
            if (daysLeft > 0) GlassTile("A day", maxOf(0.0, Math.floor(left / daysLeft)), if (daysLeft == 1) "last day" else "for $daysLeft days", false, Modifier.weight(1f))
        }
    }
}

@Composable
private fun sweep(f: Float, filled: Boolean) = animateFloatAsState(
    if (filled) f.coerceIn(0f, 1f) else 0f, if (filled) tween(1100, easing = Smooth) else snap(), label = "ring",
)

@Composable
private fun GlassArrow(@DrawableRes icon: Int, label: String, enabled: Boolean, onClick: () -> Unit) {
    Box(Modifier.size(44.dp).tappable(CircleShape, Glass) { if (enabled) onClick() }, Alignment.Center) {
        Glyph(icon, label, Color.White.copy(alpha = if (enabled) 1f else 0.3f), 20.dp)
    }
}

@Composable
private fun Legend(color: Color, label: String, v: Double) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(9.dp).clip(CircleShape).background(color))
        Text(label, Modifier.padding(horizontal = 6.dp), color = OnHero, fontSize = 13.sp)
        Text(money(v), color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun GlassTile(label: String, v: Double, note: String, bad: Boolean, modifier: Modifier) {
    val shape = RoundedCornerShape(22.dp)
    Column(
        modifier.fillMaxHeight().clip(shape).background(Glass)
            .border(1.dp, Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.22f), Color.White.copy(alpha = 0.03f))), shape)
            .padding(14.dp),
    ) {
        Text(label, color = if (bad) Color(0xFFFFB4A3) else OnHero, fontSize = 13.sp)
        RollingText(money(v), v, 24.sp, if (bad) Color(0xFFFFB4A3) else Color.White)
        Text(note, color = OnHero, fontSize = 12.sp)
    }
}

/* ---------------------------------------------------------------- Cards */

@Composable
private fun Tip(title: String, text: String, onOpen: () -> Unit, onHide: (() -> Unit)? = null) {
    Column(Modifier.fillMaxWidth().clip(CardShape).background(Color(0xFFFFF1CC)).padding(18.dp)) {
        Text(title, fontWeight = FontWeight.Bold, fontSize = 17.sp)
        Text(text, Modifier.padding(top = 4.dp, bottom = 10.dp), fontSize = 14.sp, lineHeight = 20.sp, color = Color(0xFF5C4A12))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = onOpen) { Text("Open settings") }
            if (onHide != null) TextButton(onClick = onHide) { Text("Hide") }
        }
    }
}

@Composable
private fun MaybeCard(maybes: List<Txn>) {
    val ctx = LocalContext.current
    Section {
        Column {
            Heading("Did you spend these?")
            Text("Bank messages that didn't clearly say \"purchase\".", fontSize = 13.sp, color = Muted)
        }
        maybes.take(5).forEach { t ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("AED ${money(t.amount)}", fontWeight = FontWeight.Bold)
                    Text((t.note.ifBlank { "Bank message" }) + " · " + dayFmt.format(Date(t.time)),
                        fontSize = 13.sp, color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                TextButton(onClick = { Store.ignoreMaybe(ctx, t.id) }) { Text("No", color = Muted) }
                Button(onClick = { Store.acceptMaybe(ctx, t) }) { Text("Add") }
            }
        }
        if (maybes.size > 5) Text("+ ${maybes.size - 5} more", fontSize = 13.sp, color = Muted)
    }
}

@Composable
private fun CategoriesCard(plan: Plan, variable: List<Txn>, filled: Boolean) {
    Section {
        Heading("Where it goes")
        plan.categories.forEach { c ->
            val s = variable.filter { it.category == c.name }.sumOf { it.amount }
            Row(verticalAlignment = Alignment.CenterVertically) {
                CatTile(c.name)
                Column(Modifier.weight(1f).padding(start = 12.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(c.name, Modifier.weight(1f), fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(money(s), fontWeight = FontWeight.Bold, color = if (s > c.amount) Warn else Body)
                        Text(" / ${money(c.amount)}", color = Muted, fontSize = 13.sp)
                    }
                    Bar(if (c.amount > 0) (s / c.amount).toFloat() else if (s > 0) 1f else 0f, s > c.amount, look(c.name).color, filled)
                }
            }
        }
        // Spends whose category was later removed from the plan still count.
        val known = plan.categories.map { it.name }.toSet()
        val orphan = variable.filter { it.category !in known }.sumOf { it.amount }
        if (orphan > 0) Text("Other (old categories): ${money(orphan)}", fontSize = 13.sp, color = Muted)
    }
}

@Composable
private fun InvestCard(onOpen: () -> Unit) {
    val invs by Store.invs.collectAsState()
    Row(
        Modifier.fillMaxWidth().tappable(CardShape, Tint, onOpen).padding(18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Investments", color = Muted, fontWeight = FontWeight.SemiBold)
            val totals = investTotals(invs)
            if (totals.isEmpty()) Text("Add your first one", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Ink)
            totals.forEach { (co, cu, v) -> RollingText("${flag(co)}  ${curMoney(cu, v)}", v, 24.sp, Ink, FontWeight.ExtraBold) }
        }
        Box(Modifier.size(46.dp).clip(CircleShape).background(Ink), Alignment.Center) { Glyph(R.drawable.i_arrow_up_right, "Open investments", Lime) }
    }
}

@Composable
private fun FixedCard(plan: Plan, month: List<Txn>, key: Int) {
    val invs by Store.invs.collectAsState()
    fun setAside(g: Line) = if (isInvest(g.name, plan)) investedAed(invs, key)
        else month.filter { it.category == g.name && it.isAed }.sumOf { it.amount }
    val paid = plan.fixed.count { f -> month.any { it.category == f.name } } + plan.goals.count { setAside(it) >= it.amount - 0.5 }
    Section {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Heading("Every month", Modifier.weight(1f))
            Text("$paid of ${plan.fixed.size + plan.goals.size} done", color = Muted, fontSize = 14.sp)
        }
        plan.fixed.forEach { f -> FixedRow(f.name, money(f.amount), month.any { it.category == f.name }) }
        plan.goals.forEach { g ->
            val done = setAside(g)
            FixedRow(g.name, if (done > 0 && done < g.amount - 0.5) "${money(done)} / ${money(g.amount)}" else money(g.amount), done >= g.amount - 0.5)
        }
        Text("Each one ticks when its payment is logged.", fontSize = 13.sp, color = Muted)
    }
}

@Composable
private fun FixedRow(name: String, amount: String, done: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        CatTile(name, 40.dp)
        Text(name, Modifier.weight(1f).padding(horizontal = 12.dp), fontWeight = FontWeight.SemiBold)
        Text(amount, color = if (done) Body else Muted, fontWeight = FontWeight.SemiBold)
        Tick(done, Modifier.padding(start = 12.dp))
    }
}

/** What's extra this month; tap for how it's worked out. */
@Composable
private fun SalaryCard(plan: Plan, spent: Double, key: Int, openState: MutableState<Boolean>) {
    val invs by Store.invs.collectAsState()
    var open by openState
    // The investments goal counts what was really invested from dirhams this month, if more than planned.
    val investGoal = plan.goals.filter { isInvest(it.name, plan) }.sumOf { it.amount }
    val setAside = plan.goalTotal - investGoal + maxOf(investGoal, investedAed(invs, key))
    val extra = plan.income - plan.fixedTotal - setAside - spent
    val turn = animateFloatAsState(if (open) 180f else 0f, tween(300, easing = Smooth), label = "turn")
    Column(Modifier.fillMaxWidth().tappable(CardShape, Card) { open = !open }.padding(18.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Extra left from salary", color = Muted, fontSize = 14.sp)
                RollingText("AED ${money(extra)}", extra, 24.sp, if (extra < 0) Warn else Body, FontWeight.ExtraBold)
            }
            Box(Modifier.graphicsLayer { rotationZ = turn.value }) { Glyph(R.drawable.i_chevron_down, if (open) "Hide details" else "Show details", Muted) }
        }
        AnimatedVisibility(open, enter = expandVertically(tween(320, easing = Smooth)) + fadeIn(tween(250)), exit = shrinkVertically(tween(280, easing = Smooth)) + fadeOut(tween(150))) {
            Column(Modifier.padding(top = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                HorizontalDivider(color = Track)
                Sum("Salary", money(plan.income))
                Sum("Fixed costs", "− ${money(plan.fixedTotal)}")
                if (plan.goals.isNotEmpty()) Sum("Savings & investments", "− ${money(setAside)}")
                Sum("Day-to-day so far", "− ${money(spent)}")
            }
        }
    }
}

@Composable
private fun Sum(label: String, v: String) = Row { Text(label, Modifier.weight(1f), color = Muted); Text(v, fontWeight = FontWeight.SemiBold) }

/* ---------------------------------------------------------------- Spends */

private val dayFmt = SimpleDateFormat("EEE d MMM · HH:mm", Locale.US)
private val timeFmt = SimpleDateFormat("HH:mm", Locale.US)
private val dayOnly = SimpleDateFormat("EEEE d MMMM", Locale.US)

private fun dayKey(t: Long) = Calendar.getInstance().run { timeInMillis = t; get(Calendar.YEAR) * 1000 + get(Calendar.DAY_OF_YEAR) }

private fun dayName(t: Long): String {
    val yesterday = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -1) }.timeInMillis
    return when (dayKey(t)) {
        dayKey(System.currentTimeMillis()) -> "Today"
        dayKey(yesterday) -> "Yesterday"
        else -> dayOnly.format(Date(t))
    }
}

@Composable
private fun TxnRow(t: Txn, showDay: Boolean, onClick: () -> Unit) {
    val line = Track
    Row(
        Modifier.fillMaxWidth().tappable(RoundedCornerShape(18.dp), if (t.review) Ink.copy(alpha = 0.10f) else Color.Transparent, onClick)
            .drawBehind { drawLine(line, Offset(64.dp.toPx(), size.height), Offset(size.width, size.height), 1.dp.toPx()) }
            .padding(horizontal = 4.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CatTile(t.category, 46.dp, round = true)
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(t.note.ifBlank { t.category }, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val time = timeFmt.format(Date(t.time))
            Text(
                (if (t.note.isNotBlank()) t.category + " · " else "") +
                    (if (!showDay) time else dayName(t.time).let { if (it == "Today" || it == "Yesterday") "$it $time" else dayFmt.format(Date(t.time)) }) +
                    if (t.auto) " · auto" else "",
                fontSize = 13.sp, color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        Column(horizontalAlignment = Alignment.End) {
            Text("−" + money(t.amount), fontWeight = FontWeight.Bold, fontSize = 17.sp)
            if (t.review) Text("Tap to sort", color = Ink, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

/** The add / edit sheet, when one is asked for. */
@Composable
private fun TxnEditor(plan: Plan, key: Int, adding: Boolean, editing: Txn?, onClose: () -> Unit) {
    if (!adding && editing == null) return
    val ctx: Context = LocalContext.current
    TxnSheet(
        existing = editing, plan = plan,
        defaultTime = if (key == monthKey(System.currentTimeMillis())) System.currentTimeMillis() else midMonth(key),
        onDismiss = onClose,
        onSave = {
            Store.upsert(ctx, it)
            if (editing == null) Celebration.now = Done("Added to ${it.category}", "AED " + money(it.amount), it.amount,
                it.note.ifBlank { "Logged " + timeFmt.format(Date(it.time)) }, spend = it)
            onClose()
        },
        onDelete = { Store.delete(ctx, it.id); onClose() },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TxnSheet(existing: Txn?, plan: Plan, defaultTime: Long, onDismiss: () -> Unit, onSave: (Txn) -> Unit, onDelete: (Txn) -> Unit) {
    var amount by remember { mutableStateOf(existing?.amount?.let { money(it).replace(",", "") } ?: "") }
    var note by remember { mutableStateOf(existing?.note ?: "") }
    var cat by remember { mutableStateOf(existing?.category ?: plan.categories.firstOrNull()?.name ?: OTHER) }
    val value = amount.toDoubleOrNull()

    FormSheet(if (existing == null) "Add a spend" else "Spend", value != null && value > 0, onDismiss, onSave = save@{
        val v = value ?: return@save
        onSave(
            existing?.copy(amount = v, note = note.trim(), category = cat, review = false)
                ?: Txn(amount = v, note = note.trim(), category = cat, time = defaultTime)
        )
    }) {
        Field(
            amount, { amount = it.filter { c -> c.isDigit() || c == '.' } }, Modifier.fillMaxWidth(),
            label = { Text("Amount (AED)") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        )
        Field(note, { note = it }, Modifier.fillMaxWidth(), label = { Text("Where / what (optional)") }, singleLine = true)
        @Composable
        fun group(title: String, names: List<String>) {
            if (names.isEmpty()) return
            Text(title, Modifier.padding(top = 6.dp), fontSize = 14.sp, color = Muted, fontWeight = FontWeight.SemiBold)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { names.forEach { n -> CatPill(n, cat == n) { cat = n } } }
        }
        group("Category", plan.categories.map { it.name })
        group("Fixed costs", plan.fixed.map { it.name })
        group("Savings", plan.goals.filterNot { isInvest(it.name, plan) }.map { it.name })
        if (existing != null) Row(verticalAlignment = Alignment.CenterVertically) {
            Text(dayFmt.format(Date(existing.time)) + if (existing.auto) " · logged from a notification" else "", Modifier.weight(1f), fontSize = 13.sp, color = Muted)
            TextButton(onClick = { onDelete(existing) }) { Glyph(R.drawable.i_trash_2, null, Warn, 18.dp); Text("Delete", Modifier.padding(start = 6.dp), color = Warn) }
        }
    }
}


/* ---------------------------------------------------------------- Warm home blocks */

/** The big centred total: dark whole dirhams, grey fils, and the month in a pill under it. */
@Composable
private fun TotalBlock(total: Double, key: Int, nowKey: Int, setKey: (Int) -> Unit, filled: Boolean) {
    val shown = if (filled) total else 0.0
    val whole = Math.floor(shown)
    val fils = String.format(Locale.US, ".%02d", Math.round((shown - whole) * 100).coerceIn(0, 99))
    Column(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text("Total spent", color = Muted, fontSize = 15.sp)
        val big = when (money(total).length) { in 0..5 -> 52; in 6..7 -> 46; else -> 38 }
        Row(verticalAlignment = Alignment.Bottom) {
            Text("AED ", Modifier.padding(bottom = 10.dp), color = Muted, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            RollingText(money(whole), whole, big.sp, Body, FontWeight.ExtraBold)
            Text(fils, color = Muted.copy(alpha = 0.7f), fontSize = big.sp, fontWeight = FontWeight.ExtraBold)
        }
        Row(
            Modifier.padding(top = 10.dp).clip(CircleShape).background(Tint).padding(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(32.dp).tappable(CircleShape, Color.Transparent) { setKey(key - 1) }, Alignment.Center) {
                Glyph(R.drawable.i_chevron_left, "Month before", Body, 16.dp)
            }
            Glyph(R.drawable.i_calendar, null, Ink, 16.dp)
            AnimatedContent(
                targetState = key,
                transitionSpec = {
                    val dir = if (targetState > initialState) 1 else -1
                    (slideInHorizontally(tween(260, easing = Smooth)) { dir * it / 3 } + fadeIn(tween(200)))
                        .togetherWith(slideOutHorizontally(tween(260, easing = Smooth)) { -dir * it / 3 } + fadeOut(tween(120)))
                },
                label = "month",
            ) { k -> Text(monthName(k), Modifier.padding(horizontal = 8.dp), fontSize = 14.sp, fontWeight = FontWeight.SemiBold) }
            Box(Modifier.size(32.dp).tappable(CircleShape, Color.Transparent) { if (key < nowKey) setKey(key + 1) }, Alignment.Center) {
                Glyph(R.drawable.i_chevron_right, "Month after", if (key < nowKey) Body else Muted.copy(alpha = 0.35f), 16.dp)
            }
        }
    }
}

/** Day-to-day spending against its limit, and what that leaves for each day. */
@Composable
private fun BudgetStrip(plan: Plan, spent: Double, daysLeft: Int, filled: Boolean) {
    val left = plan.spendTotal - spent
    Column(Modifier.fillMaxWidth().clip(CardShape).background(Card).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Day-to-day", Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
            Text(money(spent), fontWeight = FontWeight.Bold, color = if (left < 0) Warn else Body)
            Text(" / ${money(plan.spendTotal)}", color = Muted, fontSize = 13.sp)
        }
        Bar(if (plan.spendTotal > 0) (spent / plan.spendTotal).toFloat() else 0f, left < 0, Ink, filled)
        Text(
            when {
                left < 0 -> "Over by AED ${money(-left)}"
                daysLeft > 0 -> "AED ${money(left)} left · about ${money(Math.floor(left / daysLeft))} a day for " +
                    (if (daysLeft == 1) "the last day" else "$daysLeft days")
                else -> "AED ${money(left)} was left"
            },
            fontSize = 13.sp, color = if (left < 0) Warn else Muted,
        )
    }
}

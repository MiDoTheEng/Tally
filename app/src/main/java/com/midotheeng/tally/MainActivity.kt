package com.midotheeng.tally

import android.content.Intent
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.res.stringResource
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.ScrollState
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.LayoutDirection
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationManagerCompat
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

private val Ink = Color(0xFF14532D)
private val Paper = Color(0xFFF5F3EC)
private val Card = Color(0xFFFFFFFF)
private val Muted = Color(0xFF6B6F68)
private val Warn = Color(0xFFB42318)
private val Track = Color(0xFFE6E3DA)

fun money(v: Double): String =
    if (v % 1.0 == 0.0) String.format(Locale.US, "%,.0f", v) else String.format(Locale.US, "%,.2f", v)

@Composable
private fun SpentTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = lightColorScheme(
            primary = Ink, onPrimary = Color.White, background = Paper, surface = Card,
            secondaryContainer = Color(0xFFDCEBDF), onSecondaryContainer = Ink,
        )
    ) { Surface(Modifier.fillMaxSize(), color = Paper, content = content) }
}

class MainActivity : ComponentActivity() {
    private val listenerOn = mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // The app is always light, so the bar icons must be dark even when the phone is in dark mode.
        val bars = SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(bars, bars)
        Store.load(this)
        setContent { SpentTheme { App(listenerOn.value) } }
    }

    override fun onResume() {
        super.onResume()
        listenerOn.value = NotificationManagerCompat.getEnabledListenerPackages(this).contains(packageName)
        // If a battery saver unbound the listener, this binds it again (and it then catches up on missed payments).
        if (listenerOn.value) SpendListener.rebind(this)
    }
}

@Composable
private fun App(listenerOn: Boolean) {
    var screen by rememberSaveable { mutableStateOf("home") }
    // Kept here so going to the plan and back returns to the same month and scroll position.
    val listState = rememberLazyListState()
    val investState = rememberLazyListState()
    val planState = rememberScrollState()
    val nowKey = monthKey(System.currentTimeMillis())
    var key by rememberSaveable { mutableIntStateOf(nowKey) }
    // Opening a screen slides it in from the right; going back slides it out the same way.
    AnimatedContent(
        targetState = screen,
        transitionSpec = {
            val dir = if (targetState == "home") -1 else 1
            (slideInHorizontally(tween(320, easing = Smooth)) { dir * it / 6 } + fadeIn(tween(220)))
                .togetherWith(slideOutHorizontally(tween(320, easing = Smooth)) { -dir * it / 6 } + fadeOut(tween(140)))
        },
        label = "screen",
    ) { s ->
        when (s) {
            "plan" -> {
                BackHandler { screen = "home" }
                PlanScreen(planState, onDone = { screen = "home" })
            }
            "invest" -> {
                BackHandler { screen = "home" }
                InvestScreen(investState, onBack = { screen = "home" })
            }
            else -> HomeScreen(listenerOn, listState, key, { key = it }, onPlan = { screen = "plan" }, onInvest = { screen = "invest" })
        }
    }
}

/* ---------------------------------------------------------------- Home */

@Composable
private fun HomeScreen(
    listenerOn: Boolean, listState: LazyListState, key: Int, setKey: (Int) -> Unit,
    onPlan: () -> Unit, onInvest: () -> Unit,
) {
    val ctx = LocalContext.current
    val txns by Store.txns.collectAsState()
    val plan by Store.plan.collectAsState()
    val maybes by Store.maybes.collectAsState()
    val nowKey = monthKey(System.currentTimeMillis())
    var batteryHidden by remember { mutableStateOf(Store.flag(ctx, "battery_tip_hidden")) }
    val pm = ctx.getSystemService(PowerManager::class.java)
    val unrestricted = pm?.isIgnoringBatteryOptimizations(ctx.packageName) ?: true
    val spendsPdf = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
        if (uri != null) savePdf(ctx, uri) { Reports.spends(key, Store.plan.value, Store.txns.value, Store.invs.value) }
    }
    var editing by remember { mutableStateOf<Txn?>(null) }
    var adding by remember { mutableStateOf(false) }

    val month = txns.filter { monthKey(it.time) == key }
    val variable = month.filterNot { plan.isFixed(it.category) }
    val spent = variable.sumOf { it.amount }
    val left = plan.spendTotal - spent
    val cal = Calendar.getInstance()
    val daysLeft = cal.getActualMaximum(Calendar.DAY_OF_MONTH) - cal.get(Calendar.DAY_OF_MONTH) + 1

    Scaffold(
        containerColor = Paper,
        floatingActionButton = {
            AddButton("Add spend") { adding = true }
        },
    ) { pad ->
        LazyColumn(
            Modifier.fillMaxSize().padding(pad),
            state = listState,
            contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 96.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.app_name), fontSize = 26.sp, fontWeight = FontWeight.Bold, color = Ink, modifier = Modifier.weight(1f))
                    TextButton(onClick = {
                        spendsPdf.launch("spends-" + Reports.monthLabel(key).lowercase().replace(" ", "-") + ".pdf")
                    }) { Text("PDF", color = Ink, fontWeight = FontWeight.SemiBold) }
                    IconButton(onClick = onPlan) { Icon(Icons.Default.Settings, "Monthly plan", tint = Ink) }
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { setKey(key - 1) }) { Text("‹", fontSize = 24.sp, color = Ink) }
                    AnimatedContent(
                        targetState = key, modifier = Modifier.weight(1f),
                        transitionSpec = {
                            val dir = if (targetState > initialState) 1 else -1
                            (slideInHorizontally(tween(280, easing = Smooth)) { dir * it / 4 } + fadeIn(tween(200)))
                                .togetherWith(slideOutHorizontally(tween(280, easing = Smooth)) { -dir * it / 4 } + fadeOut(tween(120)))
                        },
                        label = "month",
                    ) { k ->
                        Text(monthName(k), Modifier.fillMaxWidth(), fontWeight = FontWeight.SemiBold,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                    }
                    TextButton(onClick = { if (key < nowKey) setKey(key + 1) }, enabled = key < nowKey) { Text("›", fontSize = 24.sp) }
                }
            }

            if (!listenerOn) item {
                Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color(0xFFFFF4D6)).padding(14.dp)) {
                    Column {
                        Text("Turn on auto-tracking", fontWeight = FontWeight.Bold)
                        Text(
                            "Allow Spent to read notifications so card payments from ADCB, ADIB, Google Wallet and bank SMS are logged by themselves. " +
                                "If Android says \"Restricted setting\": App info → ⋮ → Allow restricted settings, then try again.",
                            fontSize = 13.sp, color = Muted,
                        )
                        Spacer(Modifier.height(8.dp))
                        Button(onClick = { ctx.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }) { Text("Open settings") }
                    }
                }
            }

            if (listenerOn && !unrestricted && !batteryHidden) item {
                Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color(0xFFE8F1EA)).padding(14.dp)) {
                    Column {
                        Text("Keep auto-tracking awake", fontWeight = FontWeight.Bold)
                        Text(
                            "Battery savers can switch off notification reading, and payments are then missed. " +
                                "Set Spent to \"Unrestricted\" / \"Don't optimise\" in battery settings. It still uses almost no battery: " +
                                "it only wakes when a notification arrives.",
                            fontSize = 13.sp, color = Muted,
                        )
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = {
                                runCatching { ctx.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
                            }) { Text("Open settings") }
                            TextButton(onClick = { Store.setFlag(ctx, "battery_tip_hidden"); batteryHidden = true }) { Text("Hide") }
                        }
                    }
                }
            }

            if (maybes.isNotEmpty()) item(key = "maybes") { Box(Modifier.animateItem()) { MaybeCard(maybes) } }

            item(key = "summary") { Box(Modifier.animateItem()) { SummaryCard(plan, spent, left, if (key == nowKey) daysLeft else 0, key, month) } }
            item(key = "fixed") { Box(Modifier.animateItem()) { FixedCard(plan, month, key) } }
            item(key = "invest") { Box(Modifier.animateItem()) { InvestCard(onInvest) } }
            item(key = "categories") { Box(Modifier.animateItem()) { CategoriesCard(plan, variable) } }

            val review = month.count { it.review }
            item(key = "spends") {
                Row(Modifier.animateItem(), verticalAlignment = Alignment.Bottom) {
                    Text("Spends", fontWeight = FontWeight.Bold, fontSize = 18.sp, modifier = Modifier.weight(1f))
                    if (review > 0) Text("$review to sort — tap them", color = Warn, fontSize = 13.sp)
                }
            }
            if (month.isEmpty()) item { Text("Nothing yet this month. Tap + to add a spend.", color = Muted) }
            items(month, key = { it.id }) { t -> Box(Modifier.animateItem()) { TxnRow(t) { editing = t } } }
        }
    }

    if (adding || editing != null) {
        TxnDialog(
            existing = editing, plan = plan,
            defaultTime = if (key == nowKey) System.currentTimeMillis() else midMonth(key),
            onDismiss = { adding = false; editing = null },
            onSave = { Store.upsert(ctx, it); adding = false; editing = null },
            onDelete = { Store.delete(ctx, it.id); editing = null },
        )
    }
}

@Composable
private fun AddButton(label: String, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    FloatingActionButton(
        onClick = onClick, modifier = Modifier.pressScale(source, 0.88f),
        containerColor = Ink, contentColor = Color.White, interactionSource = source,
    ) { Icon(Icons.Default.Add, contentDescription = label) }
}

@Composable
private fun MaybeCard(maybes: List<Txn>) {
    val ctx = LocalContext.current
    Section {
        Text("Did you spend these?", fontWeight = FontWeight.Bold)
        Text("Bank messages with an amount that didn't clearly say \"purchase\".", fontSize = 12.sp, color = Muted)
        maybes.take(5).forEach { t ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("AED ${money(t.amount)}", fontWeight = FontWeight.SemiBold)
                    Text((t.note.ifBlank { "Bank message" }) + " · " + dayFmt.format(Date(t.time)),
                        fontSize = 12.sp, color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                TextButton(onClick = { Store.ignoreMaybe(ctx, t.id) }) { Text("No", color = Muted) }
                Button(onClick = { Store.acceptMaybe(ctx, t) }) { Text("Add") }
            }
        }
        if (maybes.size > 5) Text("+ ${maybes.size - 5} more", fontSize = 12.sp, color = Muted)
    }
}

private fun monthName(key: Int): String {
    val c = Calendar.getInstance().apply { set(key / 12, key % 12, 1) }
    return SimpleDateFormat("MMMM yyyy", Locale.US).format(c.time)
}

private fun midMonth(key: Int): Long =
    Calendar.getInstance().apply { set(key / 12, key % 12, 15, 12, 0, 0) }.timeInMillis

@Composable
private fun Section(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Card).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        content = content,
    )
}

@Composable
private fun Bar(fraction: Float, over: Boolean) {
    val f = animateFloatAsState(fraction.coerceIn(0f, 1f), tween(600, easing = Smooth), label = "bar")
    val c = animateColorAsState(if (over) Warn else Ink, tween(400), label = "barColor")
    // Read only while drawing, so a moving bar redraws itself and nothing else.
    Box(Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)).background(Track).drawBehind {
        val w = size.width * f.value
        if (w > 0f) drawRoundRect(
            c.value, topLeft = Offset(if (layoutDirection == LayoutDirection.Rtl) size.width - w else 0f, 0f),
            size = Size(w, size.height), cornerRadius = CornerRadius(size.height / 2),
        )
    })
}

@Composable
private fun SummaryCard(plan: Plan, spent: Double, left: Double, daysLeft: Int, key: Int, month: List<Txn>) {
    val invs by Store.invs.collectAsState()
    // The investments goal counts what was really invested from dirhams this month, if more than planned.
    val investGoal = plan.goals.filter { isInvest(it.name, plan) }.sumOf { it.amount }
    val invested = investedAed(invs, key)
    val setAside = plan.goalTotal - investGoal + maxOf(investGoal, invested)
    Section {
        // Everything that went out this month in dirhams: spends, fixed costs, savings, and dirhams invested.
        val totalSpent = month.filter { it.isAed }.sumOf { it.amount } + invested
        Text("Total spent this month", color = Muted, fontSize = 13.sp)
        RollingText("AED ${money(totalSpent)}", totalSpent, 34.sp, Ink)
        Text("Day-to-day ${money(spent)} · fixed, savings & investments ${money(totalSpent - spent)}", fontSize = 12.sp, color = Muted)
        Bar(if (plan.spendTotal > 0) (spent / plan.spendTotal).toFloat() else 0f, left < 0)
        Text("Day-to-day: ${money(spent)} of ${money(plan.spendTotal)} · ${if (left < 0) "over by ${money(-left)}" else "${money(left)} left"}",
            fontSize = 13.sp, color = if (left < 0) Warn else Muted)
        if (daysLeft > 0 && left > 0) {
            Text("≈ AED ${money(Math.floor(left / daysLeft))} a day for the $daysLeft days left", fontWeight = FontWeight.SemiBold)
            Text("${money(left)} left ÷ $daysLeft days. Fixed costs, savings and investments are already set aside.", fontSize = 12.sp, color = Muted)
        }
        HorizontalDivider(color = Track)
        val extra = plan.income - plan.fixedTotal - setAside - spent
        Row { Text("Salary", Modifier.weight(1f), color = Muted); Text(money(plan.income)) }
        Row { Text("Fixed costs", Modifier.weight(1f), color = Muted); Text("− ${money(plan.fixedTotal)}") }
        if (plan.goals.isNotEmpty()) Row { Text("Savings & investments", Modifier.weight(1f), color = Muted); Text("− ${money(setAside)}") }
        Row { Text("Spent so far", Modifier.weight(1f), color = Muted); Text("− ${money(spent)}") }
        Row {
            Text("Extra left over", Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
            RollingText("AED ${money(extra)}", extra, 16.sp, if (extra < 0) Warn else Ink, FontWeight.SemiBold)
        }
        if (plan.goals.isNotEmpty()) Text(
            "Setting aside AED ${money(plan.goalTotal)} a month: " + plan.goals.joinToString(" + ") { "${it.name} ${money(it.amount)}" },
            fontSize = 12.sp, color = Muted,
        )
    }
}

@Composable
private fun FixedCard(plan: Plan, month: List<Txn>, key: Int) {
    val invs by Store.invs.collectAsState()
    Section {
        Text("Fixed every month", fontWeight = FontWeight.Bold)
        plan.fixed.forEach { f ->
            val paid = month.any { it.category == f.name }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Tick(paid, if (paid) Ink else Muted, Modifier.width(22.dp))
                Text(f.name, Modifier.weight(1f))
                Text(money(f.amount), color = if (paid) Ink else Muted)
            }
        }
        if (plan.goals.isNotEmpty()) {
            HorizontalDivider(color = Track)
            Text("Set aside every month", fontWeight = FontWeight.Bold)
            plan.goals.forEach { g ->
                val done = if (isInvest(g.name, plan)) investedAed(invs, key)
                else month.filter { it.category == g.name && it.isAed }.sumOf { it.amount }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Tick(done >= g.amount - 0.5, if (done > 0) Ink else Muted, Modifier.width(22.dp))
                    Text(g.name, Modifier.weight(1f))
                    Text(if (done > 0 && done < g.amount - 0.5) "${money(done)} / ${money(g.amount)}" else money(g.amount),
                        color = if (done > 0) Ink else Muted)
                }
            }
        }
        Text("Ticked when a payment or transfer for it is logged (add it with + if it's not automatic).", fontSize = 12.sp, color = Muted)
    }
}

@Composable
private fun CategoriesCard(plan: Plan, variable: List<Txn>) {
    Section {
        Text("Where it goes", fontWeight = FontWeight.Bold)
        plan.categories.forEach { c ->
            val s = variable.filter { it.category == c.name }.sumOf { it.amount }
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row {
                    Text(c.name, Modifier.weight(1f))
                    Text("${money(s)} / ${money(c.amount)}", color = if (s > c.amount) Warn else Muted, fontSize = 14.sp)
                }
                Bar(if (c.amount > 0) (s / c.amount).toFloat() else if (s > 0) 1f else 0f, s > c.amount)
            }
        }
        // Spends whose category was later removed from the plan still count.
        val known = plan.categories.map { it.name }.toSet()
        val orphan = variable.filter { it.category !in known }.sumOf { it.amount }
        if (orphan > 0) Text("Other (old categories): ${money(orphan)}", fontSize = 13.sp, color = Muted)
    }
}

private val dayFmt = SimpleDateFormat("EEE d MMM · HH:mm", Locale.US)

@Composable
private fun TxnRow(t: Txn, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth()
            .tappable(RoundedCornerShape(12.dp), if (t.review) Color(0xFFFFF4D6) else Card, onClick).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(t.note.ifBlank { t.category }, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                (if (t.note.isNotBlank()) t.category + " · " else "") + dayFmt.format(Date(t.time)) + if (t.auto) " · auto" else "",
                fontSize = 12.sp, color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        Text("${money(t.amount)}", fontWeight = FontWeight.Bold)
    }
}

/* ---------------------------------------------------------------- Add / edit */

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TxnDialog(
    existing: Txn?, plan: Plan, defaultTime: Long,
    onDismiss: () -> Unit, onSave: (Txn) -> Unit, onDelete: (Txn) -> Unit,
    defaultCat: String? = null, title: String? = null,
) {
    var amount by remember { mutableStateOf(existing?.amount?.let { money(it).replace(",", "") } ?: "") }
    var note by remember { mutableStateOf(existing?.note ?: "") }
    var cat by remember { mutableStateOf(existing?.category ?: defaultCat ?: plan.categories.firstOrNull()?.name ?: OTHER) }
    val value = amount.replace(",", "").toDoubleOrNull()

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Card,
        title = { Text(title ?: if (existing == null) "Add a spend" else "Spend") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = amount, onValueChange = { amount = it.filter { c -> c.isDigit() || c == '.' } },
                    label = { Text("Amount (AED)") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = note, onValueChange = { note = it }, label = { Text("Where / what (optional)") },
                    singleLine = true, modifier = Modifier.fillMaxWidth(),
                )
                Text("Category", fontSize = 13.sp, color = Muted)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    plan.categories.forEach { c -> FilterChip(selected = cat == c.name, onClick = { cat = c.name }, label = { Text(c.name) }) }
                }
                Text("Fixed costs", fontSize = 13.sp, color = Muted)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    plan.fixed.forEach { c -> FilterChip(selected = cat == c.name, onClick = { cat = c.name }, label = { Text(c.name) }) }
                }
                if (plan.goals.isNotEmpty()) {
                    Text("Savings & investments", fontSize = 13.sp, color = Muted)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        plan.goals.filterNot { isInvest(it.name, plan) }.forEach { c -> FilterChip(selected = cat == c.name, onClick = { cat = c.name }, label = { Text(c.name) }) }
                    }
                }
                if (existing != null) {
                    Text(
                        dayFmt.format(Date(existing.time)) + if (existing.auto) " · logged from a notification" else "",
                        fontSize = 12.sp, color = Muted,
                    )
                    TextButton(onClick = { onDelete(existing) }) { Text("Delete", color = Warn) }
                }
            }
        },
        confirmButton = {
            Button(enabled = value != null && value > 0, onClick = {
                val v = value ?: return@Button
                onSave(
                    existing?.copy(amount = v, note = note.trim(), category = cat, review = false)
                        ?: Txn(amount = v, note = note.trim(), category = cat, time = defaultTime)
                )
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/* ---------------------------------------------------------------- Plan */

private data class EditLine(val name: String, val amount: String)

@Composable
private fun PlanScreen(scroll: ScrollState, onDone: () -> Unit) {
    val ctx = LocalContext.current
    val plan by Store.plan.collectAsState()
    var income by remember { mutableStateOf(money(plan.income).replace(",", "")) }
    val fixed = remember { plan.fixed.map { EditLine(it.name, money(it.amount).replace(",", "")) }.toMutableStateList() }
    val cats = remember { plan.categories.map { EditLine(it.name, money(it.amount).replace(",", "")) }.toMutableStateList() }
    val goals = remember { plan.goals.map { EditLine(it.name, money(it.amount).replace(",", "")) }.toMutableStateList() }

    fun lines(l: List<EditLine>) = l.mapNotNull { e ->
        val a = e.amount.toDoubleOrNull() ?: return@mapNotNull null
        e.name.trim().takeIf { it.isNotEmpty() }?.let { Line(it, a) }
    }
    val draft = Plan(income.toDoubleOrNull() ?: 0.0, lines(fixed), lines(cats), lines(goals))

    Column(
        Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()
            .verticalScroll(scroll).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Monthly plan", fontSize = 24.sp, fontWeight = FontWeight.Bold, color = Ink, modifier = Modifier.weight(1f))
            TextButton(onClick = onDone) { Text("Cancel") }
        }
        Section {
            OutlinedTextField(
                value = income, onValueChange = { income = it.filter { c -> c.isDigit() || c == '.' } },
                label = { Text("Monthly salary (AED)") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth(),
            )
        }
        LinesEditor("Fixed every month", fixed)
        LinesEditor("Set aside every month (savings, investments)", goals)
        LinesEditor("Spending limits", cats)
        Section {
            Row { Text("Salary", Modifier.weight(1f), color = Muted); Text(money(draft.income)) }
            Row { Text("Fixed", Modifier.weight(1f), color = Muted); Text("− ${money(draft.fixedTotal)}") }
            Row { Text("Savings & investments", Modifier.weight(1f), color = Muted); Text("− ${money(draft.goalTotal)}") }
            Row { Text("Spending", Modifier.weight(1f), color = Muted); Text("− ${money(draft.spendTotal)}") }
            Row {
                Text("Extra left each month", Modifier.weight(1f), fontWeight = FontWeight.Bold)
                Text("AED ${money(draft.saveTarget)}", fontWeight = FontWeight.Bold, color = if (draft.saveTarget < 0) Warn else Ink)
            }
        }
        Button(onClick = { Store.setPlan(ctx, draft); onDone() }, modifier = Modifier.fillMaxWidth()) { Text("Save plan") }
        BackupCard()
    }
}

@Composable
private fun BackupCard() {
    val ctx = LocalContext.current
    fun toast(m: String) = Toast.makeText(ctx, m, Toast.LENGTH_LONG).show()
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        runCatching {
            ctx.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(Store.exportJson(ctx).toByteArray()) }
        }.onSuccess { toast("Backup saved") }.onFailure { toast("Couldn't save the backup") }
    }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        runCatching {
            val json = ctx.contentResolver.openInputStream(uri)!!.use { it.readBytes().decodeToString() }
            Store.importJson(ctx, json)
        }.onSuccess { toast("Restored: $it spends added") }.onFailure { toast("That file isn't a Spent backup") }
    }
    Section {
        Text("Backup", fontWeight = FontWeight.Bold)
        Text("Save all your spends and your plan to one file (Drive, Downloads…). Restore adds back anything missing; nothing is doubled.",
            fontSize = 12.sp, color = Muted)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = {
                val d = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
                save.launch("spent-backup-$d.json")
            }) { Text("Back up") }
            OutlinedButton(onClick = { open.launch(arrayOf("application/json", "application/octet-stream", "*/*")) }) { Text("Restore") }
        }
    }
}

@Composable
private fun LinesEditor(title: String, list: MutableList<EditLine>) {
    Section {
        Text(title, fontWeight = FontWeight.Bold)
        list.forEachIndexed { i, e ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(e.name, { list[i] = e.copy(name = it) }, Modifier.weight(1.6f), singleLine = true)
                OutlinedTextField(
                    e.amount, { v -> list[i] = e.copy(amount = v.filter { it.isDigit() || it == '.' }) }, Modifier.weight(1f),
                    singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                )
                IconButton(onClick = { list.removeAt(i) }) { Icon(Icons.Default.Close, "Remove", tint = Muted) }
            }
        }
        TextButton(onClick = { list.add(EditLine("", "")) }) { Text("+ Add") }
    }
}

/* ---------------------------------------------------------------- Investments */

private fun savePdf(ctx: android.content.Context, uri: android.net.Uri, make: () -> ByteArray) {
    runCatching {
        val bytes = make()
        ctx.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(bytes) }
    }.onSuccess { Toast.makeText(ctx, "PDF saved", Toast.LENGTH_SHORT).show() }
        .onFailure { Toast.makeText(ctx, "Couldn't make the PDF", Toast.LENGTH_LONG).show() }
}

@Composable
private fun InvestCard(onOpen: () -> Unit) {
    val invs by Store.invs.collectAsState()
    Column(
        Modifier.fillMaxWidth().tappable(RoundedCornerShape(16.dp), Card, onOpen).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Investments", fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Text("Open ›", color = Ink, fontWeight = FontWeight.SemiBold)
        }
        val totals = investTotals(invs)
        if (totals.isEmpty()) Text("Nothing yet", color = Muted)
        totals.forEach { (co, cu, v) ->
            RollingText("${flag(co)}  ${curMoney(cu, v)}", v, 22.sp, Ink)
        }
        Text("Only dirhams you put in count in the monthly budget; LE stays here", fontSize = 12.sp, color = Muted)
    }
}

private val dateOnly = SimpleDateFormat("d MMM yyyy", Locale.US)

@Composable
private fun InvestScreen(listState: LazyListState, onBack: (() -> Unit)?) {
    val ctx = LocalContext.current
    val invs by Store.invs.collectAsState()
    var adding by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Inv?>(null) }
    var view by rememberSaveable { mutableStateOf("mine") }   // mine | all | type
    var addingTo by remember { mutableStateOf<Holding?>(null) }
    val pdf = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
        if (uri != null) savePdf(ctx, uri) { Reports.investments(Store.invs.value) }
    }

    Scaffold(
        containerColor = Paper,
        floatingActionButton = {
            AddButton("Add") { adding = true }
        },
    ) { pad ->
        LazyColumn(
            Modifier.fillMaxSize().padding(pad),
            state = listState,
            contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 96.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Investments", fontSize = 26.sp, fontWeight = FontWeight.Bold, color = Ink, modifier = Modifier.weight(1f))
                    TextButton(onClick = {
                        pdf.launch("investments-" + SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()) + ".pdf")
                    }) { Text("PDF", color = Ink, fontWeight = FontWeight.SemiBold) }
                    if (onBack != null) TextButton(onClick = onBack) { Text("Back") }
                }
            }
            item {
                Section {
                    Text("Invested now (put in − taken out)", color = Muted, fontSize = 13.sp)
                    val totals = investTotals(invs)
                    if (totals.isEmpty()) Text("Add everything you've invested, old and new, with +. Pick the real date for old ones.",
                        color = Muted)
                    totals.forEach { (co, cu, v) ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(flag(co), fontSize = 26.sp)
                            Spacer(Modifier.width(10.dp))
                            Column {
                                RollingText(curMoney(cu, v), v, 28.sp, Ink)
                                Text("in ${countryName(co)}", fontSize = 12.sp, color = Muted)
                            }
                        }
                    }
                    if (invs.isNotEmpty()) Text("${invs.size} entries since ${dateOnly.format(Date(invs.last().time))}",
                        fontSize = 12.sp, color = Muted)
                }
            }
            if (invs.isNotEmpty()) item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = view == "mine", onClick = { view = "mine" }, label = { Text("My investments") })
                    FilterChip(selected = view == "all", onClick = { view = "all" }, label = { Text("All entries") })
                    FilterChip(selected = view == "type", onClick = { view = "type" }, label = { Text("By type") })
                }
            }
            if (view == "mine") {
                items(holdings(invs), key = { "h" + it.name + it.country + it.cur }) { h ->
                    Box(Modifier.animateItem()) { HoldingCard(h) { addingTo = h } }
                }
                item { Text("Tap one to add to it (or take out). + makes a new one.", fontSize = 12.sp, color = Muted) }
            } else if (view == "type") {
                item {
                    Section {
                        kindTotals(invs).forEach { (k, cu, v) ->
                            Row { Text(k, Modifier.weight(1f)); Text(curMoney(cu, v), fontWeight = FontWeight.SemiBold) }
                        }
                    }
                }
            } else {
                invs.groupBy { monthKey(it.time) }.forEach { (k, list) ->
                    item(key = "m$k") {
                        Row(Modifier.padding(top = 4.dp)) {
                            Text(Reports.monthLabel(k), fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                            Text(investTotals(list).joinToString(" · ") { (_, cu, v) -> curMoney(cu, v) }, color = Muted)
                        }
                    }
                    items(list, key = { it.id }) { i -> Box(Modifier.animateItem()) { InvestRow(i) { editing = i } } }
                }
            }
        }
    }

    addingTo?.let { h ->
        AddToDialog(h, onDismiss = { addingTo = null }, onSave = { Store.upsertInv(ctx, it); addingTo = null })
    }

    if (adding || editing != null) {
        InvestDialog(
            existing = editing,
            onDismiss = { adding = false; editing = null },
            onSave = { Store.upsertInv(ctx, it); adding = false; editing = null },
            onDelete = { Store.deleteInv(ctx, it.id); editing = null },
        )
    }
}

@Composable
private fun InvestRow(i: Inv, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().tappable(RoundedCornerShape(12.dp), Card, onClick).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(flag(i.country), fontSize = 22.sp)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(i.kind + if (i.note.isNotBlank()) " · ${i.note}" else "",
                fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(dateOnly.format(Date(i.time)) + (if (i.out) " · taken out" else "") +
                (if (!i.out && i.cur != "AED" && i.aedCost > 0) " · sent AED ${money(i.aedCost)}" else ""),
                fontSize = 12.sp, color = Muted)
        }
        Text((if (i.out) "− " else "") + curMoney(i.cur, i.amount), fontWeight = FontWeight.Bold, color = if (i.out) Warn else Ink)
    }
}

/** Put in / take out, type, country (flag menu), amount, AED or LE, any date (old investments too). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun InvestDialog(existing: Inv?, onDismiss: () -> Unit, onSave: (Inv) -> Unit, onDelete: (Inv) -> Unit) {
    val ctx = LocalContext.current
    var out by remember { mutableStateOf(existing?.out ?: false) }
    var kind by remember { mutableStateOf(existing?.kind ?: "Gold") }
    var country by remember { mutableStateOf(existing?.country ?: "AE") }
    var cur by remember { mutableStateOf(existing?.cur ?: "AED") }
    var amount by remember { mutableStateOf(existing?.amount?.let { money(it).replace(",", "") } ?: "") }
    var note by remember { mutableStateOf(existing?.note ?: "") }
    var time by remember { mutableLongStateOf(existing?.time ?: System.currentTimeMillis()) }
    var aedCost by remember { mutableStateOf(existing?.aedCost?.takeIf { it > 0 }?.let { money(it).replace(",", "") } ?: "") }
    var menu by remember { mutableStateOf(false) }
    val value = amount.replace(",", "").toDoubleOrNull()

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Card,
        title = { Text(if (existing == null) "Add investment" else "Investment") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = !out, onClick = { out = false }, label = { Text("Put in") })
                    FilterChip(selected = out, onClick = { out = true }, label = { Text("Took out / sold") })
                }
                Text("Where", fontSize = 13.sp, color = Muted)
                Box {
                    OutlinedButton(onClick = { menu = true }, modifier = Modifier.fillMaxWidth()) {
                        Text("${flag(country)}  ${countryName(country)}", fontSize = 18.sp, modifier = Modifier.weight(1f))
                        Text("▾", color = Muted)
                    }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        listOf("AE", "EG").forEach { c ->
                            DropdownMenuItem(
                                text = { Text("${flag(c)}  ${countryName(c)}", fontSize = 18.sp) },
                                onClick = {
                                    if (c != country) cur = if (c == "EG") "EGP" else "AED"
                                    country = c; menu = false
                                },
                            )
                        }
                    }
                }
                OutlinedTextField(
                    value = amount, onValueChange = { amount = it.filter { c -> c.isDigit() || c == '.' } },
                    label = { Text("Amount") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth(),
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = cur == "AED", onClick = { cur = "AED" }, label = { Text("AED") })
                    FilterChip(selected = cur == "EGP", onClick = { cur = "EGP" }, label = { Text("LE (Egyptian pound)") })
                }
                if (cur != "AED" && !out) {
                    OutlinedTextField(
                        value = aedCost, onValueChange = { aedCost = it.filter { c -> c.isDigit() || c == '.' } },
                        label = { Text("Dirhams you sent for it (AED, optional)") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text("Those dirhams count in that month's budget. The LE amount itself never does.", fontSize = 12.sp, color = Muted)
                } else if (cur == "AED") {
                    Text(if (out) "Taking money out doesn't change the monthly budget, only the investment total."
                        else "Dirhams put in count in that month's budget.", fontSize = 12.sp, color = Muted)
                }
                Text("Type", fontSize = 13.sp, color = Muted)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    KINDS.forEach { k -> FilterChip(selected = kind == k, onClick = { kind = k }, label = { Text(k) }) }
                }
                OutlinedTextField(
                    value = note, onValueChange = { note = it }, label = { Text("Name (e.g. Thndr, ADIB gold) — same name adds to it") },
                    singleLine = true, modifier = Modifier.fillMaxWidth(),
                )
                Text("Date", fontSize = 13.sp, color = Muted)
                OutlinedButton(onClick = {
                    val c = java.util.Calendar.getInstance().apply { timeInMillis = time }
                    android.app.DatePickerDialog(ctx, { _, y, m, d ->
                        time = java.util.Calendar.getInstance().apply { set(y, m, d, 12, 0, 0) }.timeInMillis
                    }, c.get(java.util.Calendar.YEAR), c.get(java.util.Calendar.MONTH), c.get(java.util.Calendar.DAY_OF_MONTH)).show()
                }, modifier = Modifier.fillMaxWidth()) { Text(dateOnly.format(Date(time))) }
                if (existing != null) TextButton(onClick = { onDelete(existing) }) { Text("Delete", color = Warn) }
            }
        },
        confirmButton = {
            Button(enabled = value != null && value > 0, onClick = {
                val v = value ?: return@Button
                val i = Inv(id = existing?.id ?: java.util.UUID.randomUUID().toString(), time = time, amount = v,
                    country = country, cur = cur, kind = kind, note = note.trim(), out = out,
                    aedCost = if (cur != "AED" && !out) aedCost.toDoubleOrNull() ?: 0.0 else 0.0)
                onSave(i)
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun HoldingCard(h: Holding, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().tappable(RoundedCornerShape(16.dp), Card, onClick).padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(flag(h.country), fontSize = 26.sp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(h.name, fontWeight = FontWeight.Bold, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                (if (h.name != h.kind) h.kind + " · " else "") + "${h.count} entries" +
                    if (h.aedSent > 0) " · sent AED ${money(h.aedSent)}" else "",
                fontSize = 12.sp, color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        Column(horizontalAlignment = Alignment.End) {
            RollingText(curMoney(h.cur, h.total), h.total, 18.sp, Ink)
            Text("+ Add", color = Ink, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

/** Just the amount: it's added to [h]'s total (same name, type, country, currency). */
@Composable
private fun AddToDialog(h: Holding, onDismiss: () -> Unit, onSave: (Inv) -> Unit) {
    val ctx = LocalContext.current
    var out by remember { mutableStateOf(false) }
    var amount by remember { mutableStateOf("") }
    var aedCost by remember { mutableStateOf("") }
    var time by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val value = amount.toDoubleOrNull()
    val newTotal = h.total + (value ?: 0.0) * if (out) -1 else 1

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Card,
        title = { Text("${flag(h.country)}  ${h.name}") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Now: ${curMoney(h.cur, h.total)}", color = Muted)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = !out, onClick = { out = false }, label = { Text("Add") })
                    FilterChip(selected = out, onClick = { out = true }, label = { Text("Take out") })
                }
                OutlinedTextField(
                    value = amount, onValueChange = { amount = it.filter { c -> c.isDigit() || c == '.' } },
                    label = { Text("Amount (${curLabel(h.cur)})") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (h.cur != "AED" && !out) OutlinedTextField(
                    value = aedCost, onValueChange = { aedCost = it.filter { c -> c.isDigit() || c == '.' } },
                    label = { Text("Dirhams you sent for it (AED, optional)") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedButton(onClick = {
                    val c = java.util.Calendar.getInstance().apply { timeInMillis = time }
                    android.app.DatePickerDialog(ctx, { _, y, m, d ->
                        time = java.util.Calendar.getInstance().apply { set(y, m, d, 12, 0, 0) }.timeInMillis
                    }, c.get(java.util.Calendar.YEAR), c.get(java.util.Calendar.MONTH), c.get(java.util.Calendar.DAY_OF_MONTH)).show()
                }, modifier = Modifier.fillMaxWidth()) { Text(dateOnly.format(Date(time))) }
                if (value != null && value > 0) Text("New total: ${curMoney(h.cur, newTotal)}", fontWeight = FontWeight.Bold, color = Ink)
            }
        },
        confirmButton = {
            Button(enabled = value != null && value > 0, onClick = {
                val v = value ?: return@Button
                onSave(Inv(time = time, amount = v, country = h.country, cur = h.cur, kind = h.kind,
                    note = if (h.name == h.kind) "" else h.name, out = out,
                    aedCost = if (h.cur != "AED" && !out) aedCost.toDoubleOrNull() ?: 0.0 else 0.0))
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

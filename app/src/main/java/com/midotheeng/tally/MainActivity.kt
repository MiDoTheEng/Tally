package com.midotheeng.tally

import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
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
import androidx.compose.material3.*
import kotlinx.coroutines.delay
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

fun money(v: Double): String =
    if (v % 1.0 == 0.0) String.format(Locale.US, "%,.0f", v) else String.format(Locale.US, "%,.2f", v)

class MainActivity : ComponentActivity() {
    private val listenerOn = mutableStateOf(false)

    /** Goes up each time the app is really opened (not after a quick trip to a file picker): the ring and bars fill again. */
    private val opens = mutableIntStateOf(0)
    private var leftAt = 0L

    override fun onStart() {
        super.onStart()
        if (leftAt > 0 && SystemClock.elapsedRealtime() - leftAt > 30_000) opens.intValue++
    }

    override fun onStop() {
        super.onStop()
        leftAt = SystemClock.elapsedRealtime()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // The app is always light, so the bar icons must be dark even when the phone is in dark mode.
        val bars = SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(bars, bars)
        Store.load(this)
        Colours.load(this)
        setContent { SpentTheme { App(listenerOn.value, opens.intValue) } }
    }

    override fun onResume() {
        super.onResume()
        PayCard.refresh(this)
        listenerOn.value = NotificationManagerCompat.getEnabledListenerPackages(this).contains(packageName)
        // If a battery saver unbound the listener, this binds it again (and it then catches up on missed payments).
        if (listenerOn.value) SpendListener.rebind(this)
    }
}

@Composable
private fun App(listenerOn: Boolean, opens: Int) {
    var filled by remember { mutableStateOf(false) }
    LaunchedEffect(opens) { filled = false; delay(150); filled = true }
    // Cards rise into place once, when the app starts.
    var risen by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) { delay(1500); risen = true }
    var screen by rememberSaveable { mutableStateOf("home") }
    // Kept here so going to the plan and back returns to the same month and scroll position.
    val listState = rememberLazyListState()
    val investState = rememberLazyListState()
    val planState = rememberScrollState()
    val spendsState = rememberLazyListState()
    // Kept here so coming back finds the page exactly as it was left.
    val salaryOpen = rememberSaveable { mutableStateOf(false) }
    val nowKey = monthKey(System.currentTimeMillis())
    var key by rememberSaveable { mutableIntStateOf(nowKey) }
    // Opening a screen slides it in from the right; going back slides it out the same way.
    Box(Modifier.fillMaxSize()) {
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
            "spends" -> {
                BackHandler { screen = "home" }
                SpendsScreen(spendsState, key, onBack = { screen = "home" })
            }
            else -> HomeScreen(
                listenerOn, listState, key, { key = it }, filled, rise = !risen, salaryOpen = salaryOpen,
                onPlan = { screen = "plan" }, onInvest = { screen = "invest" }, onSpends = { screen = "spends" },
            )
        }
    }
        BottomBar(screen, { screen = it }, Modifier.align(Alignment.BottomCenter))
        DoneScreen()
    }
}

internal fun monthName(key: Int): String {
    val c = Calendar.getInstance().apply { set(key / 12, key % 12, 1) }
    return SimpleDateFormat("MMMM yyyy", Locale.US).format(c.time)
}

internal fun midMonth(key: Int): Long =
    Calendar.getInstance().apply { set(key / 12, key % 12, 15, 12, 0, 0) }.timeInMillis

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
        ScreenHeader("Monthly plan", onDone)
        Section {
            Field(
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
        MainButton("Save plan") { Store.setPlan(ctx, draft); onDone() }
        PayCardSettings()
        BackupCard()
        Spacer(Modifier.height(96.dp))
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
        Heading("Backup")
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
        Heading(title)
        list.forEachIndexed { i, e ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Field(e.name, { list[i] = e.copy(name = it) }, Modifier.weight(1.6f), singleLine = true)
                Field(
                    e.amount, { v -> list[i] = e.copy(amount = v.filter { it.isDigit() || it == '.' }) }, Modifier.weight(1f),
                    singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                )
                IconButton(onClick = { list.removeAt(i) }) { Glyph(R.drawable.i_x, "Remove", Muted, 18.dp) }
            }
        }
        TextButton(onClick = { list.add(EditLine("", "")) }) { Text("+ Add") }
    }
}

/* ---------------------------------------------------------------- Investments */

internal fun savePdf(ctx: android.content.Context, uri: android.net.Uri, make: () -> ByteArray) {
    runCatching {
        val bytes = make()
        ctx.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(bytes) }
    }.onSuccess { Toast.makeText(ctx, "PDF saved", Toast.LENGTH_SHORT).show() }
        .onFailure { Toast.makeText(ctx, "Couldn't make the PDF", Toast.LENGTH_LONG).show() }
}

private val dateOnly = SimpleDateFormat("d MMM yyyy", Locale.US)

@Composable
private fun InvestScreen(listState: LazyListState, onBack: () -> Unit) {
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
            Box(Modifier.padding(bottom = 84.dp)) { AddButton("Add investment") { adding = true } }
        },
    ) { pad ->
        LazyColumn(
            Modifier.fillMaxSize().padding(pad),
            state = listState,
            contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 190.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                BandCard(header = {
                    ScreenHeader("Investments", onBack) {
                        RoundButton(R.drawable.i_file_down, "Save as PDF") {
                            pdf.launch("investments-" + SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()) + ".pdf")
                        }
                    }
                }) {
                    Text("Invested now (put in − taken out)", color = OnHero, fontSize = 13.sp)
                    val totals = investTotals(invs)
                    if (totals.isEmpty()) Text("Add everything you've invested, old and new, with +. Pick the real date for old ones.",
                        color = OnHero)
                    totals.forEach { (co, cu, v) ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(flag(co), fontSize = 26.sp)
                            Spacer(Modifier.width(10.dp))
                            Column {
                                RollingText(curMoney(cu, v), v, 32.sp, Color.White)
                                Text("in ${countryName(co)}", fontSize = 12.sp, color = OnHero)
                            }
                        }
                    }
                    if (invs.isNotEmpty()) Text("${if (invs.size == 1) "1 entry" else "${invs.size} entries"} since ${dateOnly.format(Date(invs.last().time))}",
                        fontSize = 12.sp, color = OnHero)
                }
            }
            if (invs.isNotEmpty()) item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Pill(selected = view == "mine", onClick = { view = "mine" }, label = { Text("My investments") })
                    Pill(selected = view == "all", onClick = { view = "all" }, label = { Text("All entries") })
                    Pill(selected = view == "type", onClick = { view = "type" }, label = { Text("By type") })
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
        AddToDialog(h, onDismiss = { addingTo = null }, onSave = {
            Store.upsertInv(ctx, it); addingTo = null
            val total = h.total + it.signed
            Celebration.now = Done((if (it.out) "Taken out of " else "Added to ") + h.name, curMoney(it.cur, it.amount), it.amount,
                "${flag(h.country)}  ${h.name} is now ${curMoney(h.cur, total)}")
        })
    }

    if (adding || editing != null) {
        InvestDialog(
            existing = editing,
            onDismiss = { adding = false; editing = null },
            onSave = {
                if (editing == null) Celebration.now = Done("Added to ${holdName(it)}", curMoney(it.cur, it.amount), it.amount,
                    "${flag(it.country)}  ${it.kind} · ${countryName(it.country)}")
                Store.upsertInv(ctx, it); adding = false; editing = null
            },
            onDelete = { Store.deleteInv(ctx, it.id); editing = null },
        )
    }
}

@Composable
private fun InvestRow(i: Inv, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().tappable(RoundedCornerShape(22.dp), Card, onClick).padding(12.dp),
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

    FormSheet(if (existing == null) "Add investment" else "Investment", value != null && value > 0, onDismiss, onSave = save@{
                val v = value ?: return@save
                val i = Inv(id = existing?.id ?: java.util.UUID.randomUUID().toString(), time = time, amount = v,
                    country = country, cur = cur, kind = kind, note = note.trim(), out = out,
                    aedCost = if (cur != "AED" && !out) aedCost.toDoubleOrNull() ?: 0.0 else 0.0)
                onSave(i)
    }) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Pill(selected = !out, onClick = { out = false }, label = { Text("Put in") })
                    Pill(selected = out, onClick = { out = true }, label = { Text("Took out / sold") })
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
                Field(
                    value = amount, onValueChange = { amount = it.filter { c -> c.isDigit() || c == '.' } },
                    label = { Text("Amount") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth(),
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Pill(selected = cur == "AED", onClick = { cur = "AED" }, label = { Text("AED") })
                    Pill(selected = cur == "EGP", onClick = { cur = "EGP" }, label = { Text("LE (Egyptian pound)") })
                }
                if (cur != "AED" && !out) {
                    Field(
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
                    KINDS.forEach { k -> Pill(selected = kind == k, onClick = { kind = k }, label = { Text(k) }) }
                }
                Field(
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
}

@Composable
private fun HoldingCard(h: Holding, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().tappable(RoundedCornerShape(22.dp), Card, onClick).padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(flag(h.country), fontSize = 26.sp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(h.name, fontWeight = FontWeight.Bold, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                (if (h.name != h.kind) h.kind + " · " else "") + (if (h.count == 1) "1 entry" else "${h.count} entries") +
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

    FormSheet("${flag(h.country)}  ${h.name}", value != null && value > 0, onDismiss, onSave = save@{
                val v = value ?: return@save
                onSave(Inv(time = time, amount = v, country = h.country, cur = h.cur, kind = h.kind,
                    note = if (h.name == h.kind) "" else h.name, out = out,
                    aedCost = if (h.cur != "AED" && !out) aedCost.toDoubleOrNull() ?: 0.0 else 0.0))
    }) {
                Text("Now: ${curMoney(h.cur, h.total)}", color = Muted)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Pill(selected = !out, onClick = { out = false }, label = { Text("Add") })
                    Pill(selected = out, onClick = { out = true }, label = { Text("Take out") })
                }
                Field(
                    value = amount, onValueChange = { amount = it.filter { c -> c.isDigit() || c == '.' } },
                    label = { Text("Amount (${curLabel(h.cur)})") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (h.cur != "AED" && !out) Field(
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
}

package com.midotheeng.tally

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar
import java.util.UUID
import kotlin.math.abs

/** One spend. [category] is a spending category or the name of a fixed cost. */
data class Txn(
    val id: String = UUID.randomUUID().toString(),
    val amount: Double,
    val category: String,
    val note: String = "",
    val time: Long = System.currentTimeMillis(),
    val auto: Boolean = false,
    val review: Boolean = false,
    /** App the notification came from (auto spends only). */
    val src: String = "",
    /** Investments: "AE" (UAE) or "EG" (Egypt). */
    val country: String = "AE",
    /** "AED" or "EGP" (LE). Spends are always AED. */
    val cur: String = "AED",
) {
    val isAed get() = cur.isBlank() || cur == "AED"

    fun toJson() = JSONObject().apply {
        put("id", id); put("a", amount); put("c", category); put("n", note)
        put("t", time); put("auto", auto); put("r", review); put("s", src)
        put("co", country); put("cu", cur)
    }

    companion object {
        fun fromJson(o: JSONObject) = Txn(
            id = o.getString("id"), amount = o.getDouble("a"), category = o.getString("c"),
            note = o.optString("n"), time = o.getLong("t"),
            auto = o.optBoolean("auto"), review = o.optBoolean("r"), src = o.optString("s"),
            country = o.optString("co", "AE").ifBlank { "AE" }, cur = o.optString("cu", "AED").ifBlank { "AED" },
        )
    }
}

/** A name with a monthly amount: a fixed cost (rent, car loan) or a category limit. */
data class Line(val name: String, val amount: Double)

/** [goals]: money set aside every month (savings, investments). Taken off the top like fixed costs, never "spending". */
data class Plan(val income: Double, val fixed: List<Line>, val categories: List<Line>, val goals: List<Line> = emptyList()) {
    val fixedTotal get() = fixed.sumOf { it.amount }
    val spendTotal get() = categories.sumOf { it.amount }
    val goalTotal get() = goals.sumOf { it.amount }
    /** What's left after fixed costs, savings/investments and spending limits: extra on top of the goals. */
    val saveTarget get() = income - fixedTotal - goalTotal - spendTotal

    /** Fixed costs and set-aside goals: not counted as spending. */
    fun isFixed(cat: String) = fixed.any { it.name == cat } || goals.any { it.name == cat } || cat.lowercase().contains("invest")

    /** The category investments are logged under ("Investments" unless renamed in the plan). */
    fun investName() = goals.firstOrNull { it.name.lowercase().contains("invest") }?.name ?: "Investments"

    fun toJson() = JSONObject().apply {
        put("income", income)
        put("fixed", JSONArray().apply { fixed.forEach { put(JSONObject().put("n", it.name).put("a", it.amount)) } })
        put("cats", JSONArray().apply { categories.forEach { put(JSONObject().put("n", it.name).put("a", it.amount)) } })
        put("goals", JSONArray().apply { goals.forEach { put(JSONObject().put("n", it.name).put("a", it.amount)) } })
    }

    companion object {
        private fun lines(a: JSONArray) = List(a.length()) { a.getJSONObject(it).let { o -> Line(o.getString("n"), o.getDouble("a")) } }
        fun fromJson(o: JSONObject) = Plan(
            o.getDouble("income"), lines(o.getJSONArray("fixed")), lines(o.getJSONArray("cats")),
            o.optJSONArray("goals")?.let { lines(it) } ?: emptyList(),
        )

        val DEFAULT_GOALS = listOf(Line("Savings", 2000.0), Line("Investments", 500.0))

        /** Starting plan: salary, rent, car loan, money home. */
        val DEFAULT = Plan(
            income = 9000.0,
            fixed = listOf(Line("Rent", 1800.0), Line("Car loan", 807.0), Line("Egypt transfer", 1000.0)),
            categories = listOf(
                Line(FOOD, 1200.0), Line(TRANSPORT, 600.0), Line(PHONE, 200.0),
                Line(CAR, 300.0), Line(SHOPPING, 500.0), Line(OTHER, 400.0),
            ),
            goals = DEFAULT_GOALS,
        )
    }
}

const val FOOD = "Food & groceries"
const val TRANSPORT = "Fuel & Salik"
const val PHONE = "Phone & internet"
const val CAR = "Car upkeep"
const val SHOPPING = "Shopping"
const val OTHER = "Other"

fun isInvest(cat: String, plan: Plan) = cat == plan.investName() || cat.lowercase().contains("invest")

fun flag(country: String) = if (country == "EG") "🇪🇬" else "🇦🇪"
fun countryName(country: String) = if (country == "EG") "Egypt" else "UAE"
fun curLabel(cur: String) = if (cur == "EGP") "LE" else "AED"
fun curMoney(cur: String, v: Double) = "${curLabel(cur)} ${money(v)}"


fun monthKey(t: Long): Int = Calendar.getInstance().run { timeInMillis = t; get(Calendar.YEAR) * 12 + get(Calendar.MONTH) }

object Store {
    private const val PREFS = "tally"
    private val _txns = MutableStateFlow<List<Txn>>(emptyList())
    val txns: StateFlow<List<Txn>> = _txns
    private val _plan = MutableStateFlow(Plan.DEFAULT)
    val plan: StateFlow<Plan> = _plan
    private val _invs = MutableStateFlow<List<Inv>>(emptyList())
    /** Investments: kept separate from spends. Newest first. */
    val invs: StateFlow<List<Inv>> = _invs
    private val _maybes = MutableStateFlow<List<Txn>>(emptyList())
    /** Bank notifications with an amount that didn't clearly say "purchase": waiting for one tap. */
    val maybes: StateFlow<List<Txn>> = _maybes
    private var merchants = JSONObject()
    private val seen = ArrayDeque<String>()
    private var loaded = false

    @Synchronized
    fun load(ctx: Context) {
        if (loaded) return
        loaded = true
        val p = prefs(ctx)
        _txns.value = runCatching {
            JSONArray(p.getString("txns", "[]")).let { a -> List(a.length()) { Txn.fromJson(a.getJSONObject(it)) } }
        }.getOrDefault(emptyList()).sortedByDescending { it.time }
        _plan.value = p.getString("plan", null)?.let { runCatching { Plan.fromJson(JSONObject(it)) }.getOrNull() } ?: Plan.DEFAULT
        // One-time: add Savings 2,000 and Investments 500 to a plan saved before goals existed.
        if (!p.getBoolean("goals_v1", false)) {
            if (_plan.value.goals.isEmpty()) {
                _plan.value = _plan.value.copy(goals = Plan.DEFAULT_GOALS)
                p.edit().putString("plan", _plan.value.toJson().toString()).commit()
            }
            p.edit().putBoolean("goals_v1", true).commit()
        }
        merchants = runCatching { JSONObject(p.getString("merchants", "{}")!!) }.getOrDefault(JSONObject())
        _maybes.value = runCatching {
            JSONArray(p.getString("maybes", "[]")).let { a -> List(a.length()) { Txn.fromJson(a.getJSONObject(it)) } }
        }.getOrDefault(emptyList())
        _invs.value = runCatching {
            JSONArray(p.getString("invs", "[]")).let { a -> List(a.length()) { Inv.fromJson(a.getJSONObject(it)) } }
        }.getOrDefault(emptyList()).sortedByDescending { it.time }
        // One-time: investments used to be logged as spends; move them into their own list.
        if (!p.getBoolean("inv_v1", false)) {
            val old = _txns.value.filter { isInvest(it.category, _plan.value) }
            if (old.isNotEmpty()) {
                val moved = old.map { Inv(id = it.id, time = it.time, amount = it.amount, country = it.country, cur = it.cur,
                    kind = guessKind(it.note), note = it.note) }
                _invs.value = (_invs.value + moved).sortedByDescending { it.time }
                p.edit().putString("invs", JSONArray().apply { _invs.value.forEach { put(it.toJson()) } }.toString()).commit()
                _txns.value = _txns.value - old.toSet()
                p.edit().putString("txns", JSONArray().apply { _txns.value.forEach { put(it.toJson()) } }.toString()).commit()
            }
            p.edit().putBoolean("inv_v1", true).commit()
        }
        seen.clear()
        p.getString("seen", "")!!.split("\n").filter { it.isNotBlank() }.forEach { seen.addLast(it) }
    }

    /** True the first time a notification is seen (kept across restarts), false for repeats. */
    @Synchronized
    fun markSeen(ctx: Context, sig: String): Boolean {
        load(ctx)
        if (sig in seen) return false
        seen.addLast(sig)
        while (seen.size > 200) seen.removeFirst()
        prefs(ctx).edit().putString("seen", seen.joinToString("\n")).commit()
        return true
    }

    fun setListenerSeen(ctx: Context) {
        prefs(ctx).edit().putLong("listener_at", System.currentTimeMillis()).apply()
    }

    fun flag(ctx: Context, name: String) = prefs(ctx).getBoolean(name, false)
    fun setFlag(ctx: Context, name: String) { prefs(ctx).edit().putBoolean(name, true).apply() }

    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun saveTxns(ctx: Context, list: List<Txn>) {
        _txns.value = list.sortedByDescending { it.time }
        // commit (not apply): the listener's process can be killed right after a payment arrives.
        prefs(ctx).edit().putString("txns", JSONArray().apply { _txns.value.forEach { put(it.toJson()) } }.toString()).commit()
    }

    fun setPlan(ctx: Context, plan: Plan) {
        _plan.value = plan
        prefs(ctx).edit().putString("plan", plan.toJson().toString()).commit()
    }

    @Synchronized
    fun upsert(ctx: Context, t: Txn) {
        load(ctx)
        val list = _txns.value.toMutableList()
        val i = list.indexOfFirst { it.id == t.id }
        if (i >= 0) {
            val old = list[i]
            // Remember which category this shop belongs to, so the next payment there is sorted by itself.
            if (old.auto && t.note.isNotBlank() && old.category != t.category) rememberMerchant(ctx, t.note, t.category)
            list[i] = t
        } else list.add(t)
        saveTxns(ctx, list)
    }

    @Synchronized
    fun delete(ctx: Context, id: String) {
        load(ctx)
        saveTxns(ctx, _txns.value.filterNot { it.id == id })
    }

    /**
     * A payment seen in a notification. The same purchase often shows twice (Wallet + bank SMS), so the
     * same amount within 10 minutes from a *different* app counts once. Two payments of the same amount
     * reported by the same app (two coffees) are both kept. Returns the new spend, or null for a repeat.
     */
    @Synchronized
    fun addAuto(ctx: Context, p: Parsed, time: Long, src: String): Txn? {
        load(ctx)
        val list = _txns.value
        val dup = list.firstOrNull {
            it.auto && it.src != src && abs(it.amount - p.amount) < 0.01 && abs(it.time - time) < 10 * 60_000
        }
        if (dup != null) {
            if (dup.note.isBlank() && p.merchant.isNotBlank()) upsertRaw(ctx, dup.copy(note = p.merchant))
            return null
        }
        // A "maybe" for the same payment is now confirmed: drop it.
        dropMaybe(ctx) { abs(it.amount - p.amount) < 0.01 && abs(it.time - time) < 10 * 60_000 }
        val (cat, sure) = guessCategory(p)
        val t = Txn(amount = p.amount, category = cat, note = p.merchant, time = time, auto = true, review = !sure, src = src)
        saveTxns(ctx, list + t)
        return t
    }

    @Synchronized
    fun addMaybe(ctx: Context, p: Parsed, time: Long, src: String) {
        load(ctx)
        if (_txns.value.any { abs(it.amount - p.amount) < 0.01 && abs(it.time - time) < 10 * 60_000 }) return
        val (cat, _) = guessCategory(p)
        val t = Txn(amount = p.amount, category = cat, note = p.merchant.ifBlank { p.text.lineSequence().firstOrNull().orEmpty().take(40) },
            time = time, auto = true, review = true, src = src)
        saveMaybes(ctx, (listOf(t) + _maybes.value).take(30))
    }

    @Synchronized
    fun acceptMaybe(ctx: Context, t: Txn) {
        load(ctx)
        dropMaybe(ctx) { it.id == t.id }
        saveTxns(ctx, _txns.value + t)
    }

    @Synchronized
    fun ignoreMaybe(ctx: Context, id: String) = dropMaybe(ctx) { it.id == id }

    private fun dropMaybe(ctx: Context, what: (Txn) -> Boolean) {
        if (_maybes.value.any(what)) saveMaybes(ctx, _maybes.value.filterNot(what))
    }

    private fun saveMaybes(ctx: Context, list: List<Txn>) {
        _maybes.value = list
        prefs(ctx).edit().putString("maybes", JSONArray().apply { list.forEach { put(it.toJson()) } }.toString()).commit()
    }

    @Synchronized
    fun upsertInv(ctx: Context, i: Inv) {
        load(ctx)
        saveInvs(ctx, _invs.value.filterNot { it.id == i.id } + i)
    }

    @Synchronized
    fun deleteInv(ctx: Context, id: String) {
        load(ctx)
        saveInvs(ctx, _invs.value.filterNot { it.id == id })
    }

    private fun saveInvs(ctx: Context, list: List<Inv>) {
        _invs.value = list.sortedByDescending { it.time }
        prefs(ctx).edit().putString("invs", JSONArray().apply { _invs.value.forEach { put(it.toJson()) } }.toString()).commit()
    }

    /* ---------- Backup: everything in one JSON file the user keeps. */

    @Synchronized
    fun exportJson(ctx: Context): String {
        load(ctx)
        return JSONObject().apply {
            put("app", "spent"); put("v", 1); put("at", System.currentTimeMillis())
            put("plan", _plan.value.toJson())
            put("txns", JSONArray().apply { _txns.value.forEach { put(it.toJson()) } })
            put("merchants", merchants)
            put("invs", JSONArray().apply { _invs.value.forEach { put(it.toJson()) } })
        }.toString()
    }

    /** Merges a backup in: spends already here (same id) are kept once. Returns how many were added. */
    @Synchronized
    fun importJson(ctx: Context, json: String): Int {
        load(ctx)
        val o = JSONObject(json)
        val incoming = o.getJSONArray("txns").let { a -> List(a.length()) { Txn.fromJson(a.getJSONObject(it)) } }
        val have = _txns.value.map { it.id }.toSet()
        val add = incoming.filter { it.id !in have }
        o.optJSONObject("plan")?.let { runCatching { setPlan(ctx, Plan.fromJson(it)) } }
        o.optJSONObject("merchants")?.let { m ->
            m.keys().forEach { k -> if (!merchants.has(k)) merchants.put(k, m.getString(k)) }
            prefs(ctx).edit().putString("merchants", merchants.toString()).commit()
        }
        saveTxns(ctx, _txns.value + add)
        o.optJSONArray("invs")?.let { a ->
            val have2 = _invs.value.map { it.id }.toSet()
            val inc = List(a.length()) { Inv.fromJson(a.getJSONObject(it)) }.filter { it.id !in have2 }
            if (inc.isNotEmpty()) saveInvs(ctx, _invs.value + inc)
            return add.size + inc.size
        }
        return add.size
    }

    private fun upsertRaw(ctx: Context, t: Txn) =
        saveTxns(ctx, _txns.value.map { if (it.id == t.id) t else it })

    private fun rememberMerchant(ctx: Context, merchant: String, cat: String) {
        merchants.put(merchant.lowercase().trim(), cat)
        prefs(ctx).edit().putString("merchants", merchants.toString()).commit()
    }

    private fun guessCategory(p: Parsed): Pair<String, Boolean> {
        val plan = _plan.value
        val m = p.merchant.lowercase().trim()
        merchants.optString(m).takeIf { it.isNotEmpty() }?.let { saved ->
            if (plan.isFixed(saved) || plan.categories.any { it.name == saved }) return saved to true
        }
        // An amount equal to a fixed cost (e.g. the 807 car instalment) is that fixed cost.
        (plan.fixed + plan.goals.filterNot { isInvest(it.name, plan) }).firstOrNull { abs(it.amount - p.amount) < 0.5 }?.let { return it.name to true }
        val hay = (p.merchant + " " + p.text).lowercase()
        val rules = listOf(
            FOOD to listOf("carrefour", "lulu", "spinneys", "union coop", "coop", "waitrose", "choithrams", "grand", "supermarket",
                "hypermarket", "baqala", "grocery", "restaurant", "cafe", "coffee", "talabat", "deliveroo", "noon food", "careem food",
                "kfc", "mcdonald", "burger", "pizza", "shawarma", "starbucks", "tim hortons", "bakery"),
            TRANSPORT to listOf("adnoc", "enoc", "eppco", "emarat", "petrol", "fuel", "salik", "darb", "parking", "mawaqif", "careem", "uber", "taxi"),
            PHONE to listOf("etisalat", "e&", "du ", "virgin mobile", "telecom"),
            CAR to listOf("tyre", "tire", "garage", "service centre", "car wash", "autopro", "insurance"),
            SHOPPING to listOf("amazon", "noon", "ikea", "centrepoint", "max fashion", "h&m", "zara", "sharaf", "jumbo", "ace "),
        )
        for ((cat, words) in rules) {
            if (plan.categories.none { it.name == cat }) continue
            if (words.any { hay.contains(it) }) return cat to true
        }
        val fallback = plan.categories.lastOrNull()?.name ?: OTHER
        return fallback to false
    }
}

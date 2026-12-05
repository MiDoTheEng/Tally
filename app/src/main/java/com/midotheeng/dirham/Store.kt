package com.midotheeng.dirham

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
) {
    fun toJson() = JSONObject().apply {
        put("id", id); put("a", amount); put("c", category); put("n", note)
        put("t", time); put("auto", auto); put("r", review)
    }

    companion object {
        fun fromJson(o: JSONObject) = Txn(
            id = o.getString("id"), amount = o.getDouble("a"), category = o.getString("c"),
            note = o.optString("n"), time = o.getLong("t"),
            auto = o.optBoolean("auto"), review = o.optBoolean("r"),
        )
    }
}

/** A name with a monthly amount: a fixed cost (rent, car loan) or a category limit. */
data class Line(val name: String, val amount: Double)

data class Plan(val income: Double, val fixed: List<Line>, val categories: List<Line>) {
    val fixedTotal get() = fixed.sumOf { it.amount }
    val spendTotal get() = categories.sumOf { it.amount }
    val saveTarget get() = income - fixedTotal - spendTotal

    fun isFixed(cat: String) = fixed.any { it.name == cat }

    fun toJson() = JSONObject().apply {
        put("income", income)
        put("fixed", JSONArray().apply { fixed.forEach { put(JSONObject().put("n", it.name).put("a", it.amount)) } })
        put("cats", JSONArray().apply { categories.forEach { put(JSONObject().put("n", it.name).put("a", it.amount)) } })
    }

    companion object {
        private fun lines(a: JSONArray) = List(a.length()) { a.getJSONObject(it).let { o -> Line(o.getString("n"), o.getDouble("a")) } }
        fun fromJson(o: JSONObject) = Plan(o.getDouble("income"), lines(o.getJSONArray("fixed")), lines(o.getJSONArray("cats")))

        /** Starting plan from what Ahmed told Claude: 9,000 salary, rent, car loan, money home. */
        val DEFAULT = Plan(
            income = 9000.0,
            fixed = listOf(Line("Rent", 1800.0), Line("Car loan", 807.0), Line("Egypt transfer", 1000.0)),
            categories = listOf(
                Line(FOOD, 1200.0), Line(TRANSPORT, 600.0), Line(PHONE, 200.0),
                Line(CAR, 300.0), Line(SHOPPING, 500.0), Line(OTHER, 400.0),
            ),
        )
    }
}

const val FOOD = "Food & groceries"
const val TRANSPORT = "Fuel & Salik"
const val PHONE = "Phone & internet"
const val CAR = "Car upkeep"
const val SHOPPING = "Shopping"
const val OTHER = "Other"

fun monthKey(t: Long): Int = Calendar.getInstance().run { timeInMillis = t; get(Calendar.YEAR) * 12 + get(Calendar.MONTH) }

object Store {
    private const val PREFS = "dirham"
    private val _txns = MutableStateFlow<List<Txn>>(emptyList())
    val txns: StateFlow<List<Txn>> = _txns
    private val _plan = MutableStateFlow(Plan.DEFAULT)
    val plan: StateFlow<Plan> = _plan
    private var merchants = JSONObject()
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
        merchants = runCatching { JSONObject(p.getString("merchants", "{}")!!) }.getOrDefault(JSONObject())
    }

    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun saveTxns(ctx: Context, list: List<Txn>) {
        _txns.value = list.sortedByDescending { it.time }
        prefs(ctx).edit().putString("txns", JSONArray().apply { _txns.value.forEach { put(it.toJson()) } }.toString()).apply()
    }

    fun setPlan(ctx: Context, plan: Plan) {
        _plan.value = plan
        prefs(ctx).edit().putString("plan", plan.toJson().toString()).apply()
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
        saveTxns(ctx, _txns.value.filterNot { it.id == id })
    }

    /**
     * A payment seen in a notification. The same purchase often shows twice (Wallet + bank SMS),
     * so the same amount within 10 minutes counts once.
     */
    @Synchronized
    fun addAuto(ctx: Context, p: Parsed, time: Long): Boolean {
        load(ctx)
        val list = _txns.value
        val dup = list.firstOrNull { abs(it.amount - p.amount) < 0.01 && abs(it.time - time) < 10 * 60_000 }
        if (dup != null) {
            if (dup.auto && dup.note.isBlank() && p.merchant.isNotBlank()) upsertRaw(ctx, dup.copy(note = p.merchant))
            return false
        }
        val (cat, sure) = guessCategory(p)
        saveTxns(ctx, list + Txn(amount = p.amount, category = cat, note = p.merchant, time = time, auto = true, review = !sure))
        return true
    }

    private fun upsertRaw(ctx: Context, t: Txn) =
        saveTxns(ctx, _txns.value.map { if (it.id == t.id) t else it })

    private fun rememberMerchant(ctx: Context, merchant: String, cat: String) {
        merchants.put(merchant.lowercase().trim(), cat)
        prefs(ctx).edit().putString("merchants", merchants.toString()).apply()
    }

    private fun guessCategory(p: Parsed): Pair<String, Boolean> {
        val plan = _plan.value
        val m = p.merchant.lowercase().trim()
        merchants.optString(m).takeIf { it.isNotEmpty() }?.let { saved ->
            if (plan.isFixed(saved) || plan.categories.any { it.name == saved }) return saved to true
        }
        // An amount equal to a fixed cost (e.g. the 807 car instalment) is that fixed cost.
        plan.fixed.firstOrNull { abs(it.amount - p.amount) < 0.5 }?.let { return it.name to true }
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

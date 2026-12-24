package com.midotheeng.tally

import org.json.JSONObject
import java.util.UUID

/**
 * One investment movement, kept apart from spending: its own list, its own screen and icon, its own PDF.
 * [out] = money taken out (sold, withdrawn); otherwise money put in.
 */
data class Inv(
    val id: String = UUID.randomUUID().toString(),
    val time: Long = System.currentTimeMillis(),
    val amount: Double,
    val country: String = "AE",
    val cur: String = "AED",
    val kind: String = "Other",
    val note: String = "",
    val out: Boolean = false,
    /** For LE (non-AED) money put in: the dirhams sent for it. That part counts in the monthly budget. */
    val aedCost: Double = 0.0,
) {
    val signed get() = if (out) -amount else amount

    /**
     * Dirhams that left the monthly budget: AED put in, or the AED sent for an LE investment.
     * LE amounts themselves and money taken out never touch the budget.
     */
    val budgetAed get() = if (out) 0.0 else if (cur == "AED") amount else aedCost

    fun toJson() = JSONObject().apply {
        put("id", id); put("t", time); put("a", amount); put("co", country); put("cu", cur)
        put("k", kind); put("n", note); put("o", out); put("ac", aedCost)
    }

    companion object {
        fun fromJson(o: JSONObject) = Inv(
            id = o.getString("id"), time = o.getLong("t"), amount = o.getDouble("a"),
            country = o.optString("co", "AE").ifBlank { "AE" }, cur = o.optString("cu", "AED").ifBlank { "AED" },
            kind = o.optString("k", "Other").ifBlank { "Other" }, note = o.optString("n"), out = o.optBoolean("o"),
            aedCost = o.optDouble("ac", 0.0).let { if (it.isNaN()) 0.0 else it },
        )
    }
}

val KINDS = listOf("Gold", "Stocks", "National Bonds", "Certificate", "Property", "Savings account", "Business", "Other")

/** A guess for old entries that only had a note. */
fun guessKind(note: String): String {
    val n = note.lowercase()
    return when {
        n.contains("gold") || n.contains("ذهب") -> "Gold"
        n.contains("bond") -> "National Bonds"
        n.contains("stock") || n.contains("share") || n.contains("سهم") || n.contains("أسهم") -> "Stocks"
        n.contains("certif") || n.contains("شهاد") -> "Certificate"
        n.contains("land") || n.contains("flat") || n.contains("apartment") || n.contains("property") || n.contains("شقة") || n.contains("أرض") -> "Property"
        else -> "Other"
    }
}

/** Net (in − out) per (country, currency), UAE/AED first. Never adds AED and LE together. */
fun investTotals(inv: List<Inv>): List<Triple<String, String, Double>> =
    inv.groupBy { it.country to it.cur }
        .map { (k, l) -> Triple(k.first, k.second, l.sumOf { it.signed }) }
        .sortedWith(compareBy({ it.first != "AE" }, { it.second != "AED" }))

/** Dirhams invested out of the budget in month [key]. */
fun investedAed(inv: List<Inv>, key: Int) = inv.filter { monthKey(it.time) == key }.sumOf { it.budgetAed }

/** Net per kind, each with its currency (a kind held in two currencies shows twice). */
fun kindTotals(inv: List<Inv>): List<Triple<String, String, Double>> =
    inv.groupBy { it.kind to it.cur }
        .map { (k, l) -> Triple(k.first, k.second, l.sumOf { it.signed }) }
        .sortedByDescending { it.third }

/** One thing you invest in (Thndr, ADIB gold…): all its entries added up. */
data class Holding(val name: String, val kind: String, val country: String, val cur: String,
                   val total: Double, val count: Int, val last: Long, val aedSent: Double)

/** The name an entry belongs to: its note, or its type when there's no note. */
fun holdName(i: Inv) = i.note.trim().ifBlank { i.kind }

fun holdings(inv: List<Inv>): List<Holding> =
    inv.groupBy { Triple(holdName(it).lowercase(), it.country, it.cur) }
        .map { (_, l) ->
            val newest = l.maxBy { it.time }
            Holding(holdName(newest), newest.kind, newest.country, newest.cur,
                l.sumOf { it.signed }, l.size, newest.time, l.filter { !it.out }.sumOf { it.aedCost })
        }
        .sortedByDescending { it.last }

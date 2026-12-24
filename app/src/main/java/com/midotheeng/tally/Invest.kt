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
) {
    val signed get() = if (out) -amount else amount

    fun toJson() = JSONObject().apply {
        put("id", id); put("t", time); put("a", amount); put("co", country); put("cu", cur)
        put("k", kind); put("n", note); put("o", out)
    }

    companion object {
        fun fromJson(o: JSONObject) = Inv(
            id = o.getString("id"), time = o.getLong("t"), amount = o.getDouble("a"),
            country = o.optString("co", "AE").ifBlank { "AE" }, cur = o.optString("cu", "AED").ifBlank { "AED" },
            kind = o.optString("k", "Other").ifBlank { "Other" }, note = o.optString("n"), out = o.optBoolean("o"),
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

/** Net per kind, each with its currency (a kind held in two currencies shows twice). */
fun kindTotals(inv: List<Inv>): List<Triple<String, String, Double>> =
    inv.groupBy { it.kind to it.cur }
        .map { (k, l) -> Triple(k.first, k.second, l.sumOf { it.signed }) }
        .sortedByDescending { it.third }

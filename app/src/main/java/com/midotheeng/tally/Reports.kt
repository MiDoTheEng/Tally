package com.midotheeng.tally

import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import java.io.ByteArrayOutputStream
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** A4 PDFs made on the phone (no internet, no library): monthly spends and all investments. */
object Reports {
    private val day = SimpleDateFormat("d MMM yyyy", Locale.US)
    private val dayShort = SimpleDateFormat("EEE d MMM", Locale.US)

    fun monthLabel(key: Int): String {
        val c = Calendar.getInstance().apply { set(key / 12, key % 12, 1) }
        return SimpleDateFormat("MMMM yyyy", Locale.US).format(c.time)
    }

    fun spends(key: Int, plan: Plan, all: List<Txn>): ByteArray {
        val month = all.filter { monthKey(it.time) == key }.sortedBy { it.time }
        val variable = month.filterNot { plan.isFixed(it.category) }
        val fixedPaid = month.filter { c -> plan.fixed.any { it.name == c.category } }.sumOf { it.amount }
        val setAside = month.filter { c -> c.isAed && (plan.goals.any { it.name == c.category } || isInvest(c.category, plan)) }.sumOf { it.amount }
        val spent = variable.sumOf { it.amount }

        val w = Writer()
        w.title("Spending — ${monthLabel(key)}")
        w.small("Made ${day.format(Date())} by Spent")
        w.gap(10)
        w.heading("Summary")
        w.pair("Salary", money(plan.income))
        w.pair("Fixed costs logged (planned ${money(plan.fixedTotal)})", money(fixedPaid))
        w.pair("Savings & investments logged (planned ${money(plan.goalTotal)})", money(setAside))
        w.pair("Spent (limit ${money(plan.spendTotal)})", money(spent), bold = true)
        w.pair("Left to spend", money(plan.spendTotal - spent), bold = true)
        w.gap(10)
        w.heading("By category")
        plan.categories.forEach { c ->
            val s = variable.filter { it.category == c.name }.sumOf { it.amount }
            w.pair(c.name, "${money(s)} / ${money(c.amount)}", red = s > c.amount)
        }
        val known = plan.categories.map { it.name }.toSet()
        val orphan = variable.filter { it.category !in known }.sumOf { it.amount }
        if (orphan > 0) w.pair("Other (old categories)", money(orphan))
        w.gap(10)
        w.heading("Every entry (${month.size})")
        w.tableHead("Date", "Where / what", "Category", "AED")
        month.forEach { t ->
            w.tableRow(dayShort.format(Date(t.time)), t.note.ifBlank { "—" }, t.category,
                if (t.isAed) money(t.amount) else curMoney(t.cur, t.amount))
        }
        w.line()
        w.pair("Total of all AED entries", money(month.filter { it.isAed }.sumOf { it.amount }), bold = true)
        return w.finish()
    }

    fun investments(plan: Plan, all: List<Txn>): ByteArray {
        val inv = all.filter { isInvest(it.category, plan) }.sortedBy { it.time }
        val w = Writer()
        w.title("Investments")
        w.small("Made ${day.format(Date())} by Spent · AED and LE are kept separate, never added together")
        w.gap(10)
        w.heading("Total invested")
        investTotals(inv).forEach { (co, cu, v) -> w.pair("${countryName(co)} (${curLabel(cu)})", curMoney(cu, v), bold = true) }
        if (inv.isNotEmpty()) w.pair("Since", day.format(Date(inv.first().time)))
        w.pair("Number of payments", inv.size.toString())
        plan.goals.firstOrNull { isInvest(it.name, plan) }?.let { w.pair("Monthly goal", "AED ${money(it.amount)}") }
        w.gap(10)
        w.heading("By month")
        inv.groupBy { monthKey(it.time) }.toSortedMap().forEach { (k, l) ->
            w.pair(monthLabel(k), investTotals(l).joinToString("  ·  ") { (co, cu, v) -> "${countryName(co)} ${curMoney(cu, v)}" })
        }
        w.gap(10)
        w.heading("Every payment")
        w.tableHead("Date", "Into / note", "Country", "Amount")
        inv.forEach { t ->
            w.tableRow(day.format(Date(t.time)), t.note.ifBlank { "—" }, countryName(t.country), curMoney(t.cur, t.amount))
        }
        return w.finish()
    }

    /** Draws text top-down, starting a new page when one is full. */
    private class Writer {
        private val doc = PdfDocument()
        private var pageNo = 0
        private var page: PdfDocument.Page? = null
        private var y = 0f
        private val left = 40f
        private val right = 555f
        private val ink = Color.rgb(0x14, 0x53, 0x2D)
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        init { newPage() }

        private fun newPage() {
            page?.let { doc.finishPage(it) }
            pageNo++
            page = doc.startPage(PdfDocument.PageInfo.Builder(595, 842, pageNo).create())
            y = 50f
            val p = Paint(paint).apply { textSize = 9f; color = Color.GRAY; textAlign = Paint.Align.RIGHT }
            page!!.canvas.drawText("Page $pageNo", right, 820f, p)
        }

        private fun need(h: Float) { if (y + h > 800f) newPage() }

        private fun p(size: Float, bold: Boolean = false, color: Int = Color.BLACK, align: Paint.Align = Paint.Align.LEFT) =
            Paint(paint).apply {
                textSize = size; this.color = color; textAlign = align
                typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            }

        private fun fit(s: String, width: Float, pt: Paint): String {
            if (pt.measureText(s) <= width) return s
            var t = s
            while (t.isNotEmpty() && pt.measureText("$t…") > width) t = t.dropLast(1)
            return "$t…"
        }

        private val c get() = page!!.canvas

        fun title(s: String) { need(30f); y += 6; c.drawText(s, left, y, p(20f, true, ink)); y += 18 }
        fun small(s: String) { need(14f); c.drawText(s, left, y, p(9f, color = Color.GRAY)); y += 12 }
        fun gap(h: Int) { y += h }
        fun heading(s: String) { need(40f); c.drawText(s, left, y, p(13f, true, ink)); y += 18 }
        fun line() { need(8f); c.drawLine(left, y - 8, right, y - 8, p(1f, color = Color.LTGRAY)); y += 4 }

        fun pair(label: String, value: String, bold: Boolean = false, red: Boolean = false) {
            need(16f)
            val color = if (red) Color.rgb(0xB4, 0x23, 0x18) else Color.BLACK
            val lp = p(11f, bold, color)
            c.drawText(fit(label, 380f, lp), left, y, lp)
            c.drawText(value, right, y, p(11f, bold, color, Paint.Align.RIGHT))
            y += 16
        }

        fun tableHead(a: String, b: String, cc: String, d: String) {
            need(30f)
            val pt = p(9f, true, Color.GRAY)
            c.drawText(a, left, y, pt); c.drawText(b, 140f, y, pt); c.drawText(cc, 350f, y, pt)
            c.drawText(d, right, y, p(9f, true, Color.GRAY, Paint.Align.RIGHT))
            y += 6; c.drawLine(left, y, right, y, p(1f, color = Color.LTGRAY)); y += 12
        }

        fun tableRow(a: String, b: String, cc: String, d: String) {
            need(15f)
            val pt = p(10f)
            c.drawText(fit(a, 95f, pt), left, y, pt)
            c.drawText(fit(b, 200f, pt), 140f, y, pt)
            c.drawText(fit(cc, 140f, p(10f, color = Color.DKGRAY)), 350f, y, p(10f, color = Color.DKGRAY))
            c.drawText(d, right, y, p(10f, align = Paint.Align.RIGHT))
            y += 15
        }

        fun finish(): ByteArray {
            page?.let { doc.finishPage(it) }; page = null
            val out = ByteArrayOutputStream()
            doc.writeTo(out); doc.close()
            return out.toByteArray()
        }
    }
}

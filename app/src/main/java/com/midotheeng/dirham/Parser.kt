package com.midotheeng.dirham

data class Parsed(val amount: Double, val merchant: String, val text: String)

/** Pulls "AED 25.00 at CARREFOUR" out of a bank, Wallet or SMS notification. */
object Parser {
    const val WALLET = "com.google.android.apps.walletnfcrel"

    /** Apps whose notifications may carry a card payment. Anything else is ignored at once (cheap). */
    fun interesting(pkg: String): Boolean {
        val p = pkg.lowercase()
        return p == WALLET ||
            p.contains("adcb") || p.contains("bank") ||
            p == "com.google.android.apps.messaging" || p == "com.samsung.android.messaging" ||
            p == "com.android.mms" || p.contains("sms") || p.contains("messag")
    }

    private const val CUR = "(?:(?<![A-Za-z])AED(?![A-Za-z])|(?<![A-Za-z])Dhs?\\.?(?![A-Za-z])|د\\.?\\s?إ|درهم)"
    private const val NUM = "([0-9]{1,3}(?:,[0-9]{3})+(?:\\.[0-9]{1,2})?|[0-9]+(?:\\.[0-9]{1,2})?)"
    private val before = Regex("$CUR\\s*$NUM", RegexOption.IGNORE_CASE)
    private val after = Regex("$NUM\\s*$CUR", RegexOption.IGNORE_CASE)

    private val skip = listOf(
        "otp", "one time password", "one-time", "verification code", "passcode", " code is",
        "credited", "has been received", "payment received", "received your payment", "thank you for your payment",
        "refund", "reversal", "reversed", "cashback", "deposit", "salary", "declined", "insufficient", "failed",
        "statement", "minimum payment", "due date", "loan offer", "pre-approved", "unlock",
        "رمز", "كلمة المرور", "تم إيداع", "استرداد", "مرفوضة", "كشف",
    )
    private val spendWords = listOf(
        "purchase", "spent", "debited", "was used", "used for", "paid", "payment of", "payment to", "transaction",
        "withdraw", "pos ", "charged", "trx", "txn",
        "تم خصم", "شراء", "عملية", "سحب", "دفع", "مدين",
    )

    private val merchantRes = listOf(
        Regex("\\bat\\s+(.+?)(?:\\s+on\\s+\\d|\\s+on\\s+[0-3]?\\d[-/ ]|[.,;]\\s|\\.?$|\\s+avl|\\s+avail|\\s+bal|\\s+your|\\s+ref)", RegexOption.IGNORE_CASE),
        Regex("\\bto\\s+(.+?)(?:\\s+on\\s+\\d|[.,;]\\s|\\.?$|\\s+avl|\\s+ref)", RegexOption.IGNORE_CASE),
        Regex("لدى\\s+(.+?)(?:\\s+في\\s|[.،,]|$)"),
    )

    fun parse(pkg: String, title: String, text: String): Parsed? {
        val all = "$title\n$text"
        val low = all.lowercase()
        if (skip.any { low.contains(it) }) return null
        val isWallet = pkg == WALLET
        if (!isWallet && spendWords.none { low.contains(it) }) return null

        val m1 = before.find(all)
        val m2 = after.find(all)
        val m = listOfNotNull(m1, m2).minByOrNull { it.range.first } ?: return null
        val amount = m.groupValues[1].replace(",", "").toDoubleOrNull() ?: return null
        if (amount <= 0.0 || amount > 100_000) return null

        var merchant = ""
        for (r in merchantRes) {
            val g = r.find(text)?.groupValues?.get(1)?.trim()
            if (!g.isNullOrBlank() && !g.contains(Regex("[0-9]{4,}"))) { merchant = g; break }
        }
        // Wallet puts the shop in the title ("Carrefour") and the amount in the text.
        if (merchant.isBlank() && isWallet && title.isNotBlank() && before.find(title) == null && after.find(title) == null) {
            merchant = title.trim()
        }
        merchant = merchant.replace(Regex("\\s+"), " ").take(40).trimEnd('.', ',', ' ')
        if (merchant.isNotEmpty()) merchant = merchant.lowercase().split(" ").joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } }
        return Parsed(amount, merchant, all.take(300))
    }
}

package com.midotheeng.tally

data class Parsed(val amount: Double, val merchant: String, val text: String)

/** Pulls "AED 25.00 at CARREFOUR" out of a bank, Wallet or SMS notification. */
object Parser {
    const val WALLET = "com.google.android.apps.walletnfcrel"

    /** Apps whose notifications may carry a card payment. Anything else is ignored at once (cheap). */
    fun interesting(pkg: String): Boolean {
        val p = pkg.lowercase()
        return p == WALLET || isBank(p) ||
            p == "com.google.android.apps.messaging" || p == "com.samsung.android.messaging" ||
            p == "com.android.mms" || p.contains("sms") || p.contains("messag")
    }

    /** UAE banks (app package or SMS sender name): ADCB, ADIB, FAB, Emirates NBD, Mashreq, DIB, RAKBANK, Wio… */
    private val banks = listOf("adcb", "adib", "com.fab.", "emiratesnbd", "enbd", "mashreq", "dib", "rakbank", "wio", "bank")
    private fun isBank(s: String) = s.lowercase().let { t -> banks.any { t.contains(it) } || t.trim() == "fab" }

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

    sealed interface Result {
        /** Clearly a card payment: logged by itself. */
        data class Spend(val parsed: Parsed) : Result
        /** Has an amount but no spending word: shown for one tap to add or ignore, never lost. */
        data class Maybe(val parsed: Parsed) : Result
        object None : Result
    }

    private val balanceOnly = listOf("balance", "avl bal", "available", "رصيد")

    fun parse(pkg: String, title: String, text: String): Result {
        val all = "$title\n$text"
        val low = all.lowercase()
        if (skip.any { low.contains(it) }) return Result.None
        val isWallet = pkg == WALLET
        val sure = isWallet || spendWords.any { low.contains(it) }

        val m1 = before.find(all)
        val m2 = after.find(all)
        val m = listOfNotNull(m1, m2).minByOrNull { it.range.first } ?: return Result.None
        val amount = m.groupValues[1].replace(",", "").toDoubleOrNull() ?: return Result.None
        if (amount <= 0.0 || amount > 100_000) return Result.None
        if (!sure && balanceOnly.any { low.contains(it) }) return Result.None
        // Unsure ones only from a bank (app or SMS sender), so shop promos in SMS don't pile up.
        if (!sure && !(isBank(pkg) || isBank(title) || title.lowercase().contains("card"))) return Result.None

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
        val parsed = Parsed(amount, merchant, all.take(300))
        return if (sure) Result.Spend(parsed) else Result.Maybe(parsed)
    }
}

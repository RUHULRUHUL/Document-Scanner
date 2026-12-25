package com.bugbd.pdfocr.ocr

/** The basic facts on a shop receipt. Anything not found stays null rather than being guessed. */
data class Receipt(val shop: String?, val date: String?, val total: String?) {
    companion object {
        private val DATE = Regex(
            """\b(\d{4}[-/.]\d{1,2}[-/.]\d{1,2}|\d{1,2}[-/.]\d{1,2}[-/.](\d{4}|\d{2})|""" +
                """\d{1,2}[ -](jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec)[a-z]*[ ,-]+\d{2,4}|""" +
                """(jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec)[a-z]* \d{1,2},? \d{4})\b""",
            RegexOption.IGNORE_CASE
        )
        private val AMOUNT = Regex("""\d+(,\d+)*(\.\d{1,2})?""")

        // Most certain first: a "total" line may only count items, a "grand total" is the amount.
        private val TOTALS = listOf(
            listOf("grand total", "net total", "net payable", "amount due", "total payable", "সর্বমোট", "মোট প্রদেয়", "कुल देय"),
            listOf("total", "মোট", "कुल", "合計", "合计", "总计", "總計", "합계", "الإجمالي", "المجموع")
        )
        private val HEADINGS = listOf("receipt", "invoice", "cash memo", "bill", "রশিদ", "ক্যাশ মেমো")

        fun parse(text: String): Receipt {
            // Bangla, Hindi and Arabic digits become 0-9 so the same rules read them.
            val lines = text.lines().map { line ->
                line.trim().map { if (it.isDigit()) '0' + it.digitToInt() else it }.joinToString("")
            }.filter { it.isNotEmpty() && !it.startsWith("--- Page") }
            val shop = lines.firstOrNull { line ->
                line.count(Char::isLetter) >= 3 && HEADINGS.none { line.equals(it, true) } && !DATE.containsMatchIn(line)
            }
            val date = lines.firstNotNullOfOrNull { DATE.find(it)?.value }
            return Receipt(shop, date, total(lines))
        }

        private fun total(lines: List<String>): String? {
            for (words in TOTALS) {
                for (i in lines.indices.reversed()) {
                    val line = lines[i].lowercase()
                    if (line.contains("sub") || line.contains("উপমোট") || words.none { it in line }) continue
                    // The figure is on the same line, or printed in the next one.
                    val found = AMOUNT.findAll(lines[i]).lastOrNull()
                        ?: lines.getOrNull(i + 1)?.let { AMOUNT.findAll(it).lastOrNull() }
                    if (found != null) return found.value
                }
            }
            return null
        }
    }
}

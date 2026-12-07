package com.voicekanban.app.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/** Formats an amount with a clean leading minus sign when negative (e.g. "-$250" instead of "$-250"). */
fun formatSignedMoney(amount: Double, symbol: String): String =
    (if (amount < 0) "-" else "") + formatMoney(abs(amount), symbol)

data class CategorySpend(
    val category: String,
    val amount: Double,
    val count: Int,
    val sharePct: Double,
    val budgetLimit: Double?,
    val prevMonthAmount: Double,
) {
    val overBudget: Boolean get() = budgetLimit != null && amount > budgetLimit
    val changeVsPrevPct: Double? get() = if (prevMonthAmount > 0.0) ((amount - prevMonthAmount) / prevMonthAmount) * 100.0 else null
}

data class MonthSummaryPoint(
    val month: YearMonth,
    val label: String,
    val income: Double,
    val spent: Double,
) {
    val net: Double get() = income - spent
}

data class MonthlyExpenseReport(
    val month: YearMonth,
    val monthLabel: String,
    val income: Double,
    val spent: Double,
    val remaining: Double,
    val savingsRatePct: Double?,
    val expenseCount: Int,
    val incomeCount: Int,
    val daysElapsed: Int,
    val totalDaysInMonth: Int,
    val dailyAverage: Double,
    val projectedMonthEnd: Double,
    val dailyExpenses: List<Double>,
    val dailyIncome: List<Double>,
    val peakDay: LocalDate?,
    val peakDayAmount: Double,
    val largestExpense: Transaction?,
    val categories: List<CategorySpend>,
    val topExpenses: List<Transaction>,
    val prevMonth: YearMonth,
    val prevMonthLabel: String,
    val prevMonthSpent: Double,
    val prevMonthIncome: Double,
    val changeVsPrevPct: Double?,
    val weekdaySpent: Double,
    val weekendSpent: Double,
    val overBudgetCategories: List<CategorySpend>,
)

data class BudgetRecommendation(
    val category: String,
    val currentSpent: Double,
    val suggestedBudget: Double,
    val reason: String,
)

data class SavingTip(
    val title: String,
    val detail: String,
    val potentialSaving: String,
)

data class AiExpenseAdvice(
    val month: YearMonth,
    val monthLabel: String,
    val headline: String,
    val summary: String,
    val healthScore: Int,
    val estimatedMonthlySavings: Double,
    val topFindings: List<String>,
    val budgetRecommendations: List<BudgetRecommendation>,
    val savingTips: List<SavingTip>,
    val engine: String,
    val isOfflineFallback: Boolean = false,
)

object MoneyAnalytics {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private fun Long.toLocalDate(zone: ZoneId): LocalDate =
        Instant.ofEpochMilli(this).atZone(zone).toLocalDate()

    fun monthLabel(month: YearMonth, locale: Locale = Locale.getDefault()): String =
        "${month.month.getDisplayName(TextStyle.FULL, locale)} ${month.year}"

    fun shortMonthLabel(month: YearMonth, locale: Locale = Locale.getDefault()): String =
        month.month.getDisplayName(TextStyle.SHORT, locale)

    /** Builds a full analytical expense report for [month] using existing transactions and budgets. */
    fun buildMonthlyReport(
        transactions: List<Transaction>,
        budgets: List<Budget>,
        month: YearMonth,
        today: LocalDate = LocalDate.now(),
        zone: ZoneId = ZoneId.systemDefault(),
    ): MonthlyExpenseReport {
        val inMonth = transactions.filter { YearMonth.from(it.at.toLocalDate(zone)) == month }
        val expenses = inMonth.filter { it.type == TxType.EXPENSE }
        val incomes = inMonth.filter { it.type == TxType.INCOME }

        val spent = expenses.sumOf { it.amount }
        val income = incomes.sumOf { it.amount }
        val remaining = income - spent
        val savingsRate = if (income > 0.0) ((income - spent) / income) * 100.0 else null

        val totalDays = month.lengthOfMonth()
        val currentYm = YearMonth.from(today)
        val daysElapsed = when {
            month.isBefore(currentYm) -> totalDays
            month.isAfter(currentYm) -> 1
            else -> today.dayOfMonth.coerceIn(1, totalDays)
        }
        val dailyAverage = if (daysElapsed > 0) spent / daysElapsed else 0.0
        val projected = if (month == currentYm) dailyAverage * totalDays else spent

        val dailyExp = MutableList(totalDays) { 0.0 }
        val dailyInc = MutableList(totalDays) { 0.0 }
        var weekdaySpent = 0.0
        var weekendSpent = 0.0

        expenses.forEach { tx ->
            val d = tx.at.toLocalDate(zone)
            val idx = (d.dayOfMonth - 1).coerceIn(0, totalDays - 1)
            dailyExp[idx] += tx.amount
            if (d.dayOfWeek == DayOfWeek.SATURDAY || d.dayOfWeek == DayOfWeek.SUNDAY) {
                weekendSpent += tx.amount
            } else {
                weekdaySpent += tx.amount
            }
        }
        incomes.forEach { tx ->
            val d = tx.at.toLocalDate(zone)
            val idx = (d.dayOfMonth - 1).coerceIn(0, totalDays - 1)
            dailyInc[idx] += tx.amount
        }

        var peakDay: LocalDate? = null
        var peakAmt = 0.0
        dailyExp.forEachIndexed { idx, amt ->
            if (amt > peakAmt) {
                peakAmt = amt
                peakDay = month.atDay(idx + 1)
            }
        }

        val prevMonth = month.minusMonths(1)
        val prevInMonth = transactions.filter { YearMonth.from(it.at.toLocalDate(zone)) == prevMonth }
        val prevExpenses = prevInMonth.filter { it.type == TxType.EXPENSE }
        val prevSpent = prevExpenses.sumOf { it.amount }
        val prevIncome = prevInMonth.filter { it.type == TxType.INCOME }.sumOf { it.amount }
        val prevByCat = prevExpenses.groupBy { it.category }.mapValues { e -> e.value.sumOf { it.amount } }
        val changeVsPrev = if (prevSpent > 0.0) ((spent - prevSpent) / prevSpent) * 100.0 else null

        val grouped = expenses.groupBy { it.category }
        val allCats = grouped.keys.toList()
        val categories = allCats.map { cat ->
            val list = grouped[cat].orEmpty()
            val amt = list.sumOf { it.amount }
            val limit = budgets.firstOrNull { it.category.equals(cat, true) }?.limit
            val prevAmt = prevByCat.entries.firstOrNull { it.key.equals(cat, true) }?.value ?: 0.0
            CategorySpend(
                category = cat,
                amount = amt,
                count = list.size,
                sharePct = if (spent > 0.0) (amt / spent) * 100.0 else 0.0,
                budgetLimit = limit,
                prevMonthAmount = prevAmt,
            )
        }.sortedByDescending { it.amount }

        val topExpenses = expenses.sortedByDescending { it.amount }.take(5)
        val overBudget = categories.filter { it.overBudget }

        return MonthlyExpenseReport(
            month = month,
            monthLabel = monthLabel(month),
            income = income,
            spent = spent,
            remaining = remaining,
            savingsRatePct = savingsRate,
            expenseCount = expenses.size,
            incomeCount = incomes.size,
            daysElapsed = daysElapsed,
            totalDaysInMonth = totalDays,
            dailyAverage = dailyAverage,
            projectedMonthEnd = projected,
            dailyExpenses = dailyExp,
            dailyIncome = dailyInc,
            peakDay = peakDay,
            peakDayAmount = peakAmt,
            largestExpense = topExpenses.firstOrNull(),
            categories = categories,
            topExpenses = topExpenses,
            prevMonth = prevMonth,
            prevMonthLabel = monthLabel(prevMonth),
            prevMonthSpent = prevSpent,
            prevMonthIncome = prevIncome,
            changeVsPrevPct = changeVsPrev,
            weekdaySpent = weekdaySpent,
            weekendSpent = weekendSpent,
            overBudgetCategories = overBudget,
        )
    }

    /** Returns 6 consecutive monthly income/spending points ending at [endMonth]. */
    fun sixMonthTrend(
        transactions: List<Transaction>,
        endMonth: YearMonth,
        zone: ZoneId = ZoneId.systemDefault(),
    ): List<MonthSummaryPoint> {
        val months = (5 downTo 0).map { endMonth.minusMonths(it.toLong()) }
        val byYm = transactions.groupBy { YearMonth.from(it.at.toLocalDate(zone)) }
        return months.map { ym ->
            val list = byYm[ym].orEmpty()
            MonthSummaryPoint(
                month = ym,
                label = shortMonthLabel(ym),
                income = list.filter { it.type == TxType.INCOME }.sumOf { it.amount },
                spent = list.filter { it.type == TxType.EXPENSE }.sumOf { it.amount },
            )
        }
    }

    /** Formats a clean plain-text monthly expense report for Copy / Share. */
    fun formatReportShareText(report: MonthlyExpenseReport, currency: String): String {
        val sb = StringBuilder()
        sb.appendLine("Voxban Expense Report - ${report.monthLabel}")
        sb.appendLine("Total Spent: ${formatMoney(report.spent, currency)} (${report.expenseCount} expenses)")
        sb.appendLine("Total Income: ${formatMoney(report.income, currency)}")
        sb.appendLine("Remaining Balance: ${formatSignedMoney(report.remaining, currency)}")
        report.savingsRatePct?.let { sb.appendLine("Savings Rate: ${it.roundToInt()}%") }
        sb.appendLine("Daily Average: ${formatMoney(report.dailyAverage, currency)} / day")
        if (report.daysElapsed < report.totalDaysInMonth) {
            sb.appendLine("Projected Month-End Spend: ${formatMoney(report.projectedMonthEnd, currency)}")
        }
        report.changeVsPrevPct?.let { pct ->
            val dir = if (pct >= 0) "+" else ""
            sb.appendLine("Vs ${report.prevMonthLabel}: $dir${pct.roundToInt()}% (${formatMoney(report.prevMonthSpent, currency)})")
        }
        if (report.categories.isNotEmpty()) {
            sb.appendLine()
            sb.appendLine("Spending by Category:")
            report.categories.forEach { cat ->
                val bText = cat.budgetLimit?.let { " (budget ${formatMoney(it, currency)})" } ?: ""
                sb.appendLine("- ${cat.category}: ${formatMoney(cat.amount, currency)} (${cat.sharePct.roundToInt()}%, ${cat.count}x)$bText")
            }
        }
        if (report.topExpenses.isNotEmpty()) {
            sb.appendLine()
            sb.appendLine("Largest Expenses:")
            val fmt = DateTimeFormatter.ofPattern("d MMM")
            report.topExpenses.forEach { tx ->
                val d = Instant.ofEpochMilli(tx.at).atZone(ZoneId.systemDefault()).toLocalDate().format(fmt)
                val label = tx.note.ifBlank { tx.category }
                sb.appendLine("- $d · $label (${tx.category}): ${formatMoney(tx.amount, currency)}")
            }
        }
        return sb.toString().trim()
    }

    /** Builds system + user prompts instructing the AI to analyze last month's expenses and return actionable JSON advice. */
    fun buildAiPromptForMonth(
        report: MonthlyExpenseReport,
        budgets: List<Budget>,
        currency: String,
        language: AppLanguage,
        userName: String,
        currentMonthReport: MonthlyExpenseReport? = null,
    ): Pair<String, String> {
        val who = userName.trim().takeIf { it.isNotEmpty() }?.let { " for $it" } ?: ""
        val system = """
You are Voxban's personal finance and budgeting coach$who.
Analyze the user's real expense report from ${report.monthLabel} and provide practical, specific, encouraging suggestions to improve their monthly budget and save more money.
Write all text fields in ${language.label} (${language.nativeName}). Keep numbers exact in currency $currency.
Reply with ONLY valid JSON matching this exact structure (no markdown code fences, no extra prose):
{
  "headline": "Short 1-sentence headline summarizing last month",
  "healthScore": 74,
  "summary": "2-3 concise sentences about income vs spending, biggest drivers, and main opportunity.",
  "estimatedMonthlySavings": 250,
  "topFindings": ["Specific finding 1 with real figures", "Specific finding 2", "Specific finding 3"],
  "budgetRecommendations": [
    {"category": "Food", "currentSpent": 600, "suggestedBudget": 480, "reason": "Brief concrete reason"}
  ],
  "savingTips": [
    {"title": "Short actionable title", "detail": "Concrete practical advice referencing their actual habits", "potentialSaving": "Save ~$currency 120/mo"}
  ]
}
Rules:
- healthScore must be an integer 0..100.
- Provide 2-4 topFindings, 2-4 budgetRecommendations (using exact category names from the report), and 3-5 savingTips.
- Every suggestedBudget must be a realistic positive number slightly lower than overspent categories or protective for top categories.
- Never invent transactions that are not in the data.
        """.trimIndent()

        val catLines = if (report.categories.isEmpty()) "(no expenses)" else report.categories.joinToString("\n") { c ->
            val bud = c.budgetLimit?.let { " | budget=${formatMoney(it, currency)}" } ?: " | no budget set"
            val prev = if (c.prevMonthAmount > 0) " | month before=${formatMoney(c.prevMonthAmount, currency)}" else ""
            "- ${c.category}: ${formatMoney(c.amount, currency)} (${c.sharePct.roundToInt()}% share, ${c.count} transactions$bud$prev)"
        }
        val topLines = if (report.topExpenses.isEmpty()) "(none)" else report.topExpenses.joinToString("\n") { tx ->
            "- ${tx.category}: ${formatMoney(tx.amount, currency)}" + if (tx.note.isNotBlank()) " (${tx.note})" else ""
        }
        val curBudgets = if (budgets.isEmpty()) "none" else budgets.joinToString(", ") { "${it.category}: ${formatMoney(it.limit, currency)}" }
        val curContext = currentMonthReport?.takeIf { it.spent > 0 }?.let {
            "\nCurrent month so far (${it.monthLabel}, day ${it.daysElapsed}/${it.totalDaysInMonth}): spent ${formatMoney(it.spent, currency)}, projected ${formatMoney(it.projectedMonthEnd, currency)}."
        }.orEmpty()

        val userPrompt = """
Analyze my expenses for ${report.monthLabel}:
- Currency: $currency
- Total Income: ${formatMoney(report.income, currency)} (${report.incomeCount} entries)
- Total Expenses: ${formatMoney(report.spent, currency)} (${report.expenseCount} entries)
- Net Remaining: ${formatSignedMoney(report.remaining, currency)}
- Savings Rate: ${report.savingsRatePct?.let { "${it.roundToInt()}%" } ?: "N/A (no income logged)"}
- Daily Average Spend: ${formatMoney(report.dailyAverage, currency)}
- Weekday Spend: ${formatMoney(report.weekdaySpent, currency)} | Weekend Spend: ${formatMoney(report.weekendSpent, currency)}
- Existing Budgets: $curBudgets

Category Breakdown:
$catLines

Largest Individual Expenses:
$topLines$curContext

Give me a concrete budget plan and practical savings advice.
        """.trimIndent()

        return system to userPrompt
    }

    /** Parses LLM advice JSON (with repair & graceful fallback if a model returns prose). */
    fun parseAiAdvice(raw: String, report: MonthlyExpenseReport, currency: String, engine: String): AiExpenseAdvice {
        val cleaned = raw
            .replace(Regex("""<(?:think|thought|reasoning)>[\s\S]*?</(?:think|thought|reasoning)>""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""<\|thought\|>[\s\S]*?<\|/thought\|>""", RegexOption.IGNORE_CASE), "")
            .trim()
            .removePrefix("```json").removePrefix("```JSON").removePrefix("```")
            .removeSuffix("```").trim()

        val candidate = extractFirstJsonObject(cleaned) ?: cleaned
        val obj = runCatching { json.parseToJsonElement(candidate).jsonObject }.getOrNull()
            ?: runCatching { json.parseToJsonElement(repairJson(candidate)).jsonObject }.getOrNull()

        if (obj != null) {
            val headline = obj.str("headline") ?: obj.str("title")
                ?: "Budget review for ${report.monthLabel}"
            val summary = obj.str("summary") ?: obj.str("overview") ?: obj.str("reply") ?: ""
            val score = (obj["healthScore"]?.jsonPrimitive?.intOrNull ?: computeHealthScore(report)).coerceIn(0, 100)
            val estSavings = obj["estimatedMonthlySavings"]?.jsonPrimitive?.doubleOrNull?.coerceAtLeast(0.0)
                ?: estimatePotentialSavings(report)
            val findings = (obj["topFindings"] as? JsonArray)
                ?.mapNotNull { runCatching { it.jsonPrimitive.contentOrNull?.trim() }.getOrNull() }
                ?.filter { it.isNotEmpty() }
                .orEmpty()
            val recs = (obj["budgetRecommendations"] as? JsonArray)?.mapNotNull { el ->
                val o = el as? JsonObject ?: return@mapNotNull null
                val cat = o.str("category") ?: return@mapNotNull null
                val suggested = o["suggestedBudget"]?.jsonPrimitive?.doubleOrNull ?: return@mapNotNull null
                if (suggested <= 0.0) return@mapNotNull null
                val current = o["currentSpent"]?.jsonPrimitive?.doubleOrNull
                    ?: report.categories.firstOrNull { it.category.equals(cat, true) }?.amount ?: 0.0
                val reason = o.str("reason") ?: "Helps keep $cat spending balanced."
                BudgetRecommendation(cat, current, suggested, reason)
            }.orEmpty()
            val tips = (obj["savingTips"] as? JsonArray)?.mapNotNull { el ->
                val o = el as? JsonObject ?: return@mapNotNull null
                val title = o.str("title") ?: return@mapNotNull null
                val detail = o.str("detail") ?: o.str("description") ?: ""
                val saving = o.str("potentialSaving") ?: ""
                SavingTip(title, detail, saving)
            }.orEmpty()

            if (summary.isNotBlank() || findings.isNotEmpty() || tips.isNotEmpty() || recs.isNotEmpty()) {
                val fallback = localSmartAdvice(report, currency, engine)
                return AiExpenseAdvice(
                    month = report.month,
                    monthLabel = report.monthLabel,
                    headline = headline,
                    summary = summary.ifBlank { fallback.summary },
                    healthScore = score,
                    estimatedMonthlySavings = estSavings,
                    topFindings = findings.ifEmpty { fallback.topFindings },
                    budgetRecommendations = recs.ifEmpty { fallback.budgetRecommendations },
                    savingTips = tips.ifEmpty { fallback.savingTips },
                    engine = engine,
                    isOfflineFallback = false,
                )
            }
        }

        // Plain-text prose returned by model: wrap cleanly with local budget recs so UX stays rich
        val plain = cleaned.replace(Regex("""```[\s\S]*?```"""), "").trim()
        val local = localSmartAdvice(report, currency, engine)
        return if (plain.length >= 25 && !plain.startsWith("{")) {
            val lines = plain.lines().map { it.trim().trimStart('-', '*', '•', ' ') }.filter { it.isNotBlank() }
            local.copy(
                headline = lines.firstOrNull()?.take(90) ?: local.headline,
                summary = lines.take(4).joinToString(" "),
                engine = engine,
                isOfflineFallback = false,
            )
        } else {
            local
        }
    }

    /** Smart deterministic local financial analysis when no cloud key or local Gemma 4 model is active yet. */
    fun localSmartAdvice(report: MonthlyExpenseReport, currency: String, engineLabel: String): AiExpenseAdvice {
        val score = computeHealthScore(report)
        val estSavings = estimatePotentialSavings(report)
        val topCat = report.categories.firstOrNull()

        val headline = when {
            report.spent <= 0.0 -> "No expenses logged in ${report.monthLabel}"
            report.income > 0.0 && report.remaining < 0.0 ->
                "Spending exceeded income by ${formatMoney(abs(report.remaining), currency)} in ${report.monthLabel}"
            report.overBudgetCategories.isNotEmpty() ->
                "${report.overBudgetCategories.size} categor${if (report.overBudgetCategories.size == 1) "y" else "ies"} went over budget in ${report.monthLabel}"
            topCat != null && topCat.sharePct >= 40.0 ->
                "${topCat.category} made up ${topCat.sharePct.roundToInt()}% of your ${report.monthLabel} spending"
            else ->
                "You can trim about ${formatMoney(estSavings, currency)}/mo from your ${report.monthLabel} habits"
        }

        val summary = buildString {
            append("In ${report.monthLabel}, you spent ${formatMoney(report.spent, currency)} across ${report.expenseCount} expense${if (report.expenseCount == 1) "" else "s"}")
            if (report.income > 0.0) {
                val rate = report.savingsRatePct?.roundToInt() ?: 0
                append(" against ${formatMoney(report.income, currency)} income (${rate}% savings rate).")
            } else {
                append(" (averaging ${formatMoney(report.dailyAverage, currency)}/day).")
            }
            if (topCat != null) {
                append(" Your biggest category was ${topCat.category} at ${formatMoney(topCat.amount, currency)}.")
            }
        }

        val findings = buildList {
            topCat?.let {
                add("${it.category} led spending at ${formatMoney(it.amount, currency)} (${it.sharePct.roundToInt()}% of total, ${it.count} transactions).")
            }
            if (report.overBudgetCategories.isNotEmpty()) {
                val names = report.overBudgetCategories.joinToString(", ") { c ->
                    "${c.category} (+${formatMoney(c.amount - (c.budgetLimit ?: 0.0), currency)})"
                }
                add("Over budget in $names.")
            }
            val totalDaySplit = report.weekdaySpent + report.weekendSpent
            if (totalDaySplit > 0.0) {
                val weekendDaily = report.weekendSpent / 8.5
                val weekdayDaily = report.weekdaySpent / 21.5
                if (weekendDaily > weekdayDaily * 1.25 && report.weekendSpent > 0.0) {
                    add("Weekend daily spending (${formatMoney(weekendDaily, currency)}/day) ran higher than weekdays (${formatMoney(weekdayDaily, currency)}/day).")
                }
            }
            report.largestExpense?.let { big ->
                val label = big.note.ifBlank { big.category }
                add("Largest single expense was ${formatMoney(big.amount, currency)} for $label.")
            }
        }.take(4)

        val fixedCats = setOf("Rent", "Bills", "Education", "Health")
        val recs = report.categories.take(4).mapNotNull { cat ->
            if (cat.amount <= 0.0) return@mapNotNull null
            val trimFactor = when {
                cat.overBudget -> 0.90
                cat.category in fixedCats -> 0.98
                cat.sharePct >= 30.0 -> 0.82
                else -> 0.88
            }
            val rawTarget = if (cat.overBudget && cat.budgetLimit != null) {
                // Keep near their existing budget if realistic, else step down by 12%
                maxOf(cat.budgetLimit, cat.amount * 0.88)
            } else {
                cat.amount * trimFactor
            }
            val rounded = roundFriendlyBudget(rawTarget)
            val reason = when {
                cat.overBudget && cat.budgetLimit != null ->
                    "You spent ${formatMoney(cat.amount, currency)} vs your ${formatMoney(cat.budgetLimit, currency)} limit."
                cat.budgetLimit == null ->
                    "No budget set yet; capping at ${formatMoney(rounded, currency)} trims ${((1.0 - rounded / cat.amount) * 100).roundToInt().coerceAtLeast(0)}%."
                else ->
                    "Keeping a tighter target protects your monthly savings goal."
            }
            BudgetRecommendation(cat.category, cat.amount, rounded, reason)
        }

        val tips = buildList {
            report.categories.firstOrNull { it.category !in fixedCats }?.let { disc ->
                val save = roundFriendlyBudget(disc.amount * 0.15)
                add(
                    SavingTip(
                        title = "Cap ${disc.category} with a weekly envelope",
                        detail = "Split ${formatMoney(disc.amount * 0.85, currency)} into 4 weekly allowances so ${disc.category} does not quietly expand mid-month.",
                        potentialSaving = "Save ~${formatMoney(save, currency)}/mo",
                    ),
                )
            }
            val frequent = report.categories.firstOrNull { it.count >= 5 }
            if (frequent != null) {
                val avg = frequent.amount / frequent.count
                val save = roundFriendlyBudget(avg * 2.0)
                add(
                    SavingTip(
                        title = "Trim small repeat ${frequent.category} purchases",
                        detail = "You logged ${frequent.count} ${frequent.category} transactions averaging ${formatMoney(avg, currency)} each. Skipping just 2 per month adds up quickly.",
                        potentialSaving = "Save ~${formatMoney(save, currency)}/mo",
                    ),
                )
            }
            if (report.income > 0.0) {
                val targetSave = roundFriendlyBudget(report.income * 0.20)
                add(
                    SavingTip(
                        title = "Pay yourself first (20% rule)",
                        detail = "Move ${formatMoney(targetSave, currency)} to savings right when income arrives, then spend from what remains.",
                        potentialSaving = "Target ${formatMoney(targetSave, currency)}/mo",
                    ),
                )
            } else {
                add(
                    SavingTip(
                        title = "Log your monthly income too",
                        detail = "Recording salary or freelance income unlocks exact savings-rate tracking and smarter budget ratios.",
                        potentialSaving = "Better visibility",
                    ),
                )
            }
            val unbudgeted = report.categories.filter { it.budgetLimit == null }
            if (unbudgeted.isNotEmpty()) {
                val topUn = unbudgeted.first()
                add(
                    SavingTip(
                        title = "Add budgets to your top categories",
                        detail = "${topUn.category} (${formatMoney(topUn.amount, currency)}) has no monthly limit yet. Tap Apply above to turn on live overspend alerts.",
                        potentialSaving = "Prevent overspending",
                    ),
                )
            }
        }.take(4)

        return AiExpenseAdvice(
            month = report.month,
            monthLabel = report.monthLabel,
            headline = headline,
            summary = summary,
            healthScore = score,
            estimatedMonthlySavings = estSavings,
            topFindings = findings,
            budgetRecommendations = recs,
            savingTips = tips,
            engine = engineLabel,
            isOfflineFallback = true,
        )
    }

    private fun computeHealthScore(report: MonthlyExpenseReport): Int {
        if (report.spent <= 0.0) return 80
        var score = 72
        val rate = report.savingsRatePct
        if (rate != null) {
            score = when {
                rate >= 30.0 -> 92
                rate >= 20.0 -> 84
                rate >= 10.0 -> 74
                rate >= 0.0 -> 62
                else -> 42
            }
        }
        score -= report.overBudgetCategories.size * 8
        if (report.categories.firstOrNull()?.sharePct ?: 0.0 > 55.0) score -= 6
        return score.coerceIn(20, 98)
    }

    private fun estimatePotentialSavings(report: MonthlyExpenseReport): Double {
        if (report.spent <= 0.0) return 0.0
        val fixed = setOf("Rent", "Bills", "Education", "Health")
        val discretionary = report.categories.filter { it.category !in fixed }.sumOf { it.amount }
        val base = if (discretionary > 0.0) discretionary * 0.15 else report.spent * 0.10
        return roundFriendlyBudget(base)
    }

    private fun roundFriendlyBudget(value: Double): Double = when {
        value <= 0.0 -> 0.0
        value < 50.0 -> kotlin.math.ceil(value / 5.0) * 5.0
        value < 500.0 -> kotlin.math.ceil(value / 10.0) * 10.0
        value < 5000.0 -> kotlin.math.ceil(value / 50.0) * 50.0
        else -> kotlin.math.ceil(value / 100.0) * 100.0
    }

    private fun JsonObject.str(key: String): String? =
        this[key]?.let { runCatching { it.jsonPrimitive.contentOrNull?.trim() }.getOrNull() }?.takeIf { it.isNotEmpty() }

    private fun extractFirstJsonObject(s: String): String? {
        val start = s.indexOf('{')
        val end = s.lastIndexOf('}')
        return if (start >= 0 && end > start) s.substring(start, end + 1) else null
    }

    private fun repairJson(candidate: String): String {
        val sb = StringBuilder(candidate.length + 16)
        var inStr = false
        var escaped = false
        for (ch in candidate) {
            if (inStr) {
                when {
                    escaped -> { sb.append(ch); escaped = false }
                    ch == '\\' -> { sb.append(ch); escaped = true }
                    ch == '"' -> { sb.append(ch); inStr = false }
                    ch == '\n' -> sb.append("\\n")
                    ch == '\r' -> Unit
                    ch == '\t' -> sb.append("\\t")
                    else -> sb.append(ch)
                }
            } else {
                if (ch == '"') inStr = true
                sb.append(ch)
            }
        }
        return sb.toString().replace(Regex(""",\s*([}\]])"""), "$1")
    }
}

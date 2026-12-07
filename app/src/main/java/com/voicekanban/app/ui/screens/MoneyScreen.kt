package com.voicekanban.app.ui.screens

import android.app.DatePickerDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Assessment
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Savings
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.voicekanban.app.data.AiExpenseAdvice
import com.voicekanban.app.data.EXPENSE_CATEGORIES
import com.voicekanban.app.data.INCOME_CATEGORIES
import com.voicekanban.app.data.MoneyAnalytics
import com.voicekanban.app.data.MonthlyExpenseReport
import com.voicekanban.app.data.Transaction
import com.voicekanban.app.data.TxType
import com.voicekanban.app.data.categoryEmoji
import com.voicekanban.app.data.formatMoney
import com.voicekanban.app.data.formatSignedMoney
import com.voicekanban.app.data.newId
import com.voicekanban.app.ui.MainViewModel
import com.voicekanban.app.ui.ToastKind
import com.voicekanban.app.ui.components.ChartSeries
import com.voicekanban.app.ui.components.Chip
import com.voicekanban.app.ui.components.DonutChart
import com.voicekanban.app.ui.components.LegendRow
import com.voicekanban.app.ui.components.LineAreaChart
import com.voicekanban.app.ui.components.MultiLineAreaChart
import com.voicekanban.app.ui.components.ProgressRing
import com.voicekanban.app.ui.components.SwipeActionCard
import com.voicekanban.app.ui.components.SwipeActionSpec
import com.voicekanban.app.ui.components.SwipeStepContainer
import com.voicekanban.app.ui.theme.VK
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

private val zone: ZoneId get() = ZoneId.systemDefault()
private fun Long.date(): LocalDate = Instant.ofEpochMilli(this).atZone(zone).toLocalDate()

private val MONEY_CAT_COLORS = listOf(
    Color(0xFF8BE28B), Color(0xFF6366F1), Color(0xFFF59E0B), Color(0xFF06B6D4),
    Color(0xFFEC4899), Color(0xFFEF4444), Color(0xFF14B8A6), Color(0xFFA855F7),
)

private enum class MoneyGraphTab(val label: String) {
    DAILY("Daily"),
    SIX_MONTHS("6 Months"),
    CATEGORIES("Categories"),
}

/** Money manager: monthly income / spending, cashflow graph, expense report, AI budget coach, interactive calendar, categories with budgets, and every transaction. */
@Composable
fun MoneyScreen(vm: MainViewModel) {
    val c = VK.colors
    val app by vm.state.collectAsState()
    val cur = vm.currency
    var month by remember { mutableStateOf(YearMonth.now()) }
    var showCalendar by remember { mutableStateOf(false) }
    var selectedDay by remember { mutableStateOf<LocalDate?>(null) }
    var editing by remember { mutableStateOf<Transaction?>(null) }
    var budgetFor by remember { mutableStateOf<String?>(null) }
    var showReportSheet by remember { mutableStateOf(false) }
    var aiAdviceMonth by remember { mutableStateOf<YearMonth?>(null) }

    // Keep selectedDay within the currently displayed month
    LaunchedEffect(month) {
        if (selectedDay != null && YearMonth.from(selectedDay) != month) {
            selectedDay = null
        }
    }

    val inMonth = app.transactions.filter { YearMonth.from(it.at.date()) == month }.sortedByDescending { it.at }
    val byDay = remember(inMonth) { inMonth.groupBy { it.at.date() } }
    val visibleTx = selectedDay?.let { d -> byDay[d].orEmpty() } ?: inMonth
    val byCat = inMonth.filter { it.type == TxType.EXPENSE }.groupBy { it.category }.mapValues { e -> e.value.sumOf { it.amount } }
    val cats = (byCat.keys + app.budgets.map { it.category }).distinct().sortedByDescending { byCat[it] ?: 0.0 }
    val monthLabel = "${month.month.getDisplayName(TextStyle.FULL, Locale.getDefault())} ${month.year}"

    val selectedMonthReport = remember(app.transactions, app.budgets, month) {
        MoneyAnalytics.buildMonthlyReport(app.transactions, app.budgets, month)
    }
    val sixMonthTrend = remember(app.transactions, month) {
        MoneyAnalytics.sixMonthTrend(app.transactions, month)
    }
    val currentMonth = YearMonth.now()
    val thisMonthReport = remember(app.transactions, app.budgets, currentMonth) {
        MoneyAnalytics.buildMonthlyReport(app.transactions, app.budgets, currentMonth)
    }

    fun newTxFor(type: TxType): Transaction {
        val day = selectedDay ?: LocalDate.now().takeIf { YearMonth.from(it) == month } ?: month.atDay(1)
        val at = day.atTime(LocalTime.now()).atZone(zone).toInstant().toEpochMilli()
        return Transaction(newId("t"), 0.0, type, at = at)
    }

    Column(Modifier.fillMaxSize().background(c.background)) {
        ScreenHeader(
            title = "Money",
            subtitle = "$monthLabel · ${inMonth.size} transaction${if (inMonth.size == 1) "" else "s"}",
            leading = { HeaderButton(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, "Previous month") { month = month.minusMonths(1) } },
            trailing = {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    HeaderButton(Icons.Rounded.CalendarMonth, "Money calendar", active = showCalendar) {
                        showCalendar = !showCalendar
                        if (!showCalendar) selectedDay = null
                    }
                    if (month < YearMonth.now()) HeaderButton(Icons.AutoMirrored.Rounded.KeyboardArrowRight, "Next month") { month = month.plusMonths(1) }
                    else HeaderButton(Icons.Rounded.Add, "Add transaction") { editing = newTxFor(TxType.EXPENSE) }
                }
            },
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Pill("Overview", !showCalendar, Modifier.weight(1f), Icons.Rounded.AccountBalanceWallet) {
                    showCalendar = false
                    selectedDay = null
                }
                Pill("Calendar", showCalendar, Modifier.weight(1f), Icons.Rounded.CalendarMonth) {
                    showCalendar = true
                }
            }
        }

        val r = VK.responsive
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = r.gutter, end = r.gutter, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (showCalendar) {
                item {
                    MoneyCalendarCard(
                        month = month,
                        selectedDay = selectedDay,
                        byDay = byDay,
                        currency = cur,
                        onPrevMonth = { month = month.minusMonths(1) },
                        onNextMonth = { month = month.plusMonths(1) },
                        onSelectDay = { d -> selectedDay = if (selectedDay == d) null else d },
                    )
                }
                selectedDay?.let { day ->
                    val dayList = byDay[day].orEmpty()
                    val dayInc = dayList.filter { it.type == TxType.INCOME }.sumOf { it.amount }
                    val daySpent = dayList.filter { it.type == TxType.EXPENSE }.sumOf { it.amount }
                    item {
                        Column(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(c.raised)
                                .border(1.dp, c.border, RoundedCornerShape(22.dp)).padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(day.format(DateTimeFormatter.ofPattern("EEEE, d MMMM")), style = MaterialTheme.typography.titleMedium, color = c.ink)
                                    Text(
                                        "${dayList.size} transaction${if (dayList.size == 1) "" else "s"} · +${formatMoney(dayInc, cur)} · -${formatMoney(daySpent, cur)}",
                                        fontSize = 12.sp,
                                        color = c.inkSecondary,
                                    )
                                }
                                Chip("Full month") { selectedDay = null }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    onClick = { editing = newTxFor(TxType.EXPENSE) },
                                    Modifier.weight(1f).height(42.dp),
                                    shape = CircleShape,
                                    colors = ButtonDefaults.buttonColors(containerColor = c.ink, contentColor = c.raised),
                                ) { Text("- Expense", fontSize = 13.sp, fontWeight = FontWeight.SemiBold) }
                                Button(
                                    onClick = { editing = newTxFor(TxType.INCOME) },
                                    Modifier.weight(1f).height(42.dp),
                                    shape = CircleShape,
                                    border = BorderStroke(1.dp, c.buttonBorder),
                                    colors = ButtonDefaults.buttonColors(containerColor = c.surface, contentColor = c.ink),
                                ) { Text("+ Income", fontSize = 13.sp, fontWeight = FontWeight.SemiBold) }
                            }
                        }
                    }
                }
            } else {
                // Swipeable monthly summary card (swipe left/right to glide across months)
                item {
                    SwipeStepContainer(
                        modifier = Modifier.fillMaxWidth(),
                        canSwipeLeft = month < YearMonth.now(),
                        canSwipeRight = true,
                        onSwipeLeft = { if (month < YearMonth.now()) month = month.plusMonths(1) },
                        onSwipeRight = { month = month.minusMonths(1) },
                    ) {
                        AnimatedContent(
                            targetState = month,
                            transitionSpec = {
                                val dir = if (targetState.isAfter(initialState)) 1 else -1
                                (fadeIn(tween(180)) + slideInHorizontally(tween(240)) { dir * it / 3 })
                                    .togetherWith(fadeOut(tween(140)) + slideOutHorizontally(tween(200)) { -dir * it / 3 })
                            },
                            label = "moneyMonthSwipe",
                        ) { m ->
                            val mList = app.transactions.filter { YearMonth.from(it.at.date()) == m }
                            val mInc = mList.filter { it.type == TxType.INCOME }.sumOf { it.amount }
                            val mSpent = mList.filter { it.type == TxType.EXPENSE }.sumOf { it.amount }
                            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(c.limeTile).padding(if (r.isCompactWidth) 16.dp else 20.dp)) {
                                Text(
                                    "Remaining balance · ${m.month.getDisplayName(TextStyle.SHORT, Locale.getDefault())} ${m.year}",
                                    fontSize = 12.sp,
                                    color = c.onLime.copy(alpha = 0.7f),
                                    fontWeight = FontWeight.Medium,
                                )
                                Text(
                                    formatSignedMoney(mInc - mSpent, cur),
                                    fontSize = if (r.isCompactWidth) 30.sp else 38.sp,
                                    lineHeight = if (r.isCompactWidth) 36.sp else 44.sp,
                                    color = c.onLime,
                                    letterSpacing = (-1).sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Stat(Modifier.weight(1f), "Income", formatMoney(mInc, cur), c.low)
                                    Stat(Modifier.weight(1f), "Spent", formatMoney(mSpent, cur), c.high)
                                }
                            }
                        }
                    }
                }

                // Quick add buttons
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            onClick = { editing = newTxFor(TxType.EXPENSE) }, Modifier.weight(1f).height(48.dp), shape = CircleShape,
                            colors = ButtonDefaults.buttonColors(containerColor = c.ink, contentColor = c.raised),
                        ) { Text("- Expense", fontWeight = FontWeight.SemiBold) }
                        Button(
                            onClick = { editing = newTxFor(TxType.INCOME) }, Modifier.weight(1f).height(48.dp), shape = CircleShape,
                            border = BorderStroke(1.dp, c.buttonBorder),
                            colors = ButtonDefaults.buttonColors(containerColor = c.raised, contentColor = c.ink),
                        ) { Text("+ Income", fontWeight = FontWeight.SemiBold) }
                    }
                }

                // New Feature: This Month Expense Report button + AI Last Month Budget & Savings Coach button
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            onClick = { showReportSheet = true },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                            shape = RoundedCornerShape(18.dp),
                            border = BorderStroke(1.dp, c.buttonBorder),
                            colors = ButtonDefaults.buttonColors(containerColor = c.raised, contentColor = c.ink),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                        ) {
                            Icon(Icons.Rounded.Assessment, null, tint = c.accentText, modifier = Modifier.size(17.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                "Expense Report",
                                fontSize = if (r.isCompactWidth) 12.sp else 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Button(
                            onClick = { aiAdviceMonth = YearMonth.now().minusMonths(1) },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                            shape = RoundedCornerShape(18.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = c.limeTile, contentColor = c.onLime),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                        ) {
                            Icon(Icons.Rounded.AutoAwesome, null, tint = c.onLime, modifier = Modifier.size(17.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                "AI Savings Tips",
                                fontSize = if (r.isCompactWidth) 12.sp else 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }

                // Money Manager Graph (Daily Cashflow / 6-Month Trend / Category Split)
                item {
                    MoneyGraphCard(
                        report = selectedMonthReport,
                        sixMonthTrend = sixMonthTrend,
                        currency = cur,
                    )
                }

                item {
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(c.surface).border(1.dp, c.border, RoundedCornerShape(18.dp))
                            .clickable { vm.openAssistant(false) }.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Rounded.AutoAwesome, null, tint = c.accentText, modifier = Modifier.size(16.dp)); Spacer(Modifier.width(10.dp))
                        Text("Or just tell Voice AI: “I spent 250 on lunch” · “Got my salary 45,000” · “Set food budget to 6,000”", fontSize = 13.sp, color = c.inkSecondary)
                    }
                }

                // Categories & budgets
                if (cats.isNotEmpty()) item {
                    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(c.raised).border(1.dp, c.border, RoundedCornerShape(24.dp)).padding(16.dp)) {
                        Text("Spending by category", style = MaterialTheme.typography.titleMedium, color = c.ink)
                        Text("Tap a category to set a monthly budget.", fontSize = 12.sp, color = c.inkTertiary, modifier = Modifier.padding(bottom = 6.dp))
                        val max = (cats.maxOfOrNull { maxOf(byCat[it] ?: 0.0, app.budgets.firstOrNull { b -> b.category == it }?.limit ?: 0.0) } ?: 1.0).coerceAtLeast(1.0)
                        cats.forEach { cat ->
                            val amt = byCat[cat] ?: 0.0
                            val budget = app.budgets.firstOrNull { it.category.equals(cat, true) }?.limit
                            val over = budget != null && amt > budget
                            Column(Modifier.padding(top = 10.dp).clip(RoundedCornerShape(12.dp)).clickable { budgetFor = cat }) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(categoryEmoji(TxType.EXPENSE, cat) + "  " + cat, color = c.ink, fontSize = 14.sp, modifier = Modifier.weight(1f))
                                    Text(formatMoney(amt, cur) + (budget?.let { " / ${formatMoney(it, cur)}" } ?: ""), color = if (over) c.high else c.inkSecondary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                                }
                                val frac = if (budget != null) (amt / budget).toFloat() else (amt / max).toFloat()
                                Box(Modifier.padding(top = 6.dp).fillMaxWidth().height(8.dp).clip(CircleShape).background(c.surfaceWell)) {
                                    Box(Modifier.fillMaxWidth(frac.coerceIn(0.02f, 1f)).fillMaxHeight().clip(CircleShape).background(if (over) c.high else if (budget != null && frac > 0.8f) c.medium else c.voiceSecondary))
                                }
                            }
                        }
                    }
                }
            }

            // Transactions grouped by day
            if (visibleTx.isEmpty()) item {
                Text(
                    if (selectedDay != null) "No transactions on ${selectedDay!!.format(DateTimeFormatter.ofPattern("d MMM yyyy"))}."
                    else "No transactions in $monthLabel yet.",
                    color = c.inkSecondary, fontSize = 14.sp, modifier = Modifier.padding(8.dp),
                )
            }
            visibleTx.groupBy { it.at.date() }.forEach { (day, list) ->
                item(key = "d$day") {
                    val net = list.sumOf { if (it.type == TxType.INCOME) it.amount else -it.amount }
                    Row(Modifier.padding(top = 8.dp, start = 4.dp, end = 4.dp)) {
                        Text(dayLabel(day), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = c.inkSecondary, modifier = Modifier.weight(1f))
                        Text((if (net < 0) "-" else "+") + formatMoney(abs(net), cur), fontSize = 12.sp, color = c.inkTertiary)
                    }
                }
                items(list, key = { it.id }) { t ->
                    SwipeActionCard(
                        modifier = Modifier.animateItem(),
                        shape = RoundedCornerShape(20.dp),
                        leftAction = SwipeActionSpec(
                            label = "Delete",
                            icon = Icons.Rounded.DeleteOutline,
                            containerColor = c.danger,
                            contentColor = Color.White,
                            onTrigger = { vm.deleteTransaction(t.id) },
                        ),
                    ) {
                        TxRow(t, cur) { editing = t }
                    }
                }
            }
        }
    }

    editing?.let { t -> TxEditor(vm, t, onDismiss = { editing = null }) }
    budgetFor?.let { cat -> BudgetSheet(vm, cat, app.budgets.firstOrNull { it.category.equals(cat, true) }?.limit, onDismiss = { budgetFor = null }) }
    if (showReportSheet) {
        MonthlyExpenseReportSheet(
            report = thisMonthReport,
            currency = cur,
            onOpenAiCoach = {
                showReportSheet = false
                aiAdviceMonth = YearMonth.now().minusMonths(1)
            },
            onCopied = { vm.showToast(ToastKind.SUCCESS, "Expense report copied") },
            onDismiss = { showReportSheet = false },
        )
    }
    aiAdviceMonth?.let { targetYm ->
        AiExpenseAdviceSheet(
            vm = vm,
            targetMonth = targetYm,
            onSwitchMonth = { aiAdviceMonth = it },
            onDismiss = { aiAdviceMonth = null },
        )
    }
}

@Composable
private fun MoneyGraphCard(
    report: MonthlyExpenseReport,
    sixMonthTrend: List<com.voicekanban.app.data.MonthSummaryPoint>,
    currency: String,
) {
    val c = VK.colors
    var tab by remember { mutableStateOf(MoneyGraphTab.DAILY) }
    val shortMon = MoneyAnalytics.shortMonthLabel(report.month)
    val dayLabels = remember(report.month) {
        (1..report.totalDaysInMonth).map { d -> "$shortMon $d" }
    }

    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(c.raised)
            .border(1.dp, c.border, RoundedCornerShape(24.dp)).padding(16.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Column(Modifier.weight(1f).padding(end = 8.dp)) {
                Text("Cashflow graph", style = MaterialTheme.typography.titleMedium, color = c.ink)
                Text(
                    when (tab) {
                        MoneyGraphTab.DAILY -> "Daily income & spending in ${report.monthLabel}"
                        MoneyGraphTab.SIX_MONTHS -> "6-month income vs spending trend"
                        MoneyGraphTab.CATEGORIES -> "Expense share by category in ${report.monthLabel}"
                    },
                    fontSize = 12.sp,
                    color = c.inkTertiary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        Row(Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            MoneyGraphTab.entries.forEach { t ->
                Pill(t.label, tab == t, Modifier.weight(1f)) { tab = t }
            }
        }

        when (tab) {
            MoneyGraphTab.DAILY -> {
                if (report.spent <= 0.0 && report.income <= 0.0) {
                    Text(
                        "Add an expense or income in ${report.monthLabel} to view your daily graph.",
                        fontSize = 13.sp,
                        color = c.inkSecondary,
                        modifier = Modifier.padding(vertical = 14.dp),
                    )
                } else {
                    MultiLineAreaChart(
                        series = listOf(
                            ChartSeries("Income", report.dailyIncome, c.low),
                            ChartSeries("Spent", report.dailyExpenses, c.high),
                        ),
                        labels = dayLabels,
                        height = 152.dp,
                        valueFormatter = { v -> formatMoney(v, currency) },
                    )
                    report.peakDay?.let { pk ->
                        Text(
                            "Peak spend: ${pk.format(DateTimeFormatter.ofPattern("d MMM"))} (${formatMoney(report.peakDayAmount, currency)}) · Avg ${formatMoney(report.dailyAverage, currency)}/day",
                            fontSize = 11.sp,
                            color = c.inkTertiary,
                            modifier = Modifier.padding(top = 8.dp),
                        )
                    }
                }
            }

            MoneyGraphTab.SIX_MONTHS -> {
                val hasAny = sixMonthTrend.any { it.income > 0.0 || it.spent > 0.0 }
                if (!hasAny) {
                    Text(
                        "No transactions recorded in the last 6 months yet.",
                        fontSize = 13.sp,
                        color = c.inkSecondary,
                        modifier = Modifier.padding(vertical = 14.dp),
                    )
                } else {
                    MultiLineAreaChart(
                        series = listOf(
                            ChartSeries("Income", sixMonthTrend.map { it.income }, c.low),
                            ChartSeries("Spent", sixMonthTrend.map { it.spent }, c.high),
                        ),
                        labels = sixMonthTrend.map { it.label },
                        height = 152.dp,
                        valueFormatter = { v -> formatMoney(v, currency) },
                    )
                    val totalNet = sixMonthTrend.sumOf { it.net }
                    Text(
                        "6-month net balance: ${formatSignedMoney(totalNet, currency)}",
                        fontSize = 11.sp,
                        color = if (totalNet >= 0) c.low else c.high,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
            }

            MoneyGraphTab.CATEGORIES -> {
                if (report.categories.isEmpty()) {
                    Text(
                        "No expenses in ${report.monthLabel} to break down yet.",
                        fontSize = 13.sp,
                        color = c.inkSecondary,
                        modifier = Modifier.padding(vertical = 14.dp),
                    )
                } else {
                    val top = report.categories.take(6)
                    BoxWithConstraints(Modifier.fillMaxWidth()) {
                        val stack = maxWidth < 270.dp
                        val sz = if (maxWidth < 310.dp) 96.dp else 112.dp
                        val donut: @Composable () -> Unit = {
                            DonutChart(top.map { it.amount }, MONEY_CAT_COLORS, sz, 13.dp) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(
                                        if (report.income > 0) "${((report.spent / report.income) * 100).roundToInt()}%" else "${report.categories.size}",
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = c.ink,
                                    )
                                    Text(
                                        if (report.income > 0) "of inc." else "cats",
                                        fontSize = 10.sp,
                                        color = c.inkTertiary,
                                    )
                                }
                            }
                        }
                        if (stack) {
                            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                donut()
                                Column(Modifier.fillMaxWidth()) {
                                    top.forEachIndexed { i, cat ->
                                        LegendRow(
                                            MONEY_CAT_COLORS[i % MONEY_CAT_COLORS.size],
                                            "${categoryEmoji(TxType.EXPENSE, cat.category)} ${cat.category} (${cat.sharePct.roundToInt()}%)",
                                            formatMoney(cat.amount, currency),
                                        )
                                    }
                                }
                            }
                        } else {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                donut()
                                Spacer(Modifier.width(14.dp))
                                Column(Modifier.weight(1f)) {
                                    top.forEachIndexed { i, cat ->
                                        LegendRow(
                                            MONEY_CAT_COLORS[i % MONEY_CAT_COLORS.size],
                                            "${categoryEmoji(TxType.EXPENSE, cat.category)} ${cat.category} (${cat.sharePct.roundToInt()}%)",
                                            formatMoney(cat.amount, currency),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MonthlyExpenseReportSheet(
    report: MonthlyExpenseReport,
    currency: String,
    onOpenAiCoach: () -> Unit,
    onCopied: () -> Unit,
    onDismiss: () -> Unit,
) {
    val c = VK.colors
    val ctx = LocalContext.current
    val shortMon = MoneyAnalytics.shortMonthLabel(report.month)
    val dayLabels = remember(report.month) { (1..report.totalDaysInMonth).map { "$shortMon $it" } }

    AppSheet(
        title = "This Month Expense Report",
        subtitle = "${report.monthLabel} · ${report.expenseCount} expense${if (report.expenseCount == 1) "" else "s"} · Day ${report.daysElapsed}/${report.totalDaysInMonth}",
        onDismiss = onDismiss,
    ) {
        // Executive summary card
        Column(
            Modifier.fillMaxWidth().padding(top = 6.dp).clip(RoundedCornerShape(24.dp))
                .background(c.limeTile).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f)) {
                    Text("Total spent this month", fontSize = 12.sp, color = c.onLime.copy(alpha = 0.72f), fontWeight = FontWeight.Medium)
                    Text(
                        formatMoney(report.spent, currency),
                        fontSize = 32.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = (-0.8).sp,
                        color = c.onLime,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                report.changeVsPrevPct?.let { pct ->
                    val up = pct > 0.0
                    val arrow = if (up) "↑" else "↓"
                    Box(
                        Modifier.clip(CircleShape).background(Color.White.copy(alpha = 0.65f))
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                    ) {
                        Text(
                            "$arrow ${abs(pct).roundToInt()}% vs ${MoneyAnalytics.shortMonthLabel(report.prevMonth)}",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (up) Color(0xFFB42318) else Color(0xFF1E5E3A),
                        )
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Stat(Modifier.weight(1f), "Income", formatMoney(report.income, currency), c.low)
                Stat(Modifier.weight(1f), "Remaining", formatSignedMoney(report.remaining, currency), if (report.remaining >= 0) c.low else c.high)
            }
        }

        // Key Metrics 2x2 Grid
        Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ReportMetricTile(
                Modifier.weight(1f),
                "Daily average",
                formatMoney(report.dailyAverage, currency),
                "Over ${report.daysElapsed} day${if (report.daysElapsed == 1) "" else "s"}",
            )
            ReportMetricTile(
                Modifier.weight(1f),
                "Month-end pace",
                formatMoney(report.projectedMonthEnd, currency),
                report.savingsRatePct?.let { "Savings rate ${it.roundToInt()}%" } ?: "Projected spend",
            )
        }
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ReportMetricTile(
                Modifier.weight(1f),
                "Peak spend day",
                if (report.peakDayAmount > 0.0) formatMoney(report.peakDayAmount, currency) else "-",
                report.peakDay?.format(DateTimeFormatter.ofPattern("EEE, d MMM")) ?: "No expenses yet",
            )
            ReportMetricTile(
                Modifier.weight(1f),
                "Largest expense",
                report.largestExpense?.let { formatMoney(it.amount, currency) } ?: "-",
                report.largestExpense?.let { it.note.ifBlank { it.category } } ?: "No expenses yet",
            )
        }

        // Daily Expense Graph
        if (report.spent > 0.0) {
            Column(
                Modifier.fillMaxWidth().padding(top = 12.dp).clip(RoundedCornerShape(22.dp))
                    .background(c.raised).border(1.dp, c.border, RoundedCornerShape(22.dp)).padding(14.dp),
            ) {
                Text("Daily spending curve", style = MaterialTheme.typography.titleSmall, color = c.ink)
                Text("Tap any day to inspect exact spend", fontSize = 11.sp, color = c.inkTertiary, modifier = Modifier.padding(bottom = 8.dp))
                LineAreaChart(
                    values = report.dailyExpenses,
                    labels = dayLabels,
                    lineColor = c.high,
                    height = 126.dp,
                    interactive = true,
                    valueFormatter = { v -> formatMoney(v, currency) },
                )
            }
        }

        // Category breakdown with budget health
        if (report.categories.isNotEmpty()) {
            Column(
                Modifier.fillMaxWidth().padding(top = 12.dp).clip(RoundedCornerShape(22.dp))
                    .background(c.raised).border(1.dp, c.border, RoundedCornerShape(22.dp)).padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("Category breakdown", style = MaterialTheme.typography.titleSmall, color = c.ink)
                report.categories.forEachIndexed { idx, cat ->
                    val barColor = if (cat.overBudget) c.high else MONEY_CAT_COLORS[idx % MONEY_CAT_COLORS.size]
                    Column {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "${categoryEmoji(TxType.EXPENSE, cat.category)} ${cat.category}",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                color = c.ink,
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                "${formatMoney(cat.amount, currency)} (${cat.sharePct.roundToInt()}%)",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (cat.overBudget) c.high else c.ink,
                            )
                        }
                        Row(Modifier.fillMaxWidth().padding(top = 2.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(
                                "${cat.count} item${if (cat.count == 1) "" else "s"}" +
                                    (cat.budgetLimit?.let { " · Budget ${formatMoney(it, currency)}" } ?: ""),
                                fontSize = 11.sp,
                                color = if (cat.overBudget) c.high else c.inkTertiary,
                            )
                            cat.changeVsPrevPct?.let { pct ->
                                val sign = if (pct >= 0) "+" else ""
                                Text(
                                    "$sign${pct.roundToInt()}% vs last mo",
                                    fontSize = 11.sp,
                                    color = if (pct > 10) c.high else if (pct < -10) c.low else c.inkTertiary,
                                )
                            }
                        }
                        Box(Modifier.padding(top = 5.dp).fillMaxWidth().height(7.dp).clip(CircleShape).background(c.surfaceWell)) {
                            val frac = (cat.sharePct / 100.0).toFloat().coerceIn(0.03f, 1f)
                            Box(Modifier.fillMaxWidth(frac).fillMaxHeight().clip(CircleShape).background(barColor))
                        }
                    }
                }
            }
        } else {
            Column(
                Modifier.fillMaxWidth().padding(top = 12.dp).clip(RoundedCornerShape(22.dp))
                    .background(c.surface).border(1.dp, c.border, RoundedCornerShape(22.dp)).padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text("No expenses recorded in ${report.monthLabel} yet.", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = c.ink)
                Text("Log an expense to populate your monthly report and category chart.", fontSize = 12.sp, color = c.inkSecondary, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 4.dp))
            }
        }

        // Top 5 biggest expenses
        if (report.topExpenses.isNotEmpty()) {
            Column(
                Modifier.fillMaxWidth().padding(top = 12.dp).clip(RoundedCornerShape(22.dp))
                    .background(c.raised).border(1.dp, c.border, RoundedCornerShape(22.dp)).padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("Top expenses", style = MaterialTheme.typography.titleSmall, color = c.ink)
                val df = DateTimeFormatter.ofPattern("d MMM")
                report.topExpenses.forEach { tx ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(categoryEmoji(TxType.EXPENSE, tx.category), fontSize = 17.sp)
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(tx.note.ifBlank { tx.category }, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = c.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${tx.category} · ${tx.at.date().format(df)}", fontSize = 11.sp, color = c.inkTertiary)
                        }
                        Text(formatMoney(tx.amount, currency), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = c.high)
                    }
                }
            }
        }

        // Actions: Copy, Share, and Jump to AI Savings Coach
        Row(Modifier.fillMaxWidth().padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = {
                    val text = MoneyAnalytics.formatReportShareText(report, currency)
                    val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                    cm?.setPrimaryClip(ClipData.newPlainText("Voxban Expense Report", text))
                    onCopied()
                },
                modifier = Modifier.weight(1f).height(46.dp),
                shape = CircleShape,
                border = BorderStroke(1.dp, c.buttonBorder),
            ) {
                Icon(Icons.Rounded.ContentCopy, null, tint = c.ink, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Copy", color = c.ink, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            }
            OutlinedButton(
                onClick = {
                    val text = MoneyAnalytics.formatReportShareText(report, currency)
                    val intent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_SUBJECT, "Expense Report - ${report.monthLabel}")
                        putExtra(Intent.EXTRA_TEXT, text)
                    }
                    runCatching { ctx.startActivity(Intent.createChooser(intent, "Share expense report")) }
                },
                modifier = Modifier.weight(1f).height(46.dp),
                shape = CircleShape,
                border = BorderStroke(1.dp, c.buttonBorder),
            ) {
                Icon(Icons.Rounded.Share, null, tint = c.ink, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Share", color = c.ink, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            }
        }

        Button(
            onClick = onOpenAiCoach,
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp).height(48.dp),
            shape = CircleShape,
            colors = ButtonDefaults.buttonColors(containerColor = c.limeTile, contentColor = c.onLime),
        ) {
            Icon(Icons.Rounded.AutoAwesome, null, modifier = Modifier.size(17.dp))
            Spacer(Modifier.width(8.dp))
            Text("Get AI Budget Tips (Last Month)", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
        }
    }
}

@Composable
private fun ReportMetricTile(modifier: Modifier, label: String, value: String, sub: String) {
    val c = VK.colors
    Column(
        modifier.clip(RoundedCornerShape(18.dp)).background(c.raised)
            .border(1.dp, c.border, RoundedCornerShape(18.dp)).padding(12.dp),
    ) {
        Text(label, fontSize = 11.sp, color = c.inkTertiary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(value, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = c.ink, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
        Text(sub, fontSize = 11.sp, color = c.inkSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
    }
}

@Composable
private fun AiExpenseAdviceSheet(
    vm: MainViewModel,
    targetMonth: YearMonth,
    onSwitchMonth: (YearMonth) -> Unit,
    onDismiss: () -> Unit,
) {
    val c = VK.colors
    val ctx = LocalContext.current
    val app by vm.state.collectAsState()
    val cur = vm.currency
    val scope = rememberCoroutineScope()

    val report = remember(app.transactions, app.budgets, targetMonth) {
        MoneyAnalytics.buildMonthlyReport(app.transactions, app.budgets, targetMonth)
    }
    val currentMonth = YearMonth.now()
    val lastMonth = currentMonth.minusMonths(1)
    val thisMonthHasExpenses = remember(app.transactions, currentMonth) {
        app.transactions.any { it.type == TxType.EXPENSE && YearMonth.from(it.at.date()) == currentMonth }
    }

    var loading by remember(targetMonth) { mutableStateOf(false) }
    var advice by remember(targetMonth) { mutableStateOf<AiExpenseAdvice?>(null) }
    var error by remember(targetMonth) { mutableStateOf<String?>(null) }
    var appliedCategories by remember(targetMonth) { mutableStateOf(setOf<String>()) }

    fun runAnalysis() {
        if (report.spent <= 0.0) {
            loading = false
            advice = null
            error = null
            return
        }
        loading = true
        error = null
        scope.launch {
            try {
                advice = vm.analyzeExpenses(targetMonth)
            } catch (e: Exception) {
                error = e.message ?: "Could not reach your AI engine."
            } finally {
                loading = false
            }
        }
    }

    LaunchedEffect(targetMonth, report.spent) {
        if (report.spent > 0.0) runAnalysis()
        else {
            loading = false
            advice = null
            error = null
        }
    }

    AppSheet(
        title = "AI Budget & Savings Coach",
        subtitle = "Analyzing ${report.monthLabel} expenses",
        onDismiss = onDismiss,
    ) {
        // Month switcher chips (Last Month primary, This Month optional)
        Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Pill(
                "Last Month (${MoneyAnalytics.shortMonthLabel(lastMonth)})",
                targetMonth == lastMonth,
                Modifier.weight(1f),
            ) { onSwitchMonth(lastMonth) }
            Pill(
                "This Month (${MoneyAnalytics.shortMonthLabel(currentMonth)})",
                targetMonth == currentMonth,
                Modifier.weight(1f),
            ) { onSwitchMonth(currentMonth) }
        }

        // Snapshot strip for the analyzed month
        Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ReportMetricTile(Modifier.weight(1f), "Spent", formatMoney(report.spent, cur), "${report.expenseCount} expenses")
            ReportMetricTile(Modifier.weight(1f), "Income", formatMoney(report.income, cur), "Balance ${formatSignedMoney(report.remaining, cur)}")
        }

        if (report.spent <= 0.0) {
            Column(
                Modifier.fillMaxWidth().padding(top = 12.dp).clip(RoundedCornerShape(22.dp))
                    .background(c.raised).border(1.dp, c.border, RoundedCornerShape(22.dp)).padding(18.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(Icons.Rounded.Savings, null, tint = c.accentText, modifier = Modifier.size(34.dp))
                Text("No expenses recorded in ${report.monthLabel}", style = MaterialTheme.typography.titleMedium, color = c.ink, textAlign = TextAlign.Center)
                Text(
                    "Once you have expenses in ${report.monthLabel}, AI can read every category and suggest a tailored budget and money-saving plan.",
                    fontSize = 13.sp,
                    color = c.inkSecondary,
                    textAlign = TextAlign.Center,
                )
                if (targetMonth == lastMonth && thisMonthHasExpenses) {
                    Button(
                        onClick = { onSwitchMonth(currentMonth) },
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(containerColor = c.limeTile, contentColor = c.onLime),
                    ) {
                        Icon(Icons.Rounded.AutoAwesome, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Analyze This Month Instead", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                    }
                }
            }
        } else if (loading) {
            Column(
                Modifier.fillMaxWidth().padding(top = 14.dp).clip(RoundedCornerShape(22.dp))
                    .background(c.raised).border(1.dp, c.border, RoundedCornerShape(22.dp)).padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                CircularProgressIndicator(color = c.accentText, strokeWidth = 3.dp, modifier = Modifier.size(34.dp))
                Text("Reading ${report.monthLabel} expenses...", style = MaterialTheme.typography.titleSmall, color = c.ink)
                Text(
                    "Checking ${report.categories.size} categories and budgets with ${app.settings.engine.label} to find savings opportunities.",
                    fontSize = 12.sp,
                    color = c.inkSecondary,
                    textAlign = TextAlign.Center,
                )
            }
        } else if (error != null) {
            Column(
                Modifier.fillMaxWidth().padding(top = 12.dp).clip(RoundedCornerShape(22.dp))
                    .background(c.dangerSoft).border(1.dp, c.danger.copy(alpha = 0.25f), RoundedCornerShape(22.dp)).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("AI request couldn't complete", style = MaterialTheme.typography.titleSmall, color = c.danger)
                Text(error!!, fontSize = 12.sp, color = c.ink)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { runAnalysis() },
                        modifier = Modifier.weight(1f).height(44.dp),
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(containerColor = c.ink, contentColor = c.raised),
                    ) { Text("Retry AI", fontSize = 13.sp, fontWeight = FontWeight.SemiBold) }
                    OutlinedButton(
                        onClick = {
                            error = null
                            advice = MoneyAnalytics.localSmartAdvice(report, cur, "Smart offline analysis")
                        },
                        modifier = Modifier.weight(1f).height(44.dp),
                        shape = CircleShape,
                        border = BorderStroke(1.dp, c.buttonBorder),
                    ) { Text("Offline Analysis", color = c.ink, fontSize = 13.sp, fontWeight = FontWeight.Medium) }
                }
            }
        } else if (advice != null) {
            val res = advice!!

            // Headline + Health Score Card
            Column(
                Modifier.fillMaxWidth().padding(top = 12.dp).clip(RoundedCornerShape(24.dp))
                    .background(c.limeTile).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    ProgressRing(
                        progress = res.healthScore / 100f,
                        size = 70.dp,
                        color = Color(0xFF1E5E3A),
                        thickness = 8.dp,
                        track = Color.White.copy(alpha = 0.6f),
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("${res.healthScore}", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = c.onLime)
                            Text("score", fontSize = 9.sp, color = c.onLime.copy(alpha = 0.7f))
                        }
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Box(
                            Modifier.clip(CircleShape).background(Color.White.copy(alpha = 0.6f))
                                .padding(horizontal = 8.dp, vertical = 2.dp),
                        ) {
                            Text(res.engine, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, color = c.onLime, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Text(res.headline, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = c.onLime, lineHeight = 20.sp)
                    }
                }
                Text(res.summary, fontSize = 13.sp, color = c.onLime.copy(alpha = 0.85f), lineHeight = 18.sp)
                if (res.estimatedMonthlySavings > 0.0) {
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Color.White.copy(alpha = 0.6f))
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text("Estimated monthly savings potential", fontSize = 12.sp, color = Color(0xFF1B201C).copy(alpha = 0.78f))
                        Text(
                            formatMoney(res.estimatedMonthlySavings, cur),
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFF1E5E3A),
                        )
                    }
                }
            }

            // Key Findings
            if (res.topFindings.isNotEmpty()) {
                Column(
                    Modifier.fillMaxWidth().padding(top = 12.dp).clip(RoundedCornerShape(22.dp))
                        .background(c.raised).border(1.dp, c.border, RoundedCornerShape(22.dp)).padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text("Key findings", style = MaterialTheme.typography.titleSmall, color = c.ink)
                    res.topFindings.forEach { line ->
                        Row(verticalAlignment = Alignment.Top) {
                            Text("• ", fontSize = 13.sp, color = c.accentText, fontWeight = FontWeight.Bold)
                            Text(line, fontSize = 13.sp, color = c.inkSecondary, lineHeight = 18.sp)
                        }
                    }
                }
            }

            // Budget Recommendations with 1-tap Apply
            if (res.budgetRecommendations.isNotEmpty()) {
                Column(
                    Modifier.fillMaxWidth().padding(top = 12.dp).clip(RoundedCornerShape(22.dp))
                        .background(c.raised).border(1.dp, c.border, RoundedCornerShape(22.dp)).padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text("Suggested monthly budgets", style = MaterialTheme.typography.titleSmall, color = c.ink)
                    Text("Tap Apply to save any recommended limit to your Money Manager.", fontSize = 11.sp, color = c.inkTertiary)
                    res.budgetRecommendations.forEach { rec ->
                        val isApplied = rec.category in appliedCategories
                        Column(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(c.surface)
                                .border(1.dp, c.border, RoundedCornerShape(16.dp)).padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f).padding(end = 8.dp)) {
                                    Text(
                                        "${categoryEmoji(TxType.EXPENSE, rec.category)} ${rec.category}",
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = c.ink,
                                    )
                                    Text(
                                        "Spent ${formatMoney(rec.currentSpent, cur)} -> Budget ${formatMoney(rec.suggestedBudget, cur)}",
                                        fontSize = 12.sp,
                                        color = c.accentText,
                                        fontWeight = FontWeight.Medium,
                                    )
                                }
                                Button(
                                    onClick = {
                                        vm.setBudget(rec.category, rec.suggestedBudget)
                                        appliedCategories = appliedCategories + rec.category
                                        vm.showToast(ToastKind.SUCCESS, "Set ${rec.category} budget to ${formatMoney(rec.suggestedBudget, cur)}")
                                    },
                                    enabled = !isApplied,
                                    shape = CircleShape,
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = if (isApplied) c.lowSoft else c.ink,
                                        contentColor = if (isApplied) c.low else c.raised,
                                        disabledContainerColor = c.lowSoft,
                                        disabledContentColor = c.low,
                                    ),
                                ) {
                                    if (isApplied) {
                                        Icon(Icons.Rounded.Check, null, modifier = Modifier.size(14.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Applied", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                    } else {
                                        Text("Apply", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                    }
                                }
                            }
                            Text(rec.reason, fontSize = 12.sp, color = c.inkSecondary, lineHeight = 16.sp)
                        }
                    }
                }
            }

            // Practical Money-Saving Tips
            if (res.savingTips.isNotEmpty()) {
                Column(
                    Modifier.fillMaxWidth().padding(top = 12.dp).clip(RoundedCornerShape(22.dp))
                        .background(c.raised).border(1.dp, c.border, RoundedCornerShape(22.dp)).padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text("Ways to save more", style = MaterialTheme.typography.titleSmall, color = c.ink)
                    res.savingTips.forEach { tip ->
                        Column(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(c.surface)
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(tip.title, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = c.ink, modifier = Modifier.weight(1f).padding(end = 8.dp))
                                if (tip.potentialSaving.isNotBlank()) {
                                    Box(Modifier.clip(CircleShape).background(c.lowSoft).padding(horizontal = 8.dp, vertical = 3.dp)) {
                                        Text(tip.potentialSaving, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, color = c.low)
                                    }
                                }
                            }
                            if (tip.detail.isNotBlank()) {
                                Text(tip.detail, fontSize = 12.sp, color = c.inkSecondary, lineHeight = 17.sp)
                            }
                        }
                    }
                }
            }

            if (res.isOfflineFallback) {
                Text(
                    "Tip: Connect Gemini, ChatGPT, Claude, or download on-device Gemma 4 in Settings -> AI engine for deeper AI coaching.",
                    fontSize = 11.sp,
                    color = c.inkTertiary,
                    modifier = Modifier.padding(top = 10.dp, start = 4.dp, end = 4.dp),
                )
            }

            // Footer actions
            Row(Modifier.fillMaxWidth().padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { runAnalysis() },
                    modifier = Modifier.weight(1f).height(46.dp),
                    shape = CircleShape,
                    border = BorderStroke(1.dp, c.buttonBorder),
                ) {
                    Icon(Icons.Rounded.Refresh, null, tint = c.ink, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Re-analyze", color = c.ink, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                }
                OutlinedButton(
                    onClick = {
                        val txt = buildString {
                            appendLine("Voxban AI Budget Coach - ${res.monthLabel}")
                            appendLine(res.headline)
                            appendLine(res.summary)
                            if (res.topFindings.isNotEmpty()) {
                                appendLine("\nKey Findings:")
                                res.topFindings.forEach { appendLine("- $it") }
                            }
                            if (res.budgetRecommendations.isNotEmpty()) {
                                appendLine("\nSuggested Budgets:")
                                res.budgetRecommendations.forEach { appendLine("- ${it.category}: ${formatMoney(it.suggestedBudget, cur)} (${it.reason})") }
                            }
                            if (res.savingTips.isNotEmpty()) {
                                appendLine("\nMoney-Saving Tips:")
                                res.savingTips.forEach { appendLine("- ${it.title}: ${it.detail} ${it.potentialSaving}".trim()) }
                            }
                        }
                        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        cm?.setPrimaryClip(ClipData.newPlainText("Voxban AI Budget Advice", txt))
                        vm.showToast(ToastKind.SUCCESS, "AI advice copied")
                    },
                    modifier = Modifier.weight(1f).height(46.dp),
                    shape = CircleShape,
                    border = BorderStroke(1.dp, c.buttonBorder),
                ) {
                    Icon(Icons.Rounded.ContentCopy, null, tint = c.ink, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Copy", color = c.ink, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                }
            }
        }
    }
}

@Composable
private fun MoneyCalendarCard(
    month: YearMonth,
    selectedDay: LocalDate?,
    byDay: Map<LocalDate, List<Transaction>>,
    currency: String,
    onPrevMonth: () -> Unit,
    onNextMonth: () -> Unit,
    onSelectDay: (LocalDate) -> Unit,
) {
    val c = VK.colors
    val today = LocalDate.now()
    val monthIncome = byDay.values.flatten().filter { it.type == TxType.INCOME }.sumOf { it.amount }
    val monthSpent = byDay.values.flatten().filter { it.type == TxType.EXPENSE }.sumOf { it.amount }

    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(c.raised)
            .border(1.dp, c.border, RoundedCornerShape(24.dp)).padding(14.dp),
    ) {
        SwipeStepContainer(
            modifier = Modifier.fillMaxWidth(),
            onSwipeLeft = onNextMonth,
            onSwipeRight = onPrevMonth,
        ) {
            Column(Modifier.fillMaxWidth()) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    HeaderButton(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, "Previous month", onClick = onPrevMonth)
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            "${month.month.getDisplayName(TextStyle.FULL, Locale.getDefault())} ${month.year}",
                            style = MaterialTheme.typography.titleMedium,
                            color = c.ink,
                        )
                        Text(
                            "+${formatMoney(monthIncome, currency)}  ·  -${formatMoney(monthSpent, currency)}",
                            fontSize = 11.sp,
                            color = c.inkSecondary,
                        )
                    }
                    HeaderButton(Icons.AutoMirrored.Rounded.KeyboardArrowRight, "Next month", onClick = onNextMonth)
                }

                Row(Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 4.dp)) {
                    DayOfWeek.entries.forEach { d ->
                        Text(
                            d.getDisplayName(TextStyle.NARROW, Locale.getDefault()),
                            Modifier.weight(1f),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = c.inkTertiary,
                            textAlign = TextAlign.Center,
                        )
                    }
                }

                AnimatedContent(
                    targetState = month,
                    transitionSpec = {
                        val dir = if (targetState.isAfter(initialState)) 1 else -1
                        (fadeIn(tween(180)) + slideInHorizontally(tween(240)) { dir * it / 3 })
                            .togetherWith(fadeOut(tween(140)) + slideOutHorizontally(tween(200)) { -dir * it / 3 })
                    },
                    label = "moneyCalGrid",
                ) { displayMonth ->
                    val first = displayMonth.atDay(1)
                    val lead = first.dayOfWeek.value - 1
                    val cells = List(lead) { null } + (1..displayMonth.lengthOfMonth()).map { displayMonth.atDay(it) }
                    Column(Modifier.fillMaxWidth()) {
                        cells.chunked(7).forEach { week ->
                            Row(Modifier.fillMaxWidth().padding(top = 3.dp)) {
                                (week + List(7 - week.size) { null }).forEach { day ->
                                    Box(Modifier.weight(1f).height(52.dp).padding(2.dp), contentAlignment = Alignment.Center) {
                                        if (day != null) {
                                            val isSel = day == selectedDay
                                            val isToday = day == today
                                            val dayTxs = byDay[day].orEmpty()
                                            val inc = dayTxs.filter { it.type == TxType.INCOME }.sumOf { it.amount }
                                            val exp = dayTxs.filter { it.type == TxType.EXPENSE }.sumOf { it.amount }
                                            val hasTx = dayTxs.isNotEmpty()
                                            Column(
                                                Modifier.fillMaxSize().clip(RoundedCornerShape(12.dp))
                                                    .background(if (isSel) c.limeTile else if (hasTx) c.surface else Color.Transparent)
                                                    .border(
                                                        1.dp,
                                                        if (isToday && !isSel) c.ink else if (hasTx && !isSel) c.border else Color.Transparent,
                                                        RoundedCornerShape(12.dp),
                                                    )
                                                    .clickable { onSelectDay(day) }
                                                    .padding(horizontal = 2.dp, vertical = 3.dp),
                                                horizontalAlignment = Alignment.CenterHorizontally,
                                                verticalArrangement = Arrangement.Center,
                                            ) {
                                                Text(
                                                    "${day.dayOfMonth}",
                                                    fontSize = 12.sp,
                                                    color = if (isSel) c.onLime else c.ink,
                                                    fontWeight = if (isToday || isSel || hasTx) FontWeight.Bold else FontWeight.Normal,
                                                )
                                                if (hasTx) {
                                                    Row(horizontalArrangement = Arrangement.spacedBy(2.dp), modifier = Modifier.padding(top = 2.dp)) {
                                                        if (inc > 0.0) Box(Modifier.size(5.dp).clip(CircleShape).background(if (isSel) c.onLime else c.low))
                                                        if (exp > 0.0) Box(Modifier.size(5.dp).clip(CircleShape).background(if (isSel) c.onLime.copy(alpha = 0.7f) else c.high))
                                                    }
                                                    val net = inc - exp
                                                    Text(
                                                        compactAmount(net, currency),
                                                        fontSize = 8.sp,
                                                        lineHeight = 9.sp,
                                                        maxLines = 1,
                                                        color = if (isSel) c.onLime else if (net >= 0) c.low else c.high,
                                                        fontWeight = FontWeight.SemiBold,
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        Row(
            Modifier.fillMaxWidth().padding(top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Box(Modifier.size(7.dp).clip(CircleShape).background(c.low))
                Text("Income", fontSize = 11.sp, color = c.inkTertiary)
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Box(Modifier.size(7.dp).clip(CircleShape).background(c.high))
                Text("Expense", fontSize = 11.sp, color = c.inkTertiary)
            }
            Text("· Tap any date", fontSize = 11.sp, color = c.inkTertiary)
        }
    }
}

private fun compactAmount(net: Double, currency: String): String {
    val a = abs(net)
    val sign = if (net < 0) "-" else "+"
    val num = when {
        a >= 1_000_000 -> "%.1fM".format(a / 1_000_000.0)
        a >= 1_000 -> "%.1fk".format(a / 1_000.0)
        a % 1.0 == 0.0 -> a.toInt().toString()
        else -> "%.0f".format(a)
    }
    return "$sign$currency$num"
}

@Composable
private fun Stat(modifier: Modifier, label: String, value: String, dot: Color) {
    Column(modifier.clip(RoundedCornerShape(18.dp)).background(Color.White.copy(alpha = 0.55f)).padding(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(dot)); Spacer(Modifier.width(6.dp))
            Text(label, fontSize = 12.sp, color = Color(0xFF1B201C).copy(alpha = 0.7f))
        }
        Text(value, fontSize = if (VK.responsive.isCompactWidth) 16.sp else 18.sp, color = Color(0xFF1B201C), fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
    }
}

private fun dayLabel(d: LocalDate): String = when (d) {
    LocalDate.now() -> "Today"
    LocalDate.now().minusDays(1) -> "Yesterday"
    else -> d.format(DateTimeFormatter.ofPattern("EEE, d MMM"))
}

@Composable
private fun TxRow(t: Transaction, cur: String, onClick: () -> Unit) {
    val c = VK.colors
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(c.raised).border(1.dp, c.border, RoundedCornerShape(20.dp)).clickable(onClick = onClick).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(42.dp).clip(RoundedCornerShape(14.dp)).background(if (t.type == TxType.INCOME) c.lowSoft else c.surfaceWell), contentAlignment = Alignment.Center) {
            Text(categoryEmoji(t.type, t.category), fontSize = 20.sp)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f).padding(end = 8.dp)) {
            Text(t.note.ifBlank { t.category }, color = c.ink, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(t.category + " · " + java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT).format(java.util.Date(t.at)), color = c.inkTertiary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text(
            (if (t.type == TxType.INCOME) "+" else "-") + formatMoney(t.amount, cur),
            color = if (t.type == TxType.INCOME) c.low else c.ink, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, maxLines = 1,
        )
    }
}

@Composable
private fun TxEditor(vm: MainViewModel, t: Transaction, onDismiss: () -> Unit) {
    val c = VK.colors
    val ctx = LocalContext.current
    val isNew = vm.state.value.transactions.none { it.id == t.id }
    var type by remember { mutableStateOf(t.type) }
    var amount by remember { mutableStateOf(if (t.amount > 0) t.amount.toString().removeSuffix(".0") else "") }
    var category by remember { mutableStateOf(t.category.takeIf { !isNew } ?: "") }
    var note by remember { mutableStateOf(t.note) }
    var at by remember { mutableLongStateOf(t.at) }
    val cats = if (type == TxType.INCOME) INCOME_CATEGORIES else EXPENSE_CATEGORIES
    val value = amount.replace(",", "").toDoubleOrNull()

    AppSheet(if (isNew) "New ${if (type == TxType.INCOME) "income" else "expense"}" else "Edit transaction", onDismiss = onDismiss) {
        Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Pill("Expense", type == TxType.EXPENSE, Modifier.weight(1f)) { type = TxType.EXPENSE }
            Pill("Income", type == TxType.INCOME, Modifier.weight(1f)) { type = TxType.INCOME }
        }
        TextField(
            amount, { v -> amount = v.filter { it.isDigit() || it == '.' || it == ',' } },
            Modifier.padding(top = 12.dp).fillMaxWidth(),
            prefix = { Text(vm.currency, fontSize = 30.sp, color = c.inkSecondary) },
            placeholder = { Text("0", fontSize = 30.sp, color = c.inkTertiary) },
            textStyle = MaterialTheme.typography.headlineMedium.copy(color = c.ink),
            singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            shape = RoundedCornerShape(20.dp),
            colors = TextFieldDefaults.colors(focusedContainerColor = c.surfaceWell, unfocusedContainerColor = c.surfaceWell, focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent, cursorColor = c.accent),
        )
        Text("Category", style = MaterialTheme.typography.labelLarge, color = c.ink, modifier = Modifier.padding(top = 14.dp, bottom = 6.dp))
        @OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            cats.forEach { (name, emoji) -> Chip("$emoji $name", selected = category == name) { category = name } }
        }
        Spacer(Modifier.height(12.dp))
        InputField(note, { note = it }, "Note (e.g. lunch with Sam)", leading = Icons.Rounded.EditNote)
        Row(
            Modifier.padding(top = 10.dp).clip(CircleShape).background(c.surfaceWell).clickable {
                val d = at.date()
                DatePickerDialog(ctx, { _, y, m, dd ->
                    val time = Instant.ofEpochMilli(at).atZone(zone).toLocalTime()
                    at = LocalDate.of(y, m + 1, dd).atTime(time).atZone(zone).toInstant().toEpochMilli()
                }, d.year, d.monthValue - 1, d.dayOfMonth).show()
            }.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.CalendarMonth, null, tint = c.inkSecondary, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(8.dp))
            Text(dayLabel(at.date()), color = c.ink, fontSize = 14.sp)
        }
        Row(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (!isNew) Button(
                onClick = { vm.deleteTransaction(t.id); onDismiss() }, Modifier.height(52.dp), shape = CircleShape,
                colors = ButtonDefaults.buttonColors(containerColor = c.dangerSoft, contentColor = c.danger),
            ) { Icon(Icons.Rounded.DeleteOutline, "Delete") }
            Button(
                onClick = {
                    vm.saveTransaction(t.copy(amount = value ?: 0.0, type = type, category = category.ifBlank { "Other" }, note = note.trim(), at = at))
                    onDismiss()
                },
                enabled = value != null && value > 0,
                modifier = Modifier.weight(1f).height(52.dp), shape = CircleShape,
                colors = ButtonDefaults.buttonColors(containerColor = c.ink, contentColor = c.raised),
            ) { Text(if (isNew) "Save" else "Save changes", fontWeight = FontWeight.SemiBold) }
        }
    }
}

@Composable
private fun BudgetSheet(vm: MainViewModel, category: String, current: Double?, onDismiss: () -> Unit) {
    val c = VK.colors
    var limit by remember { mutableStateOf(current?.toString()?.removeSuffix(".0") ?: "") }
    AppSheet("$category budget", "Monthly limit - the bar turns red when you go over", onDismiss = onDismiss) {
        TextField(
            limit, { v -> limit = v.filter { it.isDigit() || it == '.' } }, Modifier.padding(top = 8.dp).fillMaxWidth(),
            prefix = { Text(vm.currency, fontSize = 24.sp, color = c.inkSecondary) }, placeholder = { Text("No budget", color = c.inkTertiary) },
            textStyle = MaterialTheme.typography.headlineSmall.copy(color = c.ink), singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), shape = RoundedCornerShape(20.dp),
            colors = TextFieldDefaults.colors(focusedContainerColor = c.surfaceWell, unfocusedContainerColor = c.surfaceWell, focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent, cursorColor = c.accent),
        )
        Row(Modifier.padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (current != null) Button(
                onClick = { vm.setBudget(category, null); onDismiss() }, Modifier.height(50.dp), shape = CircleShape,
                colors = ButtonDefaults.buttonColors(containerColor = c.dangerSoft, contentColor = c.danger),
            ) { Text("Remove") }
            Button(
                onClick = { vm.setBudget(category, limit.toDoubleOrNull()); onDismiss() }, Modifier.weight(1f).height(50.dp), shape = CircleShape,
                colors = ButtonDefaults.buttonColors(containerColor = c.ink, contentColor = c.raised),
            ) { Text("Save budget", fontWeight = FontWeight.SemiBold) }
        }
    }
}

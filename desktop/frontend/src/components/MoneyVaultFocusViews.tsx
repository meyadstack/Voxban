import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import {
  BarChart3,
  Calendar,
  Check,
  CheckCircle2,
  ChevronLeft,
  ChevronRight,
  Copy,
  Download,
  Eye,
  EyeOff,
  Fingerprint,
  Flame,
  KeyRound,
  Loader2,
  Lock,
  Plus,
  QrCode,
  RefreshCw,
  ShieldCheck,
  Sparkles,
  Timer,
  Trash2,
  Unlock,
  Upload,
  Wallet,
  X,
} from "lucide-react";
import { api, type BiometricStatus } from "../api";
import {
  exportGooglePasswordsCsv,
  type GoogleCsvParseResult,
  parseGooglePasswordsCsv,
  planVaultMerge,
} from "../googlePasswordCsv";
import type {
  AppState,
  MoneyAdviceResponse,
  PasswordEntry,
  Transaction,
  TxType,
  VaultShareCreateResponse,
} from "../types";
import { formatDuration, formatMoney, formatSignedMoney, newId } from "../types";
import { CHART_PALETTE, DonutChart, LineAreaChart, MultiLineAreaChart, ProgressRing } from "./Charts";

const EXPENSE_CATS = ["Food", "Groceries", "Transport", "Shopping", "Bills", "Rent", "Health", "Education", "Entertainment", "Travel", "Gifts", "Other"];
const INCOME_CATS = ["Salary", "Business", "Freelance", "Investment", "Gift", "Other"];

function dayKey(ms: number): string {
  const d = new Date(ms);
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, "0")}-${String(d.getDate()).padStart(2, "0")}`;
}

interface MonthReport {
  year: number;
  month: number; // 0..11
  monthLabel: string;
  shortLabel: string;
  income: number;
  spent: number;
  remaining: number;
  savingsRatePct: number | null;
  expenseCount: number;
  daysElapsed: number;
  totalDays: number;
  dailyAverage: number;
  projectedMonthEnd: number;
  dailyExpenses: number[];
  dailyIncome: number[];
  peakDay: number | null;
  peakDayAmount: number;
  largestExpense: Transaction | null;
  categories: Array<{
    category: string;
    amount: number;
    count: number;
    sharePct: number;
    budgetLimit: number | null;
    prevAmount: number;
    overBudget: boolean;
  }>;
  topExpenses: Transaction[];
  prevMonthShort: string;
  prevMonthSpent: number;
  changeVsPrevPct: number | null;
}

function buildDesktopMonthReport(state: AppState, year: number, month: number): MonthReport {
  const now = new Date();
  const totalDays = new Date(year, month + 1, 0).getDate();
  const monthLabel = new Date(year, month, 1).toLocaleDateString(undefined, { month: "long", year: "numeric" });
  const shortLabel = new Date(year, month, 1).toLocaleDateString(undefined, { month: "short" });
  const isCurrent = year === now.getFullYear() && month === now.getMonth();
  const isPast = year < now.getFullYear() || (year === now.getFullYear() && month < now.getMonth());
  const daysElapsed = isPast ? totalDays : isCurrent ? Math.max(1, Math.min(totalDays, now.getDate())) : 1;

  const inMonth = state.transactions.filter((t) => {
    const d = new Date(t.at);
    return d.getFullYear() === year && d.getMonth() === month;
  });
  const expenses = inMonth.filter((t) => t.type === "EXPENSE");
  const incomes = inMonth.filter((t) => t.type === "INCOME");
  const spent = expenses.reduce((s, t) => s + t.amount, 0);
  const income = incomes.reduce((s, t) => s + t.amount, 0);
  const remaining = income - spent;
  const savingsRatePct = income > 0 ? ((income - spent) / income) * 100 : null;
  const dailyAverage = spent / daysElapsed;
  const projectedMonthEnd = isCurrent ? dailyAverage * totalDays : spent;

  const dailyExpenses = Array.from({ length: totalDays }, () => 0);
  const dailyIncome = Array.from({ length: totalDays }, () => 0);
  for (const t of expenses) {
    const idx = Math.max(0, Math.min(totalDays - 1, new Date(t.at).getDate() - 1));
    dailyExpenses[idx] += t.amount;
  }
  for (const t of incomes) {
    const idx = Math.max(0, Math.min(totalDays - 1, new Date(t.at).getDate() - 1));
    dailyIncome[idx] += t.amount;
  }

  let peakDay: number | null = null;
  let peakDayAmount = 0;
  dailyExpenses.forEach((amt, idx) => {
    if (amt > peakDayAmount) {
      peakDayAmount = amt;
      peakDay = idx + 1;
    }
  });

  const prevDate = new Date(year, month - 1, 1);
  const prevYear = prevDate.getFullYear();
  const prevMonth = prevDate.getMonth();
  const prevMonthShort = prevDate.toLocaleDateString(undefined, { month: "short" });
  const prevExpenses = state.transactions.filter((t) => {
    if (t.type !== "EXPENSE") return false;
    const d = new Date(t.at);
    return d.getFullYear() === prevYear && d.getMonth() === prevMonth;
  });
  const prevMonthSpent = prevExpenses.reduce((s, t) => s + t.amount, 0);
  const prevByCat: Record<string, number> = {};
  for (const t of prevExpenses) prevByCat[t.category] = (prevByCat[t.category] || 0) + t.amount;
  const changeVsPrevPct = prevMonthSpent > 0 ? ((spent - prevMonthSpent) / prevMonthSpent) * 100 : null;

  const catGroups: Record<string, { amount: number; count: number }> = {};
  for (const t of expenses) {
    const g = (catGroups[t.category] ||= { amount: 0, count: 0 });
    g.amount += t.amount;
    g.count += 1;
  }
  const categories = Object.entries(catGroups)
    .map(([category, { amount, count }]) => {
      const budgetLimit =
        state.budgets.find((b) => b.category.toLowerCase() === category.toLowerCase())?.limit ?? null;
      const prevAmount =
        Object.entries(prevByCat).find(([k]) => k.toLowerCase() === category.toLowerCase())?.[1] ?? 0;
      return {
        category,
        amount,
        count,
        sharePct: spent > 0 ? (amount / spent) * 100 : 0,
        budgetLimit,
        prevAmount,
        overBudget: budgetLimit !== null && amount > budgetLimit,
      };
    })
    .sort((a, b) => b.amount - a.amount);

  const topExpenses = [...expenses].sort((a, b) => b.amount - a.amount).slice(0, 5);

  return {
    year,
    month,
    monthLabel,
    shortLabel,
    income,
    spent,
    remaining,
    savingsRatePct,
    expenseCount: expenses.length,
    daysElapsed,
    totalDays,
    dailyAverage,
    projectedMonthEnd,
    dailyExpenses,
    dailyIncome,
    peakDay,
    peakDayAmount,
    largestExpense: topExpenses[0] ?? null,
    categories,
    topExpenses,
    prevMonthShort,
    prevMonthSpent,
    changeVsPrevPct,
  };
}

export function MoneyView({ state, onSaveState }: { state: AppState; onSaveState: (n: AppState) => void }) {
  const sym = state.settings.currency || "$";
  const now = new Date();
  const [viewMode, setViewMode] = useState<"overview" | "calendar">("overview");
  const [graphTab, setGraphTab] = useState<"daily" | "6m" | "categories">("daily");
  const [calYear, setCalYear] = useState(now.getFullYear());
  const [calMonth, setCalMonth] = useState(now.getMonth()); // 0..11
  const [selectedDay, setSelectedDay] = useState<string | null>(null);

  // Modals: This Month Expense Report, AI Budget Coach (Last Month), Budget Editor
  const [reportOpen, setReportOpen] = useState(false);
  const [reportCopied, setReportCopied] = useState(false);

  const lastMonthDate = new Date(now.getFullYear(), now.getMonth() - 1, 1);
  const [aiModalOpen, setAiModalOpen] = useState(false);
  const [aiTarget, setAiTarget] = useState<{ year: number; month: number }>({
    year: lastMonthDate.getFullYear(),
    month: lastMonthDate.getMonth() + 1, // 1..12 for backend API
  });
  const [aiLoading, setAiLoading] = useState(false);
  const [aiError, setAiError] = useState<string | null>(null);
  const [aiAdvice, setAiAdvice] = useState<MoneyAdviceResponse | null>(null);
  const [appliedBudgets, setAppliedBudgets] = useState<Record<string, boolean>>({});
  const [adviceCopied, setAdviceCopied] = useState(false);

  const [editingBudgetCat, setEditingBudgetCat] = useState<string | null>(null);
  const [budgetLimitInput, setBudgetLimitInput] = useState("");

  const [type, setType] = useState<TxType>("EXPENSE");
  const [amount, setAmount] = useState("");
  const [category, setCategory] = useState("Food");
  const [note, setNote] = useState("");

  const monthTransactions = useMemo(
    () =>
      state.transactions
        .filter((t) => {
          const d = new Date(t.at);
          return d.getFullYear() === calYear && d.getMonth() === calMonth;
        })
        .sort((a, b) => b.at - a.at),
    [state.transactions, calYear, calMonth],
  );

  const byDay = useMemo(() => {
    const map: Record<string, Transaction[]> = {};
    for (const t of monthTransactions) {
      const k = dayKey(t.at);
      (map[k] ||= []).push(t);
    }
    return map;
  }, [monthTransactions]);

  const visibleTx = selectedDay ? byDay[selectedDay] || [] : monthTransactions;
  const income = monthTransactions.filter((t) => t.type === "INCOME").reduce((s, t) => s + t.amount, 0);
  const expense = monthTransactions.filter((t) => t.type === "EXPENSE").reduce((s, t) => s + t.amount, 0);

  const selectedReport = useMemo(
    () => buildDesktopMonthReport(state, calYear, calMonth),
    [state, calYear, calMonth],
  );
  const thisMonthReport = useMemo(
    () => buildDesktopMonthReport(state, now.getFullYear(), now.getMonth()),
    [state, now.getFullYear(), now.getMonth()],
  );
  const sixMonthSeries = useMemo(() => {
    const pts = Array.from({ length: 6 }, (_, i) => {
      const d = new Date(calYear, calMonth - (5 - i), 1);
      const y = d.getFullYear();
      const m = d.getMonth();
      const txs = state.transactions.filter((t) => {
        const td = new Date(t.at);
        return td.getFullYear() === y && td.getMonth() === m;
      });
      return {
        label: d.toLocaleDateString(undefined, { month: "short" }),
        income: txs.filter((t) => t.type === "INCOME").reduce((s, t) => s + t.amount, 0),
        spent: txs.filter((t) => t.type === "EXPENSE").reduce((s, t) => s + t.amount, 0),
      };
    });
    return pts;
  }, [state.transactions, calYear, calMonth]);

  const allCategoryNames = useMemo(() => {
    const set = new Set<string>([
      ...selectedReport.categories.map((c) => c.category),
      ...state.budgets.map((b) => b.category),
    ]);
    return Array.from(set).sort((a, b) => {
      const aAmt = selectedReport.categories.find((c) => c.category === a)?.amount ?? 0;
      const bAmt = selectedReport.categories.find((c) => c.category === b)?.amount ?? 0;
      return bAmt - aAmt;
    });
  }, [selectedReport.categories, state.budgets]);

  const setBudgetLimit = (cat: string, limit: number | null) => {
    const filtered = state.budgets.filter((b) => b.category.toLowerCase() !== cat.toLowerCase());
    const next = limit && limit > 0 ? [...filtered, { category: cat, limit }] : filtered;
    onSaveState({ ...state, budgets: next });
  };

  const fetchAiAdvice = useCallback(async (target: { year: number; month: number }) => {
    setAiLoading(true);
    setAiError(null);
    setAppliedBudgets({});
    try {
      const res = await api.moneyAdvice(target.year, target.month);
      setAiAdvice(res);
    } catch (e) {
      setAiError(e instanceof Error ? e.message : String(e));
    } finally {
      setAiLoading(false);
    }
  }, []);

  const openAiCoach = (year: number, month1Based: number) => {
    const target = { year, month: month1Based };
    setAiTarget(target);
    setAiModalOpen(true);
    void fetchAiAdvice(target);
  };

  const shiftMonth = (delta: number) => {
    const d = new Date(calYear, calMonth + delta, 1);
    setCalYear(d.getFullYear());
    setCalMonth(d.getMonth());
    setSelectedDay(null);
  };

  const monthTitle = new Date(calYear, calMonth, 1).toLocaleDateString(undefined, { month: "long", year: "numeric" });
  const daysInMonth = new Date(calYear, calMonth + 1, 0).getDate();
  const firstDow = (new Date(calYear, calMonth, 1).getDay() + 6) % 7; // Monday = 0
  const todayKey = dayKey(Date.now());

  const addTx = () => {
    const val = parseFloat(amount);
    if (!val || val <= 0) return;
    const nowMs = Date.now();
    let atMs = nowMs;
    if (selectedDay) {
      const [y, m, dd] = selectedDay.split("-").map(Number);
      const cur = new Date();
      atMs = new Date(y, m - 1, dd, cur.getHours(), cur.getMinutes()).getTime();
    }
    const tx: Transaction = {
      id: newId("tx"),
      amount: val,
      type,
      category,
      note: note.trim(),
      at: atMs,
      createdAt: nowMs,
    };
    onSaveState({ ...state, transactions: [tx, ...state.transactions] });
    setAmount("");
    setNote("");
  };

  const dayLabels = useMemo(
    () => Array.from({ length: selectedReport.totalDays }, (_, i) => `${selectedReport.shortLabel} ${i + 1}`),
    [selectedReport.totalDays, selectedReport.shortLabel],
  );
  const thisMonthDayLabels = useMemo(
    () => Array.from({ length: thisMonthReport.totalDays }, (_, i) => `${thisMonthReport.shortLabel} ${i + 1}`),
    [thisMonthReport.totalDays, thisMonthReport.shortLabel],
  );

  const copyExpenseReport = async () => {
    const r = thisMonthReport;
    const lines = [
      `Voxban Expense Report - ${r.monthLabel}`,
      `Total Spent: ${formatMoney(r.spent, sym)} (${r.expenseCount} expenses)`,
      `Total Income: ${formatMoney(r.income, sym)}`,
      `Remaining Balance: ${formatSignedMoney(r.remaining, sym)}`,
      `Daily Average: ${formatMoney(r.dailyAverage, sym)} / day`,
      `Projected Month-End: ${formatMoney(r.projectedMonthEnd, sym)}`,
      "",
      "Categories:",
      ...r.categories.map(
        (c) => `- ${c.category}: ${formatMoney(c.amount, sym)} (${Math.round(c.sharePct)}%, ${c.count}x)`,
      ),
    ];
    await navigator.clipboard.writeText(lines.join("\n")).catch(() => {});
    setReportCopied(true);
    setTimeout(() => setReportCopied(false), 1800);
  };

  const copyAiAdvice = async () => {
    if (!aiAdvice) return;
    const lines = [
      `Voxban AI Budget Coach - ${aiAdvice.monthLabel}`,
      aiAdvice.headline,
      aiAdvice.summary,
      "",
      "Key Findings:",
      ...aiAdvice.topFindings.map((f) => `- ${f}`),
      "",
      "Suggested Budgets:",
      ...aiAdvice.budgetRecommendations.map(
        (b) => `- ${b.category}: ${formatMoney(b.suggestedBudget, sym)} (${b.reason})`,
      ),
      "",
      "Money-Saving Tips:",
      ...aiAdvice.savingTips.map((t) => `- ${t.title}: ${t.detail} ${t.potentialSaving}`.trim()),
    ];
    await navigator.clipboard.writeText(lines.join("\n")).catch(() => {});
    setAdviceCopied(true);
    setTimeout(() => setAdviceCopied(false), 1800);
  };

  return (
    <div className="space-y-5">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div className="flex flex-wrap items-center gap-3">
          <h2 className="text-2xl font-bold tracking-tight">Money Manager</h2>
          <div className="flex items-center gap-1 vk-well px-2 py-1">
            <button onClick={() => shiftMonth(-1)} className="p-1 rounded-full hover:bg-black/10 bg-transparent border-0 cursor-pointer">
              <ChevronLeft className="w-4 h-4" />
            </button>
            <span className="text-xs font-semibold px-2 min-w-[120px] text-center">{monthTitle}</span>
            <button onClick={() => shiftMonth(1)} className="p-1 rounded-full hover:bg-black/10 bg-transparent border-0 cursor-pointer">
              <ChevronRight className="w-4 h-4" />
            </button>
          </div>
        </div>
        <div className="flex flex-wrap gap-1.5">
          <button
            onClick={() => setReportOpen(true)}
            className="vk-btn-outline px-3.5 py-1.5 text-xs cursor-pointer inline-flex items-center gap-1.5"
          >
            <BarChart3 className="w-3.5 h-3.5" style={{ color: "var(--vk-accent)" }} /> This Month Report
          </button>
          <button
            onClick={() => openAiCoach(lastMonthDate.getFullYear(), lastMonthDate.getMonth() + 1)}
            className="vk-btn-lime px-3.5 py-1.5 text-xs cursor-pointer border-0 inline-flex items-center gap-1.5"
          >
            <Sparkles className="w-3.5 h-3.5" /> AI Savings Tips
          </button>
          <button
            onClick={() => {
              setViewMode("overview");
              setSelectedDay(null);
            }}
            className={`px-3.5 py-1.5 text-xs rounded-full cursor-pointer border inline-flex items-center gap-1.5 ${
              viewMode === "overview" ? "vk-btn-lime border-transparent" : "vk-btn-outline"
            }`}
          >
            <Wallet className="w-3.5 h-3.5" /> Overview
          </button>
          <button
            onClick={() => setViewMode("calendar")}
            className={`px-3.5 py-1.5 text-xs rounded-full cursor-pointer border inline-flex items-center gap-1.5 ${
              viewMode === "calendar" ? "vk-btn-lime border-transparent" : "vk-btn-outline"
            }`}
          >
            <Calendar className="w-3.5 h-3.5" /> Calendar
          </button>
        </div>
      </div>

      <div className="grid grid-cols-1 sm:grid-cols-3 gap-4">
        <div
          className="rounded-3xl p-5"
          style={{
            background: income - expense < 0 ? "var(--vk-danger-soft)" : "#EAFF87",
            color: income - expense < 0 ? "var(--vk-danger)" : "#1B201C",
          }}
        >
          <div className="text-xs opacity-75">Remaining Balance ({monthTitle})</div>
          <div className="text-2xl font-bold mt-1">{formatSignedMoney(income - expense, sym)}</div>
        </div>
        <div className="vk-card p-5">
          <div className="text-xs" style={{ color: "var(--vk-low)" }}>Income</div>
          <div className="text-2xl font-bold mt-1" style={{ color: "var(--vk-low)" }}>
            +{formatMoney(income, sym)}
          </div>
        </div>
        <div className="vk-card p-5">
          <div className="text-xs" style={{ color: "var(--vk-danger)" }}>Expenses</div>
          <div className="text-2xl font-bold mt-1" style={{ color: "var(--vk-danger)" }}>
            -{formatMoney(expense, sym)}
          </div>
        </div>
      </div>

      {/* Money Manager Graph (Daily Cashflow / 6 Months / Categories) */}
      {viewMode === "overview" && (
        <div className="vk-card p-5 space-y-4">
          <div className="flex flex-wrap items-center justify-between gap-3">
            <div>
              <h3 className="font-semibold text-base">Cashflow Graph</h3>
              <p className="text-xs" style={{ color: "var(--vk-ink-2)" }}>
                {graphTab === "daily"
                  ? `Daily income and spending in ${monthTitle}`
                  : graphTab === "6m"
                  ? "6-month income vs spending trend"
                  : `Expense share by category in ${monthTitle}`}
              </p>
            </div>
            <div className="flex gap-1.5">
              {(
                [
                  ["daily", "Daily"],
                  ["6m", "6 Months"],
                  ["categories", "Categories"],
                ] as const
              ).map(([id, label]) => (
                <button
                  key={id}
                  onClick={() => setGraphTab(id)}
                  className={`px-3 py-1 text-xs rounded-full cursor-pointer border ${
                    graphTab === id ? "vk-btn-lime border-transparent" : "vk-btn-outline"
                  }`}
                >
                  {label}
                </button>
              ))}
            </div>
          </div>

          {graphTab === "daily" &&
            (selectedReport.spent <= 0 && selectedReport.income <= 0 ? (
              <p className="text-xs py-6 text-center" style={{ color: "var(--vk-ink-3)" }}>
                Log an income or expense in {monthTitle} to view your daily graph.
              </p>
            ) : (
              <div className="space-y-2">
                <MultiLineAreaChart
                  series={[
                    { label: "Income", values: selectedReport.dailyIncome, color: "var(--vk-low)" },
                    { label: "Spent", values: selectedReport.dailyExpenses, color: "var(--vk-danger)" },
                  ]}
                  labels={dayLabels}
                  height={180}
                  valueFormatter={(v) => formatMoney(v, sym)}
                />
                {selectedReport.peakDay && (
                  <div className="text-[11px]" style={{ color: "var(--vk-ink-3)" }}>
                    Peak spend: {selectedReport.shortLabel} {selectedReport.peakDay} ({formatMoney(selectedReport.peakDayAmount, sym)}) · Daily avg {formatMoney(selectedReport.dailyAverage, sym)}
                  </div>
                )}
              </div>
            ))}

          {graphTab === "6m" &&
            (sixMonthSeries.every((p) => p.income === 0 && p.spent === 0) ? (
              <p className="text-xs py-6 text-center" style={{ color: "var(--vk-ink-3)" }}>
                No transactions recorded in the last 6 months yet.
              </p>
            ) : (
              <div className="space-y-2">
                <MultiLineAreaChart
                  series={[
                    { label: "Income", values: sixMonthSeries.map((p) => p.income), color: "var(--vk-low)" },
                    { label: "Spent", values: sixMonthSeries.map((p) => p.spent), color: "var(--vk-danger)" },
                  ]}
                  labels={sixMonthSeries.map((p) => p.label)}
                  height={180}
                  valueFormatter={(v) => formatMoney(v, sym)}
                />
                <div className="text-[11px] font-medium" style={{ color: "var(--vk-ink-2)" }}>
                  6-month net balance:{" "}
                  {formatSignedMoney(
                    sixMonthSeries.reduce((acc, p) => acc + (p.income - p.spent), 0),
                    sym,
                  )}
                </div>
              </div>
            ))}

          {graphTab === "categories" &&
            (selectedReport.categories.length === 0 ? (
              <p className="text-xs py-6 text-center" style={{ color: "var(--vk-ink-3)" }}>
                No expenses in {monthTitle} to break down yet.
              </p>
            ) : (
              <div className="flex flex-wrap items-center gap-6 py-2">
                <DonutChart
                  values={selectedReport.categories.slice(0, 6).map((c) => c.amount)}
                  size={132}
                  strokeWidth={15}
                >
                  <span className="text-base font-bold">
                    {selectedReport.income > 0
                      ? `${Math.round((selectedReport.spent / selectedReport.income) * 100)}%`
                      : selectedReport.categories.length}
                  </span>
                  <span className="text-[10px]" style={{ color: "var(--vk-ink-3)" }}>
                    {selectedReport.income > 0 ? "of income" : "categories"}
                  </span>
                </DonutChart>
                <div className="flex-1 min-w-[200px] space-y-2 text-xs">
                  {selectedReport.categories.slice(0, 6).map((cat, idx) => (
                    <div key={cat.category} className="flex items-center justify-between gap-2">
                      <span className="flex items-center gap-2 truncate" style={{ color: "var(--vk-ink-2)" }}>
                        <span
                          className="w-2.5 h-2.5 rounded-full shrink-0"
                          style={{ background: CHART_PALETTE[idx % CHART_PALETTE.length] }}
                        />
                        <span className="truncate">
                          {cat.category} ({Math.round(cat.sharePct)}%)
                        </span>
                      </span>
                      <span className="font-semibold shrink-0">{formatMoney(cat.amount, sym)}</span>
                    </div>
                  ))}
                </div>
              </div>
            ))}
        </div>
      )}

      {/* Categories & Budgets (Overview) */}
      {viewMode === "overview" && allCategoryNames.length > 0 && (
        <div className="vk-card p-5 space-y-3">
          <div>
            <h3 className="font-semibold text-base">Spending by category</h3>
            <p className="text-xs" style={{ color: "var(--vk-ink-2)" }}>
              Click any category to set or update its monthly budget.
            </p>
          </div>
          <div className="space-y-2.5">
            {allCategoryNames.map((cat) => {
              const info = selectedReport.categories.find((c) => c.category === cat);
              const amt = info?.amount ?? 0;
              const budget = state.budgets.find((b) => b.category.toLowerCase() === cat.toLowerCase())?.limit ?? null;
              const over = budget !== null && amt > budget;
              const maxVal = Math.max(
                1,
                ...allCategoryNames.map((cName) => {
                  const a = selectedReport.categories.find((x) => x.category === cName)?.amount ?? 0;
                  const b = state.budgets.find((x) => x.category.toLowerCase() === cName.toLowerCase())?.limit ?? 0;
                  return Math.max(a, b);
                }),
              );
              const pct = budget ? Math.min(100, (amt / budget) * 100) : Math.min(100, (amt / maxVal) * 100);
              return (
                <button
                  key={cat}
                  onClick={() => {
                    setEditingBudgetCat(cat);
                    setBudgetLimitInput(budget ? String(budget) : "");
                  }}
                  className="w-full text-left bg-transparent border-0 p-1.5 rounded-xl hover:bg-black/5 cursor-pointer"
                >
                  <div className="flex items-center justify-between text-xs mb-1">
                    <span className="font-medium">{cat}</span>
                    <span style={{ color: over ? "var(--vk-danger)" : "var(--vk-ink-2)" }}>
                      {formatMoney(amt, sym)}
                      {budget ? ` / ${formatMoney(budget, sym)}` : ""}
                    </span>
                  </div>
                  <div className="w-full h-2 rounded-full overflow-hidden" style={{ background: "var(--vk-well)" }}>
                    <div
                      className="h-full rounded-full"
                      style={{
                        width: `${Math.max(2, pct)}%`,
                        background: over ? "var(--vk-danger)" : budget && pct > 80 ? "var(--vk-med)" : "#5AD28A",
                      }}
                    />
                  </div>
                </button>
              );
            })}
          </div>
        </div>
      )}

      {/* Monthly Money Calendar */}
      {viewMode === "calendar" && (
        <div className="vk-card p-5 space-y-3">
          <div className="flex items-center justify-between">
            <div className="text-sm font-semibold">Daily Income &amp; Expense Calendar</div>
            {selectedDay && (
              <button onClick={() => setSelectedDay(null)} className="vk-btn-outline px-3 py-1 text-xs cursor-pointer">
                Show full month
              </button>
            )}
          </div>
          <div className="grid grid-cols-7 gap-1.5 text-center text-[11px] font-semibold" style={{ color: "var(--vk-ink-3)" }}>
            {["Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun"].map((d) => (
              <div key={d} className="py-1">{d}</div>
            ))}
          </div>
          <div className="grid grid-cols-7 gap-1.5">
            {Array.from({ length: firstDow }).map((_, i) => (
              <div key={`pad-${i}`} />
            ))}
            {Array.from({ length: daysInMonth }).map((_, idx) => {
              const day = idx + 1;
              const k = `${calYear}-${String(calMonth + 1).padStart(2, "0")}-${String(day).padStart(2, "0")}`;
              const txs = byDay[k] || [];
              const dInc = txs.filter((t) => t.type === "INCOME").reduce((s, t) => s + t.amount, 0);
              const dExp = txs.filter((t) => t.type === "EXPENSE").reduce((s, t) => s + t.amount, 0);
              const isSel = selectedDay === k;
              const isToday = todayKey === k;
              return (
                <button
                  key={k}
                  onClick={() => setSelectedDay(isSel ? null : k)}
                  className="p-2 rounded-2xl min-h-[68px] flex flex-col items-start justify-between text-left cursor-pointer transition-all"
                  style={{
                    background: isSel ? "#EAFF87" : txs.length > 0 ? "var(--vk-surface)" : "transparent",
                    color: isSel ? "#1B201C" : "var(--vk-ink)",
                    border: isToday && !isSel ? "1.5px solid var(--vk-ink)" : "1px solid var(--vk-border)",
                  }}
                >
                  <span className="text-xs font-semibold">{day}</span>
                  {txs.length > 0 && (
                    <div className="w-full space-y-0.5 text-[10px] font-medium truncate">
                      {dInc > 0 && (
                        <div style={{ color: isSel ? "#1B201C" : "var(--vk-low)" }}>+{sym}{dInc.toLocaleString()}</div>
                      )}
                      {dExp > 0 && (
                        <div style={{ color: isSel ? "#1B201C" : "var(--vk-danger)" }}>-{sym}{dExp.toLocaleString()}</div>
                      )}
                    </div>
                  )}
                </button>
              );
            })}
          </div>
        </div>
      )}

      {/* Add transaction */}
      <div className="vk-card p-5 space-y-3">
        {selectedDay && (
          <div className="text-xs font-medium" style={{ color: "var(--vk-ink-2)" }}>
            Logging for selected date: <b>{selectedDay}</b>
          </div>
        )}
        <div className="flex flex-wrap gap-2 items-center">
          {(["EXPENSE", "INCOME"] as TxType[]).map((t) => (
            <button
              key={t}
              onClick={() => {
                setType(t);
                setCategory(t === "INCOME" ? "Salary" : "Food");
              }}
              className={`px-4 py-1.5 text-xs rounded-full cursor-pointer border ${
                type === t ? "vk-btn-lime border-transparent" : "vk-btn-outline"
              }`}
            >
              {t === "EXPENSE" ? "Expense" : "Income"}
            </button>
          ))}
          <input
            type="number"
            value={amount}
            onChange={(e) => setAmount(e.target.value)}
            placeholder={`Amount (${sym})`}
            className="vk-well px-3.5 py-2 text-sm border-0 outline-none w-36"
          />
          <select
            value={category}
            onChange={(e) => setCategory(e.target.value)}
            className="vk-well px-3.5 py-2 text-sm border-0 outline-none"
          >
            {(type === "INCOME" ? INCOME_CATS : EXPENSE_CATS).map((c) => (
              <option key={c} value={c}>{c}</option>
            ))}
          </select>
          <input
            value={note}
            onChange={(e) => setNote(e.target.value)}
            onKeyDown={(e) => {
              if (e.key === "Enter") addTx();
            }}
            placeholder="Note (optional)"
            className="vk-well px-3.5 py-2 text-sm border-0 outline-none flex-1 min-w-[160px]"
          />
          <button onClick={addTx} className="vk-btn-lime px-5 py-2 text-xs cursor-pointer inline-flex items-center gap-1">
            <Plus className="w-4 h-4" /> Log
          </button>
        </div>
      </div>

      {/* List */}
      <div className="vk-card p-4 space-y-2">
        {visibleTx.length === 0 ? (
          <p className="text-xs py-6 text-center" style={{ color: "var(--vk-ink-3)" }}>
            {selectedDay ? `No transactions on ${selectedDay}.` : `No transactions in ${monthTitle} yet.`}
          </p>
        ) : (
          visibleTx.map((t) => (
            <div
              key={t.id}
              className="p-3 rounded-2xl flex items-center justify-between gap-2"
              style={{ background: "var(--vk-surface)", border: "1px solid var(--vk-border)" }}
            >
              <div>
                <div className="text-sm font-medium">{t.category}</div>
                <div className="text-xs" style={{ color: "var(--vk-ink-2)" }}>
                  {t.note ? `${t.note} · ` : ""}{new Date(t.at).toLocaleDateString()}
                </div>
              </div>
              <div className="flex items-center gap-3">
                <span
                  className="font-semibold text-sm"
                  style={{ color: t.type === "INCOME" ? "var(--vk-low)" : "var(--vk-danger)" }}
                >
                  {t.type === "INCOME" ? "+" : "-"}{formatMoney(t.amount, sym)}
                </span>
                <button
                  onClick={() => onSaveState({ ...state, transactions: state.transactions.filter((x) => x.id !== t.id) })}
                  className="p-1.5 rounded-full hover:bg-red-500/15 bg-transparent border-0 cursor-pointer"
                >
                  <Trash2 className="w-4 h-4" style={{ color: "var(--vk-danger)" }} />
                </button>
              </div>
            </div>
          ))
        )}
      </div>

      {/* Budget Editor Modal */}
      {editingBudgetCat && (
        <div
          onClick={() => setEditingBudgetCat(null)}
          className="fixed inset-0 z-50 bg-black/60 flex items-center justify-center p-4"
        >
          <div onClick={(e) => e.stopPropagation()} className="vk-card max-w-sm w-full p-6 space-y-4">
            <div className="flex items-center justify-between">
              <h3 className="font-bold text-base">{editingBudgetCat} Monthly Budget</h3>
              <button onClick={() => setEditingBudgetCat(null)} className="p-1.5 rounded-full hover:bg-black/10 bg-transparent border-0 cursor-pointer">
                <X className="w-4 h-4" />
              </button>
            </div>
            <input
              type="number"
              value={budgetLimitInput}
              onChange={(e) => setBudgetLimitInput(e.target.value)}
              placeholder={`Monthly limit (${sym})`}
              className="w-full vk-well px-4 py-2.5 text-sm border-0 outline-none"
            />
            <div className="flex gap-2">
              <button
                onClick={() => {
                  setBudgetLimit(editingBudgetCat, null);
                  setEditingBudgetCat(null);
                }}
                className="px-4 py-2 rounded-full text-xs font-semibold cursor-pointer border-0"
                style={{ background: "var(--vk-danger-soft)", color: "var(--vk-danger)" }}
              >
                Remove
              </button>
              <button
                onClick={() => {
                  const val = parseFloat(budgetLimitInput);
                  setBudgetLimit(editingBudgetCat, Number.isFinite(val) && val > 0 ? val : null);
                  setEditingBudgetCat(null);
                }}
                className="vk-btn-lime flex-1 py-2 text-xs cursor-pointer border-0"
              >
                Save Budget
              </button>
            </div>
          </div>
        </div>
      )}

      {/* This Month Expense Report Modal */}
      {reportOpen && (
        <div
          onClick={() => setReportOpen(false)}
          className="fixed inset-0 z-50 bg-black/60 flex items-center justify-center p-4"
        >
          <div
            onClick={(e) => e.stopPropagation()}
            className="vk-card max-w-2xl w-full max-h-[90vh] overflow-y-auto p-6 space-y-4 shadow-2xl"
          >
            <div className="flex items-start justify-between gap-3">
              <div>
                <h3 className="text-lg font-bold">This Month Expense Report</h3>
                <p className="text-xs mt-0.5" style={{ color: "var(--vk-ink-2)" }}>
                  {thisMonthReport.monthLabel} · {thisMonthReport.expenseCount} expense
                  {thisMonthReport.expenseCount === 1 ? "" : "s"} · Day {thisMonthReport.daysElapsed}/{thisMonthReport.totalDays}
                </p>
              </div>
              <button onClick={() => setReportOpen(false)} className="p-1.5 rounded-full hover:bg-black/10 bg-transparent border-0 cursor-pointer">
                <X className="w-4 h-4" />
              </button>
            </div>

            {/* Executive Summary Banner */}
            <div className="rounded-3xl p-5 space-y-3" style={{ background: "#EAFF87", color: "#1B201C" }}>
              <div className="flex flex-wrap items-start justify-between gap-2">
                <div>
                  <div className="text-xs opacity-75">Total spent this month</div>
                  <div className="text-3xl font-bold tracking-tight">{formatMoney(thisMonthReport.spent, sym)}</div>
                </div>
                {thisMonthReport.changeVsPrevPct !== null && (
                  <span
                    className="px-3 py-1 rounded-full text-xs font-semibold"
                    style={{
                      background: "rgba(255,255,255,0.65)",
                      color: thisMonthReport.changeVsPrevPct > 0 ? "#B42318" : "#1E5E3A",
                    }}
                  >
                    {thisMonthReport.changeVsPrevPct > 0 ? "↑" : "↓"}{" "}
                    {Math.abs(Math.round(thisMonthReport.changeVsPrevPct))}% vs {thisMonthReport.prevMonthShort}
                  </span>
                )}
              </div>
              <div className="grid grid-cols-2 gap-2.5">
                <div className="rounded-2xl p-3" style={{ background: "rgba(255,255,255,0.58)" }}>
                  <div className="text-[11px] opacity-70">Income</div>
                  <div className="text-base font-bold">{formatMoney(thisMonthReport.income, sym)}</div>
                </div>
                <div className="rounded-2xl p-3" style={{ background: "rgba(255,255,255,0.58)" }}>
                  <div className="text-[11px] opacity-70">Remaining balance</div>
                  <div className="text-base font-bold">{formatSignedMoney(thisMonthReport.remaining, sym)}</div>
                </div>
              </div>
            </div>

            {/* 4 Key Metrics */}
            <div className="grid grid-cols-2 sm:grid-cols-4 gap-2.5">
              <div className="vk-well p-3">
                <div className="text-[11px]" style={{ color: "var(--vk-ink-3)" }}>Daily average</div>
                <div className="text-sm font-bold mt-0.5">{formatMoney(thisMonthReport.dailyAverage, sym)}</div>
              </div>
              <div className="vk-well p-3">
                <div className="text-[11px]" style={{ color: "var(--vk-ink-3)" }}>Month-end pace</div>
                <div className="text-sm font-bold mt-0.5">{formatMoney(thisMonthReport.projectedMonthEnd, sym)}</div>
              </div>
              <div className="vk-well p-3">
                <div className="text-[11px]" style={{ color: "var(--vk-ink-3)" }}>Peak spend day</div>
                <div className="text-sm font-bold mt-0.5">
                  {thisMonthReport.peakDayAmount > 0 ? formatMoney(thisMonthReport.peakDayAmount, sym) : "-"}
                </div>
                <div className="text-[10px]" style={{ color: "var(--vk-ink-2)" }}>
                  {thisMonthReport.peakDay ? `${thisMonthReport.shortLabel} ${thisMonthReport.peakDay}` : "None"}
                </div>
              </div>
              <div className="vk-well p-3">
                <div className="text-[11px]" style={{ color: "var(--vk-ink-3)" }}>Largest expense</div>
                <div className="text-sm font-bold mt-0.5">
                  {thisMonthReport.largestExpense ? formatMoney(thisMonthReport.largestExpense.amount, sym) : "-"}
                </div>
                <div className="text-[10px] truncate" style={{ color: "var(--vk-ink-2)" }}>
                  {thisMonthReport.largestExpense
                    ? thisMonthReport.largestExpense.note || thisMonthReport.largestExpense.category
                    : "None"}
                </div>
              </div>
            </div>

            {/* Daily Curve */}
            {thisMonthReport.spent > 0 && (
              <div className="p-4 rounded-2xl space-y-2" style={{ background: "var(--vk-surface)", border: "1px solid var(--vk-border)" }}>
                <div className="text-xs font-semibold">Daily spending curve</div>
                <LineAreaChart
                  values={thisMonthReport.dailyExpenses}
                  labels={thisMonthDayLabels}
                  color="var(--vk-danger)"
                  height={145}
                  valueFormatter={(v) => formatMoney(v, sym)}
                />
              </div>
            )}

            {/* Category Breakdown */}
            {thisMonthReport.categories.length > 0 ? (
              <div className="p-4 rounded-2xl space-y-3" style={{ background: "var(--vk-surface)", border: "1px solid var(--vk-border)" }}>
                <div className="text-xs font-semibold">Category breakdown</div>
                {thisMonthReport.categories.map((cat, idx) => {
                  const deltaPct =
                    cat.prevAmount > 0 ? Math.round(((cat.amount - cat.prevAmount) / cat.prevAmount) * 100) : null;
                  return (
                    <div key={cat.category} className="space-y-1">
                      <div className="flex items-center justify-between text-xs">
                        <span className="font-medium">
                          {cat.category} ({cat.count} item{cat.count === 1 ? "" : "s"})
                        </span>
                        <span className="font-semibold" style={{ color: cat.overBudget ? "var(--vk-danger)" : "var(--vk-ink)" }}>
                          {formatMoney(cat.amount, sym)} ({Math.round(cat.sharePct)}%)
                        </span>
                      </div>
                      <div className="flex items-center justify-between text-[11px]" style={{ color: "var(--vk-ink-3)" }}>
                        <span>
                          {cat.budgetLimit
                            ? cat.overBudget
                              ? `Over budget (${formatMoney(cat.budgetLimit, sym)})`
                              : `Budget ${formatMoney(cat.budgetLimit, sym)}`
                            : "No monthly budget"}
                        </span>
                        {deltaPct !== null && (
                          <span style={{ color: deltaPct > 10 ? "var(--vk-danger)" : deltaPct < -10 ? "var(--vk-low)" : undefined }}>
                            {deltaPct >= 0 ? "+" : ""}{deltaPct}% vs last mo
                          </span>
                        )}
                      </div>
                      <div className="w-full h-2 rounded-full overflow-hidden" style={{ background: "var(--vk-well)" }}>
                        <div
                          className="h-full rounded-full"
                          style={{
                            width: `${Math.max(3, cat.sharePct)}%`,
                            background: cat.overBudget ? "var(--vk-danger)" : CHART_PALETTE[idx % CHART_PALETTE.length],
                          }}
                        />
                      </div>
                    </div>
                  );
                })}
              </div>
            ) : (
              <p className="text-xs py-6 text-center" style={{ color: "var(--vk-ink-3)" }}>
                No expenses recorded in {thisMonthReport.monthLabel} yet.
              </p>
            )}

            {/* Top Expenses */}
            {thisMonthReport.topExpenses.length > 0 && (
              <div className="p-4 rounded-2xl space-y-2" style={{ background: "var(--vk-surface)", border: "1px solid var(--vk-border)" }}>
                <div className="text-xs font-semibold">Top expenses</div>
                {thisMonthReport.topExpenses.map((tx) => (
                  <div key={tx.id} className="flex items-center justify-between text-xs py-1">
                    <div className="min-w-0 pr-2">
                      <span className="font-medium">{tx.note || tx.category}</span>
                      <span className="ml-2" style={{ color: "var(--vk-ink-3)" }}>
                        {tx.category} · {new Date(tx.at).toLocaleDateString(undefined, { month: "short", day: "numeric" })}
                      </span>
                    </div>
                    <span className="font-semibold shrink-0" style={{ color: "var(--vk-danger)" }}>
                      {formatMoney(tx.amount, sym)}
                    </span>
                  </div>
                ))}
              </div>
            )}

            <div className="flex flex-wrap gap-2 pt-1">
              <button
                onClick={() => void copyExpenseReport()}
                className="vk-btn-outline px-4 py-2 text-xs cursor-pointer inline-flex items-center gap-1.5"
              >
                {reportCopied ? <Check className="w-3.5 h-3.5 text-emerald-600" /> : <Copy className="w-3.5 h-3.5" />}
                {reportCopied ? "Copied!" : "Copy Report"}
              </button>
              <button
                onClick={() => {
                  setReportOpen(false);
                  openAiCoach(lastMonthDate.getFullYear(), lastMonthDate.getMonth() + 1);
                }}
                className="vk-btn-lime flex-1 py-2.5 text-xs cursor-pointer border-0 inline-flex items-center justify-center gap-1.5"
              >
                <Sparkles className="w-3.5 h-3.5" /> Get AI Budget Tips (Last Month)
              </button>
            </div>
          </div>
        </div>
      )}

      {/* AI Last-Month Expense & Savings Coach Modal */}
      {aiModalOpen && (
        <div
          onClick={() => setAiModalOpen(false)}
          className="fixed inset-0 z-50 bg-black/60 flex items-center justify-center p-4"
        >
          <div
            onClick={(e) => e.stopPropagation()}
            className="vk-card max-w-2xl w-full max-h-[90vh] overflow-y-auto p-6 space-y-4 shadow-2xl"
          >
            <div className="flex items-start justify-between gap-3">
              <div>
                <h3 className="text-lg font-bold flex items-center gap-2">
                  <Sparkles className="w-4 h-4" style={{ color: "var(--vk-accent)" }} /> AI Budget &amp; Savings Coach
                </h3>
                <p className="text-xs mt-0.5" style={{ color: "var(--vk-ink-2)" }}>
                  Reads last month's expenses to recommend smarter budgets and practical ways to save.
                </p>
              </div>
              <button onClick={() => setAiModalOpen(false)} className="p-1.5 rounded-full hover:bg-black/10 bg-transparent border-0 cursor-pointer">
                <X className="w-4 h-4" />
              </button>
            </div>

            {/* Target Month Selector (Last Month default, This Month option) */}
            <div className="flex gap-2">
              <button
                onClick={() => {
                  const t = { year: lastMonthDate.getFullYear(), month: lastMonthDate.getMonth() + 1 };
                  setAiTarget(t);
                  void fetchAiAdvice(t);
                }}
                className={`flex-1 py-1.5 text-xs rounded-full cursor-pointer border ${
                  aiTarget.year === lastMonthDate.getFullYear() && aiTarget.month === lastMonthDate.getMonth() + 1
                    ? "vk-btn-lime border-transparent"
                    : "vk-btn-outline"
                }`}
              >
                Last Month ({lastMonthDate.toLocaleDateString(undefined, { month: "short", year: "numeric" })})
              </button>
              <button
                onClick={() => {
                  const t = { year: now.getFullYear(), month: now.getMonth() + 1 };
                  setAiTarget(t);
                  void fetchAiAdvice(t);
                }}
                className={`flex-1 py-1.5 text-xs rounded-full cursor-pointer border ${
                  aiTarget.year === now.getFullYear() && aiTarget.month === now.getMonth() + 1
                    ? "vk-btn-lime border-transparent"
                    : "vk-btn-outline"
                }`}
              >
                This Month ({now.toLocaleDateString(undefined, { month: "short", year: "numeric" })})
              </button>
            </div>

            {aiLoading ? (
              <div className="vk-well p-8 text-center space-y-3">
                <Loader2 className="w-7 h-7 animate-spin mx-auto" style={{ color: "var(--vk-accent)" }} />
                <div className="text-sm font-semibold">Analyzing your expense history…</div>
                <p className="text-xs" style={{ color: "var(--vk-ink-2)" }}>
                  Evaluating spending categories, budgets, and savings potential with {state.settings.engine}.
                </p>
              </div>
            ) : aiError ? (
              <div className="p-4 rounded-2xl space-y-3" style={{ background: "var(--vk-danger-soft)" }}>
                <div className="text-sm font-semibold" style={{ color: "var(--vk-danger)" }}>
                  Could not analyze expenses
                </div>
                <p className="text-xs">{aiError}</p>
                <button
                  onClick={() => void fetchAiAdvice(aiTarget)}
                  className="vk-btn-lime px-4 py-2 text-xs cursor-pointer border-0"
                >
                  Retry
                </button>
              </div>
            ) : aiAdvice && aiAdvice.totalSpent <= 0 ? (
              <div className="vk-well p-6 text-center space-y-3">
                <div className="text-sm font-semibold">No expenses recorded in {aiAdvice.monthLabel}</div>
                <p className="text-xs" style={{ color: "var(--vk-ink-2)" }}>
                  Once expenses exist in {aiAdvice.monthLabel}, AI will analyze your spending and suggest concrete budget and savings improvements.
                </p>
                {aiTarget.month !== now.getMonth() + 1 && thisMonthReport.spent > 0 && (
                  <button
                    onClick={() => {
                      const t = { year: now.getFullYear(), month: now.getMonth() + 1 };
                      setAiTarget(t);
                      void fetchAiAdvice(t);
                    }}
                    className="vk-btn-lime px-4 py-2 text-xs cursor-pointer border-0 inline-flex items-center gap-1.5"
                  >
                    <Sparkles className="w-3.5 h-3.5" /> Analyze This Month Instead
                  </button>
                )}
              </div>
            ) : aiAdvice ? (
              <div className="space-y-4">
                {/* Summary + Score Hero */}
                <div className="rounded-3xl p-5 space-y-3" style={{ background: "#EAFF87", color: "#1B201C" }}>
                  <div className="flex items-center gap-4">
                    <ProgressRing
                      progress={aiAdvice.healthScore / 100}
                      size={74}
                      strokeWidth={8}
                      color="#1E5E3A"
                      trackColor="rgba(255,255,255,0.6)"
                    >
                      <span className="text-lg font-bold">{aiAdvice.healthScore}</span>
                      <span className="text-[9px] opacity-70">score</span>
                    </ProgressRing>
                    <div className="min-w-0 space-y-1">
                      <span
                        className="inline-block px-2.5 py-0.5 rounded-full text-[10px] font-semibold"
                        style={{ background: "rgba(255,255,255,0.65)" }}
                      >
                        {aiAdvice.engine}
                      </span>
                      <div className="text-base font-bold leading-snug">{aiAdvice.headline}</div>
                    </div>
                  </div>
                  <p className="text-xs leading-relaxed opacity-85">{aiAdvice.summary}</p>
                  <div className="grid grid-cols-3 gap-2 text-xs">
                    <div className="rounded-2xl p-2.5" style={{ background: "rgba(255,255,255,0.58)" }}>
                      <div className="text-[10px] opacity-70">Spent ({aiAdvice.monthLabel})</div>
                      <div className="font-bold mt-0.5">{formatMoney(aiAdvice.totalSpent, sym)}</div>
                    </div>
                    <div className="rounded-2xl p-2.5" style={{ background: "rgba(255,255,255,0.58)" }}>
                      <div className="text-[10px] opacity-70">Remaining</div>
                      <div className="font-bold mt-0.5">{formatSignedMoney(aiAdvice.remaining, sym)}</div>
                    </div>
                    <div className="rounded-2xl p-2.5" style={{ background: "rgba(255,255,255,0.58)" }}>
                      <div className="text-[10px] opacity-70">Potential savings</div>
                      <div className="font-bold mt-0.5" style={{ color: "#1E5E3A" }}>
                        {formatMoney(aiAdvice.estimatedMonthlySavings, sym)}/mo
                      </div>
                    </div>
                  </div>
                </div>

                {/* Key Findings */}
                {aiAdvice.topFindings.length > 0 && (
                  <div className="p-4 rounded-2xl space-y-2" style={{ background: "var(--vk-surface)", border: "1px solid var(--vk-border)" }}>
                    <div className="text-xs font-semibold">Key findings</div>
                    <ul className="space-y-1.5 text-xs pl-4 m-0" style={{ color: "var(--vk-ink-2)" }}>
                      {aiAdvice.topFindings.map((item, i) => (
                        <li key={i}>{item}</li>
                      ))}
                    </ul>
                  </div>
                )}

                {/* Suggested Budgets with 1-Click Apply */}
                {aiAdvice.budgetRecommendations.length > 0 && (
                  <div className="p-4 rounded-2xl space-y-2.5" style={{ background: "var(--vk-surface)", border: "1px solid var(--vk-border)" }}>
                    <div>
                      <div className="text-xs font-semibold">Suggested monthly budgets</div>
                      <div className="text-[11px]" style={{ color: "var(--vk-ink-3)" }}>
                        Click Apply to save a recommended monthly limit directly to your Money Manager.
                      </div>
                    </div>
                    {aiAdvice.budgetRecommendations.map((rec) => {
                      const applied = Boolean(appliedBudgets[rec.category]);
                      return (
                        <div
                          key={rec.category}
                          className="p-3 rounded-2xl flex items-start justify-between gap-3"
                          style={{ background: "var(--vk-raised)", border: "1px solid var(--vk-border)" }}
                        >
                          <div className="min-w-0 space-y-0.5">
                            <div className="text-sm font-semibold">{rec.category}</div>
                            <div className="text-xs font-medium" style={{ color: "var(--vk-accent)" }}>
                              Spent {formatMoney(rec.currentSpent, sym)} → Suggested {formatMoney(rec.suggestedBudget, sym)}
                            </div>
                            <div className="text-xs" style={{ color: "var(--vk-ink-2)" }}>{rec.reason}</div>
                          </div>
                          <button
                            onClick={() => {
                              setBudgetLimit(rec.category, rec.suggestedBudget);
                              setAppliedBudgets((prev) => ({ ...prev, [rec.category]: true }));
                            }}
                            disabled={applied}
                            className={`px-3 py-1.5 rounded-full text-xs font-semibold shrink-0 cursor-pointer border-0 inline-flex items-center gap-1 ${
                              applied ? "" : "vk-btn-lime"
                            }`}
                            style={applied ? { background: "var(--vk-low-soft)", color: "var(--vk-low)" } : undefined}
                          >
                            {applied ? <Check className="w-3.5 h-3.5" /> : null}
                            {applied ? "Applied" : "Apply"}
                          </button>
                        </div>
                      );
                    })}
                  </div>
                )}

                {/* Money-Saving Tips */}
                {aiAdvice.savingTips.length > 0 && (
                  <div className="p-4 rounded-2xl space-y-2.5" style={{ background: "var(--vk-surface)", border: "1px solid var(--vk-border)" }}>
                    <div className="text-xs font-semibold">Ways to save more</div>
                    {aiAdvice.savingTips.map((tip, i) => (
                      <div
                        key={i}
                        className="p-3 rounded-2xl space-y-1"
                        style={{ background: "var(--vk-raised)", border: "1px solid var(--vk-border)" }}
                      >
                        <div className="flex items-center justify-between gap-2">
                          <span className="text-xs font-semibold">{tip.title}</span>
                          {tip.potentialSaving && (
                            <span
                              className="px-2 py-0.5 rounded-full text-[10px] font-semibold shrink-0"
                              style={{ background: "var(--vk-low-soft)", color: "var(--vk-low)" }}
                            >
                              {tip.potentialSaving}
                            </span>
                          )}
                        </div>
                        {tip.detail && (
                          <p className="text-xs m-0" style={{ color: "var(--vk-ink-2)" }}>{tip.detail}</p>
                        )}
                      </div>
                    ))}
                  </div>
                )}

                {aiAdvice.isOfflineFallback && (
                  <p className="text-[11px]" style={{ color: "var(--vk-ink-3)" }}>
                    Tip: Configure Gemini, ChatGPT, Claude, or local Gemma 4 in Settings for deeper personalized AI advice.
                  </p>
                )}

                <div className="flex flex-wrap gap-2 pt-1">
                  <button
                    onClick={() => void fetchAiAdvice(aiTarget)}
                    className="vk-btn-outline px-4 py-2 text-xs cursor-pointer inline-flex items-center gap-1.5"
                  >
                    <RefreshCw className="w-3.5 h-3.5" /> Re-analyze
                  </button>
                  <button
                    onClick={() => void copyAiAdvice()}
                    className="vk-btn-outline px-4 py-2 text-xs cursor-pointer inline-flex items-center gap-1.5"
                  >
                    {adviceCopied ? <Check className="w-3.5 h-3.5 text-emerald-600" /> : <Copy className="w-3.5 h-3.5" />}
                    {adviceCopied ? "Copied!" : "Copy Advice"}
                  </button>
                </div>
              </div>
            ) : null}
          </div>
        </div>
      )}
    </div>
  );
}

export function VaultView() {
  const [exists, setExists] = useState<boolean | null>(null);
  const [biometric, setBiometric] = useState<BiometricStatus>({
    available: false,
    enrolled: false,
    label: "Fingerprint",
  });
  const [enrollOnUnlock, setEnrollOnUnlock] = useState(true);
  const [bioBusy, setBioBusy] = useState(false);
  const [bioNotice, setBioNotice] = useState<string | null>(null);
  const [justLocked, setJustLocked] = useState(false);
  const autoPromptedRef = useRef(false);
  const [passphrase, setPassphrase] = useState("");
  const [unlocked, setUnlocked] = useState(false);
  const [entries, setEntries] = useState<PasswordEntry[]>([]);
  const [error, setError] = useState<string | null>(null);
  const [revealed, setRevealed] = useState<Record<string, boolean>>({});
  const [copiedId, setCopiedId] = useState<string | null>(null);

  // One-time QR sharing modals
  const [sharingEntry, setSharingEntry] = useState<PasswordEntry | null>(null);
  const [shareMode, setShareMode] = useState<"lan" | "direct">("lan");
  const [shareTtl, setShareTtl] = useState<number>(120);
  const [shareData, setShareData] = useState<VaultShareCreateResponse | null>(null);
  const [shareBurned, setShareBurned] = useState(false);
  const [shareClaimed, setShareClaimed] = useState(false);
  const [shareRemaining, setShareRemaining] = useState(120);
  const [importOpen, setImportOpen] = useState(false);
  const [importCode, setImportCode] = useState("");
  const [importBusy, setImportBusy] = useState(false);
  const [importErr, setImportErr] = useState<string | null>(null);

  // Google Password Manager CSV import / export
  const googleCsvInputRef = useRef<HTMLInputElement | null>(null);
  const [pendingGoogleCsv, setPendingGoogleCsv] = useState<GoogleCsvParseResult | null>(null);
  const [googleExportModalOpen, setGoogleExportModalOpen] = useState(false);

  const [title, setTitle] = useState("");
  const [username, setUsername] = useState("");
  const [password, setPassword] = useState("");
  const [url, setUrl] = useState("");

  const unlockWithBiometric = useCallback(async (labelFallback?: string) => {
    setError(null);
    setBioNotice(null);
    setBioBusy(true);
    try {
      const res = await api.vaultBiometricUnlock();
      if (res.ok) {
        setEntries(res.entries || []);
        setUnlocked(true);
        setPassphrase("");
        setJustLocked(false);
        if (res.biometric) setBiometric(res.biometric);
      } else {
        if (res.biometric) setBiometric(res.biometric);
        setError(res.error || `${labelFallback || "Biometric"} unlock cancelled. Enter your master password below.`);
      }
    } catch (e) {
      setError(e instanceof Error ? e.message : String(e));
    } finally {
      setBioBusy(false);
    }
  }, []);

  useEffect(() => {
    void api
      .vaultStatus()
      .then((r) => {
        setExists(r.exists);
        if (r.biometric) {
          setBiometric(r.biometric);
          setEnrollOnUnlock(!r.exists && r.biometric.available);
          if (r.exists && r.biometric.available && r.biometric.enrolled && !autoPromptedRef.current) {
            autoPromptedRef.current = true;
            void unlockWithBiometric(r.biometric.label);
          }
        }
      })
      .catch(() => setExists(false));
  }, [unlockWithBiometric]);

  const generateShareQr = useCallback(async (entry: PasswordEntry, mode: "lan" | "direct", ttl: number) => {
    setShareBurned(false);
    setShareClaimed(false);
    try {
      const res = await api.vaultShareCreate(entry, mode, ttl);
      setShareData(res);
      setShareRemaining(ttl);
    } catch (e) {
      setError(e instanceof Error ? e.message : String(e));
    }
  }, []);

  useEffect(() => {
    if (!sharingEntry) return;
    void generateShareQr(sharingEntry, shareMode, shareTtl);
  }, [sharingEntry, shareMode, shareTtl, generateShareQr]);

  useEffect(() => {
    if (!sharingEntry || !shareData?.shareId || shareBurned) return;
    const id = setInterval(() => {
      const left = Math.max(0, Math.floor(((shareData.expiresAt || 0) - Date.now()) / 1000));
      setShareRemaining(left);
      if (left <= 0) {
        setShareBurned(true);
        return;
      }
      if (shareData.mode === "lan" && shareData.shareId) {
        void api
          .vaultShareStatus(shareData.shareId)
          .then((st) => {
            if (st.claimed) {
              setShareClaimed(true);
              setShareBurned(true);
            } else if (st.burned || st.expired) {
              setShareBurned(true);
            }
          })
          .catch(() => {});
      }
    }, 600);
    return () => clearInterval(id);
  }, [sharingEntry, shareData, shareBurned]);

  const closeShareModal = () => {
    if (shareData?.shareId) {
      void api.vaultShareBurn(shareData.shareId).catch(() => {});
    }
    setSharingEntry(null);
    setShareData(null);
    setShareBurned(false);
    setShareClaimed(false);
  };

  const unlock = async () => {
    if (!passphrase.trim()) return;
    setError(null);
    setBioNotice(null);
    const shouldEnroll = biometric.available && !biometric.enrolled && enrollOnUnlock;
    if (shouldEnroll) setBioBusy(true);
    try {
      const res = await api.vaultUnlock(passphrase, shouldEnroll);
      if (res.ok) {
        setEntries(res.entries || []);
        setUnlocked(true);
        setExists(true);
        setJustLocked(false);
        if (res.biometric) setBiometric(res.biometric);
        if (res.biometricWarning) {
          setBioNotice(res.biometricWarning);
        } else if (shouldEnroll && res.biometric?.enrolled) {
          setBioNotice(`${res.biometric.label} enabled - next time it will prompt automatically.`);
        }
      } else {
        setError(res.error || "Wrong master password.");
      }
    } catch (e) {
      setError(e instanceof Error ? e.message : String(e));
    } finally {
      setBioBusy(false);
    }
  };

  const toggleBiometric = async () => {
    setError(null);
    setBioNotice(null);
    setBioBusy(true);
    try {
      if (biometric.enrolled) {
        const res = await api.vaultBiometricDisable();
        if (res.biometric) setBiometric(res.biometric);
        setBioNotice(`${biometric.label} unlock disabled for this PC.`);
      } else {
        const res = await api.vaultBiometricEnable(passphrase || undefined);
        if (res.biometric) setBiometric(res.biometric);
        setBioNotice(`${res.biometric?.label || biometric.label} enabled - Vault will auto-ask next time.`);
      }
    } catch (e) {
      setError(e instanceof Error ? e.message : String(e));
    } finally {
      setBioBusy(false);
    }
  };

  const lockVault = async () => {
    await api.vaultLock().catch(() => {});
    setUnlocked(false);
    setEntries([]);
    setPassphrase("");
    setError(null);
    setBioNotice(null);
    setJustLocked(true);
  };

  const persist = async (next: PasswordEntry[]) => {
    setEntries(next);
    await api.vaultSave(next, passphrase || undefined);
    setExists(true);
  };

  const addEntry = async () => {
    if (!title.trim() || !password.trim()) return;
    const now = Date.now();
    const item: PasswordEntry = {
      id: newId("pw"),
      title: title.trim(),
      username: username.trim(),
      password: password.trim(),
      url: url.trim(),
      notes: "",
      createdAt: now,
      updatedAt: now,
    };
    await persist([item, ...entries]);
    setTitle("");
    setUsername("");
    setPassword("");
    setUrl("");
  };

  const importSharedCode = async () => {
    if (!importCode.trim()) return;
    setImportBusy(true);
    setImportErr(null);
    try {
      const res = await api.vaultShareImport(importCode.trim());
      if (res.ok && res.entry) {
        await persist([res.entry, ...entries]);
        setBioNotice(`Imported shared login “${res.entry.title}”${res.burnedOnSender ? " (burned on sender)" : ""}.`);
        setImportCode("");
        setImportOpen(false);
      } else {
        setImportErr(res.error || "Could not import shared password.");
      }
    } catch (e) {
      setImportErr(e instanceof Error ? e.message : String(e));
    } finally {
      setImportBusy(false);
    }
  };

  const handleGoogleCsvPicked = async (file: File | undefined) => {
    if (!file) return;
    setError(null);
    setBioNotice(null);
    try {
      const raw = await file.text();
      const parsed = parseGooglePasswordsCsv(raw);
      if (parsed.entries.length === 0) {
        setError("No passwords were found in that CSV file. Make sure it is a Google Passwords export.");
      } else {
        setPendingGoogleCsv(parsed);
      }
    } catch (e) {
      setError(e instanceof Error ? e.message : "Could not read Google Passwords CSV.");
    }
  };

  const confirmGoogleCsvImport = async () => {
    if (!pendingGoogleCsv) return;
    const plan = planVaultMerge(entries, pendingGoogleCsv.entries);
    if (plan.toAdd.length > 0) {
      await persist([...plan.toAdd, ...entries]);
    }
    const parts: string[] = [];
    if (plan.toAdd.length > 0) {
      parts.push(`Imported ${plan.toAdd.length} password${plan.toAdd.length === 1 ? "" : "s"} from Google Passwords`);
    } else {
      parts.push("All passwords from that file were already in your Vault");
    }
    if (plan.duplicateCount > 0) {
      parts.push(`${plan.duplicateCount} duplicate${plan.duplicateCount === 1 ? "" : "s"} skipped`);
    }
    parts.push("existing logins preserved");
    setBioNotice(parts.join(" · "));
    setPendingGoogleCsv(null);
  };

  const confirmGoogleCsvExport = () => {
    const csv = exportGooglePasswordsCsv(entries);
    const blob = new Blob([csv], { type: "text/csv;charset=utf-8" });
    const urlObj = URL.createObjectURL(blob);
    const a = document.createElement("a");
    a.href = urlObj;
    const today = new Date().toISOString().slice(0, 10);
    a.download = `voxban-google-passwords-${today}.csv`;
    document.body.appendChild(a);
    a.click();
    a.remove();
    URL.revokeObjectURL(urlObj);
    setGoogleExportModalOpen(false);
    setBioNotice(
      `Exported ${entries.length} login${entries.length === 1 ? "" : "s"} to Google Passwords CSV. Delete the plain-text file after importing into Chrome.`,
    );
  };

  if (!unlocked) {
    const bioEnrolled = Boolean(exists && biometric.available && biometric.enrolled);
    return (
      <div className="max-w-md mx-auto vk-card p-6 space-y-4 mt-8 text-center">
        <div
          onClick={() => {
            if (bioEnrolled && !bioBusy) void unlockWithBiometric(biometric.label);
          }}
          title={bioEnrolled ? `Tap to scan ${biometric.label} again` : undefined}
          className={`w-14 h-14 mx-auto rounded-full bg-[#EAFF87] text-[#1B201C] flex items-center justify-center ${
            bioEnrolled ? "cursor-pointer" : ""
          } ${bioBusy ? "animate-pulse" : ""}`}
        >
          {bioEnrolled ? <Fingerprint className="w-7 h-7" /> : <Lock className="w-6 h-6" />}
        </div>
        <h2 className="text-xl font-bold">Encrypted Password Vault</h2>
        <p className="text-xs" style={{ color: "var(--vk-ink-2)" }}>
          {bioBusy && bioEnrolled
            ? `Waiting for ${biometric.label}… place your finger on the sensor.`
            : exists
            ? bioEnrolled
              ? justLocked
                ? `Vault locked. Tap the fingerprint icon for ${biometric.label} or enter your master password.`
                : `${biometric.label} prompts automatically, or enter your master password below.`
              : "Enter your master password to decrypt your AES-256-GCM vault."
            : "Choose a master password to create your local AES-256-GCM encrypted vault."}
        </p>

        <input
          type="password"
          value={passphrase}
          onChange={(e) => setPassphrase(e.target.value)}
          onKeyDown={(e) => {
            if (e.key === "Enter") void unlock();
          }}
          placeholder="Master password"
          className="w-full vk-well px-4 py-2.5 text-sm border-0 outline-none"
        />

        {biometric.available && !biometric.enrolled && (
          <label
            className="flex items-center justify-center gap-2 text-xs cursor-pointer select-none py-1"
            style={{ color: "var(--vk-ink-2)" }}
          >
            <input
              type="checkbox"
              checked={enrollOnUnlock}
              onChange={(e) => setEnrollOnUnlock(e.target.checked)}
              className="rounded cursor-pointer"
            />
            <Fingerprint className="w-3.5 h-3.5" style={{ color: "var(--vk-accent)" }} />
            <span>Auto-unlock with {biometric.label} on this PC</span>
          </label>
        )}

        {error && <div className="text-xs" style={{ color: "var(--vk-danger)" }}>{error}</div>}

        <button
          onClick={() => void unlock()}
          disabled={bioBusy}
          className="vk-btn-lime w-full py-2.5 text-sm cursor-pointer inline-flex items-center justify-center gap-2 disabled:opacity-60"
        >
          <Unlock className="w-4 h-4" />{" "}
          {bioBusy ? `Verifying ${biometric.label}…` : exists ? "Unlock with Master Password" : "Create & Unlock"}
        </button>
      </div>
    );
  }

  return (
    <div className="space-y-5">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <div className="flex items-center gap-2">
          <ShieldCheck className="w-5 h-5" style={{ color: "var(--vk-low)" }} />
          <h2 className="text-2xl font-bold tracking-tight">Password Vault</h2>
        </div>
        <div className="flex flex-wrap items-center gap-2">
          <input
            ref={googleCsvInputRef}
            type="file"
            accept=".csv,text/csv,text/plain"
            className="hidden"
            onChange={(ev) => {
              const f = ev.target.files?.[0];
              ev.target.value = "";
              void handleGoogleCsvPicked(f);
            }}
          />
          <button
            onClick={() => googleCsvInputRef.current?.click()}
            className="vk-btn-lime px-3.5 py-1.5 text-xs cursor-pointer border-0 inline-flex items-center gap-1.5"
            title="Import passwords from Google Password Manager CSV"
          >
            <Upload className="w-3.5 h-3.5" /> Import Google CSV
          </button>
          <button
            onClick={() => setGoogleExportModalOpen(true)}
            disabled={entries.length === 0}
            className="vk-btn-outline px-3.5 py-1.5 text-xs cursor-pointer inline-flex items-center gap-1.5 disabled:opacity-45"
            title="Export Vault to Google Password Manager CSV"
          >
            <Download className="w-3.5 h-3.5" /> Export Google CSV
          </button>
          <button
            onClick={() => {
              setImportOpen(true);
              setImportErr(null);
            }}
            className="vk-btn-outline px-3.5 py-1.5 text-xs cursor-pointer inline-flex items-center gap-1.5"
          >
            <QrCode className="w-3.5 h-3.5" /> Receive 1-Time Share
          </button>
          {biometric.available && (
            <button
              onClick={() => void toggleBiometric()}
              disabled={bioBusy}
              className={`${biometric.enrolled ? "vk-btn-lime" : "vk-btn-outline"} px-3.5 py-1.5 text-xs cursor-pointer inline-flex items-center gap-1.5 disabled:opacity-60`}
              title={biometric.enrolled ? `Click to turn off ${biometric.label}` : `Turn on ${biometric.label} unlock`}
            >
              <Fingerprint className="w-3.5 h-3.5" />
              {bioBusy
                ? "Verifying…"
                : biometric.enrolled
                ? `${biometric.label} Active`
                : `Enable ${biometric.label}`}
            </button>
          )}
          <button
            onClick={() => void lockVault()}
            className="vk-btn-outline px-4 py-1.5 text-xs cursor-pointer"
          >
            Lock Vault
          </button>
        </div>
      </div>

      {(bioNotice || error) && (
        <div
          className="vk-card px-4 py-2.5 text-xs flex items-center gap-2"
          style={{ color: error ? "var(--vk-danger)" : "var(--vk-ink)" }}
        >
          <Fingerprint className="w-4 h-4 shrink-0" style={{ color: error ? "var(--vk-danger)" : "var(--vk-low)" }} />
          <span>{error || bioNotice}</span>
        </div>
      )}

      <div className="vk-card p-5 grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-5 gap-2.5">
        <input value={title} onChange={(e) => setTitle(e.target.value)} placeholder="Site / App" className="vk-well px-3 py-2 text-sm border-0 outline-none" />
        <input value={username} onChange={(e) => setUsername(e.target.value)} placeholder="Username / email" className="vk-well px-3 py-2 text-sm border-0 outline-none" />
        <div className="vk-well px-3 py-2 flex items-center gap-1">
          <input value={password} onChange={(e) => setPassword(e.target.value)} placeholder="Password" className="bg-transparent border-0 outline-none text-sm flex-1 min-w-0" />
          <button
            onClick={async () => setPassword((await api.vaultGenerate()).password)}
            className="p-1 rounded-full hover:bg-black/10 bg-transparent border-0 cursor-pointer"
            title="Generate strong password"
          >
            <RefreshCw className="w-3.5 h-3.5" />
          </button>
        </div>
        <input value={url} onChange={(e) => setUrl(e.target.value)} placeholder="URL (optional)" className="vk-well px-3 py-2 text-sm border-0 outline-none" />
        <button onClick={() => void addEntry()} className="vk-btn-lime px-4 py-2 text-xs cursor-pointer inline-flex items-center justify-center gap-1">
          <KeyRound className="w-4 h-4" /> Save Login
        </button>
      </div>

      <div className="space-y-2">
        {entries.map((e) => (
          <div key={e.id} className="vk-card p-4 flex flex-wrap items-center justify-between gap-3">
            <div>
              <div className="font-semibold text-sm">{e.title}</div>
              <div className="text-xs" style={{ color: "var(--vk-ink-2)" }}>
                {e.username || "-"} {e.url ? `· ${e.url}` : ""}
              </div>
              <div className="text-xs font-mono mt-1">
                {revealed[e.id] ? e.password : "••••••••••••"}
              </div>
            </div>
            <div className="flex items-center gap-1.5">
              <button
                onClick={() => setSharingEntry(e)}
                className="vk-btn-lime px-3 py-1.5 text-xs cursor-pointer inline-flex items-center gap-1"
                title="Share with a friend via one-time QR code"
              >
                <QrCode className="w-3.5 h-3.5" /> 1-Time QR
              </button>
              <button
                onClick={() => setRevealed((r) => ({ ...r, [e.id]: !r[e.id] }))}
                className="vk-btn-outline p-2 cursor-pointer"
                title="Show / hide"
              >
                {revealed[e.id] ? <EyeOff className="w-4 h-4" /> : <Eye className="w-4 h-4" />}
              </button>
              <button
                onClick={async () => {
                  await navigator.clipboard.writeText(e.password).catch(() => {});
                  setCopiedId(e.id);
                  setTimeout(() => setCopiedId(null), 1800);
                }}
                className="vk-btn-outline px-3 py-1.5 text-xs cursor-pointer inline-flex items-center gap-1"
              >
                {copiedId === e.id ? <Check className="w-3.5 h-3.5 text-emerald-600" /> : <Copy className="w-3.5 h-3.5" />}
                Copy
              </button>
              <button
                onClick={() => void persist(entries.filter((x) => x.id !== e.id))}
                className="p-2 rounded-full hover:bg-red-500/15 bg-transparent border-0 cursor-pointer"
              >
                <Trash2 className="w-4 h-4" style={{ color: "var(--vk-danger)" }} />
              </button>
            </div>
          </div>
        ))}
      </div>

      {/* Share 1-Time QR Modal */}
      {sharingEntry && (
        <div
          onClick={closeShareModal}
          className="fixed inset-0 z-50 bg-black/60 flex items-center justify-center p-4"
        >
          <div
            onClick={(e) => e.stopPropagation()}
            className="vk-card max-w-md w-full p-6 space-y-4"
          >
            <div className="flex items-center justify-between">
              <div>
                <h3 className="font-bold text-base">Share “{sharingEntry.title}”</h3>
                <p className="text-xs" style={{ color: "var(--vk-ink-2)" }}>
                  Encrypted one-time QR code for a friend's Voxban Vault
                </p>
              </div>
              <button onClick={closeShareModal} className="p-1.5 rounded-full hover:bg-black/10 bg-transparent border-0 cursor-pointer">
                <X className="w-4 h-4" />
              </button>
            </div>

            <div className="flex gap-2">
              <button
                onClick={() => setShareMode("lan")}
                className={`flex-1 py-1.5 text-xs rounded-full cursor-pointer border ${
                  shareMode === "lan" ? "vk-btn-lime border-transparent" : "vk-btn-outline"
                }`}
              >
                Same Wi-Fi (Instant Burn)
              </button>
              <button
                onClick={() => setShareMode("direct")}
                className={`flex-1 py-1.5 text-xs rounded-full cursor-pointer border ${
                  shareMode === "direct" ? "vk-btn-lime border-transparent" : "vk-btn-outline"
                }`}
              >
                Any Network (Offline)
              </button>
            </div>

            <div className="flex items-center gap-2 text-xs">
              <span style={{ color: "var(--vk-ink-2)" }}>Expires in:</span>
              {[120, 300].map((sec) => (
                <button
                  key={sec}
                  onClick={() => setShareTtl(sec)}
                  className={`px-3 py-1 rounded-full text-xs cursor-pointer border ${
                    shareTtl === sec ? "vk-btn-lime border-transparent" : "vk-btn-outline"
                  }`}
                >
                  {sec / 60} min
                </button>
              ))}
            </div>

            {shareBurned ? (
              <div className="vk-well p-6 text-center space-y-3">
                {shareClaimed ? (
                  <CheckCircle2 className="w-10 h-10 mx-auto" style={{ color: "var(--vk-low)" }} />
                ) : (
                  <Flame className="w-10 h-10 mx-auto" style={{ color: "var(--vk-danger)" }} />
                )}
                <div className="font-bold text-sm">
                  {shareClaimed ? "Claimed & Burned!" : "One-Time QR Burned"}
                </div>
                <p className="text-xs" style={{ color: "var(--vk-ink-2)" }}>
                  {shareClaimed
                    ? "Your friend received the login and this QR code was automatically destroyed."
                    : "This QR code expired or was burned and can no longer be used."}
                </p>
                <button
                  onClick={() => void generateShareQr(sharingEntry, shareMode, shareTtl)}
                  className="vk-btn-lime px-4 py-2 text-xs cursor-pointer"
                >
                  Generate New 1-Time QR
                </button>
              </div>
            ) : (
              <div className="bg-white rounded-2xl p-5 flex flex-col items-center gap-3">
                {shareData?.qrSvg && (
                  <div
                    className="w-56 h-56 flex items-center justify-center [&>svg]:w-full [&>svg]:h-full"
                    dangerouslySetInnerHTML={{ __html: shareData.qrSvg }}
                  />
                )}
                <div className="px-3 py-1 rounded-full bg-[#EAFF87] text-[#1B201C] text-xs font-semibold">
                  Expires in {Math.floor(shareRemaining / 60)}:{String(shareRemaining % 60).padStart(2, "0")}
                </div>
                <p className="text-[11px] text-center text-gray-600">
                  {shareData?.mode === "lan"
                    ? "AES-256-GCM encrypted. Auto-destroys immediately after the first scan."
                    : "AES-256-GCM encrypted. Works offline across any network and can only be imported once."}
                </p>
              </div>
            )}

            {!shareBurned && (
              <div className="flex gap-2">
                <button
                  onClick={async () => {
                    if (shareData?.qrUrl) await navigator.clipboard.writeText(shareData.qrUrl).catch(() => {});
                  }}
                  className="vk-btn-outline flex-1 py-2 text-xs cursor-pointer"
                >
                  Copy Code
                </button>
                <button
                  onClick={() => {
                    if (shareData?.shareId) void api.vaultShareBurn(shareData.shareId).catch(() => {});
                    setShareBurned(true);
                  }}
                  className="flex-1 py-2 text-xs rounded-full cursor-pointer border-0 font-semibold"
                  style={{ background: "var(--vk-danger-soft)", color: "var(--vk-danger)" }}
                >
                  Burn Now
                </button>
              </div>
            )}
          </div>
        </div>
      )}

      {/* Receive 1-Time Share Modal */}
      {importOpen && (
        <div
          onClick={() => setImportOpen(false)}
          className="fixed inset-0 z-50 bg-black/60 flex items-center justify-center p-4"
        >
          <div onClick={(e) => e.stopPropagation()} className="vk-card max-w-md w-full p-6 space-y-4">
            <div className="flex items-center justify-between">
              <h3 className="font-bold text-base">Receive Shared Password</h3>
              <button onClick={() => setImportOpen(false)} className="p-1.5 rounded-full hover:bg-black/10 bg-transparent border-0 cursor-pointer">
                <X className="w-4 h-4" />
              </button>
            </div>
            <p className="text-xs" style={{ color: "var(--vk-ink-2)" }}>
              Paste a one-time share link (`voxban://pwshare?...`) from your friend's Voxban Android or Desktop app.
            </p>
            <textarea
              rows={3}
              value={importCode}
              onChange={(e) => setImportCode(e.target.value)}
              placeholder="voxban://pwshare?..."
              className="w-full vk-well px-3.5 py-2.5 text-xs font-mono border-0 outline-none resize-none"
            />
            {importErr && <div className="text-xs" style={{ color: "var(--vk-danger)" }}>{importErr}</div>}
            <button
              onClick={() => void importSharedCode()}
              disabled={importBusy || !importCode.trim()}
              className="vk-btn-lime w-full py-2.5 text-xs font-semibold cursor-pointer disabled:opacity-60"
            >
              {importBusy ? "Decrypting…" : "Claim & Save to My Vault"}
            </button>
          </div>
        </div>
      )}

      {/* Import from Google Passwords CSV Preview Modal */}
      {pendingGoogleCsv && (() => {
        const plan = planVaultMerge(entries, pendingGoogleCsv.entries);
        return (
          <div
            onClick={() => setPendingGoogleCsv(null)}
            className="fixed inset-0 z-50 bg-black/60 flex items-center justify-center p-4"
          >
            <div onClick={(e) => e.stopPropagation()} className="vk-card max-w-lg w-full max-h-[88vh] overflow-y-auto p-6 space-y-4 shadow-2xl">
              <div className="flex items-start justify-between gap-2">
                <div>
                  <h3 className="font-bold text-base">Import from Google Passwords</h3>
                  <p className="text-xs mt-0.5" style={{ color: "var(--vk-ink-2)" }}>
                    Your existing {entries.length} Vault login{entries.length === 1 ? "" : "s"} stay completely untouched.
                  </p>
                </div>
                <button onClick={() => setPendingGoogleCsv(null)} className="p-1.5 rounded-full hover:bg-black/10 bg-transparent border-0 cursor-pointer">
                  <X className="w-4 h-4" />
                </button>
              </div>

              <div className="p-4 rounded-2xl space-y-1" style={{ background: "var(--vk-low-soft)" }}>
                <div className="text-sm font-semibold" style={{ color: "var(--vk-low)" }}>
                  {plan.toAdd.length} new password{plan.toAdd.length === 1 ? "" : "s"} ready to import
                </div>
                <div className="text-xs" style={{ color: "var(--vk-ink-2)" }}>
                  {pendingGoogleCsv.entries.length} total found in CSV
                  {plan.duplicateCount > 0 ? ` · ${plan.duplicateCount} already in Vault (skipped)` : ""}
                  {pendingGoogleCsv.skippedEmpty > 0 ? ` · ${pendingGoogleCsv.skippedEmpty} blank ignored` : ""}
                </div>
              </div>

              {plan.toAdd.length > 0 && (
                <div className="space-y-1.5">
                  <div className="text-xs font-semibold">Preview</div>
                  {plan.toAdd.slice(0, 6).map((e) => (
                    <div
                      key={e.id}
                      className="px-3 py-2 rounded-xl flex items-center justify-between gap-2 text-xs"
                      style={{ background: "var(--vk-surface)", border: "1px solid var(--vk-border)" }}
                    >
                      <div className="min-w-0">
                        <div className="font-semibold truncate">{e.title}</div>
                        <div className="truncate" style={{ color: "var(--vk-ink-2)" }}>
                          {e.username || e.url || "No username"}
                        </div>
                      </div>
                      <span className="font-mono shrink-0" style={{ color: "var(--vk-ink-3)" }}>••••••••</span>
                    </div>
                  ))}
                  {plan.toAdd.length > 6 && (
                    <div className="text-xs px-1" style={{ color: "var(--vk-ink-3)" }}>
                      + {plan.toAdd.length - 6} more login{plan.toAdd.length - 6 === 1 ? "" : "s"}
                    </div>
                  )}
                </div>
              )}

              <p className="text-[11px]" style={{ color: "var(--vk-ink-3)" }}>
                Imported logins are encrypted immediately in your local AES-256-GCM vault. Existing logins are never deleted or overwritten.
              </p>

              <div className="flex gap-2">
                <button
                  onClick={() => setPendingGoogleCsv(null)}
                  className="vk-btn-outline flex-1 py-2.5 text-xs cursor-pointer"
                >
                  Cancel
                </button>
                <button
                  onClick={() => void confirmGoogleCsvImport()}
                  disabled={plan.toAdd.length === 0}
                  className="vk-btn-lime flex-1 py-2.5 text-xs font-semibold cursor-pointer border-0 disabled:opacity-50"
                >
                  {plan.toAdd.length === 0
                    ? "All Duplicates"
                    : `Import ${plan.toAdd.length} Login${plan.toAdd.length === 1 ? "" : "s"}`}
                </button>
              </div>
            </div>
          </div>
        );
      })()}

      {/* Export to Google Passwords CSV Confirmation Modal */}
      {googleExportModalOpen && (
        <div
          onClick={() => setGoogleExportModalOpen(false)}
          className="fixed inset-0 z-50 bg-black/60 flex items-center justify-center p-4"
        >
          <div onClick={(e) => e.stopPropagation()} className="vk-card max-w-md w-full p-6 space-y-4 shadow-2xl">
            <div className="flex items-start justify-between gap-2">
              <div>
                <h3 className="font-bold text-base">Export to Google Passwords</h3>
                <p className="text-xs mt-0.5" style={{ color: "var(--vk-ink-2)" }}>
                  {entries.length} login{entries.length === 1 ? "" : "s"} · standard Google Password Manager CSV
                </p>
              </div>
              <button onClick={() => setGoogleExportModalOpen(false)} className="p-1.5 rounded-full hover:bg-black/10 bg-transparent border-0 cursor-pointer">
                <X className="w-4 h-4" />
              </button>
            </div>

            <div className="p-3.5 rounded-2xl text-xs space-y-1" style={{ background: "var(--vk-danger-soft)" }}>
              <div className="font-semibold" style={{ color: "var(--vk-danger)" }}>Security notice</div>
              <p className="m-0 leading-relaxed">
                Google Password Manager requires an unencrypted CSV file (`name,url,username,password,note`). Delete the exported file immediately after importing it into Chrome or passwords.google.com.
              </p>
            </div>

            <div className="p-3.5 rounded-2xl text-xs space-y-1" style={{ background: "var(--vk-surface)", border: "1px solid var(--vk-border)" }}>
              <div className="font-semibold">How to import into Google Passwords</div>
              <div style={{ color: "var(--vk-ink-2)" }}>
                1. Open passwords.google.com or Chrome → Settings → Google Password Manager.<br />
                2. Open Settings → Import passwords.<br />
                3. Choose the downloaded `voxban-google-passwords-*.csv` file.
              </div>
            </div>

            <div className="flex gap-2">
              <button
                onClick={() => setGoogleExportModalOpen(false)}
                className="vk-btn-outline flex-1 py-2.5 text-xs cursor-pointer"
              >
                Cancel
              </button>
              <button
                onClick={confirmGoogleCsvExport}
                className="vk-btn-lime flex-1 py-2.5 text-xs font-semibold cursor-pointer border-0 inline-flex items-center justify-center gap-1.5"
              >
                <Download className="w-3.5 h-3.5" /> Export CSV ({entries.length})
              </button>
            </div>
          </div>
        </div>
      )}
    </div>
  );
}

export function FocusView({ state, onSaveState }: { state: AppState; onSaveState: (n: AppState) => void }) {
  const [minutes, setMinutes] = useState(25);
  const [remainingSec, setRemainingSec] = useState<number | null>(null);
  const [startedAt, setStartedAt] = useState(0);

  useEffect(() => {
    if (remainingSec === null) return;
    if (remainingSec <= 0) {
      onSaveState({
        ...state,
        focusSessions: [
          {
            id: newId("foc"),
            startedAt,
            plannedMin: minutes,
            actualSec: minutes * 60,
            completed: true,
          },
          ...state.focusSessions,
        ],
      });
      setRemainingSec(null);
      return;
    }
    const id = setInterval(() => setRemainingSec((s) => (s !== null ? s - 1 : null)), 1000);
    return () => clearInterval(id);
  }, [remainingSec, minutes, startedAt, state, onSaveState]);

  const progress = remainingSec !== null ? 1 - remainingSec / (minutes * 60) : 0;

  return (
    <div className="max-w-xl mx-auto space-y-6">
      <div className="vk-card p-8 text-center space-y-5">
        <div className="w-12 h-12 mx-auto rounded-full bg-[#EAFF87] text-[#1B201C] flex items-center justify-center">
          <Timer className="w-6 h-6" />
        </div>
        <h2 className="text-2xl font-bold">Focus Mode</h2>
        {remainingSec !== null ? (
          <div className="space-y-5">
            <div className="relative w-52 h-52 mx-auto flex items-center justify-center">
              <svg viewBox="0 0 120 120" className="w-full h-full -rotate-90">
                <circle cx="60" cy="60" r="52" stroke="var(--vk-well)" strokeWidth="8" fill="none" />
                <circle
                  cx="60"
                  cy="60"
                  r="52"
                  stroke="#204B37"
                  strokeWidth="8"
                  strokeLinecap="round"
                  fill="none"
                  strokeDasharray={326.7}
                  strokeDashoffset={326.7 * (1 - progress)}
                />
              </svg>
              <span className="absolute text-4xl font-bold font-mono">{formatDuration(remainingSec)}</span>
            </div>
            <button
              onClick={() => setRemainingSec(null)}
              className="vk-btn-outline px-6 py-2 text-sm cursor-pointer"
            >
              End Session Early
            </button>
          </div>
        ) : (
          <div className="space-y-5">
            <p className="text-sm" style={{ color: "var(--vk-ink-2)" }}>
              Pick a distraction-free deep work timer.
            </p>
            <div className="flex flex-wrap justify-center gap-2">
              {[15, 25, 45, 60, 90].map((m) => (
                <button
                  key={m}
                  onClick={() => setMinutes(m)}
                  className={`px-4 py-2 text-sm rounded-full cursor-pointer border ${
                    minutes === m ? "vk-btn-lime border-transparent" : "vk-btn-outline"
                  }`}
                >
                  {m} min
                </button>
              ))}
            </div>
            <button
              onClick={() => {
                setStartedAt(Date.now());
                setRemainingSec(minutes * 60);
              }}
              className="vk-btn-lime px-8 py-3 text-sm cursor-pointer"
            >
              Start {minutes} min Focus
            </button>
          </div>
        )}
      </div>

      <div className="vk-card p-5 space-y-2">
        <div className="font-semibold text-sm">Recent focus sessions ({state.focusSessions.length})</div>
        {state.focusSessions.slice(0, 6).map((s) => (
          <div key={s.id} className="vk-well px-3.5 py-2 text-xs flex justify-between">
            <span>{new Date(s.startedAt).toLocaleString()}</span>
            <span className="font-semibold">{Math.round(s.actualSec / 60)} min</span>
          </div>
        ))}
      </div>
    </div>
  );
}

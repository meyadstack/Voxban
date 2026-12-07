import { useCallback, useEffect, useRef, useState } from "react";
import {
  Bell,
  CloudDownload,
  Dumbbell,
  ExternalLink,
  FileText,
  Headphones,
  LayoutDashboard,
  LayoutGrid,
  LifeBuoy,
  Lock,
  Mic,
  Pause,
  Play,
  QrCode,
  RefreshCw,
  Settings as SettingsIcon,
  SkipForward,
  Smartphone,
  Timer,
  Wallet,
  X,
} from "lucide-react";
import { api } from "./api";
import { AssistantView } from "./components/AssistantView";
import { BoardView } from "./components/BoardView";
import { CHART_PALETTE, DonutChart, LineAreaChart, ProgressRing } from "./components/Charts";
import { MarkdownChangelog } from "./components/MarkdownChangelog";
import { FocusView, MoneyView, VaultView } from "./components/MoneyVaultFocusViews";
import { NotesView } from "./components/NotesView";
import { PhonePairGate } from "./components/PhonePairGate";
import { SettingsView, SupportView } from "./components/SupportSettingsViews";
import { VoxbanAvatar } from "./components/VoxbanAvatar";
import { type MusicController, WorkoutMusicView } from "./components/WorkoutMusicView";
import type { AppState, PairInfoResponse, ReleaseInfo, UpdateInstallProgress, WorkoutTrack } from "./types";
import { formatBytes, formatMoney, formatSignedMoney, stageColorHex } from "./types";

type Section = "HOME" | "BOARD" | "ASSISTANT" | "WORKOUT" | "NOTES" | "MONEY" | "VAULT" | "FOCUS" | "SUPPORT" | "SETTINGS";

const NAV_ITEMS: Array<{ id: Section; label: string; icon: typeof LayoutDashboard }> = [
  { id: "HOME", label: "Home", icon: LayoutDashboard },
  { id: "BOARD", label: "Tasks", icon: LayoutGrid },
  { id: "ASSISTANT", label: "Voice AI", icon: Mic },
  { id: "WORKOUT", label: "Workout", icon: Dumbbell },
  { id: "NOTES", label: "Notes", icon: FileText },
  { id: "MONEY", label: "Money", icon: Wallet },
  { id: "VAULT", label: "Vault", icon: Lock },
  { id: "FOCUS", label: "Focus", icon: Timer },
  { id: "SUPPORT", label: "Support", icon: LifeBuoy },
  { id: "SETTINGS", label: "Settings", icon: SettingsIcon },
];

export default function App() {
  const [state, setState] = useState<AppState | null>(null);
  const [pairInfo, setPairInfo] = useState<PairInfoResponse | null>(null);
  const [mandatoryUpdate, setMandatoryUpdate] = useState<ReleaseInfo | null>(null);
  const [checkingUpdate, setCheckingUpdate] = useState(false);
  const [updateProg, setUpdateProg] = useState<UpdateInstallProgress | null>(null);
  const [updateErr, setUpdateErr] = useState<string | null>(null);
  const [standaloneBypass, setStandaloneBypass] = useState(false);
  const [pairModalOpen, setPairModalOpen] = useState(false);
  const [section, setSection] = useState<Section>("HOME");
  const isMac = typeof navigator !== "undefined" && /Mac|Darwin/i.test(navigator.platform || navigator.userAgent);

  // Persistent background audio player across all tabs
  const audioRef = useRef<HTMLAudioElement | null>(null);
  const [currentTrack, setCurrentTrack] = useState<WorkoutTrack | null>(null);
  const [queue, setQueue] = useState<WorkoutTrack[]>([]);
  const [queueIdx, setQueueIdx] = useState(-1);
  const [playing, setPlaying] = useState(false);
  const [loadingAudio, setLoadingAudio] = useState(false);
  const [audioError, setAudioError] = useState<string | null>(null);
  const [posSec, setPosSec] = useState(0);
  const [durSec, setDurSec] = useState(0);

  const checkMandatoryUpdate = useCallback(async () => {
    setCheckingUpdate(true);
    try {
      const res = await api.checkUpdates();
      if (res.ok && res.release?.updateAvailable) {
        setMandatoryUpdate(res.release);
      } else if (res.ok && res.release && !res.release.updateAvailable) {
        setMandatoryUpdate(null);
      }
    } catch {
      // Offline: do not permanently lock out without a confirmed newer GitHub release
    } finally {
      setCheckingUpdate(false);
    }
  }, []);

  const loadAll = useCallback(async () => {
    const [st, pair] = await Promise.all([api.getState(), api.pairInfo()]);
    setState(st);
    setPairInfo(pair);
  }, []);

  useEffect(() => {
    void loadAll();
    void checkMandatoryUpdate();
    let lastFocusCheck = Date.now();
    const onFocus = () => {
      if (Date.now() - lastFocusCheck > 60_000) {
        lastFocusCheck = Date.now();
        void checkMandatoryUpdate();
      }
    };
    window.addEventListener("focus", onFocus);
    const ws = api.connectWs((evt) => {
      if (evt.event === "paired" || evt.event === "unlinked" || evt.event === "state_updated") {
        void loadAll();
      }
    });
    return () => {
      window.removeEventListener("focus", onFocus);
      ws.close();
    };
  }, [loadAll, checkMandatoryUpdate]);

  // Apply light/dark theme matching Android ThemeMode
  useEffect(() => {
    const mode = state?.settings.themeMode || "SYSTEM";
    const prefersDark = window.matchMedia("(prefers-color-scheme: dark)").matches;
    const dark = mode === "DARK" || (mode === "SYSTEM" && prefersDark);
    document.documentElement.classList.toggle("dark", dark);
  }, [state?.settings.themeMode]);

  const saveState = useCallback((next: AppState) => {
    setState(next);
    void api.putState(next);
  }, []);

  // Audio playback controls
  const startTrack = useCallback((t: WorkoutTrack, list?: WorkoutTrack[]) => {
    const q = list && list.length > 0 ? list : [t];
    const idx = Math.max(0, q.findIndex((x) => x.videoId === t.videoId));
    setQueue(q);
    setQueueIdx(idx);
    setCurrentTrack(t);
    setLoadingAudio(true);
    setAudioError(null);
    setPosSec(0);
    setDurSec(t.durationSec || 0);

    const audio = audioRef.current;
    if (audio) {
      audio.src = api.streamUrl(t.videoId);
      audio.load();
      audio.play().catch((err) => {
        setLoadingAudio(false);
        setPlaying(false);
        setAudioError(err instanceof Error ? err.message : "Could not start audio playback.");
      });
    }

    // Update browser Media Session controls (Windows media overlay + media keys!)
    if ("mediaSession" in navigator) {
      navigator.mediaSession.metadata = new MediaMetadata({
        title: t.title,
        artist: t.artist || "Workout Music",
        album: "Voxban Workout",
        artwork: t.thumbnailUrl ? [{ src: t.thumbnailUrl }] : [],
      });
    }
  }, []);

  const nextTrack = useCallback(() => {
    if (queue.length === 0) return;
    const nextIdx = (queueIdx + 1) % queue.length;
    startTrack(queue[nextIdx], queue);
  }, [queue, queueIdx, startTrack]);

  const prevTrack = useCallback(() => {
    if (queue.length === 0) return;
    const prevIdx = (queueIdx - 1 + queue.length) % queue.length;
    startTrack(queue[prevIdx], queue);
  }, [queue, queueIdx, startTrack]);

  const musicController: MusicController = {
    current: currentTrack,
    queue,
    playing,
    loading: loadingAudio,
    error: audioError,
    positionSec: posSec,
    durationSec: durSec,
    playTrack: startTrack,
    togglePlay: () => {
      const a = audioRef.current;
      if (!a) return;
      if (a.paused) void a.play();
      else a.pause();
    },
    next: nextTrack,
    prev: prevTrack,
    seek: (sec) => {
      if (audioRef.current) audioRef.current.currentTime = sec;
      setPosSec(sec);
    },
    stop: () => {
      if (audioRef.current) {
        audioRef.current.pause();
        audioRef.current.src = "";
      }
      setCurrentTrack(null);
      setPlaying(false);
    },
  };

  if (!state || !pairInfo) {
    return (
      <div className="min-h-screen flex items-center justify-center" style={{ background: "var(--vk-bg)" }}>
        <div className="flex flex-col items-center gap-3">
          <VoxbanAvatar size={56} mood="thinking" />
          <p className="text-sm" style={{ color: "var(--vk-ink-2)" }}>Starting Voxban Rust Engine…</p>
        </div>
      </div>
    );
  }

  // Poll Rust in-app updater progress while downloading / installing
  useEffect(() => {
    if (!updateProg || (updateProg.phase !== "downloading" && updateProg.phase !== "installing")) return;
    const id = setInterval(() => {
      void api
        .updateProgress()
        .then((p) => {
          setUpdateProg(p);
          if (p.phase === "error" && p.error) setUpdateErr(p.error);
        })
        .catch(() => {});
    }, 250);
    return () => clearInterval(id);
  }, [updateProg?.phase]);

  const startInAppUpdate = useCallback(async () => {
    setUpdateErr(null);
    try {
      const res = await api.installUpdate();
      if (res.ok && res.progress) {
        setUpdateProg(res.progress);
      } else {
        setUpdateErr(res.error || "Could not start in-app update.");
      }
    } catch (e) {
      setUpdateErr(e instanceof Error ? e.message : String(e));
    }
  }, []);

  // Mandatory Update Gate: block usage when a newer GitHub Release is available
  if (mandatoryUpdate) {
    const busyUpdating =
      updateProg?.phase === "downloading" ||
      updateProg?.phase === "installing" ||
      updateProg?.phase === "restarting";
    const pct =
      updateProg && updateProg.totalBytes > 0
        ? Math.min(100, Math.round((updateProg.downloadedBytes / updateProg.totalBytes) * 100))
        : 0;
    return (
      <div className="min-h-screen flex items-center justify-center p-6" style={{ background: "var(--vk-bg)" }}>
        <div className="max-w-lg w-full vk-card p-7 space-y-5 shadow-xl">
          <div className="flex items-center gap-3.5">
            <div className="w-12 h-12 rounded-full bg-[#EAFF87] text-[#1B201C] flex items-center justify-center shrink-0">
              <CloudDownload className="w-6 h-6" />
            </div>
            <div>
              <h1 className="text-xl font-bold tracking-tight">Update Required</h1>
              <p className="text-xs font-mono" style={{ color: "var(--vk-ink-2)" }}>
                v{mandatoryUpdate.currentVersion} → {mandatoryUpdate.latestTag}
              </p>
            </div>
          </div>
          <p className="text-xs leading-relaxed" style={{ color: "var(--vk-ink-2)" }}>
            A newer version of Voxban Desktop is required before continuing. Updating in-app downloads the latest
            version automatically and keeps all your saved boards, notes, reminders, music, and encrypted vault intact.
          </p>
          {mandatoryUpdate.notes && (
            <div
              className="p-4 rounded-2xl max-h-72 overflow-y-auto"
              style={{ background: "var(--vk-surface)", border: "1px solid var(--vk-border)" }}
            >
              <MarkdownChangelog markdown={mandatoryUpdate.notes} />
            </div>
          )}

          {updateProg && updateProg.phase !== "idle" && (
            <div className="vk-well p-3.5 rounded-2xl space-y-2 text-xs">
              <div className="flex items-center justify-between gap-2">
                <span className="font-medium">{updateProg.message}</span>
                {updateProg.phase === "downloading" && updateProg.totalBytes > 0 && (
                  <span className="font-mono text-[11px]" style={{ color: "var(--vk-ink-2)" }}>
                    {formatBytes(updateProg.downloadedBytes)} / {formatBytes(updateProg.totalBytes)} ({pct}%)
                  </span>
                )}
              </div>
              {(updateProg.phase === "downloading" || updateProg.phase === "installing") && (
                <div className="w-full h-2 rounded-full overflow-hidden" style={{ background: "var(--vk-border)" }}>
                  <div
                    className="h-full rounded-full transition-all"
                    style={{
                      width: updateProg.phase === "installing" ? "100%" : `${Math.max(6, pct)}%`,
                      background: "#1B201C",
                    }}
                  />
                </div>
              )}
            </div>
          )}

          {updateErr && (
            <div className="text-xs px-3 py-2 rounded-xl" style={{ color: "var(--vk-danger)", background: "rgba(239,68,68,0.08)" }}>
              {updateErr}
            </div>
          )}

          <div className="flex flex-wrap gap-2.5 pt-1">
            <button
              onClick={() => void startInAppUpdate()}
              disabled={busyUpdating}
              className="vk-btn-lime flex-1 py-3 px-4 text-sm font-semibold cursor-pointer inline-flex items-center justify-center gap-2 disabled:opacity-60"
            >
              <CloudDownload className="w-4 h-4" />
              {updateProg?.phase === "downloading"
                ? `Downloading… ${pct}%`
                : updateProg?.phase === "installing"
                ? "Installing update…"
                : updateProg?.phase === "restarting"
                ? "Restarting Voxban…"
                : `Update Now (${isMac ? "macOS" : "Windows"})`}
            </button>
            <button
              onClick={() => void api.openExternalUrl(mandatoryUpdate.htmlUrl)}
              className="vk-btn-outline py-3 px-4 text-xs cursor-pointer inline-flex items-center justify-center gap-1.5"
            >
              <ExternalLink className="w-3.5 h-3.5" /> GitHub
            </button>
          </div>
          <button
            onClick={() => void checkMandatoryUpdate()}
            disabled={checkingUpdate || busyUpdating}
            className="w-full vk-btn-outline py-2 text-xs cursor-pointer inline-flex items-center justify-center gap-1.5 disabled:opacity-60"
          >
            <RefreshCw className={`w-3.5 h-3.5 ${checkingUpdate ? "animate-spin" : ""}`} />
            {checkingUpdate ? "Checking version…" : "Re-check version"}
          </button>
        </div>
      </div>
    );
  }

  // Phone QR Scan Gate on first launch until user scans with their Voxban Android app (or continues standalone)
  if (!pairInfo.paired && !standaloneBypass) {
    return (
      <PhonePairGate
        pairInfo={pairInfo}
        onRefreshQr={async () => {
          await api.pairRefresh();
          await loadAll();
        }}
        onUnlink={async () => {
          await api.pairUnlink();
          await loadAll();
        }}
        onContinueStandalone={() => setStandaloneBypass(true)}
      />
    );
  }

  const activeBoard =
    state.workspace.boards.find((b) => b.id === state.workspace.activeBoardId) ??
    state.workspace.boards[0];
  const allCards = activeBoard.stages.flatMap((s) => s.cards);
  const doneCards = activeBoard.stages[activeBoard.stages.length - 1]?.cards.length ?? 0;
  const openCards = allCards.length - doneCards;
  const openReminders = state.calendarReminders.filter((r) => !r.done);

  // Dashboard Money & Workout summaries
  const sym = state.settings.currency || "$";
  const nowDate = new Date();
  const curYear = nowDate.getFullYear();
  const curMonth = nowDate.getMonth();
  const curMonthLabel = nowDate.toLocaleDateString(undefined, { month: "long", year: "numeric" });
  const monthTx = state.transactions.filter((t) => {
    const d = new Date(t.at);
    return d.getFullYear() === curYear && d.getMonth() === curMonth;
  });
  const monthIncome = monthTx.filter((t) => t.type === "INCOME").reduce((s, t) => s + t.amount, 0);
  const monthSpent = monthTx.filter((t) => t.type === "EXPENSE").reduce((s, t) => s + t.amount, 0);
  const remainingBalance = monthIncome - monthSpent;
  const remainingPct = monthIncome > 0 ? Math.round((remainingBalance / monthIncome) * 100) : null;

  const catTotals = Object.entries(
    monthTx
      .filter((t) => t.type === "EXPENSE")
      .reduce<Record<string, number>>((acc, t) => {
        acc[t.category] = (acc[t.category] || 0) + t.amount;
        return acc;
      }, {}),
  )
    .sort((a, b) => b[1] - a[1])
    .slice(0, 5);

  const last7Days = Array.from({ length: 7 }, (_, i) => {
    const d = new Date(curYear, curMonth, nowDate.getDate() - (6 - i));
    return d;
  });
  const sameDay = (ms: number, target: Date) => {
    const d = new Date(ms);
    return (
      d.getFullYear() === target.getFullYear() &&
      d.getMonth() === target.getMonth() &&
      d.getDate() === target.getDate()
    );
  };
  const dayLabels = last7Days.map((d) => d.toLocaleDateString(undefined, { weekday: "narrow" }));
  const spentLast7 = last7Days.map((d) =>
    state.transactions
      .filter((t) => t.type === "EXPENSE" && sameDay(t.at, d))
      .reduce((s, t) => s + t.amount, 0),
  );
  const activeMinLast7 = last7Days.map((d) =>
    state.workouts
      .filter((w) => sameDay(w.startedAt, d))
      .reduce((s, w) => s + w.durationSec, 0) / 60,
  );
  const todayMin = activeMinLast7[activeMinLast7.length - 1] ?? 0;
  const workoutGoal = state.workoutTypes[0]?.goalMin || 30;
  const weekStartMs = last7Days[0].getTime();
  const weekKm =
    state.workouts.filter((w) => w.startedAt >= weekStartMs).reduce((s, w) => s + w.distanceM, 0) / 1000;
  const weekKcal = state.workouts
    .filter((w) => w.startedAt >= weekStartMs)
    .reduce((s, w) => s + w.calories, 0);

  return (
    <div className="min-h-screen flex" style={{ background: "var(--vk-bg)" }}>
      {/* Persistent audio element */}
      <audio
        ref={audioRef}
        onPlaying={() => {
          setPlaying(true);
          setLoadingAudio(false);
          setAudioError(null);
        }}
        onPause={() => setPlaying(false)}
        onWaiting={() => setLoadingAudio(true)}
        onCanPlay={() => setLoadingAudio(false)}
        onError={() => {
          setLoadingAudio(false);
          setPlaying(false);
          setAudioError("Could not play this audio stream. Try downloading the track or picking another song.");
        }}
        onTimeUpdate={(e) => {
          const a = e.currentTarget;
          setPosSec(a.currentTime);
          if (Number.isFinite(a.duration) && a.duration > 0) setDurSec(a.duration);
        }}
        onEnded={nextTrack}
      />

      {/* Left Navigation Rail (aligned with Android wide/tablet rail) */}
      <aside
        className="w-20 sm:w-56 shrink-0 flex flex-col justify-between p-3 sticky top-0 h-screen overflow-y-auto"
        style={{ background: "var(--vk-surface)", borderRight: "1px solid var(--vk-border)" }}
      >
        <div className="space-y-2">
          <div className="flex items-center gap-2.5 px-2 py-2">
            <VoxbanAvatar size={36} onClick={() => setSection("ASSISTANT")} />
            <div className="hidden sm:block min-w-0">
              <div className="font-bold text-base leading-tight">Voxban</div>
              <div className="text-[10px] truncate" style={{ color: "var(--vk-ink-3)" }}>
                {isMac ? "macOS · Rust" : "Windows · Rust"}
              </div>
            </div>
          </div>

          <nav className="space-y-1 pt-2">
            {NAV_ITEMS.map(({ id, label, icon: Icon }) => {
              const active = section === id;
              return (
                <button
                  key={id}
                  onClick={() => setSection(id)}
                  className={`w-full flex items-center justify-center sm:justify-start gap-3 px-3 py-2.5 rounded-2xl text-sm font-medium cursor-pointer border-0 transition-colors ${
                    active ? "bg-[#EAFF87] text-[#1B201C] font-semibold" : "bg-transparent hover:bg-black/5"
                  }`}
                  style={active ? undefined : { color: "var(--vk-ink-2)" }}
                >
                  <Icon className="w-4 h-4 shrink-0" />
                  <span className="hidden sm:inline truncate">{label}</span>
                </button>
              );
            })}
          </nav>
        </div>

        {/* Phone link status pill */}
        <button
          onClick={() => setPairModalOpen(true)}
          className="mt-4 w-full p-2.5 rounded-2xl flex items-center justify-center sm:justify-start gap-2.5 text-left cursor-pointer"
          style={{
            background: pairInfo.paired ? "var(--vk-low-soft)" : "var(--vk-well)",
            border: "1px solid var(--vk-border)",
          }}
        >
          {pairInfo.paired ? (
            <Smartphone className="w-4 h-4 shrink-0" style={{ color: "var(--vk-low)" }} />
          ) : (
            <QrCode className="w-4 h-4 shrink-0" />
          )}
          <div className="hidden sm:block min-w-0">
            <div className="text-xs font-semibold truncate">
              {pairInfo.pairedPhone ? pairInfo.pairedPhone.deviceName : "Link Phone (QR)"}
            </div>
            <div className="text-[10px] truncate" style={{ color: "var(--vk-ink-2)" }}>
              {pairInfo.paired ? "Synced over Wi-Fi" : "Scan with Android APK"}
            </div>
          </div>
        </button>
      </aside>

      {/* Main Content Area */}
      <div className="flex-1 min-w-0 flex flex-col">
        <main className="flex-1 p-5 sm:p-8 max-w-6xl w-full mx-auto">
          {section === "HOME" && (
            <div className="space-y-6">
              <div className="flex flex-wrap items-center justify-between gap-3">
                <div>
                  <h1 className="text-2xl sm:text-3xl font-bold tracking-tight">
                    Good day{state.settings.userName ? `, ${state.settings.userName}` : ""}
                  </h1>
                  <p className="text-xs mt-0.5" style={{ color: "var(--vk-ink-2)" }}>
                    {new Date().toLocaleDateString(undefined, { weekday: "long", day: "numeric", month: "long" })}
                  </p>
                </div>
                <div className="flex flex-wrap gap-2">
                  <button onClick={() => setSection("ASSISTANT")} className="vk-btn-lime px-4 py-2 text-xs cursor-pointer">
                    🎙️ Talk to AI
                  </button>
                  <button onClick={() => setSection("WORKOUT")} className="vk-btn-outline px-4 py-2 text-xs cursor-pointer">
                    🎵 Workout Music
                  </button>
                  <button onClick={() => setPairModalOpen(true)} className="vk-btn-outline px-4 py-2 text-xs cursor-pointer">
                    📱 Link Phone
                  </button>
                </div>
              </div>

              {/* KPI tiles */}
              <div className="grid grid-cols-2 lg:grid-cols-4 gap-4">
                <button onClick={() => setSection("BOARD")} className="vk-card p-5 text-left cursor-pointer">
                  <div className="text-3xl font-bold">{openCards}</div>
                  <div className="text-xs mt-1" style={{ color: "var(--vk-ink-2)" }}>Open tasks</div>
                </button>
                <button
                  onClick={() => setSection("BOARD")}
                  className="rounded-3xl p-5 text-left cursor-pointer border-0"
                  style={{ background: "#EAFF87", color: "#1B201C" }}
                >
                  <div className="text-3xl font-bold">{openReminders.length}</div>
                  <div className="text-xs mt-1 opacity-75">Calendar reminders</div>
                </button>
                <button onClick={() => setSection("NOTES")} className="vk-card p-5 text-left cursor-pointer">
                  <div className="text-3xl font-bold">{state.notes.length}</div>
                  <div className="text-xs mt-1" style={{ color: "var(--vk-ink-2)" }}>Notes</div>
                </button>
                <button onClick={() => setSection("WORKOUT")} className="vk-card p-5 text-left cursor-pointer">
                  <div className="text-3xl font-bold">{state.downloadedWorkoutTracks.length}</div>
                  <div className="text-xs mt-1" style={{ color: "var(--vk-ink-2)" }}>Offline songs</div>
                </button>
              </div>

              {/* Money (with Remaining Balance) & Workout (with Active Minutes Graph) */}
              <div className="grid grid-cols-1 lg:grid-cols-2 gap-5">
                <div className="vk-card p-5 space-y-4">
                  <div className="flex items-center justify-between">
                    <div>
                      <h3 className="font-semibold">Money</h3>
                      <p className="text-xs" style={{ color: "var(--vk-ink-2)" }}>{curMonthLabel}</p>
                    </div>
                    <button onClick={() => setSection("MONEY")} className="text-xs underline bg-transparent border-0 cursor-pointer" style={{ color: "var(--vk-accent)" }}>
                      Open money →
                    </button>
                  </div>

                  {/* Prominent Remaining Balance Banner */}
                  <div
                    className="rounded-2xl px-4 py-3.5 flex items-center justify-between gap-3"
                    style={{
                      background: remainingBalance < 0 ? "var(--vk-danger-soft)" : "#EAFF87",
                      color: remainingBalance < 0 ? "var(--vk-danger)" : "#1B201C",
                    }}
                  >
                    <div className="min-w-0">
                      <div className="text-[11px] font-medium opacity-75">Remaining balance</div>
                      <div className="text-2xl font-bold tracking-tight truncate">
                        {formatSignedMoney(remainingBalance, sym)}
                      </div>
                    </div>
                    <span
                      className="px-2.5 py-1 rounded-full text-[11px] font-semibold shrink-0"
                      style={{
                        background: remainingBalance < 0 ? "rgba(196,54,44,0.14)" : "rgba(27,32,28,0.1)",
                      }}
                    >
                      {remainingPct !== null
                        ? remainingBalance >= 0
                          ? `${remainingPct}% left`
                          : "Over budget"
                        : monthSpent > 0
                        ? "No income logged"
                        : "Ready"}
                    </span>
                  </div>

                  <div className="grid grid-cols-2 gap-2.5">
                    <div className="vk-well p-3">
                      <div className="text-[11px] flex items-center gap-1.5" style={{ color: "var(--vk-ink-2)" }}>
                        <span className="w-2 h-2 rounded-full" style={{ background: "var(--vk-low)" }} /> Income
                      </div>
                      <div className="text-base font-semibold mt-0.5">{formatMoney(monthIncome, sym)}</div>
                    </div>
                    <div className="vk-well p-3">
                      <div className="text-[11px] flex items-center gap-1.5" style={{ color: "var(--vk-ink-2)" }}>
                        <span className="w-2 h-2 rounded-full" style={{ background: "var(--vk-danger)" }} /> Spent
                      </div>
                      <div className="text-base font-semibold mt-0.5">{formatMoney(monthSpent, sym)}</div>
                    </div>
                  </div>

                  {catTotals.length > 0 && (
                    <div className="flex items-center gap-4 pt-1">
                      <DonutChart values={catTotals.map(([, v]) => v)} size={90} strokeWidth={11}>
                        <span className="text-xs font-bold">
                          {monthIncome > 0 ? `${Math.round((monthSpent / monthIncome) * 100)}%` : "-"}
                        </span>
                      </DonutChart>
                      <div className="flex-1 min-w-0 space-y-1 text-xs">
                        {catTotals.map(([cat, val], idx) => (
                          <div key={cat} className="flex items-center justify-between gap-2">
                            <span className="flex items-center gap-2 truncate" style={{ color: "var(--vk-ink-2)" }}>
                              <span className="w-2 h-2 rounded-full shrink-0" style={{ background: CHART_PALETTE[idx % CHART_PALETTE.length] }} />
                              <span className="truncate">{cat}</span>
                            </span>
                            <span className="font-semibold shrink-0">{formatMoney(val, sym)}</span>
                          </div>
                        ))}
                      </div>
                    </div>
                  )}

                  <div>
                    <div className="text-[11px] mb-1.5" style={{ color: "var(--vk-ink-3)" }}>Spending, last 7 days</div>
                    <LineAreaChart
                      values={spentLast7}
                      labels={dayLabels}
                      color="var(--vk-danger)"
                      height={92}
                      compact
                      interactive={false}
                    />
                  </div>
                </div>

                <div className="vk-card p-5 space-y-4">
                  <div className="flex items-center justify-between">
                    <div>
                      <h3 className="font-semibold">Workout</h3>
                      <p className="text-xs" style={{ color: "var(--vk-ink-2)" }}>
                        {Math.round(activeMinLast7.reduce((a, b) => a + b, 0))} min · {weekKm.toFixed(1)} km · {Math.round(weekKcal)} kcal this week
                      </p>
                    </div>
                    <button onClick={() => setSection("WORKOUT")} className="text-xs underline bg-transparent border-0 cursor-pointer" style={{ color: "var(--vk-accent)" }}>
                      Open workout →
                    </button>
                  </div>

                  <div className="flex items-center gap-4 pt-1">
                    <ProgressRing progress={todayMin / workoutGoal} size={96} strokeWidth={10} color="#5AD28A">
                      <span className="text-lg font-bold">{Math.round(todayMin)}</span>
                      <span className="text-[10px]" style={{ color: "var(--vk-ink-3)" }}>of {workoutGoal} min</span>
                    </ProgressRing>
                    <div className="flex-1 min-w-0">
                      <div className="text-[11px] mb-1" style={{ color: "var(--vk-ink-3)" }}>Active minutes (last 7 days)</div>
                      <LineAreaChart
                        values={activeMinLast7}
                        labels={dayLabels}
                        color="#5AD28A"
                        height={102}
                        goalLine={workoutGoal}
                        compact
                        interactive={false}
                      />
                    </div>
                  </div>
                </div>
              </div>

              {/* Cards row */}
              <div className="grid grid-cols-1 lg:grid-cols-2 gap-5">
                <div className="vk-card p-5 space-y-3">
                  <div className="flex items-center justify-between">
                    <h3 className="font-semibold">Tasks - {activeBoard.title}</h3>
                    <button onClick={() => setSection("BOARD")} className="text-xs underline bg-transparent border-0 cursor-pointer" style={{ color: "var(--vk-accent)" }}>
                      Open board →
                    </button>
                  </div>
                  <div className="grid grid-cols-2 gap-2 text-xs">
                    {activeBoard.stages.map((s) => (
                      <div key={s.id} className="vk-well p-3 flex items-center justify-between">
                        <span className="flex items-center gap-2">
                          <span className="w-2.5 h-2.5 rounded-full" style={{ background: stageColorHex(s.color) }} />
                          {s.title}
                        </span>
                        <span className="font-bold">{s.cards.length}</span>
                      </div>
                    ))}
                  </div>
                </div>

                <div className="vk-card p-5 space-y-3">
                  <div className="flex items-center justify-between">
                    <h3 className="font-semibold flex items-center gap-2">
                      <Bell className="w-4 h-4" /> Calendar Reminders
                    </h3>
                    <button onClick={() => setSection("BOARD")} className="text-xs underline bg-transparent border-0 cursor-pointer" style={{ color: "var(--vk-accent)" }}>
                      Open calendar →
                    </button>
                  </div>
                  {openReminders.length === 0 ? (
                    <p className="text-xs py-4" style={{ color: "var(--vk-ink-3)" }}>
                      No upcoming calendar reminders.
                    </p>
                  ) : (
                    openReminders.slice(0, 4).map((r) => (
                      <div key={r.id} className="vk-well px-3.5 py-2.5 flex items-center justify-between text-xs">
                        <span className="font-medium">{r.title}</span>
                        <span style={{ color: "var(--vk-ink-2)" }}>
                          {new Date(r.at).toLocaleDateString(undefined, { month: "short", day: "numeric" })}
                        </span>
                      </div>
                    ))
                  )}
                </div>
              </div>
            </div>
          )}

          {section === "BOARD" && (
            <BoardView
              state={state}
              onSaveState={saveState}
              onRunCommand={async (prompt) => {
                const res = await api.chat(prompt);
                setState(res.state);
              }}
            />
          )}

          {section === "ASSISTANT" && <AssistantView state={state} onReplaceState={setState} />}

          {section === "WORKOUT" && (
            <WorkoutMusicView
              state={state}
              onSaveState={saveState}
              music={musicController}
              onReloadState={loadAll}
            />
          )}

          {section === "NOTES" && <NotesView state={state} onSaveState={saveState} />}

          {section === "MONEY" && <MoneyView state={state} onSaveState={saveState} />}

          {section === "VAULT" && <VaultView />}

          {section === "FOCUS" && <FocusView state={state} onSaveState={saveState} />}

          {section === "SUPPORT" && (
            <SupportView state={state} onSaveState={saveState} onReloadState={loadAll} />
          )}

          {section === "SETTINGS" && (
            <SettingsView
              state={state}
              onSaveState={saveState}
              pairInfo={pairInfo}
              onOpenPair={() => setPairModalOpen(true)}
            />
          )}
        </main>

        {/* Global Mini Music Bar when playing on other tabs */}
        {currentTrack && section !== "WORKOUT" && (
          <div className="sticky bottom-3 px-4 max-w-2xl w-full mx-auto z-30">
            <div className="vk-card p-2.5 px-4 shadow-lg flex items-center gap-3">
              <Headphones className="w-4 h-4 shrink-0" style={{ color: "var(--vk-accent)" }} />
              <button
                onClick={() => setSection("WORKOUT")}
                className="flex-1 min-w-0 text-left bg-transparent border-0 cursor-pointer p-0"
              >
                <div className="text-xs font-semibold truncate">{currentTrack.title}</div>
                <div className="text-[11px] truncate" style={{ color: "var(--vk-ink-2)" }}>
                  {currentTrack.artist || "Workout Music"}
                </div>
              </button>
              <button
                onClick={musicController.togglePlay}
                className="w-8 h-8 rounded-full bg-[#EAFF87] text-[#1B201C] flex items-center justify-center border-0 cursor-pointer"
              >
                {playing ? <Pause className="w-4 h-4" /> : <Play className="w-4 h-4" />}
              </button>
              <button onClick={nextTrack} className="p-1.5 rounded-full hover:bg-black/10 bg-transparent border-0 cursor-pointer">
                <SkipForward className="w-4 h-4" />
              </button>
              <button onClick={musicController.stop} className="p-1.5 rounded-full hover:bg-black/10 bg-transparent border-0 cursor-pointer">
                <X className="w-4 h-4" />
              </button>
            </div>
          </div>
        )}
      </div>

      {/* Modal QR Pairing overlay */}
      {pairModalOpen && (
        <PhonePairGate
          pairInfo={pairInfo}
          isModal
          onClose={() => setPairModalOpen(false)}
          onRefreshQr={async () => {
            await api.pairRefresh();
            await loadAll();
          }}
          onUnlink={async () => {
            await api.pairUnlink();
            await loadAll();
          }}
          onContinueStandalone={() => setPairModalOpen(false)}
        />
      )}
    </div>
  );
}

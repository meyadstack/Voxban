import { useEffect, useMemo, useState } from "react";
import {
  CheckCircle2,
  ChevronRight,
  Download,
  FolderOpen,
  Heart,
  Loader2,
  Music,
  Pause,
  Play,
  Search,
  SkipBack,
  SkipForward,
  Square,
  Trash2,
  X,
} from "lucide-react";
import { api } from "../api";
import type { AppState, WorkoutSession, WorkoutTrack } from "../types";
import { formatBytes, formatDuration, newId } from "../types";
import { LineAreaChart, ProgressRing } from "./Charts";

const VIBES = [
  { emoji: "🔥", label: "HIIT Energy", q: "high energy hiit workout music mix" },
  { emoji: "🏃", label: "Running", q: "running tempo upbeat workout songs" },
  { emoji: "🏋️", label: "Gym Pump", q: "gym motivation bass workout music" },
  { emoji: "🚴", label: "Cycling", q: "cycling cardio electronic workout music" },
  { emoji: "🧘", label: "Yoga & Flow", q: "calm yoga stretching ambient music" },
];

export interface MusicController {
  current: WorkoutTrack | null;
  queue: WorkoutTrack[];
  playing: boolean;
  loading: boolean;
  error: string | null;
  positionSec: number;
  durationSec: number;
  playTrack: (t: WorkoutTrack, list?: WorkoutTrack[]) => void;
  togglePlay: () => void;
  next: () => void;
  prev: () => void;
  seek: (sec: number) => void;
  stop: () => void;
}

interface Props {
  state: AppState;
  onSaveState: (next: AppState) => void;
  music: MusicController;
  onReloadState: () => Promise<void>;
}

export function WorkoutMusicView({ state, onSaveState, music, onReloadState }: Props) {
  // Workout live timer & history inspection
  const [activeTypeId, setActiveTypeId] = useState<string | null>(null);
  const [elapsedSec, setElapsedSec] = useState(0);
  const [timerPaused, setTimerPaused] = useState(false);
  const [selectedSession, setSelectedSession] = useState<WorkoutSession | null>(null);

  // Music browser
  const [tab, setTab] = useState<"SEARCH" | "DOWNLOADS" | "SAVED">("SEARCH");
  const [query, setQuery] = useState("");
  const [results, setResults] = useState<WorkoutTrack[]>([]);
  const [searching, setSearching] = useState(false);
  const [downloadingIds, setDownloadingIds] = useState<Record<string, boolean>>({});
  const [notice, setNotice] = useState<string | null>(null);

  useEffect(() => {
    if (!activeTypeId || timerPaused) return;
    const id = setInterval(() => setElapsedSec((s) => s + 1), 1000);
    return () => clearInterval(id);
  }, [activeTypeId, timerPaused]);

  const activeType = state.workoutTypes.find((w) => w.id === activeTypeId);

  const finishWorkout = () => {
    if (!activeType) return;
    const kcal = Math.round(((activeType.met * state.settings.weightKg * elapsedSec) / 3600) * 10) / 10;
    onSaveState({
      ...state,
      workouts: [
        {
          id: newId("wo"),
          typeId: activeType.id,
          name: activeType.name,
          emoji: activeType.emoji,
          startedAt: Date.now() - elapsedSec * 1000,
          durationSec: elapsedSec,
          distanceM: 0,
          steps: 0,
          calories: kcal,
        },
        ...state.workouts,
      ],
    });
    setActiveTypeId(null);
    setElapsedSec(0);
    setTimerPaused(false);
  };

  const runSearch = async (q: string) => {
    const clean = q.trim();
    if (!clean) return;
    setQuery(clean);
    setTab("SEARCH");
    setSearching(true);
    setNotice(null);
    try {
      const res = await api.searchMusic(clean);
      setResults(res.tracks || []);
      if (!res.tracks?.length) setNotice(`No songs found for “${clean}”.`);
    } catch (e) {
      setNotice(`Search failed: ${String(e)}`);
    } finally {
      setSearching(false);
    }
  };

  const downloadTrack = async (track: WorkoutTrack) => {
    if (downloadingIds[track.videoId]) return;
    setDownloadingIds((m) => ({ ...m, [track.videoId]: true }));
    setNotice(`Downloading “${track.title}” to your PC Music/Voxban folder…`);
    try {
      const res = await api.downloadMusic(track);
      if (res.ok && res.downloaded) {
        await onReloadState();
        setNotice(
          `Downloaded “${track.title}” (${formatBytes(res.downloaded.sizeBytes)}) into ${res.folder || "Music/Voxban"}`,
        );
      } else {
        setNotice(`Download failed: ${res.error || "Unknown error"}`);
      }
    } catch (e) {
      setNotice(`Download failed: ${String(e)}`);
    } finally {
      setDownloadingIds((m) => {
        const copy = { ...m };
        delete copy[track.videoId];
        return copy;
      });
    }
  };

  const toggleFav = (track: WorkoutTrack) => {
    const exists = state.savedWorkoutTracks.some((t) => t.videoId === track.videoId);
    const next = exists
      ? state.savedWorkoutTracks.filter((t) => t.videoId !== track.videoId)
      : [track, ...state.savedWorkoutTracks];
    onSaveState({ ...state, savedWorkoutTracks: next });
  };

  const downloadedIds = new Set(state.downloadedWorkoutTracks.map((d) => d.track.videoId));

  // Last 7 days active minutes graph data
  const activeWeek = useMemo(() => {
    const now = new Date();
    const days = Array.from({ length: 7 }, (_, i) => new Date(now.getFullYear(), now.getMonth(), now.getDate() - (6 - i)));
    const minutes = days.map((day) => {
      const totalSec = state.workouts
        .filter((w) => {
          const d = new Date(w.startedAt);
          return (
            d.getFullYear() === day.getFullYear() &&
            d.getMonth() === day.getMonth() &&
            d.getDate() === day.getDate()
          );
        })
        .reduce((s, w) => s + w.durationSec, 0);
      return totalSec / 60;
    });
    const labels = days.map((d) => d.toLocaleDateString(undefined, { weekday: "short" }));
    const totalMin = minutes.reduce((a, b) => a + b, 0);
    return { minutes, labels, totalMin, avgMin: totalMin / 7 };
  }, [state.workouts]);

  const dailyGoal = state.workoutTypes[0]?.goalMin || 30;

  const selectedDetails = useMemo(() => {
    if (!selectedSession) return null;
    const s = selectedSession;
    const matchedType =
      state.workoutTypes.find((t) => t.id === s.typeId) ??
      state.workoutTypes.find((t) => t.name.toLowerCase() === s.name.toLowerCase());
    const durSec = Math.max(0, s.durationSec);
    const durMin = durSec / 60;
    const endedAt = s.startedAt + durSec * 1000;
    const goalMin = Math.max(1, matchedType?.goalMin ?? 30);
    const goalProgress = durMin / goalMin;
    const goalReached = durMin >= goalMin;
    const distanceKm = s.distanceM / 1000;
    const hasDistance = s.distanceM > 10 && durSec > 0;
    const avgSpeedKmh = hasDistance ? distanceKm / (durSec / 3600) : null;
    const avgPace = hasDistance && distanceKm > 0.01 ? durMin / distanceKm : null;
    const formattedPace =
      avgPace && avgPace > 0 && avgPace < 120
        ? `${Math.floor(avgPace)}:${String(Math.floor((avgPace % 1) * 60)).padStart(2, "0")} /km`
        : null;
    const caloriesPerMin = durMin > 0 ? s.calories / durMin : 0;
    const stepsPerMin = s.steps > 0 && durMin > 0 ? s.steps / durMin : null;
    const avgStrideM = s.steps > 0 && s.distanceM > 10 ? s.distanceM / s.steps : null;
    const met = matchedType?.met ?? 5.0;
    const intensityLabel = met < 4 ? "Light" : met < 7 ? "Moderate" : "Hard";

    const sameType = state.workouts
      .filter((w) => w.typeId === s.typeId || w.name.toLowerCase() === s.name.toLowerCase())
      .sort((a, b) => a.startedAt - b.startedAt);
    const sameTypeCount = Math.max(1, sameType.length);
    const sameTypeOrdinal = Math.max(1, sameType.findIndex((w) => w.id === s.id) + 1);
    const avgDurSec =
      sameType.length > 0
        ? Math.round(sameType.reduce((acc, w) => acc + w.durationSec, 0) / sameType.length)
        : durSec;
    const diffVsAvgSec = durSec - avgDurSec;
    const maxDur = Math.max(...sameType.map((w) => w.durationSec), durSec);
    const maxDist = Math.max(...sameType.map((w) => w.distanceM), s.distanceM);
    const maxCal = Math.max(...sameType.map((w) => w.calories), s.calories);

    return {
      matchedType,
      endedAt,
      goalMin,
      goalProgress,
      goalReached,
      distanceKm,
      avgSpeedKmh,
      formattedPace,
      caloriesPerMin,
      stepsPerMin,
      avgStrideM,
      met,
      intensityLabel,
      sameTypeCount,
      sameTypeOrdinal,
      avgDurSec,
      diffVsAvgSec,
      isLongest: sameTypeCount >= 2 && durSec > 0 && durSec >= maxDur,
      isFarthest: sameTypeCount >= 2 && s.distanceM > 50 && s.distanceM >= maxDist,
      isHighestCal: sameTypeCount >= 2 && s.calories > 10 && s.calories >= maxCal,
    };
  }, [selectedSession, state.workouts, state.workoutTypes]);

  return (
    <div className="space-y-6">
      <div>
        <h2 className="text-2xl font-bold tracking-tight">Workouts &amp; Music</h2>
        <p className="text-xs" style={{ color: "var(--vk-ink-2)" }}>
          Stream workout music with 150 MB Rust disk caching · Download songs offline to your PC Music folder
        </p>
      </div>

      {/* Live workout timer banner when running */}
      {activeType && (
        <div
          className="rounded-3xl p-6 flex flex-wrap items-center justify-between gap-4"
          style={{ background: "#EAFF87", color: "#1B201C" }}
        >
          <div>
            <div className="text-xs font-bold uppercase tracking-wider opacity-75">
              {activeType.emoji} {activeType.name} · LIVE
            </div>
            <div className="text-4xl font-bold font-mono mt-1">{formatDuration(elapsedSec)}</div>
            <div className="text-xs opacity-75 mt-1">
              Goal: {activeType.goalMin} min · Est.{" "}
              {Math.round((activeType.met * state.settings.weightKg * elapsedSec) / 3600)} kcal
            </div>
          </div>
          <div className="flex items-center gap-2">
            <button
              onClick={() => setTimerPaused((p) => !p)}
              className="px-4 py-2.5 rounded-full bg-white text-[#1B201C] font-semibold text-sm border-0 cursor-pointer flex items-center gap-1.5"
            >
              {timerPaused ? <Play className="w-4 h-4" /> : <Pause className="w-4 h-4" />}
              {timerPaused ? "Resume" : "Pause"}
            </button>
            <button
              onClick={finishWorkout}
              className="px-4 py-2.5 rounded-full bg-[#1B201C] text-[#EAFF87] font-semibold text-sm border-0 cursor-pointer flex items-center gap-1.5"
            >
              <Square className="w-4 h-4" /> Finish
            </button>
          </div>
        </div>
      )}

      {/* Music Player + Downloader Card */}
      <div className="vk-card p-5 space-y-4">
        <div className="flex flex-wrap items-center justify-between gap-3">
          <div className="flex items-center gap-3">
            <div className="w-10 h-10 rounded-full bg-[#EAFF87] text-[#1B201C] flex items-center justify-center">
              <Music className="w-5 h-5" />
            </div>
            <div>
              <h3 className="font-semibold text-base">Workout Music Player &amp; Downloader</h3>
              <p className="text-xs" style={{ color: "var(--vk-ink-2)" }}>
                Cached audio · Offline downloads saved to Music/Voxban
              </p>
            </div>
          </div>
          <div className="flex items-center gap-1.5">
            <button
              onClick={() => setTab("SEARCH")}
              className={`px-3 py-1.5 text-xs rounded-full cursor-pointer border ${
                tab === "SEARCH" ? "vk-btn-lime border-transparent" : "vk-btn-outline"
              }`}
            >
              Search
            </button>
            <button
              onClick={() => setTab("DOWNLOADS")}
              className={`px-3 py-1.5 text-xs rounded-full cursor-pointer border ${
                tab === "DOWNLOADS" ? "vk-btn-lime border-transparent" : "vk-btn-outline"
              }`}
            >
              Downloaded ({state.downloadedWorkoutTracks.length})
            </button>
            <button
              onClick={() => setTab("SAVED")}
              className={`px-3 py-1.5 text-xs rounded-full cursor-pointer border ${
                tab === "SAVED" ? "vk-btn-lime border-transparent" : "vk-btn-outline"
              }`}
            >
              Saved ({state.savedWorkoutTracks.length})
            </button>
          </div>
        </div>

        {/* Now Playing Strip */}
        {music.current && (
          <div className="p-4 rounded-2xl space-y-3" style={{ background: "var(--vk-surface)", border: "1px solid var(--vk-border)" }}>
            <div className="flex items-center gap-3">
              {music.current.thumbnailUrl ? (
                <img src={music.current.thumbnailUrl} alt="" className="w-14 h-14 rounded-xl object-cover shrink-0" />
              ) : (
                <div className="w-14 h-14 rounded-xl vk-well flex items-center justify-center shrink-0">
                  <Music className="w-6 h-6" />
                </div>
              )}
              <div className="flex-1 min-w-0">
                <div className="font-semibold text-sm truncate">{music.current.title}</div>
                <div className="text-xs truncate" style={{ color: "var(--vk-ink-2)" }}>
                  {music.current.artist || "Workout Music"}
                </div>
              </div>
              <button
                onClick={() => void downloadTrack(music.current!)}
                disabled={!!downloadingIds[music.current.videoId]}
                className="vk-btn-outline px-3 py-1.5 text-xs flex items-center gap-1.5 cursor-pointer"
                title="Download offline to PC"
              >
                {downloadingIds[music.current.videoId] ? (
                  <Loader2 className="w-3.5 h-3.5 animate-spin" />
                ) : downloadedIds.has(music.current.videoId) ? (
                  <CheckCircle2 className="w-3.5 h-3.5 text-emerald-600" />
                ) : (
                  <Download className="w-3.5 h-3.5" />
                )}
                {downloadedIds.has(music.current.videoId) ? "Downloaded" : "Download"}
              </button>
            </div>
            <div className="flex items-center gap-3">
              <span className="text-[11px] font-mono w-10" style={{ color: "var(--vk-ink-3)" }}>
                {formatDuration(music.positionSec)}
              </span>
              <input
                type="range"
                min={0}
                max={Math.max(1, music.durationSec || music.current.durationSec || 100)}
                value={music.positionSec}
                onChange={(e) => music.seek(Number(e.target.value))}
                className="flex-1 accent-[#204B37]"
              />
              <span className="text-[11px] font-mono w-10 text-right" style={{ color: "var(--vk-ink-3)" }}>
                {formatDuration(music.durationSec || music.current.durationSec)}
              </span>
            </div>
            <div className="flex items-center justify-center gap-4">
              <button onClick={music.prev} className="p-2 rounded-full hover:bg-black/5 bg-transparent border-0 cursor-pointer">
                <SkipBack className="w-5 h-5" />
              </button>
              <button
                onClick={music.togglePlay}
                className="w-11 h-11 rounded-full bg-[#1B201C] text-[#EAFF87] flex items-center justify-center border-0 cursor-pointer"
              >
                {music.loading ? (
                  <Loader2 className="w-5 h-5 animate-spin" />
                ) : music.playing ? (
                  <Pause className="w-5 h-5" />
                ) : (
                  <Play className="w-5 h-5" />
                )}
              </button>
              <button onClick={music.next} className="p-2 rounded-full hover:bg-black/5 bg-transparent border-0 cursor-pointer">
                <SkipForward className="w-5 h-5" />
              </button>
            </div>
            {music.error && (
              <div className="text-xs text-center" style={{ color: "var(--vk-danger)" }}>
                {music.error}
              </div>
            )}
          </div>
        )}

        {notice && (
          <div className="vk-well px-3.5 py-2 text-xs flex items-center justify-between gap-2">
            <span>{notice}</span>
            <button onClick={() => setNotice(null)} className="text-xs underline bg-transparent border-0 cursor-pointer">
              Dismiss
            </button>
          </div>
        )}

        {tab === "SEARCH" && (
          <div className="space-y-3">
            <div className="flex gap-2">
              <div className="vk-well flex-1 px-3.5 py-2 flex items-center gap-2">
                <Search className="w-4 h-4" style={{ color: "var(--vk-ink-3)" }} />
                <input
                  value={query}
                  onChange={(e) => setQuery(e.target.value)}
                  onKeyDown={(e) => {
                    if (e.key === "Enter") void runSearch(query);
                  }}
                  placeholder="Search songs, artists, or workout mixes…"
                  className="bg-transparent border-0 outline-none text-sm flex-1"
                />
              </div>
              <button
                onClick={() => void runSearch(query)}
                disabled={searching || !query.trim()}
                className="vk-btn-lime px-5 py-2 text-xs cursor-pointer disabled:opacity-40"
              >
                {searching ? "Searching…" : "Search"}
              </button>
            </div>
            <div className="flex flex-wrap gap-1.5">
              {VIBES.map((v) => (
                <button
                  key={v.label}
                  onClick={() => void runSearch(v.q)}
                  className="vk-btn-outline px-3 py-1 text-xs cursor-pointer"
                >
                  {v.emoji} {v.label}
                </button>
              ))}
            </div>
            <div className="space-y-1.5 max-h-80 overflow-y-auto">
              {results.map((t) => {
                const isCur = music.current?.videoId === t.videoId;
                const isFav = state.savedWorkoutTracks.some((s) => s.videoId === t.videoId);
                const isDl = downloadedIds.has(t.videoId);
                const isBusy = !!downloadingIds[t.videoId];
                return (
                  <div
                    key={t.videoId}
                    className="p-2.5 rounded-2xl flex items-center gap-3 transition-colors"
                    style={{
                      background: isCur ? "#EAFF87" : "var(--vk-surface)",
                      color: isCur ? "#1B201C" : "var(--vk-ink)",
                      border: "1px solid var(--vk-border)",
                    }}
                  >
                    <button
                      onClick={() => music.playTrack(t, results)}
                      className="flex items-center gap-3 flex-1 min-w-0 text-left bg-transparent border-0 cursor-pointer p-0"
                    >
                      {t.thumbnailUrl ? (
                        <img src={t.thumbnailUrl} alt="" className="w-10 h-10 rounded-lg object-cover shrink-0" />
                      ) : (
                        <div className="w-10 h-10 rounded-lg vk-well flex items-center justify-center shrink-0">
                          <Music className="w-4 h-4" />
                        </div>
                      )}
                      <div className="min-w-0">
                        <div className="text-sm font-medium truncate">{t.title}</div>
                        <div className="text-xs opacity-70 truncate">
                          {t.artist || "Music"} {t.durationSec > 0 ? `· ${formatDuration(t.durationSec)}` : ""}
                        </div>
                      </div>
                    </button>
                    <button
                      onClick={() => void downloadTrack(t)}
                      disabled={isBusy}
                      className="p-2 rounded-full hover:bg-black/10 bg-transparent border-0 cursor-pointer"
                      title={isDl ? "Downloaded offline" : "Download song to PC"}
                    >
                      {isBusy ? (
                        <Loader2 className="w-4 h-4 animate-spin" />
                      ) : isDl ? (
                        <CheckCircle2 className="w-4 h-4 text-emerald-700" />
                      ) : (
                        <Download className="w-4 h-4" />
                      )}
                    </button>
                    <button
                      onClick={() => toggleFav(t)}
                      className="p-2 rounded-full hover:bg-black/10 bg-transparent border-0 cursor-pointer"
                      title="Save favourite"
                    >
                      <Heart className={`w-4 h-4 ${isFav ? "fill-red-500 text-red-500" : ""}`} />
                    </button>
                  </div>
                );
              })}
            </div>
          </div>
        )}

        {tab === "DOWNLOADS" && (
          <div className="space-y-3">
            <div className="flex items-center justify-between">
              <span className="text-xs font-medium" style={{ color: "var(--vk-ink-2)" }}>
                {state.downloadedWorkoutTracks.length} offline tracks saved on your PC
              </span>
              <button
                onClick={() => void api.openMusicFolder()}
                className="vk-btn-outline px-3 py-1 text-xs inline-flex items-center gap-1.5 cursor-pointer"
              >
                <FolderOpen className="w-3.5 h-3.5" /> Open Music/Voxban folder
              </button>
            </div>
            {state.downloadedWorkoutTracks.length === 0 ? (
              <p className="text-xs py-6 text-center" style={{ color: "var(--vk-ink-3)" }}>
                No downloaded songs yet. Search any track and click the Download button to save it offline.
              </p>
            ) : (
              <div className="space-y-2">
                {state.downloadedWorkoutTracks.map((d) => (
                  <div
                    key={d.track.videoId}
                    className="p-3 rounded-2xl flex items-center justify-between gap-3"
                    style={{ background: "var(--vk-surface)", border: "1px solid var(--vk-border)" }}
                  >
                    <button
                      onClick={() =>
                        music.playTrack(
                          d.track,
                          state.downloadedWorkoutTracks.map((x) => x.track),
                        )
                      }
                      className="flex items-center gap-3 flex-1 min-w-0 text-left bg-transparent border-0 cursor-pointer p-0"
                    >
                      <Play className="w-4 h-4 shrink-0" />
                      <div className="min-w-0">
                        <div className="text-sm font-medium truncate">{d.track.title}</div>
                        <div className="text-xs truncate" style={{ color: "var(--vk-ink-2)" }}>
                          {d.track.artist} · {formatBytes(d.sizeBytes)} · Offline
                        </div>
                      </div>
                    </button>
                    <a
                      href={api.downloadFileUrl(d.track.videoId)}
                      download
                      className="p-2 rounded-full hover:bg-black/10"
                      title="Save another copy"
                    >
                      <Download className="w-4 h-4" />
                    </a>
                    <button
                      onClick={async () => {
                        await api.deleteDownload(d.track.videoId);
                        await onReloadState();
                      }}
                      className="p-2 rounded-full hover:bg-red-500/15 bg-transparent border-0 cursor-pointer"
                      title="Delete offline file"
                    >
                      <Trash2 className="w-4 h-4" style={{ color: "var(--vk-danger)" }} />
                    </button>
                  </div>
                ))}
              </div>
            )}
          </div>
        )}

        {tab === "SAVED" && (
          <div className="space-y-2">
            {state.savedWorkoutTracks.length === 0 ? (
              <p className="text-xs py-6 text-center" style={{ color: "var(--vk-ink-3)" }}>
                No saved favourites yet.
              </p>
            ) : (
              state.savedWorkoutTracks.map((t) => (
                <div
                  key={t.videoId}
                  className="p-3 rounded-2xl flex items-center justify-between gap-3"
                  style={{ background: "var(--vk-surface)", border: "1px solid var(--vk-border)" }}
                >
                  <button
                    onClick={() => music.playTrack(t, state.savedWorkoutTracks)}
                    className="flex items-center gap-3 flex-1 min-w-0 text-left bg-transparent border-0 cursor-pointer p-0"
                  >
                    <Play className="w-4 h-4 shrink-0" />
                    <div className="min-w-0">
                      <div className="text-sm font-medium truncate">{t.title}</div>
                      <div className="text-xs truncate" style={{ color: "var(--vk-ink-2)" }}>
                        {t.artist}
                      </div>
                    </div>
                  </button>
                  <button
                    onClick={() => void downloadTrack(t)}
                    className="p-2 rounded-full hover:bg-black/10 bg-transparent border-0 cursor-pointer"
                    title="Download offline"
                  >
                    <Download className="w-4 h-4" />
                  </button>
                  <button
                    onClick={() => toggleFav(t)}
                    className="p-2 rounded-full hover:bg-black/10 bg-transparent border-0 cursor-pointer"
                  >
                    <Heart className="w-4 h-4 fill-red-500 text-red-500" />
                  </button>
                </div>
              ))
            )}
          </div>
        )}
      </div>

      {/* Start a workout cards */}
      <div>
        <h3 className="font-semibold text-sm mb-3">Start a workout</h3>
        <div className="grid grid-cols-2 sm:grid-cols-3 lg:grid-cols-6 gap-3">
          {state.workoutTypes.map((w) => (
            <button
              key={w.id}
              onClick={() => {
                setActiveTypeId(w.id);
                setElapsedSec(0);
                setTimerPaused(false);
              }}
              className="vk-card p-4 text-left hover:scale-[1.01] transition-transform cursor-pointer"
            >
              <div className="text-2xl">{w.emoji}</div>
              <div className="font-semibold text-sm mt-2">{w.name}</div>
              <div className="text-xs" style={{ color: "var(--vk-ink-2)" }}>
                {w.goalMin} min goal
              </div>
            </button>
          ))}
        </div>
      </div>

      {/* Active Minutes Graph (smooth line/area graph instead of bars) */}
      <div className="vk-card p-5 space-y-3">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <div>
            <h3 className="font-semibold text-base">Active minutes</h3>
            <p className="text-xs" style={{ color: "var(--vk-ink-2)" }}>
              Last 7 days · {Math.round(activeWeek.totalMin)} min total · hover or click a point
            </p>
          </div>
          <span
            className="px-3 py-1 rounded-full text-xs font-semibold"
            style={{ background: "var(--vk-surface)", border: "1px solid var(--vk-border)", color: "var(--vk-accent)" }}
          >
            Avg {Math.round(activeWeek.avgMin)}m / day
          </span>
        </div>
        <LineAreaChart
          values={activeWeek.minutes}
          labels={activeWeek.labels}
          color="#5AD28A"
          height={155}
          goalLine={dailyGoal}
          goalLabel={`Goal ${dailyGoal} min`}
          valueFormatter={(v) => `${Math.round(v)} min`}
        />
      </div>

      {/* Clickable Workout History */}
      <div className="vk-card p-5 space-y-3">
        <div className="flex items-center justify-between">
          <div>
            <h3 className="font-semibold text-base">Workout History</h3>
            <p className="text-xs" style={{ color: "var(--vk-ink-2)" }}>
              {state.workouts.length > 0
                ? "Click any workout session to inspect full details."
                : "Finish a workout or sync with your phone to see history here."}
            </p>
          </div>
          {state.workouts.length > 0 && (
            <span className="text-xs font-medium" style={{ color: "var(--vk-ink-3)" }}>
              {state.workouts.length} session{state.workouts.length === 1 ? "" : "s"}
            </span>
          )}
        </div>
        {state.workouts.length === 0 ? (
          <p className="text-xs py-6 text-center" style={{ color: "var(--vk-ink-3)" }}>
            No completed workouts yet.
          </p>
        ) : (
          <div className="space-y-2">
            {state.workouts.slice(0, 30).map((s) => (
              <div
                key={s.id}
                onClick={() => setSelectedSession(s)}
                className="p-3 rounded-2xl flex items-center gap-3 cursor-pointer hover:opacity-95 transition-opacity"
                style={{ background: "var(--vk-surface)", border: "1px solid var(--vk-border)" }}
              >
                <div className="w-10 h-10 rounded-xl vk-well flex items-center justify-center text-xl shrink-0">
                  {s.emoji}
                </div>
                <div className="flex-1 min-w-0">
                  <div className="flex items-center gap-2">
                    <span className="text-sm font-semibold truncate">{s.name}</span>
                    {s.id.startsWith("hc-") && (
                      <span
                        className="px-2 py-0.5 rounded-full text-[10px] font-semibold shrink-0"
                        style={{ background: "var(--vk-low-soft)", color: "var(--vk-low)" }}
                      >
                        Google Health
                      </span>
                    )}
                  </div>
                  <div className="text-xs truncate" style={{ color: "var(--vk-ink-2)" }}>
                    {[
                      new Date(s.startedAt).toLocaleDateString(undefined, { month: "short", day: "numeric" }),
                      formatDuration(s.durationSec),
                      s.distanceM > 10 ? `${(s.distanceM / 1000).toFixed(2)} km` : null,
                      s.steps > 0 ? `${s.steps.toLocaleString()} steps` : null,
                      `${Math.round(s.calories)} kcal`,
                    ]
                      .filter(Boolean)
                      .join(" · ")}
                  </div>
                </div>
                <ChevronRight className="w-4 h-4 shrink-0" style={{ color: "var(--vk-ink-3)" }} />
                <button
                  onClick={(e) => {
                    e.stopPropagation();
                    onSaveState({ ...state, workouts: state.workouts.filter((w) => w.id !== s.id) });
                  }}
                  className="p-2 rounded-full hover:bg-red-500/15 bg-transparent border-0 cursor-pointer shrink-0"
                  title="Delete workout"
                >
                  <Trash2 className="w-4 h-4" style={{ color: "var(--vk-danger)" }} />
                </button>
              </div>
            ))}
          </div>
        )}
      </div>

      {/* Full Workout Session Detail Modal */}
      {selectedSession && selectedDetails && (
        <div
          onClick={() => setSelectedSession(null)}
          className="fixed inset-0 z-50 bg-black/60 flex items-center justify-center p-4"
        >
          <div
            onClick={(e) => e.stopPropagation()}
            className="vk-card max-w-lg w-full max-h-[88vh] overflow-y-auto p-6 space-y-4 shadow-2xl"
          >
            <div className="flex items-start justify-between gap-3">
              <div>
                <h3 className="text-lg font-bold flex items-center gap-2">
                  <span>{selectedSession.emoji} {selectedSession.name}</span>
                  {selectedSession.id.startsWith("hc-") && (
                    <span
                      className="px-2 py-0.5 rounded-full text-[10px] font-semibold"
                      style={{ background: "var(--vk-low-soft)", color: "var(--vk-low)" }}
                    >
                      Google Health
                    </span>
                  )}
                </h3>
                <p className="text-xs mt-0.5" style={{ color: "var(--vk-ink-2)" }}>
                  {new Date(selectedSession.startedAt).toLocaleDateString(undefined, {
                    weekday: "long",
                    day: "numeric",
                    month: "long",
                    year: "numeric",
                  })}{" "}
                  ·{" "}
                  {new Date(selectedSession.startedAt).toLocaleTimeString(undefined, {
                    hour: "numeric",
                    minute: "2-digit",
                  })}{" "}
                  -{" "}
                  {new Date(selectedDetails.endedAt).toLocaleTimeString(undefined, {
                    hour: "numeric",
                    minute: "2-digit",
                  })}
                </p>
              </div>
              <button
                onClick={() => setSelectedSession(null)}
                className="p-1.5 rounded-full hover:bg-black/10 bg-transparent border-0 cursor-pointer"
              >
                <X className="w-4 h-4" />
              </button>
            </div>

            {/* Goal Progress Hero */}
            <div
              className="rounded-2xl p-4 flex items-center gap-4"
              style={{
                background: selectedDetails.goalReached ? "#EAFF87" : "var(--vk-surface)",
                color: selectedDetails.goalReached ? "#1B201C" : "var(--vk-ink)",
                border: selectedDetails.goalReached ? "none" : "1px solid var(--vk-border)",
              }}
            >
              <ProgressRing
                progress={selectedDetails.goalProgress}
                size={84}
                strokeWidth={9}
                color={selectedDetails.goalReached ? "#204B37" : "#5AD28A"}
                trackColor={selectedDetails.goalReached ? "rgba(255,255,255,0.55)" : "var(--vk-well)"}
              >
                <span className="text-base font-bold">{Math.round(selectedDetails.goalProgress * 100)}%</span>
                <span className="text-[10px] opacity-70">goal</span>
              </ProgressRing>
              <div className="min-w-0 space-y-0.5">
                <div className="text-3xl font-bold font-mono tracking-tight">
                  {formatDuration(selectedSession.durationSec)}
                </div>
                <div className="text-xs opacity-75">
                  {selectedDetails.goalReached
                    ? `Daily goal reached (${selectedDetails.goalMin} min target)`
                    : `${Math.round(selectedSession.durationSec / 60)} of ${selectedDetails.goalMin} min daily goal`}
                </div>
                <div className="text-[11px] font-medium opacity-70">
                  {selectedDetails.intensityLabel} intensity · {selectedDetails.met.toFixed(1)} MET
                </div>
              </div>
            </div>

            {/* Personal Best Badges */}
            {(selectedDetails.goalReached ||
              selectedDetails.isLongest ||
              selectedDetails.isFarthest ||
              selectedDetails.isHighestCal) && (
              <div className="flex flex-wrap gap-1.5">
                {selectedDetails.goalReached && (
                  <span className="px-2.5 py-1 rounded-full text-[11px] font-semibold" style={{ background: "var(--vk-low-soft)", color: "var(--vk-low)" }}>
                    🎯 Goal achieved
                  </span>
                )}
                {selectedDetails.isLongest && (
                  <span className="px-2.5 py-1 rounded-full text-[11px] font-semibold" style={{ background: "var(--vk-low-soft)", color: "var(--vk-low)" }}>
                    🏆 Longest {selectedSession.name}
                  </span>
                )}
                {selectedDetails.isFarthest && (
                  <span className="px-2.5 py-1 rounded-full text-[11px] font-semibold" style={{ background: "var(--vk-low-soft)", color: "var(--vk-low)" }}>
                    📍 Farthest distance
                  </span>
                )}
                {selectedDetails.isHighestCal && (
                  <span className="px-2.5 py-1 rounded-full text-[11px] font-semibold" style={{ background: "var(--vk-low-soft)", color: "var(--vk-low)" }}>
                    🔥 Highest calories
                  </span>
                )}
              </div>
            )}

            {/* Complete Metrics Grid */}
            <div className="grid grid-cols-2 gap-2.5">
              <div className="vk-well p-3">
                <div className="text-[11px]" style={{ color: "var(--vk-ink-3)" }}>Duration</div>
                <div className="text-base font-semibold mt-0.5">{formatDuration(selectedSession.durationSec)}</div>
                <div className="text-[11px]" style={{ color: "var(--vk-ink-2)" }}>
                  {(selectedSession.durationSec / 60).toFixed(1)} minutes
                </div>
              </div>
              <div className="vk-well p-3">
                <div className="text-[11px]" style={{ color: "var(--vk-ink-3)" }}>Calories burned</div>
                <div className="text-base font-semibold mt-0.5">{Math.round(selectedSession.calories)} kcal</div>
                <div className="text-[11px]" style={{ color: "var(--vk-ink-2)" }}>
                  {selectedDetails.caloriesPerMin.toFixed(1)} kcal / min
                </div>
              </div>
              <div className="vk-well p-3">
                <div className="text-[11px]" style={{ color: "var(--vk-ink-3)" }}>Distance</div>
                <div className="text-base font-semibold mt-0.5">
                  {selectedSession.distanceM > 10 ? `${selectedDetails.distanceKm.toFixed(2)} km` : "Not tracked"}
                </div>
                <div className="text-[11px]" style={{ color: "var(--vk-ink-2)" }}>
                  {selectedSession.distanceM > 10
                    ? `${Math.round(selectedSession.distanceM).toLocaleString()} meters`
                    : "Indoor or GPS off"}
                </div>
              </div>
              <div className="vk-well p-3">
                <div className="text-[11px]" style={{ color: "var(--vk-ink-3)" }}>Steps</div>
                <div className="text-base font-semibold mt-0.5">
                  {selectedSession.steps > 0 ? selectedSession.steps.toLocaleString() : "Not tracked"}
                </div>
                <div className="text-[11px]" style={{ color: "var(--vk-ink-2)" }}>
                  {selectedDetails.stepsPerMin
                    ? `${Math.round(selectedDetails.stepsPerMin)} steps / min`
                    : "No step sensor data"}
                </div>
              </div>
              {selectedDetails.avgSpeedKmh !== null && (
                <div className="vk-well p-3">
                  <div className="text-[11px]" style={{ color: "var(--vk-ink-3)" }}>Average speed</div>
                  <div className="text-base font-semibold mt-0.5">{selectedDetails.avgSpeedKmh.toFixed(1)} km/h</div>
                  <div className="text-[11px]" style={{ color: "var(--vk-ink-2)" }}>GPS average</div>
                </div>
              )}
              {selectedDetails.formattedPace && (
                <div className="vk-well p-3">
                  <div className="text-[11px]" style={{ color: "var(--vk-ink-3)" }}>Average pace</div>
                  <div className="text-base font-semibold mt-0.5">{selectedDetails.formattedPace}</div>
                  <div className="text-[11px]" style={{ color: "var(--vk-ink-2)" }}>Time per kilometer</div>
                </div>
              )}
              {selectedDetails.avgStrideM !== null && (
                <div className="vk-well p-3">
                  <div className="text-[11px]" style={{ color: "var(--vk-ink-3)" }}>Average stride</div>
                  <div className="text-base font-semibold mt-0.5">{selectedDetails.avgStrideM.toFixed(2)} m</div>
                  <div className="text-[11px]" style={{ color: "var(--vk-ink-2)" }}>Distance per step</div>
                </div>
              )}
            </div>

            {/* Session Trend Comparison */}
            <div
              className="p-3.5 rounded-2xl text-xs space-y-1"
              style={{ background: "var(--vk-surface)", border: "1px solid var(--vk-border)" }}
            >
              <div className="font-semibold">
                Session #{selectedDetails.sameTypeOrdinal} of {selectedDetails.sameTypeCount} {selectedSession.name}{" "}
                workout{selectedDetails.sameTypeCount === 1 ? "" : "s"}
              </div>
              <div style={{ color: "var(--vk-ink-2)" }}>
                {selectedDetails.sameTypeCount < 2
                  ? `Complete more ${selectedSession.name} workouts to compare duration trends.`
                  : Math.abs(selectedDetails.diffVsAvgSec) < 30
                  ? `Right on your average duration (${formatDuration(selectedDetails.avgDurSec)}).`
                  : selectedDetails.diffVsAvgSec > 0
                  ? `${Math.max(1, Math.round(selectedDetails.diffVsAvgSec / 60))} min longer than your average (${formatDuration(selectedDetails.avgDurSec)}).`
                  : `${Math.max(1, Math.round(Math.abs(selectedDetails.diffVsAvgSec) / 60))} min shorter than your average (${formatDuration(selectedDetails.avgDurSec)}).`}
              </div>
            </div>

            {/* Bottom Actions */}
            <div className="flex items-center gap-2 pt-1">
              <button
                onClick={() => {
                  onSaveState({
                    ...state,
                    workouts: state.workouts.filter((w) => w.id !== selectedSession.id),
                  });
                  setSelectedSession(null);
                }}
                className="px-4 py-2.5 rounded-full text-xs font-semibold cursor-pointer border-0 inline-flex items-center gap-1.5"
                style={{ background: "var(--vk-danger-soft)", color: "var(--vk-danger)" }}
              >
                <Trash2 className="w-3.5 h-3.5" /> Delete
              </button>
              <button
                onClick={() => {
                  const typeId = selectedDetails.matchedType?.id ?? state.workoutTypes[0]?.id;
                  if (typeId) {
                    setActiveTypeId(typeId);
                    setElapsedSec(0);
                    setTimerPaused(false);
                  }
                  setSelectedSession(null);
                }}
                disabled={Boolean(activeType)}
                className="vk-btn-lime flex-1 py-2.5 text-xs cursor-pointer inline-flex items-center justify-center gap-1.5 disabled:opacity-50"
              >
                <Play className="w-3.5 h-3.5" />{" "}
                {activeType ? "Workout in progress" : `Start ${selectedSession.name} again`}
              </button>
            </div>
          </div>
        </div>
      )}
    </div>
  );
}

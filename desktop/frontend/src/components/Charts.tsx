import { useId, useState } from "react";

export const CHART_PALETTE = [
  "#5AD28A",
  "#6366F1",
  "#F59E0B",
  "#06B6D4",
  "#EC4899",
  "#EF4444",
  "#14B8A6",
  "#A855F7",
];

interface Point {
  x: number;
  y: number;
}

function buildSmoothPath(pts: Point[], minY: number, maxY: number): string {
  if (pts.length === 0) return "";
  if (pts.length === 1) return `M ${pts[0].x.toFixed(1)} ${pts[0].y.toFixed(1)}`;
  const clamp = (v: number) => Math.max(minY, Math.min(maxY, v));
  let d = `M ${pts[0].x.toFixed(1)} ${pts[0].y.toFixed(1)}`;
  for (let i = 0; i < pts.length - 1; i++) {
    const p0 = pts[i];
    const p1 = pts[i + 1];
    const midX = (p0.x + p1.x) / 2;
    d += ` C ${midX.toFixed(1)} ${clamp(p0.y).toFixed(1)}, ${midX.toFixed(1)} ${clamp(p1.y).toFixed(1)}, ${p1.x.toFixed(1)} ${p1.y.toFixed(1)}`;
  }
  return d;
}

export function ProgressRing({
  progress,
  size = 86,
  strokeWidth = 9,
  color = "#204B37",
  trackColor = "var(--vk-well)",
  children,
}: {
  progress: number;
  size?: number;
  strokeWidth?: number;
  color?: string;
  trackColor?: string;
  children?: React.ReactNode;
}) {
  const clamped = Math.max(0, Math.min(1, progress));
  const r = (size - strokeWidth) / 2;
  const circ = 2 * Math.PI * r;
  const dashOffset = circ * (1 - clamped);
  return (
    <div className="relative inline-flex items-center justify-center shrink-0" style={{ width: size, height: size }}>
      <svg width={size} height={size} className="-rotate-90">
        <circle cx={size / 2} cy={size / 2} r={r} fill="none" stroke={trackColor} strokeWidth={strokeWidth} />
        <circle
          cx={size / 2}
          cy={size / 2}
          r={r}
          fill="none"
          stroke={color}
          strokeWidth={strokeWidth}
          strokeLinecap="round"
          strokeDasharray={circ}
          strokeDashoffset={dashOffset}
          style={{ transition: "stroke-dashoffset 0.45s ease" }}
        />
      </svg>
      <div className="absolute inset-0 flex flex-col items-center justify-center">{children}</div>
    </div>
  );
}

export function DonutChart({
  values,
  colors = CHART_PALETTE,
  size = 120,
  strokeWidth = 14,
  children,
}: {
  values: number[];
  colors?: string[];
  size?: number;
  strokeWidth?: number;
  children?: React.ReactNode;
}) {
  const total = values.reduce((a, b) => a + Math.max(0, b), 0);
  const r = (size - strokeWidth) / 2;
  const circ = 2 * Math.PI * r;
  let offset = 0;

  return (
    <div className="relative inline-flex items-center justify-center shrink-0" style={{ width: size, height: size }}>
      <svg width={size} height={size} className="-rotate-90">
        <circle cx={size / 2} cy={size / 2} r={r} fill="none" stroke="var(--vk-well)" strokeWidth={strokeWidth} />
        {total > 0 &&
          values.map((v, idx) => {
            const frac = Math.max(0, v) / total;
            const segLen = Math.max(0, frac * circ - 2);
            const curOffset = offset;
            offset += frac * circ;
            if (segLen <= 0.5) return null;
            return (
              <circle
                key={idx}
                cx={size / 2}
                cy={size / 2}
                r={r}
                fill="none"
                stroke={colors[idx % colors.length]}
                strokeWidth={strokeWidth}
                strokeDasharray={`${segLen} ${circ - segLen}`}
                strokeDashoffset={-curOffset}
              />
            );
          })}
      </svg>
      <div className="absolute inset-0 flex flex-col items-center justify-center">{children}</div>
    </div>
  );
}

export function LineAreaChart({
  values,
  labels,
  color = "#2E9A62",
  height = 150,
  goalLine,
  goalLabel,
  compact = false,
  interactive = true,
  valueFormatter = (v) => String(Math.round(v)),
}: {
  values: number[];
  labels: string[];
  color?: string;
  height?: number;
  goalLine?: number;
  goalLabel?: string;
  compact?: boolean;
  interactive?: boolean;
  valueFormatter?: (v: number) => string;
}) {
  const gradId = useId();
  const n = values.length;
  const defaultIdx = Math.max(0, n - 1);
  const [selected, setSelected] = useState<number>(defaultIdx);
  const activeIdx = Math.min(selected, Math.max(0, n - 1));

  const vbW = 460;
  const vbH = height;
  const padX = compact ? 12 : 18;
  const padTop = compact ? 10 : 14;
  const padBottom = compact ? 8 : 12;
  const chartW = vbW - padX * 2;
  const chartH = vbH - padTop - padBottom;
  const baselineY = padTop + chartH;

  const rawMax = Math.max(...values, goalLine ?? 0, 0);
  const yMax = rawMax <= 0 ? 1 : rawMax * 1.15;

  const pts: Point[] = values.map((v, i) => ({
    x: n <= 1 ? vbW / 2 : padX + (i * chartW) / (n - 1),
    y: baselineY - (Math.max(0, v) / yMax) * chartH,
  }));

  const curve = buildSmoothPath(pts, padTop, baselineY);
  const area =
    pts.length >= 2
      ? `${curve} L ${pts[pts.length - 1].x.toFixed(1)} ${baselineY.toFixed(1)} L ${pts[0].x.toFixed(1)} ${baselineY.toFixed(1)} Z`
      : "";

  const goalY =
    goalLine && goalLine > 0 ? baselineY - Math.min(1, goalLine / yMax) * chartH : null;

  const tickIndices =
    labels.length <= 10
      ? labels.map((_, i) => i)
      : Array.from(
          new Set([
            0,
            Math.floor(labels.length / 4),
            Math.floor(labels.length / 2),
            Math.floor((labels.length * 3) / 4),
            labels.length - 1,
          ]),
        );

  return (
    <div className="w-full select-none">
      {interactive && !compact && n > 0 && (
        <div className="flex items-center justify-between gap-2 mb-2 text-xs">
          <span
            className="inline-flex items-center gap-1.5 px-2.5 py-1 rounded-full font-semibold"
            style={{ background: "var(--vk-surface)", border: "1px solid var(--vk-border)" }}
          >
            <span className="w-2 h-2 rounded-full" style={{ background: color }} />
            {labels[activeIdx]}: {valueFormatter(values[activeIdx] ?? 0)}
          </span>
          {goalLine && goalLine > 0 && (
            <span className="text-[11px]" style={{ color: "var(--vk-ink-3)" }}>
              {goalLabel ?? `Goal ${Math.round(goalLine)}`}
            </span>
          )}
        </div>
      )}

      <svg viewBox={`0 0 ${vbW} ${vbH}`} className="w-full block overflow-visible" style={{ height }}>
        <defs>
          <linearGradient id={gradId} x1="0" y1="0" x2="0" y2="1">
            <stop offset="0%" stopColor={color} stopOpacity="0.32" />
            <stop offset="100%" stopColor={color} stopOpacity="0.02" />
          </linearGradient>
        </defs>

        {/* Horizontal grid lines */}
        {(compact ? [0, 0.5, 1] : [0, 0.33, 0.66, 1]).map((f, idx) => {
          const y = padTop + chartH * f;
          return (
            <line
              key={idx}
              x1={padX}
              y1={y}
              x2={vbW - padX}
              y2={y}
              stroke="var(--vk-border)"
              strokeWidth={1}
            />
          );
        })}

        {/* Dashed goal line */}
        {goalY !== null && (
          <line
            x1={padX}
            y1={goalY}
            x2={vbW - padX}
            y2={goalY}
            stroke="var(--vk-accent)"
            strokeOpacity={0.5}
            strokeWidth={1.3}
            strokeDasharray="5 5"
          />
        )}

        {/* Active vertical guide */}
        {interactive && !compact && pts[activeIdx] && (
          <line
            x1={pts[activeIdx].x}
            y1={padTop}
            x2={pts[activeIdx].x}
            y2={baselineY}
            stroke={color}
            strokeOpacity={0.35}
            strokeWidth={1}
            strokeDasharray="4 4"
          />
        )}

        {/* Area + smooth line */}
        {area && <path d={area} fill={`url(#${gradId})`} />}
        {curve && (
          <path
            d={curve}
            fill="none"
            stroke={color}
            strokeWidth={compact ? 2.4 : 2.8}
            strokeLinecap="round"
            strokeLinejoin="round"
          />
        )}

        {/* Data dots + invisible hit zones */}
        {pts.map((pt, i) => {
          const isSel = i === activeIdx;
          const dense = n > 14;
          const showDot = !dense || isSel || i === n - 1;
          return (
            <g key={i}>
              {showDot && (
                <>
                  {isSel && <circle cx={pt.x} cy={pt.y} r={compact ? 6 : 8} fill={color} fillOpacity={0.18} />}
                  <circle
                    cx={pt.x}
                    cy={pt.y}
                    r={isSel ? (compact ? 3.8 : 4.6) : compact ? 2.5 : 3.2}
                    fill="var(--vk-raised)"
                    stroke={color}
                    strokeWidth={isSel ? 2.4 : 1.8}
                  />
                </>
              )}
              {interactive && (
                <rect
                  x={pt.x - chartW / Math.max(2, n * 2)}
                  y={0}
                  width={chartW / Math.max(1, n)}
                  height={vbH}
                  fill="transparent"
                  className="cursor-pointer"
                  onMouseEnter={() => setSelected(i)}
                  onClick={() => setSelected(i)}
                />
              )}
            </g>
          );
        })}
      </svg>

      {labels.length > 0 && (
        <div
          className={`flex justify-between mt-1.5 text-[10px] ${
            labels.length <= 10 ? "grid" : ""
          }`}
          style={
            labels.length <= 10
              ? { gridTemplateColumns: `repeat(${labels.length}, minmax(0, 1fr))` }
              : undefined
          }
        >
          {tickIndices.map((idx) => {
            const isHi = idx === activeIdx;
            return (
              <div
                key={idx}
                className={labels.length <= 10 ? "text-center truncate" : ""}
                style={{
                  color: isHi ? "var(--vk-ink)" : "var(--vk-ink-3)",
                  fontWeight: isHi ? 700 : 400,
                }}
              >
                {labels[idx]}
              </div>
            );
          })}
        </div>
      )}
    </div>
  );
}

export interface SeriesSpec {
  label: string;
  values: number[];
  color: string;
}

export function MultiLineAreaChart({
  series,
  labels,
  height = 175,
  valueFormatter = (v) => String(Math.round(v)),
}: {
  series: SeriesSpec[];
  labels: string[];
  height?: number;
  valueFormatter?: (v: number) => string;
}) {
  const baseGradId = useId();
  const n = labels.length;
  const lastActive = (() => {
    for (let i = n - 1; i >= 0; i--) {
      if (series.some((s) => (s.values[i] ?? 0) > 0)) return i;
    }
    return Math.max(0, n - 1);
  })();
  const [selected, setSelected] = useState<number>(lastActive);
  const activeIdx = Math.min(selected, Math.max(0, n - 1));

  const vbW = 540;
  const vbH = height;
  const padX = 16;
  const padTop = 14;
  const padBottom = 10;
  const chartW = vbW - padX * 2;
  const chartH = vbH - padTop - padBottom;
  const baselineY = padTop + chartH;

  const rawMax = Math.max(0, ...series.flatMap((s) => s.values));
  const yMax = rawMax <= 0 ? 1 : rawMax * 1.15;
  const dense = n > 10;

  const tickIndices =
    n <= 8
      ? labels.map((_, i) => i)
      : Array.from(
          new Set([0, Math.floor(n / 4), Math.floor(n / 2), Math.floor((n * 3) / 4), n - 1]),
        );

  return (
    <div className="w-full select-none space-y-2">
      {/* Legend + active readout bar */}
      <div className="flex flex-wrap items-center justify-between gap-2 text-xs">
        <div className="flex items-center gap-3">
          {series.map((s) => (
            <span key={s.label} className="inline-flex items-center gap-1.5 font-medium" style={{ color: "var(--vk-ink-2)" }}>
              <span className="w-2.5 h-2.5 rounded-full" style={{ background: s.color }} />
              {s.label}
            </span>
          ))}
        </div>
        {n > 0 && (
          <div
            className="inline-flex flex-wrap items-center gap-3 px-3 py-1 rounded-full text-[11px] font-semibold"
            style={{ background: "var(--vk-surface)", border: "1px solid var(--vk-border)" }}
          >
            <span>{labels[activeIdx]}</span>
            {series.map((s) => (
              <span key={s.label} style={{ color: s.color }}>
                {s.label}: {valueFormatter(s.values[activeIdx] ?? 0)}
              </span>
            ))}
          </div>
        )}
      </div>

      <div className="relative">
        <svg viewBox={`0 0 ${vbW} ${vbH}`} className="w-full block overflow-visible" style={{ height }}>
          <defs>
            {series.map((s, si) => (
              <linearGradient key={s.label} id={`${baseGradId}-${si}`} x1="0" y1="0" x2="0" y2="1">
                <stop offset="0%" stopColor={s.color} stopOpacity="0.22" />
                <stop offset="100%" stopColor={s.color} stopOpacity="0.01" />
              </linearGradient>
            ))}
          </defs>

          {[0, 0.33, 0.66, 1].map((f, idx) => (
            <line
              key={idx}
              x1={padX}
              y1={padTop + chartH * f}
              x2={vbW - padX}
              y2={padTop + chartH * f}
              stroke="var(--vk-border)"
              strokeWidth={1}
            />
          ))}

          {n > 0 && (
            <line
              x1={n === 1 ? vbW / 2 : padX + (activeIdx * chartW) / (n - 1)}
              y1={padTop}
              x2={n === 1 ? vbW / 2 : padX + (activeIdx * chartW) / (n - 1)}
              y2={baselineY}
              stroke="var(--vk-ink-3)"
              strokeOpacity={0.35}
              strokeWidth={1}
              strokeDasharray="4 4"
            />
          )}

          {series.map((s, si) => {
            const pts: Point[] = labels.map((_, i) => ({
              x: n <= 1 ? vbW / 2 : padX + (i * chartW) / (n - 1),
              y: baselineY - (Math.max(0, s.values[i] ?? 0) / yMax) * chartH,
            }));
            const curve = buildSmoothPath(pts, padTop, baselineY);
            const area =
              pts.length >= 2
                ? `${curve} L ${pts[pts.length - 1].x.toFixed(1)} ${baselineY.toFixed(1)} L ${pts[0].x.toFixed(1)} ${baselineY.toFixed(1)} Z`
                : "";
            return (
              <g key={s.label}>
                {area && <path d={area} fill={`url(#${baseGradId}-${si})`} />}
                {curve && (
                  <path
                    d={curve}
                    fill="none"
                    stroke={s.color}
                    strokeWidth={2.5}
                    strokeLinecap="round"
                    strokeLinejoin="round"
                  />
                )}
                {pts.map((pt, i) => {
                  const isSel = i === activeIdx;
                  if (dense && !isSel) return null;
                  return (
                    <g key={i}>
                      {isSel && <circle cx={pt.x} cy={pt.y} r={7.5} fill={s.color} fillOpacity={0.2} />}
                      <circle
                        cx={pt.x}
                        cy={pt.y}
                        r={isSel ? 4.4 : 3}
                        fill="var(--vk-raised)"
                        stroke={s.color}
                        strokeWidth={isSel ? 2.3 : 1.7}
                      />
                    </g>
                  );
                })}
              </g>
            );
          })}

          {/* Hover/click hit columns */}
          {labels.map((_, i) => {
            const x = n <= 1 ? vbW / 2 : padX + (i * chartW) / (n - 1);
            const slotW = chartW / Math.max(1, n);
            return (
              <rect
                key={i}
                x={x - slotW / 2}
                y={0}
                width={slotW}
                height={vbH}
                fill="transparent"
                className="cursor-pointer"
                onMouseEnter={() => setSelected(i)}
                onClick={() => setSelected(i)}
              />
            );
          })}
        </svg>

        {rawMax > 0 && (
          <div className="absolute top-0 left-3 text-[10px] pointer-events-none" style={{ color: "var(--vk-ink-3)" }}>
            {valueFormatter(rawMax)}
          </div>
        )}
      </div>

      {n > 0 && (
        <div
          className={`flex justify-between text-[10px] ${n <= 8 ? "grid" : ""}`}
          style={n <= 8 ? { gridTemplateColumns: `repeat(${n}, minmax(0, 1fr))` } : undefined}
        >
          {tickIndices.map((idx) => (
            <div
              key={idx}
              className={n <= 8 ? "text-center truncate" : ""}
              style={{
                color: idx === activeIdx ? "var(--vk-ink)" : "var(--vk-ink-3)",
                fontWeight: idx === activeIdx ? 700 : 400,
              }}
            >
              {labels[idx]}
            </div>
          ))}
        </div>
      )}
    </div>
  );
}

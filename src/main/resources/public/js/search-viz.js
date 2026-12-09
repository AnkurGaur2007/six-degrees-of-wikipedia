// Pure canvas draw functions for the search comparison. No animation state lives here:
// the caller passes levels (real per-level counters) and a 0..1 progress value.
import { mulberry32, hashString, formatInt, clamp } from "./util.js";
import { COLORS } from "./config.js";

const BFS_COLOR = COLORS.accent;
const BIDIR_COLOR = COLORS.signal;
const MAX_DOTS = 600;

function prepare(canvas) {
  if (!canvas) return null;
  const dpr = Math.min(window.devicePixelRatio || 1, 2);
  const width = canvas.clientWidth || 320;
  const height = canvas.clientHeight || 320;
  if (canvas.width !== Math.round(width * dpr) || canvas.height !== Math.round(height * dpr)) {
    canvas.width = Math.round(width * dpr);
    canvas.height = Math.round(height * dpr);
  }
  const ctx = canvas.getContext("2d");
  ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
  ctx.clearRect(0, 0, width, height);
  return { ctx, width, height };
}

function ring(ctx, cx, cy, radius, color, alpha, dashed) {
  if (radius <= 0) return;
  ctx.beginPath();
  ctx.strokeStyle = color;
  ctx.globalAlpha = alpha;
  ctx.lineWidth = dashed ? 1 : 1.4;
  ctx.setLineDash(dashed ? [3, 5] : []);
  ctx.arc(cx, cy, radius, 0, Math.PI * 2);
  ctx.stroke();
  ctx.setLineDash([]);
  ctx.globalAlpha = 1;
}

function dots(ctx, cx, cy, radius, size, color, alpha) {
  const count = Math.min(size, MAX_DOTS);
  const rand = mulberry32(hashString(`ring-${cx.toFixed(0)}-${cy.toFixed(0)}-${size}-${radius.toFixed(1)}`));
  ctx.fillStyle = color;
  ctx.globalAlpha = alpha;
  for (let i = 0; i < count; i += 1) {
    const angle = rand() * Math.PI * 2;
    const jitter = 0.88 + rand() * 0.24;
    const x = cx + Math.cos(angle) * radius * jitter;
    const y = cy + Math.sin(angle) * radius * jitter;
    ctx.beginPath();
    ctx.arc(x, y, 1.4, 0, Math.PI * 2);
    ctx.fill();
  }
  ctx.globalAlpha = 1;
}

function label(ctx, x, y, text, color) {
  ctx.fillStyle = color;
  ctx.font = "10px 'JetBrains Mono', ui-monospace, monospace";
  ctx.globalAlpha = 0.9;
  ctx.fillText(text, x, y);
  ctx.globalAlpha = 1;
}

// Plain BFS: concentric rings around one centre, one ring per expanded level.
export function renderBfs(canvas, levels, progress) {
  const surface = prepare(canvas);
  if (!surface || !levels || !levels.length) return;
  const { ctx, width, height } = surface;
  const cx = width / 2;
  const cy = height / 2;
  const maxRadius = Math.min(width, height) * 0.44;
  const step = maxRadius / Math.max(1, levels.length);
  const shown = progress * levels.length;

  ctx.beginPath();
  ctx.fillStyle = BFS_COLOR;
  ctx.arc(cx, cy, 3.5, 0, Math.PI * 2);
  ctx.fill();

  let total = 0;
  levels.forEach((level, index) => {
    const reveal = clamp(shown - index, 0, 1);
    if (reveal <= 0) return;
    total += level.frontierSize || 0;
    const radius = step * (index + 1) * reveal;
    const alpha = 0.14 + 0.5 * (index / levels.length);
    ring(ctx, cx, cy, radius, BFS_COLOR, alpha * reveal, false);
    dots(ctx, cx, cy, radius, (level.frontierSize || 0) * reveal, BFS_COLOR, 0.75 * reveal);
    if (reveal > 0.9) {
      label(ctx, cx + radius * 0.7, cy - radius * 0.7, formatInt(level.frontierSize), BFS_COLOR);
    }
  });

  label(ctx, 12, height - 14, `BFS  LEVELS ${levels.length}  FRONTIER SUM ${formatInt(total)}`, BFS_COLOR);
}

// Bidirectional: rings grow from both ends; the meeting point flashes at the end.
export function renderBidir(canvas, levels, progress) {
  const surface = prepare(canvas);
  if (!surface || !levels || !levels.length) return;
  const { ctx, width, height } = surface;
  const left = { x: width * 0.22, y: height / 2 };
  const right = { x: width * 0.78, y: height / 2 };
  const maxRadius = Math.min(width * 0.24, height * 0.42);

  const forward = levels.filter((level) => level.side === "F");
  const backward = levels.filter((level) => level.side === "B");
  const maxLevels = Math.max(1, Math.max(forward.length, backward.length));
  const step = maxRadius / maxLevels;
  const shown = progress * maxLevels;

  [left, right].forEach((center) => {
    ctx.beginPath();
    ctx.fillStyle = BIDIR_COLOR;
    ctx.arc(center.x, center.y, 3.5, 0, Math.PI * 2);
    ctx.fill();
  });

  const paint = (center, list, direction) => {
    list.forEach((level, index) => {
      const reveal = clamp(shown - index, 0, 1);
      if (reveal <= 0) return;
      const radius = step * (index + 1) * reveal;
      const alpha = 0.14 + 0.45 * (index / maxLevels);
      ring(ctx, center.x, center.y, radius, BIDIR_COLOR, alpha * reveal, index % 2 === 1);
      dots(ctx, center.x, center.y, radius, (level.frontierSize || 0) * reveal, BIDIR_COLOR, 0.7 * reveal);
      if (reveal > 0.9) {
        label(
          ctx,
          center.x + direction * radius * 0.62,
          center.y - radius * 0.72,
          formatInt(level.frontierSize),
          BIDIR_COLOR
        );
      }
    });
  };

  paint(left, forward, 1);
  paint(right, backward, -1);

  if (progress > 0.96) {
    const mid = { x: width / 2, y: height / 2 };
    const pulse = 1 - (progress - 0.96) / 0.04;
    ctx.beginPath();
    ctx.strokeStyle = BIDIR_COLOR;
    ctx.globalAlpha = 0.9 * pulse;
    ctx.lineWidth = 2;
    ctx.arc(mid.x, mid.y, 8 + 26 * (1 - pulse), 0, Math.PI * 2);
    ctx.stroke();
    ctx.globalAlpha = 1;
    label(ctx, mid.x - 26, mid.y - 18, "MEETING", BIDIR_COLOR);
  }

  label(
    ctx,
    12,
    height - 14,
    `BIDIR  LEVELS ${forward.length}+${backward.length}  FRONTIERS ${forward.map((l) => l.frontierSize).join("/")} | ${backward
      .map((l) => l.frontierSize)
      .join("/")}`,
    BIDIR_COLOR
  );
}

export function renderSearch(canvas, levels, progress, mode) {
  if (mode === "bidir") renderBidir(canvas, levels, progress);
  else renderBfs(canvas, levels, progress);
}

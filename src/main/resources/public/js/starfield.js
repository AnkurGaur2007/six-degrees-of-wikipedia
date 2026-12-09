// DECORATIVE: a cylindrical tunnel of points, seeded from the graph name. It is NOT
// the real graph layout and carries no data; the real numbers live in the HUD and scenes.
import { gsap, onProgress, reduced } from "./engine.js";
import { mulberry32, hashString, clamp, lerp } from "./util.js";
import { STARFIELD, COLORS } from "./config.js";

const state = {
  canvas: null,
  ctx: null,
  points: [],
  edges: [],
  camera: 0,
  target: 0,
  dpr: 1,
  width: 0,
  height: 0,
  fov: 0,
  paused: false,
  highlight: null,
  themePause: false,
  raf: null,
};

const WARM = [255, 77, 28];
const COOL = [61, 232, 208];

function mixColor(t) {
  const r = Math.round(lerp(WARM[0], COOL[0], t));
  const g = Math.round(lerp(WARM[1], COOL[1], t));
  const b = Math.round(lerp(WARM[2], COOL[2], t));
  return `${r},${g},${b}`;
}

function build(seedText) {
  const mobile = window.matchMedia("(max-width: 900px)").matches;
  const count = mobile ? STARFIELD.pointsMobile : STARFIELD.points;
  const rand = mulberry32(hashString(seedText));
  const depth = STARFIELD.depth;
  const points = [];
  for (let i = 0; i < count; i += 1) {
    const angle = rand() * Math.PI * 2;
    const radius = Math.sqrt(rand()) * 0.92;
    points.push({
      x: Math.cos(angle) * radius,
      y: Math.sin(angle) * radius,
      z: rand() * depth,
      r: 0.6 + rand() * 1.6,
    });
  }
  const edges = [];
  const limit = Math.min(STARFIELD.edges, count * 2);
  for (let i = 0; i < limit; i += 1) {
    const a = Math.floor(rand() * count);
    const b = Math.floor(rand() * count);
    if (a === b) continue;
    if (Math.abs(points[a].z - points[b].z) > 0.15 * depth) continue;
    edges.push([a, b]);
  }
  state.points = points;
  state.edges = edges;
}

function resize() {
  const canvas = state.canvas;
  if (!canvas) return;
  const dpr = Math.min(window.devicePixelRatio || 1, 2);
  state.dpr = dpr;
  state.width = canvas.clientWidth || window.innerWidth;
  state.height = canvas.clientHeight || window.innerHeight;
  canvas.width = Math.round(state.width * dpr);
  canvas.height = Math.round(state.height * dpr);
  state.ctx = canvas.getContext("2d");
  state.ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
  state.fov = Math.max(state.width, state.height) * 0.9;
  draw(state.camera);
}

function project(point) {
  const z = point.z - state.camera;
  const depth = z <= 1 ? 1 : z;
  const scale = state.fov / depth;
  return {
    x: state.width / 2 + point.x * scale,
    y: state.height / 2 + point.y * scale,
    scale,
    depth: z,
  };
}

function draw(camera) {
  const ctx = state.ctx;
  if (!ctx) return;
  state.camera = camera;
  const progress = clamp(camera / (STARFIELD.depth - 1), 0, 1);
  const tint = mixColor(progress);
  ctx.clearRect(0, 0, state.width, state.height);

  ctx.globalCompositeOperation = "lighter";
  ctx.lineWidth = 1;
  for (const [a, b] of state.edges) {
    const pa = project(state.points[a]);
    const pb = project(state.points[b]);
    if (pa.depth < 6 || pb.depth < 6) continue;
    if (pa.scale < 1 || pb.scale < 1) continue;
    const alpha = clamp((1 - Math.min(pa.depth, pb.depth) / STARFIELD.depth) * 0.22, 0, 0.22);
    ctx.strokeStyle = `rgba(${tint},${alpha.toFixed(3)})`;
    ctx.beginPath();
    ctx.moveTo(pa.x, pa.y);
    ctx.lineTo(pb.x, pb.y);
    ctx.stroke();
  }

  for (const point of state.points) {
    const p = project(point);
    if (p.depth < 4 || p.depth > STARFIELD.depth) continue;
    const radius = clamp(point.r * p.scale * 0.0016, 0.4, 2.6);
    const alpha = clamp((1 - p.depth / STARFIELD.depth) * 0.85, 0.05, 0.85);
    ctx.fillStyle = `rgba(${tint},${alpha.toFixed(3)})`;
    ctx.beginPath();
    ctx.arc(p.x, p.y, radius, 0, Math.PI * 2);
    ctx.fill();
  }

  if (state.highlight) {
    const { started, route, duration } = state.highlight;
    const t = (performance.now() - started) / duration;
    if (t > 1) {
      state.highlight = null;
    } else {
      ctx.lineWidth = 2;
      ctx.strokeStyle = `rgba(61,232,208,${(0.8 * (1 - t)).toFixed(3)})`;
      ctx.beginPath();
      let first = true;
      for (const node of route) {
        const p = project(node);
        if (first) {
          ctx.moveTo(p.x, p.y);
          first = false;
        } else {
          ctx.lineTo(p.x, p.y);
        }
      }
      ctx.stroke();
      const pulseIndex = t * (route.length - 1);
      const base = route[Math.floor(pulseIndex)];
      const p = project(base);
      ctx.fillStyle = "rgba(255,255,255,0.95)";
      ctx.beginPath();
      ctx.arc(p.x, p.y, 4.2, 0, Math.PI * 2);
      ctx.fill();
    }
  }
  ctx.globalCompositeOperation = "source-over";
}

function themeCoverage() {
  // Pause the tunnel while the paper premise section fills the viewport.
  let paper = 0;
  document.querySelectorAll(".scene--premise").forEach((section) => {
    const box = section.getBoundingClientRect();
    const visible = Math.min(box.bottom, window.innerHeight) - Math.max(box.top, 0);
    if (visible > 0) paper += visible;
  });
  return paper / window.innerHeight;
}

function loop() {
  const visible = !document.hidden && !state.themePause;
  if (visible) {
    state.themePause = themeCoverage() > 0.95;
  } else {
    state.themePause = themeCoverage() > 0.95;
  }
  if (!document.hidden && !state.themePause) {
    state.camera += (state.target - state.camera) * 0.12;
    draw(state.camera);
  }
}

export function initStarfield({ seedText = "sixdegrees" } = {}) {
  state.canvas = document.getElementById("starfield");
  if (!state.canvas) return null;
  build(seedText);
  resize();
  window.addEventListener("resize", resize, { passive: true });

  onProgress(({ progress }) => {
    state.target = progress * (STARFIELD.depth - 1);
  });

  if (reduced) {
    state.target = 0;
    state.camera = 0;
    draw(0);
    return { highlightPath };
  }

  if (gsap) gsap.ticker.add(loop);
  document.addEventListener("visibilitychange", () => {
    if (!document.hidden) draw(state.camera);
  });
  return { highlightPath };
}

// Called with a real hop count after a solve: draws a glowing route plus a 3 s pulse.
export function highlightPath(count) {
  if (!state.points.length) return;
  const hops = clamp(Math.round(count) || 1, 1, 12);
  const route = [];
  let seed = hashString(`route-${hops}-${Date.now() % 100000}`);
  const rand = mulberry32(seed);
  let angle = rand() * Math.PI * 2;
  const zStart = state.camera + 60;
  const span = Math.min(180, 22 * hops);
  for (let i = 0; i <= hops; i += 1) {
    angle += 0.6 + rand() * 0.5;
    const radius = 0.15 + 0.55 * (i / (hops + 1)) + rand() * 0.1;
    route.push({
      x: Math.cos(angle) * radius,
      y: Math.sin(angle) * radius,
      z: zStart + (span * i) / hops,
      r: 1,
    });
  }
  state.highlight = { started: performance.now(), route, duration: 3000 };
  if (reduced) draw(state.camera);
}

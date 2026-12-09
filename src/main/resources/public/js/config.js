// Design tokens and copy shared by every module. Values mirror tokens.css.
export const APP_NAME = "Six Degrees";
export const APP_SUBTITLE = "of Wikipedia";
export const FPS = 24;
export const TOTAL_FRAMES = 240;

export const COLORS = {
  ink: "#07080a",
  paper: "#efe9dc",
  paperInk: "#15130f",
  accent: "#ff4d1c",
  signal: "#3de8d0",
  rec: "#ff2d2d",
  dim: "rgba(239,233,220,0.55)",
};

// How far each pinned scene runs, in percent of the viewport height. Lower = less scrolling for the same animation.
export const PIN = {
  hero: 120,
  twoWays: 120,
};

// Sections in reading order, top to bottom.
export const SCENES = [
  { id: "hero", label: "INTRO" },
  { id: "premise", label: "PREMISE" },
  { id: "slate", label: "SLATE" },
  { id: "two-ways", label: "TWO WAYS" },
  { id: "fin", label: "FIN" },
];

// Badge copy per /api/info.source. MINI_DUMP and WIKIPEDIA_DUMP are real dumps,
// SYNTHETIC and TINY are generated or hand-written sample graphs.
export const SOURCE_LABELS = {
  WIKIPEDIA_DUMP: "SIMPLE ENGLISH WIKIPEDIA",
  MINI_DUMP: "MINI SAMPLE",
  SYNTHETIC: "SYNTHETIC DATA",
  TINY: "TINY TEST GRAPH",
};

export const STARFIELD = { points: 1600, pointsMobile: 800, edges: 2400, depth: 600 };

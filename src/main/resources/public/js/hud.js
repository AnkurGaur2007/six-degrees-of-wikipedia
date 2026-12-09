// Viewfinder HUD: timecode, rails, focus square.
import { gsap, onProgress, reduced } from "./engine.js";
import { el, clamp } from "./util.js";
import { FPS, SOURCE_LABELS } from "./config.js";

const dom = {};
const state = {
  pointer: { x: 0, y: 0 },
  rect: { w: 120, h: 80 },
  histogram: new Array(24).fill(0),
  started: 0,
  quick: null,
  locked: false,
  desktop: false,
};

function pad(n, size = 2) {
  return String(Math.trunc(n)).padStart(size, "0");
}

function timecode(ms) {
  const total = Math.max(0, ms);
  const seconds = Math.floor(total / 1000);
  const frames = Math.floor((total % 1000) / (1000 / FPS));
  return `${pad(seconds / 3600)}:${pad((seconds % 3600) / 60)}:${pad(seconds % 60)}:${pad(frames)}`;
}

function centerRest() {
  const { w, h } = state.rect;
  return {
    x: (window.innerWidth - w) / 2,
    y: (window.innerHeight - h) / 2,
  };
}

function placeFocus() {
  if (!dom.focus) return;
  const rest = centerRest();
  gsap.set(dom.focus, { x: rest.x, y: rest.y, width: state.rect.w, height: state.rect.h });
}

function initFocus() {
  if (!dom.focus || !gsap) return;
  state.desktop = window.matchMedia("(min-width: 900px)").matches;
  placeFocus();
  if (!state.desktop) return;
  state.quick = {
    x: gsap.quickTo(dom.focus, "x", { duration: 0.55, ease: "power3" }),
    y: gsap.quickTo(dom.focus, "y", { duration: 0.55, ease: "power3" }),
    w: gsap.quickTo(dom.focus, "width", { duration: 0.35, ease: "power3" }),
    h: gsap.quickTo(dom.focus, "height", { duration: 0.35, ease: "power3" }),
  };

  window.addEventListener(
    "pointermove",
    (event) => {
      if (event.pointerType !== "mouse") return;
      state.pointer = { x: event.clientX, y: event.clientY };
      if (dom.horizon) {
        const tilt = clamp((event.clientX / window.innerWidth - 0.5) * 3, -1.5, 1.5);
        dom.horizon.style.setProperty("--tilt", `${tilt.toFixed(2)}deg`);
      }
      if (state.locked) return;
      state.quick.w(state.rect.w);
      state.quick.h(state.rect.h);
      state.quick.x(event.clientX - state.rect.w / 2);
      state.quick.y(event.clientY - state.rect.h / 2);
    },
    { passive: true }
  );

  const interactive = "a, button, input, select, summary, [data-focusable]";
  document.addEventListener(
    "pointerover",
    (event) => {
      const target = event.target instanceof Element ? event.target.closest(interactive) : null;
      if (!target) return;
      const box = target.getBoundingClientRect();
      state.locked = true;
      dom.focus.classList.add("is-locked");
      state.quick.w(box.width + 24);
      state.quick.h(box.height + 18);
      state.quick.x(box.left - 12);
      state.quick.y(box.top - 9);
    },
    { passive: true }
  );

  document.addEventListener(
    "pointerout",
    (event) => {
      const target = event.target instanceof Element ? event.target.closest(interactive) : null;
      if (!target) return;
      state.locked = false;
      dom.focus.classList.remove("is-locked");
    },
    { passive: true }
  );

  window.addEventListener("resize", placeFocus, { passive: true });
}

export function initHud(info) {
  dom.root = document.getElementById("hud");
  if (!dom.root) return;
  dom.timecode = document.getElementById("hud-timecode");
  dom.badge = document.getElementById("hud-badge");
  dom.hist = document.getElementById("hud-hist");
  dom.ruler = document.querySelector(".hud__rail--left");
  dom.focus = document.getElementById("hud-focus");
  dom.horizon = document.getElementById("hud-horizon");

  if (dom.badge) {
    dom.badge.textContent = SOURCE_LABELS[info.source] || String(info.source || "DATA").replace(/_/g, " ");
  }
  if (dom.hist) {
    dom.hist.textContent = "";
    for (let i = 0; i < state.histogram.length; i += 1) {
      const bar = el("span");
      bar.style.setProperty("--h", "0");
      dom.hist.appendChild(bar);
    }
  }

  initFocus();
  state.started = performance.now();

  // Timecode runs at FPS regardless of display refresh.
  let last = 0;
  if (gsap) {
    gsap.ticker.add(() => {
      if (document.hidden) return;
      const now = performance.now();
      if (now - last < 1000 / FPS - 1) return;
      last = now;
      if (dom.timecode) dom.timecode.textContent = timecode(now - state.started);
    });
  }

  onProgress(({ progress, velocity }) => {
    if (dom.ruler) dom.ruler.style.setProperty("--hud-progress", progress.toFixed(4));
    if (!dom.hist) return;
    state.histogram.push(clamp(Math.abs(velocity) / 60, 0, 1));
    state.histogram.shift();
    const bars = dom.hist.children;
    for (let i = 0; i < bars.length && i < state.histogram.length; i += 1) {
      bars[i].style.setProperty("--h", state.histogram[i].toFixed(3));
    }
  });

  if (gsap && !reduced) {
    gsap.from(dom.root.querySelectorAll(".hud__bracket"), {
      opacity: 0,
      scale: 0.6,
      duration: 0.8,
      ease: "expo.out",
      stagger: 0.06,
      delay: 0.1,
    });
    gsap.from(
      [dom.timecode].filter(Boolean),
      { opacity: 0, y: 8, duration: 0.7, ease: "power2.out", stagger: 0.05, delay: 0.2 }
    );
  }
}

export function setSolving(active) {
  document.body.classList.toggle("is-solving", Boolean(active));
}

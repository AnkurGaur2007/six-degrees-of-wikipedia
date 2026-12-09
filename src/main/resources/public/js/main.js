// Boot: engine -> fonts -> info/showcase (preloader) -> HUD -> starfield -> scenes -> solver.
import { initEngine, refresh, reduced, gsap } from "./engine.js";
import { getInfo, getShowcase } from "./api.js";
import { initHud } from "./hud.js";
import { initStarfield, highlightPath } from "./starfield.js";
import { initScenes } from "./scenes.js";
import { initSolver } from "./solver-ui.js";

const preloader = document.getElementById("preloader");
const counter = document.getElementById("preloader-counter");
const status = document.getElementById("preloader-status");
const errorBox = document.getElementById("preloader-error");
const retry = document.getElementById("preloader-retry");

let skipped = false;
let finished = false;

function pad3(value) {
  return String(Math.round(value)).padStart(3, "0");
}

function watchSkip() {
  const skip = () => {
    skipped = true;
    hidePreloader();
  };
  preloader.addEventListener("click", skip);
  document.addEventListener("keydown", skip, { once: true });
}

function hidePreloader() {
  if (!preloader || finished) return;
  finished = true;
  if (gsap && !reduced) {
    gsap.to(preloader, {
      opacity: 0,
      clipPath: "inset(50% 0% 50% 0%)",
      duration: 0.6,
      ease: "expo.inOut",
      onComplete: () => {
        preloader.hidden = true;
      },
    });
  } else {
    preloader.hidden = true;
  }
}

function showError(error) {
  if (status) status.hidden = true;
  if (counter) counter.textContent = "ERR";
  if (errorBox) {
    errorBox.hidden = false;
    const code = error && error.code ? ` (${error.code})` : "";
    errorBox.textContent = `Could not load the graph: ${(error && error.message) || "unknown error"}${code}. Start the server with \`serve --graph <file>\` and retry.`;
  }
  if (retry) retry.hidden = false;
}

function startCounter() {
  if (!counter) return null;
  if (reduced) {
    counter.textContent = "045";
    return null;
  }
  const state = { v: 0 };
  const write = () => {
    counter.textContent = pad3(state.v);
  };
  write();
  return gsap.to(state, { v: 88, duration: 1.4, ease: "power2.out", onUpdate: write });
}

async function boot() {
  initEngine();
  watchSkip();
  const tween = startCounter();
  const started = performance.now();

  if (document.fonts && document.fonts.ready) {
    try {
      await document.fonts.ready;
    } catch (error) {
      /* a font failure must never block the page */
    }
  }

  // The graph is required; the showcase is an extra, so a failure there
  // must not hide a page that could still solve pairs.
  let info;
  try {
    info = await getInfo();
  } catch (error) {
    if (retry) {
      retry.addEventListener("click", () => window.location.reload());
    }
    showError(error);
    return;
  }
  const showcase = await getShowcase().catch(() => null);
  const data = { info, showcase };

  const elapsed = performance.now() - started;
  if (elapsed < 700) await new Promise((resolve) => setTimeout(resolve, 700 - elapsed));

  if (tween) tween.kill();
  if (counter) counter.textContent = "100";
  if (status) status.textContent = "ready";

  if (!skipped) {
    await new Promise((resolve) => setTimeout(resolve, reduced ? 0 : 160));
    hidePreloader();
  }

  initHud(data.info);
  initStarfield({ seedText: data.info.name });
  initScenes({
    info: data.info,
    showcase: data.showcase,
    onReady: () => refresh(),
  });
  initSolver({
    info: data.info,
    onSolved: (distance) => {
      highlightPath(distance || 1);
      refresh();
    },
  });
  refresh();
}

boot().catch((error) => {
  console.error("[boot]", error);
  showError(error);
});

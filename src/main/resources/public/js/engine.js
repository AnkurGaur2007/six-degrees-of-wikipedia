// The only module that configures Lenis and ScrollTrigger. Everything animated is
// created inside gsap.matchMedia contexts so a settings change reverts it cleanly.
import { debounce, clamp } from "./util.js";

const gsap = window.gsap;
const ScrollTrigger = window.ScrollTrigger;
if (gsap && ScrollTrigger) gsap.registerPlugin(ScrollTrigger);
if (gsap) gsap.ticker.lagSmoothing(0);

const params = new URLSearchParams(window.location.search);
export const calm = params.get("calm") === "1";
const reducedQuery = window.matchMedia("(prefers-reduced-motion: reduce)");
export const reduced = calm || reducedQuery.matches;

export { gsap, ScrollTrigger };

let lenis = null;
let media = null;
const progressListeners = new Set();
let lastProgress = 0;
let velocity = 0;

export function initEngine() {
  if (!gsap || !ScrollTrigger) {
    console.warn("[engine] vendored GSAP is missing; running without motion");
    return;
  }

  media = gsap.matchMedia();

  if (!reduced && typeof window.Lenis === "function") {
    lenis = new window.Lenis({ lerp: 0.085, smoothWheel: true });
    lenis.on("scroll", ScrollTrigger.update);
    gsap.ticker.add((t) => lenis.raf(t * 1000));
  }

  // Global progress + velocity feed for the HUD (needs no Lenis to work).
  gsap.ticker.add(() => {
    const max = document.documentElement.scrollHeight - window.innerHeight;
    const raw = max > 0 ? clamp(window.scrollY / max, 0, 1) : 0;
    const smooth = reduced ? raw : raw;
    velocity = lenis && typeof lenis.velocity === "number" ? lenis.velocity : (smooth - lastProgress) * 2400;
    lastProgress = smooth;
    progressListeners.forEach((cb) => cb({ progress: smooth, velocity }));
  });

  // Anchor links go through Lenis; keyboard scrolling is never intercepted.
  document.addEventListener("click", (event) => {
    const link = event.target instanceof Element ? event.target.closest('a[href^="#"]') : null;
    if (!link) return;
    const id = link.getAttribute("href").slice(1);
    const target = id ? document.getElementById(id) : null;
    if (!target) return;
    event.preventDefault();
    scrollTo(target, { offset: -8 });
  });
}

export function onProgress(cb) {
  progressListeners.add(cb);
  cb({ progress: lastProgress, velocity: 0 });
  return () => progressListeners.delete(cb);
}

// Run scene animation setup inside the shared matchMedia context.
export function sceneMedia(setup) {
  if (!media || reduced) return null;
  return media.add(
    { motion: "(prefers-reduced-motion: no-preference)", desktop: "(min-width: 900px)" },
    (context) =>
      setup({
        gsap,
        ScrollTrigger,
        desktop: Boolean(context.conditions.desktop),
        motion: Boolean(context.conditions.motion),
      })
  );
}

export function refresh() {
  const run = debounce(() => {
    if (ScrollTrigger) ScrollTrigger.refresh();
  }, 200);
  run();
}

export function scrollTo(target, options = {}) {
  if (lenis) {
    lenis.scrollTo(target, { duration: 1.2, offset: options.offset || 0 });
    return;
  }
  const node = typeof target === "string" ? document.querySelector(target) : target;
  if (!node) return;
  const top = node.getBoundingClientRect().top + window.scrollY + (options.offset || 0);
  window.scrollTo({ top, behavior: reduced ? "auto" : "smooth" });
}

export function scrollToTop() {
  if (lenis) {
    lenis.scrollTo(0, { duration: 2 });
    return;
  }
  window.scrollTo({ top: 0, behavior: reduced ? "auto" : "smooth" });
}

// Small helpers: seeded random, hashing, formatting, split type, counting, debounce.

export function hashString(value) {
  let h = 2166136261;
  const text = String(value);
  for (let i = 0; i < text.length; i += 1) {
    h ^= text.charCodeAt(i);
    h = Math.imul(h, 16777619);
  }
  return h >>> 0;
}

export function mulberry32(seed) {
  let a = seed >>> 0;
  return function next() {
    a |= 0;
    a = (a + 0x6d2b79f5) | 0;
    let t = Math.imul(a ^ (a >>> 15), 1 | a);
    t = (t + Math.imul(t ^ (t >>> 7), 61 | t)) ^ t;
    return ((t ^ (t >>> 14)) >>> 0) / 4294967296;
  };
}

export function formatInt(value) {
  const n = Number(value);
  if (!Number.isFinite(n)) return "—";
  return Math.round(n).toLocaleString("en-US");
}

export function formatNumber(value, decimals = 2) {
  const n = Number(value);
  if (!Number.isFinite(n)) return "—";
  return n.toLocaleString("en-US", {
    minimumFractionDigits: decimals,
    maximumFractionDigits: decimals,
  });
}

export function debounce(fn, wait = 200) {
  let timer = 0;
  return function debounced(...args) {
    window.clearTimeout(timer);
    timer = window.setTimeout(() => fn.apply(this, args), wait);
  };
}

export function clamp(value, min, max) {
  return Math.min(max, Math.max(min, value));
}

export function lerp(a, b, t) {
  return a + (b - a) * t;
}

// Scale the logotype so one line spans the parent's content width exactly.
// clientWidth includes padding, so the padding is subtracted first; without that the
// line is fitted to a box wider than the visible column and both ends end up clipped.
export function fitText(el, { min = 16, max = 460, pad = 6 } = {}) {
  const parent = el.parentElement || document.body;
  const measure = () => {
    const style = window.getComputedStyle(parent);
    const padding = parseFloat(style.paddingLeft || 0) + parseFloat(style.paddingRight || 0);
    const available = parent.clientWidth - padding - pad;
    if (!available || available < 0) return;
    el.style.fontSize = "100px";
    const natural = el.scrollWidth || 1;
    const size = clamp((available / natural) * 100, min, max);
    el.style.fontSize = `${size}px`;
    // Glyph side bearings and rounding can still leave the line a hair too wide.
    const actual = el.scrollWidth;
    if (actual > available) {
      el.style.fontSize = `${Math.max(min, size * (available / actual))}px`;
    }
  };
  measure();
  if (typeof ResizeObserver === "function") {
    const ro = new ResizeObserver(() => measure());
    ro.observe(parent);
  }
  window.addEventListener("resize", measure, { passive: true });
  if (document.fonts && document.fonts.ready) document.fonts.ready.then(measure);
  return measure;
}

// Wrap each character in an overflow-hidden mask; the readable copy stays on aria-label.
export function splitChars(el) {
  const text = (el.dataset.text || el.textContent || "").trim();
  el.dataset.text = text;
  el.setAttribute("aria-label", text);
  el.textContent = "";
  const frag = document.createDocumentFragment();
  const chars = [];
  for (const ch of Array.from(text)) {
    const mask = document.createElement("span");
    mask.className = "split__mask";
    mask.setAttribute("aria-hidden", "true");
    const span = document.createElement("span");
    span.className = "split__char";
    span.textContent = ch === " " ? "\u00a0" : ch;
    mask.appendChild(span);
    frag.appendChild(mask);
    chars.push(span);
  }
  el.appendChild(frag);
  return chars;
}

// Wrap each word (spaces stay plain text nodes so wrapping still works).
export function splitWords(el) {
  const text = (el.dataset.text || el.textContent || "").trim();
  el.dataset.text = text;
  el.setAttribute("aria-label", text);
  el.textContent = "";
  const frag = document.createDocumentFragment();
  const words = [];
  text.split(/\s+/).forEach((word, index) => {
    const span = document.createElement("span");
    span.className = "split__word";
    span.setAttribute("aria-hidden", "true");
    span.textContent = word;
    frag.appendChild(span);
    if (index < text.split(/\s+/).length - 1) frag.appendChild(document.createTextNode(" "));
    words.push(span);
  });
  el.appendChild(frag);
  return words;
}

// GSAP tween that writes formatted numbers into textContent.
export function countTo(el, value, { duration = 1.2, decimals = 0, prefix = "", suffix = "" } = {}) {
  const gsap = window.gsap;
  const target = Number(value);
  if (!Number.isFinite(target)) {
    el.textContent = "n/a";
    return null;
  }
  if (!gsap) {
    el.textContent = `${prefix}${formatNumber(target, decimals)}${suffix}`;
    return null;
  }
  const state = { v: 0 };
  const write = () => {
    el.textContent = `${prefix}${formatNumber(state.v, decimals)}${suffix}`;
  };
  write();
  return gsap.to(state, {
    v: target,
    duration,
    ease: "power2.out",
    onUpdate: write,
    onComplete: () => {
      el.textContent = `${prefix}${formatNumber(target, decimals)}${suffix}`;
    },
  });
}

export function el(tag, className, text) {
  const node = document.createElement(tag);
  if (className) node.className = className;
  if (text !== undefined && text !== null) node.textContent = String(text);
  return node;
}

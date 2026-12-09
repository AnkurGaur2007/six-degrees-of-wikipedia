// Scene choreography: one setup per section, all scrub timelines created inside the
// shared matchMedia context, all motion limited to transform/opacity/filter/clip-path.
import { gsap, ScrollTrigger, sceneMedia, refresh, reduced } from "./engine.js";
import { fitText, splitChars, countTo, formatInt, formatNumber, clamp, el } from "./util.js";
import { APP_SUBTITLE, PIN } from "./config.js";
import { renderSearch } from "./search-viz.js";

const SET_THEME = (name) => {
  if (document.body.dataset.theme !== name) document.body.dataset.theme = name;
};

export function initScenes({ info, showcase, onReady }) {
  const logotype = document.getElementById("logotype");
  const tagline = document.getElementById("hero-tagline");
  const subline = document.getElementById("hero-subline");
  if (tagline) tagline.textContent = APP_SUBTITLE;
  if (subline) {
    subline.textContent = `${info.name} / ${formatInt(info.nodes)} articles / ${formatInt(info.edges)} links`;
  }

  const chars = logotype ? splitChars(logotype) : [];
  if (logotype) fitText(logotype);

  if (reduced) {
    document.documentElement.classList.add("is-calm");
    drawTwoWays(showcase, 1);
    if (onReady) onReady();
    return;
  }

  heroBoot(chars);
  heroScrub(chars);
  premiseScene(info);
  twoWaysScene(showcase, info);
  finScene();
  if (onReady) onReady();
}

function heroBoot(chars) {
  const gsapRef = gsap;
  if (!gsapRef || !chars.length) return;
  gsapRef.from(chars, {
    yPercent: 110,
    duration: 1.15,
    ease: "expo.out",
    stagger: 0.05,
    delay: 0.05,
  });
  gsapRef.from(
    ["#hero-tagline", "#hero-subline", ".hero__eyebrow", ".hero__cue"].filter((s) => document.querySelector(s)),
    { opacity: 0, y: 14, duration: 0.9, ease: "power2.out", stagger: 0.08, delay: 0.45 }
  );

  // Desktop pointer wave: letters lift with distance falloff from the cursor.
  const desktop = window.matchMedia("(min-width: 900px)");
  if (!desktop.matches) return;
  const movers = chars.map((char) => gsapRef.quickTo(char, "y", { duration: 0.6, ease: "power3" }));
  let tweened = false;
  window.addEventListener(
    "pointermove",
    (event) => {
      if (event.pointerType !== "mouse" || tweened) return;
      if (window.scrollY > window.innerHeight * 0.1) {
        tweened = true;
        return;
      }
      chars.forEach((char, index) => {
        const box = char.getBoundingClientRect();
        const distance = Math.abs(event.clientX - (box.left + box.width / 2));
        const falloff = clamp(1 - distance / 420, 0, 1);
        movers[index](-falloff * 22);
      });
    },
    { passive: true }
  );
}

function heroScrub(chars) {
  sceneMedia(() => {
    const even = chars.filter((_, index) => index % 2 === 0);
    const odd = chars.filter((_, index) => index % 2 === 1);
    const timeline = gsap.timeline({
      defaults: { ease: "none" },
      scrollTrigger: {
        trigger: "#hero",
        start: "top top",
        end: `+=${PIN.hero}%`,
        pin: true,
        scrub: 0.6,
        invalidateOnRefresh: true,
        onUpdate: (self) => {
          if (self.progress > 0.92) SET_THEME("paper");
          else if (self.progress < 0.5) SET_THEME("dark");
        },
      },
    });
    timeline.to(".hero__cue", { opacity: 0, duration: 0.05 }, 0);
    timeline.to([".hero__eyebrow", "#hero-tagline", "#hero-subline"], { opacity: 0, duration: 0.2 }, 0.04);
    timeline.to(even, { yPercent: -40, opacity: 0, filter: "blur(14px)", duration: 0.6, stagger: 0.012 }, 0.05);
    timeline.to(odd, { yPercent: 40, opacity: 0, filter: "blur(14px)", duration: 0.6, stagger: 0.012 }, 0.05);
    timeline.to(".letterbox__bar", { scaleY: 1, duration: 0.25 }, 0.1);
    timeline.to("#cut", { clipPath: "circle(150% at 50% 55%)", duration: 0.38 }, 0.58);
  });

  sceneMedia(() => {
    gsap.to(".letterbox__bar", {
      scaleY: 0,
      scrollTrigger: {
        trigger: "#slate",
        start: "top 90%",
        end: "top 35%",
        scrub: 0.6,
        invalidateOnRefresh: true,
      },
    });
  });
}

function premiseScene(info) {
  const heading = document.getElementById("premise-q");
  const chars = heading ? splitChars(heading) : [];
  const articles = document.getElementById("stat-articles");
  const links = document.getElementById("stat-links");
  const degree = document.getElementById("stat-degree");
  const note = document.getElementById("premise-note");
  if (note) {
    note.textContent = `${formatInt(info.nodes)} articles and ${formatInt(info.edges)} links, counted from the graph this server loaded.`;
  }

  if (reduced) {
    if (articles) articles.textContent = formatInt(info.nodes);
    if (links) links.textContent = formatInt(info.edges);
    if (degree) degree.textContent = formatNumber(info.avgOutDegree, 2);
    return;
  }

  sceneMedia(() => {
    gsap.fromTo(
      chars,
      { opacity: 0.1 },
      {
        opacity: 1,
        stagger: 0.04,
        scrollTrigger: {
          trigger: "#premise",
          start: "top 70%",
          end: "top 10%",
          scrub: 0.6,
          invalidateOnRefresh: true,
        },
      }
    );
    gsap.fromTo(
      ".premise__path",
      { strokeDashoffset: 1 },
      {
        strokeDashoffset: 0,
        scrollTrigger: {
          trigger: ".premise__stats",
          start: "top 85%",
          end: "bottom 65%",
          scrub: 0.6,
          invalidateOnRefresh: true,
        },
      }
    );
  });

  ScrollTrigger.create({
    trigger: "#premise",
    start: "top 70%",
    once: true,
    onEnter: () => {
      if (articles) countTo(articles, info.nodes, { duration: 1.6 });
      if (links) countTo(links, info.edges, { duration: 2 });
      if (degree) countTo(degree, info.avgOutDegree, { duration: 1.8, decimals: 2 });
    },
  });

  ScrollTrigger.create({
    trigger: "#premise",
    start: "top 60%",
    end: "bottom 40%",
    onEnter: () => SET_THEME("paper"),
    onEnterBack: () => SET_THEME("paper"),
    onLeave: () => SET_THEME("dark"),
    onLeaveBack: () => SET_THEME("dark"),
  });
}

function pickPair(entries) {
  if (!entries || !entries.length) return null;
  return entries.length > 1 ? entries[1] : entries[0];
}

function pairSummary(entry) {
  if (!entry) return "—";
  return `${entry.from.display} — ${entry.to.display} / DISTANCE ${entry.distance}`;
}

function speedupText(value) {
  const n = Number(value);
  if (!Number.isFinite(n) || n <= 0) return "n/a";
  return `${n.toFixed(1)}x`;
}

function drawTwoWays(showcase, progress, entryOverride) {
  const entry = entryOverride || pickPair(showcase && showcase.entries);
  if (!entry) return;
  const bfsCanvas = document.getElementById("viz-bfs");
  const bidirCanvas = document.getElementById("viz-bidir");
  renderSearch(bfsCanvas, entry.comparison.bfs.levels, progress, "bfs");
  renderSearch(bidirCanvas, entry.comparison.bidir.levels, progress, "bidir");

  const bfsTotal = entry.comparison.bfs.nodesExpanded || 0;
  const bidirTotal = entry.comparison.bidir.nodesExpanded || 0;
  const countBfs = document.getElementById("count-bfs");
  const countBidir = document.getElementById("count-bidir");
  if (countBfs) countBfs.textContent = formatInt(bfsTotal * clamp(progress, 0, 1));
  if (countBidir) countBidir.textContent = formatInt(bidirTotal * clamp(progress, 0, 1));

  const speedNodes = document.getElementById("speed-nodes");
  const speedTime = document.getElementById("speed-time");
  const pair = document.getElementById("two-pair");
  if (speedNodes && progress >= 0.99) {
    speedNodes.textContent = speedupText(entry.comparison.speedups.nodesExpanded);
    if (speedTime) {
      const time = entry.comparison.speedups.time;
      speedTime.textContent = Number.isFinite(time) ? speedupText(time) : "n/a";
    }
    if (pair) pair.textContent = pairSummary(entry);
  }
  const sr = document.getElementById("two-sr");
  if (sr && progress >= 0.99) {
    sr.textContent = `${entry.from.display} to ${entry.to.display}, distance ${entry.distance}. Standard BFS expanded ${formatInt(
      bfsTotal
    )} nodes; bidirectional BFS expanded ${formatInt(bidirTotal)} nodes, a nodes speedup of ${speedupText(
      entry.comparison.speedups.nodesExpanded
    )}.`;
  }
}

function playPair(entry, duration = 2.5) {
  const proxy = { p: 0 };
  if (!gsap) {
    drawTwoWays(null, 1, entry);
    return;
  }
  gsap.killTweensOf(proxy);
  gsap.to(proxy, {
    p: 1,
    duration: reduced ? 0.001 : duration,
    ease: "none",
    onUpdate: () => drawTwoWays(null, proxy.p, entry),
    onComplete: () => drawTwoWays(null, 1, entry),
  });
}

function twoWaysScene(showcase, info) {
  const entries = (showcase && showcase.entries) || [];
  const split = document.getElementById("two-split");
  const empty = document.getElementById("two-empty");
  const replay = document.getElementById("two-replay");
  const pair = pickPair(entries);

  if (!pair) {
    if (split) split.hidden = true;
    if (empty) {
      empty.hidden = false;
      empty.textContent =
        "This graph is too small for a showcase: run on a larger graph.";
    }
    return;
  }

  const summaryLine = document.getElementById("two-pair");
  if (summaryLine) summaryLine.textContent = pairSummary(pair);

  const sr = document.getElementById("two-sr");
  if (sr) {
    sr.textContent = `Showcase pair ${pair.from.display} to ${pair.to.display}, distance ${pair.distance}. Standard BFS expanded ${
      pair.comparison.bfs.nodesExpanded
    } nodes, bidirectional BFS expanded ${pair.comparison.bidir.nodesExpanded} nodes.`;
  }

  if (replay) {
    replay.hidden = false;
    const buttons = document.getElementById("two-replay-btns");
    if (buttons) {
      buttons.textContent = "";
      entries.forEach((entry) => {
        const button = el("button", "btn btn--shuffle", `DISTANCE ${entry.distance}`);
        button.type = "button";
        button.addEventListener("click", () => {
          playPair(entry);
          if (summaryLine) summaryLine.textContent = pairSummary(entry);
        });
        buttons.appendChild(button);
      });
    }
  }

  if (reduced) {
    drawTwoWays(showcase, 1);
    return;
  }

  sceneMedia(({ desktop }) => {
    if (desktop) {
      ScrollTrigger.create({
        trigger: "#two-ways",
        start: "top top",
        end: `+=${PIN.twoWays}%`,
        pin: true,
        scrub: 0.6,
        invalidateOnRefresh: true,
        onUpdate: (self) => drawTwoWays(showcase, self.progress),
      });
      drawTwoWays(showcase, 0);
      return;
    }
    ScrollTrigger.create({
      trigger: "#two-ways",
      start: "top 70%",
      once: true,
      onEnter: () => playPair(pair, 2.5),
    });
  });
}

function finScene() {
  document.querySelectorAll(".flip").forEach((card) => {
    card.addEventListener("click", () => {
      const open = card.getAttribute("aria-expanded") === "true";
      card.setAttribute("aria-expanded", open ? "false" : "true");
    });
  });
  const roll = document.getElementById("btn-roll");
  if (roll) {
    roll.addEventListener("click", async () => {
      const engine = await import("./engine.js");
      engine.scrollToTop();
    });
  }
  refresh();
}

// Clapperboard solver: form, suggestions, run flow, filmstrip, lab data.
import { solve, randomPair, suggest, ApiError } from "./api.js";
import { el, formatInt, formatNumber, countTo, debounce, clamp } from "./util.js";
import { gsap, refresh, reduced } from "./engine.js";
import { setSolving } from "./hud.js";

const dom = {};
let running = false;
let lastRequest = null;

const REASON_TEXT = {
  SAME_NODE: "Both inputs resolve to the same article, so the distance is 0.",
  NO_PATH: "No path exists between these articles inside the depth limit.",
  DEPTH_LIMIT: "The chain is longer than the depth limit you set.",
  FOUND: "Shortest path found by both algorithms.",
};

export function initSolver({ info, onSolved } = {}) {
  dom.form = document.getElementById("solve-form");
  if (!dom.form) return;
  dom.from = document.getElementById("f-from");
  dom.to = document.getElementById("f-to");
  dom.depth = document.getElementById("f-depth");
  dom.action = document.getElementById("btn-action");
  dom.shuffle = document.getElementById("btn-shuffle");
  dom.distance = document.getElementById("shuffle-distance");
  dom.results = document.getElementById("slate-results");
  dom.hint = document.getElementById("slate-hint");
  dom.clapper = document.getElementById("clapper-bar");
  dom.heading = document.getElementById("slate-title");
  dom.fromList = document.getElementById("sug-from");
  dom.toList = document.getElementById("sug-to");
  dom.info = info;
  dom.onSolved = onSolved;

  dom.form.addEventListener("submit", (event) => {
    event.preventDefault();
    runFromForm();
  });

  dom.shuffle.addEventListener("click", () => shufflePair());

  [dom.from, dom.to].forEach((input) => {
    const list = input === dom.from ? dom.fromList : dom.toList;
    input.addEventListener(
      "input",
      debounce(async () => {
        const value = input.value.trim();
        if (value.length < 1) return;
        try {
          const items = await suggest(value, 6);
          list.textContent = "";
          items.forEach((item) => {
            const option = document.createElement("option");
            option.value = item.canonical;
            option.label = item.aliasOf ? `${item.display} (redirect)` : item.display;
            list.appendChild(option);
          });
        } catch (error) {
          /* suggestions are a convenience; a failed lookup never blocks a solve */
        }
      }, 200)
    );
  });

  magneticAction();

  if (dom.from && dom.to) {
    const start = new URLSearchParams(window.location.search);
    if (start.get("from")) dom.from.value = start.get("from");
    if (start.get("to")) dom.to.value = start.get("to");
    const depth = parseInt(start.get("depth"), 10);
    if (Number.isFinite(depth)) dom.depth.value = String(clamp(depth, 1, 20));
    // A shared link carries the pair, so the page solves it on load.
    if (start.get("from") && start.get("to")) runFromForm();
  }
}

// The pair lives in the URL, so a reload or a shared link shows the same chain.
function syncUrl(body) {
  const params = new URLSearchParams(window.location.search);
  params.set("from", body.from);
  params.set("to", body.to);
  params.set("depth", String(body.maxDepth));
  window.history.replaceState(null, "", `${window.location.pathname}?${params.toString()}${window.location.hash}`);
}

function magneticAction() {
  if (reduced || !gsap || !window.matchMedia("(min-width: 900px)").matches) return;
  const moveX = gsap.quickTo(dom.action, "x", { duration: 0.4, ease: "power3" });
  const moveY = gsap.quickTo(dom.action, "y", { duration: 0.4, ease: "power3" });
  dom.action.addEventListener("pointermove", (event) => {
    const box = dom.action.getBoundingClientRect();
    moveX((event.clientX - (box.left + box.width / 2)) * 0.18);
    moveY((event.clientY - (box.top + box.height / 2)) * 0.3);
  });
  dom.action.addEventListener("pointerleave", () => {
    moveX(0);
    moveY(0);
  });
}

function clap() {
  if (!dom.clapper || reduced || !gsap) return;
  gsap.fromTo(dom.clapper, { rotate: -12 }, { rotate: 0, duration: 0.35, ease: "power2.out" });
  gsap.to(dom.clapper, { rotate: -12, duration: 0.35, delay: 0.4, ease: "power2.in" });
}

function setHint(text, isError = false) {
  if (!dom.hint) return;
  dom.hint.textContent = text;
  dom.hint.classList.toggle("is-error", Boolean(isError));
}

async function shufflePair() {
  if (running) return;
  const distance = dom.distance ? dom.distance.value : "any";
  setHint("Looking for a random pair…");
  try {
    const pair = await randomPair(distance);
    dom.from.value = pair.from.canonical;
    dom.to.value = pair.to.canonical;
    setHint(`Random pair at distance ${pair.distance}.`);
    runFromForm();
  } catch (error) {
    if (error instanceof ApiError && error.code === "NO_PAIR_FOUND") {
      setHint("No pair found at that distance in this graph. Try another distance.", true);
      return;
    }
    setHint(error.message || "Could not pick a random pair.", true);
  }
}

function readForm() {
  const from = dom.from.value.trim();
  const to = dom.to.value.trim();
  const depth = clamp(parseInt(dom.depth.value, 10) || 12, 1, 20);
  return { from, to, depth };
}

function runFromForm() {
  const { from, to, depth } = readForm();
  if (!from || !to) {
    setHint("Both FROM and TO need an article title or a /wiki/ URL.", true);
    (from ? dom.to : dom.from).focus();
    return;
  }
  clap();
  runSolve({ from, to, maxDepth: depth, repeats: 5 });
}

async function runSolve(body) {
  if (running) return;
  running = true;
  lastRequest = body;
  setSolving(true);
  dom.action.disabled = true;
  showLoading();

  try {
    const result = await solve(body);
    renderResult(result);
    syncUrl(body);
    setHint("Solved. The numbers sit on top, the filmstrip holds every hop.");
    if (dom.onSolved) dom.onSolved(result.distance || 0);
  } catch (error) {
    renderError(error);
  } finally {
    running = false;
    dom.action.disabled = false;
    setSolving(false);
    refresh();
  }
}

function speedupLabel(value) {
  const n = Number(value);
  return Number.isFinite(n) && n > 0 ? `x${n.toFixed(1)}` : "n/a";
}

function showLoading() {
  dom.results.hidden = false;
  dom.results.textContent = "";
  const wrap = el("p", "loading");
  wrap.appendChild(el("span", "loading__dot"));
  wrap.appendChild(el("span", null, "SOLVING — BOTH ALGORITHMS RUNNING"));
  dom.results.appendChild(wrap);
}

function renderError(error) {
  dom.results.hidden = false;
  dom.results.textContent = "";
  const box = el("div", "result");
  const head = el("div", "result__head");
  const title = el("h3", "result__title", "That run did not finish");
  title.setAttribute("tabindex", "-1");
  title.id = "result-heading";
  head.appendChild(title);
  box.appendChild(head);

  const message = el("p", "result__warn");
  message.setAttribute("role", "alert");

  if (!(error instanceof ApiError)) {
    message.textContent = "Something went wrong in the page while reading the answer.";
    box.appendChild(message);
  } else if (error.code === "ARTICLE_NOT_FOUND") {
    const field = error.details && error.details.field === "to" ? "to" : "from";
    message.textContent = `No article matches that ${field.toUpperCase()} input. ${
      error.details && error.details.suggestions && error.details.suggestions.length
        ? "Pick one of the suggestions:"
        : "Try another spelling or a /wiki/ URL."
    }`;
    box.appendChild(message);
    const chips = el("div", "chips");
    ((error.details && error.details.suggestions) || []).forEach((item) => {
      const chip = el("button", "chip", item.display);
      chip.type = "button";
      chip.addEventListener("click", () => {
        const input = field === "to" ? dom.to : dom.from;
        input.value = item.canonical;
        input.focus();
        setHint(`${item.canonical} filled in. Press ACTION to run it.`);
      });
      chips.appendChild(chip);
    });
    box.appendChild(chips);
  } else if (error.code === "VALIDATION_FAILED") {
    const fields = (error.details && error.details.fields) || [];
    message.textContent = `The server rejected the input${fields.length ? ` (${fields.join(", ")})` : ""}: ${
      error.message
    }`;
    box.appendChild(message);
  } else if (error.code === "BUSY") {
    message.textContent = "The solver is already busy with another pair. Try again in a moment.";
    box.appendChild(message);
  } else if (error.code === "NETWORK_ERROR") {
    message.textContent = "The local server did not answer. It may have stopped.";
    box.appendChild(message);
    const retry = el("button", "btn retry", "RETRY");
    retry.type = "button";
    retry.addEventListener("click", () => lastRequest && runSolve(lastRequest));
    box.appendChild(retry);
  } else {
    message.textContent = `${error.message} (${error.code})`;
    box.appendChild(message);
  }

  dom.results.appendChild(box);
  if (title.focus) title.focus();
}

function renderResult(result) {
  const comparison = result.comparison;
  dom.results.hidden = false;
  dom.results.textContent = "";
  const box = el("div", "result");

  const found = result.reason === "FOUND";
  const head = el("div", "result__head");
  const heading = el(
    "h3",
    "result__title",
    found ? `${result.from.display} → ${result.to.display}` : REASON_TEXT[result.reason] || result.reason
  );
  heading.id = "result-heading";
  heading.setAttribute("tabindex", "-1");
  head.appendChild(heading);

  const status = el(
    "p",
    `result__status mono${found ? "" : " result__status--warn"}`,
    found
      ? `DISTANCE ${result.distance} · BFS ${formatInt(comparison.bfs.nodesExpanded)} / BIDIR ${formatInt(
          comparison.bidir.nodesExpanded
        )} NODES EXPANDED · ${speedupLabel(comparison.speedups.nodesExpanded)}`
      : `${result.reason} · BFS ${comparison.bfs.reason} / BIDIR ${comparison.bidir.reason}`
  );
  head.appendChild(status);
  box.appendChild(head);
  if (found) box.appendChild(buildTools(result));

  if (!found) {
    const note = el("p", "result__note", REASON_TEXT[result.reason] || "No path was returned.");
    box.appendChild(note);
  }

  (comparison.warnings || []).forEach((warning) => {
    const warn = el("p", "result__warn", warning);
    warn.setAttribute("role", "alert");
    box.appendChild(warn);
  });

  if (result.path && result.path.length) {
    box.appendChild(buildSummary(result));
    box.appendChild(buildStrip(result));
    if (result.alternate && result.alternate.length > 1) box.appendChild(buildAlternate(result));
  }

  box.appendChild(buildLab(result));

  dom.results.appendChild(box);

  const cards = box.querySelectorAll(".frame");
  if (cards.length && gsap && !reduced) {
    gsap.from(cards, {
      clipPath: "inset(0 100% 0 0)",
      duration: 0.6,
      ease: "expo.out",
      stagger: 0.06,
    });
    const connector = box.querySelector(".strip-connector line");
    if (connector) {
      const length = connector.getTotalLength ? connector.getTotalLength() : 1;
      connector.style.strokeDasharray = String(length);
      gsap.fromTo(
        connector,
        { strokeDashoffset: length },
        { strokeDashoffset: 0, duration: 1.1, ease: "power2.inOut", delay: 0.2 }
      );
    }
  }
  walkHops(box, result);

  if (heading.focus) heading.focus({ preventScroll: false });
  countSummary(box);
}

// One line of plain text for a message or a note: the chain, then the click count.
function buildTools(result) {
  const button = el("button", "btn btn--copy", "COPY CHAIN");
  button.type = "button";
  button.setAttribute("aria-live", "polite");
  const hops = result.path.length - 1;
  const text = `${result.path.map((hop) => hop.display).join(" → ")} — ${hops} ${hops === 1 ? "click" : "clicks"}`;
  button.addEventListener("click", async () => {
    try {
      await navigator.clipboard.writeText(text);
      button.textContent = "COPIED";
    } catch (error) {
      button.textContent = "COPY FAILED";
    }
    window.setTimeout(() => {
      button.textContent = "COPY CHAIN";
    }, 1600);
  });
  return button;
}

// A second shortest chain proves the answer is not the only one of its length.
function buildAlternate(result) {
  const wrap = el("div", "alt-chain");
  wrap.appendChild(el("p", "alt-chain__label mono", "SECOND CHAIN · SAME LENGTH"));
  wrap.appendChild(el("p", "alt-chain__path", result.alternate.map((hop) => hop.display).join(" → ")));
  return wrap;
}

// Numbers count up from zero, so the answer lands rather than just appearing.
function countSummary(box) {
  box.querySelectorAll(".summary__num").forEach((num) => {
    const target = Number(num.dataset.target);
    const decimals = Number(num.dataset.decimals) || 0;
    const suffix = num.dataset.suffix || "";
    if (!Number.isFinite(target)) {
      num.textContent = "n/a";
      return;
    }
    countTo(num, target, { duration: 1, decimals, suffix });
  });
}

// The hop walk: each frame lights up in turn while a dot travels the connector,
// so the chain reads as a route being travelled. Decorative; the frames carry the data.
function walkHops(box, result) {
  if (!result.path || !result.path.length) return;
  const frames = Array.from(box.querySelectorAll(".frame"));
  const wrap = box.querySelector(".strip-wrap");
  const dot = wrap && wrap.querySelector(".strip-dot");
  const hops = result.path.length - 1;

  if (reduced || !gsap) {
    return;
  }

  frames.forEach((frame, index) => {
    gsap.fromTo(
      frame,
      { opacity: 0.35 },
      { opacity: 1, duration: 0.25, delay: 0.35 + index * 0.22, ease: "power1.out" }
    );
  });

  if (dot) {
    dot.hidden = false;
    const travel = gsap.timeline({ delay: 0.35 });
    travel.fromTo(dot, { left: "0%" }, { left: "100%", duration: Math.max(0.6, hops * 0.22), ease: "none" });
    travel.to(dot, { opacity: 0, duration: 0.25 }, "+=0.1");
  }
}

// Headline numbers: how many clicks, how long each algorithm took, how big the win is.
function buildSummary(result) {
  const strip = el("div", "summary");
  const hops = result.path.length - 1;
  const bfsMs = result.comparison.bfs.medianNanos / 1e6;
  const bidirMs = result.comparison.bidir.medianNanos / 1e6;

  const cell = (value, suffix, label, decimals) => {
    const box = el("div", "summary__cell");
    const num = el("p", "summary__num");
    num.dataset.target = String(value);
    num.dataset.decimals = String(decimals);
    num.dataset.suffix = suffix;
    num.textContent = "0";
    box.appendChild(num);
    box.appendChild(el("p", "summary__label mono", label));
    return box;
  };

  strip.appendChild(cell(hops, hops === 1 ? " click" : " clicks", "FOUND IN"));
  strip.appendChild(cell(bidirMs, " ms", `BIDIRECTIONAL · BFS ${formatNumber(bfsMs, 3)} ms`, 3));
  strip.appendChild(cell(Number(result.comparison.speedups.nodesExpanded) || 0, "x", "FEWER NODES EXPANDED", 1));
  return strip;
}

function buildStrip(result) {
  const wrap = el("div", "strip-wrap");
  const dot = el("span", "strip-dot");
  dot.hidden = true;
  wrap.appendChild(dot);
  const svg = document.createElementNS("http://www.w3.org/2000/svg", "svg");
  svg.setAttribute("class", "strip-connector");
  svg.setAttribute("viewBox", "0 0 100 2");
  svg.setAttribute("preserveAspectRatio", "none");
  svg.setAttribute("aria-hidden", "true");
  const line = document.createElementNS("http://www.w3.org/2000/svg", "line");
  line.setAttribute("x1", "0");
  line.setAttribute("y1", "1");
  line.setAttribute("x2", "100");
  line.setAttribute("y2", "1");
  line.setAttribute("stroke", "currentColor");
  line.setAttribute("stroke-width", "1");
  svg.appendChild(line);
  wrap.appendChild(svg);

  const strip = el("div", "strip");
  const path = result.path;
  path.forEach((hop, index) => {
    const card = el("article", `frame${index === path.length - 1 ? " is-last" : ""}`);

    const top = el("p", "frame__n", `HOP ${String(index).padStart(2, "0")} / ${String(path.length - 1).padStart(2, "0")}`);
    card.appendChild(top);

    const deg = el("p", "frame__deg");
    deg.appendChild(document.createTextNode(String(index)));
    deg.appendChild(el("small", null, "DEGREE"));
    card.appendChild(deg);

    const title = el("p", "frame__title");
    if (hop.url) {
      const link = el("a", null, hop.display);
      link.href = hop.url;
      link.target = "_blank";
      link.rel = "noopener noreferrer";
      title.appendChild(link);
    } else {
      title.textContent = hop.display;
    }
    card.appendChild(title);

    if (index === 0 && result.from.viaRedirect) {
      card.appendChild(el("p", "frame__note", `redirect followed: ${result.from.viaRedirect}`));
    }
    if (index === path.length - 1 && result.to.viaRedirect) {
      card.appendChild(el("p", "frame__note", `redirect followed: ${result.to.viaRedirect}`));
    }
    strip.appendChild(card);
  });

  wrap.appendChild(strip);
  return wrap;
}

function levelTable(levels, withSide) {
  const table = el("table");
  const head = el("thead");
  const headRow = el("tr");
  const columns = withSide
    ? ["side", "level", "frontier", "edges", "new", "done"]
    : ["level", "frontier", "edges", "new", "done"];
  columns.forEach((label) => headRow.appendChild(el("th", null, label)));
  head.appendChild(headRow);
  table.appendChild(head);
  const body = el("tbody");
  levels.forEach((level) => {
    const row = el("tr");
    const cells = withSide
      ? [level.side, level.level, level.frontierSize, level.edgesScanned, level.newlyDiscovered, level.completed ? "yes" : "no"]
      : [level.level, level.frontierSize, level.edgesScanned, level.newlyDiscovered, level.completed ? "yes" : "no"];
    cells.forEach((value) => row.appendChild(el("td", null, formatInt(value))));
    body.appendChild(row);
  });
  table.appendChild(body);
  return table;
}

function buildLab(result) {
  const details = el("details", "lab lab--dark");
  details.appendChild(el("summary", "mono", "LAB DATA"));
  const body = el("div", "lab__body");
  const tables = el("div", "lab__tables");

  const bfsBlock = el("div");
  const bfsHead = el("h4", null, "STANDARD BFS");
  bfsHead.appendChild(el("span", null, ` ${formatInt(result.comparison.bfs.nodesExpanded)} nodes`));
  bfsBlock.appendChild(bfsHead);
  bfsBlock.appendChild(levelTable(result.comparison.bfs.levels || [], false));

  const bidirBlock = el("div");
  const bidirHead = el("h4", null, "BIDIRECTIONAL");
  bidirHead.appendChild(el("small", null, `${formatInt(result.comparison.bidir.nodesExpanded)} nodes`));
  bidirBlock.appendChild(bidirHead);
  bidirBlock.appendChild(levelTable(result.comparison.bidir.levels || [], true));

  tables.appendChild(bfsBlock);
  tables.appendChild(bidirBlock);
  body.appendChild(tables);

  if (result.distance !== null && result.distance !== undefined && dom.info) {
    const b = Number(dom.info.avgOutDegree) || 1;
    const d = Number(result.distance);
    const estimate = el(
      "p",
      "estimate",
      `Measurements above are real. The next figures are an ESTIMATE from the branching-factor model, not a measurement: b = ${formatNumber(
        b,
        2
      )}, d = ${d} → b^d ≈ ${formatInt(Math.pow(b, d))} nodes for plain BFS, 2·b^(d/2) ≈ ${formatInt(
        2 * Math.pow(b, d / 2)
      )} for the bidirectional search.`
    );
    body.appendChild(estimate);
  }

  details.appendChild(body);
  return details;
}

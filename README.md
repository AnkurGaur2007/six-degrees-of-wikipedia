# Six Degrees of Wikipedia

## Problem statement

Wikipedia "Six Degrees" solver. Finds the shortest link path between two articles, using bidirectional BFS to show the speedup.

## Quick start (Windows)

Double-click **`start.bat`** in this folder. It builds the jar when it is missing or older than the code (about a minute),
serves the UI on <http://127.0.0.1:8080/> and opens the page as soon as the graph is loaded. Ctrl+C in that window stops it.

- It serves `data\simplewiki.graph` when present, else `data\mini.graph`.
- `start.bat data\synth-250k.sixd` serves a specific graph; `SIXDEGREES_NO_BROWSER=1` starts it without the browser.
- Running it again while the server is up just opens the page. If the code changed since that server started, it says so and
  asks you to stop that window and run `start.bat` again, so the page never shows an older UI than the files here.

Shell commands, CLI examples and the API are in [Build and run](#build-and-run) below.

## Objectives

- Load a real Wikipedia link graph (Simple English Wikipedia, from the official SQL dumps) into memory.
- Find the shortest directed chain of links between any two articles, exactly.
- Show, with numbers, how much work bidirectional BFS saves over plain BFS on the same pair.
- Stay local: one Java process, one graph file, no database, no cloud, no external service.

## Features

- In-memory CSR graph (forward + reverse) with redirect aliases merged into their targets.
- Two exact solvers: plain level-order BFS and bidirectional BFS, both with identical counters.
- Streaming MySQL dump reader -> graph file builder (`.sql` / `.sql.gz`, new and legacy pagelinks schemas).
- Title resolution: canonical titles, redirect aliases, case-insensitive unique matches, `/wiki/` URLs, prefix suggestions.
- Single-flight comparison service with median timings and bfs/bidir speedups.
- Distance-stratified benchmark writing CSV + JSON to `results/`.
- Local JSON API (Javalin) with a strict envelope and CSP headers, plus the static UI it serves.
- `verify` command that cross-checks both solvers on random pairs (path validity, distance, found flag).
- A second shortest chain for every solved pair: each edge of the first chain is blocked in turn and a depth-limited
  BFS looks for a replacement of the same length.
- Shareable links: the pair lives in `?from=&to=&depth=`, so a reload or a pasted link solves the same pair again.

## How it works

**Graph model.** Nodes are namespace-0 articles (redirect pages are not nodes); directed edges are wiki links from
one article to another. Redirect titles become aliases of the target node, so a link that points at `USA` resolves to
`United_States`. Namespaces other than 0 (Talk, Category, User, Template, File, ...) are dropped, as are self links and
duplicate edges.

**Data pipeline.** `build` streams each dump file once: it keeps namespace-0 pages, assigns node ids in ascending page-id
order, follows redirect chains up to 5 hops, resolves pagelinks targets through `linktarget` (new schema) or the title map
(legacy schema), and writes a compact binary graph (`SIXD`, forward CSR, CRC32 footer). `GraphIO` rebuilds the reverse CSR
with one counting sort at load. Every drop reason is counted and printed.

**Plain BFS.** Level-order search over forward edges from the source; it stops the instant the target is discovered and
stops with `DEPTH_LIMIT` before expanding past `maxDepth`. Correct distances, but the frontier grows like `b^d`.

**Bidirectional BFS.** One search runs forward from the source on out-edges, one runs backward from the target on
in-edges. Each round expands the side whose frontier is smaller (ties: forward), always a *whole level*:

- because both sides only ever add whole levels, every node the forward side has discovered is at distance
  `<= levelsF` from the source, and the backward side's is at distance `<= levelsB` from the target;
- when a neighbour `v` is marked by one side and the other side has already discovered `v` (including its unexpanded
  frontier), the path through `v` has length `distF[v] + distB[v]`;
- the first such meeting is optimal: a strictly shorter path would have to be found at a smaller sum of expanded levels,
  which had already been expanded on both sides before this round;
- path reconstruction follows `parentF` back to the source, reverses it, then follows `parentB` forward to the target, so
  the meeting node appears once.

**Counters (identical for both solvers).** `nodesExpanded` = adjacency lists scanned (a node counts as soon as it is
being scanned), `edgesExamined` = adjacency entries read, `nodesDiscovered` = nodes marked visited including the seeds,
`maxFrontier` = largest frontier slice seen on either side. Timings are taken around the solve call only: one untimed
warm-up, then up to `repeats` timed runs, stop once the cumulative time passes the budget, report the median.

## Complexity

- Plain BFS: `O(V + E)` time, `O(V)` memory. In the branching-factor model it expands about `b^d` nodes, where `b` is the
  average out-degree and `d` the distance.
- Bidirectional BFS: `O(V + E)` worst case, but about `2 * b^(d/2)` nodes in the same model, because each side only has to
  reach half the depth. That is the whole win: at `b ≈ 40` and `d = 4`, `b^d ≈ 2.5M` against `2 * b^(d/2) ≈ 3.2k`.

Measured on this machine (see Actual results): SYNTHETIC `b = 39.75`, median distance `d = 4` -> `b^d = 2,497,069`,
`2*b^(d/2) = 3,160`; measured median `nodesExpanded` was 3,859 (bfs) vs 27 (bidir). WIKIPEDIA_DUMP `b = 45.56`, `d = 4`
-> `b^d = 4,309,859`, `2*b^(d/2) = 4,152`; measured 10,786 vs 13. The real graphs are far from a uniform tree, so the
measured BFS cost sits below `b^d`; the bidirectional side lands close to the `2*b^(d/2)` estimate.

## Project structure

```
start.bat                     one-click launcher: build if needed, serve, open the browser
README.md
pom.xml                       Maven build (Java 21 release, shade -> target/sixdegrees.jar)
mvnw, mvnw.cmd, .mvn/         Maven wrapper, no system Maven needed
src/main/java/com/sixdegrees/
    graph/   Graph, GraphMeta            immutable CSR graph
    io/      GraphIO, SqlDumpReader, DumpBuilder
    search/  BfsSolver, BidirectionalBfsSolver, SearchWorkspace, SolveService, stats records
    title/   TitleIndex                  normalize/resolve/suggest/urlFor
    gen/     GraphGenerator, TinyGraph, MiniDumpWriter
    bench/   Benchmark                   distance-stratified CSV/JSON output
    web/     Server                      Javalin JSON API + static file handler
    cli/     Main                        hand-written argument parser
src/main/resources/public/          the UI the server serves; no build step
  index.html                          the five-scene page
  css/                                tokens, base, hud, scenes, solver
  js/                                 main, config, api, util, engine, hud, starfield,
                                      scenes, search-viz, solver-ui
  vendor/                             gsap 3.15.1, ScrollTrigger 3.15.1, lenis 1.3.30 (unmodified)
  fonts/                              Anton 400, JetBrains Mono 400/700 (latin woff2)
data/                         graph files only: everything `--graph` accepts
samples/                      the mini wiki dump, new and legacy schema (4 + 3 small .sql files)
scripts/                      run.ps1 / run.sh (serve), sixdegrees.ps1 / sixdegrees.sh (CLI), make-zip.py,
                              needs-build.ps1 (tells start.bat when the jar is stale)
target/                       build output (target/sixdegrees.jar)
```

Three folders are not in the tree: `build` reads the raw dumps from `dumps/`, `bench` writes `results/`, and
`scripts/make-zip.py` writes `dist/sixdegrees-1.0.0.zip`.

No test files and no Git repository, by design.

## Prerequisites

Verified in this workspace:

- Java 26.0.1 (the jar is compiled with `--release 21`, so a Java 21 runtime works).
- Maven 3.10.2 through the bundled wrapper (`./mvnw`, `mvnw.cmd`); no system Maven needed.
- Runtime dependencies: jackson-databind 2.23.0, Javalin 7.3.0, slf4j-simple 2.0.20.
- Build plugins: maven-compiler-plugin 3.16.0, maven-shade-plugin 3.6.2.

## Getting the data

The dumps are the official Simple English Wikipedia `page` and `pagelinks` files (`*.sql.gz`) from the Wikimedia dump
server; `build --dump-dir` reads them. Everything also works offline:

- `make-mini-dump --out samples/mini-dump` rewrites the small but realistic four-table mini wiki that ships there (add
  `--legacy-schema` for the `samples/mini-dump-legacy` variant); build it with
  `build --dump-dir samples/mini-dump --out data/mini.graph --wiki-base-url https://simple.wikipedia.org/wiki/ --name "Mini Wiki (test dump)"`.
  This is **sample data** written by the project, not Wikipedia.
- `generate --nodes 200000 --avg-degree 40 --seed 42 --out data/synth.graph` writes a **synthetic** graph
  (clearly labelled `SYNTHETIC`; titles are `Synthetic_Article_000000`).

## Build and run

Bash:

```bash
sh ./mvnw -q -B package
java -Xmx2g -jar target/sixdegrees.jar info --graph data/simplewiki.graph
scripts/run.sh data/simplewiki.graph          # or: JAVA_OPTS="-Xmx4g" scripts/run.sh
```

PowerShell:

```powershell
.\mvnw.cmd -q -B package
java -Xmx2g -jar target\sixdegrees.jar info --graph data\simplewiki.graph
.\scripts\run.ps1 data\simplewiki.graph       # or: $env:JAVA_OPTS = "-Xmx4g"; .\scripts\run.ps1
```

JVM flags: `-Xmx2g` is enough for the 250k synthetic graph and for serving Simple English Wikipedia (136 MB used after
load); use `-Xmx3g` for building from the real dumps (the pagelinks phase is the memory peak). Add
`-Dstdout.encoding=UTF-8` on Windows to see non-ASCII titles in the console.

## CLI reference

`java -jar target/sixdegrees.jar <command> ...` (`--graph` may also come from `SIXDEGREES_GRAPH`).

| command | example |
|---|---|
| `make-tiny` | `make-tiny --out data/tiny.graph` |
| `make-mini-dump` | `make-mini-dump --out samples/mini-dump [--legacy-schema]` |
| `generate` | `generate --nodes 250000 --avg-degree 40 --seed 42 --out data/synth-250k.sixd` |
| `build` | `build --dump-dir dumps --out data/simplewiki.graph --wiki-base-url https://simple.wikipedia.org/wiki/` |
| `info` | `info --graph data/simplewiki.graph` |
| `solve` | `solve --graph data/mini.graph --from Chain_Start --to "https://simple.wikipedia.org/wiki/Zo%C3%AB" [--algo both\|bfs\|bidir] [--max-depth 12] [--repeats 5]` |
| `verify` | `verify --graph data/simplewiki.graph --pairs 2000 --seed 7` |
| `bench` | `bench --graph data/synth-250k.sixd [--pairs-per-distance 20] [--max-distance 8] [--sources 60] [--seed 1] [--repeats 5] [--warmup-pairs 30] [--random-pairs 1000] [--out results]` |
| `serve` | `serve --graph data/mini.graph [--port 8080] [--host 127.0.0.1] [--max-depth 12]` |

`solve` also accepts `--from-id`/`--to-id`, and prints the path plus bfs/bidir speedups. `--help` after any command shows
its options.

## API reference

Everything is served by `serve`; responses are `{"ok":true,"data":...}` or
`{"ok":false,"error":{"code","message","details"?}}`. All responses carry a strict CSP, `X-Content-Type-Options: nosniff`
and `Referrer-Policy: no-referrer`; `/api` responses add `Cache-Control: no-store`.

| endpoint | example |
|---|---|
| `GET /api/info` | `curl -s http://127.0.0.1:8080/api/info` -> name, source, synthetic, wikiBaseUrl, nodes, edges, avgOutDegree, maxDepthDefault, benchmarkAvailable |
| `GET /api/suggest?q=&limit=` | `curl -s "http://127.0.0.1:8080/api/suggest?q=zo&limit=3"` -> `[{"display":"Zoë","canonical":"Zoë","aliasOf":null,"inDegree":2}]` |
| `POST /api/solve` | `curl -s -X POST -H 'Content-Type: application/json' -d '{"from":"Chain_Start","to":"https://simple.wikipedia.org/wiki/Zo%C3%AB"}' http://127.0.0.1:8080/api/solve` -> from/to, comparison (counters, levels, medianNanos, runCount), speedups, distanceMatch, warnings, path, distance, reason, alternate (a second chain of the same length, or null) |
| `GET /api/random-pair?distance=` | `curl -s "http://127.0.0.1:8080/api/random-pair?distance=6"` -> `{"from":{...},"to":{...},"distance":6}` (`distance=any` also accepted) |
| `GET /api/showcase` | `curl -s http://127.0.0.1:8080/api/showcase` -> up to 3 entries at the shortest available distances, computed once with seed 7 and cached |
| `GET /api/benchmark` | `curl -s http://127.0.0.1:8080/api/benchmark` -> the `results/` summary rows as numbers plus the meta JSON |

Errors: `404 ARTICLE_NOT_FOUND` (with `details.suggestions`), `422 VALIDATION_FAILED` (with `details.fields`),
`400 MALFORMED_JSON`, `413 PAYLOAD_TOO_LARGE` (body > 4 KiB), `429 BUSY` (solve lock timeout), `404 NO_PAIR_FOUND`,
`404 NO_BENCHMARK`, `500 INTERNAL_ERROR` (generic message; details only go to the server log).

## Benchmark methodology and Actual results

Protocol (`bench`, written as the header comment of `Benchmark.java`): warm up `warmup-pairs` random pairs through both
solvers, `System.gc()`, then walk seeded random sources; for each source compute full forward distances and add one random
target per distance `1..max-distance` whose bucket is still short (never padded); for every pair run BOTH solvers on the
same pair with 1 warm-up + `repeats` timed runs and take the median; finally 1000 seeded uniform random pairs record only
the distance distribution (BIDIR, max-depth 12). Counters come from the deterministic run.

Meta (from `results/benchmark_meta_*.json`): Java 26.0.1 on Windows 11 amd64, 10 CPUs, max heap 2,147,483,648 bytes with
JVM flags `["-Xmx2g","-Dstdout.encoding=UTF-8"]` for the synthetic run and 3,221,225,472 bytes with
`["-Xmx3g","-Dstdout.encoding=UTF-8"]` for the wiki run; graph name, source, `builtAtUtc`, nodes, edges, avgOutDegree,
aliasCount, timestamp and every argument are recorded too.

### SYNTHETIC — 250,000 nodes, 9,937,969 edges (avg out-degree 39.75)

| distance | pairs | median bfs nodes | median bidir nodes | nodes speedup | time speedup |
|---|---|---|---|---|---|
| 1 | 20 | 1 | 1 | 1.00x | 0.92x |
| 2 | 20 | 9 | 2 | 4.25x | 2.23x |
| 3 | 20 | 320 | 8 | 28.13x | 26.99x |
| 4 | 20 | 3,859 | 27 | 133.48x | 208.59x |
| 5 | 20 | 56,446 | 55 | 932.92x | 622.69x |
| 6 | 20 | 231,794 | 59 | 3,846.80x | 1,955.35x |

Uniform random pairs: 1,000, no-path 0.0%, median bidir `nodesExpanded` 30. Branching model: `b = 39.75`, `d = 4`,
`b^d = 2,497,069`, `2*b^(d/2) = 3,160`, measured at d4: bfs 3,859 / bidir 27.

### WIKIPEDIA_DUMP — Simple English Wikipedia, 286,948 nodes, 13,074,316 edges (avg out-degree 45.56, dump of 02-Nov-2026)

| distance | pairs | median bfs nodes | median bidir nodes | nodes speedup | time speedup |
|---|---|---|---|---|---|
| 1 | 20 | 1 | 1 | 1.00x | 1.00x |
| 2 | 20 | 5 | 2 | 2.25x | 3.25x |
| 3 | 20 | 93 | 3 | 31.00x | 40.35x |
| 4 | 20 | 10,786 | 13 | 999.24x | 662.32x |
| 5 | 20 | 57,597 | 26 | 2,584.45x | 1,964.99x |
| 6 | 20 | 148,636 | 72 | 2,191.04x | 2,363.20x |
| 7 | 20 | 236,385 | 139 | 1,767.23x | 1,793.37x |
| 8 | 20 | 245,281 | 71 | 3,486.59x | 2,935.07x |

Uniform random pairs: 1,000, no-path 13.9%, median bidir `nodesExpanded` 16. Branching model: `b = 45.56`, `d = 4`,
`b^d = 4,309,859`, `2*b^(d/2) = 4,152`, measured at d4: bfs 10,786 / bidir 13.

What the numbers show: the speedup grows with distance because plain BFS has to open most of the reachable graph while the
bidirectional search meets in the middle and, even at distance 8, expands only 71 nodes. The measured BFS counts stay far
below `b^d` (real link graphs are not uniform trees) and the measured bidirectional counts at d4 (13 and 27 nodes) are far
below the `2*b^(d/2)` estimate, because two half-depth frontier levels already cover the meeting point on these graphs.
Time speedups follow the node counts, with the d1 row of the synthetic run (0.92x) showing pure noise at microseconds.

## Verification

All numbers below come from commands run in this workspace.

- Endpoints on `data/mini.graph`, the 250k synthetic graph and `data/simplewiki.graph`: info, suggest (ASCII and Unicode),
  random pair, solve (6-link, same article, unknown title, invalid body, malformed JSON, oversized body), showcase
  (identical twice, 0.53 s then 0.03 s on simplewiki, 0.82 s then 0.01 s on synthetic), benchmark, `/` placeholder with
  CSP. Error bodies contain no stack trace and no file path.
- `verify --pairs 2000 --seed 7`: tiny 817 found / 1183 no-path / 0 mismatches; mini 166 / 1834 / 0;
  250k synthetic 2000 / 0 / 0; simplewiki 1705 / 295 / 0.
- CLI edge cases 9/9 PASS: same article, unknown title with suggestions, redirect alias, no-path pair, `--max-depth 2` on a
  distance-4 pair (DEPTH_LIMIT on both), percent-encoded URL input, Unicode title round trip including its percent-encoded
  link URL, apostrophe title, quote title.
- Heap: `info --graph data/simplewiki.graph` with `-Xmx2g` -> 136 MB used after load.
- No automated test suite by design; `verify` is the built-in self-check.

## Limitations

- Links are directed: `A -> B` does not imply `B -> A`.
- `pagelinks` includes links that come from templates, navboxes and other transclusions, so some edges do not appear in the
  visible article text.
- Simple English Wikipedia (286,948 articles here) is far smaller than English Wikipedia, which this in-memory design
  cannot hold.
- The graph is a snapshot of the 02-Nov-2026 Simple English Wikipedia dumps.
- Disambiguation pages are ordinary nodes, so a path may pass through them.
- Timings are JVM noise-prone at the short end: on the 41-node mini graph every solve is microseconds, and the first
  measurement in a fresh process pays JIT warm-up.
- The second chain is computed only for chains of up to 5 hops (one extra depth-limited BFS per hop), so a distance-2
  pair answers in about 10-45 ms and a longer chain skips it.
- The whole design is memory-bound: the graph lives in heap (CSR + title/alias keys), so bigger wikis need a disk index.
- Windows: non-ASCII titles cannot be passed as command-line arguments or inline `curl -d` bodies (the OS passes ANSI
  bytes); use `/wiki/` URLs with percent-encoding, or a request body file with `curl --data-binary @file`.
- One solve runs at a time per process (a global lock keeps timings clean); a second caller waits up to 10 s, then 429.

## Future work

- Multi-language editions and a disk-backed index for English Wikipedia.
- Streaming/parallel benchmark with per-phase breakdown.
- A small phrasal index so suggestions rank by real popularity rather than in-degree alone.

## Verified vs NOT verified

Verified here: build, CLI (all commands), dump ingestion on the real Simple English dumps, title resolution, both solvers
against each other on 4 graphs, the HTTP API on 3 graphs, the benchmark numbers above, and these UI behaviours in a real
browser: the hero logotype fit at three widths, the five scenes in order, a solved pair (headline numbers, filmstrip,
second chain, LAB DATA), the no-path note, and the two-ways pin (a 960 px trigger range at 1280x800).

NOT verified here: running on a real Java 21 JVM (only 26.0.1 is installed; the jar targets 21), any wiki other than Simple
English, frame rate on a weak GPU, and the rest of the QA list (mobile layout, reduced motion, focus square, theme cuts).

## UI tour

Serve any graph and open `http://127.0.0.1:8080/`: the page needs nothing but that server (no build step, no CDN, no
network access). GSAP + ScrollTrigger and Lenis are vendored under `public/vendor/`, the two fonts under `public/fonts/`,
and every byte of data comes from the five JSON endpoints it calls.

**S1 · Intro.** The logotype is set in Anton on one line, fitted edge to edge by `fitText`, and revealed letter by letter
out of overflow masks. The tagline, the real subline (`<graph> / n articles / n links`) and a SCROLL cue sit under it.
On a desktop pointer the letters lift with a distance falloff. Scrolling pins the section for 120 %: the letters split up
and down with blur, the letterbox bars grow to a 2.39:1 frame, the tunnel behind them dollies forward, then a paper circle
opens through the frame and the document turns paper-coloured.

**S2 · Premise.** On paper, the question "how many clicks between any two articles?" brightens character by character
under the scroll, three stat blocks count up the real `nodes`, `edges` and `avgOutDegree` from `/api/info`, and an SVG
line draws between them. The theme returns to ink at the end.

**S3 · Slate.** The solver sits right after the question, because it is the point of the page. The clapperboard: a
striped bar claps on ACTION, FROM/TO carry datalist suggestions from `/api/suggest`, DEPTH is bounded 1..20, SHUFFLE
draws a `/api/random-pair` pair at the chosen distance. The two article inputs are drawn as accent-bordered boxes, not
bare underlines. A result opens with three headline numbers — clicks found, bidirectional and BFS median time, nodes
speedup — then a filmstrip of hop frames (sprocket edges, degree numbers, wiki links in a new tab, redirect notes) that
lights up hop by hop while a dot walks the connector. Below it: a LAB DATA panel with both level tables and a labelled
branching-factor estimate. Errors are readable: unknown title lists clickable suggestions, no-path and same-article states are spelled
out, a stopped server offers RETRY. COPY CHAIN puts the chain on the clipboard as one line, a SECOND CHAIN line shows
another shortest chain of the same length when one exists (chains of up to 5 hops), and the pair is written into the
URL, so a reload or a pasted link solves it again.

**S4 · Two ways.** A 120 % pin on desktop (stacked and unpinned on mobile) splits the screen: standard BFS draws orange
concentric rings from one centre, bidirectional search draws cyan rings from both ends. Ring dots and labels use the real
per-level `frontierSize` from `/api/showcase`, the two counters climb to the real `nodesExpanded`, and the closing numerals
are the real node and time speedups. Three REPLAY buttons animate their pair again in 2.5 s. On a graph without a
showcase the section shows a compact card instead and skips the pin.

**S5 · Fin.** Three flip cards (hover flips them; click, Enter, Space and tap also toggle, for touch and keyboard) explain the model, the speedup argument and the limits, followed
by a filled-data credit for the Simple English Wikipedia dump (CC BY-SA), an outlined logotype, ROLL AGAIN and FIN.

**HUD.** A mixed-blend viewfinder sits over every scene: REC dot and 24 fps timecode, data badge for the graph source,
a scroll ruler and a velocity histogram, a pointer-following focus square that locks onto interactive elements, and a
horizon that tilts with the pointer. It is `aria-hidden` and pointer-transparent; every real fact it shows also appears
in page text.

**Motion switch.** `?calm=1` (or the OS reduce-motion setting) removes Lenis smoothing, scrubs, grain and starfield
motion, keeps one still starfield frame, and leaves all content readable with real data in place.

**Credits.** GSAP 3.15.1 and ScrollTrigger 3.15.1 under the GreenSock Standard No-Charge License
(https://gsap.com/standard-license); Lenis 1.3.30 under MIT (https://github.com/darkroomengineering/lenis). Anton and
JetBrains Mono are SIL OFL 1.1 fonts served from @fontsource packages. Full notes: `public/vendor/LICENSES.txt` and
`public/fonts/LICENSES.txt`. Nothing else is loaded at runtime.

**Known visual limitations.** Layout and motion were checked in a browser at 1281x800, 1600x560 and 390x800, but not on
every screen size, not on Safari, and not on a weak GPU: the frame-rate claim is not made at all. The starfield is
decoration, not the real graph. Pinned sections are the most likely place for jank, and Safari's `mix-blend-mode` on fixed
layers is worth a look. The rest of the QA list (mobile layout, reduced motion, focus square) is still unchecked.

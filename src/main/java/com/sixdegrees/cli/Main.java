package com.sixdegrees.cli;

import com.sixdegrees.bench.Benchmark;
import com.sixdegrees.gen.GraphGenerator;
import com.sixdegrees.gen.MiniDumpWriter;
import com.sixdegrees.gen.TinyGraph;
import com.sixdegrees.graph.Graph;
import com.sixdegrees.io.DumpBuilder;
import com.sixdegrees.io.GraphIO;
import com.sixdegrees.search.BfsSolver;
import com.sixdegrees.search.BidirectionalBfsSolver;
import com.sixdegrees.search.SearchResult;
import com.sixdegrees.search.SearchStats;
import com.sixdegrees.search.SearchWorkspace;
import com.sixdegrees.search.SolveService;
import com.sixdegrees.search.SolverRunner;
import com.sixdegrees.title.TitleIndex;
import com.sixdegrees.web.Server;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.Random;

/** Hand-written CLI: make-tiny, make-mini-dump, build, generate, info, solve, verify, bench. */
public final class Main {
    private Main() {
    }

    public static void main(String[] args) {
        int code;
        try {
            code = run(args);
        } catch (IllegalArgumentException | IOException e) {
            System.err.println("error: " + e.getMessage());
            code = 1;
        } catch (SolveService.BusyException e) {
            System.err.println("busy: " + e.getMessage());
            code = 1;
        }
        if (code != 0) System.exit(code);
    }

    static int run(String[] args) throws IOException {
        if (args.length == 0) {
            help(null);
            return 1;
        }
        String cmd = args[0];
        if (cmd.equals("--help") || cmd.equals("-h") || cmd.equals("help")) {
            help(null);
            return 0;
        }
        Opts o = Opts.parse(Arrays.copyOfRange(args, 1, args.length));
        if (o.has("--help")) {
            help(cmd);
            return 0;
        }
        return switch (cmd) {
            case "make-tiny" -> makeTiny(o);
            case "make-mini-dump" -> makeMiniDump(o);
            case "build" -> build(o);
            case "generate" -> generate(o);
            case "info" -> info(o);
            case "solve" -> solve(o);
            case "verify" -> verify(o);
            case "bench" -> bench(o);
            case "serve" -> serve(o);
            default -> throw new IllegalArgumentException("unknown command: " + cmd + " (try --help)");
        };
    }

    private static int makeTiny(Opts o) throws IOException {
        Path out = o.path("--out");
        Graph g = TinyGraph.make();
        GraphIO.write(out, g);
        System.out.printf("wrote %s: %d nodes, %d edges%n", out, g.nodeCount, g.edgeCount);
        return 0;
    }

    private static int makeMiniDump(Opts o) throws IOException {
        Path out = o.path("--out");
        boolean legacy = o.has("--legacy-schema");
        MiniDumpWriter.write(out, legacy);
        System.out.println("wrote " + (legacy ? "legacy" : "new") + " schema mini dump to " + out);
        return 0;
    }

    private static int build(Opts o) throws IOException {
        Path dir = Paths.get(o.req("--dump-dir"));
        Path out = o.path("--out");
        String wikiBaseUrl = o.req("--wiki-base-url");
        String name = o.opt("--name", "Simple English Wikipedia");
        DumpBuilder.build(dir, out, wikiBaseUrl, name);
        return 0;
    }

    private static int generate(Opts o) throws IOException {
        int nodes = o.reqInt("--nodes");
        double avg = o.reqDouble("--avg-degree");
        long seed = o.reqLong("--seed");
        Path out = o.path("--out");
        long start = System.nanoTime();
        Graph g = GraphGenerator.generate(nodes, avg, seed);
        long ms = (System.nanoTime() - start) / 1_000_000;
        GraphIO.write(out, g);
        System.out.printf("wrote %s: %d nodes, %d edges, built in %d ms, %d bytes%n",
                out, g.nodeCount, g.edgeCount, ms, Files.size(out));
        return 0;
    }

    private static int info(Opts o) throws IOException {
        Graph g = GraphIO.read(graphPath(o));
        int maxOut = 0;
        int maxIn = 0;
        for (int u = 0; u < g.nodeCount; u++) {
            maxOut = Math.max(maxOut, g.outDegree(u));
            maxIn = Math.max(maxIn, g.inDegree(u));
        }
        Runtime rt = Runtime.getRuntime();
        long heapMb = (rt.totalMemory() - rt.freeMemory()) / (1024 * 1024);
        System.out.println("name    : " + g.meta.name());
        System.out.println("source  : " + g.meta.source());
        System.out.println("wiki    : " + (g.meta.wikiBaseUrl().isEmpty() ? "(none)" : g.meta.wikiBaseUrl()));
        System.out.println("built   : " + g.meta.builtAtUtc());
        System.out.println("notes   : " + g.meta.notes());
        System.out.println("nodes   : " + g.nodeCount);
        System.out.println("edges   : " + g.edgeCount);
        System.out.printf("avg out : %.3f%n", g.avgOutDegree());
        System.out.println("max out : " + maxOut);
        System.out.println("max in  : " + maxIn);
        System.out.println("aliases : " + g.aliasTitles.length);
        System.out.println("heap MB : " + heapMb);
        return 0;
    }

    private static int solve(Opts o) throws IOException {
        Graph g = GraphIO.read(graphPath(o));
        SolveService service = new SolveService(g);
        TitleIndex index = service.titles();
        int source = resolveNode(g, index, o, "--from-id", "--from", "from");
        int target = resolveNode(g, index, o, "--to-id", "--to", "to");
        int maxDepth = o.optInt("--max-depth", 12);
        int repeats = o.optInt("--repeats", 5);
        SolveService.Algos algos = switch (o.opt("--algo", "both")) {
            case "bfs" -> SolveService.Algos.BFS;
            case "bidir" -> SolveService.Algos.BIDIR;
            case "both" -> SolveService.Algos.BOTH;
            default -> throw new IllegalArgumentException("--algo must be one of both|bfs|bidir");
        };
        System.out.printf("config : algo=%s, max-depth=%d, repeats=%d%n",
                algos.name().toLowerCase(java.util.Locale.ROOT), maxDepth, repeats);

        SolveService.Comparison c = service.compare(source, target,
                new SolveService.Options(algos, maxDepth, repeats, 3000));

        printResult("bfs", c.bfs());
        printResult("bidir", c.bidir());
        if (c.path().length > 0) {
            System.out.println("path   : " + String.join(" -> ", c.pathTitles()));
            String url = c.pathUrls().get(c.pathUrls().size() - 1);
            if (!url.isEmpty()) System.out.println("url    : " + url);
        }
        System.out.printf("%-6s %14s %14s %16s %12s %7s %11s%n",
                "algo", "nodesExpanded", "edgesExamined", "nodesDiscovered", "maxFrontier", "levels", "median ms");
        printStats("bfs", c.bfs(), c.bfsMedianNanos());
        printStats("bidir", c.bidir(), c.bidirMedianNanos());
        SolveService.Speedups s = c.speedups();
        if (s != null) {
            System.out.printf("speedup bfs/bidir: nodesExpanded %s, edgesExamined %s, nodesDiscovered %s, time %s%n",
                    fmt(s.nodesExpanded()), fmt(s.edgesExamined()), fmt(s.nodesDiscovered()), fmt(s.time()));
            System.out.println("timed runs: bfs " + msList(c.bfsRuns()) + " / bidir " + msList(c.bidirRuns()));
        }
        for (String warning : c.warnings()) System.out.println("note   : " + warning);
        SearchResult primary = c.primary();
        return primary != null && primary.found() ? 0 : 1;
    }

    private static String fmt(Double value) {
        return value == null ? "n/a" : String.format(java.util.Locale.ROOT, "%.2fx", value);
    }

    private static String msList(java.util.List<Long> nanos) {
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < nanos.size(); i++) {
            if (i > 0) sb.append(", ");
            sb.append(String.format(java.util.Locale.ROOT, "%.3f", nanos.get(i) / 1e6));
        }
        return sb.append("] ms").toString();
    }

    private static void printResult(String name, SearchResult r) {
        if (r == null) return;
        System.out.printf("%-6s %-10s%s%n", name, r.reason(), r.found() ? " distance=" + r.distance() : "");
    }

    private static void printStats(String name, SearchResult r, long medianNanos) {
        if (r == null) return;
        SearchStats s = r.stats();
        System.out.printf("%-6s %14d %14d %16d %12d %7d %11.3f%n",
                name, s.nodesExpanded(), s.edgesExamined(), s.nodesDiscovered(),
                s.maxFrontier(), s.levelsExpanded(), medianNanos / 1e6);
    }

    private static int bench(Opts o) throws IOException {
        Graph g = GraphIO.read(graphPath(o));
        Path outDir = Paths.get(o.opt("--out", "results"));
        Benchmark.Args args = new Benchmark.Args(
                o.optInt("--pairs-per-distance", 20),
                o.optInt("--max-distance", 8),
                o.optInt("--sources", 60),
                o.optLong("--seed", 1),
                o.optInt("--repeats", 5),
                o.optInt("--warmup-pairs", 30),
                o.optInt("--random-pairs", 1000),
                outDir);
        Benchmark.run(g, args);
        return 0;
    }

    private static int serve(Opts o) throws IOException {
        Graph g = GraphIO.read(graphPath(o));
        String host = o.opt("--host", "127.0.0.1");
        int port = o.optInt("--port", 8080);
        int maxDepth = o.optInt("--max-depth", 12);
        Server.start(g, host, port, maxDepth);
        return 0;
    }

    private static int verify(Opts o) throws IOException {
        Graph g = GraphIO.read(graphPath(o));
        int pairs = o.reqInt("--pairs");
        long seed = o.reqLong("--seed");
        int maxDepth = o.optInt("--max-depth", 12);
        if (g.nodeCount < 2) throw new IllegalArgumentException("graph has fewer than 2 nodes");
        SearchWorkspace ws = new SearchWorkspace(g.nodeCount);
        boolean[] seen = new boolean[g.nodeCount];
        Random rnd = new Random(seed);
        int found = 0;
        int noPath = 0;
        int mismatches = 0;
        for (int i = 0; i < pairs; i++) {
            int s = rnd.nextInt(g.nodeCount);
            int t = rnd.nextInt(g.nodeCount);
            while (t == s) t = rnd.nextInt(g.nodeCount);
            SearchResult a = SolverRunner.run(BfsSolver::solve, g, ws, s, t, maxDepth);
            SearchResult b = SolverRunner.run(BidirectionalBfsSolver::solve, g, ws, s, t, maxDepth);
            String bad = check(g, a, b, s, t, seen);
            if (a.found()) found++;
            else noPath++;
            if (bad != null) {
                mismatches++;
                System.out.println("MISMATCH " + s + " -> " + t + ": " + bad);
            }
        }
        System.out.printf("pairs=%d found=%d no-path=%d mismatches=%d%n", pairs, found, noPath, mismatches);
        return mismatches == 0 ? 0 : 1;
    }

    private static String check(Graph g, SearchResult a, SearchResult b, int s, int t, boolean[] seen) {
        if (a.found() != b.found()) {
            return "found differs (bfs " + a.reason() + ", bidir " + b.reason() + ")";
        }
        if (!a.found()) return null;
        if (a.distance() != b.distance()) {
            return "distance differs (bfs " + a.distance() + ", bidir " + b.distance() + ")";
        }
        String e = validate(g, a.path(), s, t, a.distance(), seen);
        if (e != null) return "bfs path " + e;
        e = validate(g, b.path(), s, t, b.distance(), seen);
        if (e != null) return "bidir path " + e;
        return null;
    }

    private static String validate(Graph g, int[] path, int s, int t, int distance, boolean[] seen) {
        if (path.length == 0 || path[0] != s) return "does not start at source";
        if (path[path.length - 1] != t) return "does not end at target";
        if (path.length != distance + 1) return "length " + path.length + " != distance+1";
        for (int v : path) {
            if (seen[v]) return "repeats node " + v;
            seen[v] = true;
        }
        for (int v : path) seen[v] = false;
        for (int i = 0; i + 1 < path.length; i++) {
            if (!hasEdge(g, path[i], path[i + 1])) return "no edge " + path[i] + "->" + path[i + 1];
        }
        return null;
    }

    private static boolean hasEdge(Graph g, int u, int v) {
        int lo = g.fwdOff[u];
        int hi = g.fwdOff[u + 1] - 1;
        while (lo <= hi) {
            int mid = (lo + hi) >>> 1;
            int x = g.fwdAdj[mid];
            if (x < v) lo = mid + 1;
            else if (x > v) hi = mid - 1;
            else return true;
        }
        return false;
    }

    /** Resolves --from-id/--to-id or --from/--to (title, alias, Wikipedia URL) and echoes the match. */
    private static int resolveNode(Graph g, TitleIndex index, Opts o, String idKey, String titleKey, String label) {
        String id = o.get(idKey);
        String title = o.get(titleKey);
        if (id != null && title != null) throw new IllegalArgumentException("use only one of " + idKey + " / " + titleKey);
        if (id != null) {
            int node = nodeId(g, id, idKey);
            System.out.printf("%-6s : %s (id %d)%s%n", label, index.displayTitle(g.titles[node]), node, urlSuffix(index, node));
            return node;
        }
        if (title == null) throw new IllegalArgumentException("missing " + idKey + " N or " + titleKey + " TITLE");
        TitleIndex.Resolution resolution = index.resolve(title);
        if (resolution instanceof TitleIndex.Resolved res) {
            String via = res.viaRedirect() == null ? "" : " (via redirect " + index.displayTitle(res.viaRedirect()) + ")";
            System.out.printf("%-6s : %s (id %d)%s%s%n", label, index.displayTitle(res.canonicalTitle()),
                    res.node(), via, urlSuffix(index, res.node()));
            return res.node();
        }
        TitleIndex.NotFound notFound = (TitleIndex.NotFound) resolution;
        StringBuilder sb = new StringBuilder("cannot resolve \"" + title + "\" (ambiguous or unknown)");
        if (!notFound.suggestions().isEmpty()) {
            sb.append("; did you mean: ");
            for (int i = 0; i < notFound.suggestions().size(); i++) {
                if (i > 0) sb.append(", ");
                sb.append(notFound.suggestions().get(i).displayTitle());
            }
        } else {
            sb.append("; no suggestions");
        }
        throw new IllegalArgumentException(sb.toString());
    }

    private static String urlSuffix(TitleIndex index, int node) {
        String url = index.urlFor(node);
        return url.isEmpty() ? "" : " " + url;
    }

    private static int nodeId(Graph g, String text, String flag) {
        int v;
        try {
            v = Integer.parseInt(text.trim());
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(flag + " is not an integer: " + text);
        }
        if (v < 0 || v >= g.nodeCount) {
            throw new IllegalArgumentException(flag + " out of range 0.." + (g.nodeCount - 1) + ": " + v);
        }
        return v;
    }

    private static Path graphPath(Opts o) {
        String p = o.get("--graph");
        if (p == null) p = System.getenv("SIXDEGREES_GRAPH");
        if (p == null || p.isBlank()) throw new IllegalArgumentException("missing --graph FILE (or set SIXDEGREES_GRAPH)");
        return Paths.get(p);
    }

    private static void help(String cmd) {
        if (cmd == null) {
            System.out.println("sixdegrees - shortest link chain between two Wikipedia articles");
            System.out.println();
            System.out.println("commands:");
            System.out.println("  make-tiny --out FILE");
            System.out.println("  make-mini-dump --out DIR [--legacy-schema]");
            System.out.println("  build     --dump-dir DIR --out FILE --wiki-base-url URL [--name NAME]");
            System.out.println("  generate  --nodes N --avg-degree D --seed S --out FILE");
            System.out.println("  info      --graph FILE");
            System.out.println("  solve     --graph FILE (--from-id N | --from TITLE|URL) (--to-id N | --to TITLE|URL)");
            System.out.println("            [--max-depth 12] [--algo both|bfs|bidir] [--repeats 5]");
            System.out.println("  verify    --graph FILE --pairs N --seed S [--max-depth 12]");
            System.out.println("  bench     --graph FILE [--pairs-per-distance 20] [--max-distance 8] [--sources 60]");
            System.out.println("            [--seed 1] [--repeats 5] [--warmup-pairs 30] [--random-pairs 1000] [--out results]");
            System.out.println("  serve     --graph FILE [--port 8080] [--host 127.0.0.1] [--max-depth 12]");
            System.out.println();
            System.out.println("--graph may also come from env SIXDEGREES_GRAPH. --help after a command shows its options.");
            return;
        }
        System.out.println(switch (cmd) {
            case "make-tiny" -> "make-tiny --out FILE   write the 8-node tiny graph";
            case "make-mini-dump" -> "make-mini-dump --out DIR [--legacy-schema]   write a small realistic dump";
            case "build" -> "build --dump-dir DIR --out FILE --wiki-base-url URL [--name NAME]   build the graph from dumps";
            case "generate" -> "generate --nodes N --avg-degree D --seed S --out FILE   write a synthetic graph";
            case "info" -> "info --graph FILE   metadata, sizes, degree extremes, heap use";
            case "solve" -> "solve --graph FILE (--from-id N | --from TITLE|URL) (--to-id N | --to TITLE|URL) [--max-depth 12] [--algo both|bfs|bidir] [--repeats 5]";
            case "verify" -> "verify --graph FILE --pairs N --seed S [--max-depth 12]   cross-check both solvers";
            case "bench" -> "bench --graph FILE [--pairs-per-distance 20] [--max-distance 8] [--sources 60] [--seed 1] [--repeats 5] [--warmup-pairs 30] [--random-pairs 1000] [--out results]";
            case "serve" -> "    serve --graph FILE [--port 8080] [--host 127.0.0.1] [--max-depth 12]   local HTTP API and the UI";
            default -> "no help for unknown command: " + cmd;
        });
    }

    /** Tiny flag parser: "--key value" pairs; a key with no value stores "". */
    private static final class Opts {
        private final Map<String, String> values = new HashMap<>();

        static Opts parse(String[] args) {
            Opts o = new Opts();
            for (int i = 0; i < args.length; i++) {
                String key = args[i];
                if (!key.startsWith("--")) throw new IllegalArgumentException("unexpected argument: " + key);
                if (i + 1 < args.length && !args[i + 1].startsWith("--")) {
                    o.values.put(key, args[++i]);
                } else {
                    o.values.put(key, "");
                }
            }
            return o;
        }

        boolean has(String key) {
            return values.containsKey(key);
        }

        String get(String key) {
            return values.get(key);
        }

        String opt(String key, String fallback) {
            String v = values.get(key);
            return v == null || v.isEmpty() ? fallback : v;
        }

        int optInt(String key, int fallback) {
            String v = values.get(key);
            return v == null || v.isEmpty() ? fallback : toInt(key, v);
        }

        long optLong(String key, long fallback) {
            String v = values.get(key);
            if (v == null || v.isEmpty()) return fallback;
            try {
                return Long.parseLong(v);
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException(key + " is not an integer: " + v);
            }
        }

        String req(String key) {
            String v = values.get(key);
            if (v == null) throw new IllegalArgumentException("missing " + key);
            if (v.isEmpty()) throw new IllegalArgumentException("missing value for " + key);
            return v;
        }

        int reqInt(String key) {
            return toInt(key, req(key));
        }

        long reqLong(String key) {
            String v = req(key);
            try {
                return Long.parseLong(v);
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException(key + " is not an integer: " + v);
            }
        }

        double reqDouble(String key) {
            String v = req(key);
            try {
                return Double.parseDouble(v);
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException(key + " is not a number: " + v);
            }
        }

        Path path(String key) throws IOException {
            Path p = Paths.get(req(key));
            Path parent = p.toAbsolutePath().getParent();
            if (parent != null) Files.createDirectories(parent);
            return p;
        }

        private static int toInt(String key, String v) {
            try {
                return Integer.parseInt(v);
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException(key + " is not an integer: " + v);
            }
        }
    }
}

package com.sixdegrees.search;

import com.sixdegrees.graph.Graph;
import com.sixdegrees.title.TitleIndex;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;

/**
 * One workspace per graph and one global lock: a second concurrent caller waits up to 10 s,
 * then fails with BusyException, so timings are never disturbed by parallel solves.
 */
public final class SolveService {
    public enum Algos { BOTH, BFS, BIDIR }

    /** Raised when another caller holds the solve lock for more than 10 s. */
    public static final class BusyException extends RuntimeException {
        public BusyException(String message) {
            super(message);
        }
    }

    public record Options(Algos algos, int maxDepth, int repeats, long timeBudgetMs) {
        public Options {
            if (algos == null) algos = Algos.BOTH;
            if (maxDepth < 1 || maxDepth > 20) throw new IllegalArgumentException("max-depth must be 1..20");
            if (repeats < 1 || repeats > 10) throw new IllegalArgumentException("repeats must be 1..10");
            if (timeBudgetMs <= 0) timeBudgetMs = 3000;
        }

        public static Options defaults() {
            return new Options(Algos.BOTH, 12, 5, 3000);
        }
    }

    /** bfs/bidir ratios; null when the bidir value is 0 or only one algorithm ran. */
    public record Speedups(Double nodesExpanded, Double edgesExamined, Double nodesDiscovered, Double time) {
    }

    public record Comparison(SearchResult bfs, SearchResult bidir,
                             long bfsMedianNanos, long bidirMedianNanos,
                             List<Long> bfsRuns, List<Long> bidirRuns,
                             boolean distanceMatch, Speedups speedups,
                             int[] path, List<String> pathTitles, List<String> pathUrls,
                             int[] alternate, List<String> warnings) {
        public SearchResult primary() {
            if (bfs != null && bfs.found()) return bfs;
            if (bidir != null && bidir.found()) return bidir;
            return bfs != null ? bfs : bidir;
        }
    }

    private final Graph graph;
    private final SearchWorkspace workspace;
    private final TitleIndex titles;
    private final ReentrantLock lock = new ReentrantLock(true);

    public SolveService(Graph graph) {
        this.graph = graph;
        this.workspace = new SearchWorkspace(graph.nodeCount);
        this.titles = new TitleIndex(graph);
    }

    public Graph graph() {
        return graph;
    }

    public TitleIndex titles() {
        return titles;
    }

    public Comparison compare(int source, int target, Options options) {
        if (source < 0 || source >= graph.nodeCount || target < 0 || target >= graph.nodeCount) {
            throw new IllegalArgumentException("node id out of range 0.." + (graph.nodeCount - 1));
        }
        boolean locked;
        try {
            locked = lock.tryLock(10, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new BusyException("interrupted while waiting for the solve lock");
        }
        if (!locked) throw new BusyException("another solve is still running (waited 10 s)");
        try {
            return doCompare(source, target, options);
        } finally {
            lock.unlock();
        }
    }

    /**
     * Another chain of the same length, or an empty array when there is none. Each edge of the
     * primary path is blocked in turn and a depth-limited BFS looks for a replacement, so the
     * answer is still a shortest chain. The caller holds the lock, so this never disturbs a timing.
     */
    private int[] alternatePath(int[] primary) {
        int hops = primary.length - 1;
        // shortcut: no second chain past 5 hops (one BFS per hop); add a button if users want it
        if (hops < 1 || hops > 5) return new int[0];
        for (int i = 0; i < hops; i++) {
            int[] path = bfsAvoiding(graph, workspace, primary[0], primary[hops], primary[i], primary[i + 1], hops);
            if (path.length > 0) return path;
        }
        return new int[0];
    }

    /** Level-order BFS that skips one directed edge and stops at {@code hops}; empty when nothing fits. */
    private static int[] bfsAvoiding(Graph g, SearchWorkspace ws, int source, int target,
                                     int blockU, int blockV, int hops) {
        ws.begin();
        int gen = ws.generation;
        ws.stampF[source] = gen;
        ws.distF[source] = 0;
        ws.parentF[source] = -1;
        ws.qF[0] = source;
        int lo = 0;
        int hi = 1;
        int level = 0;
        while (lo < hi && level < hops) {
            int levelEnd = hi;
            for (int i = lo; i < levelEnd; i++) {
                int u = ws.qF[i];
                for (int e = g.fwdOff[u]; e < g.fwdOff[u + 1]; e++) {
                    int v = g.fwdAdj[e];
                    if (u == blockU && v == blockV) continue;
                    if (ws.stampF[v] == gen) continue;
                    ws.stampF[v] = gen;
                    ws.distF[v] = ws.distF[u] + 1;
                    ws.parentF[v] = u;
                    if (v == target) {
                        return ws.distF[v] == hops ? BfsSolver.pathTo(v, ws) : new int[0];
                    }
                    ws.qF[hi++] = v;
                }
            }
            lo = levelEnd;
            level++;
        }
        return new int[0];
    }

    private Comparison doCompare(int source, int target, Options options) {
        boolean runBfs = options.algos() != Algos.BIDIR;
        boolean runBidir = options.algos() != Algos.BFS;

        SearchResult bfs = runBfs ? BfsSolver.solve(graph, workspace, source, target, options.maxDepth()) : null;
        SearchResult bidir = runBidir ? BidirectionalBfsSolver.solve(graph, workspace, source, target, options.maxDepth()) : null;

        boolean both = bfs != null && bidir != null;
        if (both) {
            boolean same = bfs.found() == bidir.found() && bfs.distance() == bidir.distance()
                    && bfs.reason().equals(bidir.reason());
            if (!same) {
                throw new IllegalStateException("solvers disagree for " + source + " -> " + target + ": bfs "
                        + bfs.reason() + " distance " + bfs.distance() + ", bidir " + bidir.reason()
                        + " distance " + bidir.distance());
            }
        }

        Timed bfsTime = bfs != null ? measure(BfsSolver::solve, source, target, options) : Timed.EMPTY;
        Timed bidirTime = bidir != null ? measure(BidirectionalBfsSolver::solve, source, target, options) : Timed.EMPTY;

        Speedups speedups = both ? speedups(bfs, bidir, bfsTime.medianNanos, bidirTime.medianNanos) : null;

        SearchResult found = bfs != null && bfs.found() ? bfs : (bidir != null && bidir.found() ? bidir : null);
        int[] path = found != null ? found.path() : new int[0];
        List<String> pathTitles = new ArrayList<>(path.length);
        List<String> pathUrls = new ArrayList<>(path.length);
        for (int node : path) {
            pathTitles.add(titles.displayTitle(graph.titles[node]));
            pathUrls.add(titles.urlFor(node));
        }

        int[] alternate = path.length > 1 ? alternatePath(path) : new int[0];

        List<String> warnings = new ArrayList<>();
        if (both && bfs.reason().equals("SAME_NODE")) warnings.add("SAME_NODE: source and target are the same article");
        if (both && bfs.reason().equals("NO_PATH")) warnings.add("NO_PATH: no chain exists within max-depth " + options.maxDepth());
        if (both && bfs.reason().equals("DEPTH_LIMIT")) warnings.add("DEPTH_LIMIT: the chain is longer than max-depth " + options.maxDepth());
        if (graph.meta.wikiBaseUrl() == null || graph.meta.wikiBaseUrl().isEmpty()) {
            warnings.add("synthetic or URL-less graph: paths have no wiki links");
        }
        if (bfsTime.budgetHit) warnings.add("timing budget hit for bfs: " + bfsTime.runs.size() + " of " + options.repeats() + " runs");
        if (bidirTime.budgetHit) warnings.add("timing budget hit for bidir: " + bidirTime.runs.size() + " of " + options.repeats() + " runs");
        if (bfs != null && bidir == null) warnings.add("only bfs ran");
        if (bidir != null && bfs == null) warnings.add("only bidir ran");

        return new Comparison(bfs, bidir, bfsTime.medianNanos, bidirTime.medianNanos,
                bfsTime.runs, bidirTime.runs, !both || (bfs.found() == bidir.found() && bfs.distance() == bidir.distance()),
                speedups, path, pathTitles, pathUrls, alternate, warnings);
    }

    /** 1 untimed warm-up, then up to repeats timed solves, stopped once cumulative ms exceeds the budget. */
    private Timed measure(Solver solver, int source, int target, Options options) {
        SolverRunner.run(solver, graph, workspace, source, target, options.maxDepth()); // warm-up, discarded
        List<Long> runs = new ArrayList<>();
        long totalNanos = 0;
        boolean budgetHit = false;
        for (int i = 0; i < options.repeats(); i++) {
            SearchResult r = SolverRunner.run(solver, graph, workspace, source, target, options.maxDepth());
            runs.add(r.stats().nanos());
            totalNanos += r.stats().nanos();
            if (totalNanos / 1_000_000.0 > options.timeBudgetMs()) {
                budgetHit = i + 1 < options.repeats();
                break;
            }
        }
        return new Timed(runs, median(runs), budgetHit);
    }

    private static long median(List<Long> values) {
        if (values.isEmpty()) return 0;
        long[] sorted = new long[values.size()];
        for (int i = 0; i < sorted.length; i++) sorted[i] = values.get(i);
        Arrays.sort(sorted);
        int mid = sorted.length / 2;
        return sorted.length % 2 == 1 ? sorted[mid] : (sorted[mid - 1] + sorted[mid]) / 2;
    }

    private static Speedups speedups(SearchResult bfs, SearchResult bidir, long bfsNanos, long bidirNanos) {
        return new Speedups(
                ratio(bfs.stats().nodesExpanded(), bidir.stats().nodesExpanded()),
                ratio(bfs.stats().edgesExamined(), bidir.stats().edgesExamined()),
                ratio(bfs.stats().nodesDiscovered(), bidir.stats().nodesDiscovered()),
                ratio(bfsNanos, bidirNanos));
    }

    private static Double ratio(long bfs, long bidir) {
        if (bidir == 0) return null;
        return (double) bfs / bidir;
    }

    private record Timed(List<Long> runs, long medianNanos, boolean budgetHit) {
        static final Timed EMPTY = new Timed(List.of(), 0, false);
    }

    /** Full forward BFS distances; -1 means unreachable within maxDepth. */
    public static int[] distancesFrom(Graph graph, SearchWorkspace ws, int source, int maxDepth) {
        ws.begin();
        int generation = ws.generation;
        int[] dist = new int[ws.nodeCount];
        Arrays.fill(dist, -1);
        ws.stampF[source] = generation;
        ws.distF[source] = 0;
        dist[source] = 0;
        ws.qF[0] = source;
        int lo = 0;
        int hi = 1;
        while (lo < hi) {
            int u = ws.qF[lo++];
            if (ws.distF[u] >= maxDepth) continue;
            for (int e = graph.fwdOff[u]; e < graph.fwdOff[u + 1]; e++) {
                int v = graph.fwdAdj[e];
                if (ws.stampF[v] == generation) continue;
                ws.stampF[v] = generation;
                ws.distF[v] = ws.distF[u] + 1;
                ws.qF[hi++] = v;
                dist[v] = ws.distF[v];
            }
        }
        return dist;
    }

    /** Seeded search for a pair at exactly {@code distance}; empty when 50 source attempts find none. */
    public static int[] randomPair(Graph graph, long seed, int distance) {
        Random random = new Random(seed);
        SearchWorkspace ws = new SearchWorkspace(graph.nodeCount);
        for (int attempt = 0; attempt < 50; attempt++) {
            int source = random.nextInt(graph.nodeCount);
            int[] dist = distancesFrom(graph, ws, source, distance);
            int count = 0;
            for (int d : dist) if (d == distance) count++;
            if (count == 0) continue;
            int pick = random.nextInt(count);
            int seen = 0;
            for (int node = 0; node < dist.length; node++) {
                if (dist[node] == distance && seen++ == pick) return new int[]{source, node};
            }
        }
        return new int[0];
    }
}

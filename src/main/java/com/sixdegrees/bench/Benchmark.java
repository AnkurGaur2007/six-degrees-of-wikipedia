package com.sixdegrees.bench;

/*
 * Benchmark protocol (do not change the order, the numbers depend on it):
 * 1. JVM warm-up: run `warmup-pairs` seeded random pairs through both solvers and discard everything,
 *    then System.gc() once before any measurement.
 * 2. Distance-stratified pairs: walk up to `sources` seeded random sources, compute full forward
 *    distances for each, and for every distance d in 1..max-distance whose bucket is still short add one
 *    random target at exactly that distance. Buckets that stay short are reported with their real count.
 * 3. Per pair: BOTH solvers on the SAME pair through SolveService.compare (1 untimed warm-up plus
 *    `repeats` timed solves, median time per solver); counters come from the deterministic run.
 *    A distance mismatch aborts the run with the offending pair.
 * 4. Uniform random pairs: `random-pairs` seeded pairs (source != target), BIDIR solver with max-depth 12,
 *    recording only the distance distribution, the no-path share and the median bidir nodesExpanded.
 * 5. Outputs: benchmark_pairs_/benchmark_summary_/benchmark_distances_ CSV per graph name plus
 *    benchmark_meta_ JSON; the console gets the per-distance summary table only.
 */

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.sixdegrees.graph.Graph;
import com.sixdegrees.search.BfsSolver;
import com.sixdegrees.search.BidirectionalBfsSolver;
import com.sixdegrees.search.SearchResult;
import com.sixdegrees.search.SearchWorkspace;
import com.sixdegrees.search.SolveService;
import com.sixdegrees.title.TitleIndex;

import java.io.BufferedWriter;
import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;

/** Distance-stratified BFS vs bidirectional BFS benchmark; writes results/ CSVs and a meta JSON. */
public final class Benchmark {
    public record Args(int pairsPerDistance, int maxDistance, int sources, long seed, int repeats,
                       int warmupPairs, int randomPairs, Path outDir) {
        public static Args defaults(Path outDir) {
            return new Args(20, 8, 60, 1, 5, 30, 1000, outDir);
        }
    }

    private record Pair(int source, int target, int distance, double bfsMs, double bidirMs,
                        long bfsNodes, long bidirNodes, long bfsEdges, long bidirEdges) {
        Double nodesSpeedup() {
            return bidirNodes == 0 ? null : (double) bfsNodes / bidirNodes;
        }

        Double edgesSpeedup() {
            return bidirEdges == 0 ? null : (double) bfsEdges / bidirEdges;
        }

        Double timeSpeedup() {
            return bidirMs == 0 ? null : bfsMs / bidirMs;
        }
    }

    private Benchmark() {
    }

    public static void run(Graph graph, Args args) throws IOException {
        Path outDir = args.outDir();
        Files.createDirectories(outDir);
        String graphName = sanitize(graph.meta.name());
        TitleIndex titles = new TitleIndex(graph);
        SolveService service = new SolveService(graph);
        SearchWorkspace ws = new SearchWorkspace(graph.nodeCount);

        Random random = new Random(args.seed());
        for (int i = 0; i < args.warmupPairs(); i++) {
            int s = random.nextInt(graph.nodeCount);
            int t = random.nextInt(graph.nodeCount);
            if (s == t) continue;
            BfsSolver.solve(graph, ws, s, t, 12);
            BidirectionalBfsSolver.solve(graph, ws, s, t, 12);
        }
        System.gc();

        // 2. distance-stratified pairs
        List<Pair> pairs = new ArrayList<>();
        int[] bucket = new int[args.maxDistance() + 1];
        Random picker = new Random(args.seed() * 31 + 7);
        int sourcesUsed = 0;
        for (int attempt = 0; attempt < args.sources(); attempt++) {
            if (allFull(bucket, args.pairsPerDistance())) break;
            int source = picker.nextInt(graph.nodeCount);
            sourcesUsed++;
            int[] dist = SolveService.distancesFrom(graph, ws, source, args.maxDistance());
            for (int d = 1; d <= args.maxDistance(); d++) {
                if (bucket[d] >= args.pairsPerDistance()) continue;
                int count = 0;
                for (int value : dist) if (value == d) count++;
                if (count == 0) continue;
                int wanted = picker.nextInt(count);
                int seen = 0;
                for (int node = 0; node < dist.length; node++) {
                    if (dist[node] != d) continue;
                    if (seen++ == wanted) {
                        bucket[d]++;
                        Pair measured = measure(service, titles, source, node, d, args.repeats());
                        pairs.add(measured);
                        break;
                    }
                }
            }
        }

        // 4. uniform random pairs
        Random uniform = new Random(args.seed() * 17 + 3);
        Map<Integer, Integer> distribution = new TreeMap<>();
        long noPath = 0;
        List<Long> bidirNodes = new ArrayList<>();
        for (int i = 0; i < args.randomPairs(); i++) {
            int s = uniform.nextInt(graph.nodeCount);
            int t = uniform.nextInt(graph.nodeCount);
            if (s == t) continue;
            SearchResult r = BidirectionalBfsSolver.solve(graph, ws, s, t, 12);
            distribution.merge(r.found() ? r.distance() : -1, 1, Integer::sum);
            if (!r.found()) noPath++;
            bidirNodes.add(r.stats().nodesExpanded());
        }
        int uniformTotal = distribution.values().stream().mapToInt(Integer::intValue).sum();
        long medianBidirNodes = medianLong(bidirNodes);
        double noPathShare = uniformTotal == 0 ? 0 : (double) noPath / uniformTotal;

        writePairs(outDir.resolve("benchmark_pairs_" + graphName + ".csv"), pairs, titles, graph);
        writeSummary(outDir.resolve("benchmark_summary_" + graphName + ".csv"), pairs, args.maxDistance());
        writeDistances(outDir.resolve("benchmark_distances_" + graphName + ".csv"), distribution, uniformTotal);
        writeMeta(outDir.resolve("benchmark_meta_" + graphName + ".json"), graph, args, graphName,
                uniformTotal, noPathShare, medianBidirNodes, pairs.size(), sourcesUsed);

        printSummary(graph, args, pairs, uniformTotal, noPathShare, medianBidirNodes, sourcesUsed);
        printBranching(graph, pairs, distribution);
    }

    /** b = measured average out-degree, d = median distance of the uniform pairs: b^d vs 2*b^(d/2). */
    private static void printBranching(Graph graph, List<Pair> pairs, Map<Integer, Integer> distribution) {
        int medianDistance = medianDistance(distribution);
        if (medianDistance <= 0) {
            System.out.println("branching: no reachable uniform pairs, so no branching-factor comparison");
            return;
        }
        double b = graph.avgOutDegree();
        List<Pair> atDistance = new ArrayList<>();
        for (Pair p : pairs) if (p.distance() == medianDistance) atDistance.add(p);
        double measuredBfs = atDistance.isEmpty() ? Double.NaN : median(atDistance, Pair::bfsNodes);
        double measuredBidir = atDistance.isEmpty() ? Double.NaN : median(atDistance, Pair::bidirNodes);
        System.out.printf(Locale.ROOT,
                "branching: b=%.2f d=%d  b^d=%,.0f  2*b^(d/2)=%,.0f  measured at d%d: bfsNodes=%,.0f bidirNodes=%,.0f%n",
                b, medianDistance, Math.pow(b, medianDistance), 2 * Math.pow(b, medianDistance / 2.0),
                medianDistance, measuredBfs, measuredBidir);
    }

    private static int medianDistance(Map<Integer, Integer> distribution) {
        int reachable = 0;
        for (Map.Entry<Integer, Integer> e : distribution.entrySet()) if (e.getKey() > 0) reachable += e.getValue();
        if (reachable == 0) return -1;
        int target = (reachable + 1) / 2;
        int seen = 0;
        for (Map.Entry<Integer, Integer> e : distribution.entrySet()) {
            if (e.getKey() <= 0) continue;
            seen += e.getValue();
            if (seen >= target) return e.getKey();
        }
        return -1;
    }

    private static Pair measure(SolveService service, TitleIndex titles, int source, int target, int distance, int repeats) {
        SolveService.Comparison c = service.compare(source, target,
                new SolveService.Options(SolveService.Algos.BOTH, 12, repeats, 60_000));
        if (!c.distanceMatch()) {
            throw new IllegalStateException("solver distance mismatch for " + source + " -> " + target);
        }
        return new Pair(source, target, distance,
                c.bfsMedianNanos() / 1e6, c.bidirMedianNanos() / 1e6,
                c.bfs().stats().nodesExpanded(), c.bidir().stats().nodesExpanded(),
                c.bfs().stats().edgesExamined(), c.bidir().stats().edgesExamined());
    }

    private static boolean allFull(int[] bucket, int perDistance) {
        for (int d = 1; d < bucket.length; d++) if (bucket[d] < perDistance) return false;
        return true;
    }

    // ---- output ----

    private static void writePairs(Path file, List<Pair> pairs, TitleIndex titles, Graph graph) throws IOException {
        try (BufferedWriter w = writer(file)) {
            w.write("source,target,distance,bfsNodes,bidirNodes,bfsEdges,bidirEdges,bfsMs,bidirMs,"
                    + "nodesSpeedup,edgesSpeedup,timeSpeedup\n");
            for (Pair p : pairs) {
                w.write(csv(titles.displayTitle(graph.titles[p.source()])) + "," + csv(titles.displayTitle(graph.titles[p.target()]))
                        + "," + p.distance() + "," + p.bfsNodes() + "," + p.bidirNodes() + ","
                        + p.bfsEdges() + "," + p.bidirEdges() + "," + num(p.bfsMs(), 4) + "," + num(p.bidirMs(), 4)
                        + "," + num(p.nodesSpeedup(), 3) + "," + num(p.edgesSpeedup(), 3) + ","
                        + num(p.timeSpeedup(), 3) + "\n");
            }
        }
    }

    private static void writeSummary(Path file, List<Pair> pairs, int maxDistance) throws IOException {
        try (BufferedWriter w = writer(file)) {
            w.write("distance,pairs,medianBfsNodes,medianBidirNodes,medianBfsMs,medianBidirMs,"
                    + "medianNodesSpeedup,medianTimeSpeedup,minNodesSpeedup,maxNodesSpeedup\n");
            Map<Integer, List<Pair>> byDistance = new TreeMap<>();
            for (Pair p : pairs) byDistance.computeIfAbsent(p.distance(), k -> new ArrayList<>()).add(p);
            for (Map.Entry<Integer, List<Pair>> e : byDistance.entrySet()) {
                List<Pair> group = e.getValue();
                w.write(e.getKey() + "," + group.size()
                        + "," + num(median(group, Pair::bfsNodes), 1)
                        + "," + num(median(group, Pair::bidirNodes), 1)
                        + "," + num(median(group, Pair::bfsMs), 4)
                        + "," + num(median(group, Pair::bidirMs), 4)
                        + "," + num(median(group, p -> nullable(p.nodesSpeedup())), 3)
                        + "," + num(median(group, p -> nullable(p.timeSpeedup())), 3)
                        + "," + num(min(group, p -> nullable(p.nodesSpeedup())), 3)
                        + "," + num(max(group, p -> nullable(p.nodesSpeedup())), 3) + "\n");
            }
        }
    }

    private static void writeDistances(Path file, Map<Integer, Integer> distribution, int total) throws IOException {
        try (BufferedWriter w = writer(file)) {
            w.write("distance,count,share\n");
            for (Map.Entry<Integer, Integer> e : distribution.entrySet()) {
                String label = e.getKey() < 0 ? "no-path" : String.valueOf(e.getKey());
                double share = total == 0 ? 0 : (double) e.getValue() / total;
                w.write(label + "," + e.getValue() + "," + num(share, 4) + "\n");
            }
        }
    }

    private static void writeMeta(Path file, Graph graph, Args args, String graphName, int uniformTotal,
                                  double noPathShare, long medianBidirNodes, int pairCount, int sourcesUsed)
            throws IOException {
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("javaVersion", System.getProperty("java.version"));
        meta.put("vmName", System.getProperty("java.vm.name"));
        meta.put("vmVendor", System.getProperty("java.vm.vendor"));
        meta.put("os", System.getProperty("os.name") + " " + System.getProperty("os.version") + " " + System.getProperty("os.arch"));
        meta.put("cpus", Runtime.getRuntime().availableProcessors());
        meta.put("maxHeapBytes", Runtime.getRuntime().maxMemory());
        meta.put("jvmInputArguments", ManagementFactory.getRuntimeMXBean().getInputArguments());
        Map<String, Object> graphMeta = new LinkedHashMap<>();
        graphMeta.put("name", graph.meta.name());
        graphMeta.put("source", graph.meta.source());
        graphMeta.put("wikiBaseUrl", graph.meta.wikiBaseUrl());
        graphMeta.put("builtAtUtc", graph.meta.builtAtUtc());
        graphMeta.put("nodes", graph.nodeCount);
        graphMeta.put("edges", graph.edgeCount);
        graphMeta.put("avgOutDegree", graph.avgOutDegree());
        graphMeta.put("aliasCount", graph.aliasTitles.length);
        meta.put("graph", graphMeta);
        meta.put("graphFileStem", graphName);
        Map<String, Object> arguments = new LinkedHashMap<>();
        arguments.put("pairsPerDistance", args.pairsPerDistance());
        arguments.put("maxDistance", args.maxDistance());
        arguments.put("sources", args.sources());
        arguments.put("seed", args.seed());
        arguments.put("repeats", args.repeats());
        arguments.put("warmupPairs", args.warmupPairs());
        arguments.put("randomPairs", args.randomPairs());
        meta.put("arguments", arguments);
        Map<String, Object> uniform = new LinkedHashMap<>();
        uniform.put("pairs", uniformTotal);
        uniform.put("noPathShare", noPathShare);
        uniform.put("medianBidirNodesExpanded", medianBidirNodes);
        meta.put("uniformRandomPairs", uniform);
        meta.put("stratifiedPairs", pairCount);
        meta.put("sourcesUsed", sourcesUsed);
        meta.put("timestampUtc", Instant.now().toString());
        ObjectMapper mapper = new ObjectMapper();
        mapper.enable(SerializationFeature.INDENT_OUTPUT);
        mapper.writeValue(file.toFile(), meta);
    }

    private static void printSummary(Graph graph, Args args, List<Pair> pairs, int uniformTotal,
                                     double noPathShare, long medianBidirNodes, int sourcesUsed) {
        System.out.printf("graph    : %s (%d nodes, %d edges)%n", graph.meta.name(), graph.nodeCount, graph.edgeCount);
        System.out.printf("%8s %6s %12s %13s %13s %12s%n", "distance", "pairs", "medianBfsNodes", "medianBidirNodes",
                "nodesSpeedup", "timeSpeedup");
        Map<Integer, List<Pair>> byDistance = new TreeMap<>();
        for (Pair p : pairs) byDistance.computeIfAbsent(p.distance(), k -> new ArrayList<>()).add(p);
        for (Map.Entry<Integer, List<Pair>> e : byDistance.entrySet()) {
            List<Pair> group = e.getValue();
            System.out.printf("%8d %6d %12.0f %13.0f %13.2f %12.2f%n", e.getKey(), group.size(),
                    median(group, Pair::bfsNodes), median(group, Pair::bidirNodes),
                    median(group, p -> nullable(p.nodesSpeedup())), median(group, p -> nullable(p.timeSpeedup())));
        }
        System.out.printf("uniform  : %d pairs, no-path %.1f%%, median bidir nodesExpanded %d, sources used %d of %d%n",
                uniformTotal, noPathShare * 100, medianBidirNodes, sourcesUsed, args.sources());
        System.out.printf("wrote    : %s/benchmark_*_%s.{csv,json}%n", args.outDir(), sanitize(graph.meta.name()));
    }

    private static BufferedWriter writer(Path file) throws IOException {
        return Files.newBufferedWriter(file, StandardCharsets.UTF_8);
    }

    private static String csv(String value) {
        return "\"" + value.replace("\"", "\"\"") + "\"";
    }

    private static String num(Double value, int decimals) {
        return value == null ? "" : String.format(Locale.ROOT, "%." + decimals + "f", value);
    }

    private static String num(double value, int decimals) {
        return String.format(Locale.ROOT, "%." + decimals + "f", value);
    }

    private static double nullable(Double value) {
        return value == null ? Double.NaN : value;
    }

    private static double median(List<Pair> group, java.util.function.ToDoubleFunction<Pair> field) {
        double[] values = new double[group.size()];
        int n = 0;
        for (Pair p : group) {
            double v = field.applyAsDouble(p);
            if (!Double.isNaN(v)) values[n++] = v;
        }
        if (n == 0) return Double.NaN;
        double[] used = Arrays.copyOf(values, n);
        Arrays.sort(used);
        return used.length % 2 == 1 ? used[used.length / 2] : (used[used.length / 2 - 1] + used[used.length / 2]) / 2;
    }

    private static double min(List<Pair> group, java.util.function.ToDoubleFunction<Pair> field) {
        double best = Double.NaN;
        for (Pair p : group) {
            double v = field.applyAsDouble(p);
            if (Double.isNaN(v)) continue;
            best = Double.isNaN(best) ? v : Math.min(best, v);
        }
        return best;
    }

    private static double max(List<Pair> group, java.util.function.ToDoubleFunction<Pair> field) {
        double best = Double.NaN;
        for (Pair p : group) {
            double v = field.applyAsDouble(p);
            if (Double.isNaN(v)) continue;
            best = Double.isNaN(best) ? v : Math.max(best, v);
        }
        return best;
    }

    private static long medianLong(List<Long> values) {
        if (values.isEmpty()) return 0;
        long[] sorted = new long[values.size()];
        for (int i = 0; i < sorted.length; i++) sorted[i] = values.get(i);
        Arrays.sort(sorted);
        return sorted[sorted.length / 2];
    }

    public static String sanitize(String name) {
        String cleaned = name.replaceAll("[^A-Za-z0-9]+", "_").replaceAll("^_+|_+$", "");
        return cleaned.isEmpty() ? "graph" : (cleaned.length() > 40 ? cleaned.substring(0, 40) : cleaned);
    }
}

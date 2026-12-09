package com.sixdegrees.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixdegrees.bench.Benchmark;
import com.sixdegrees.graph.Graph;
import com.sixdegrees.search.SearchResult;
import com.sixdegrees.search.SearchStats;
import com.sixdegrees.search.SearchWorkspace;
import com.sixdegrees.search.SolveService;
import com.sixdegrees.title.TitleIndex;
import io.javalin.Javalin;
import io.javalin.http.Context;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/** Local read-only HTTP API over one graph. Binds to loopback by default; there is no authentication. */
public final class Server {
    private static final String CSP = "default-src 'self'; img-src 'self' data:; style-src 'self'; "
            + "script-src 'self'; font-src 'self'; connect-src 'self'; object-src 'none'; "
            + "base-uri 'none'; frame-ancestors 'none'";
    private static final int MAX_BODY = 4096;
    private static final int MAX_LEVELS_PER_SIDE = 40; // display cap so a DEPTH_LIMIT payload stays small
    private static final String ERROR_BODY_ATTRIBUTE = "sixdegrees.errorBody";
    private static final ObjectMapper JSON = new ObjectMapper();

    private final Graph graph;
    private final SolveService service;
    private final TitleIndex titles;
    private final int maxDepthDefault;
    private final String graphName;
    private Map<String, Object> showcaseCache;

    private Server(Graph graph, int maxDepthDefault) {
        this.graph = graph;
        this.service = new SolveService(graph);
        this.titles = service.titles();
        this.maxDepthDefault = maxDepthDefault;
        this.graphName = Benchmark.sanitize(graph.meta.name());
    }

    public static void start(Graph graph, String host, int port, int maxDepthDefault) throws IOException {
        long startNanos = System.nanoTime();
        Server server = new Server(graph, maxDepthDefault);
        double loadSeconds = (System.nanoTime() - startNanos) / 1e9;
        Runtime rt = Runtime.getRuntime();
        long heapMb = (rt.totalMemory() - rt.freeMemory()) / (1024 * 1024);
        System.out.printf("loaded  : %s, %d nodes, %d edges, %d aliases in %.2f s, heap %d MB%n",
                graph.meta.name(), graph.nodeCount, graph.edgeCount, graph.aliasTitles.length, loadSeconds, heapMb);
        if (!(host.equals("127.0.0.1") || host.equals("localhost") || host.equals("::1"))) {
            System.out.println("warning : binding to " + host + " exposes this API with no authentication");
        }

        Javalin app = Javalin.create(config -> {
            config.jetty.host = host;
            config.jetty.port = port;
            config.routes.before(server::commonHeaders);
            config.routes.get("/api/info", ctx -> server.info(ctx));
            config.routes.get("/api/suggest", ctx -> server.suggest(ctx));
            config.routes.post("/api/solve", ctx -> server.solve(ctx));
            config.routes.get("/api/random-pair", ctx -> server.randomPair(ctx));
            config.routes.get("/api/showcase", ctx -> server.showcase(ctx));
            config.routes.get("/api/benchmark", ctx -> server.benchmark(ctx));
            config.routes.get("/", ctx -> server.staticFile(ctx, "index.html"));
            config.routes.get("/{name}", ctx -> server.asset(ctx));
            // The UI ships in sub-folders; each one keeps the flat, name-only check.
            for (String dir : new String[] {"css", "js", "vendor", "fonts"}) {
                config.routes.get("/" + dir + "/{name}", ctx -> server.assetIn(ctx, dir));
            }
            config.routes.error(404, ctx -> {
                // a handler may already have built a 404 body (ARTICLE_NOT_FOUND); keep exactly that
                Object stored = ctx.attribute(ERROR_BODY_ATTRIBUTE);
                write(ctx, 404, stored instanceof String json ? json
                        : "{\"ok\":false,\"error\":{\"code\":\"NOT_FOUND\",\"message\":\"no such endpoint or file\"}}");
            });
            config.routes.error(405, ctx -> error(ctx, 405, "METHOD_NOT_ALLOWED", "method not allowed", null));
            config.routes.exception(Exception.class, (e, ctx) -> {
                System.err.println("internal error: " + e.getClass().getName() + ": " + e.getMessage());
                error(ctx, 500, "INTERNAL_ERROR", "internal error", null);
            });
        });
        app.start();
        System.out.println("listening: http://" + host + ":" + port + "/  (Ctrl+C stops the server)");

        try {
            Thread.currentThread().join();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            app.stop();
        }
    }

    // ---- handlers ----

    private void commonHeaders(Context ctx) {
        ctx.header("Content-Security-Policy", CSP);
        ctx.header("X-Content-Type-Options", "nosniff");
        ctx.header("Referrer-Policy", "no-referrer");
        if (ctx.path().startsWith("/api")) ctx.header("Cache-Control", "no-store");
    }

    private void info(Context ctx) {
        Map<String, Object> data = map();
        data.put("name", graph.meta.name());
        data.put("source", graph.meta.source());
        data.put("synthetic", !"WIKIPEDIA_DUMP".equals(graph.meta.source()) && !"MINI_DUMP".equals(graph.meta.source()));
        data.put("wikiBaseUrl", graph.meta.wikiBaseUrl());
        data.put("nodes", graph.nodeCount);
        data.put("edges", graph.edgeCount);
        data.put("avgOutDegree", graph.avgOutDegree());
        data.put("maxDepthDefault", maxDepthDefault);
        data.put("benchmarkAvailable", Files.isRegularFile(summaryCsv()));
        ok(ctx, data);
    }

    private void suggest(Context ctx) {
        String q = ctx.queryParam("q");
        String limitRaw = ctx.queryParam("limit");
        List<Map<String, Object>> fields = new ArrayList<>();
        if (q == null || q.isBlank() || q.length() > 100) fields.add(field("q", "must be 1..100 characters"));
        int limit = 10;
        if (limitRaw != null && !limitRaw.isBlank()) {
            try {
                limit = Integer.parseInt(limitRaw.trim());
                if (limit < 1 || limit > 20) fields.add(field("limit", "must be 1..20"));
            } catch (NumberFormatException e) {
                fields.add(field("limit", "must be an integer 1..20"));
            }
        }
        if (!fields.isEmpty()) {
            validation(ctx, fields);
            return;
        }
        List<Map<String, Object>> out = new ArrayList<>();
        for (TitleIndex.Suggestion s : titles.suggest(q, limit)) {
            Map<String, Object> item = map();
            item.put("display", s.displayTitle());
            item.put("canonical", s.canonicalTitle());
            item.put("aliasOf", s.aliasOf());
            item.put("inDegree", s.inDegree());
            out.add(item);
        }
        ok(ctx, out);
    }

    private void solve(Context ctx) {
        long declared = ctx.contentLength();
        if (declared > MAX_BODY) {
            error(ctx, 413, "PAYLOAD_TOO_LARGE", "request body must be at most 4 KiB", null);
            return;
        }
        byte[] raw = ctx.bodyAsBytes();
        if (raw != null && raw.length > MAX_BODY) {
            error(ctx, 413, "PAYLOAD_TOO_LARGE", "request body must be at most 4 KiB", null);
            return;
        }
        JsonNode root;
        try {
            // bytes, not a String: the body charset header is unreliable and JSON is UTF-8 by definition
            root = JSON.readTree(raw == null || raw.length == 0 ? new byte[0] : raw);
        } catch (Exception e) {
            error(ctx, 400, "MALFORMED_JSON", "request body is not valid JSON", null);
            return;
        }
        if (root == null || !root.isObject()) {
            error(ctx, 400, "MALFORMED_JSON", "request body must be a JSON object", null);
            return;
        }

        List<Map<String, Object>> fields = new ArrayList<>();
        String from = textField(root, "from", fields);
        String to = textField(root, "to", fields);
        String algosRaw = root.hasNonNull("algos") ? root.get("algos").asText() : "both";
        if (!Set.of("both", "bfs", "bidir").contains(algosRaw)) fields.add(field("algos", "must be both, bfs or bidir"));
        int maxDepth = intField(root, "maxDepth", maxDepthDefault, 1, 20, fields);
        int repeats = intField(root, "repeats", 5, 1, 10, fields);
        if (!fields.isEmpty()) {
            validation(ctx, fields);
            return;
        }

        TitleIndex.Resolution fromRes = titles.resolve(from);
        if (fromRes instanceof TitleIndex.NotFound nf) {
            articleNotFound(ctx, "from", nf);
            return;
        }
        TitleIndex.Resolution toRes = titles.resolve(to);
        if (toRes instanceof TitleIndex.NotFound nf) {
            articleNotFound(ctx, "to", nf);
            return;
        }
        TitleIndex.Resolved a = (TitleIndex.Resolved) fromRes;
        TitleIndex.Resolved b = (TitleIndex.Resolved) toRes;

        SolveService.Comparison comparison;
        try {
            comparison = service.compare(a.node(), b.node(), new SolveService.Options(algos(algosRaw), maxDepth, repeats, 3000));
        } catch (SolveService.BusyException e) {
            error(ctx, 429, "BUSY", e.getMessage(), null);
            return;
        } catch (IllegalStateException e) {
            System.err.println("solve disagreement: " + e.getMessage());
            error(ctx, 500, "INTERNAL_ERROR", "internal error", null);
            return;
        }

        Map<String, Object> data = map();
        data.put("from", endpoint(a));
        data.put("to", endpoint(b));
        data.put("comparison", comparisonPayload(comparison));
        boolean found = comparison.path().length > 0;
        data.put("distance", found ? comparison.path().length - 1 : null);
        data.put("reason", comparison.primary() == null ? null : comparison.primary().reason());
        data.put("path", found ? pathPayload(comparison.path()) : null);
        data.put("alternate", comparison.alternate().length > 1 ? pathPayload(comparison.alternate()) : null);
        ok(ctx, data);
    }

    private void randomPair(Context ctx) {
        String raw = ctx.queryParam("distance");
        List<Map<String, Object>> fields = new ArrayList<>();
        if (raw == null || raw.isBlank()) fields.add(field("distance", "must be 1..8 or any"));
        int wanted = 0;
        boolean any = "any".equalsIgnoreCase(raw == null ? "" : raw.trim());
        if (!any && !fields.isEmpty()) {
            validation(ctx, fields);
            return;
        }
        if (!any) {
            try {
                wanted = Integer.parseInt(raw.trim());
                if (wanted < 1 || wanted > 8) fields.add(field("distance", "must be 1..8 or any"));
            } catch (NumberFormatException e) {
                fields.add(field("distance", "must be 1..8 or any"));
            }
            if (!fields.isEmpty()) {
                validation(ctx, fields);
                return;
            }
        }
        int[] found = new int[0];
        int distance = wanted;
        if (any) {
            Random random = new Random(System.nanoTime());
            List<Integer> order = new ArrayList<>(List.of(1, 2, 3, 4, 5, 6, 7, 8));
            java.util.Collections.shuffle(order, random);
            for (int candidate : order) {
                found = SolveService.randomPair(graph, random.nextLong(), candidate);
                if (found.length == 2) {
                    distance = candidate;
                    break;
                }
            }
        } else {
            found = SolveService.randomPair(graph, System.nanoTime(), wanted);
        }
        if (found.length != 2) {
            error(ctx, 404, "NO_PAIR_FOUND", "no pair at distance " + (any ? "1..8" : wanted) + " found within 50 source attempts", null);
            return;
        }
        Map<String, Object> data = map();
        data.put("from", shortEndpoint(found[0]));
        data.put("to", shortEndpoint(found[1]));
        data.put("distance", distance);
        ok(ctx, data);
    }

    private synchronized Map<String, Object> showcaseData() {
        if (showcaseCache != null) return showcaseCache;
        List<Map<String, Object>> entries = new ArrayList<>();
        SearchWorkspace ws = new SearchWorkspace(graph.nodeCount);
        Set<Long> used = new HashSet<>();
        Set<Integer> usedDistances = new HashSet<>();
        int[] preferred = {3, 4, 5};
        for (int distance : preferred) {
            if (entries.size() >= 3) break;
            int[] pair = findPair(distance, ws, used);
            if (pair == null) continue;
            entries.add(showcaseEntry(pair[0], pair[1], usedDistances));
        }
        if (entries.size() < 3) {
            for (int distance = 8; distance >= 1 && entries.size() < 3; distance--) {
                if (usedDistances.contains(distance)) continue;
                int[] pair = findPair(distance, ws, used);
                if (pair == null) continue;
                entries.add(showcaseEntry(pair[0], pair[1], usedDistances));
            }
        }
        entries.sort(Comparator.comparingInt(e -> (Integer) e.get("distance")));

        Map<String, Object> data = map();
        data.put("entries", entries);
        data.put("note", entries.isEmpty()
                ? "this graph has no reachable pair within 8 links, so there is nothing to showcase"
                : entries.size() + " pairs at the shortest available distances, computed once with seed 7 and cached in memory");
        showcaseCache = data;
        return data;
    }

    /** Deterministic seeded search for a pair at exactly {@code distance}. */
    private int[] findPair(int distance, SearchWorkspace ws, Set<Long> used) {
        Random random = new Random(7L * 1000 + distance);
        for (int attempt = 0; attempt < 60; attempt++) {
            int source = random.nextInt(graph.nodeCount);
            int[] dist = SolveService.distancesFrom(graph, ws, source, distance);
            int count = 0;
            for (int value : dist) if (value == distance) count++;
            if (count == 0) continue;
            int skip = random.nextInt(count);
            int seen = 0;
            for (int node = 0; node < dist.length; node++) {
                if (dist[node] != distance) continue;
                if (seen++ < skip) continue;
                long key = (long) source * graph.nodeCount + node;
                if (used.add(key)) return new int[]{source, node};
                break;
            }
        }
        return null;
    }

    private Map<String, Object> showcaseEntry(int source, int target, Set<Integer> usedDistances) {
        SolveService.Comparison comparison = service.compare(source, target,
                new SolveService.Options(SolveService.Algos.BOTH, 12, 3, 2000));
        usedDistances.add(comparison.path().length - 1);
        Map<String, Object> entry = map();
        entry.put("distance", comparison.path().length - 1);
        entry.put("from", shortEndpoint(source));
        entry.put("to", shortEndpoint(target));
        entry.put("comparison", comparisonPayload(comparison));
        entry.put("path", pathPayload(comparison.path()));
        return entry;
    }

    private void showcase(Context ctx) {
        ok(ctx, showcaseData());
    }

    private void benchmark(Context ctx) {
        Path summary = summaryCsv();
        if (!Files.isRegularFile(summary)) {
            error(ctx, 404, "NO_BENCHMARK", "run `bench --graph <file>` to produce results/ for this graph", null);
            return;
        }
        Path meta = Path.of("results", "benchmark_meta_" + graphName + ".json");
        Map<String, Object> data = map();
        try {
            data.put("summary", readSummaryCsv(summary));
            data.put("meta", Files.isRegularFile(meta) ? JSON.readValue(meta.toFile(), Object.class) : null);
        } catch (IOException e) {
            System.err.println("benchmark read failed: " + e.getClass().getName() + ": " + e.getMessage());
            error(ctx, 500, "INTERNAL_ERROR", "internal error", null);
            return;
        }
        Map<String, Object> files = map();
        files.put("summary", summary.getFileName().toString());
        files.put("meta", meta.getFileName().toString());
        data.put("files", files);
        ok(ctx, data);
    }

    // ---- static files ----

    private void asset(Context ctx) {
        String name = ctx.pathParam("name");
        if (name == null || !name.matches("[A-Za-z0-9._-]+")) {
            error(ctx, 404, "NOT_FOUND", "no such file", null);
            return;
        }
        staticFile(ctx, name);
    }

    private void assetIn(Context ctx, String dir) {
        String name = ctx.pathParam("name");
        if (name == null || !name.matches("[A-Za-z0-9._-]+")) {
            error(ctx, 404, "NOT_FOUND", "no such file", null);
            return;
        }
        staticFile(ctx, dir + "/" + name);
    }

    private void staticFile(Context ctx, String name) {
        try (InputStream in = Server.class.getResourceAsStream("/public/" + name)) {
            if (in == null) {
                error(ctx, 404, "NOT_FOUND", "no such file", null);
                return;
            }
            byte[] bytes = in.readAllBytes();
            String lower = name.toLowerCase(Locale.ROOT);
            ctx.contentType(mime(lower));
            ctx.header("Cache-Control", lower.endsWith(".html") || lower.endsWith(".js") || lower.endsWith(".css")
                    ? "no-cache" : "public, max-age=3600");
            ctx.result(bytes);
        } catch (IOException e) {
            System.err.println("static file failed: " + e.getClass().getName() + ": " + e.getMessage());
            error(ctx, 500, "INTERNAL_ERROR", "internal error", null);
        }
    }

    private static String mime(String name) {
        if (name.endsWith(".html") || name.endsWith(".htm")) return "text/html; charset=utf-8";
        if (name.endsWith(".css")) return "text/css; charset=utf-8";
        if (name.endsWith(".js")) return "text/javascript; charset=utf-8";
        if (name.endsWith(".json")) return "application/json; charset=utf-8";
        if (name.endsWith(".svg")) return "image/svg+xml";
        if (name.endsWith(".woff2")) return "font/woff2";
        if (name.endsWith(".txt")) return "text/plain; charset=utf-8";
        return "application/octet-stream";
    }

    // ---- payloads ----

    private Map<String, Object> endpoint(TitleIndex.Resolved resolved) {
        Map<String, Object> m = map();
        m.put("display", titles.displayTitle(resolved.canonicalTitle()));
        m.put("canonical", resolved.canonicalTitle());
        m.put("viaRedirect", resolved.viaRedirect() == null ? null : titles.displayTitle(resolved.viaRedirect()));
        return m;
    }

    private Map<String, Object> shortEndpoint(int node) {
        Map<String, Object> m = map();
        m.put("display", titles.displayTitle(graph.titles[node]));
        m.put("canonical", graph.titles[node]);
        return m;
    }

    private List<Map<String, Object>> pathPayload(int[] path) {
        List<Map<String, Object>> out = new ArrayList<>(path.length);
        for (int node : path) {
            Map<String, Object> step = map();
            step.put("display", titles.displayTitle(graph.titles[node]));
            step.put("canonical", graph.titles[node]);
            String url = titles.urlFor(node);
            step.put("url", url.isEmpty() ? null : url);
            out.add(step);
        }
        return out;
    }

    private Map<String, Object> comparisonPayload(SolveService.Comparison c) {
        Map<String, Object> m = map();
        m.put("bfs", algoPayload(c.bfs(), c.bfsMedianNanos(), c.bfsRuns()));
        m.put("bidir", algoPayload(c.bidir(), c.bidirMedianNanos(), c.bidirRuns()));
        SolveService.Speedups s = c.speedups();
        if (s == null) {
            m.put("speedups", null);
        } else {
            Map<String, Object> ratios = map();
            ratios.put("nodesExpanded", s.nodesExpanded());
            ratios.put("edgesExamined", s.edgesExamined());
            ratios.put("nodesDiscovered", s.nodesDiscovered());
            ratios.put("time", s.time());
            m.put("speedups", ratios);
        }
        m.put("distanceMatch", c.distanceMatch());
        m.put("warnings", c.warnings());
        return m;
    }

    private Map<String, Object> algoPayload(SearchResult result, long medianNanos, List<Long> runs) {
        if (result == null) return null;
        SearchStats stats = result.stats();
        Map<String, Object> m = map();
        m.put("algorithm", stats.algorithm());
        m.put("found", result.found());
        m.put("reason", result.reason());
        m.put("distance", result.found() ? result.distance() : null);
        m.put("nodesExpanded", stats.nodesExpanded());
        m.put("edgesExamined", stats.edgesExamined());
        m.put("nodesDiscovered", stats.nodesDiscovered());
        m.put("maxFrontier", stats.maxFrontier());
        m.put("levelsExpanded", stats.levelsExpanded());
        List<Map<String, Object>> levels = new ArrayList<>();
        List<com.sixdegrees.search.LevelStat> all = stats.levels();
        int from = Math.max(0, all.size() - MAX_LEVELS_PER_SIDE);
        for (int i = from; i < all.size(); i++) {
            com.sixdegrees.search.LevelStat level = all.get(i);
            Map<String, Object> item = map();
            item.put("side", String.valueOf(level.side()));
            item.put("level", level.level());
            item.put("frontierSize", level.frontierSize());
            item.put("edgesScanned", level.edgesScanned());
            item.put("newlyDiscovered", level.newlyDiscovered());
            item.put("completed", level.completed());
            levels.add(item);
        }
        m.put("levels", levels);
        m.put("levelsTruncated", all.size() > levels.size());
        m.put("medianNanos", medianNanos);
        m.put("runCount", runs.size());
        m.put("runNanos", runs);
        return m;
    }

    // ---- helpers ----

    private Path summaryCsv() {
        return Path.of("results", "benchmark_summary_" + graphName + ".csv");
    }

    private static List<Map<String, Object>> readSummaryCsv(Path file) throws IOException {
        List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
        List<Map<String, Object>> rows = new ArrayList<>();
        if (lines.isEmpty()) return rows;
        String[] header = lines.get(0).split(",");
        for (int i = 1; i < lines.size(); i++) {
            if (lines.get(i).isBlank()) continue;
            String[] cells = lines.get(i).split(",");
            Map<String, Object> row = map();
            for (int c = 0; c < header.length && c < cells.length; c++) {
                row.put(header[c].trim(), numberOrText(cells[c].trim()));
            }
            rows.add(row);
        }
        return rows;
    }

    private static Object numberOrText(String cell) {
        try {
            return Long.parseLong(cell);
        } catch (NumberFormatException ignored) {
            // not an integer
        }
        try {
            return Double.parseDouble(cell);
        } catch (NumberFormatException ignored) {
            return cell;
        }
    }

    private static SolveService.Algos algos(String raw) {
        return switch (raw) {
            case "bfs" -> SolveService.Algos.BFS;
            case "bidir" -> SolveService.Algos.BIDIR;
            default -> SolveService.Algos.BOTH;
        };
    }

    private static String textField(JsonNode root, String name, List<Map<String, Object>> fields) {
        JsonNode node = root.get(name);
        if (node == null || !node.isTextual() || node.asText().isBlank()) {
            fields.add(field(name, "must be a non-empty string"));
            return "";
        }
        String value = node.asText();
        if (value.length() > 200) fields.add(field(name, "must be at most 200 characters"));
        return value;
    }

    private static int intField(JsonNode root, String name, int fallback, int min, int max,
                                List<Map<String, Object>> fields) {
        JsonNode node = root.get(name);
        if (node == null || node.isNull()) return fallback;
        if (!node.isInt() && !node.isIntegralNumber()) {
            fields.add(field(name, "must be an integer " + min + ".." + max));
            return fallback;
        }
        int value = node.asInt();
        if (value < min || value > max) fields.add(field(name, "must be " + min + ".." + max));
        return value;
    }

    private static Map<String, Object> field(String name, String message) {
        Map<String, Object> m = map();
        m.put("field", name);
        m.put("message", message);
        return m;
    }

    private void articleNotFound(Context ctx, String fieldName, TitleIndex.NotFound notFound) {
        List<Map<String, Object>> suggestions = new ArrayList<>();
        for (TitleIndex.Suggestion s : notFound.suggestions()) {
            Map<String, Object> item = map();
            item.put("display", s.displayTitle());
            item.put("canonical", s.canonicalTitle());
            item.put("aliasOf", s.aliasOf());
            item.put("inDegree", s.inDegree());
            suggestions.add(item);
        }
        Map<String, Object> details = map();
        details.put("field", fieldName);
        details.put("suggestions", suggestions);
        error(ctx, 404, "ARTICLE_NOT_FOUND", "no article matches that input; see details.suggestions", details);
    }

    private static void validation(Context ctx, List<Map<String, Object>> fields) {
        Map<String, Object> details = map();
        details.put("fields", fields);
        error(ctx, 422, "VALIDATION_FAILED", "one or more fields are invalid", details);
    }

    private static void ok(Context ctx, Object data) {
        Map<String, Object> body = map();
        body.put("ok", true);
        body.put("data", data);
        write(ctx, 200, body);
    }

    private static void error(Context ctx, int status, String code, String message, Object details) {
        Map<String, Object> error = map();
        error.put("code", code);
        error.put("message", message);
        if (details != null) error.put("details", details);
        Map<String, Object> body = map();
        body.put("ok", false);
        body.put("error", error);
        write(ctx, status, body);
    }

    private static void write(Context ctx, int status, Object body) {
        try {
            String json = body instanceof String text ? text : JSON.writeValueAsString(body);
            if (status == 404) ctx.attribute(ERROR_BODY_ATTRIBUTE, json);
            ctx.status(status);
            ctx.contentType("application/json; charset=utf-8");
            ctx.result(json);
        } catch (Exception e) {
            ctx.status(500);
            ctx.result("{\"ok\":false,\"error\":{\"code\":\"INTERNAL_ERROR\",\"message\":\"internal error\"}}");
        }
    }

    private static Map<String, Object> map() {
        return new LinkedHashMap<>();
    }
}

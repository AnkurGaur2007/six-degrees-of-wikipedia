package com.sixdegrees.io;

import com.sixdegrees.graph.Graph;
import com.sixdegrees.graph.GraphMeta;

import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.lang.management.MemoryPoolMXBean;
import java.lang.management.MemoryType;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/** Builds the article link graph from Simple English Wikipedia SQL dumps (page, redirect, linktarget, pagelinks). */
public final class DumpBuilder {
    private static final int DROP_SRC_NS = 0;
    private static final int DROP_SRC_REDIRECT = 1;
    private static final int DROP_SRC_MISSING = 2;
    private static final int DROP_TGT_NS = 3;
    private static final int DROP_TGT_MISSING = 4;
    private static final int DROP_SELF = 5;
    private static final String[] DROP_NAMES = {
            "source not ns0", "source is redirect", "source page missing",
            "target not ns0", "target missing/red link", "self link"
    };

    private final Path dir;
    private final Path out;
    private final String wikiBaseUrl;
    private final String name;

    private String[] titleOfPage = new String[1 << 12];
    private byte[] pageKind = new byte[1 << 12]; // 1 = ns0 article, 2 = ns0 redirect
    private final Map<String, Integer> titleToPage = new HashMap<>();
    private int maxPageId;

    private int[] nodeOfPage;
    private String[] nodeTitles;

    private final Map<Integer, String> redirectTarget = new HashMap<>();
    private int[] rdFrom = new int[1 << 10];
    private String[] rdTo = new String[1 << 10];
    private int rdCount;
    private final List<String> aliasTitles = new ArrayList<>();
    private final List<Integer> aliasTargets = new ArrayList<>();

    private int[] ltNode = new int[1 << 10]; // 0 unknown, >0 node+1, -1 other namespace, -2 ns0 unresolved

    private int[] edgeFrom = new int[1 << 14];
    private int[] edgeTo = new int[1 << 14];
    private int edgeCount;

    private final long[] drops = new long[6];
    private long pageRows;
    private long ns0Articles;
    private long ns0Redirects;
    private long redirectRows;
    private long redirectsKept;
    private long redirectsDropped;
    private long linkRows;

    private DumpBuilder(Path dir, Path out, String wikiBaseUrl, String name) {
        this.dir = dir;
        this.out = out;
        this.wikiBaseUrl = wikiBaseUrl;
        this.name = name;
    }

    public static void build(Path dumpDir, Path out, String wikiBaseUrl, String name) throws IOException {
        new DumpBuilder(dumpDir, out, wikiBaseUrl, name).run();
    }

    private void run() throws IOException {
        long start = System.nanoTime();
        Path pageFile = find("-page.sql");
        if (pageFile == null) throw new IOException("no *-page.sql[.gz] in " + dir);
        Path redirectFile = find("-redirect.sql");
        Path pagelinksFile = find("-pagelinks.sql");
        if (pagelinksFile == null) throw new IOException("no *-pagelinks.sql[.gz] in " + dir);
        Path linktargetFile = find("-linktarget.sql");

        long t = System.nanoTime();
        readPages(pageFile);
        log("page", t, pageRows + " rows, ns0 articles " + ns0Articles + ", ns0 redirects " + ns0Redirects);

        t = System.nanoTime();
        buildNodes();
        log("nodes", t, nodeTitles.length + " nodes");

        t = System.nanoTime();
        readRedirects(redirectFile);
        log("redirect", t, "kept " + redirectsKept + ", dropped " + redirectsDropped);

        String[] plColumns = pagelinksColumns(pagelinksFile);
        boolean newSchema = indexOf(plColumns, "pl_target_id") >= 0;
        if (plColumns == null) throw new IOException("pagelinks schema not found in " + pagelinksFile);

        t = System.nanoTime();
        if (newSchema) {
            if (linktargetFile == null) throw new IOException("pagelinks has pl_target_id but no *-linktarget.sql[.gz] in " + dir);
            readLinkTarget(linktargetFile);
            log("linktarget", t, "resolved targets ready");
        } else {
            log("linktarget", t, "not needed (legacy pagelinks schema)");
        }

        t = System.nanoTime();
        readPagelinks(pagelinksFile, newSchema);
        log("pagelinks", t, linkRows + " rows, " + edgeCount + " kept");

        t = System.nanoTime();
        GraphMeta meta = new GraphMeta(name, "WIKIPEDIA_DUMP", wikiBaseUrl,
                Instant.now().truncatedTo(ChronoUnit.SECONDS).toString(),
                notes(pageFile, redirectFile, linktargetFile, pagelinksFile));
        int[] aliasTargetArray = new int[aliasTargets.size()];
        for (int i = 0; i < aliasTargetArray.length; i++) aliasTargetArray[i] = aliasTargets.get(i);
        Graph g = Graph.fromEdges(nodeTitles, aliasTitles.toArray(new String[0]), aliasTargetArray,
                edgeFrom, edgeTo, edgeCount, meta);
        GraphIO.write(out, g);
        log("graph", t, g.edgeCount + " edges after duplicate removal");

        report(g, start);
    }

    private String notes(Path page, Path redirect, Path linktarget, Path pagelinks) {
        StringBuilder sb = new StringBuilder("Built from ");
        sb.append(page.getFileName());
        if (redirect != null) sb.append(", ").append(redirect.getFileName());
        if (linktarget != null) sb.append(", ").append(linktarget.getFileName());
        sb.append(", ").append(pagelinks.getFileName());
        sb.append("; links include template/navbox links");
        return sb.toString();
    }

    private void readPages(Path file) throws IOException {
        SqlDumpReader.read(file, new SqlDumpReader.Handler() {
            private int id = -1;
            private int ns = -1;
            private int title = -1;
            private int redirect = -1;

            @Override
            public void schema(String table, String[] columns) {
                if (!table.equals("page")) return;
                id = indexOf(columns, "page_id");
                ns = indexOf(columns, "page_namespace");
                title = indexOf(columns, "page_title");
                redirect = indexOf(columns, "page_is_redirect");
            }

            @Override
            public void row(SqlDumpReader.Row r) {
                if (id < 0) return;
                pageRows++;
                if (r.getLong(ns) != 0) return;
                int pageId = (int) r.getLong(id);
                String t = canonical(r.getString(title));
                ensurePage(pageId);
                titleOfPage[pageId] = t;
                if (r.getLong(redirect) != 0) {
                    pageKind[pageId] = 2;
                    ns0Redirects++;
                } else {
                    pageKind[pageId] = 1;
                    ns0Articles++;
                }
                titleToPage.put(t, pageId);
                if (pageId > maxPageId) maxPageId = pageId;
            }
        });
    }

    private void buildNodes() {
        nodeOfPage = new int[maxPageId + 1];
        Arrays.fill(nodeOfPage, -1);
        String[] titles = new String[(int) ns0Articles];
        int k = 0;
        for (int id = 1; id <= maxPageId; id++) {
            if (pageKind[id] == 1) {
                titles[k] = titleOfPage[id];
                nodeOfPage[id] = k;
                k++;
            }
        }
        nodeTitles = titles;
    }

    private void readRedirects(Path file) throws IOException {
        if (file == null) return;
        SqlDumpReader.read(file, new SqlDumpReader.Handler() {
            private int from = -1;
            private int ns;
            private int title;
            private int interwiki;

            @Override
            public void schema(String table, String[] columns) {
                if (!table.equals("redirect")) return;
                from = indexOf(columns, "rd_from");
                ns = indexOf(columns, "rd_namespace");
                title = indexOf(columns, "rd_title");
                interwiki = indexOf(columns, "rd_interwiki");
            }

            @Override
            public void row(SqlDumpReader.Row r) {
                if (from < 0) return;
                redirectRows++;
                int pageId = (int) r.getLong(from);
                if (pageId <= 0 || pageId > maxPageId || pageKind[pageId] != 2) {
                    redirectsDropped++;
                    return;
                }
                if (r.getLong(ns) != 0) {
                    redirectsDropped++;
                    return;
                }
                if (interwiki >= 0) {
                    String iw = r.getString(interwiki);
                    if (iw != null && !iw.isEmpty()) {
                        redirectsDropped++;
                        return;
                    }
                }
                String t = canonical(r.getString(title));
                if (t.isEmpty()) return;
                addRedirect(pageId, t);
            }
        });
        for (int i = 0; i < rdCount; i++) {
            int node = resolveChain(rdFrom[i]);
            if (node < 0) {
                redirectsDropped++;
                continue;
            }
            aliasTitles.add(titleOfPage[rdFrom[i]]);
            aliasTargets.add(node);
            redirectsKept++;
        }
    }

    private void addRedirect(int pageId, String target) {
        if (rdCount == rdFrom.length) {
            rdFrom = Arrays.copyOf(rdFrom, rdCount * 2);
            rdTo = Arrays.copyOf(rdTo, rdCount * 2);
        }
        rdFrom[rdCount] = pageId;
        rdTo[rdCount] = target;
        rdCount++;
        redirectTarget.put(pageId, target);
    }

    private void readLinkTarget(Path file) throws IOException {
        SqlDumpReader.read(file, new SqlDumpReader.Handler() {
            private int id = -1;
            private int ns;
            private int title;

            @Override
            public void schema(String table, String[] columns) {
                if (!table.equals("linktarget")) return;
                id = indexOf(columns, "lt_id");
                ns = indexOf(columns, "lt_namespace");
                title = indexOf(columns, "lt_title");
            }

            @Override
            public void row(SqlDumpReader.Row r) {
                if (id < 0) return;
                int ltId = (int) r.getLong(id);
                ensureLinkTarget(ltId);
                if (r.getLong(ns) != 0) {
                    ltNode[ltId] = -1;
                    return;
                }
                int node = resolveTitle(canonical(r.getString(title)));
                ltNode[ltId] = node < 0 ? -2 : node + 1;
            }
        });
    }

    private void readPagelinks(Path file, boolean newSchema) throws IOException {
        SqlDumpReader.read(file, new SqlDumpReader.Handler() {
            private int from = -1;
            private int fromNs = -1;
            private int targetId = -1;
            private int ns = -1;
            private int title = -1;

            @Override
            public void schema(String table, String[] columns) {
                if (!table.equals("pagelinks")) return;
                from = indexOf(columns, "pl_from");
                fromNs = indexOf(columns, "pl_from_namespace");
                targetId = indexOf(columns, "pl_target_id");
                ns = indexOf(columns, "pl_namespace");
                title = indexOf(columns, "pl_title");
            }

            @Override
            public void row(SqlDumpReader.Row r) {
                if (from < 0) return;
                linkRows++;
                long sourceNs = fromNs >= 0 ? r.getLong(fromNs) : 0;
                if (sourceNs != 0) {
                    drops[DROP_SRC_NS]++;
                    return;
                }
                int pageId = (int) r.getLong(from);
                int sourceNode = pageId > 0 && pageId <= maxPageId ? nodeOfPage[pageId] : -1;
                if (sourceNode < 0) {
                    if (pageId > 0 && pageId <= maxPageId && pageKind[pageId] == 2) drops[DROP_SRC_REDIRECT]++;
                    else drops[DROP_SRC_MISSING]++;
                    return;
                }
                int targetNode;
                if (newSchema) {
                    int ltId = (int) r.getLong(targetId);
                    int code = ltId > 0 && ltId < ltNode.length ? ltNode[ltId] : 0;
                    if (code == -1) {
                        drops[DROP_TGT_NS]++;
                        return;
                    }
                    if (code <= 0) {
                        drops[DROP_TGT_MISSING]++;
                        return;
                    }
                    targetNode = code - 1;
                } else {
                    long targetNs = ns >= 0 ? r.getLong(ns) : 0;
                    if (targetNs != 0) {
                        drops[DROP_TGT_NS]++;
                        return;
                    }
                    targetNode = resolveTitle(canonical(r.getString(title)));
                    if (targetNode < 0) {
                        drops[DROP_TGT_MISSING]++;
                        return;
                    }
                }
                if (targetNode == sourceNode) {
                    drops[DROP_SELF]++;
                    return;
                }
                addEdge(sourceNode, targetNode);
            }
        });
    }

    /** Follows up to 5 redirect hops from a redirect page to its article node, or -1. */
    private int resolveChain(int fromPage) {
        int page = fromPage;
        for (int hop = 0; hop < 5; hop++) {
            String next = redirectTarget.get(page);
            if (next == null) return -1;
            Integer nextPage = titleToPage.get(next);
            if (nextPage == null) return -1;
            page = nextPage;
            if (page == fromPage) return -1;
            if (pageKind[page] != 2) return nodeOfPage[page];
        }
        return -1;
    }

    private int resolveTitle(String title) {
        Integer pageId = titleToPage.get(title);
        if (pageId == null) return -1;
        if (pageKind[pageId] == 2) return resolveChain(pageId);
        return nodeOfPage[pageId];
    }

    private String[] pagelinksColumns(Path file) throws IOException {
        final String[][] holder = new String[1][];
        try {
            SqlDumpReader.read(file, new SqlDumpReader.Handler() {
                @Override
                public void schema(String table, String[] columns) {
                    if (table.equals("pagelinks") && holder[0] == null) {
                        holder[0] = columns;
                        throw new SchemaFound();
                    }
                }
            });
        } catch (SchemaFound e) {
            // header read; rows are streamed later
        }
        return holder[0];
    }

    private static final class SchemaFound extends RuntimeException {
    }

    private void ensurePage(int pageId) {
        if (pageId < titleOfPage.length) return;
        int cap = titleOfPage.length;
        while (cap <= pageId) cap <<= 1;
        titleOfPage = Arrays.copyOf(titleOfPage, cap);
        pageKind = Arrays.copyOf(pageKind, cap);
    }

    private void ensureLinkTarget(int ltId) {
        if (ltId < ltNode.length) return;
        int cap = Math.max(ltNode.length, 1024);
        while (cap <= ltId) cap <<= 1;
        ltNode = Arrays.copyOf(ltNode, cap);
    }

    private void addEdge(int from, int to) {
        if (edgeCount == edgeFrom.length) {
            edgeFrom = Arrays.copyOf(edgeFrom, edgeCount * 2);
            edgeTo = Arrays.copyOf(edgeTo, edgeCount * 2);
        }
        edgeFrom[edgeCount] = from;
        edgeTo[edgeCount] = to;
        edgeCount++;
    }

    private Path find(String suffix) throws IOException {
        List<Path> matches = new ArrayList<>();
        try (Stream<Path> files = Files.list(dir)) {
            files.filter(Files::isRegularFile).filter(p -> {
                String n = p.getFileName().toString();
                return n.endsWith(suffix) || n.endsWith(suffix + ".gz");
            }).forEach(matches::add);
        }
        matches.sort(Comparator.comparing(p -> p.getFileName().toString()));
        return matches.isEmpty() ? null : matches.get(0);
    }

    private static int indexOf(String[] columns, String name) {
        if (columns == null) return -1;
        for (int i = 0; i < columns.length; i++) {
            if (columns[i].equalsIgnoreCase(name)) return i;
        }
        return -1;
    }

    private static String canonical(String title) {
        return title == null ? "" : title.replace(' ', '_');
    }

    private void log(String phase, long startNanos, String summary) {
        System.out.printf("%-10s %s (%.2f s)%n", phase, summary, (System.nanoTime() - startNanos) / 1e9);
    }

    private void report(Graph g, long startNanos) throws IOException {
        System.out.println("page rows        : " + pageRows);
        System.out.println("articles (ns0)   : " + ns0Articles);
        System.out.println("redirect pages   : " + ns0Redirects + " (" + redirectRows + " redirect rows)");
        System.out.println("redirects        : kept " + redirectsKept + ", dropped " + redirectsDropped);
        System.out.println("nodes            : " + g.nodeCount);
        System.out.println("aliases          : " + g.aliasTitles.length);
        System.out.println("link rows        : " + linkRows);
        System.out.println("rows kept        : " + edgeCount);
        for (int i = 0; i < drops.length; i++) {
            System.out.println("dropped          : " + DROP_NAMES[i] + " " + drops[i]);
        }
        System.out.println("duplicate edges  : " + (edgeCount - g.edgeCount));
        System.out.println("edges            : " + g.edgeCount);
        System.out.println("wrote            : " + out + " (" + Files.size(out) + " bytes)");
        System.out.printf("total            : %.2f s, peak heap %d MB%n",
                (System.nanoTime() - startNanos) / 1e9, peakHeapMb());
    }

    private static long peakHeapMb() {
        long sum = 0;
        for (MemoryPoolMXBean pool : ManagementFactory.getMemoryPoolMXBeans()) {
            if (pool.getType() == MemoryType.HEAP) sum += pool.getPeakUsage().getUsed();
        }
        return sum / (1024 * 1024);
    }
}

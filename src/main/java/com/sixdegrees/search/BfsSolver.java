package com.sixdegrees.search;

import com.sixdegrees.graph.Graph;

import java.util.ArrayList;
import java.util.List;

/** Standard level-order BFS on forward edges. Stops the moment the target is discovered. */
public final class BfsSolver {
    private BfsSolver() {
    }

    public static SearchResult solve(Graph g, SearchWorkspace ws, int source, int target, int maxDepth) {
        ws.begin();
        final int gen = ws.generation;
        if (source == target) {
            return new SearchResult(true, 0, new int[]{source}, "SAME_NODE",
                    new SearchStats("bfs", 0, 0, 1, 1, 0, List.of(), 0));
        }
        ws.stampF[source] = gen;
        ws.parentF[source] = -1;
        ws.distF[source] = 0;
        ws.qF[0] = source;

        int lo = 0;
        int hi = 1;
        int level = 0;
        long expanded = 0;
        long edges = 0;
        long discovered = 1;
        int maxFrontier = 1;
        List<LevelStat> levels = new ArrayList<>();

        while (lo < hi) {
            if (level >= maxDepth) {
                return new SearchResult(false, -1, new int[0], "DEPTH_LIMIT",
                        new SearchStats("bfs", expanded, edges, discovered, maxFrontier, levels.size(), levels, 0));
            }
            int levelEnd = hi;
            int frontier = levelEnd - lo;
            if (frontier > maxFrontier) maxFrontier = frontier;
            long edges0 = edges;
            int found = -1;
            boolean completed = true;
            for (int i = lo; i < levelEnd && found < 0; i++) {
                int u = ws.qF[i];
                expanded++;
                int end = g.fwdOff[u + 1];
                for (int e = g.fwdOff[u]; e < end; e++) {
                    int v = g.fwdAdj[e];
                    edges++;
                    if (ws.stampF[v] == gen) continue;
                    ws.stampF[v] = gen;
                    ws.parentF[v] = u;
                    ws.distF[v] = ws.distF[u] + 1;
                    ws.qF[hi++] = v;
                    if (v == target) {
                        found = v;
                        completed = false;
                        break;
                    }
                }
            }
            int newNodes = hi - levelEnd;
            discovered += newNodes;
            levels.add(new LevelStat('F', level, frontier, edges - edges0, newNodes, completed));
            if (found >= 0) {
                return new SearchResult(true, ws.distF[found], pathTo(found, ws), "FOUND",
                        new SearchStats("bfs", expanded, edges, discovered, maxFrontier, levels.size(), levels, 0));
            }
            lo = levelEnd;
            level++;
        }
        return new SearchResult(false, -1, new int[0], "NO_PATH",
                new SearchStats("bfs", expanded, edges, discovered, maxFrontier, levels.size(), levels, 0));
    }

    static int[] pathTo(int node, SearchWorkspace ws) {
        int[] path = new int[ws.distF[node] + 1];
        int v = node;
        for (int i = path.length - 1; i >= 0; i--) {
            path[i] = v;
            v = ws.parentF[v];
        }
        return path;
    }
}

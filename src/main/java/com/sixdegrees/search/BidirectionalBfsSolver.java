package com.sixdegrees.search;

import com.sixdegrees.graph.Graph;

import java.util.ArrayList;
import java.util.List;

/**
 * Bidirectional BFS: forward search on out-edges from the source, backward search on in-edges
 * from the target. Exactly one side advances per round, the side with the smaller frontier.
 * Why the early exit is exact: while a side expands level L+1, every node of the other side
 * that is already discovered has distance at most the other side's level count B (whole levels
 * only), and a neighbour just discovered here has distance exactly L+1, so a meeting gives
 * distF + distB = (L+1) + B, the length of a full path through that node.
 */
public final class BidirectionalBfsSolver {
    private BidirectionalBfsSolver() {
    }

    public static SearchResult solve(Graph g, SearchWorkspace ws, int source, int target, int maxDepth) {
        ws.begin();
        final int gen = ws.generation;
        if (source == target) {
            return new SearchResult(true, 0, new int[]{source}, "SAME_NODE",
                    new SearchStats("bidir", 0, 0, 1, 1, 0, List.of(), 0));
        }
        ws.stampF[source] = gen;
        ws.parentF[source] = -1;
        ws.distF[source] = 0;
        ws.qF[0] = source;
        ws.stampB[target] = gen;
        ws.parentB[target] = -1;
        ws.distB[target] = 0;
        ws.qB[0] = target;

        int fLo = 0;
        int fHi = 1;
        int bLo = 0;
        int bHi = 1;
        int levelsF = 0;
        int levelsB = 0;
        long expanded = 0;
        long edges = 0;
        long discovered = 2;
        int maxFrontier = 1;
        List<LevelStat> levels = new ArrayList<>();

        while (true) {
            int fSize = fHi - fLo;
            int bSize = bHi - bLo;
            // an empty frontier means that side exhausted its reachable set, so no path exists at all
            if (fSize == 0 || bSize == 0) {
                return new SearchResult(false, -1, new int[0], "NO_PATH",
                        new SearchStats("bidir", expanded, edges, discovered, maxFrontier, levels.size(), levels, 0));
            }
            if (levelsF + levelsB >= maxDepth) {
                return new SearchResult(false, -1, new int[0], "DEPTH_LIMIT",
                        new SearchStats("bidir", expanded, edges, discovered, maxFrontier, levels.size(), levels, 0));
            }
            boolean forward = fSize <= bSize;
            int meet;
            if (forward) {
                int levelEnd = fHi;
                if (levelEnd - fLo > maxFrontier) maxFrontier = levelEnd - fLo;
                long edges0 = edges;
                int found = -1;
                boolean completed = true;
                for (int i = fLo; i < levelEnd && found < 0; i++) {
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
                        ws.qF[fHi++] = v;
                        discovered++;
                        if (ws.stampB[v] == gen) {
                            found = v;
                            completed = false;
                            break;
                        }
                    }
                }
                levels.add(new LevelStat('F', levelsF, levelEnd - fLo, edges - edges0, fHi - levelEnd, completed));
                levelsF++;
                fLo = levelEnd;
                meet = found;
            } else {
                int levelEnd = bHi;
                if (levelEnd - bLo > maxFrontier) maxFrontier = levelEnd - bLo;
                long edges0 = edges;
                int found = -1;
                boolean completed = true;
                for (int i = bLo; i < levelEnd && found < 0; i++) {
                    int u = ws.qB[i];
                    expanded++;
                    int end = g.revOff[u + 1];
                    for (int e = g.revOff[u]; e < end; e++) {
                        int v = g.revAdj[e];
                        edges++;
                        if (ws.stampB[v] == gen) continue;
                        ws.stampB[v] = gen;
                        ws.parentB[v] = u;
                        ws.distB[v] = ws.distB[u] + 1;
                        ws.qB[bHi++] = v;
                        discovered++;
                        if (ws.stampF[v] == gen) {
                            found = v;
                            completed = false;
                            break;
                        }
                    }
                }
                levels.add(new LevelStat('B', levelsB, levelEnd - bLo, edges - edges0, bHi - levelEnd, completed));
                levelsB++;
                bLo = levelEnd;
                meet = found;
            }
            if (meet >= 0) {
                int distance = ws.distF[meet] + ws.distB[meet];
                return new SearchResult(true, distance, buildPath(meet, ws), "FOUND",
                        new SearchStats("bidir", expanded, edges, discovered, maxFrontier, levels.size(), levels, 0));
            }
        }
    }

    private static int[] buildPath(int meet, SearchWorkspace ws) {
        int df = ws.distF[meet];
        int[] path = new int[df + ws.distB[meet] + 1];
        int v = meet;
        for (int i = df; i >= 0; i--) {
            path[i] = v;
            v = ws.parentF[v];
        }
        v = ws.parentB[meet];
        for (int i = df + 1; i < path.length; i++) {
            path[i] = v;
            v = ws.parentB[v];
        }
        return path;
    }
}

package com.sixdegrees.gen;

import com.sixdegrees.graph.Graph;
import com.sixdegrees.graph.GraphMeta;

/** Eight nodes A..H with hand-written edges; contains a duplicate edge, a self loop and an isolated node. */
public final class TinyGraph {
    private TinyGraph() {
    }

    public static Graph make() {
        String[] titles = {"A", "B", "C", "D", "E", "F", "G", "H"};
        int[] from = {0, 0, 1, 0, 1, 2, 3, 4, 6, 2};
        int[] to = {1, 1, 1, 6, 2, 3, 4, 5, 5, 0};
        GraphMeta meta = new GraphMeta("Tiny (8 nodes)", "TINY", "", "1970-01-01T00:00:00Z",
                "Hand-built tiny graph: A->B (twice), B->B, A->G, B->C, C->D, D->E, E->F, G->F, C->A; H isolated");
        return Graph.fromEdges(titles, new String[0], new int[0], from, to, from.length, meta);
    }
}

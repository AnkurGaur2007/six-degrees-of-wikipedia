package com.sixdegrees.gen;

import com.sixdegrees.graph.Graph;
import com.sixdegrees.graph.GraphMeta;

import java.util.Arrays;
import java.util.Random;

/** Deterministic synthetic graph: exponential out-degrees, 80% popularity-urn targets. */
public final class GraphGenerator {
    private GraphGenerator() {
    }

    public static Graph generate(int nodes, double avgDegree, long seed) {
        Random rnd = new Random(seed);
        String[] titles = new String[nodes];
        for (int i = 0; i < nodes; i++) titles[i] = String.format("Synthetic_Article_%06d", i);

        int capacity = Math.max(16, (int) (nodes * avgDegree) + nodes);
        int[] urn = new int[capacity];
        for (int i = 0; i < nodes; i++) urn[i] = i;
        int urnSize = nodes;
        int[] from = new int[capacity];
        int[] to = new int[capacity];
        int k = 0;
        int cap = Math.max(1, (int) Math.round(5 * avgDegree));
        for (int u = 0; u < nodes; u++) {
            double draw = rnd.nextDouble();
            int deg = (int) Math.round(-avgDegree * Math.log(1 - draw));
            if (deg < 1) deg = 1;
            if (deg > cap) deg = cap;
            for (int j = 0; j < deg; j++) {
                int v = rnd.nextDouble() < 0.8 ? urn[rnd.nextInt(urnSize)] : rnd.nextInt(nodes);
                if (urnSize == urn.length) urn = Arrays.copyOf(urn, urn.length * 2);
                urn[urnSize++] = v;
                if (k == from.length) {
                    from = Arrays.copyOf(from, k * 2);
                    to = Arrays.copyOf(to, k * 2);
                }
                from[k] = u;
                to[k] = v;
                k++;
            }
        }
        GraphMeta meta = new GraphMeta(
                "Synthetic (nodes=" + nodes + ", avgDegree=" + avgDegree + ", seed=" + seed + ")",
                "SYNTHETIC", "", "1970-01-01T00:00:00Z", "Synthetic graph; NOT Wikipedia data");
        return Graph.fromEdges(titles, new String[0], new int[0], from, to, k, meta);
    }
}

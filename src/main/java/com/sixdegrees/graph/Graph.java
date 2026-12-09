package com.sixdegrees.graph;

import java.util.Arrays;

/** Immutable directed graph: titles, redirect aliases, forward CSR and reverse CSR (rows ascending). */
public final class Graph {
    public final GraphMeta meta;
    public final int nodeCount;
    public final int edgeCount;
    public final String[] titles;
    public final String[] aliasTitles;
    public final int[] aliasTargets;
    public final int[] fwdOff;
    public final int[] fwdAdj;
    public final int[] revOff;
    public final int[] revAdj;

    private Graph(GraphMeta meta, String[] titles, String[] aliasTitles, int[] aliasTargets,
                  int[] fwdOff, int[] fwdAdj, int edgeCount) {
        this.meta = meta;
        this.titles = titles;
        this.nodeCount = titles.length;
        this.edgeCount = edgeCount;
        this.aliasTitles = aliasTitles == null ? new String[0] : aliasTitles;
        this.aliasTargets = aliasTargets == null ? new int[0] : aliasTargets;
        this.fwdOff = fwdOff;
        this.fwdAdj = fwdAdj;
        this.revOff = new int[nodeCount + 1];
        this.revAdj = new int[edgeCount];
        buildReverse(nodeCount, fwdOff, fwdAdj, revOff, revAdj);
    }

    public int outDegree(int u) {
        return fwdOff[u + 1] - fwdOff[u];
    }

    public int inDegree(int u) {
        return revOff[u + 1] - revOff[u];
    }

    public double avgOutDegree() {
        return nodeCount == 0 ? 0.0 : (double) edgeCount / nodeCount;
    }

    /**
     * Builds the graph from a raw edge list: drops out-of-range endpoints and self loops, removes
     * duplicate edges, and builds both CSRs with two stable counting-sort passes in O(N + M).
     */
    public static Graph fromEdges(String[] titles, String[] aliasTitles, int[] aliasTargets,
                                  int[] from, int[] to, int edgeCount, GraphMeta meta) {
        final int n = titles.length;
        int[] tf = new int[edgeCount];
        int[] tt = new int[edgeCount];
        int k = 0;
        for (int i = 0; i < edgeCount; i++) {
            int u = from[i];
            int v = to[i];
            if (u < 0 || u >= n || v < 0 || v >= n || u == v) continue;
            tf[k] = u;
            tt[k] = v;
            k++;
        }

        int[] cnt = new int[Math.max(n, 1)];
        for (int i = 0; i < k; i++) cnt[tt[i]]++;
        int[] cur = new int[n + 1];
        for (int i = 0; i < n; i++) cur[i + 1] = cur[i] + cnt[i];
        int[] sf = new int[k];
        int[] st = new int[k];
        int[] pos = cur.clone();
        for (int i = 0; i < k; i++) {
            int p = pos[tt[i]]++;
            sf[p] = tf[i];
            st[p] = tt[i];
        }

        // second stable counting sort, by source: rows are now sorted by (source, target), so equals are adjacent
        Arrays.fill(cnt, 0);
        for (int i = 0; i < k; i++) cnt[sf[i]]++;
        int[] gf = tf;
        int[] gt = tt;
        int[] cursor = new int[n + 1];
        for (int i = 0; i < n; i++) cursor[i + 1] = cursor[i] + cnt[i];
        int[] write = cursor.clone();
        for (int i = 0; i < k; i++) {
            int p = write[sf[i]]++;
            gf[p] = sf[i];
            gt[p] = st[i];
        }
        int[] distinct = new int[n];
        int pu = -1;
        int pv = -1;
        for (int i = 0; i < k; i++) {
            if (gf[i] == pu && gt[i] == pv) continue;
            distinct[gf[i]]++;
            pu = gf[i];
            pv = gt[i];
        }
        int[] fwdOff = new int[n + 1];
        for (int i = 0; i < n; i++) fwdOff[i + 1] = fwdOff[i] + distinct[i];
        int m = fwdOff[n];
        int[] fwdAdj = new int[m];
        int[] cur2 = fwdOff.clone();
        pu = -1;
        pv = -1;
        for (int i = 0; i < k; i++) {
            if (gf[i] == pu && gt[i] == pv) continue;
            fwdAdj[cur2[gf[i]]++] = gt[i];
            pu = gf[i];
            pv = gt[i];
        }
        return new Graph(meta, titles, aliasTitles, aliasTargets, fwdOff, fwdAdj, m);
    }

    /** Rebuilds the reverse CSR from an existing forward CSR using counting sort. */
    public static Graph fromCsr(String[] titles, String[] aliasTitles, int[] aliasTargets,
                                int[] fwdOff, int[] fwdAdj, GraphMeta meta) {
        return new Graph(meta, titles, aliasTitles, aliasTargets, fwdOff, fwdAdj, fwdAdj.length);
    }

    static void buildReverse(int n, int[] fwdOff, int[] fwdAdj, int[] revOff, int[] revAdj) {
        for (int u = 0; u < n; u++) {
            for (int e = fwdOff[u]; e < fwdOff[u + 1]; e++) revOff[fwdAdj[e] + 1]++;
        }
        for (int i = 0; i < n; i++) revOff[i + 1] += revOff[i];
        int[] w = revOff.clone();
        for (int u = 0; u < n; u++) {
            for (int e = fwdOff[u]; e < fwdOff[u + 1]; e++) revAdj[w[fwdAdj[e]]++] = u;
        }
    }
}

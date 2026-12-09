package com.sixdegrees.search;

import java.util.Arrays;

/** Reusable per-search arrays; generation stamps avoid O(N) clearing between searches. */
public final class SearchWorkspace {
    public final int nodeCount;
    public final int[] stampF;
    public final int[] stampB;
    public final int[] parentF;
    public final int[] parentB;
    public final int[] distF;
    public final int[] distB;
    public final int[] qF;
    public final int[] qB;
    public int generation;

    public SearchWorkspace(int nodeCount) {
        this.nodeCount = nodeCount;
        this.stampF = new int[nodeCount];
        this.stampB = new int[nodeCount];
        this.parentF = new int[nodeCount];
        this.parentB = new int[nodeCount];
        this.distF = new int[nodeCount];
        this.distB = new int[nodeCount];
        this.qF = new int[nodeCount];
        this.qB = new int[nodeCount];
    }

    public void begin() {
        generation++;
        if (generation == 0) {
            Arrays.fill(stampF, 0);
            Arrays.fill(stampB, 0);
            generation = 1;
        }
    }
}

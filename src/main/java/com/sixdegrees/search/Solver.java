package com.sixdegrees.search;

import com.sixdegrees.graph.Graph;

/** A solver: solves one pair without touching the clock. */
@FunctionalInterface
public interface Solver {
    SearchResult solve(Graph graph, SearchWorkspace ws, int source, int target, int maxDepth);
}

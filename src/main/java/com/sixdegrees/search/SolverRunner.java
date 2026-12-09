package com.sixdegrees.search;

import com.sixdegrees.graph.Graph;

/** Runs one solve call and stores the elapsed nanoseconds in its stats. */
public final class SolverRunner {
    private SolverRunner() {
    }

    public static SearchResult run(Solver solver, Graph graph, SearchWorkspace ws, int source, int target, int maxDepth) {
        long start = System.nanoTime();
        SearchResult r = solver.solve(graph, ws, source, target, maxDepth);
        long nanos = System.nanoTime() - start;
        SearchStats s = r.stats();
        return new SearchResult(r.found(), r.distance(), r.path(), r.reason(),
                new SearchStats(s.algorithm(), s.nodesExpanded(), s.edgesExamined(), s.nodesDiscovered(),
                        s.maxFrontier(), s.levelsExpanded(), s.levels(), nanos));
    }
}

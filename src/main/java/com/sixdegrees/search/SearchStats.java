package com.sixdegrees.search;

import java.util.List;

/**
 * Counters are defined once for both solvers: nodesExpanded = adjacency lists scanned,
 * edgesExamined = adjacency entries read, nodesDiscovered = nodes marked visited (seeds included),
 * maxFrontier = largest frontier slice on either side.
 */
public record SearchStats(String algorithm, long nodesExpanded, long edgesExamined, long nodesDiscovered,
                          int maxFrontier, int levelsExpanded, List<LevelStat> levels, long nanos) {
    public SearchStats {
        levels = List.copyOf(levels);
    }
}

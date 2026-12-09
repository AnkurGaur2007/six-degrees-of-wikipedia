package com.sixdegrees.search;

/** One expanded (or partially expanded) level of one side. side is 'F' forward, 'B' backward. */
public record LevelStat(char side, int level, int frontierSize, long edgesScanned, int newlyDiscovered, boolean completed) {
}

package com.sixdegrees.search;

/** Result of one solve call. reason is FOUND, SAME_NODE, NO_PATH or DEPTH_LIMIT. */
public record SearchResult(boolean found, int distance, int[] path, String reason, SearchStats stats) {
}

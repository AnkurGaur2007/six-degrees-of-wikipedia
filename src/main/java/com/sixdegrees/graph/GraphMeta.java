package com.sixdegrees.graph;

/** Metadata stored with every graph. source is SYNTHETIC | TINY | MINI_DUMP | WIKIPEDIA_DUMP. */
public record GraphMeta(String name, String source, String wikiBaseUrl, String builtAtUtc, String notes) {
}

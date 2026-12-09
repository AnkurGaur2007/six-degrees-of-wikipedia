package com.sixdegrees.title;

import com.sixdegrees.graph.Graph;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Resolves user input (canonical titles, redirect aliases, Wikipedia URLs) to graph nodes.
 * Built once per graph: exact lookup maps plus lowercase key arrays sorted for binary search.
 */
public final class TitleIndex {
    private static final int MAX_SCAN = 200;
    private static final int DEFAULT_LIMIT = 10;

    public sealed interface Resolution permits Resolved, NotFound {
    }

    public record Resolved(int node, String canonicalTitle, String viaRedirect) implements Resolution {
    }

    public record NotFound(List<Suggestion> suggestions) implements Resolution {
    }

    public record Suggestion(String displayTitle, String canonicalTitle, String aliasOf, int inDegree) {
    }

    private final Graph graph;
    private final Map<String, Integer> byTitle = new HashMap<>();
    private final Map<String, Integer> byAlias = new HashMap<>();
    /** lowercase titles, sorted; parallel node id and lowercase aliases, sorted, with alias index. */
    private final String[] lowerTitles;
    private final int[] lowerTitleNodes;
    private final String[] lowerAliases;
    private final int[] lowerAliasNodes;
    private final int[] lowerAliasIndex;

    public TitleIndex(Graph graph) {
        this.graph = graph;
        for (int i = 0; i < graph.titles.length; i++) byTitle.put(graph.titles[i], i);
        for (int i = 0; i < graph.aliasTitles.length; i++) byAlias.put(graph.aliasTitles[i], graph.aliasTargets[i]);

        int n = graph.nodeCount;
        String[] keys = new String[n];
        Integer[] order = new Integer[n];
        for (int i = 0; i < n; i++) {
            keys[i] = graph.titles[i].toLowerCase(Locale.ROOT);
            order[i] = i;
        }
        // boxed indices only at load time; every query is a binary search over the sorted keys
        Arrays.sort(order, Comparator.comparing(i -> keys[i]));
        lowerTitles = new String[n];
        lowerTitleNodes = new int[n];
        for (int i = 0; i < n; i++) {
            lowerTitles[i] = keys[order[i]];
            lowerTitleNodes[i] = order[i];
        }

        int a = graph.aliasTitles.length;
        String[] aliasKeys = new String[a];
        Integer[] aliasOrder = new Integer[a];
        for (int i = 0; i < a; i++) {
            aliasKeys[i] = graph.aliasTitles[i].toLowerCase(Locale.ROOT);
            aliasOrder[i] = i;
        }
        Arrays.sort(aliasOrder, Comparator.comparing(i -> aliasKeys[i]));
        lowerAliases = new String[a];
        lowerAliasNodes = new int[a];
        lowerAliasIndex = new int[a];
        for (int i = 0; i < a; i++) {
            int idx = aliasOrder[i];
            lowerAliases[i] = aliasKeys[idx];
            lowerAliasNodes[i] = graph.aliasTargets[idx];
            lowerAliasIndex[i] = idx;
        }
    }

    /** Trim, collapse whitespace, unwrap a /wiki/ URL, percent-decode, underscore, capitalise, strip ':'. */
    public static String normalize(String input) {
        if (input == null) return "";
        String s = input.trim().replaceAll("\\s+", " ");
        if (s.isEmpty()) return "";
        int wiki = s.indexOf("/wiki/");
        if (wiki >= 0 && (s.startsWith("http://") || s.startsWith("https://"))) {
            s = s.substring(wiki + 6);
            int cut = s.length();
            int hash = s.indexOf('#');
            int question = s.indexOf('?');
            if (hash >= 0) cut = Math.min(cut, hash);
            if (question >= 0) cut = Math.min(cut, question);
            s = percentDecode(s.substring(0, cut));
        }
        s = s.replace(' ', '_');
        while (!s.isEmpty() && s.charAt(0) == ':') s = s.substring(1);
        if (s.isEmpty()) return "";
        int cp = s.codePointAt(0);
        return new String(Character.toChars(Character.toUpperCase(cp))) + s.substring(Character.charCount(cp));
    }

    public Resolution resolve(String input) {
        String key = normalize(input);
        if (key.isEmpty()) return new NotFound(List.of());
        Integer node = byTitle.get(key);
        if (node != null) return new Resolved(node, graph.titles[node], null);
        node = byAlias.get(key);
        if (node != null) return new Resolved(node, graph.titles[node], key);

        String lowerKey = key.toLowerCase(Locale.ROOT);
        LinkedHashSet<Integer> nodes = new LinkedHashSet<>();
        for (int i = lowerBound(lowerTitles, lowerKey);
             i < lowerTitles.length && lowerTitles[i].equals(lowerKey); i++) {
            nodes.add(lowerTitleNodes[i]);
        }
        String via = null;
        for (int i = lowerBound(lowerAliases, lowerKey);
             i < lowerAliases.length && lowerAliases[i].equals(lowerKey); i++) {
            if (nodes.add(lowerAliasNodes[i])) via = graph.aliasTitles[lowerAliasIndex[i]];
        }
        if (nodes.size() == 1) {
            int only = nodes.iterator().next();
            return new Resolved(only, graph.titles[only], via);
        }
        return new NotFound(suggest(key, DEFAULT_LIMIT));
    }

    /** Case-insensitive prefix match over titles and aliases, ordered by in-degree then title. */
    public List<Suggestion> suggest(String prefix, int limit) {
        String key = normalize(prefix).toLowerCase(Locale.ROOT);
        if (key.isEmpty()) return List.of();
        List<Suggestion> out = new ArrayList<>();
        int scanned = 0;
        for (int i = lowerBound(lowerTitles, key);
             i < lowerTitles.length && scanned < MAX_SCAN && lowerTitles[i].startsWith(key); i++) {
            int node = lowerTitleNodes[i];
            out.add(new Suggestion(displayTitle(graph.titles[node]), graph.titles[node], null, graph.inDegree(node)));
            scanned++;
        }
        scanned = 0;
        for (int i = lowerBound(lowerAliases, key);
             i < lowerAliases.length && scanned < MAX_SCAN && lowerAliases[i].startsWith(key); i++) {
            int node = lowerAliasNodes[i];
            String alias = graph.aliasTitles[lowerAliasIndex[i]];
            out.add(new Suggestion(displayTitle(alias), alias, graph.titles[node], graph.inDegree(node)));
            scanned++;
        }
        out.sort(Comparator.comparingInt(Suggestion::inDegree).reversed().thenComparing(Suggestion::canonicalTitle));
        return out.size() > limit ? new ArrayList<>(out.subList(0, limit)) : out;
    }

    public String displayTitle(String canonical) {
        return canonical.replace('_', ' ');
    }

    /** wikiBaseUrl + percent-encoded title; underscores, parentheses, comma and apostrophe stay readable. */
    public String urlFor(int node) {
        String base = graph.meta.wikiBaseUrl();
        if (base == null || base.isEmpty()) return "";
        return base + encodePath(graph.titles[node]);
    }

    private static String encodePath(String title) {
        StringBuilder sb = new StringBuilder();
        for (byte value : title.getBytes(StandardCharsets.UTF_8)) {
            int c = value & 0xff;
            boolean safe = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9')
                    || c == '-' || c == '_' || c == '.' || c == '~' || c == '(' || c == ')' || c == ',' || c == '\'';
            if (safe) {
                sb.append((char) c);
            } else {
                sb.append('%')
                        .append(Character.toUpperCase(Character.forDigit(c >> 4, 16)))
                        .append(Character.toUpperCase(Character.forDigit(c & 0xf, 16)));
            }
        }
        return sb.toString();
    }

    private static String percentDecode(String s) {
        ByteArrayOutputStream out = new ByteArrayOutputStream(s.length());
        for (int i = 0; i < s.length(); ) {
            char c = s.charAt(i);
            if (c == '%' && i + 2 < s.length()) {
                int hi = Character.digit(s.charAt(i + 1), 16);
                int lo = Character.digit(s.charAt(i + 2), 16);
                if (hi >= 0 && lo >= 0) {
                    out.write(hi * 16 + lo);
                    i += 3;
                    continue;
                }
            }
            int cp = s.codePointAt(i);
            out.writeBytes(new String(Character.toChars(cp)).getBytes(StandardCharsets.UTF_8));
            i += Character.charCount(cp);
        }
        return new String(out.toByteArray(), StandardCharsets.UTF_8);
    }

    private static int lowerBound(String[] sorted, String key) {
        int lo = 0;
        int hi = sorted.length;
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (sorted[mid].compareTo(key) < 0) lo = mid + 1;
            else hi = mid;
        }
        return lo;
    }
}

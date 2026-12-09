package com.sixdegrees.gen;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Writes a small but realistic mysqldump of four MediaWiki tables (or three for the legacy schema). */
public final class MiniDumpWriter {
    private MiniDumpWriter() {
    }

    public static void write(Path dir, boolean legacySchema) throws IOException {
        Files.createDirectories(dir);
        writeFile(dir.resolve("minwiki-latest-page.sql"), "page", PAGE_DDL, pageRows());
        writeFile(dir.resolve("minwiki-latest-redirect.sql"), "redirect", REDIRECT_DDL, redirectRows());
        if (!legacySchema) {
            writeFile(dir.resolve("minwiki-latest-linktarget.sql"), "linktarget", LINKTARGET_DDL, linkTargetRows());
        }
        writeFile(dir.resolve("minwiki-latest-pagelinks.sql"), "pagelinks",
                legacySchema ? PAGELINKS_LEGACY_DDL : PAGELINKS_DDL,
                legacySchema ? legacyPagelinkRows() : pagelinkRows());
    }

    // ---- content ----

    private static List<String> pageRows() {
        List<String> rows = new ArrayList<>();
        String[] chain = {"Chain_Start", "O'Brien", "He_said_\"hi\"", "Back\\slash", "Café", "東京", "Zoë"};
        int id = 1;
        for (String title : chain) rows.add(pageRow(id++, 0, title, 0));
        for (int i = 1; i <= 7; i++) rows.add(pageRow(id++, 0, "Long_" + i, 0));
        rows.add(pageRow(id++, 0, "Pair_Left", 0));
        rows.add(pageRow(id++, 0, "Pair_Right", 0));
        rows.add(pageRow(id++, 0, "Lonely_Article", 0));
        rows.add(pageRow(id++, 0, "Star_Wars", 0));
        for (int i = 2; i <= 23; i++) rows.add(pageRow(id++, 0, String.format("Filler_%02d", i), 0));
        rows.add(pageRow(id++, 0, "Simple_Redirect", 1));
        rows.add(pageRow(id++, 0, "Double_Redirect", 1));
        rows.add(pageRow(id++, 0, "Inner_Redirect", 1));
        rows.add(pageRow(id++, 1, "Chain_Start", 0));
        rows.add(pageRow(id++, 1, "Zoë", 0));
        rows.add(pageRow(id++, 14, "Articles", 0));
        rows.add(pageRow(id++, 2, "Someone", 0));
        rows.add(pageRow(id++, 6, "Infobox", 0));
        rows.add(pageRow(id++, 6, "Photo.png", 0));
        rows.add(pageRow(id, 0, "Dangling_Redirect", 1));
        // case-variant twin of Chain_Start: makes "chain_start" ambiguous when matched case-insensitively
        rows.add(pageRow(51, 0, "Chain_start", 0));
        return rows;
    }

    private static String pageRow(int id, int ns, String title, int redirect) {
        return "(" + id + "," + ns + "," + q(title) + "," + redirect + ",0,"
                + String.format(Locale.ROOT, "%.17g", 0.1 + id / 1000.0)
                + ",'20240102030405',NULL," + (id * 10L) + "," + (100 + id) + ",'wikitext',NULL)";
    }

    private static List<String> redirectRows() {
        List<String> rows = new ArrayList<>();
        rows.add("(41,0," + q("O'Brien") + ",NULL,NULL)");
        rows.add("(42,0," + q("Inner_Redirect") + ",NULL,NULL)");
        rows.add("(43,0," + q("Café") + ",NULL,NULL)");
        rows.add("(50,0," + q("Missing_Target") + ",NULL,NULL)");
        return rows;
    }

    /** linktarget payload, in id order; ids are 1-based positions. */
    private static String[][] linkTargets() {
        List<String[]> out = new ArrayList<>();
        out.add(new String[]{"0", "O'Brien"});
        out.add(new String[]{"0", "Long_1"});
        out.add(new String[]{"0", "He_said_\"hi\""});
        out.add(new String[]{"0", "Back\\slash"});
        out.add(new String[]{"0", "Café"});
        out.add(new String[]{"0", "東京"});
        out.add(new String[]{"0", "Zoë"});
        for (int i = 2; i <= 7; i++) out.add(new String[]{"0", "Long_" + i});
        out.add(new String[]{"0", "Pair_Right"});
        out.add(new String[]{"0", "Pair_Left"});
        out.add(new String[]{"0", "Star_Wars"});
        for (int i = 2; i <= 23; i++) out.add(new String[]{"0", String.format("Filler_%02d", i)});
        out.add(new String[]{"0", "Double_Redirect"});
        out.add(new String[]{"0", "Red_Link_Missing"});
        out.add(new String[]{"1", "Chain_Start"});
        out.add(new String[]{"1", "Zoë"});
        out.add(new String[]{"14", "Articles"});
        out.add(new String[]{"2", "Someone"});
        out.add(new String[]{"6", "Infobox"});
        out.add(new String[]{"6", "Photo.png"});
        out.add(new String[]{"0", "Simple_Redirect"});
        return out.toArray(new String[0][]);
    }

    private static List<String> linkTargetRows() {
        String[][] targets = linkTargets();
        List<String> rows = new ArrayList<>();
        for (int i = 0; i < targets.length; i++) {
            rows.add("(" + (i + 1) + "," + targets[i][0] + "," + q(targets[i][1]) + ")");
        }
        return rows;
    }

    /** (pl_from, pl_from_namespace, lt_id); one id per row, in the order of linkTargets(). */
    private static int[][] pagelinks() {
        List<int[]> rows = new ArrayList<>();
        int[][] fixed = {
                {1, 0, 1}, {1, 0, 2}, {2, 0, 3}, {3, 0, 4}, {4, 0, 5}, {5, 0, 6}, {6, 0, 7},
                {8, 0, 8}, {9, 0, 9}, {10, 0, 10}, {11, 0, 11}, {12, 0, 12}, {13, 0, 13}, {14, 0, 7},
                {15, 0, 14}, {16, 0, 15}, {2, 0, 16}
        };
        for (int[] row : fixed) rows.add(row);
        for (int i = 0; i < 22; i++) rows.add(new int[]{2, 0, 17 + i}); // Filler_02..Filler_23
        rows.add(new int[]{40, 0, 47});     // link to a redirect title (resolves to O'Brien)
        rows.add(new int[]{1, 0, 1});       // duplicate link
        rows.add(new int[]{3, 0, 3});       // self link
        rows.add(new int[]{5, 0, 40});      // link to a missing page (red link)
        rows.add(new int[]{44, 1, 1});      // Talk source
        rows.add(new int[]{46, 14, 5});     // Category source
        rows.add(new int[]{47, 2, 4});      // User source
        rows.add(new int[]{48, 6, 5});      // Template source
        rows.add(new int[]{49, 6, 6});      // File source
        rows.add(new int[]{41, 0, 4});      // link from a redirect page
        rows.add(new int[]{3, 0, 42});      // article -> Talk target
        rows.add(new int[]{1, 0, 43});      // article -> Category target
        rows.add(new int[]{2, 0, 44});      // article -> User target
        rows.add(new int[]{4, 0, 45});      // article -> Template target
        rows.add(new int[]{5, 0, 46});      // article -> File target
        return rows.toArray(new int[0][]);
    }

    private static List<String> pagelinkRows() {
        List<String> rows = new ArrayList<>();
        for (int[] r : pagelinks()) rows.add("(" + r[0] + "," + r[1] + "," + r[2] + ")");
        return rows;
    }

    private static List<String> legacyPagelinkRows() {
        String[][] targets = linkTargets();
        List<String> rows = new ArrayList<>();
        for (int[] r : pagelinks()) {
            rows.add("(" + r[0] + "," + targets[r[2] - 1][0] + "," + q(targets[r[2] - 1][1]) + "," + r[1] + ")");
        }
        return rows;
    }

    // ---- writing ----

    private static final String HEADER = """
            -- MySQL dump 10.13  Distrib 8.0.36, for Linux (x86_64)
            --
            -- Host: localhost    Database: minwiki
            -- ------------------------------------------------------
            -- Server version\t8.0.36
                        
            /*!40101 SET @OLD_CHARACTER_SET_CLIENT=@@CHARACTER_SET_CLIENT */;
            /*!40101 SET @OLD_CHARACTER_SET_RESULTS=@@CHARACTER_SET_RESULTS */;
            /*!40101 SET @OLD_COLLATION_CONNECTION=@@COLLATION_CONNECTION */;
            /*!50503 SET NAMES utf8mb4 */;
            /*!40103 SET @OLD_TIME_ZONE=@@TIME_ZONE */;
            /*!40103 SET TIME_ZONE='+00:00' */;
            /*!40014 SET @OLD_UNIQUE_CHECKS=@@UNIQUE_CHECKS, UNIQUE_CHECKS=0 */;
            /*!40014 SET @OLD_FOREIGN_KEY_CHECKS=@@FOREIGN_KEY_CHECKS, FOREIGN_KEY_CHECKS=0 */;
            /*!40101 SET @OLD_SQL_MODE=@@SQL_MODE, SQL_MODE='NO_AUTO_VALUE_ON_ZERO' */;
            /*!40111 SET @OLD_SQL_NOTES=@@SQL_NOTES, SQL_NOTES=0 */;
                        
            """;

    private static final String PAGE_DDL = """
            CREATE TABLE `page` (
              `page_id` int unsigned NOT NULL AUTO_INCREMENT,
              `page_namespace` int NOT NULL DEFAULT 0,
              `page_title` varbinary(255) NOT NULL DEFAULT '',
              `page_is_redirect` tinyint unsigned NOT NULL DEFAULT 0,
              `page_is_new` tinyint unsigned NOT NULL DEFAULT 0,
              `page_random` double unsigned NOT NULL DEFAULT '0',
              `page_touched` binary(14) NOT NULL DEFAULT '\\0\\0\\0\\0\\0\\0\\0\\0\\0\\0\\0\\0\\0\\0',
              `page_links_updated` varbinary(14) DEFAULT NULL,
              `page_latest` int unsigned NOT NULL DEFAULT 0,
              `page_len` int unsigned NOT NULL DEFAULT 0,
              `page_content_model` varbinary(32) DEFAULT NULL,
              `page_lang` varbinary(35) DEFAULT NULL,
              PRIMARY KEY (`page_id`),
              UNIQUE KEY `page_name_title` (`page_namespace`,`page_title`),
              KEY `page_random` (`page_random`),
              KEY `page_len` (`page_len`),
              KEY `page_redirect_namespace_len` (`page_is_redirect`,`page_namespace`,`page_len`)
            ) ENGINE=InnoDB AUTO_INCREMENT=51 DEFAULT CHARSET=utf8mb4;

            """;

    private static final String REDIRECT_DDL = """
            CREATE TABLE `redirect` (
              `rd_from` int unsigned NOT NULL DEFAULT 0,
              `rd_namespace` int NOT NULL DEFAULT 0,
              `rd_title` varbinary(255) NOT NULL DEFAULT '',
              `rd_interwiki` varbinary(32) DEFAULT NULL,
              `rd_fragment` varbinary(255) DEFAULT NULL,
              PRIMARY KEY (`rd_from`),
              KEY `rd_namespace_title` (`rd_namespace`,`rd_title`)
            ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

            """;

    private static final String LINKTARGET_DDL = """
            CREATE TABLE `linktarget` (
              `lt_id` bigint unsigned NOT NULL DEFAULT 0,
              `lt_namespace` int NOT NULL DEFAULT 0,
              `lt_title` varbinary(255) NOT NULL DEFAULT '',
              PRIMARY KEY (`lt_id`),
              UNIQUE KEY `lt_namespace_title` (`lt_namespace`,`lt_title`)
            ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

            """;

    private static final String PAGELINKS_DDL = """
            CREATE TABLE `pagelinks` (
              `pl_from` int unsigned NOT NULL DEFAULT 0,
              `pl_from_namespace` int NOT NULL DEFAULT 0,
              `pl_target_id` bigint unsigned NOT NULL DEFAULT 0,
              PRIMARY KEY (`pl_from`,`pl_target_id`),
              KEY `pl_target_id` (`pl_target_id`)
            ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

            """;

    private static final String PAGELINKS_LEGACY_DDL = """
            CREATE TABLE `pagelinks` (
              `pl_from` int unsigned NOT NULL DEFAULT 0,
              `pl_namespace` int NOT NULL DEFAULT 0,
              `pl_title` varbinary(255) NOT NULL DEFAULT '',
              `pl_from_namespace` int NOT NULL DEFAULT 0,
              PRIMARY KEY (`pl_from`,`pl_namespace`,`pl_title`),
              KEY `pl_namespace_title` (`pl_namespace`,`pl_title`)
            ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

            """;

    private static void writeFile(Path file, String table, String ddl, List<String> rows) throws IOException {
        try (BufferedWriter w = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
            w.write(HEADER);
            w.write("--\n-- Table structure for table `" + table + "`\n--\n\n");
            w.write("DROP TABLE IF EXISTS `" + table + "`;\n");
            w.write("/*!40101 SET @saved_cs_client     = @@character_set_client */;\n");
            w.write("/*!50503 SET character_set_client = utf8mb4 */;\n");
            w.write(ddl);
            w.write("/*!40101 SET character_set_client = @saved_cs_client */;\n\n");
            w.write("--\n-- Dumping data for table `" + table + "`\n--\n\n");
            w.write("LOCK TABLES `" + table + "` WRITE;\n");
            w.write("/*!40000 ALTER TABLE `" + table + "` DISABLE KEYS */;\n");
            for (int i = 0; i < rows.size(); i += 50) {
                w.write("INSERT INTO `" + table + "` VALUES ");
                int end = Math.min(i + 50, rows.size());
                for (int j = i; j < end; j++) {
                    if (j > i) w.write(",");
                    w.write(rows.get(j));
                }
                w.write(";\n");
            }
            w.write("/*!40000 ALTER TABLE `" + table + "` ENABLE KEYS */;\n");
            w.write("UNLOCK TABLES;\n");
            w.write("/*!40101 SET SQL_MODE=@OLD_SQL_MODE */;\n");
            w.write("/*!40014 SET FOREIGN_KEY_CHECKS=@OLD_FOREIGN_KEY_CHECKS */;\n");
            w.write("/*!40014 SET UNIQUE_CHECKS=@OLD_UNIQUE_CHECKS */;\n");
            w.write("/*!40101 SET CHARACTER_SET_CLIENT=@OLD_CHARACTER_SET_CLIENT */;\n");
            w.write("/*!40101 SET CHARACTER_SET_RESULTS=@OLD_CHARACTER_SET_RESULTS */;\n");
            w.write("/*!40101 SET COLLATION_CONNECTION=@OLD_COLLATION_CONNECTION */;\n");
            w.write("/*!40111 SET SQL_NOTES=@OLD_SQL_NOTES */;\n\n");
            w.write("-- Dump completed on 2026-01-01  0:00:00\n");
        }
    }

    /** MySQL string literal with backslash escapes; non-ASCII stays as UTF-8 bytes. */
    private static String q(String value) {
        StringBuilder sb = new StringBuilder("'");
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '\\' -> sb.append("\\\\");
                case '\'' -> sb.append("\\'");
                case '"' -> sb.append("\\\"");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case 0 -> sb.append("\\0");
                case 26 -> sb.append("\\Z");
                default -> sb.append(c);
            }
        }
        return sb.append('\'').toString();
    }
}

package com.sixdegrees.io;

import java.io.BufferedInputStream;
import java.io.EOFException;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.zip.GZIPInputStream;

/**
 * Streaming reader for mysqldump files (.sql or .sql.gz): one pass, never loads the file.
 * Column positions come from the CREATE TABLE block, so every row is mapped by column name.
 */
public final class SqlDumpReader {

    /** Called with the ordered column names before the first row of a table, then once per row. */
    public interface Handler {
        default void schema(String table, String[] columns) throws IOException {
        }

        default void row(Row row) throws IOException {
        }
    }

    /** Reused row buffer; values are stored raw and decoded only when asked. */
    public static final class Row {
        private static final byte NULL = 0;
        private static final byte LONG = 1;
        private static final byte STRING = 2;
        private static final byte DOUBLE = 3;

        private String table = "";
        private int n;
        private byte[] types = new byte[0];
        private long[] nums = new long[0];
        private int[] starts = new int[0];
        private int[] lens = new int[0];
        private byte[] arena = new byte[1024];
        private int arenaLen;

        public String table() {
            return table;
        }

        public int columnCount() {
            return n;
        }

        public boolean isNull(int col) {
            check(col);
            return types[col] == NULL;
        }

        public long getLong(int col) {
            check(col);
            if (types[col] == LONG) return nums[col];
            if (types[col] == DOUBLE) return (long) Double.longBitsToDouble(nums[col]);
            throw new IllegalStateException("column " + col + " is " + (types[col] == NULL ? "NULL" : "a string"));
        }

        /** Returns null for NULL; decoded as UTF-8 only here. */
        public String getString(int col) {
            check(col);
            return switch (types[col]) {
                case NULL -> null;
                case LONG -> Long.toString(nums[col]);
                case DOUBLE -> Double.toString(Double.longBitsToDouble(nums[col]));
                default -> new String(arena, starts[col], lens[col], StandardCharsets.UTF_8);
            };
        }

        private void check(int col) {
            if (col < 0 || col >= n) throw new IndexOutOfBoundsException("column " + col + " of " + n);
        }

        void begin(String table, int columns) {
            this.table = table;
            if (types.length < columns) {
                types = new byte[columns];
                nums = new long[columns];
                starts = new int[columns];
                lens = new int[columns];
            }
            n = columns;
            arenaLen = 0;
        }

        void setNull(int col) {
            types[col] = NULL;
        }

        void setLong(int col, long value) {
            types[col] = LONG;
            nums[col] = value;
        }

        void setDouble(int col, double value) {
            types[col] = DOUBLE;
            nums[col] = Double.doubleToRawLongBits(value);
        }

        void setString(int col, int start, int length) {
            types[col] = STRING;
            starts[col] = start;
            lens[col] = length;
        }

        void putByte(byte value) {
            if (arenaLen == arena.length) arena = java.util.Arrays.copyOf(arena, arena.length * 2);
            arena[arenaLen++] = value;
        }
    }

    private final String name;
    private final InputStream in;
    private final byte[] buf = new byte[1 << 20];
    private int pos;
    private int lim;
    private long offset;
    private int b = -1;
    private int pushedBack = -2;
    private final Row row = new Row();
    private final Map<String, String[]> schemas = new HashMap<>();
    private Handler handler;
    private long rows;
    private long startNanos;

    private SqlDumpReader(Path file) throws IOException {
        this.name = file.getFileName().toString();
        InputStream raw = new BufferedInputStream(new FileInputStream(file.toFile()), 1 << 20);
        this.in = name.toLowerCase(Locale.ROOT).endsWith(".gz") ? new GZIPInputStream(raw, 1 << 20) : raw;
    }

    /** Streams one dump file; prints a progress line per 5M rows and a per-file summary to stderr. */
    public static long read(Path file, Handler handler) throws IOException {
        SqlDumpReader r = new SqlDumpReader(file);
        r.handler = handler;
        r.startNanos = System.nanoTime();
        try {
            r.run();
        } catch (EOFException e) {
            throw r.err("truncated file (unexpected end of compressed data)");
        } finally {
            r.in.close();
        }
        double secs = (System.nanoTime() - r.startNanos) / 1e9;
        System.err.printf("%s: %,d rows in %.2f s (%,.0f rows/s)%n", r.name, r.rows, secs, r.rows / Math.max(secs, 1e-9));
        return r.rows;
    }

    private void run() throws IOException {
        next();
        while (b != -1) {
            if (isSpace(b) || b == ';') {
                next();
                continue;
            }
            if (b == '-' || b == '#') {
                skipLine();
                continue;
            }
            if (b == '/') {
                skipBlockComment();
                continue;
            }
            if (!isWord(b)) {
                skipLine();
                continue;
            }
            String word = readWord();
            if (word.equalsIgnoreCase("CREATE")) parseCreate();
            else if (word.equalsIgnoreCase("INSERT")) parseInsert();
            else skipLine();
        }
    }

    private void parseCreate() throws IOException {
        skipSpaces();
        String word = readWord();
        if (word.equalsIgnoreCase("TEMPORARY")) {
            skipSpaces();
            word = readWord();
        }
        if (!word.equalsIgnoreCase("TABLE")) {
            skipToSemicolon();
            return;
        }
        String table = null;
        while (b != -1 && b != '(') {
            if (b == '`') table = readQuoted('`');
            else next();
        }
        if (b != '(' || table == null) {
            skipToSemicolon();
            return;
        }
        String[] columns = parseColumns();
        skipToSemicolon();
        schemas.put(table, columns);
        handler.schema(table, columns);
    }

    /** Reads the column definitions of a CREATE TABLE body; b is on '('. */
    private String[] parseColumns() throws IOException {
        next();
        List<String> columns = new ArrayList<>();
        int depth = 0;
        boolean atStart = true;
        while (true) {
            if (atStart) {
                skipSpaces();
                if (b == '`') columns.add(readQuoted('`'));
                atStart = false;
            }
            if (b == -1) throw err("unterminated CREATE TABLE");
            if (b == '(') {
                depth++;
                next();
            } else if (b == ')') {
                next();
                if (depth == 0) break;
                depth--;
            } else if (b == ',' && depth == 0) {
                next();
                atStart = true;
            } else if (b == '\'' || b == '"') {
                skipQuoted(b);
            } else {
                next();
            }
        }
        return columns.toArray(new String[0]);
    }

    private void parseInsert() throws IOException {
        skipSpaces();
        String word = readWord();
        if (!word.equalsIgnoreCase("INTO")) {
            skipToSemicolon();
            return;
        }
        skipSpaces();
        String table = b == '`' ? readQuoted('`') : readWord();
        String[] columns = schemas.get(table);
        if (columns == null) {
            skipToSemicolon();
            return;
        }
        skipSpaces();
        if (b == '(') { // explicit column list: skip it, mysqldump does not emit one
            int depth = 0;
            do {
                if (b == '(') depth++;
                else if (b == ')') depth--;
                next();
            } while (b != -1 && depth > 0);
            skipSpaces();
        }
        String keyword = readWord();
        if (!keyword.equalsIgnoreCase("VALUES")) {
            skipToSemicolon();
            return;
        }
        skipSpaces();
        while (b == '(') {
            parseRow(table, columns.length);
            skipSpaces();
            if (b == ',') {
                next();
                skipSpaces();
            } else if (b == ';') {
                next();
                break;
            } else {
                throw err("unexpected token after row in " + table);
            }
        }
    }

    private void parseRow(String table, int columns) throws IOException {
        row.begin(table, columns);
        next(); // '('
        int col = 0;
        while (true) {
            skipSpaces();
            if (col >= columns) throw err("more values than columns (" + columns + ") in " + table);
            parseValue(col++);
            skipSpaces();
            if (b == ',') {
                next();
            } else if (b == ')') {
                next();
                break;
            } else {
                throw err("unexpected token in a row of " + table);
            }
        }
        if (col != columns) throw err("row of " + table + " has " + col + " values, expected " + columns);
        rows++;
        if (rows % 5_000_000 == 0) {
            double secs = (System.nanoTime() - startNanos) / 1e9;
            System.err.printf("  %,d rows (%,.0f rows/s)%n", rows, rows / Math.max(secs, 1e-9));
        }
        handler.row(row);
    }

    private void parseValue(int col) throws IOException {
        skipSpaces();
        if (b == '\'') {
            parseString(col);
            return;
        }
        if (b == 'N' || b == 'n') {
            String word = readWord();
            if (!word.equalsIgnoreCase("NULL")) throw err("unexpected token '" + word + "'");
            row.setNull(col);
            return;
        }
        if (b == '-' || b == '+' || b == '.' || (b >= '0' && b <= '9')) {
            parseNumber(col);
            return;
        }
        throw err("unexpected token '" + (b == -1 ? "<eof>" : String.valueOf((char) b)) + "'");
    }

    private void parseString(int col) throws IOException {
        next(); // opening quote
        int start = row.arenaLen;
        while (true) {
            if (b == -1) throw err("unterminated string");
            if (b == '\'') {
                next();
                if (b == '\'') { // doubled quote inside a string
                    row.putByte((byte) '\'');
                    next();
                    continue;
                }
                break;
            }
            if (b == '\\') {
                next();
                int c = b;
                switch (c) {
                    case '0' -> row.putByte((byte) 0);
                    case 'b' -> row.putByte((byte) 8);
                    case 'n' -> row.putByte((byte) 10);
                    case 'r' -> row.putByte((byte) 13);
                    case 't' -> row.putByte((byte) 9);
                    case 'Z' -> row.putByte((byte) 26);
                    case -1 -> throw err("unterminated string");
                    default -> row.putByte((byte) c); // \' \" \\ \% \_ and anything else
                }
                next();
                continue;
            }
            row.putByte((byte) b);
            next();
        }
        row.setString(col, start, row.arenaLen - start);
    }

    private void parseNumber(int col) throws IOException {
        int start = row.arenaLen;
        boolean floating = false;
        while (b != -1 && (b == '-' || b == '+' || b == '.' || b == 'e' || b == 'E' || (b >= '0' && b <= '9'))) {
            if (b == '.' || b == 'e' || b == 'E') floating = true;
            row.putByte((byte) b);
            next();
        }
        int end = row.arenaLen;
        if (end == start) throw err("malformed number");
        if (floating) {
            String text = new String(row.arena, start, end - start, StandardCharsets.UTF_8);
            try {
                row.setDouble(col, Double.parseDouble(text));
            } catch (NumberFormatException e) {
                throw err("malformed number '" + text + "'");
            }
        } else {
            long value = 0;
            boolean negative = false;
            int i = start;
            if (row.arena[i] == '-') {
                negative = true;
                i++;
            } else if (row.arena[i] == '+') {
                i++;
            }
            for (; i < end; i++) value = value * 10 + (row.arena[i] - '0');
            row.setLong(col, negative ? -value : value);
        }
        row.arenaLen = start;
    }

    // ---- low level scanning ----

    private int readByte() throws IOException {
        if (pushedBack != -2) {
            int c = pushedBack;
            pushedBack = -2;
            return c;
        }
        if (pos == lim) {
            lim = in.read(buf, 0, buf.length);
            pos = 0;
            if (lim <= 0) {
                lim = 0;
                return -1;
            }
        }
        offset++;
        return buf[pos++] & 0xff;
    }

    private void next() throws IOException {
        b = readByte();
    }

    private int peek() throws IOException {
        if (pushedBack == -2) pushedBack = readByte();
        return pushedBack;
    }

    private String readWord() throws IOException {
        StringBuilder sb = new StringBuilder();
        while (b != -1 && isWord(b)) {
            sb.append((char) b);
            next();
        }
        return sb.toString();
    }

    private String readQuoted(char quote) throws IOException {
        next();
        StringBuilder sb = new StringBuilder();
        while (b != -1 && b != quote) {
            sb.append((char) b);
            next();
        }
        if (b == -1) throw err("unterminated identifier");
        next();
        return sb.toString();
    }

    private void skipQuoted(int quote) throws IOException {
        next();
        while (b != -1 && b != quote) {
            if (b == '\\') next();
            next();
        }
        if (b == -1) throw err("unterminated string");
        next();
    }

    private void skipLine() throws IOException {
        while (b != -1 && b != '\n') next();
        if (b == '\n') next();
    }

    private void skipBlockComment() throws IOException {
        next(); // '/'
        if (b != '*') throw err("unexpected token '/'");
        next();
        while (b != -1) {
            if (b == '*' && peek() == '/') {
                readByte();
                next();
                return;
            }
            next();
        }
        throw err("unterminated comment");
    }

    private void skipToSemicolon() throws IOException {
        while (b != -1) {
            if (b == '\'' || b == '"') {
                skipQuoted(b);
                continue;
            }
            if (b == ';') {
                next();
                return;
            }
            if (b == '-' && peek() == '-') {
                skipLine();
                continue;
            }
            next();
        }
    }

    private void skipSpaces() throws IOException {
        while (b == ' ' || b == '\n' || b == '\r' || b == '\t') next();
    }

    private static boolean isSpace(int c) {
        return c == ' ' || c == '\n' || c == '\r' || c == '\t';
    }

    private static boolean isWord(int c) {
        return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') || c == '_' || c == '$';
    }

    private IOException err(String message) {
        return new IOException(name + ": " + message + " at byte ~" + offset);
    }
}

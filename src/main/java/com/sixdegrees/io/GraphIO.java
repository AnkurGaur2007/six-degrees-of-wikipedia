package com.sixdegrees.io;

import com.sixdegrees.graph.Graph;
import com.sixdegrees.graph.GraphMeta;

import java.io.BufferedOutputStream;
import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.CRC32;
import java.util.zip.CheckedOutputStream;

/** Binary graph file: magic "SIXD", version, meta, titles/aliases, forward CSR, trailing CRC32 (long). */
public final class GraphIO {
    private static final int MAGIC = 0x53495844; // SIXD
    private static final int VERSION = 1;
    private static final int CHUNK = 1 << 14; // ints per bulk transfer

    private GraphIO() {
    }

    public static void write(Path path, Graph g) throws IOException {
        CRC32 crc = new CRC32();
        try (FileOutputStream fos = new FileOutputStream(path.toFile());
             CheckedOutputStream cos = new CheckedOutputStream(new BufferedOutputStream(fos, 1 << 16), crc)) {
            DataOutputStream out = new DataOutputStream(cos);
            out.writeInt(MAGIC);
            out.writeInt(VERSION);
            out.writeUTF(g.meta.name());
            out.writeUTF(g.meta.source());
            out.writeUTF(g.meta.wikiBaseUrl());
            out.writeUTF(g.meta.builtAtUtc());
            out.writeUTF(g.meta.notes());
            out.writeInt(g.nodeCount);
            out.writeInt(g.edgeCount);
            out.writeInt(g.aliasTitles.length);
            for (String t : g.titles) writeString(out, t);
            for (int i = 0; i < g.aliasTitles.length; i++) {
                writeString(out, g.aliasTitles[i]);
                out.writeInt(g.aliasTargets[i]);
            }
            writeInts(out, g.fwdOff);
            writeInts(out, g.fwdAdj);
            out.flush();
            // checksum covers everything written so far, so it goes straight to the file
            new DataOutputStream(fos).writeLong(crc.getValue());
        }
    }

    public static Graph read(Path path) throws IOException {
        byte[] all = Files.readAllBytes(path);
        if (all.length < 12) throw new IOException("truncated graph file: " + path);
        int bodyLen = all.length - 8;
        long expected = ByteBuffer.wrap(all, bodyLen, 8).getLong();
        CRC32 crc = new CRC32();
        crc.update(all, 0, bodyLen);
        if (crc.getValue() != expected) throw new IOException("CRC mismatch (corrupt or truncated file): " + path);
        try {
            DataInputStream in = new DataInputStream(new ByteArrayInputStream(all, 0, bodyLen));
            if (in.readInt() != MAGIC) throw new IOException("bad magic: not a sixdegrees graph file: " + path);
            int version = in.readInt();
            if (version != VERSION) throw new IOException("unsupported graph version " + version + " (expected " + VERSION + ")");
            GraphMeta meta = new GraphMeta(in.readUTF(), in.readUTF(), in.readUTF(), in.readUTF(), in.readUTF());
            int n = in.readInt();
            int m = in.readInt();
            int aliasCount = in.readInt();
            if (n < 0 || m < 0 || aliasCount < 0) throw new IOException("corrupt header in " + path);
            String[] titles = new String[n];
            for (int i = 0; i < n; i++) titles[i] = readString(in);
            String[] aliasTitles = new String[aliasCount];
            int[] aliasTargets = new int[aliasCount];
            for (int i = 0; i < aliasCount; i++) {
                aliasTitles[i] = readString(in);
                aliasTargets[i] = in.readInt();
            }
            int[] fwdOff = readInts(in, n + 1);
            int[] fwdAdj = readInts(in, m);
            if (fwdOff[0] != 0 || fwdOff[n] != m) throw new IOException("corrupt CSR offsets in " + path);
            for (int i = 0; i < n; i++) {
                if (fwdOff[i + 1] < fwdOff[i]) throw new IOException("corrupt CSR offsets in " + path);
            }
            for (int v : fwdAdj) {
                if (v < 0 || v >= n) throw new IOException("corrupt edge target in " + path);
            }
            return Graph.fromCsr(titles, aliasTitles, aliasTargets, fwdOff, fwdAdj, meta);
        } catch (EOFException e) {
            throw new IOException("truncated graph file: " + path);
        }
    }

    private static void writeString(DataOutputStream out, String s) throws IOException {
        byte[] b = s.getBytes(StandardCharsets.UTF_8);
        out.writeInt(b.length);
        out.write(b);
    }

    private static String readString(DataInputStream in) throws IOException {
        int len = in.readInt();
        if (len < 0) throw new IOException("corrupt string length");
        byte[] b = new byte[len];
        in.readFully(b);
        return new String(b, StandardCharsets.UTF_8);
    }

    private static void writeInts(DataOutputStream out, int[] values) throws IOException {
        byte[] buf = new byte[Math.min(CHUNK, Math.max(1, values.length)) * 4];
        IntBuffer ib = ByteBuffer.wrap(buf).asIntBuffer();
        for (int i = 0; i < values.length; i += CHUNK) {
            int len = Math.min(CHUNK, values.length - i);
            ib.clear();
            ib.put(values, i, len);
            out.write(buf, 0, len * 4);
        }
    }

    private static int[] readInts(DataInputStream in, int count) throws IOException {
        int[] out = new int[count];
        byte[] buf = new byte[Math.min(CHUNK, Math.max(1, count)) * 4];
        IntBuffer ib = ByteBuffer.wrap(buf).asIntBuffer();
        for (int i = 0; i < count; i += CHUNK) {
            int len = Math.min(CHUNK, count - i);
            in.readFully(buf, 0, len * 4);
            ib.clear();
            ib.get(out, i, len);
        }
        return out;
    }
}

package com.logisim.android;

import java.io.*;
import java.util.Enumeration;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Turns a launch4j-style .exe/.zip (native stub + jar glued together) into a clean jar.
 * The jar's own offsets don't account for the stub, so we find how many bytes were
 * prepended (EOCD position - central directory size - central directory offset)
 * and cut them off. No recompression, so it is fast and exact.
 */
public final class JarPrep {
    private JarPrep() {}

    public static void repack(InputStream raw, File out) throws IOException {
        File tmp = new File(out.getPath() + ".tmp");
        try (OutputStream o = new BufferedOutputStream(new FileOutputStream(tmp))) {
            byte[] buf = new byte[1 << 16];
            int n;
            while ((n = raw.read(buf)) > 0) o.write(buf, 0, n);
        }
        long delta = prefixLength(tmp);
        try (InputStream in = new BufferedInputStream(new FileInputStream(tmp), 1 << 16);
             OutputStream o = new BufferedOutputStream(new FileOutputStream(out))) {
            long left = delta;
            while (left > 0) {
                long k = in.skip(left);
                if (k <= 0) { if (in.read() < 0) break; k = 1; }
                left -= k;
            }
            byte[] buf = new byte[1 << 16];
            int n;
            while ((n = in.read(buf)) > 0) o.write(buf, 0, n);
        } finally {
            tmp.delete();
        }
    }

    /** Reads every entry; returns how many are unreadable (damaged download/upload). */
    public static int countDamaged(File jar) throws IOException {
        int bad = 0;
        byte[] buf = new byte[1 << 16];
        try (ZipFile z = new ZipFile(jar)) {
            for (Enumeration<? extends ZipEntry> en = z.entries(); en.hasMoreElements(); ) {
                ZipEntry e = en.nextElement();
                try (InputStream in = z.getInputStream(e)) {
                    while (in.read(buf) > 0) { /* just verify CRC/inflate */ }
                } catch (IOException ex) { bad++; }
            }
        }
        return bad;
    }

    static long prefixLength(File f) throws IOException {
        try (RandomAccessFile r = new RandomAccessFile(f, "r")) {
            long len = r.length();
            int tail = (int) Math.min(len, 70000);
            byte[] b = new byte[tail];
            r.seek(len - tail);
            r.readFully(b);
            for (int i = tail - 22; i >= 0; i--) {
                if (b[i] == 0x50 && b[i + 1] == 0x4B && b[i + 2] == 0x05 && b[i + 3] == 0x06) {
                    long cdSize = le32(b, i + 12), cdOff = le32(b, i + 16);
                    long eocd = len - tail + i;
                    long delta = eocd - cdSize - cdOff;
                    if (delta < 0) throw new IOException("Corrupt archive");
                    return delta;
                }
            }
        }
        throw new IOException("No zip/jar data found in file");
    }

    private static long le32(byte[] b, int o) {
        return (b[o] & 0xFFL) | (b[o + 1] & 0xFFL) << 8 | (b[o + 2] & 0xFFL) << 16 | (b[o + 3] & 0xFFL) << 24;
    }
}

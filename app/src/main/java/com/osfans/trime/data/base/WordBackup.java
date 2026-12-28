// SPDX-License-Identifier: GPL-3.0-or-later
package com.osfans.trime.data.base;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.regex.Pattern;

/** User-initiated single-dictionary transfer. Never unpack a profile or use a supplied path. */
public final class WordBackup {
    private WordBackup() {}
    private static final String NAME = "rime_ice.userdb.txt";
    private static final String FOLDER = "sync/qq-portable";
    private static final String ID = "#@/user_id\tqq-portable";
    private static final String[] HEADER = {
        "# Rime user dictionary", "#@/db_name\trime_ice", "#@/db_type\tuserdb"
    };
    private static final byte[] MAGIC = "Qiuqiu-Words-1\n".getBytes(StandardCharsets.US_ASCII);
    private static final long LIMIT = 128L * 1024L * 1024L;
    private static final Pattern TICK = Pattern.compile("#@/tick\\t[0-9]{1,18}");
    private static final Pattern ROW = Pattern.compile(
        "[^\\p{Cntrl}#]{1,4096}\\t[^\\p{Cntrl}]{1,4096}\\tc=-?[0-9]{1,10} d=-?[0-9]{1,24}(?:\\.[0-9]{1,24})?(?:[Ee][+-]?[0-9]{1,3})? t=[0-9]{1,18}");
    private static void check(boolean ok) throws IOException {
        if (!ok) throw new IOException("Incomplete or incompatible personal dictionary");
    }
    private static MessageDigest digest() {
        try { return MessageDigest.getInstance("SHA-256"); }
        catch (NoSuchAlgorithmException ex) { throw new IllegalStateException(ex); }
    }
    private static byte[] transfer(InputStream in, OutputStream out) throws IOException {
        MessageDigest md = digest();
        long total = 0;
        int line = 0;
        byte[] buf = new byte[32768];
        for (int n; (n = in.read(buf)) != -1;) {
            total += n;
            check(total <= LIMIT);
            for (int i = 0; i < n; i++) {
                if (buf[i] == 10) line = 0;
                else check(++line < 32768);
            }
            md.update(buf, 0, n);
            if (out != null) out.write(buf, 0, n);
        }
        check(line == 0 && total > 0);
        return md.digest();
    }
    private static byte[] hash(File f) throws IOException {
        try (InputStream in = new FileInputStream(f)) { return transfer(in, null); }
    }
    private static BufferedReader open(File f) throws IOException {
        return new BufferedReader(new InputStreamReader(new FileInputStream(f), StandardCharsets.UTF_8.newDecoder()));
    }
    private static int rows(BufferedReader reader, Writer out) throws IOException {
        int count = 0;
        for (String s; (s = reader.readLine()) != null;) {
            check(ROW.matcher(s).matches());
            if (out != null) { out.write(s); out.write('\n'); }
            count++;
        }
        return count;
    }
    /** Discard device identifiers, configuration, unrelated databases and all other metadata. */
    public static int prepare(File vault, File out) throws IOException {
        File source = new File(vault, NAME);
        check(source.isFile() && source.length() <= LIMIT);
        try (BufferedReader r = open(source);
             Writer w = new BufferedWriter(new OutputStreamWriter(new FileOutputStream(out), StandardCharsets.UTF_8))) {
            for (String header : HEADER) {
                check(header.equals(r.readLine()));
                w.write(header + "\n");
            }
            String tick = r.readLine();
            if (tick != null && tick.startsWith("#@/rime_version\t")) tick = r.readLine();
            check(tick != null && TICK.matcher(tick).matches());
            String user = r.readLine();
            check(user != null && user.startsWith("#@/user_id\t"));
            w.write(tick + "\n" + ID + "\n");
            return rows(r, w);
        }
    }
    private static int validate(File f) throws IOException {
        try (BufferedReader r = open(f)) {
            for (String header : HEADER) check(header.equals(r.readLine()));
            String tick = r.readLine();
            check(tick != null && TICK.matcher(tick).matches() && ID.equals(r.readLine()));
            int count = rows(r, null);
            check(count > 0);
            return count;
        }
    }
    public static void write(File prepared, OutputStream out) throws IOException {
        byte[] expected = hash(prepared);
        validate(prepared);
        out.write(MAGIC);
        out.write(expected);
        try (InputStream in = new FileInputStream(prepared)) {
            check(MessageDigest.isEqual(expected, transfer(in, out)));
        }
        out.flush();
    }
    private static byte[] receive(InputStream input, OutputStream output) throws IOException {
        DataInputStream in = new DataInputStream(input);
        byte[] magic = new byte[MAGIC.length];
        in.readFully(magic);
        check(MessageDigest.isEqual(MAGIC, magic));
        byte[] expected = new byte[32];
        in.readFully(expected);
        check(MessageDigest.isEqual(expected, transfer(in, output)));
        return expected;
    }
    // Read the document back from the user's provider before offering system uninstall.
    public static void verify(File prepared, InputStream input) throws IOException {
        check(MessageDigest.isEqual(hash(prepared), receive(input, null)));
    }
    // Staging is performed only on a private, completely validated copy, never on the URI.
    public static int read(InputStream input, File temp) throws IOException {
        try {
            try (FileOutputStream out = new FileOutputStream(temp)) {
                receive(input, out);
                out.getFD().sync();
            }
            return validate(temp);
        } catch (IOException ex) {
            temp.delete();
            throw ex;
        }
    }
    public static File stage(File home, File prepared) throws IOException {
        byte[] expected = hash(prepared);
        validate(prepared);
        File dir = new File(home, FOLDER);
        check(dir.isDirectory() || dir.mkdirs());
        File out = new File(dir, NAME);
        File temp = File.createTempFile("learning-", ".part", dir);
        try {
            try (InputStream in = new FileInputStream(prepared); FileOutputStream stream = new FileOutputStream(temp)) {
                check(MessageDigest.isEqual(expected, transfer(in, stream)));
                stream.getFD().sync();
            }
            check(temp.renameTo(out));
            return out;
        } finally { temp.delete(); }
    }
    // Sync success alone is not proof that native Rime consumed the staged dictionary.
    public static boolean hasMergedSample(File vault, File prepared) throws IOException {
        String sample = null;
        try (BufferedReader reader = open(prepared)) {
            for (String line; (line = reader.readLine()) != null;) {
                if (line.startsWith("#")) continue;
                sample = line.substring(0, line.lastIndexOf('\t') + 1);
                if (!line.contains("\tc=-")) break;
            }
        }
        if (sample == null || sample.isEmpty()) return false;
        try (BufferedReader reader = open(new File(vault, NAME))) {
            for (String line; (line = reader.readLine()) != null;) {
                if (line.startsWith(sample)) return true;
            }
            return false;
        }
    }
}

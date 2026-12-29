// SPDX-License-Identifier: GPL-3.0-or-later
package com.osfans.trime.data.base;

import java.io.*;
import java.util.regex.*;

/**
 * The live LevelDB remains authoritative. A successful native sync lets us mirror just its
 * portable text dump inside the application's own no-backup directory. Both locations follow
 * the platform keep-data decision. Portable copies are made only after an explicit user request.
 */
public final class LearnedWords {
    private LearnedWords() {}
    private static final String TEXT = "rime_ice.userdb.txt";
    private static final String RECOVERY = "sync/qq-kept/" + TEXT;
    private static final Pattern ID = Pattern.compile("^installation_id:\\s*[\"']?([a-zA-Z0-9_-]{1,80})[\"']?\\s*$");
    private static File current(File home) throws IOException {
        File config = new File(home, "installation.yaml");
        if (!config.isFile()) return null;
        try (BufferedReader r = new BufferedReader(new InputStreamReader(new FileInputStream(config), "UTF-8"))) {
            for (String line; (line = r.readLine()) != null;) {
                Matcher m = ID.matcher(line);
                if (m.matches()) return new File(home, "sync/" + m.group(1) + "/" + TEXT);
            }
        }
        return null;
    }
    private static boolean valid(File f) throws IOException {
        if (f == null || !f.isFile() || f.length() == 0 || f.length() > 134217728L) return false;
        try (BufferedReader r = new BufferedReader(new InputStreamReader(new FileInputStream(f), "UTF-8"))) {
            if (!"# Rime user dictionary".equals(r.readLine())) return false;
            boolean db = false, type = false, tick = false;
            for (int i=0; i<20; i++) {
                String line = r.readLine();
                if (line == null || !line.startsWith("#")) break;
                db |= line.equals("#@/db_name\trime_ice");
                type |= line.equals("#@/db_type\tuserdb");
                tick |= line.matches("#@/tick\\t[0-9]+");
            }
            return db && type && tick;
        }
    }
    private static void copy(File src, File dest) throws IOException {
        File parent = dest.getParentFile();
        if (!parent.isDirectory() && !parent.mkdirs()) throw new IOException("learning storage unavailable");
        File tmp = File.createTempFile("qq-words-", ".tmp", parent);
        try {
            try (InputStream in = new FileInputStream(src); FileOutputStream out = new FileOutputStream(tmp)) {
                byte[] buffer = new byte[32768];
                for (int n; (n = in.read(buffer)) != -1;) out.write(buffer, 0, n);
                out.getFD().sync();
            }
            if (tmp.length() != src.length() || !valid(tmp) || !tmp.renameTo(dest))
                throw new IOException("incomplete learning snapshot");
        } finally {
            tmp.delete();
        }
    }
    // Only stage a missing database. Rime performs its own merge after opening the new schema.
    public static synchronized boolean stageIfMissing(File home, File vault) throws IOException {
        File db = new File(home, "rime_ice.userdb/CURRENT");
        if (db.length() > 0L) return false;
        File out = new File(home, RECOVERY);
        if (valid(out)) return true;
        File source = current(home);
        if (!valid(source)) source = new File(vault, TEXT);
        if (!valid(source)) return false;
        copy(source, out);
        return true;
    }
    public static synchronized boolean afterSync(File home, File vault) throws IOException {
        File source = current(home);
        if (!valid(source)) return false;
        File pending = new File(home, RECOVERY);
        if (pending.isFile() && hasRows(pending) && !hasRows(source)) return false;
        copy(source, new File(vault, TEXT));
        if (pending.isFile()) pending.delete();
        return true;
    }
    private static boolean hasRows(File f) throws IOException {
        try (BufferedReader r = new BufferedReader(new InputStreamReader(new FileInputStream(f), "UTF-8"))) {
            for (String line; (line = r.readLine()) != null;)
                if (!line.startsWith("#") && !line.trim().isEmpty()) return true;
        }
        return false;
    }
}

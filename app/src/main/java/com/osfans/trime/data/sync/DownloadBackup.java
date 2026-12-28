// SPDX-License-Identifier: GPL-3.0-or-later
package com.osfans.trime.data.sync;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Export only this installation's Rime text snapshot. Never scan the user's downloads. */
public final class DownloadBackup {
    private DownloadBackup() {}
    public static final String ENABLED = "save_learning_in_downloads";
    public static final String STATUS = "download_snapshot_status";
    private static final String ITEM = "download_snapshot_uri";
    private static final String FILE = "rime_ice.userdb.txt";
    private static final Pattern INSTALL = Pattern.compile(
        "^\\s*installation_id:\\s*[\"']?([a-zA-Z0-9_-]{1,80})[\"']?\\s*$");

    public static String installationId(String line) {
        Matcher m = INSTALL.matcher(line);
        return m.matches() ? m.group(1) : null;
    }

    public static File snapshot(File home) throws Exception {
        try (BufferedReader lines = new BufferedReader(new InputStreamReader(
                 new FileInputStream(new File(home, "installation.yaml")), StandardCharsets.UTF_8))) {
            String line;
            while ((line = lines.readLine()) != null) {
                String id = installationId(line);
                if (id == null) continue;
                File f = new File(home, "sync/" + id + "/" + FILE);
                if (f.isFile() && f.length() > 0 && f.getCanonicalFile().equals(new File(home.getCanonicalFile(), "sync/" + id + "/" + FILE))) return f;
                return null;
            }
        }
        return null;
    }

    public static boolean enabled(Context c) {
        return Build.VERSION.SDK_INT >= 29 &&
            c.getSharedPreferences("integrated", 0).getBoolean(ENABLED, true);
    }

    public static synchronized void write(Context c, File home) {
        if (!enabled(c)) return;
        SharedPreferences prefs = c.getSharedPreferences("integrated", 0);
        String state = "failed";
        try {
            File f = snapshot(home);
            if (f == null) state = "waiting";
            else if (Build.VERSION.SDK_INT >= 29 && publish(c, f, prefs)) state = "saved";
        } catch (Exception ignored) {
            // A storage failure must never trigger a new deployment or disable typing.
        }
        prefs.edit().putString(STATUS, state).apply();
    }

    private static byte[] hash(InputStream stream) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        try (InputStream in = stream) {
            byte[] buffer = new byte[16384];
            int n;
            while ((n = in.read(buffer)) >= 0) md.update(buffer, 0, n);
        }
        return md.digest();
    }

    @android.annotation.TargetApi(29)
    private static boolean ours(Context c, Uri uri, String path) {
        if (uri == null || !"media".equals(uri.getAuthority())) return false;
        String[] cols = {MediaStore.MediaColumns.OWNER_PACKAGE_NAME, MediaStore.MediaColumns.RELATIVE_PATH,
            MediaStore.MediaColumns.DISPLAY_NAME};
        try (Cursor cursor = c.getContentResolver().query(uri, cols, null, null, null)) {
            return cursor != null && cursor.moveToFirst() && c.getPackageName().equals(cursor.getString(0)) &&
                (path.equals(cursor.getString(1)) || path.equals(cursor.getString(1) + "/")) &&
                FILE.equals(cursor.getString(2));
        }
    }

    @android.annotation.TargetApi(29)
    private static boolean publish(Context c, File f, SharedPreferences prefs) throws Exception {
        ContentResolver cr = c.getContentResolver();
        String path = Environment.DIRECTORY_DOWNLOADS + "/RimeQQ/sync/" + f.getParentFile().getName() + "/";
        String saved = prefs.getString(ITEM, null);
        Uri uri = saved == null ? null : Uri.parse(saved);
        boolean fresh = !ours(c, uri, path);
        byte[] source = hash(new FileInputStream(f));
        if (fresh) {
            ContentValues data = new ContentValues();
            data.put(MediaStore.MediaColumns.RELATIVE_PATH, path);
            data.put(MediaStore.MediaColumns.DISPLAY_NAME, FILE);
            data.put(MediaStore.MediaColumns.MIME_TYPE, "text/plain");
            data.put(MediaStore.MediaColumns.IS_PENDING, 1);
            uri = cr.insert(MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), data);
            if (uri == null) return false;
        } else if (MessageDigest.isEqual(source, hash(cr.openInputStream(uri)))) {
            return true;
        }
        boolean done = false;
        try {
            if (!enabled(c) || (!fresh && !ours(c, uri, path))) return false;
            try (InputStream in = new FileInputStream(f); OutputStream out = cr.openOutputStream(uri, "wt")) {
                byte[] buffer = new byte[16384];
                int n;
                while ((n = in.read(buffer)) >= 0) out.write(buffer, 0, n);
            }
            if (!MessageDigest.isEqual(source, hash(cr.openInputStream(uri)))) return false;
            if (fresh) {
                ContentValues ready = new ContentValues();
                ready.put(MediaStore.MediaColumns.IS_PENDING, 0);
                if (cr.update(uri, ready, null, null) != 1 || !ours(c, uri, path)) return false;
                prefs.edit().putString(ITEM, uri.toString()).apply();
            }
            done = true;
            return true;
        } finally {
            // Roll back only the item returned by this call's insert, never an old backup.
            if (fresh && !done) cr.delete(uri, null, null);
        }
    }
}

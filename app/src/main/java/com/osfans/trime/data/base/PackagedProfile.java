// SPDX-License-Identifier: GPL-3.0-or-later
package com.osfans.trime.data.base;

import java.io.*;
import java.util.*;
import java.util.zip.*;

/** The application signature covers the asset. Check the independent file manifest before use. */
public final class PackagedProfile {
    private PackagedProfile() {}
    private static final String PREFIX = "RimeQQ/";
    public static String revision(long updateTime, String sourcePath) {
        return RootInstaller.PLUS + ":" + updateTime + ":" + sourcePath;
    }
    public static synchronized void prepare(File home, File cache, String appId, InputStream asset) throws Exception {
        File payload = File.createTempFile("qq-pack-", ".zip", cache);
        try {
            try (OutputStream out = new FileOutputStream(payload)) {
                byte[] buf = new byte[65536];
                int total = 0;
                for (int n; (n = asset.read(buf)) != -1;) {
                    if ((total += n) > 33554432) throw new IOException("profile too large");
                    out.write(buf, 0, n);
                }
            }
            try (ZipFile archive = new ZipFile(payload)) {
                if (archive.size() != 46) throw new IOException("wrong asset file count");
                Map<String,RootInstaller.Source> entries = new HashMap<>();
                Enumeration<? extends ZipEntry> all = archive.entries();
                while (all.hasMoreElements()) {
                    ZipEntry entry = all.nextElement();
                    String path = entry.getName();
                    if (!path.startsWith(PREFIX) || entry.isDirectory()) throw new IOException("unexpected asset");
                    String name = path.substring(PREFIX.length());
                    if (!RootInstaller.candidate(name) || entries.containsKey(name))
                        throw new IOException("invalid asset entry");
                    entries.put(name, () -> archive.getInputStream(entry));
                }
                RootInstaller.install(home, appId, entries);
            }
            // Rebuild on a different installed APK, even when the visible version has not changed.
            // Never discard the learning database, the device id or an existing sync folder.
            File schema = new File(home, "build/rime_qiuqiu.schema.yaml");
            if (schema.isFile() && !schema.delete()) throw new IOException("stale schema");
        } finally {
            payload.delete();
        }
    }
}

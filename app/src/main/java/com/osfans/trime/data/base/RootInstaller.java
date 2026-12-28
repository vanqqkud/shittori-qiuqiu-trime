// SPDX-License-Identifier: GPL-3.0-or-later
package com.osfans.trime.data.base;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Only verified inputs reach the engine. Personal stores never come from the APK. */
public final class RootInstaller {
    private RootInstaller() {}
    private static final String FULL = "539aaca82b0f6e3f61a5f6220f26ca93ae132802e729c2de404035aed91bc3a5";
    static final String PLUS = "4cda4a8206eb97a06db5da1c4273c00c96ac208ac4169b955899f1e8f540e6b9";
    private static final String THEME = "Rime_QiuQiu.trime.yaml";
    private static final String[] REQUIRED = {
        "rime_qiuqiu.schema.yaml", "lua/rime_qiuqiu.lua", THEME,
        "default.yaml", "default.custom.yaml", "rime_ice.dict.yaml",
        "melt_eng.schema.yaml", "radical_pinyin.schema.yaml"
    };
    public static final String MARKER = ".auto-profile-v1";
    public interface Source { InputStream open() throws IOException; }
    public static final class InterruptedCopy extends IOException {
        public InterruptedCopy(String reason) { super(reason); }
    }
    public static boolean allowedDirectory(String dir) {
        switch (dir) {
            case "cn_dicts": case "en_dicts": case "lua": case "opencc": case "fonts": return true;
            default: return false;
        }
    }
    public static boolean candidate(String name) {
        if (!name.matches("[a-zA-Z0-9_][-a-zA-Z0-9_.]*(/[a-zA-Z0-9_][-a-zA-Z0-9_.]*)?")) return false;
        if (name.contains("..") || name.contains(".userdb")) return false;
        int slash = name.indexOf('/');
        if (slash >= 0) return allowedDirectory(name.substring(0, slash)) &&
            name.matches(".+\\.(yaml|lua|json|txt|ttf)");
        return name.equals("LICENSE") || name.equals(THEME) || name.equals("personal_phrase_t9.txt") ||
            name.equals("custom_phrase.txt") || name.equals("symbols_v.yaml") ||
            name.equals("default.yaml") || name.equals("default.custom.yaml") ||
            name.endsWith(".dict.yaml") || name.endsWith(".schema.yaml");
    }
    public static String adaptTheme(String value, String appId) {
        return Pattern.compile("option: com[.]osfans[.]trime[.]qiuqiu(?=/|\\s|$)")
            .matcher(value).replaceAll(Matcher.quoteReplacement("option: " + appId))
            .replace("同文組件", "球球设置")
            .replace("同文主頁", "球球主页")
            .replace("同文網址", "输入法名称")
            .replace("label: 同文", "label: 球球")
            .replace("label: \"同文\"", "label: \"球球\"")
            .replace("commit: https://github.com/osfans/trime", "commit: 球球同文")
            .replace("commit: \"https://github.com/osfans/trime\"", "commit: \"球球同文\"")
            .replace("https://github.com/osfans/trime", appId + "/com.osfans.trime.ui.main.MainActivity");
    }
    private static void clean(File dir) throws IOException {
        if (!dir.exists()) return;
        File[] children = dir.listFiles();
        if (children != null) for (File item : children) clean(item);
        if (!dir.delete()) throw new IOException("staging cleanup");
    }
    // 1.0.8 ships the v2 assets with only a schema name/version bump. Do not
    // replace local edits with packaged defaults. Only a pristine old schema
    // can be upgraded in place. Missing or empty required files are repaired.
    public static boolean keepLocal(boolean upgrade, String name, File local, File bundled) throws IOException {
        if (!local.isFile()) return false;
        if ("custom_phrase.txt".equals(name) || "personal_phrase_t9.txt".equals(name)) return true;
        if (!upgrade || local.length() == 0) return false;
        if (!"rime_qiuqiu.schema.yaml".equals(name) || local.length() != bundled.length()) return true;
        String previous = text(bundled).replace("1.0.8", "1.0.7");
        return !text(local).equals(previous);
    }
    private static String text(File file) throws IOException {
        try (InputStream input = new FileInputStream(file)) {
            ByteArrayOutputStream content = new ByteArrayOutputStream();
            byte[] b = new byte[8192];
            int n;
            while ((n = input.read(b)) != -1) content.write(b, 0, n);
            return content.toString("UTF-8");
        }
    }
    public static boolean installed(File home) {
        if (!new File(home, MARKER).isFile()) return false;
        for (String name : REQUIRED) if (new File(home, name).length() == 0) return false;
        return true;
    }
    public static void checkNames(Set<String> keys) throws InterruptedCopy {
        for (String name : REQUIRED) if (!keys.contains(name))
            throw new InterruptedCopy("缺少 " + name + "。请确认 RimeQQ 没有套两层，并等复制完成。");
        if (keys.size() != 41 && keys.size() != 43)
            throw new InterruptedCopy("文件数量不符。请检查内置配置。");
    }
    // Compute over sorted relative names and uncompressed file bytes, independent of ZIP timestamps.
    public static synchronized void install(File home, String appId, Map<String,Source> files) throws Exception {
        checkNames(files.keySet());
        if (!home.isDirectory() && !home.mkdirs()) throw new IOException("runtime unavailable");
        File work = new File(home, ".auto-v1-stage");
        clean(work);
        if (!work.mkdir()) throw new IOException("staging unavailable");
        try {
            byte[] buffer = new byte[65536];
            long bytes = 0;
            MessageDigest manifest = MessageDigest.getInstance("SHA-256");
            Set<String> keys = new TreeSet<>(files.keySet());
            for (String name : keys) {
                if (!candidate(name)) throw new IOException("invalid path");
                MessageDigest digest = MessageDigest.getInstance("SHA-256");
                File dest = new File(work, name);
                dest.getParentFile().mkdirs();
                try (InputStream input = files.get(name).open(); OutputStream output = new FileOutputStream(dest)) {
                    if (input == null) throw new IOException("unreadable");
                    int length;
                    while ((length = input.read(buffer)) != -1) {
                        bytes += length;
                        if (bytes > 50000000L) throw new InterruptedCopy("文件大小不符，请换用原分享文件夹。");
                        output.write(buffer, 0, length);
                        digest.update(buffer, 0, length);
                    }
                }
                manifest.update(name.getBytes(StandardCharsets.UTF_8));
                manifest.update((byte)0);
                manifest.update(digest.digest());
            }
            StringBuilder code = new StringBuilder();
            for (byte value : manifest.digest()) code.append(String.format(Locale.ROOT, "%02x", value & 255));
            if (!PLUS.equals(code.toString()) && !FULL.equals(code.toString()))
                throw new InterruptedCopy("分享文件不完整或已改动。请使用原版分享包，等复制完成再重试。");
            File theme = new File(work, THEME);
            ByteArrayOutputStream text = new ByteArrayOutputStream();
            try (InputStream input = new FileInputStream(theme)) {
                int n;
                while ((n = input.read(buffer)) != -1) text.write(buffer, 0, n);
            }
            try (OutputStream output = new FileOutputStream(theme)) {
                output.write(adaptTheme(text.toString("UTF-8"), appId).getBytes(StandardCharsets.UTF_8));
            }
            File marker = new File(home, MARKER);
            boolean upgrade = marker.isFile();
            // Same-volume rename. Never touch a live user database, snapshots, or the source.
            for (String name : keys) {
                File target = new File(home, name);
                if (keepLocal(upgrade, name, target, new File(work, name))) continue;
                target.getParentFile().mkdirs();
                if (!new File(work, name).renameTo(target)) throw new IOException("runtime copy");
            }
            File nextMarker = new File(work, MARKER);
            try (OutputStream file = new FileOutputStream(nextMarker)) {
                file.write(code.toString().getBytes(StandardCharsets.US_ASCII));
            }
            if (!nextMarker.renameTo(marker)) throw new IOException("marker");
        } finally {
            clean(work);
        }
    }
}

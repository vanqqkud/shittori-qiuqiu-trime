// SPDX-License-Identifier: GPL-3.0-or-later
package com.osfans.trime.data.base;

import java.io.*;
import java.nio.charset.StandardCharsets;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** The external folder remains the source. Import only from the user-selected local profile. Background sync never reloads scripts. */
public final class RootInstaller {
    private RootInstaller() {}
    // Keep v2's installation marker and data directory, including on an in-place upgrade.
    public static final int MAX_FILES = 1024;
    private static final long MAX_BYTES = 256L * 1024 * 1024;
    private static final String STORE = "rime_ice.userdb";
    private static final String THEME = "Rime_QiuQiu.trime.yaml";
    private static final String[] REQUIRED = {
        "rime_qiuqiu.schema.yaml", "lua/rime_qiuqiu.lua", "qq11.json", THEME,
        "default.yaml", "default.custom.yaml", "rime_ice.dict.yaml",
        "melt_eng.schema.yaml", "radical_pinyin.schema.yaml",
        "melt_eng.dict.yaml", "radical_pinyin.dict.yaml"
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
    // Only the active dictionary's closed LevelDB files may seed a NEW installation.
    // Never copy another device's identity, locks, scratch logs or derived build products.
    public static boolean databasePart(String path) {
        return path.matches("rime_ice[.]userdb/(CURRENT|MANIFEST-[0-9]{1,20}|[0-9]{1,20}[.](log|ldb|sst))");
    }
    public static boolean candidate(String name) {
        if (name.length() > 230 || !name.matches("[\\p{L}0-9_][-\\p{L}0-9_. ]*(/[\\p{L}0-9_][-\\p{L}0-9_. ]*)?")) return false;
        if (name.contains("..") || name.contains(".userdb")) return false;
        int slash = name.indexOf('/');
        if (slash >= 0) {
            String dir = name.substring(0, slash);
            if (dir.equals("lua")) return name.endsWith(".lua");
            if (dir.equals("fonts")) return name.matches(".+[.](ttf|otf|ttc|txt)");
            if (dir.equals("opencc")) return name.matches(".+[.](json|txt|ocd2)");
            return (dir.equals("cn_dicts") || dir.equals("en_dicts")) &&
                (name.endsWith(".dict.yaml") || name.endsWith(".txt"));
        }
        return name.equals("qq11.json") || name.equals("rime_qiuqiu.custom.yaml") || name.equals("LICENSE") || name.equals(THEME) || name.equals("personal_phrase_t9.txt") ||
            name.equals("custom_phrase.txt") || name.equals("symbols_v.yaml") ||
            name.equals("default.yaml") || name.equals("default.custom.yaml") ||
            name.equals("Rime_QiuQiu.trime.custom.yaml") ||
            name.equals("rime_ice.custom.yaml") || name.endsWith(".dict.yaml") || name.endsWith(".schema.yaml");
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
    public static boolean installed(File home) {
        if (!new File(home, MARKER).isFile()) return false;
        for (String name : REQUIRED) if (new File(home, name).length() == 0) return false;
        return true;
    }
    public static void checkNames(Set<String> keys) throws InterruptedCopy {
        for (String name : REQUIRED) if (!keys.contains(name))
            throw new InterruptedCopy("缺少 " + name + "。请确认 RimeQQ 没有套两层，并等复制完成。");
        if (keys.size() > MAX_FILES) throw new InterruptedCopy("RimeQQ 文件过多，请检查是否混入了备份。");
        Set<String> unique = new HashSet<>();
        for (String name : keys)
            if ((!candidate(name) && !databasePart(name)) || !unique.add(name.toLowerCase(Locale.ROOT)))
                throw new InterruptedCopy("发现无效或重名的文件，请检查 RimeQQ。");
    }

    private static String small(File f, long limit) throws IOException {
        if (f.length() == 0 || f.length() > limit)
            throw new InterruptedCopy("请检查 " + f.getName() + " 的内容和大小。");
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (InputStream in = new FileInputStream(f)) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
        }
        return out.toString("UTF-8");
    }

    private static void validate(File work) throws IOException {
        for (String name : REQUIRED)
            if (new File(work, name).length() == 0) throw new InterruptedCopy(name + " 为空，请等复制完成。");
        String schema = small(new File(work, "rime_qiuqiu.schema.yaml"), 4L << 20);
        if (!Pattern.compile("(?m)^\\s*schema_id:\\s*['\"]?rime_qiuqiu['\"]?\\s*(?:#.*)?$").matcher(schema).find()
            || !schema.contains("engine:") || !small(new File(work, "default.custom.yaml"), 1L << 20).contains("rime_qiuqiu"))
            throw new InterruptedCopy("未找到已启用的 rime_qiuqiu 方案，请使用球球同文 v1.1.2 的 RimeQQ。");
        String theme = small(new File(work, THEME), 4L << 20);
        if (!theme.contains("preset_keyboards:") || !theme.contains("style:"))
            throw new InterruptedCopy("主题文件缺少键盘或样式，请检查 " + THEME + "。");
        // Check the referenced sub-tables rather than comparing a fixed profile list.
        for (String dict : new String[]{"rime_ice", "melt_eng", "radical_pinyin"}) {
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                    new FileInputStream(new File(work, dict + ".dict.yaml")), StandardCharsets.UTF_8))) {
                boolean tables = false;
                String line;
                while ((line = reader.readLine()) != null) {
                    String key = line.split("#", 2)[0].trim();
                    if (key.equals("...") || line.indexOf('\t') >= 0) break;
                    if (key.isEmpty()) continue;
                    if (!key.startsWith("-")) {
                        tables = key.equals("import_tables:");
                    } else if (tables && key.startsWith("- ")) {
                        String entry = key.substring(2).trim().replaceAll("^['\"]|['\"]$", "") + ".dict.yaml";
                        if (!candidate(entry) || new File(work, entry).length() == 0)
                            throw new InterruptedCopy("缺少词典分表 " + entry + "，请检查 RimeQQ。");
                    }
                }
            }
        }
        File store = new File(work, STORE);
        if (!store.exists()) return;
        String manifest = small(new File(store, "CURRENT"), 128).trim();
        if (!manifest.matches("MANIFEST-[0-9]{1,20}") || new File(store, manifest).length() == 0)
            throw new InterruptedCopy("个人学习库不完整，请等复制完成或从备份恢复。");
        File[] data = store.listFiles((dir, file) -> file.matches("[0-9]+[.](log|ldb|sst)"));
        if (data == null || data.length == 0) throw new InterruptedCopy("个人学习库缺少数据文件。");
    }

    private static void move(File from, File to) throws IOException {
        File parent = to.getParentFile();
        if (!parent.isDirectory() && !parent.mkdirs()) throw new IOException("Cannot prepare destination");
        if (!from.renameTo(to)) throw new IOException("Cannot publish profile");
    }

    public static void install(File home, String appId, Map<String,Source> files) throws Exception {
        install(home, appId, files, true);
    }

    public static synchronized void install(File home, String appId, Map<String,Source> files, boolean firstRun) throws Exception {
        checkNames(files.keySet());
        if (!home.isDirectory() && !home.mkdirs()) throw new IOException("runtime unavailable");
        File work = new File(home, ".auto-v3-stage");
        File backup = new File(home, ".auto-v3-old");
        File marker = new File(home, MARKER);
        File liveStore = new File(home, STORE);
        boolean seed = firstRun && !marker.exists() && !liveStore.exists();
        clean(work);
        if (!work.mkdir()) throw new IOException("staging unavailable");
        try {
            byte[] buffer = new byte[65536];
            long bytes = 0;
            TreeSet<String> config = new TreeSet<>();
            for (String name : files.keySet()) {
                if (databasePart(name)) {
                    if (!seed) continue;
                } else {
                    config.add(name);
                }
                File dest = new File(work, name);
                dest.getParentFile().mkdirs();
                try (InputStream input = files.get(name).open(); OutputStream output = new FileOutputStream(dest)) {
                    if (input == null) throw new IOException("unreadable");
                    int length;
                    while ((length = input.read(buffer)) != -1) {
                        bytes += length;
                        if (bytes > MAX_BYTES) throw new InterruptedCopy("配置和学习库合计超过 256 MiB，请检查文件夹。");
                        output.write(buffer, 0, length);
                    }
                }
            }
            validate(work);
            File theme = new File(work, THEME);
            String adjusted = adaptTheme(small(theme, 4L << 20), appId);
            try (OutputStream output = new FileOutputStream(theme)) {
                output.write(adjusted.getBytes(StandardCharsets.UTF_8));
            }
            // The marker tracks only files managed by explicit imports. Text snapshots and the
            // live dictionary never participate in replacing or pruning managed configuration.
            try (Writer out = new OutputStreamWriter(new FileOutputStream(new File(work, MARKER)), StandardCharsets.UTF_8)) {
                for (String name : config) out.write(name + "\n");
            }
            Set<String> targets = new LinkedHashSet<>(config);
            if (marker.isFile()) {
                try (BufferedReader in = new BufferedReader(new InputStreamReader(new FileInputStream(marker), StandardCharsets.UTF_8))) {
                    String name;
                    while ((name = in.readLine()) != null) if (candidate(name)) targets.add(name);
                }
            }
            targets.add(MARKER);
            clean(backup);
            List<String> saved = new ArrayList<>();
            List<String> published = new ArrayList<>();
            try {
                for (String name : targets) {
                    File target = new File(home, name);
                    if (target.exists()) {
                        if (!target.isFile()) throw new IOException("Expected a regular file");
                        move(target, new File(backup, name));
                        saved.add(name);
                    }
                    File staged = new File(work, name);
                    if (staged.isFile()) {
                        move(staged, target);
                        published.add(name);
                    }
                }
                if (seed && !liveStore.exists() && new File(work, STORE).isDirectory()) {
                    move(new File(work, STORE), liveStore);
                }
            } catch (IOException e) {
                for (String name : published) new File(home, name).delete();
                for (String name : saved) move(new File(backup, name), new File(home, name));
                throw e;
            }
            clean(backup);
        } finally {
            clean(work);
        }
    }
}

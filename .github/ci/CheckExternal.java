// SPDX-License-Identifier: GPL-3.0-or-later
import com.osfans.trime.data.base.RootInstaller;
import java.io.*;
import java.nio.file.*;
import java.util.*;
public class CheckExternal {
    public static void main(String[] args) throws Exception {
        File source = new File(args[0]), home = new File(args[1]);
        if (home.exists()) throw new IOException();
        Map<String, RootInstaller.Source> files = new TreeMap<>();
        try (var paths = Files.walk(source.toPath())) {
            paths.filter(p -> Files.isRegularFile(p)).forEach(p -> {
                String rel = source.toPath().relativize(p).toString().replace(File.separatorChar, '/');
                if (RootInstaller.candidate(rel) || RootInstaller.databasePart(rel))
                    files.put(rel, () -> Files.newInputStream(p));
            });
        }
        RootInstaller.install(home, args[2], files);
        if (!RootInstaller.installed(home)) throw new IOException("Not installed");
        for (String name: files.keySet()) {
            if (!Arrays.equals(Files.readAllBytes(new File(home, name).toPath()),
                               Files.readAllBytes(new File(source, name).toPath()))) throw new IOException("Content mismatch " + name);
        }
        Path saved = home.toPath().resolve("rime_ice.userdb/000001.log");
        Files.createDirectories(saved.getParent());
        Files.writeString(saved, "test");
        RootInstaller.install(home, args[2], files, false);
        if (!Files.readString(saved).equals("test")) throw new IOException("Dictionary overwritten");
        System.out.println("OK staged " + files.size() + " items, protected local changes");
    }
}

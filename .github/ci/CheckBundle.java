// SPDX-License-Identifier: GPL-3.0-or-later
import com.osfans.trime.data.base.RootInstaller;
import com.osfans.trime.data.base.PackagedProfile;
import java.io.*;
import java.nio.file.*;
public class CheckBundle {
    public static void main(String[] args) throws Exception {
        File home = new File(args[1]);
        if (home.exists()) throw new IOException();
        for (int run=0; run<2; run++) {
            try (InputStream input = new FileInputStream(args[0])) {
                PackagedProfile.prepare(home, home.getParentFile(), args[2], input);
            }
            if (!RootInstaller.installed(home)) throw new IOException("Not installed");
            Path db = home.toPath().resolve("rime_ice.userdb/000001.log");
            Path pins = home.toPath().resolve("custom_phrase.txt");
            if (run == 0) {
                Files.createDirectories(db.getParent());
                Files.writeString(db, "words");
                Files.writeString(pins, "pins");
            } else if (!Files.readString(db).equals("words") || !Files.readString(pins).equals("pins")) {
                throw new IOException("User data replaced");
            }
        }
        System.out.println("OK installed twice, retained learning and local phrases");
    }
}

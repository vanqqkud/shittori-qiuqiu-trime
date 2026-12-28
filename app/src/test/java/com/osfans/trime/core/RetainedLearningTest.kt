// SPDX-License-Identifier: GPL-3.0-or-later
package com.osfans.trime.core

import com.osfans.trime.data.base.LearnedWords
import com.osfans.trime.data.base.PackagedProfile
import java.io.File
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Test

class RetainedLearningTest {
    private val header = "# Rime user dictionary\n#@/db_name\trime_ice\n#@/db_type\tuserdb\n#@/tick\t3\n#@/user_id\ttest-device\n"
    private val words = header + "ni hao \t你好\tc=3 d=2 t=3\n"
    private val name = "rime_ice.userdb.txt"
    private val kept = "sync/qq-kept/$name"
    private val source = "sync/test-device/$name"

    private fun withStore(test: (File, File) -> Unit) {
        val root = Files.createTempDirectory("retention").toFile()
        try {
            val home = root.resolve("files/RimeQQ").apply { mkdirs() }
            home.resolve("installation.yaml").writeText("installation_id: \"test-device\"\n")
            home.resolve(source).apply { parentFile.mkdirs(); writeText(words) }
            test(home, root.resolve("no_backup"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun noCopyOfProfileOrSettings() = withStore { home, vault ->
        home.resolve("preferences.xml").writeText("unrelated")
        home.resolve("test.lua").writeText("unrelated")
        assertTrue(LearnedWords.afterSync(home, vault))
        assertEquals(listOf(name), vault.listFiles()!!.map { it.name })
        assertEquals(words, vault.resolve(name).readText())
    }
    @Test fun recoverWithOnlyPrivateSnapshot() = withStore { home, vault ->
        assertTrue(LearnedWords.afterSync(home, vault))
        home.deleteRecursively()
        assertTrue(LearnedWords.stageIfMissing(home, vault))
        assertEquals(words, home.resolve(kept).readText())
        assertTrue(LearnedWords.stageIfMissing(home, vault))
    }
    @Test fun liveLearningWins() = withStore { home, vault ->
        assertTrue(LearnedWords.afterSync(home, vault))
        home.resolve("rime_ice.userdb/CURRENT").apply { parentFile.mkdirs(); writeText("MANIFEST-0002") }
        assertFalse(LearnedWords.stageIfMissing(home, vault))
        assertFalse(home.resolve(kept).exists())
    }
    @Test fun cleanUninstallNoRestore() = withStore { home, vault ->
        assertTrue(LearnedWords.afterSync(home, vault))
        vault.deleteRecursively()
        home.deleteRecursively()
        assertFalse(LearnedWords.stageIfMissing(home, vault))
        assertFalse(home.resolve(kept).exists())
    }
    @Test fun incompleteSyncCannotReplaceRetainedWords() = withStore { home, vault ->
        assertTrue(LearnedWords.afterSync(home, vault))
        assertTrue(LearnedWords.stageIfMissing(home, vault))
        home.resolve(source).writeText(header)
        assertFalse(LearnedWords.afterSync(home, vault))
        assertEquals(words, vault.resolve(name).readText())
        assertTrue(home.resolve(kept).exists())
        home.resolve(source).writeText(words)
        assertTrue(LearnedWords.afterSync(home, vault))
        assertFalse(home.resolve(kept).exists())
    }
    @Test fun pathEscapeRejected() = withStore { home, vault ->
        home.resolve("installation.yaml").writeText("installation_id: ../test-device\n")
        assertFalse(LearnedWords.afterSync(home, vault))
    }
    @Test fun differentDictionaryRejected() = withStore { home, vault ->
        home.resolve(source).writeText(words.replace("rime_ice", "other"))
        assertFalse(LearnedWords.afterSync(home, vault))
        assertFalse(LearnedWords.stageIfMissing(home, vault))
    }
    @Test fun appReplacementRefreshesDictionaryEvenAtSameVersion() {
        assertNotEquals(PackagedProfile.revision(11L, "a"), PackagedProfile.revision(11L, "b"))
        assertNotEquals(PackagedProfile.revision(11L, "a"), PackagedProfile.revision(12L, "a"))
        assertEquals(PackagedProfile.revision(11L, "a"), PackagedProfile.revision(11L, "a"))
    }
}

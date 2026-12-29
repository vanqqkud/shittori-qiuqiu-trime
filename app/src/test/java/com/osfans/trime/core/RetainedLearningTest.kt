// SPDX-License-Identifier: GPL-3.0-or-later
package com.osfans.trime.core

import com.osfans.trime.data.base.RootInstaller
import com.osfans.trime.data.base.LearnedWords
import com.osfans.trime.data.base.WordBackup
import java.io.ByteArrayOutputStream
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

    private fun exported(home: File, vault: File): ByteArray {
        assertTrue(LearnedWords.afterSync(home, vault))
        val text = home.resolve("temporary")
        assertEquals(1, WordBackup.prepare(vault, text))
        val out = ByteArrayOutputStream()
        WordBackup.write(text, out)
        val bytes = out.toByteArray()
        WordBackup.verify(text, bytes.inputStream())
        return bytes
    }

    @Test fun portableWordsOnly() = withStore { home, vault ->
        home.resolve("custom_phrase.txt").writeText("local-custom")
        home.resolve("other.lua").writeText("no-code")
        val bytes = exported(home, vault)
        val contents = String(bytes, Charsets.UTF_8)
        assertTrue(contents.contains("你好"))
        assertFalse(contents.contains("test-device"))
        assertFalse(contents.contains("local-custom"))
        assertFalse(contents.contains("no-code"))
    }

    @Test fun readAndStageNeverReplaceLiveDb() = withStore { home, vault ->
        val db = home.resolve("rime_ice.userdb/CURRENT").apply { parentFile.mkdirs(); writeText("live") }
        val bytes = exported(home, vault)
        val copy = home.resolve("validated")
        assertEquals(1, WordBackup.read(bytes.inputStream(), copy))
        val staged = WordBackup.stage(home, copy)
        assertEquals(home.resolve("sync/qq-portable/rime_ice.userdb.txt"), staged)
        assertEquals(copy.readText(), staged.readText())
        assertEquals(staged, WordBackup.stage(home, copy))
        assertEquals("live", db.readText())
        assertEquals(words, vault.resolve(name).readText())
        assertTrue(WordBackup.hasMergedSample(vault, copy))
        vault.resolve(name).writeText(header)
        assertFalse(WordBackup.hasMergedSample(vault, copy))
    }

    @Test fun rejectTruncatedOrChangedDocument() = withStore { home, vault ->
        val bytes = exported(home, vault)
        val changed = bytes.copyOf().apply { this[lastIndex - 1] = '5'.code.toByte() }
        for (copy in listOf(bytes.copyOf(5), bytes.copyOf(bytes.size - 1), changed, bytes + bytes)) {
            val tmp = home.resolve("test-copy")
            assertTrue(runCatching { WordBackup.read(copy.inputStream(), tmp) }.isFailure)
            assertFalse(tmp.exists())
            assertTrue(runCatching { WordBackup.verify(home.resolve("temporary"), copy.inputStream()) }.isFailure)
        }
        assertEquals(words, vault.resolve(name).readText())
    }

    @Test fun noPortableFileForEmptyLearning() = withStore { home, vault ->
        home.resolve(source).writeText(header)
        assertTrue(LearnedWords.afterSync(home, vault))
        val text = home.resolve("empty")
        assertEquals(0, WordBackup.prepare(vault, text))
        assertTrue(runCatching { WordBackup.write(text, ByteArrayOutputStream()) }.isFailure)
    }

    @Test fun rejectProfileOrOtherDictionary() = withStore { home, vault ->
        val tmp = home.resolve("test-copy")
        for (file in listOf(words, "schema: bad", "return {}", "# Rime user dictionary", "PK..")) {
            assertTrue(runCatching { WordBackup.read(file.byteInputStream(), tmp) }.isFailure)
        }
        assertTrue(LearnedWords.afterSync(home, vault))
        vault.resolve(name).writeText(words.replace("rime_ice", "other"))
        assertTrue(runCatching { WordBackup.prepare(vault, tmp) }.isFailure)
    }

    @Test fun rejectUnexpectedMetadataBeforeStaging() = withStore { home, vault ->
        val copy = home.resolve("copy")
        WordBackup.read(exported(home, vault).inputStream(), copy)
        copy.appendText("#@/db_name\tother\n")
        assertTrue(runCatching { WordBackup.stage(home, copy) }.isFailure)
        assertFalse(home.resolve("sync/qq-portable/$name").exists())
    }

    @Test fun portableRoundTripWithVersionAndRealRowFormat() = withStore { home, vault ->
        home.resolve(source).writeText(words.replace("#@/tick", "#@/rime_version\t1.17.0\n#@/tick")
            .replace("d=2","d=1.5123e-05"))
        val bytes = exported(home, vault)
        val copy = home.resolve("copy")
        assertEquals(1, WordBackup.read(bytes.inputStream(), copy))
        assertTrue(copy.readText().contains("d=1.5123e-05"))
    }

    @Test fun preservePrivateEditsOnUpdate() = withStore { home, _ ->
        val fresh = home.resolve("bundled").apply { writeText("version: 1.0.8") }
        val target = home.resolve("local").apply { writeText("edited") }
        for (name in listOf("Rime_QiuQiu.trime.yaml", "rime_qiuqiu.schema.yaml", "custom_phrase.txt", "personal_phrase_t9.txt", "default.custom.yaml")) {
            assertTrue(RootInstaller.keepLocal(true, name, target, fresh))
        }
    }

    @Test fun repeatInstallPreservesCurrentSchema() = withStore { home, _ ->
        val fresh = home.resolve("bundled").apply { writeText("version: 1.1.2") }
        val local = home.resolve("local").apply { writeText("version: 1.1.2") }
        assertTrue(RootInstaller.keepLocal(true, "rime_qiuqiu.schema.yaml", local, fresh))
        local.writeText("version: 1.1.0")
        assertFalse(RootInstaller.keepLocal(true, "rime_qiuqiu.schema.yaml", local, fresh))
    }

    @Test fun onlyStockSchemaBumpsAutomatically() = withStore { home, _ ->
        val fresh = home.resolve("bundled").apply { writeText("version: 1.0.8") }
        val local = home.resolve("local").apply { writeText("version: 1.0.7") }
        assertFalse(RootInstaller.keepLocal(true, "rime_qiuqiu.schema.yaml", local, fresh))
        local.writeText("version: 1.0.6")
        assertTrue(RootInstaller.keepLocal(true, "rime_qiuqiu.schema.yaml", local, fresh))
        local.writeText("")
        assertFalse(RootInstaller.keepLocal(true, "rime_qiuqiu.schema.yaml", local, fresh))
    }
}

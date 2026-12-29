// SPDX-License-Identifier: GPL-3.0-or-later
package com.osfans.trime.core

import com.osfans.trime.data.base.RootInstaller
import com.osfans.trime.data.sync.IntegratedFolder
import com.osfans.trime.ui.setup.Activation
import com.osfans.trime.ui.setup.Activation.Step
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

class IntegratedProfileTest {
    private fun names() = mutableSetOf("qq11.json", "rime_qiuqiu.schema.yaml", "lua/rime_qiuqiu.lua",
        "Rime_QiuQiu.trime.yaml", "default.yaml", "default.custom.yaml", "rime_ice.dict.yaml",
        "melt_eng.schema.yaml", "radical_pinyin.schema.yaml", "melt_eng.dict.yaml", "radical_pinyin.dict.yaml").apply {
        repeat(31) { add("cn_dicts/item$it.dict.yaml") }
    }

    @Test fun requireKeyboardMetadata() {
        assertTrue(RootInstaller.candidate("qq11.json"))
        assertTrue(RootInstaller.candidate("rime_qiuqiu.custom.yaml"))
        assertFalse(RootInstaller.candidate("random.json"))
        assertTrue(runCatching { RootInstaller.checkNames(names().apply { remove("qq11.json"); add("other.dict.yaml") }) }.isFailure)
    }

    @Test fun folderBeforeInstall() { RootInstaller.checkNames(names()) }
    @Test fun installBeforeFolder() {
        val input = mutableSetOf<String>()
        assertTrue(runCatching { RootInstaller.checkNames(input) }.isFailure)
        input.addAll(names())
        RootInstaller.checkNames(input)
    }
    @Test fun plusCountAccepted() {
        RootInstaller.checkNames(names().apply { add("cn_dicts/a.dict.yaml"); add("cn_dicts/b.dict.yaml") })
    }
    @Test fun missingLuaEvenWithMatchingCount() {
        val input = names().apply { remove("lua/rime_qiuqiu.lua"); add("lua/not_it.lua") }
        assertTrue(runCatching { RootInstaller.checkNames(input) }.isFailure)
    }
    @Test fun backupIsNotAProfile() {
        assertTrue(runCatching { RootInstaller.checkNames(setOf("sync/device/rime_ice.userdb.txt")) }.isFailure)
    }
    @Test fun nestedPathNotAccepted() {
        assertFalse(RootInstaller.candidate("RimeQQ/rime_qiuqiu.schema.yaml"))
    }
    @Test fun allowExtraModules() {
        RootInstaller.checkNames(names().apply { add("lua/extra.lua") })
    }
    @Test fun idempotentAction() {
        val app = "com.osfans.trime.qiuqiu.auto.v1"
        val option = "option: $app/com.osfans.trime.ui.main.MainActivity"
        assertEquals(option, RootInstaller.adaptTheme(option, app))
    }
    @Test fun legacyShortcutLabelsAreLocal() {
        val name = "rime.qq"
        for (quote in listOf("", "\"")) {
            val yaml = "label: ${quote}同文${quote}\ncommit: ${quote}https://github.com/osfans/trime${quote}"
            val local = RootInstaller.adaptTheme(yaml, name)
            assertFalse(local.contains("github.com"))
            assertTrue(local.contains("label: ${quote}球球${quote}"))
            assertTrue(local.contains("commit: ${quote}球球同文${quote}"))
            assertEquals(local, RootInstaller.adaptTheme(local, name))
        }
    }
    @Test fun onlyProfileDirectories() {
        for (d in listOf("sync", "build", "a.userdb", "Android", "Download")) assertFalse(RootInstaller.allowedDirectory(d))
    }
    @Test fun noRootPopupAfterDeployment() {
        assertEquals(Step.ENABLE, Activation.next(false, false, false, false, true))
    }
    @Test fun alreadyEnabledFirstLaunchOnlyOpensPicker() {
        assertEquals(Step.PICK, Activation.next(true, false, false, false, true))
    }
    @Test fun returnFromSettingsOpensPickerImmediately() {
        assertEquals(Step.PICK, Activation.next(true, false, true, false, true))
    }
    @Test fun delayedEnableIsNotACancellation() {
        assertEquals(Step.WAIT, Activation.next(false, false, true, false, true))
        assertEquals(Step.PICK, Activation.next(true, false, true, false, false))
    }
    @Test fun cancellingEnableNeverLoopsOrFinishesAsConfigured() {
        assertEquals(Step.HELP_ENABLE, Activation.next(false, false, true, false, false))
    }
    @Test fun pickerLosingFocusDoesNotMarkDone() {
        assertEquals(Step.WAIT, Activation.next(true, false, true, true, true))
        assertEquals(Step.HELP_PICK, Activation.next(true, false, true, true, false))
    }
    @Test fun configurationRequiresSelectionInEveryState() {
        for (x in 0..15) {
            fun step(selected: Boolean) = Activation.next(x and 1 != 0, selected,
                x and 2 != 0, x and 4 != 0, x and 8 != 0)
            assertTrue(step(false) != Step.DONE)
            assertEquals(Step.DONE, step(true))
        }
    }
    @Test fun delayedSelectionAfterRecreationIsAccepted() {
        assertEquals(Step.DONE, Activation.next(true, true, false, true, false))
    }
    @Test fun rejectOtherLocations() {
        assertFalse(IntegratedFolder.validId("primary:Documents/RimeQQ"))
        assertFalse(IntegratedFolder.validId("primary:Documents"))
        assertFalse(IntegratedFolder.validId("primary:"))
        assertFalse(IntegratedFolder.validId("primary:Download"))
    }

    @Test fun relativeNames() {
        assertTrue(RootInstaller.candidate("lua/mod.lua"))
    }
    @Test fun traversalIsRejected() {
        for (path in listOf("/data", "RimeQQ/../db", "RimeQQ//db", "RimeQQ/a\\b", "RimeQQ/./a")) {
            assertFalse(RootInstaller.candidate(path))
        }
    }
    @Test fun noPersonalStores() {
        for (path in listOf("x.userdb/db", "sync/a", "build/data", "user.yaml", "installation.yaml", "a.apk")) {
            assertFalse(RootInstaller.candidate(path))
        }
    }
    @Test fun redirectsSettingsOnly() {
        val old = "com.osfans.trime.qiuqiu"
        val new = "$old.auto.v1"
        assertEquals("option: $new/com.osfans.trime.ui.main.MainActivity",
            RootInstaller.adaptTheme("option: $old/com.osfans.trime.ui.main.MainActivity", new))
        assertEquals("label: $old", RootInstaller.adaptTheme("label: $old", new))
    }
    @Test fun invalidSchemaDoesNotOverwriteLearning() {
        val tmp = Files.createTempDirectory("bootstrap").toFile()
        try {
            val store = tmp.resolve("x.userdb")
            store.writeText("keep")
            val files = names().associateWith { RootInstaller.Source { byteArrayOf(1).inputStream() } }
            assertTrue(runCatching { RootInstaller.install(tmp, "app", files) }.isFailure)
            assertFalse(RootInstaller.installed(tmp))
            assertEquals("keep", store.readText())
            assertEquals(listOf("x.userdb"), tmp.list()!!.toList())
        } finally {
            tmp.deleteRecursively()
        }
    }
    @Test fun localBackupOnly() {
        assertTrue(IntegratedFolder.validId("primary:RimeQQ"))
        assertFalse(IntegratedFolder.validId("primary:Download/RimeQQ"))
        for (path in listOf("primary:", "primary:Rime", "primary:Android/data", "other:RimeQQ")) {
            assertFalse(IntegratedFolder.validId(path))
        }
    }
    @Test fun acceptDictionaryExport() {
        assertTrue(IntegratedFolder.isSnapshot("sync/1000-ab-cd/rime_ice.userdb.txt"))
    }
    @Test fun rejectCodeAndConfigFromSharedTree() {
        for (file in listOf("a.lua", "user.yaml", "rime_ice.userdb", "../rime_ice.userdb.txt", "theme.yaml", "x.apk")) {
            assertFalse(IntegratedFolder.isSnapshot("sync/abc/$file"))
        }
        assertFalse(IntegratedFolder.isSnapshot("sync/../rime_ice.userdb.txt"))
    }
    @Test fun normalFirstSync() = runBlocking {
        val log = mutableListOf<String>()
        assertTrue(FirstSync.run({ log.add("ready") }, { log.add("sync") }, { log.add("retry") }))
        assertEquals(listOf("ready", "sync"), log)
    }
    @Test fun slowNotificationStillQueuesSync() = runBlocking {
        val log = mutableListOf<String>()
        assertTrue(FirstSync.run({ delay(5000) }, { log.add("sync") }, { error("not needed") }, 5))
        assertEquals(listOf("sync"), log)
    }
    @Test fun failedSyncRetriesDeploymentOnce() = runBlocking {
        var calls = 0
        var retries = 0
        assertTrue(FirstSync.run({}, { ++calls > 1 }, { retries++ }))
        assertEquals(2, calls)
        assertEquals(1, retries)
    }
    @Test fun repeatedFailureDoesNotSpin() = runBlocking {
        var retries = 0
        assertFalse(FirstSync.run({}, { error("failure") }, { retries++ }))
        assertEquals(1, retries)
    }
    @Test fun retryDeadline() = runBlocking {
        assertFalse(FirstSync.run({}, { false }, { delay(5000) }, 10, 10))
    }
    @Test fun opensUserDictionaryBeforeRestoringAndChecksItAfterSync() = runBlocking {
        val log = mutableListOf<String>()
        assertTrue(FirstSync.syncSelected({ log.add("open") }, { log.add("sync") }))
        assertEquals(listOf("open", "sync", "open"), log)
    }
    @Test fun missingSchemaAfterSyncRequestsRetry() = runBlocking {
        var ready = true
        assertFalse(FirstSync.syncSelected({ ready }, { ready = false; true }))
    }

    @Test fun newActivityDoesNotStackSettings() {
        assertEquals(Step.WAIT, Activation.guarded(false,false,false,false,true,false,true))
        assertEquals(Step.HELP_ENABLE, Activation.guarded(false,false,false,false,true,false,false))
    }
    @Test fun enableAfterNewActivityStillShowsOnePicker() {
        assertEquals(Step.PICK, Activation.guarded(true,false,false,false,true,false,false))
        assertEquals(Step.HELP_PICK, Activation.guarded(true,false,false,false,true,true,false))
    }
    @Test fun pickerCancellationSurvivesNewTaskAndLostFocus() {
        repeat(40) {
            assertEquals(Step.WAIT, Activation.guarded(true,false,false,false,false,true,true))
            assertEquals(Step.HELP_PICK, Activation.guarded(true,false,false,false,false,true,false))
        }
    }
    @Test fun lateSystemSelectionClosesRecreatedSetup() {
        assertEquals(Step.DONE, Activation.guarded(false,true,false,false,true,true,true))
    }
    @Test fun manualRetryCanStillEnable() {
        assertEquals(Step.ENABLE, Activation.guarded(false,false,false,false,false,false,false))
    }

    private fun sample(): MutableMap<String, RootInstaller.Source> = names().associateWith {
        source(when (it) {
            "rime_qiuqiu.schema.yaml" -> "schema:\n  schema_id: rime_qiuqiu\nengine: {}"
            "Rime_QiuQiu.trime.yaml" -> "style: {}\npreset_keyboards: {}"
            "default.custom.yaml" -> "patch:\n  schema_list: [{schema: rime_qiuqiu}]"
            else -> "x"
        })
    }.toMutableMap()

    private fun source(text: String) = RootInstaller.Source { text.byteInputStream() }
    private fun temporary(block: (java.io.File) -> Unit) {
        val home = Files.createTempDirectory("profile").toFile()
        try { block(home) } finally { home.deleteRecursively() }
    }

    @Test fun personalPhrasesAndPins() = temporary { home ->
        val files = sample()
        files["personal_phrase_t9.txt"] = source("test")
        files["rime_qiuqiu.custom.yaml"] = source("patch: {}")
        files["fonts/测试.otf"] = source("font")
        RootInstaller.install(home, "app", files)
        assertTrue(RootInstaller.installed(home))
        for (key in files.keys) assertTrue(home.resolve(key).isFile)
        assertEquals("test", home.resolve("personal_phrase_t9.txt").readText())
    }

    @Test fun explicitReloadReadsChangesAndPrunesOnlyManagedFiles() = temporary { home ->
        val files = sample()
        files["lua/extra.lua"] = source("return {}")
        RootInstaller.install(home, "app", files)
        home.resolve("user.yaml").writeText("keep")
        files.remove("lua/extra.lua")
        files["Rime_QiuQiu.trime.yaml"] = source("style: {key_text_size: 19}\npreset_keyboards: {}")
        RootInstaller.install(home, "app", files, false)
        assertTrue(home.resolve("Rime_QiuQiu.trime.yaml").readText().contains("19"))
        assertFalse(home.resolve("lua/extra.lua").exists())
        assertEquals("keep", home.resolve("user.yaml").readText())
    }

    @Test fun incompleteReferencedDictionaryFailsBeforeOverwrite() = temporary { home ->
        val files = sample()
        RootInstaller.install(home, "app", files)
        files["rime_ice.dict.yaml"] = source("import_tables:\n  - cn_dicts/missing # extra\n...")
        assertTrue(runCatching { RootInstaller.install(home, "app", files) }.isFailure)
        assertTrue(RootInstaller.installed(home))
        assertEquals("x", home.resolve("rime_ice.dict.yaml").readText())
    }

    @Test fun levelDbAllowList() {
        for (name in listOf("CURRENT", "MANIFEST-000015", "123.ldb", "000017.log", "99.sst"))
            assertTrue(RootInstaller.databasePart("rime_ice.userdb/$name"))
        for (name in listOf("LOCK", "LOG", "abc.lua", "../CURRENT", "MANIFEST-../", "12.ldb.bak"))
            assertFalse(RootInstaller.databasePart("rime_ice.userdb/$name"))
        assertFalse(RootInstaller.databasePart("other.userdb/CURRENT"))
    }

    @Test fun seedNewStoreAndNeverReplaceLiveData() = temporary { home ->
        val files = sample()
        files["rime_ice.userdb/CURRENT"] = source("MANIFEST-000007\n")
        files["rime_ice.userdb/MANIFEST-000007"] = source("descriptor")
        files["rime_ice.userdb/000001.ldb"] = source("test")
        files["rime_ice.userdb/000002.log"] = source("")
        RootInstaller.install(home, "app", files)
        val item = home.resolve("rime_ice.userdb/000001.ldb")
        assertEquals("test", item.readText())
        item.writeText("new")
        RootInstaller.install(home, "app", files)
        assertEquals("new", item.readText())
    }

    @Test fun damagedSeedRejected() = temporary { home ->
        val files = sample()
        files["rime_ice.userdb/CURRENT"] = source("MANIFEST-000009\n")
        assertTrue(runCatching { RootInstaller.install(home, "app", files) }.isFailure)
        assertFalse(home.resolve("rime_ice.userdb").exists())
    }

    @Test fun installedStoreIsNeverOpenedForCopy() = temporary { home ->
        val store = home.resolve("rime_ice.userdb")
        store.mkdir()
        store.resolve("CURRENT").writeText("live")
        val files = sample()
        files["rime_ice.userdb/CURRENT"] = RootInstaller.Source { error("busy") }
        RootInstaller.install(home, "app", files)
        assertEquals("live", store.resolve("CURRENT").readText())
    }

    @Test fun v2MarkerStillUsableAndConfigCanBeReplaced() = temporary { home ->
        val files = sample()
        RootInstaller.install(home, "app", files)
        home.resolve(RootInstaller.MARKER).writeText("0".repeat(64))
        assertTrue(RootInstaller.installed(home))
        files["rime_qiuqiu.custom.yaml"] = source("patch: {}")
        RootInstaller.install(home, "app", files, false)
        assertTrue(home.resolve("rime_qiuqiu.custom.yaml").exists())
    }

    @Test fun rejectNameCollisionsAndInvalidPaths() {
        for (path in listOf("DEFAULT.yaml", "lua/../foo.lua", "lua/a.bak", "fonts/a.lua", "a.exe", "other.userdb/CURRENT")) {
            assertTrue(runCatching { RootInstaller.checkNames(names().apply { add(path) }) }.isFailure)
        }
    }

    @Test fun exportOnlyLocalSnapshot() {
        assertEquals("sync/test-ID/rime_ice.userdb.txt", IntegratedFolder.ownSnapshot("installation_id: \"test-ID\"\n"))
        for (s in listOf("other: value", "installation_id: ../user", "installation_id: a/b"))
            assertTrue(IntegratedFolder.ownSnapshot(s) == null)
    }

    @Test fun rollbackOnPublicationFailure() = temporary { home ->
        val files = sample()
        RootInstaller.install(home, "app", files)
        val old = home.resolve("default.yaml").readText()
        files["default.yaml"] = source("changed")
        home.resolve("z.dict.yaml").mkdir()
        files["z.dict.yaml"] = source("x")
        assertTrue(runCatching { RootInstaller.install(home, "app", files) }.isFailure)
        assertTrue(RootInstaller.installed(home))
        assertEquals(old, home.resolve("default.yaml").readText())
    }
}

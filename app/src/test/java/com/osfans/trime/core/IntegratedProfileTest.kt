// SPDX-License-Identifier: GPL-3.0-or-later
package com.osfans.trime.core

import com.osfans.trime.data.base.IntegratedProfile
import com.osfans.trime.data.sync.DownloadBackup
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
    @Test fun onlyOwnInstallationSnapshot() {
        val tmp = Files.createTempDirectory("backup").toFile()
        try {
            tmp.resolve("installation.yaml").writeText("installation_id: \"a-b-1\"")
            tmp.resolve("sync/other/rime_ice.userdb.txt").apply { parentFile!!.mkdirs(); writeText("other") }
            assertTrue(DownloadBackup.snapshot(tmp) == null)
            val expected = tmp.resolve("sync/a-b-1/rime_ice.userdb.txt")
            expected.parentFile!!.mkdirs()
            expected.writeText("fixture")
            assertEquals(expected, DownloadBackup.snapshot(tmp))
        } finally {
            tmp.deleteRecursively()
        }
    }
    @Test fun neverPublishEmptyFileOrLiveUserDb() {
        val tmp = Files.createTempDirectory("backup").toFile()
        try {
            tmp.resolve("installation.yaml").writeText("installation_id: a-b-1")
            tmp.resolve("sync/a-b-1/rime_ice.userdb.txt").apply { parentFile!!.mkdirs(); writeText("") }
            tmp.resolve("rime_ice.userdb").writeText("live")
            assertTrue(DownloadBackup.snapshot(tmp) == null)
        } finally {
            tmp.deleteRecursively()
        }
    }
    @Test fun snapshotIdMustBeAnIsolatedName() {
        for (id in listOf("..", "a/b", "a.b", "../../db", "", "x".repeat(81))) {
            assertTrue(DownloadBackup.installationId("installation_id: $id") == null)
        }
        assertEquals("clean_ID-1", DownloadBackup.installationId("installation_id: clean_ID-1"))
    }

    @Test fun freshInstallStartsWithSystemEnableNotAFolder() {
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
    @Test fun explicitBackupCanUseDocumentsButNeverStorageRoot() {
        assertTrue(IntegratedFolder.validId("primary:Documents/RimeQQ"))
        assertFalse(IntegratedFolder.validId("primary:Documents"))
        assertFalse(IntegratedFolder.validId("primary:"))
        assertFalse(IntegratedFolder.validId("primary:Download"))
    }

    @Test fun relativeNames() {
        assertEquals("lua/mod.lua", IntegratedProfile.localName("RimeQQ/lua/mod.lua"))
    }
    @Test fun traversalIsRejected() {
        for (path in listOf("/data", "RimeQQ/../db", "RimeQQ//db", "RimeQQ/a\\b", "RimeQQ/./a")) {
            assertTrue(runCatching { IntegratedProfile.localName(path) }.isFailure)
        }
    }
    @Test fun noPersonalStores() {
        for (path in listOf("x.userdb/db", "sync/a", "build/data", "user.yaml", "installation.yaml", "a.apk")) {
            assertTrue(runCatching { IntegratedProfile.localName("RimeQQ/$path") }.isFailure)
        }
    }
    @Test fun redirectsSettingsOnly() {
        val old = "com.osfans.trime.qiuqiu"
        val new = "$old.integrated.r2"
        assertEquals("option: $new/com.osfans.trime.ui.main.MainActivity",
            IntegratedProfile.adaptTheme("option: $old/com.osfans.trime.ui.main.MainActivity", new))
        assertEquals("label: $old", IntegratedProfile.adaptTheme("label: $old", new))
    }
    @Test fun badDigestDoesNotOverwriteLearning() {
        val tmp = Files.createTempDirectory("bootstrap").toFile()
        try {
            val store = tmp.resolve("x.userdb")
            store.writeText("keep")
            assertTrue(runCatching { IntegratedProfile.install(tmp, "app") { byteArrayOf(1).inputStream() } }.isFailure)
            assertEquals("keep", store.readText())
            assertEquals(listOf("x.userdb"), tmp.list()!!.toList())
        } finally {
            tmp.deleteRecursively()
        }
    }
    @Test fun localBackupOnly() {
        assertTrue(IntegratedFolder.validId("primary:RimeQQ"))
        assertTrue(IntegratedFolder.validId("primary:RimeQQ_整合版"))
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
}

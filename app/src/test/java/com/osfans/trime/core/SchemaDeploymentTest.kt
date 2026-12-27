// SPDX-License-Identifier: GPL-3.0-or-later

package com.osfans.trime.core

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SchemaDeploymentTest {
    @Test
    fun selectionSurvivesRepeatedImports() = runBlocking {
        var external = "previous"
        var local = external
        var active = local
        persistSchemaSelection({ local = "updated"; true }, { active = local }, { external = local })
        repeat(3) {
            RimeMaintenanceMutex.withLock { local = external; active = local }
            assertEquals("updated", active)
        }
    }

    @Test
    fun immediateDeployWaitsForExternalWriteback() = runBlocking {
        val saved = CompletableDeferred<Unit>()
        val publishNow = CompletableDeferred<Unit>()
        val events = mutableListOf<String>()
        val change = launch {
            persistSchemaSelection(
                save = { events.add("save") },
                compile = { events.add("compile") },
                publish = { saved.complete(Unit); publishNow.await(); events.add("export") },
            )
        }
        saved.await()
        val deploy = launch(start = CoroutineStart.UNDISPATCHED) {
            RimeMaintenanceMutex.withLock { events.add("import") }
        }
        assertEquals(listOf("save", "compile"), events)
        publishNow.complete(Unit)
        change.join()
        deploy.join()
        assertEquals(listOf("save", "compile", "export", "import"), events)
    }

    @Test
    fun failedSaveDoesNotPublish() = runBlocking {
        var touched = false
        val result = runCatching { persistSchemaSelection({ false }, { touched = true }, { touched = true }) }
        assertTrue(result.isFailure && !touched)
    }

    @Test
    fun failedDeployDoesNotPublish() = runBlocking {
        var published = false
        val result = runCatching { persistSchemaSelection({ true }, { error("compile") }, { published = true }) }
        assertTrue(result.isFailure && !published)
    }

    @Test
    fun exportErrorsReachCallerAndReleaseLock() = runBlocking {
        val result = runCatching { persistSchemaSelection({ true }, {}, { error("write") }) }
        assertEquals("write", result.exceptionOrNull()?.message)
        RimeMaintenanceMutex.withLock { assertTrue(true) }
    }
}

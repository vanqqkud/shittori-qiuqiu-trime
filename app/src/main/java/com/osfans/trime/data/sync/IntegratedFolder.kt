// SPDX-License-Identifier: GPL-3.0-or-later
package com.osfans.trime.data.sync

internal object IntegratedFolder {
    // Configuration is staged separately by RootInstaller. Ongoing sync accepts only text snapshots.
    private val snapshot = Regex("""sync/[a-zA-Z0-9_-]{1,80}/rime_ice\.userdb\.txt""")
    fun isSnapshot(path: String) = snapshot.matches(path)
    // Never publish a snapshot belonging to a different installation.
    fun ownSnapshot(installation: String): String? {
        val id = installation.lineSequence().firstOrNull { it.startsWith("installation_id:") }
            ?.substringAfter(':')?.trim()?.trim('"', '\'') ?: return null
        return "sync/$id/rime_ice.userdb.txt".takeIf { isSnapshot(it) }
    }

    fun validId(id: String) = RootTree.validId(id)
}

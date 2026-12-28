// SPDX-License-Identifier: GPL-3.0-or-later
package com.osfans.trime.data.sync

internal object IntegratedFolder {
    // Configuration is staged separately by RootInstaller. Ongoing sync accepts only text snapshots.
    private val snapshot = Regex("""sync/[a-zA-Z0-9_-]{1,80}/rime_ice\.userdb\.txt""")
    fun isSnapshot(path: String) = snapshot.matches(path)
    fun validId(id: String) = RootTree.validId(id)
}

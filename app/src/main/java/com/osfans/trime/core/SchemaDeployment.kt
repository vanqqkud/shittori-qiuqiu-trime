// SPDX-License-Identifier: GPL-3.0-or-later

package com.osfans.trime.core

/**
 * Manual deploy and user sync import the external tree. Keep both out until
 * the updated selection has been compiled and exported to that same tree.
 */
internal suspend fun persistSchemaSelection(
    save: suspend () -> Boolean,
    compile: suspend () -> Unit,
    publish: suspend () -> Unit,
) = RimeMaintenanceMutex.withLock {
    check(save()) { "Failed to save the selected schemas" }
    compile()
    publish()
}

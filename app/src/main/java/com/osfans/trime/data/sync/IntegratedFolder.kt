// SPDX-License-Identifier: GPL-3.0-or-later
package com.osfans.trime.data.sync

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract

internal object IntegratedFolder {
    // Only learned text snapshots. Never import scripts, configuration or live databases.
    private val snapshot = Regex("""sync/[a-zA-Z0-9_-]{1,80}/rime_ice\.userdb\.txt""")
    fun isSnapshot(path: String) = snapshot.matches(path)
    fun validId(id: String): Boolean =
        id in setOf("primary:RimeQQ", "primary:RimeQQ_整合版", "primary:Documents/RimeQQ", "primary:Download/RimeQQ")

    fun checkDestination(resolver: ContentResolver, uri: Uri) {
        require(uri.authority == "com.android.externalstorage.documents")
        val root = DocumentsContract.getTreeDocumentId(uri)
        require(validId(root))
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(uri, root)
        val column = DocumentsContract.Document.COLUMN_DISPLAY_NAME
        checkNotNull(resolver.query(children, arrayOf(column), null, null, null)).use { rows ->
            while (rows.moveToNext()) {
                require(rows.getString(0) in setOf("sync", ".nomedia"))
            }
        }
        val listing = SafTreeWalker.listTree(resolver, uri, root, skipUserDb = false)
        require(listing.files.all { it.relativePath == ".nomedia" || isSnapshot(it.relativePath) })
    }
}

// SPDX-License-Identifier: GPL-3.0-or-later
package com.osfans.trime.data.sync;

import android.content.ContentResolver;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.provider.DocumentsContract;
import android.provider.DocumentsContract.Document;
import com.osfans.trime.data.base.RootInstaller;
import java.io.IOException;
import java.util.*;

public final class RootTree {
    private RootTree() {}
    private static final String PROVIDER = "com.android.externalstorage.documents";
    public static final String ID = "primary:RimeQQ";
    public static boolean validId(String id) { return ID.equals(id); }
    public static boolean valid(Uri tree) {
        try {
            return tree != null && "content".equals(tree.getScheme()) &&
                PROVIDER.equals(tree.getAuthority()) && validId(DocumentsContract.getTreeDocumentId(tree));
        } catch (RuntimeException ex) { return false; }
    }
    public static Intent picker() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION |
                Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION | Intent.FLAG_GRANT_PREFIX_URI_PERMISSION);
        if (Build.VERSION.SDK_INT >= 26) intent.putExtra(DocumentsContract.EXTRA_INITIAL_URI,
            DocumentsContract.buildDocumentUri(PROVIDER, ID));
        return intent;
    }
    public static Map<String,RootInstaller.Source> read(ContentResolver cr, Uri uri) throws IOException {
        if (!valid(uri)) throw new SecurityException("Expected internal RimeQQ");
        Map<String,RootInstaller.Source> files = new HashMap<>();
        Queue<String> dirs = new ArrayDeque<>();
        dirs.add("");
        Set<String> seen = new HashSet<>();
        while (!dirs.isEmpty()) {
            String dir = dirs.remove();
            String parent = dir.isEmpty() ? ID : ID + "/" + dir;
            Uri children = DocumentsContract.buildChildDocumentsUriUsingTree(uri, parent);
            try (Cursor c = cr.query(children, new String[]{Document.COLUMN_DISPLAY_NAME,
                    Document.COLUMN_DOCUMENT_ID, Document.COLUMN_MIME_TYPE}, null, null, null)) {
                if (c == null) throw new IOException("Cannot open folder");
                while (c.moveToNext()) {
                    String name = c.getString(0);
                    String id = c.getString(1);
                    if (name == null || !id.equals(parent + "/" + name) || name.contains("/")) continue;
                    if (Document.MIME_TYPE_DIR.equals(c.getString(2))) {
                        if (dir.isEmpty() && (RootInstaller.allowedDirectory(name) ||
                                name.equals("rime_ice.userdb")) && seen.add(name)) dirs.add(name);
                        continue;
                    }
                    String path = dir.isEmpty() ? name : dir + "/" + name;
                    if (!RootInstaller.candidate(path) && !RootInstaller.databasePart(path)) continue;
                    Uri file = DocumentsContract.buildDocumentUriUsingTree(uri, id);
                    if (files.put(path, () -> cr.openInputStream(file)) != null || files.size() > RootInstaller.MAX_FILES)
                        throw new RootInstaller.InterruptedCopy("文件过多或文件重名，请检查 RimeQQ。");
                }
            }
        }
        return files;
    }
}

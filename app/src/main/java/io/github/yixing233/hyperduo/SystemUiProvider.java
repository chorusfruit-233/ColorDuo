/* SPDX-License-Identifier: GPL-3.0-only */
package io.github.yixing233.hyperduo;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.net.Uri;
import android.os.Binder;
import android.os.Process;
import java.util.Arrays;

/** The manifest gates access to the provider. Binder calls also verify the calling UID. */
abstract class SystemUiProvider extends ContentProvider {
    @Override public final boolean onCreate() { return true; }

    /** Return true for SystemUI and false for local access. Reject every other UID. */
    final boolean requireTrustedCaller() {
        int uid = Binder.getCallingUid();
        if (uid == Process.myUid()) return false;
        String[] packages = getContext().getPackageManager().getPackagesForUid(uid);
        if (packages == null || !Arrays.asList(packages).contains(Prefs.SYSTEMUI_PACKAGE)) {
            throw new SecurityException("ColorDuo data is restricted to SystemUI");
        }
        return true;
    }

    @Override public Cursor query(Uri u, String[] p, String s, String[] a, String order) { throw new UnsupportedOperationException(); }
    @Override public String getType(Uri u) { return null; }
    @Override public Uri insert(Uri u, ContentValues v) { throw new UnsupportedOperationException(); }
    @Override public int update(Uri u, ContentValues v, String s, String[] a) { throw new UnsupportedOperationException(); }
    @Override public int delete(Uri u, String s, String[] a) { throw new UnsupportedOperationException(); }
}

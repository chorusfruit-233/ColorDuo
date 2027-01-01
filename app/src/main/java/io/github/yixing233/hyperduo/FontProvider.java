/* SPDX-License-Identifier: GPL-3.0-only */
package io.github.yixing233.hyperduo;

import android.content.Context;
import android.net.Uri;
import android.os.ParcelFileDescriptor;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;

/** Opens only the module's private font copies. No enumeration, writes or URI grants. */
public final class FontProvider extends SystemUiProvider {
    static final String AUTHORITY = BuildConfig.APPLICATION_ID + ".fonts";
    static final String DIRECTORY = "colorduo-fonts";

    public static File directory(Context context) {
        return new File(context.createDeviceProtectedStorageContext().getNoBackupFilesDir(), DIRECTORY);
    }

    @Override public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        requireTrustedCaller();
        if (!"r".equals(mode) || !AUTHORITY.equals(uri.getAuthority()) || uri.getPathSegments().size() != 1) {
            throw new FileNotFoundException("Expected one read-only ColorDuo font");
        }
        String name = uri.getLastPathSegment();
        if (name == null || !name.matches("duo-[0-9]+-[^/]+")) {
            throw new FileNotFoundException("Invalid font name");
        }
        File root = directory(getContext());
        File file = new File(root, name);
        File canonical;
        try {
            canonical = file.getCanonicalFile();
        } catch (IOException invalid) {
            throw new FileNotFoundException("Font unavailable");
        }
        if (!canonical.equals(file.getAbsoluteFile()) || !file.isFile()) {
            throw new FileNotFoundException("Font unavailable");
        }
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY);
    }
}

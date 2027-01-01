/* SPDX-License-Identifier: GPL-3.0-only */
package io.github.yixing233.hyperduo;

import android.content.ContentResolver;
import android.content.Context;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.ParcelFileDescriptor;

import java.io.File;
import java.io.IOException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

/** Keep provider startup and font parsing off the SystemUI drawing thread. */
final class SystemUiFonts {
    private SystemUiFonts() {}

    static void attach(Context app) {
        ContentResolver resolver = app.getContentResolver();
        Executor main = app.getMainExecutor();
        TrioRenderer.installFontLoader((path, deliver) ->
                CompletableFuture.supplyAsync(() -> read(resolver, path))
                        .whenCompleteAsync((face, error) -> {
                            if (ColorOsReload.retiring) return;
                            deliver.accept(face);
                            if (face != null) TrioHooks.invalidateHosts();
                        }, main));
    }

    static Typeface read(ContentResolver resolver, String path) {
        File file = new File(path);
        File parent = file.getParentFile();
        if (parent == null) return null;
        try {
            if (!FontProvider.DIRECTORY.equals(parent.getName())) {
                // Older builds kept the selected font under Android/media/<package>/fonts.
                if (!parent.getPath().endsWith("/Android/media/" + BuildConfig.APPLICATION_ID + "/fonts")) return null;
                return Typeface.createFromFile(file);
            }
            Uri uri = new Uri.Builder().scheme(ContentResolver.SCHEME_CONTENT)
                    .authority(FontProvider.AUTHORITY).appendPath(file.getName()).build();
            try (ParcelFileDescriptor fd = resolver.openFileDescriptor(uri, "r")) {
                return fd == null ? null : new Typeface.Builder(fd.getFileDescriptor()).build();
            }
        } catch (IOException | RuntimeException inaccessible) {
            return null;
        }
    }
}

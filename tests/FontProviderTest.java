/* SPDX-License-Identifier: GPL-3.0-only */
package io.github.yixing233.hyperduo;

import android.content.Context;
import android.net.Uri;
import android.os.Binder;
import android.os.ParcelFileDescriptor;
import java.io.FileNotFoundException;
import java.nio.file.Files;

/** Exercise the production descriptor policy using an isolated temporary directory. */
public final class FontProviderTest {
    private static int checks;

    private static void reject(FontProvider provider, Uri uri, String mode) throws Exception {
        try {
            provider.openFile(uri, mode);
            throw new AssertionError("unexpected file access");
        } catch (FileNotFoundException expected) {
            checks++;
        }
    }

    public static void main(String[] args) throws Exception {
        FontProvider provider = new FontProvider();
        provider.context = new Context();
        var dir = FontProvider.directory(provider.context).toPath();
        Files.createDirectories(dir);
        String name = "duo-123-字体.ttf";
        var selected = Files.createFile(dir.resolve(name));
        String authority = BuildConfig.APPLICATION_ID + ".fonts";
        var uri = new Uri(authority, name);
        Binder.caller = 3333;
        try {
            provider.openFile(uri, "r");
            throw new AssertionError("third-party sender opened a font");
        } catch (SecurityException expected) {
            checks++;
        }
        Binder.caller = 1000;
        var opened = provider.openFile(uri, "r");
        if (!selected.equals(opened.file().toPath()) || opened.mode() != ParcelFileDescriptor.MODE_READ_ONLY)
            throw new AssertionError("expected only the selected font, read-only");
        checks++;
        for (String mode : new String[]{"w", "wa", "rw", "rwt"}) reject(provider, uri, mode);
        reject(provider, new Uri("wrong", name), "r");
        reject(provider, new Uri(authority), "r");
        reject(provider, new Uri(authority, "..", name), "r");
        reject(provider, new Uri(authority, "../" + name), "r");
        reject(provider, new Uri(authority, "duo-0-missing"), "r");
        Files.createFile(dir.resolve("unrelated"));
        reject(provider, new Uri(authority, "unrelated"), "r");
        Files.createSymbolicLink(dir.resolve("duo-2-link"), selected);
        reject(provider, new Uri(authority, "duo-2-link"), "r");
        System.out.println("Private font provider and caller checks passed: " + checks);
    }
}

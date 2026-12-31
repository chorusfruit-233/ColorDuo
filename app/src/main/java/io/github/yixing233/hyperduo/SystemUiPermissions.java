/* SPDX-License-Identifier: GPL-3.0-only */
package io.github.yixing233.hyperduo;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;

/** Check the UID running the hook. The settings APK does not request the host's permissions. */
final class SystemUiPermissions {
    private SystemUiPermissions() {}

    static boolean has(Context host, String permission) {
        try {
            return host.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED;
        } catch (RuntimeException unavailable) {
            return false;
        }
    }

    static boolean phoneState(Context host) {
        return has(host, Manifest.permission.READ_PHONE_STATE)
                || has(host, "android.permission.READ_PRIVILEGED_PHONE_STATE");
    }

    static boolean networkType(Context host) {
        return phoneState(host)
                || (Build.VERSION.SDK_INT >= 33 && has(host, Manifest.permission.READ_BASIC_PHONE_STATE));
    }
}

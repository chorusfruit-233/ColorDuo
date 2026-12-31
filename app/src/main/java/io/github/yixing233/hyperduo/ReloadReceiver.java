/* SPDX-License-Identifier: GPL-3.0-only */
package io.github.yixing233.hyperduo;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.IntentFilter;

import androidx.core.content.ContextCompat;

/** Settings are sent from the module's UID to a receiver running under SystemUI's UID. */
final class ReloadReceiver {
    private ReloadReceiver() {}

    static void register(Context host, BroadcastReceiver receiver) {
        ContextCompat.registerReceiver(host, receiver, new IntentFilter(Prefs.ACTION_RELOAD),
                BuildConfig.APPLICATION_ID + ".permission.RELOAD_SETTINGS", null, ContextCompat.RECEIVER_EXPORTED);
    }
}

/* SPDX-License-Identifier: GPL-3.0-only */
package io.github.yixing233.hyperduo;

import android.annotation.SuppressLint;
import android.content.res.Resources;

final class SystemUiResources {
    private SystemUiResources() {}

    // These resources belong to the installed SystemUI, not ColorDuo's R table.
    // Their IDs vary across firmware releases. Callers cache successful lookups.
    @SuppressLint("DiscouragedApi")
    static int resolve(Resources resources, String type, String name) {
        return resources.getIdentifier(name, type, Prefs.SYSTEMUI_PACKAGE);
    }
}

/* Copyright (C) 2026 jahn2007 and ColorDuo contributors. SPDX-License-Identifier: GPL-3.0-only */
package io.github.yixing233.hyperduo;

import android.os.Bundle;

/** Only SystemUI may request a persisted snapshot from another process. */
public final class LegacySettingsProvider extends SystemUiProvider {
    @Override public Bundle call(String method, String arg, Bundle extras) {
        boolean systemUi = requireTrustedCaller();
        if (!"snapshot".equals(method)) throw new IllegalArgumentException("Unknown method");
        if (systemUi) LegacySettings.heartbeat(extras == null ? 0 : extras.getInt("api", 0));
        return TrioSettings.from(SettingsStore.preferences(getContext()),
                getContext().getResources().getDisplayMetrics().density).toBundle();
    }
}

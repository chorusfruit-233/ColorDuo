/* SPDX-License-Identifier: GPL-3.0-only */
package io.github.yixing233.hyperduo;

import android.content.SharedPreferences;
import android.os.Bundle;

/**
 * The active style stays in the original keys read by both framework variants.
 * Keep the other style locally in the same file so a single commit can exchange
 * them. Only the active snapshot ever crosses the SystemUI boundary.
 */
public final class StyleProfiles {
    private static final String INACTIVE = "inactive.";
    private StyleProfiles() {}

    private static boolean shared(String key) {
        return switch (key) {
            case Prefs.KEY_ENABLED, Prefs.KEY_HIDE_HD, Prefs.KEY_NAV_STYLE,
                    Prefs.KEY_NAV_LABELS, Prefs.KEY_DEBUG_LOG -> true;
            default -> false;
        };
    }

    private static int active(SharedPreferences prefs) {
        return Prefs.normalizeTrioStyle(prefs.getInt(Prefs.KEY_TRIO_STYLE, Prefs.DEF_TRIO_STYLE));
    }

    // Freeze inherited values before the first edit, including capsule layout
    // switches that previously fell back to the ring when absent.
    public static synchronized boolean initialize(SharedPreferences prefs, float density) {
        if (prefs.contains(INACTIVE + Prefs.KEY_TRIO_STYLE)) return true;
        int other = active(prefs) == Prefs.STYLE_RING ? Prefs.STYLE_CAPSULE : Prefs.STYLE_RING;
        SharedPreferences.Editor editor = prefs.edit();
        archive(editor, TrioSettings.from(prefs, density, other));
        return editor.commit();
    }

    private static void archive(SharedPreferences.Editor editor, TrioSettings settings) {
        Bundle values = settings.toBundle();
        for (String key : values.keySet()) {
            if (shared(key)) continue;
            String stored = INACTIVE + Prefs.styledBase(key);
            Object value = values.get(key);
            if (value instanceof Boolean v) editor.putBoolean(stored, v);
            else if (value instanceof Integer v) editor.putInt(stored, v);
            else if (value instanceof String v) editor.putString(stored, v);
            else throw new IllegalStateException("Unsupported profile setting: " + key);
        }
    }

    public static synchronized TrioSettings read(SharedPreferences prefs, float density, int requested) {
        int style = Prefs.normalizeTrioStyle(requested);
        TrioSettings base = TrioSettings.from(prefs, density, style);
        if (style == active(prefs) || prefs.getInt(INACTIVE + Prefs.KEY_TRIO_STYLE, -1) != style)
            return base;
        // Use the style's wire keys and types, retaining live global values and
        // normal migration defaults for keys added in later versions.
        Bundle values = base.toBundle();
        for (String key : values.keySet()) {
            if (shared(key)) continue;
            String stored = INACTIVE + Prefs.styledBase(key);
            Object value = values.get(key);
            if (value instanceof Boolean v) values.putBoolean(key, prefs.getBoolean(stored, v));
            else if (value instanceof Integer v) values.putInt(key, prefs.getInt(stored, v));
            else if (value instanceof String v) values.putString(key, prefs.getString(stored, v));
        }
        return TrioSettings.fromBundle(values);
    }

    // Font installation can finish after a style switch. Update its original
    // owner, and only release files no longer referenced by either profile.
    public static synchronized String replaceFont(SharedPreferences prefs, int style, String path) {
        String current = Prefs.KEY_FONT_PATH, other = INACTIVE + current;
        boolean visible = active(prefs) == style;
        String key = visible ? current : other;
        String old = prefs.getString(key, "");
        if (old == null || old.equals(path) || !prefs.edit().putString(key, path).commit()) return "";
        return old.equals(prefs.getString(visible ? other : current, "")) ? "" : old;
    }

    public static synchronized boolean select(SharedPreferences prefs, float density, int requested) {
        int style = Prefs.normalizeTrioStyle(requested);
        if (style == active(prefs)) return false;
        TrioSettings incoming = read(prefs, density, style);
        SharedPreferences.Editor editor = prefs.edit();
        archive(editor, TrioSettings.from(prefs, density));
        incoming.writeTo(editor);
        return editor.commit();
    }
}

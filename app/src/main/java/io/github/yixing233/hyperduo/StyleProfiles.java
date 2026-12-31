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
        boolean archived = prefs.contains(INACTIVE + Prefs.KEY_TRIO_STYLE);
        SharedPreferences.Editor editor = prefs.edit();
        // Capture each style's original battery typography before any edits.
        // Older profiles shared it with RAM and the ring's top/bottom openings.
        boolean changed = seedTypography(prefs, editor, "");
        if (archived) {
            changed |= seedTypography(prefs, editor, INACTIVE);
        } else {
            int other = active(prefs) == Prefs.STYLE_RING ? Prefs.STYLE_CAPSULE : Prefs.STYLE_RING;
            archive(editor, TrioSettings.from(prefs, density, other));
            changed = true;
        }
        return !changed || editor.commit();
    }

    private static boolean seedTypography(SharedPreferences prefs, SharedPreferences.Editor editor, String prefix) {
        boolean size = !prefs.contains(prefix + Prefs.KEY_MEMORY_SIZE);
        boolean weight = !prefs.contains(prefix + Prefs.KEY_MEMORY_WEIGHT);
        if (size) editor.putInt(prefix + Prefs.KEY_MEMORY_SIZE,
                prefs.getInt(prefix + Prefs.KEY_VALUE_SIZE, Prefs.DEF_VALUE_SIZE));
        if (weight) editor.putInt(prefix + Prefs.KEY_MEMORY_WEIGHT,
                prefs.getInt(prefix + Prefs.KEY_VALUE_WEIGHT, Prefs.DEF_VALUE_WEIGHT));
        boolean ends = !prefs.contains(prefix + Prefs.KEY_VALUE_END_SIZE);
        if (ends) editor.putInt(prefix + Prefs.KEY_VALUE_END_SIZE,
                prefs.getInt(prefix + Prefs.KEY_VALUE_SIZE, Prefs.DEF_VALUE_END_SIZE));
        return size || weight || ends;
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
        if (style == active(prefs) || prefs.getInt(INACTIVE + Prefs.KEY_TRIO_STYLE, -1) != style)
            return TrioSettings.from(prefs, density, style);
        // Older archives lack newer options. Only shared keys should read live
        // values, otherwise the first edit after upgrading leaks across styles.
        TrioSettings defaults = TrioSettings.defaults();
        defaults.trioStyle = style;
        Bundle values = defaults.toBundle();
        for (String key : values.keySet()) {
            String stored = shared(key) ? key : INACTIVE + Prefs.styledBase(key);
            Object value = values.get(key);
            if (Prefs.KEY_GLYPH_HALF_PCT.equals(key) && !prefs.contains(stored)) {
                int old = prefs.getInt(INACTIVE + Prefs.KEY_GLYPH_SCALE, Prefs.DEF_GLYPH_SCALE);
                values.putInt(key, 2 * Prefs.clamp(old, Prefs.MIN_GLYPH_SCALE, Prefs.MAX_GLYPH_SCALE));
            } else if (value instanceof Boolean v) values.putBoolean(key, prefs.getBoolean(stored, v));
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

    /** Publish both validated snapshots in one edit, preserving local font ownership. */
    public static synchronized boolean restore(SharedPreferences prefs, float density,
                                               TrioSettings active, TrioSettings other) {
        if (active.trioStyle == other.trioStyle) throw new IllegalArgumentException();
        TrioSettings local = read(prefs, density, active.trioStyle);
        active.fontPath = local.fontPath;
        active.debugLog = local.debugLog;
        other.fontPath = read(prefs, density, other.trioStyle).fontPath;
        SharedPreferences.Editor editor = prefs.edit();
        archive(editor, other);
        active.writeTo(editor);
        return editor.commit();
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

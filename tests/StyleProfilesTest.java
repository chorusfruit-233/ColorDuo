/* SPDX-License-Identifier: GPL-3.0-only */
package io.github.yixing233.hyperduo;

import android.content.SharedPreferences;
import io.github.yixing233.hyperduo.ReviewChargeRegressionTest.Memory;

/** Exercise the persisted style exchange, legacy provider and modern wire formats. */
public final class StyleProfilesTest {
    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    private static void save(SharedPreferences prefs, TrioSettings s) {
        var editor = prefs.edit();
        s.writeTo(editor);
        editor.commit();
    }

    private static void checkTransport(TrioSettings active, TrioSettings previous, Memory remote) {
        save(remote, active);
        check(active.equals(TrioSettings.from(remote)), "modern cold read");
        check(active.equals(TrioSettings.fromBundle(active.toBundle(), previous)), "live style broadcast");
        check(active.equals(TrioSettings.fromBundle(active.toBundle())), "legacy provider");
        check(remote.values.keySet().stream().noneMatch(k -> k.startsWith("inactive.")), "private archive leaked");
    }

    private static void upgrade(int first, int other) {
        Memory prefs = new Memory(), remote = new Memory();
        prefs.edit().putInt(Prefs.KEY_TRIO_STYLE, first)
                .putBoolean(Prefs.KEY_SHOW_WIFI, false)
                .putString(Prefs.KEY_RING_LAYOUT, "7||8|")
                .putString(Prefs.styledKey(Prefs.KEY_RING_LAYOUT, Prefs.STYLE_CAPSULE), "7|5|8|4")
                .putInt(Prefs.KEY_GLYPH_SCALE, 150)
                .putInt(Prefs.KEY_CLOCK_SIZE, 50)
                .putString(Prefs.KEY_FONT_PATH, "/fonts/shared.ttf")
                .putInt(Prefs.KEY_COLOR_CHARGING_ON_DARK, 0xff012345).commit();
        TrioSettings original = TrioSettings.from(prefs, 3f, first);
        TrioSettings inherited = TrioSettings.from(prefs, 3f, other);
        check(StyleProfiles.initialize(prefs, 3f), "first migration");
        int before = prefs.commits;
        StyleProfiles.initialize(prefs, 3f);
        check(!StyleProfiles.select(prefs, 3f, first) && prefs.commits == before, "idempotent initialization");
        check(TrioSettings.from(prefs, 3f).equals(original), "upgrade preserves active style");
        check(StyleProfiles.replaceFont(prefs, first, "/fonts/new.ttf").isEmpty(), "other style still needs original font");
        prefs.edit().putInt(Prefs.KEY_GLYPH_HALF_PCT, 411)
                .putInt(Prefs.KEY_GLYPH_DX, -11).putInt(Prefs.KEY_GLYPH_DY, 5).putBoolean(Prefs.KEY_CLOCK_SECONDS, true)
                .putBoolean(Prefs.KEY_CHARGE_FLOW, true).putBoolean(Prefs.KEY_PERF_POWER, true)
                .putInt(Prefs.KEY_WIFI_DX, -7).putInt(Prefs.KEY_VALUE_SIZE, 42)
                .putBoolean(Prefs.styledKey(Prefs.KEY_SHOW_WIFI, first), true)
                .putInt(Prefs.styledKey(Prefs.KEY_SIGNAL_MODE, first), Prefs.SIGNAL_PARALLEL)
                .putBoolean(Prefs.KEY_TYPE_ON_SIGNAL, true)
                .putInt(Prefs.KEY_BOLT_MODE, Prefs.BOLT_INLINE).putInt(Prefs.KEY_BOLT_GAP, 7)
                .putBoolean(Prefs.KEY_BOLT_ANIMATION, false)
                .putBoolean(Prefs.KEY_SHADE_NATIVE, true).putBoolean(Prefs.KEY_SHADE_DETAILS, true)
                .putBoolean(Prefs.KEY_SHADE_SYSTEM_COLORS, true)
                .putInt(Prefs.KEY_SHADE_TOP, Prefs.READING_CURRENT).putInt(Prefs.KEY_SHADE_BOTTOM, Prefs.READING_VOLTAGE)
                .putInt(Prefs.KEY_SHADE_SIGNAL, Prefs.SHADE_PARALLEL).putInt(Prefs.KEY_SHADE_TYPE, Prefs.SHADE_TYPE_ABOVE)
                .putString(Prefs.styledKey(Prefs.KEY_RING_LAYOUT, first), Prefs.EMPTY_LAYOUT)
                .putInt(Prefs.KEY_COLOR_CHARGING_ON_DARK, 0xffaaff66).commit();
        TrioSettings edited = TrioSettings.from(prefs, 3f);
        check(edited.glyphScale == 205.5f && edited.glyphDx == -11 && edited.glyphDy == 5,
                "half-percent size and half-dp offsets replace old integer settings");
        check(edited.signalMode == Prefs.SIGNAL_PARALLEL && edited.typeOnSignal && !inherited.typeOnSignal,
                "outside labels belong to one profile");
        check(edited.boltMode == Prefs.BOLT_INLINE && edited.boltGap == 7 && !edited.boltAnimation
                && inherited.boltMode == Prefs.BOLT_FOLLOW && inherited.boltGap == 3 && inherited.boltAnimation,
                "charging bolt settings belong to one profile");
        TrioAppearance panel = TrioAppearance.of(edited).controlCenter;
        check(panel.nativeHeader && panel.shadeSystemColors && !inherited.shadeSystemColors
                && panel.combinedSignal() && panel.parallelSignal && !panel.ownsWifi()
                && panel.usesReading(Prefs.READING_CURRENT) && panel.usesReading(Prefs.READING_VOLTAGE)
                && !inherited.shadeNative && !inherited.shadeDetails,
                "control center settings belong to one profile");
        before = prefs.commits;
        check(inherited.equals(StyleProfiles.read(prefs, 3f, other)), "inactive tile preserves full inherited state");
        check(before == prefs.commits, "preview cannot publish changes");
        check(StyleProfiles.select(prefs, 3f, other) && prefs.commits == before + 1, "one transaction");
        check(inherited.equals(TrioSettings.from(prefs, 3f)), "tile matches actual switch");
        checkTransport(inherited, edited, remote);
        check(StyleProfiles.replaceFont(prefs, first, "/fonts/late.ttf").equals("/fonts/new.ttf"),
                "late font import updates only its owner");
        edited.fontPath = "/fonts/late.ttf";
        check(inherited.equals(TrioSettings.from(prefs, 3f)), "late import leaves active font alone");
        prefs.edit().putBoolean(Prefs.KEY_ENABLED, false).putBoolean(Prefs.KEY_HIDE_HD, true)
                .putBoolean(Prefs.KEY_DEBUG_LOG, true).putInt(Prefs.KEY_NAV_LABELS, 1)
                .putInt(Prefs.KEY_GLYPH_HALF_PCT, 194).putInt(Prefs.KEY_TRACK_ALPHA, 88)
                .putInt(Prefs.KEY_COLOR_CHARGING_ON_DARK, Prefs.DEF_COLOR_CHARGING_ON_DARK).commit();
        TrioSettings second = TrioSettings.from(prefs, 3f);
        edited.enabled = second.enabled; edited.hideHd = second.hideHd;
        edited.debugLog = second.debugLog; edited.navLabels = second.navLabels;
        for (int i = 0; i < 6; i++) {
            // Simulate restarting the settings process with only disk values.
            Memory reopened = new Memory();
            reopened.values.putAll(prefs.values);
            prefs = reopened;
            StyleProfiles.initialize(prefs, 3f);
            TrioSettings next = i % 2 == 0 ? edited : second;
            TrioSettings previous = TrioSettings.from(prefs, 3f);
            check(next.equals(StyleProfiles.read(prefs, 3f, next.trioStyle)), "saved preview after restart");
            StyleProfiles.select(prefs, 3f, next.trioStyle);
            check(next.equals(TrioSettings.from(prefs, 3f)), "full style round trip");
            checkTransport(next, previous, remote);
        }
    }

    private static void upgradeNewOptions(int first, int other) {
        Memory p = new Memory();
        // Simulate a 0.4.11 archive, which predates these options.
        p.edit().putInt(Prefs.KEY_TRIO_STYLE, first)
                .putInt("inactive." + Prefs.KEY_TRIO_STYLE, other)
                .putInt("inactive." + Prefs.KEY_GLYPH_SCALE, 135).commit();
        check(StyleProfiles.initialize(p, 3f), "0.4.11 upgrade");
        p.edit().putBoolean("protocol_first", true)
                .putBoolean(Prefs.KEY_MEASURED_SIGNAL, true)
                .putBoolean(Prefs.KEY_DATA_RADIO_TYPE, true)
                .putBoolean(Prefs.KEY_DUO_MODE, true)
                .putBoolean(Prefs.KEY_DUO_BARS, false)
                .putString(Prefs.KEY_DUO_TOP, "10|||")
                .putInt(Prefs.KEY_COLOR_CHARGING_PAUSED_ON_LIGHT, 0xff999911)
                .putInt(Prefs.KEY_COLOR_CHARGING_PAUSED_ON_DARK, 0xff222233).commit();
        TrioSettings edited = TrioSettings.from(p, 3f);
        TrioSettings inactive = StyleProfiles.read(p, 3f, other);
        check(!edited.toBundle().keySet().contains("protocol_first"), "discard obsolete charging mode on upgrade");
        check(inactive.glyphScale == 135 && !inactive.measuredSignal
                && !inactive.dataRadioType && !inactive.duoMode && inactive.duoBars
                && inactive.encodedDuoTop().isEmpty()
                && inactive.chargingPausedOnLight == Prefs.DEF_COLOR_CHARGING_PAUSED_ON_LIGHT
                && inactive.chargingPausedOnDark == Prefs.DEF_COLOR_CHARGING_PAUSED_ON_DARK,
                "new options must not leak to the previous version's archived style");
        check(StyleProfiles.select(p, 3f, other) && inactive.equals(TrioSettings.from(p, 3f)),
                "upgraded archive matches preview");
        check(StyleProfiles.select(p, 3f, first) && edited.equals(TrioSettings.from(p, 3f)),
                "new options survive switching back");
    }

    /** v1.8.0 (1e9ff9a) central value, time and type bounds through both hook APIs. */
    private static void largeTextTransport() {
        for (int style : new int[]{Prefs.STYLE_RING, Prefs.STYLE_CAPSULE}) {
            Memory prefs = new Memory();
            TrioSettings settings = TrioSettings.defaults();
            settings.trioStyle = style;
            settings.ringZones = Prefs.decodeLayout("1,7|3|8|");
            settings.showMobile = settings.showSim2 = true;
            settings.showSim1 = false;
            settings.valueSize = 80;
            settings.clockSize = settings.typeSize = style == Prefs.STYLE_RING ? 64 : 80;
            save(prefs, settings);
            TrioSettings stored = TrioSettings.from(prefs);
            for (TrioSettings restored : new TrioSettings[]{stored, TrioSettings.fromBundle(stored.toBundle()),
                    TrioSettings.fromBundle(stored.toBundle(), TrioSettings.defaults())}) {
                check(restored.valueSize == 80 && restored.clockSize == settings.clockSize
                        && restored.typeSize == settings.typeSize, "large text survives reload " + style);
                check(!restored.showSim1 && restored.showSim2
                        && java.util.Arrays.equals(restored.ringZones[0], new int[]{Prefs.PART_WIFI, Prefs.PART_SIM_1}),
                        "hidden card priority survives reload " + style);
            }
        }
    }

    private static void memoryTypography() {
        Memory p = new Memory();
        p.edit().putInt(Prefs.KEY_TRIO_STYLE, Prefs.STYLE_RING)
                .putInt(Prefs.KEY_VALUE_SIZE, 32).putInt(Prefs.KEY_VALUE_WEIGHT, 400)
                .putInt("inactive." + Prefs.KEY_TRIO_STYLE, Prefs.STYLE_CAPSULE)
                .putInt("inactive." + Prefs.KEY_VALUE_SIZE, 40)
                .putInt("inactive." + Prefs.KEY_VALUE_WEIGHT, 800).commit();
        check(StyleProfiles.initialize(p, 3f), "0.4.10 typography upgrade");
        p.edit().putInt(Prefs.KEY_VALUE_SIZE, 24).putInt(Prefs.KEY_VALUE_WEIGHT, 100).commit();
        TrioSettings ring = TrioSettings.from(p, 3f);
        check(ring.memorySize == 32 && ring.memoryWeight == 400, "battery edits leave inherited RAM alone");
        StyleProfiles.select(p, 3f, Prefs.STYLE_CAPSULE);
        TrioSettings cap = TrioSettings.from(p, 3f);
        check(cap.memorySize == 40 && cap.memoryWeight == 800, "inactive RAM inherits its own style");
        p.edit().putInt(Prefs.KEY_MEMORY_SIZE, 19).putInt(Prefs.KEY_MEMORY_WEIGHT, 300).commit();
        StyleProfiles.initialize(p, 3f);
        TrioSettings changed = TrioSettings.from(p, 3f);
        check(changed.memorySize == 19 && changed.memoryWeight == 300 && changed.valueSize == 40
                && changed.valueWeight == 800, "RAM edit survives restart without touching battery");
        check(!cap.equals(changed) && changed.equals(changed.copy()), "typography change detection and copy");
        checkTransport(changed, cap, new Memory());
        check(cap.applyKeyFrom(changed, Prefs.KEY_MEMORY_SIZE) && cap.memoryWeight == 800 && !cap.equals(changed)
                && cap.applyKeyFrom(changed, Prefs.KEY_MEMORY_WEIGHT) && cap.equals(changed), "single-key updates");
        StyleProfiles.select(p, 3f, Prefs.STYLE_RING);
        check(ring.equals(TrioSettings.from(p, 3f)), "ring preserved on return");
        check(changed.equals(StyleProfiles.read(p, 3f, Prefs.STYLE_CAPSULE)), "capsule preview preserved");
    }

    private static void restoreProfiles() {
        Memory prefs = new Memory();
        prefs.edit().putInt(Prefs.KEY_TRIO_STYLE, Prefs.STYLE_RING)
                .putBoolean(Prefs.KEY_DEBUG_LOG, true)
                .putString(Prefs.KEY_FONT_PATH, "/local/ring.ttf")
                .putInt("inactive." + Prefs.KEY_TRIO_STYLE, Prefs.STYLE_CAPSULE)
                .putString("inactive." + Prefs.KEY_FONT_PATH, "/local/cap.ttf").commit();
        TrioSettings ring = TrioSettings.defaults(), cap = TrioSettings.defaults();
        ring.trioStyle = Prefs.STYLE_RING;
        cap.trioStyle = Prefs.STYLE_CAPSULE;
        ring.glyphScale = 110;
        ring.duoMode = ring.measuredSignal = true;
        ring.superChargingOnLight = 0xff1188ee;
        ring.boltSuperChargingOnLight = 0xff88ee11;
        ring = TrioZones.withPiece(ring, 0, TrioZones.Part.MEMORY);
        cap.glyphScale = 130;
        cap.dataRadioType = true;
        cap.fontPath = ring.fontPath = "/foreign.ttf";
        cap.ringZones[0] = new int[]{Prefs.PART_VALUE};
        int before = prefs.commits;
        check(StyleProfiles.restore(prefs, 3f, cap, ring) && prefs.commits == before + 1,
                "restore both profiles in one commit");
        TrioSettings active = TrioSettings.from(prefs, 3f);
        check(active.trioStyle == Prefs.STYLE_CAPSULE && active.glyphScale == 130
                && active.ringZones[0][0] == Prefs.PART_VALUE && active.debugLog
                && active.fontPath.equals("/local/cap.ttf"), "restore selected style and retain local settings");
        check(active.dataRadioType && !active.measuredSignal
                && active.superChargingOnLight == cap.superChargingOnLight
                && active.boltSuperChargingOnLight == cap.boltSuperChargingOnLight,
                "active capsule retains its independent sources");
        check(StyleProfiles.select(prefs, 3f, Prefs.STYLE_RING), "switch after restore");
        active = TrioSettings.from(prefs, 3f);
        check(active.glyphScale == 110 && active.fontPath.equals("/local/ring.ttf")
                && active.debugLog, "restore archived style");
        check(active.duoMode && active.measuredSignal && !active.dataRadioType
                && active.superChargingOnLight == ring.superChargingOnLight
                && active.boltSuperChargingOnLight == ring.boltSuperChargingOnLight
                && TrioAppearance.of(active).ringZones[0][0] == Prefs.PART_MEMORY,
                "Duo top and palette survive archiving and switching");
    }

    private static void previewFonts() throws Exception {
        var a = java.nio.file.Files.createTempFile("ring", ".ttf");
        var b = java.nio.file.Files.createTempFile("capsule", ".ttf");
        try {
            int before = android.graphics.Typeface.fileLoads;
            for (int i=0; i<5; i++) {
                TrioRenderer.setFont(a.toString());
                TrioRenderer.setFont(b.toString());
            }
            check(android.graphics.Typeface.fileLoads == before+2, "alternating previews reuse both faces");
        } finally {
            TrioRenderer.setFont("");
            java.nio.file.Files.delete(a);
            java.nio.file.Files.delete(b);
        }
    }

    private static void asynchronousFonts() {
        var deliveries = new java.util.ArrayList<java.util.function.Consumer<android.graphics.Typeface>>();
        TrioRenderer.installFontLoader((path, deliver) -> deliveries.add(deliver));
        TrioRenderer.setFont("first");
        TrioRenderer.setFont("first");
        for (int frame = 0; frame < 5; frame++) {
            TrioRenderer.setFont("first");
            TrioRenderer.setFont("second");
        }
        check(deliveries.size() == 2, "alternating profiles reuse both pending requests");
        int generation = TrioRenderer.fontGeneration();
        deliveries.get(0).accept(null);
        check(TrioRenderer.fontGeneration() == generation && !TrioRenderer.fontFailed(),
                "a stale failure cannot affect another selection");
        deliveries.get(1).accept(android.graphics.Typeface.DEFAULT);
        check(TrioRenderer.fontGeneration() == generation + 1, "a loaded face refreshes layout metrics");
        TrioRenderer.setFont("first");
        check(TrioRenderer.fontFailed() && deliveries.size() == 2, "failed font belongs only to its profile");
        TrioRenderer.setFont("second");
        check(!TrioRenderer.fontFailed() && deliveries.size() == 2, "successful face stays cached");
        TrioRenderer.setFont("third");
        TrioRenderer.setFont("");
        generation = TrioRenderer.fontGeneration();
        deliveries.get(2).accept(android.graphics.Typeface.DEFAULT_BOLD);
        check(TrioRenderer.fontGeneration() == generation && TrioRenderer.fontPath().isEmpty(),
                "reset wins against a delayed font read");
        TrioRenderer.setFont("missing");
        deliveries.get(3).accept(null);
        TrioRenderer.setFont("missing");
        check(TrioRenderer.fontFailed() && deliveries.size() == 4, "no repeated IPC on a missing file");
        TrioRenderer.setFont("");
        TrioRenderer.installFontLoader(null);
    }

    public static void main(String[] args) throws Exception {
        restoreProfiles();
        previewFonts();
        asynchronousFonts();
        largeTextTransport();
        memoryTypography();
        upgradeNewOptions(Prefs.STYLE_RING, Prefs.STYLE_CAPSULE);
        upgradeNewOptions(Prefs.STYLE_CAPSULE, Prefs.STYLE_RING);
        upgrade(Prefs.STYLE_RING, Prefs.STYLE_CAPSULE);
        upgrade(Prefs.STYLE_CAPSULE, Prefs.STYLE_RING);
        System.out.println("Style migration, edits, fonts, preview, restart and both transports passed");
    }
}

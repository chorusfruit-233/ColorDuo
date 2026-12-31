// SPDX-License-Identifier: GPL-3.0-only
package io.github.yixing233.hyperduo;

/** Settings isolation and progress-driven morph, independent of Android's frame clock. */
public final class ShadeTest {
    private static void check(boolean ok, String detail) {
        if (!ok) throw new AssertionError(detail);
    }

    public static void main(String[] args) {
        for (int style : new int[] {Prefs.STYLE_RING, Prefs.STYLE_CAPSULE}) {
            TrioSettings s = TrioSettings.defaults();
            s.trioStyle = style;
            s.perfPower = true;
            s.perfTemp = false;
            s.duoMode = style == Prefs.STYLE_RING;
            s.mobileTypeMode = Prefs.MOBILE_TYPE_OUT_RING;
            TrioAppearance base = TrioAppearance.of(s);
            check(base.controlCenter == base, "old settings reuse the main appearance");
            s.shadeDetails = true;
            TrioAppearance qs = TrioAppearance.of(s).controlCenter;
            check(qs.perfPower && !qs.perfTemp, "inherit initial status bar readings");
            s.shadeTop = Prefs.READING_CURRENT;
            s.shadeBottom = Prefs.READING_VOLTAGE;
            qs = TrioAppearance.of(s).controlCenter;
            check(!qs.nativeHeader && qs.ownsWifi() == base.ownsWifi() && qs.duoMode == base.duoMode,
                    "independent readings do not change the glyph");
            check(qs.usesReading(Prefs.READING_CURRENT) && qs.usesReading(Prefs.READING_VOLTAGE)
                    && !qs.perfPower && !qs.perfTemp, "electrical rows");
            s.shadeBottom = Prefs.READING_CURRENT;
            check(TrioAppearance.of(s).controlCenter.readoutBottom == Prefs.READING_NONE, "collapse duplicate rows");
            s.shadeTop = s.shadeBottom = Prefs.READING_NONE;
            check(!TrioAppearance.of(s).controlCenter.perfAnywhere(), "allow no readings");
            s.shadeNative = true;
            s.shadeDetails = false;
            for (int signal = 0; signal <= Prefs.SHADE_DATA; signal++) {
                for (int type = 0; type <= Prefs.SHADE_TYPE_OFF; type++) {
                    s.shadeSignal = signal;
                    s.shadeType = type;
                    TrioAppearance main = TrioAppearance.of(s);
                    qs = main.controlCenter;
                    check(main.duoMode == base.duoMode && !main.nativeHeader && main.ownsWifi() == base.ownsWifi()
                            && main.perfPower && !main.perfTemp, "status bar, keyguard and notification isolation");
                    check(qs.nativeHeader && !qs.ownsWifi() && !qs.duoMode && qs.stackedOut(), "native QS ownership");
                    check(qs.perfPower && !qs.perfTemp, "inherit after turning independent rows off");
                    check(qs.parallelSignal == (signal == Prefs.SHADE_PARALLEL)
                            && qs.dataSimOnly == (signal == Prefs.SHADE_DATA), "QS SIM choice");
                    check(qs.ownsType() == (type != Prefs.SHADE_TYPE_OFF), "QS type visibility");
                    if (type != Prefs.SHADE_TYPE_AUTO)
                        check(qs.combinedSignal() == (type == Prefs.SHADE_TYPE_ABOVE), "QS label placement");
                }
            }
        }
        for (float p : new float[]{Float.NaN, -1f, 0f, .92f, 1f, 1.2f})
            check(!ShadeGeometry.transitioning(p), "resting and missing progress use native drawing");
        ShadeGeometry.Frame f = new ShadeGeometry.Frame();
        float[] forward = new float[101];
        for (int i = 0; i <= 200; i++) {
            int step = Math.min(i, 200 - i);
            float p = step / 100f;
            f.set(p, 20, 20, 34, 34, 3, 64, 18, 32, 16);
            if (i <= 100) forward[step] = f.x;
            else check(f.x == forward[step], "reverse gesture retraces the path");
            check(f.x - f.width / 2 >= 0 && f.x + f.width / 2 <= 80 && f.y - f.height / 2 >= 0
                    && f.y + f.height / 2 <= 40 && f.radius * 2 <= f.height && f.stroke > 0, "bounded frame");
            float src = ShadeGeometry.sourceAlpha(p), dst = ShadeGeometry.nativeAlpha(p);
            check(src >= 0 && dst >= 0 && src + dst <= 1, "valid blend");
            float value = ShadeGeometry.valueAlpha(p);
            check(value == 0 || (src == 0 && dst == 0), "never stack two percentage labels or overlap the clock");
            if (step == 0) check(src == 1 && f.x == 20, "glyph endpoint");
            if (step == 100) check(dst == 1 && f.x == 64, "system endpoint");
            if (step == 40) check(ShadeGeometry.transitioning(p) && src == 0 && dst == 0 && value == 1, "contour midpoint");
        }
        System.out.println("Control center appearance, readings and reversible transition passed");
    }
}

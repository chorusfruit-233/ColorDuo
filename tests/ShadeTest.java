// SPDX-License-Identifier: GPL-3.0-only
package io.github.yixing233.hyperduo;

/** Settings isolation and progress-driven morph, independent of Android's frame clock. */
public final class ShadeTest {
    private static void check(boolean ok, String detail) {
        if (!ok) throw new AssertionError(detail);
    }

    private static final class Layer extends android.graphics.Canvas implements TrioRenderer.ShadeLayer {
        int numbers, marks, outlines;
        Layer() {
            super(android.graphics.Bitmap.createBitmap(240, 160, android.graphics.Bitmap.Config.ARGB_8888));
        }

        @Override public void value(String text, float x, float y, android.graphics.Paint paint) {
            check("61".equals(text) && paint.getTextSize() > 0, "use the actual level and fitted size");
            numbers++;
        }
        @Override public void bolt(float x, float y, float height, int color) {
            check(height > 0, "capture only visible bolts");
            marks++;
        }
        @Override public void gaps(float top, float bottom, float side) {
            check(top >= 0 && bottom >= 0 && side >= 0, "valid outline openings");
            outlines++;
        }
        @Override public void drawText(String text, float x, float y, android.graphics.Paint paint) {
            check(!"61".equals(text), "moving level must not be baked into the fading accessories");
            super.drawText(text, x, y, paint);
        }
    }

    private static void capture(int style) {
        TrioState state = new TrioState();
        state.level = 61;
        state.charging = true;
        TrioSettings s = TrioSettings.defaults();
        s.enabled = s.showValue = s.showBolt = true;
        s.trioStyle = style;
        s.ringZones = Prefs.decodeLayout(style == Prefs.STYLE_RING ? "|3||" : "|3||6");
        for (int mode : new int[] {Prefs.BOLT_OUTSIDE, Prefs.BOLT_INLINE, Prefs.BOLT_CONTOUR}) {
            s.boltMode = mode;
            Layer layer = new Layer();
            TrioRenderer.drawSizedState(layer, 240, 160, state, s, 1f, true, false);
            check(layer.numbers == 1 && layer.marks == 1 && layer.outlines == 1,
                    "one independent value, bolt and contour for style " + style + ", mode " + mode);
            layer.graphics().dispose();
        }
        state.charging = false;
        s.ringZones = Prefs.decodeLayout("|1||");
        Layer empty = new Layer();
        TrioRenderer.drawSizedState(empty, 240, 160, state, s, 1f, true, false);
        check(empty.numbers == 0 && empty.marks == 0, "do not add disabled readings");
        empty.graphics().dispose();
    }

    /**
     * Sampled with HyperDuo v1.8.0 (1e9ff9a) ShadeGeometry and the four ramps in
     * ShadeMorph. Each row is progress, contour, accessories, digits, reveal, outline alpha.
     * Keep the reference independent of the current implementation and offline in CI.
     */
    private static void upstreamFrames() {
        float[][] frames = {
            { 0.00f, 0.000000f, 1.000000f, 0.000000f, 0.000000f, 1.000000f },
            { 0.10f, 0.042191f, 0.810288f, 0.036868f, 0.000000f, 1.000000f },
            { 0.25f, 0.365767f, 0.133844f, 0.357547f, 0.000000f, 1.000000f },
            { 0.40f, 0.777973f, 0.000000f, 0.774238f, 0.000000f, 1.000000f },
            { 0.56f, 1.000000f, 0.000000f, 1.000000f, 0.016841f, 1.000000f },
            { 0.72f, 1.000000f, 0.000000f, 1.000000f, 0.480774f, 1.000000f },
            { 0.85f, 1.000000f, 0.000000f, 1.000000f, 0.914918f, 0.500000f },
            { 0.92f, 1.000000f, 0.000000f, 1.000000f, 1.000000f, 0.000000f },
            { 1.00f, 1.000000f, 0.000000f, 1.000000f, 1.000000f, 0.000000f },
        };
        for (float[] row : frames) {
            float p = row[0];
            float[] current = {ShadeGeometry.outlineProgress(p), ShadeGeometry.sourceAlpha(p),
                    ShadeGeometry.valueProgress(p), ShadeGeometry.nativeReveal(p), ShadeGeometry.outlineAlpha(p)};
            for (int i = 0; i < current.length; i++) {
                check(Math.abs(current[i] - row[i + 1]) < .000001f, "HyperDuo 1.8 frame " + p + " field " + i);
            }
        }
    }

    private static void timing() {
        check(ShadeGeometry.advance(0, 1, 0, 0) == 0, "first frame");
        check(ShadeGeometry.advance(0, 1, 20, 20) == 20f / 215f, "expand over 215 ms");
        check(ShadeGeometry.advance(1, 0, 30, 30) == 1f - 30f / 150f, "collapse over 150 ms");
        check(ShadeGeometry.advance(.1f, 1, 5000, 0) == .1f + 40f / 215f, "hold delta capped");
        check(ShadeGeometry.advance(.2f, 1, 16, 450) == 1, "stalled fling catches up");
        check(ShadeGeometry.atNative(1, 1) && !ShadeGeometry.atNative(1, 0), "closing binds at full");
        check(ShadeGeometry.transitioning(0), "active first frame starts at zero");
        for (int hz : new int[] {60, 90, 120, 144}) {
            for (int duration : new int[] {215, 150}) {
                float target = duration == 215 ? 1 : 0;
                float position = 1 - target;
                long last = 0;
                for (int i = 1; i <= hz && position != target; i++) {
                    long now = Math.round(1000.0 * i / hz);
                    position = ShadeGeometry.advance(position, target, now - last, now);
                    check(Math.abs(Math.abs(position - target) - Math.max(0f, 1f - (float) now / duration)) < .00001f,
                            "frame-rate independent progress at " + hz + " Hz");
                    last = now;
                }
                check(position == target && last >= duration && last <= duration + Math.ceil(1000.0 / hz),
                        "settles within one refresh");
            }
        }
    }

    /** Project a narrow phone strip into a wide dual-SIM QS row without clipping its digits. */
    private static void projectedReadings() {
        for (boolean rtl : new boolean[]{false, true}) {
            for (float ratio : new float[]{.8f, 1f, 1.5f, 2.4f}) {
                float battery = 80 * ratio;
                float phoneWidth = 68;
                float available = battery + phoneWidth;
                float statusX = rtl ? battery : -phoneWidth;
                float targetX = rtl ? 80 : 0;
                float bound = rtl ? 0 : -phoneWidth;
                float end = Math.min(1, available / 272);
                int left = rtl ? 0 : 192;
                for (int i = 0; i <= 100; i++) {
                    float p = i / 100f;
                    ShadeGeometry.Projection row = new ShadeGeometry.Projection();
                    row.set(p, rtl, battery, 90, ratio, left, left + 80, 84, 80, 1, available, 272);
                    row.strips(statusX, 3, 1, targetX, 0);
                    float origin = row.x + targetX * row.scale;
                    float t = ShadeGeometry.outlineProgress(p);
                    float x = origin + ShadeGeometry.mix(row.oldX, row.newX, t) * row.scale;
                    float w = ShadeGeometry.mix(row.oldScale * phoneWidth, row.newScale * 192, t) * row.scale;
                    check(x >= bound - .002f && x + w <= bound + available + .002f, "both digit edges remain visible");
                    if (i == 0) {
                        check(Math.abs(x - statusX) < .001f && Math.abs(w - phoneWidth) < .001f,
                                "readings start at status text scale independent of glyph zoom");
                    }
                    if (i >= 56) check(Math.abs(w - end * 192) < .001f, "handoff matches QS width");
                }
            }
        }
    }

    private static void projection() {
        projectedReadings();
        ShadeGeometry.Projection frame = new ShadeGeometry.Projection();
        for (boolean rtl : new boolean[]{false, true}) {
            // A 150% status glyph is replayed in an 80px row. The real meter
            // contains a 96px readings strip, which must stay outside the clip.
            int left = rtl ? 0 : 96, right = left + 88;
            float previousScale = Float.POSITIVE_INFINITY;
            for (int i = 0; i <= 100; i++) {
                frame.set(i / 100f, rtl, 119, 119, 1.5f, left, right, 80, 80, 1f);
                float center = frame.x + (rtl ? left + 40 : right - 40) * frame.scale;
                if (i == 0) check(Math.abs(center - 59.5f) < .001f && frame.scale == 1.5f,
                        "start centered at the source glyph scale");
                check(Math.abs(frame.y + 40 * frame.scale - 59.5f) < .001f,
                        "do not inherit the shorter row's vertical offset");
                check(frame.scale <= previousScale && frame.scale >= 1f, "continuous scale to native slot");
                previousScale = frame.scale;
                if (i >= 56) check(frame.scale == 1f && (rtl ? frame.x + left == 0 : frame.x + right == 119),
                        "align the same end edge before the system crossfade");
            }
            frame.set(1, rtl, 44, 40, .5f, left, right, 80, 44, .5f);
            check(frame.scale == .5f, "keep a larger native slot inside a small image");
        }
    }

    public static void main(String[] args) {
        upstreamFrames();
        timing();
        projection();
        for (int style : new int[] {Prefs.STYLE_RING, Prefs.STYLE_CAPSULE}) {
            capture(style);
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
        for (float p : new float[]{Float.NaN, -1f, .92f, 1f, 1.2f})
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
            float src = ShadeGeometry.sourceAlpha(p), dst = ShadeGeometry.nativeReveal(p);
            check(src >= 0 && dst >= 0 && src + dst <= 1, "valid blend");
            check(ShadeGeometry.outlineProgress(p) == ShadeGeometry.ramp(p, .035f, .56f), "outline timing");
            check(ShadeGeometry.valueProgress(p) == ShadeGeometry.ramp(p, .04f, .56f), "value timing");
            check(src == 1 - ShadeGeometry.ramp(p, .015f, .32f), "accessory timing");
            check(dst == ShadeGeometry.ramp(p, .53f, .92f), "native reveal timing");
            check(ShadeGeometry.outlineAlpha(p) == 1 - ShadeGeometry.ramp(p, .78f, .92f), "outline handoff");
            if (step == 0) check(src == 1 && f.x == 20, "glyph endpoint");
            if (step == 100) check(dst == 1 && f.x == 64, "system endpoint");
            if (step == 40) check(ShadeGeometry.transitioning(p) && src == 0 && dst == 0, "contour midpoint");
        }
        System.out.println("Control center appearance, readings and reversible transition passed");
    }
}

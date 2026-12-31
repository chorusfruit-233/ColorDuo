/* SPDX-License-Identifier: GPL-3.0-only */
package io.github.yixing233.hyperduo;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;

/** Exercise the actual outside drawing shared by ColorOS and the preview. */
public final class OutsideSignalTest {
    private static final int FG = 0xff234567;
    private static final String[] TYPES = {"5GA", "4G"};
    private static final int[] BOTH = {2, 4};

    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    private static final class Recording extends Canvas {
        final List<Integer> bars = new ArrayList<>();
        final List<Float> bottoms = new ArrayList<>();
        final StringBuilder text = new StringBuilder();
        int dots, litDots;

        Recording() { super(new BufferedImage(512, 256, BufferedImage.TYPE_INT_ARGB).createGraphics()); }

        @Override public void drawRoundRect(RectF rect, float rx, float ry, Paint p) {
            bars.add(p.getColor() == FG ? 1 : 0);
            bottoms.add(rect.bottom + (float) graphics().getTransform().getTranslateY());
            super.drawRoundRect(rect, rx, ry, p);
        }

        @Override public void drawCircle(float cx, float cy, float radius, Paint p) {
            dots++;
            if (p.getColor() == FG) litDots++;
            super.drawCircle(cx, cy, radius, p);
        }

        @Override public void drawText(String value, float x, float y, Paint p) {
            text.append(value);
            super.drawText(value, x, y, p);
        }
    }

    private static Recording render(TrioRenderer.OutsideSignal reading, TrioAppearance a,
                                    String labels, int... litBars) {
        Recording c = new Recording();
        int base = TrioRenderer.outSignalHeight(a.outSignalSize, 3f, a);
        int single = TrioRenderer.outSignalWidth(base, a);
        int w = reading.width(base, a), h = reading.height(base);
        check(w == (litBars.length == 2 ? Math.round(single * 2.2f) : single), "wrong column count");
        check((h > base) == !labels.isEmpty(), "label headroom");
        reading.draw(c, w, h, FG, a);
        check(c.text.toString().equals(labels), "expected " + labels + ", got " + c.text);
        check(c.bars.size() == litBars.length * 4, "unexpected bars");
        check(c.bottoms.stream().distinct().count() == 1, "uneven columns");
        for (int i = 0; i < c.bars.size(); i++) {
            check(c.bars.get(i) == (i % 4 < litBars[i / 4] ? 1 : 0), "wrong level at " + i);
        }
        if (a.parallelSignal) check(c.dots == 0, "dots under side-by-side bars");
        c.graphics().dispose();
        return c;
    }

    public static void main(String[] args) {
        TrioSettings s = TrioSettings.defaults();
        s.enabled = true;
        s.signalMode = Prefs.SIGNAL_PARALLEL;
        s.mobileTypeMode = Prefs.MOBILE_TYPE_OUT_RING;
        s.typeOnSignal = true;
        s.typeHideOnWifi = true;
        s.signalTrackAlpha = 70;
        TrioAppearance a = TrioAppearance.of(s);
        check(a.foldsMobile() && a.combinedSignal(), "parallel owns mobile and label");
        TrioRenderer.OutsideSignal reading = new TrioRenderer.OutsideSignal();
        check(reading.update(a, 4, BOTH, 1, "4G", TYPES, false), "first draw");
        render(reading, a, "5GA4G", 2, 4);
        check(!reading.update(a, 2, BOTH, 0, "5GA", TYPES, false), "data switch must not reorder");
        check(reading.update(a, 2, BOTH, 0, "5GA", new String[]{"5GA", ""}, false), "second label cleared");
        render(reading, a, "5GA", 2, 4);
        reading.update(a, 4, BOTH, 1, "4G", new String[]{"", "4G"}, false);
        render(reading, a, "4G", 2, 4);
        reading.update(a, 2, BOTH, 0, "5GA", TYPES, true);
        render(reading, a, "", 2, 4);
        reading.update(a, 4, new int[]{-1, 4}, 0, "", TYPES, false);
        render(reading, a, "4G", 4);
        reading.update(a, 2, new int[]{2, -1}, 0, "5GA", TYPES, false);
        render(reading, a, "5GA", 2);
        s.typeHideOnWifi = false;
        s.dataSimOnly = true;
        a = TrioAppearance.of(s);
        reading.update(a, 4, BOTH, 1, "4G", TYPES, true);
        render(reading, a, "4G", 4);
        s.dataSimOnly = false;
        s.typeOnSignal = false;
        a = TrioAppearance.of(s);
        reading.update(a, 4, BOTH, 1, "4G", TYPES, false);
        render(reading, a, "", 2, 4);
        s.signalMode = Prefs.SIGNAL_OUT_RING;
        s.stackedSignal = true;
        s.typeOnSignal = true;
        a = TrioAppearance.of(s);
        reading.update(a, 4, BOTH, 1, "4G", TYPES, false);
        Recording stacked = render(reading, a, "4G", 4);
        check(stacked.dots == 4 && stacked.litDots == 2, "secondary dots");
        s.stackedSignal = false;
        check(!TrioAppearance.of(s).combinedSignal(), "system icon keeps separate type");
        s.signalMode = Prefs.SIGNAL_PARALLEL;
        s.duoMode = true;
        check(!TrioAppearance.of(s).stackedOut(), "Duo keeps its own signal layout");
        check(TrioSettings.fromBundle(s.toBundle()).equals(s), "wire round trip");
        System.out.println("Outside signal layout and per-SIM labels passed");
    }
}

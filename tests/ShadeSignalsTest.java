/* SPDX-License-Identifier: GPL-3.0-only */
package io.github.yixing233.hyperduo;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Record actual source dots and compare the end of the morph with the real outside renderer. */
public final class ShadeSignalsTest {
    private static final int FG = 0xffe9e9e9;
    private static void check(boolean ok, String detail) { if (!ok) throw new AssertionError(detail); }

    private static final class Capture extends Canvas implements TrioRenderer.ShadeLayer {
        final ShadeSignals dots = new ShadeSignals();
        Capture() { super(new BufferedImage(360, 160, BufferedImage.TYPE_INT_ARGB).createGraphics()); }
        public void value(String text, float x, float y, Paint paint) {}
        public void bolt(float x, float y, float h, int color) {}
        public void gaps(float top, float bottom, float side) {}
        public boolean mark(int slot, int index, float x, float y, float r, float half, boolean lit) {
            AffineTransform tx = graphics().getTransform();
            return dots.start.mark(slot, index,
                    (float)(tx.getTranslateX() + x * tx.getScaleX()),
                    (float)(tx.getTranslateY() + y * tx.getScaleY()),
                    (float)(Math.abs(tx.getScaleX()) * r), (float)(tx.getScaleY() * half), lit);
        }

        final List<String> ink = new ArrayList<>();
        private void add(float x, float y, float r, float h, Paint p) {
            x += (float)graphics().getTransform().getTranslateX();
            y += (float)graphics().getTransform().getTranslateY();
            check(Float.isFinite(x + y + r + h) && h >= r - .001f && r >= 0f, "invalid geometry");
            ink.add(Math.round(x*100)+"/"+Math.round(y*100)+"/"+Math.round(r*100)+"/"+Math.round(h*100)+"/"+p.getColor());
        }
        public void drawCircle(float x, float y, float r, Paint p) { add(x, y, r, r, p); }
        public void drawRoundRect(RectF b, float rx, float ry, Paint p) {
            add((b.left+b.right)/2, (b.top+b.bottom)/2, rx, (b.bottom-b.top)/2, p);
        }
        List<String> collect() {
            Collections.sort(ink);
            List<String> result = new ArrayList<>(ink);
            ink.clear();
            return result;
        }
    }

    static void test(int style, int mode, int[] slots, int data, boolean labels, boolean paired) {
        TrioSettings cfg = TrioSettings.defaults();
        cfg.enabled = cfg.showMobile = cfg.showSim1 = cfg.showSim2 = true;
        cfg.shadeNative = true;
        cfg.dataSimOnly = cfg.duoMode = false;
        cfg.trioStyle = style;
        cfg.signalMode = Prefs.SIGNAL_IN_RING;
        cfg.shadeSignal = mode;
        cfg.shadeType = labels ? Prefs.SHADE_TYPE_ABOVE : Prefs.SHADE_TYPE_OFF;
        cfg.ringZones = Prefs.decodeLayout(paired ? "9|3||" : "7|3|8|");
        cfg.mobileDx = -3;
        cfg.mobileDy = 2;
        cfg.signalTrackAlpha = 78;
        TrioState s = new TrioState();
        s.slotLevels = slots;
        s.dataSlot = data;
        s.sims = (slots[0] >= 0 ? 1 : 0) + (slots[1] >= 0 ? 1 : 0);
        s.mobileLevel = slots[data];
        s.mobileService = DuoPolicy.Radio.AVAILABLE;
        s.wifiLevel = -1;
        s.wifiPresent = false;
        Capture c = new Capture();
        TrioRenderer.drawSizedState(c,360,160,s,cfg,1,true,false);
        c.collect();
        for (int j = 0; j < 8; j++) {
            if (slots[j/4] >= 0) {
                check(c.dots.start.radius[j]>0, "missing slot "+j+" in "+style+" paired="+paired);
                check(c.dots.start.lit[j] == (j%4 < slots[j/4]), "source must follow the physical SIM");
            }
        }
        TrioAppearance a = TrioAppearance.of(cfg).controlCenter;
        TrioRenderer.OutsideSignal target = new TrioRenderer.OutsideSignal();
        target.update(a, s.mobileLevel, slots, data, "5G", new String[]{"4G","5GA"}, false);
        int width=target.width(80, a), height=target.height(80);
        target.targets(c.dots.end, width, height, a);
        target.draw(c, width, height, FG, a);
        List<String> expected = c.collect();
        for (float p : new float[]{0,.11f,.3f,.43f,.64f,.84f,ShadeSignals.END}) {
            c.dots.draw(c,p,10,12,0,0,1,4,FG,a.signalTrackAlpha,true);
            List<String> frame = c.collect();
            check(!frame.isEmpty(),"no signal gap at "+p);
            if (p == ShadeSignals.END) check(expected.equals(frame), "terminal jump: "+expected+" vs "+frame);
        }
        c.graphics().dispose();
    }

    private static void enteringSlot() {
        Capture c = new Capture();
        c.dots.start.mark(1,0,48,32,3,3,true);
        c.dots.end.mark(1,0,40,20,2,3,true);
        c.dots.end.mark(0,0,12,20,2,3,true);
        for (float p : new float[]{0, .4f, ShadeGeometry.OUTLINE_END, .66f, .8f, .4f, 0}) {
            c.dots.draw(c,p,0,0,0,0,1,4,FG,100,true);
            check(c.collect().size() == (p <= ShadeGeometry.OUTLINE_END ? 1 : 2),
                    "a new slot clears the moving text while existing dots keep moving at " + p);
        }
        c.dots.draw(c,.4f,0,0,0,0,1,4,FG,100,false);
        check(c.collect().size() == 2, "no extra delay without a moving label");
        c.graphics().dispose();
    }

    public static void main(String[] args) {
        enteringSlot();
        for (int style : new int[]{Prefs.STYLE_RING, Prefs.STYLE_CAPSULE})
            for (int mode : new int[]{Prefs.SHADE_STACKED, Prefs.SHADE_PARALLEL, Prefs.SHADE_DATA})
                for (boolean label : new boolean[]{true,false})
                    for (boolean pair : new boolean[]{true,false}) {
                        test(style, mode, new int[]{2,4}, 1, label, pair);
                        test(style, mode, new int[]{-1,3}, 1, label, pair);
                        test(style, mode, new int[]{1,-1}, 0, label, pair);
                    }
        for (boolean rtl : new boolean[]{true,false}) {
            check(ShadeGeometry.stripShift(0,rtl,5,29) == (rtl?-34:34), "close signal gap");
            check(ShadeGeometry.stripShift(.56f,rtl,5,29) == 0f, "restore before the reveal finishes");
        }
        System.out.println("QS SIM identity, signal endpoints, reading movement and reversals passed");
    }
}

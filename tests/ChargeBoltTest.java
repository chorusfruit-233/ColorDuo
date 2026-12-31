/* SPDX-License-Identifier: GPL-3.0-only */
package io.github.yixing233.hyperduo;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.util.Arrays;

/** Exercise the actual drawing paths, including the unmodified legacy priority lists. */
public final class ChargeBoltTest {
    private static final int BOLT = 0xff1122cc;
    private static final int WIDTH = 780, HEIGHT = 360;
    private static int checks;

    private static void check(boolean valid, String message) {
        checks++;
        if (!valid) throw new AssertionError(message);
    }

    private static final class Ink extends Canvas {
        int marks, values;
        double left, right, top, bottom, valueRight;
        final int indicator;

        Ink(int indicator) {
            super(new BufferedImage(WIDTH, HEIGHT, BufferedImage.TYPE_INT_ARGB).createGraphics());
            this.indicator = indicator;
        }

        @Override public void drawPath(Path path, Paint paint) {
            if (paint.getColor() == indicator) {
                marks++;
                AffineTransform t = graphics().getTransform();
                left = t.getTranslateX() - 6 * t.getScaleX();
                right = t.getTranslateX() + 6 * t.getScaleX();
                top = t.getTranslateY() - 10 * t.getScaleY();
                bottom = t.getTranslateY() + 10 * t.getScaleY();
            }
            super.drawPath(path, paint);
        }

        @Override public void drawText(String text, float x, float y, Paint paint) {
            if (text.equals("100")) {
                values++;
                AffineTransform t = graphics().getTransform();
                float factor = paint.getTextAlign() == Paint.Align.CENTER ? .5f
                        : paint.getTextAlign() == Paint.Align.LEFT ? 1f : 0f;
                valueRight = t.getTranslateX() + (x + factor * paint.measureText(text)) * t.getScaleX();
            }
            super.drawText(text, x, y, paint);
        }
    }

    private static TrioSettings layout(int style, String zones) {
        TrioSettings s = TrioSettings.defaults();
        s.enabled = s.showBolt = s.showValue = s.showWifi = s.roleColors = true;
        s.chargingShowsValue = false;
        s.trioStyle = style;
        s.ringZones = Prefs.decodeLayout(zones);
        s.boltChargingOnLight = BOLT;
        s.boltQuickChargingOnLight = BOLT + 1;
        s.boltFlashChargingOnLight = BOLT + 2;
        s.boltSuperChargingOnLight = BOLT + 3;
        return s;
    }

    private static Ink render(TrioSettings s, boolean charging, ChargeSpeed speed) {
        TrioState state = new TrioState();
        state.useTint = true;
        state.tintColor = 0xff101010;
        state.level = 100;
        state.charging = charging;
        state.chargingSpeed = speed;
        state.mobileType = "5G";
        Ink c = new Ink(BOLT + speed.ordinal());
        TrioRenderer.drawState(c, WIDTH, HEIGHT, state, s);
        c.graphics().dispose();
        return c;
    }

    private static void positions(int style) {
        TrioSettings s = layout(style, style == Prefs.STYLE_RING ? "5|4,3|7|" : "|4,3||6");
        int saved = TrioZones.boltPosition(s);
        int[][] order = TrioSettings.copyZones(s.ringZones);
        check(render(s, true, ChargeSpeed.NORMAL).values == 0, "slot bolt still takes priority");
        for (int mode : new int[]{Prefs.BOLT_OUTSIDE, Prefs.BOLT_CONTOUR, Prefs.BOLT_INLINE}) {
            s.boltMode = mode;
            TrioAppearance a = TrioAppearance.of(s);
            check(a.drawsBolt() && a.hidesNativeBolt(), "integrated mode owns the bolt");
            TrioSizing.Metrics plain = TrioSizing.measure(a, 3f, 250, 600, false);
            TrioSizing.Metrics active = TrioSizing.measure(a, 3f, 250, 600, true);
            check((active.width > plain.width) == (mode == Prefs.BOLT_OUTSIDE)
                    && active.scale == plain.scale && active.height == plain.height, "only outside needs extra width");
            Ink idle = render(s, false, ChargeSpeed.NORMAL);
            check(idle.marks == 0 && idle.values == 1, "unplugged body unchanged");
            for (ChargeSpeed speed : ChargeSpeed.values()) {
                Ink ink = render(s, true, speed);
                check(ink.marks == 1 && ink.values == 1, "one " + speed + " bolt plus value " + style + "/" + mode);
                check(ink.left >= 0 && ink.right <= WIDTH + .01 && ink.top >= 0 && ink.bottom <= HEIGHT,
                        "bolt is within bounds");
                check(ink.left >= ink.valueRight - 1, "bolt does not cover 100 " + style + "/" + mode);
            }
        }
        TrioSettings restored = TrioZones.withBoltPosition(s, saved);
        check(restored.boltMode == Prefs.BOLT_FOLLOW && Arrays.deepEquals(restored.ringZones, order),
                "restoring the same placement keeps slot priorities");
        check(render(restored, true, ChargeSpeed.NORMAL).values == 0, "slot bolt takes priority again");

        s.ringZones = Prefs.decodeLayout("|1||");
        s.boltMode = Prefs.BOLT_INLINE;
        Ink fallback = render(s, true, ChargeSpeed.NORMAL);
        s.boltMode = Prefs.BOLT_CONTOUR;
        Ink contour = render(s, true, ChargeSpeed.NORMAL);
        check(fallback.marks == 1 && fallback.values == 0 && fallback.left == contour.left
                && fallback.top == contour.top, "no interior percentage uses the contour");
    }

    private static void edgeCases() {
        TrioState.sClockText = "09:41:36";
        for (String layout : new String[]{"|4,3||6", "|6||4,3", "|6||5|4,3"}) {
            TrioSettings s = layout(Prefs.STYLE_CAPSULE, layout);
            s.clockSeconds = true;
            s.capsuleColumns = layout.contains("||5|") ? 3 : 2;
            s.boltMode = Prefs.BOLT_INLINE;
            s.boltScale = Prefs.MAX_BOLT_SCALE;
            s.boltGap = Prefs.MAX_BOLT_GAP;
            Ink ink = render(s, true, ChargeSpeed.NORMAL);
            check(ink.marks == 1 && ink.values == 1 && ink.left > ink.valueRight, "inline fit " + layout);
        }
        TrioSettings s = layout(Prefs.STYLE_RING, "|3||");
        s.boltMode = Prefs.BOLT_OUTSIDE;
        s.boltScale = Prefs.MAX_BOLT_SCALE;
        s.splitMode = 1;
        s.splitLink = 0;
        s.splitRightY = 25;
        s.splitRightBend = 0;
        Ink ink = render(s, true, ChargeSpeed.NORMAL);
        check(ink.marks == 1 && ink.top >= 0 && ink.bottom <= HEIGHT && ink.left > ink.valueRight,
                "outside bolt clears short, shifted split side");
        s.boltMode = Prefs.BOLT_INLINE;
        s.valueSize = Prefs.MAX_VALUE_SIZE;
        s.boltGap = Prefs.MAX_BOLT_GAP;
        ink = render(s, true, ChargeSpeed.NORMAL);
        check(ink.marks == 1 && ink.values == 1 && ink.left > ink.valueRight, "max-size inline fit");
    }

    private static void mask(int style, int split, boolean straight) {
        TrioSettings s = layout(style, "|3||");
        s.boltMode = Prefs.BOLT_CONTOUR;
        s.splitMode = split;
        if (straight) {
            s.splitLink = 0;
            s.splitRightBend = 0;
        }
        TrioAppearance a = TrioAppearance.of(s);
        TrioGeometry.setCapsuleLength(a.capsuleLength);
        int x = Math.round(a.boltEdge());
        int y = Math.round(a.capsule ? (TrioGeometry.CAP_TOP + TrioGeometry.CAP_BOTTOM) / 2
                : split == 1 ? TrioGeometry.splitRing(a).sides[1].cy : TrioGeometry.B_CY);
        for (float cut : new float[]{0, 18}) {
            BufferedImage image = new BufferedImage(400, 180, BufferedImage.TYPE_INT_ARGB);
            Canvas canvas = new Canvas(image.createGraphics());
            TrioRenderer.drawChargeFlowMask(canvas, 100, a, 0, 0, 360, 90, cut);
            canvas.graphics().dispose();
            check((image.getRGB(x, y) != 0) == (cut == 0), "flow respects cut " + style + "/" + split);
        }
    }

    private static void motion() {
        TrioSettings s = layout(Prefs.STYLE_RING, "|3||");
        s.boltMode = Prefs.BOLT_CONTOUR;
        TrioAppearance a = TrioAppearance.of(s);
        TrioRenderer.ChargeMotion m = new TrioRenderer.ChargeMotion();
        int black = 0xff000000, white = 0xffffffff, grey = 0xff808080;
        m.update(a, false, ChargeSpeed.NORMAL, false, true, black, BOLT, 0);
        check(!m.running && m.amount == 0, "fresh host starts settled");
        m.update(a, true, ChargeSpeed.NORMAL, false, true, white, black, 10);
        m.update(a, true, ChargeSpeed.NORMAL, false, true, white, black, 110);
        check(m.running && m.amount == .5f && m.role == grey, "entry midpoint");
        m.update(a, true, ChargeSpeed.NORMAL, false, true, white, black, 210);
        check(!m.running && m.amount == 1, "entry complete");
        m.update(a, true, ChargeSpeed.SUPER, false, true, black, white, 250);
        m.update(a, true, ChargeSpeed.SUPER, false, true, black, white, 350);
        check(m.amount == 1 && m.bolt == grey && m.role == grey, "tier change keeps size and blends colors");
        m.update(a, false, null, false, true, white, BOLT, 400);
        m.update(a, false, null, false, true, white, BOLT, 475);
        check(m.running && m.amount == .5f && m.bolt == grey, "exit keeps previous bolt tint");
        m.update(a, false, null, false, true, white, BOLT, 550);
        check(!m.running && m.amount == 0, "exit complete");
        m.update(a, true, ChargeSpeed.QUICK, false, false, black, white, 560);
        check(!m.running && m.amount == 1 && m.bolt == white, "sleep snaps to current status");
        m.update(a, true, ChargeSpeed.NORMAL, true, true, grey, grey, 570);
        check(!m.running && m.bolt == grey && m.role == grey, "bypass immediately uses paused colors");
        s.boltAnimation = false;
        m.update(TrioAppearance.of(s), false, null, false, true, black, white, 580);
        check(!m.running && m.amount == 0, "disabled switch suppresses motion");
    }

    private static void policies() {
        for (int style : new int[]{Prefs.STYLE_RING, Prefs.STYLE_CAPSULE}) {
            TrioSettings s = layout(style, style == Prefs.STYLE_RING ? "5|4,3|7|" : "|4,3||6");
            int[][] slots = TrioSettings.copyZones(s.ringZones);
            s.inlineBolt = true;
            s.roleColors = false;
            s.superChargingOnLight = 0xff38ab93;
            for (int mode : new int[]{Prefs.BOLT_COLOR, Prefs.BOLT_NATIVE, Prefs.BOLT_HIDDEN}) {
                s.boltMode = mode;
                TrioSettings restored = TrioSettings.fromBundle(s.toBundle());
                TrioAppearance a = TrioAppearance.of(restored);
                check(restored.boltMode == mode && restored.inlineBolt && Arrays.deepEquals(restored.ringZones, slots),
                        "non-slot policies keep both priorities and the follow option");
                check(!a.drawsBolt() && a.hidesNativeBolt() == (mode != Prefs.BOLT_NATIVE),
                        "only native releases the system mark");
                check(TrioRenderer.roleColor(a, 80, true, false, false, 0xff111111, ChargeSpeed.SUPER)
                        == (mode == Prefs.BOLT_COLOR ? s.superChargingOnLight : 0xff111111),
                        "color only uses the chosen tier even if normal state colors are off");
                s.roleColors = true;
                Ink ink = render(s, true, ChargeSpeed.NORMAL);
                check(ink.marks == 0 && ink.values == 1, "no custom bolt and percentage keeps the slot");
                s.roleColors = false;
            }
        }
        TrioSettings s = layout(Prefs.STYLE_RING, "4|3|7|");
        s.inlineBolt = true;
        Ink visible = render(s, true, ChargeSpeed.NORMAL);
        check(visible.marks == 1 && visible.values == 1, "a placed mark wins over inline fallback");
        s.ringZones = Prefs.decodeLayout("5,4|3|7|");
        s.mobileTypeMode = Prefs.MOBILE_TYPE_IN_RING;
        Ink fallback = render(s, true, ChargeSpeed.NORMAL);
        check(fallback.marks == 1 && fallback.values == 1 && fallback.left > fallback.valueRight - 1,
                "inline fills in only when the slot was taken by a network label");
        s.inlineBolt = false;
        check(render(s, true, ChargeSpeed.NORMAL).marks == 0, "fallback is opt-in");
        s.inlineBolt = true;
        check(render(s, false, ChargeSpeed.NORMAL).marks == 0, "inline follows charging state");
        s.ringZones = Prefs.decodeLayout("|3|7|");
        TrioAppearance removed = TrioAppearance.of(s);
        check(!removed.inlineBoltAvailable() && !removed.hidesNativeBolt()
                && render(s, true, ChargeSpeed.NORMAL).marks == 0,
                "removing the bolt slot must release the native mark even after enabling inline");
        s.ringZones = Prefs.decodeLayout("5,4|3|7|");
        check(TrioAppearance.of(s).inlineBoltAvailable() && render(s, true, ChargeSpeed.NORMAL).marks == 1,
                "restoring the slot restores the inline preference");
    }

    public static void main(String[] args) {
        policies();
        positions(Prefs.STYLE_RING);
        positions(Prefs.STYLE_CAPSULE);
        edgeCases();
        mask(Prefs.STYLE_RING, 0, false);
        mask(Prefs.STYLE_RING, 1, false);
        mask(Prefs.STYLE_RING, 1, true);
        mask(Prefs.STYLE_CAPSULE, 0, false);
        motion();
        System.out.println("Charging bolt positions, fit, colors, flow mask and transitions: " + checks + " checks passed");
    }
}

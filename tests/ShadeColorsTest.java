/* SPDX-License-Identifier: GPL-3.0-only */
package io.github.yixing233.hyperduo;

/** Native QS battery fixtures for ColorOS 15–17, including binder-owned tint changes. */
public final class ShadeColorsTest {
    static class View {
        static final int VISIBLE = 0;
        int visibility, redraws;
        int getVisibility() { return visibility; }
        void invalidate() { redraws++; }
    }
    static class ImageView extends View {
        Drawable image = new Drawable();
        Drawable getDrawable() { return image; }
    }
    static class ProgressBar extends View {
        LayerDrawable progress = new LayerDrawable();
        Drawable getProgressDrawable() { return progress; }
    }
    static class ColorFilter {}
    static class PorterDuff { enum Mode { SRC_IN } }
    static class PorterDuffColorFilter extends ColorFilter {
        final int color;
        PorterDuffColorFilter(int color, PorterDuff.Mode mode) { this.color = color; }
    }
    static class Layer {
        ColorFilter filter;
        ColorFilter getColorFilter() { return filter; }
        void setColorFilter(ColorFilter value) { filter = value; }
        int color() { return ((PorterDuffColorFilter) filter).color; }
    }
    static class Paint extends Layer {}
    static class Drawable extends Layer {
        Drawable mutate() { return this; }
    }
    static class DrawableWrapper extends Drawable {
        Drawable inner = new Drawable();
        Drawable getDrawable() { return inner; }
    }
    static class LayerDrawable extends Drawable {
        DrawableWrapper progress = new DrawableWrapper();
        Drawable background = new Drawable();
        Drawable findDrawableByLayerId(int id) { return id == 0x0102000d ? progress : null; }
        int getNumberOfLayers() { return 2; }
        Drawable getDrawable(int index) { return index == 0 ? background : progress; }
    }
    static class Bar extends Drawable {
        LayerDrawable insideDrawable = new LayerDrawable();
        Paint chargePaint = new Paint();
    }
    static class Horizontal extends Bar {
        boolean isShowPercentIn = true;
        LayerDrawable progressDrawable = new LayerDrawable();
        Drawable chargingDrawable = new Drawable();
    }
    static class Circle extends Drawable {
        Paint mCircleFrontPaint = new Paint(), mCircleBackPaint = new Paint();
        Drawable chargingDrawable = new Drawable();
    }

    static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    public static void main(String[] args) {
        TrioSettings settings = TrioSettings.defaults();
        settings.shadeNative = settings.roleColors = true;
        settings.superChargingOnLight = 0xff8345fa;
        settings.superChargingOnDark = 0xff3928bb;
        settings.boltSuperChargingOnLight = 0xff3f2ac9;
        TrioAppearance a = TrioAppearance.of(settings).controlCenter;
        check(a.nativeHeader && !a.shadeSystemColors, "new switch defaults to keeping colors");
        TrioState state = new TrioState();
        state.charging = state.useTint = true;
        ImageView image = new ImageView(), external = new ImageView();
        ProgressBar legacy = new ProgressBar();
        ColorOsShadeColors colors = new ColorOsShadeColors();
        Horizontal bar = new Horizontal();
        image.image = bar;
        Drawable inside = bar.insideDrawable.progress.inner;
        ColorFilter original = new ColorFilter();
        inside.setColorFilter(original);
        for (int fg : new int[] {0xffffffff, 0xff000000}) {
            state.tintColor = fg;
            for (ChargeSpeed speed : ChargeSpeed.values()) {
                state.chargingSpeed = speed;
                colors.update(a, state, image, legacy, external);
                check(inside.color() == TrioRenderer.chargingColor(a, speed, fg), "same fill as status bar");
                check(external.image.color() == TrioRenderer.boltColor(a, speed, fg, false), "external bolt");
                check(bar.filter == null && bar.insideDrawable.background.filter == null
                        && legacy.progress.progress.inner.filter == null, "isolated progress fill");
                int redraws = image.redraws;
                colors.update(a, state, image, legacy, external);
                check(redraws == image.redraws, "unchanged tint has no invalidation loop");
            }
        }
        check(inside.color() == 0xff8345fa && external.image.color() == 0xff3f2ac9, "independent custom colors");

        bar.isShowPercentIn = false;
        colors.update(a, state, image, legacy, external);
        check(inside.filter == original && bar.chargePaint.filter == null, "release inherited bar layers");
        check(bar.progressDrawable.progress.inner.color() == 0xff8345fa
                && bar.chargingDrawable.color() == 0xff3f2ac9, "percentage outside");
        Circle circle = new Circle();
        image.image = circle;
        colors.update(a, state, image, legacy, external);
        check(bar.progressDrawable.progress.inner.filter == null && bar.chargingDrawable.filter == null,
                "replaced drawable released");
        check(circle.mCircleFrontPaint.color() == 0xff8345fa && circle.mCircleBackPaint.filter == null
                && circle.chargingDrawable.color() == 0xff3f2ac9, "circle keeps background");

        settings.shadeSystemColors = true;
        ColorFilter newer = new ColorFilter();
        external.image.setColorFilter(newer);
        colors.update(TrioAppearance.of(settings).controlCenter, state, image, legacy, external);
        check(circle.mCircleFrontPaint.filter == null && circle.chargingDrawable.filter == null
                && external.image.filter == newer, "switch restores system colors and respects newer writes");
        image.visibility = 8;
        Drawable oldFill = legacy.progress.progress.inner;
        colors.update(a, state, image, legacy, external);
        check(oldFill.color() == 0xff8345fa && legacy.progress.background.filter == null, "legacy progress");
        state.charging = false;
        colors.update(a, state, image, legacy, external);
        check(oldFill.filter == null && external.image.filter == newer, "unplug releases normal battery");
        state.powerSave = true;
        colors.update(a, state, image, legacy, external);
        check(oldFill.color() == a.lowOnLight && external.image.filter == newer, "saver leaves bolt alone");
        state.chargingPaused = true;
        colors.update(a, state, image, legacy, external);
        check(oldFill.color() == TrioRenderer.pausedColor(a, state.foreground()), "pause overrides saver");
        settings.roleColors = settings.shadeSystemColors = false;
        colors.update(TrioAppearance.of(settings).controlCenter, state, image, legacy, external);
        check(oldFill.filter == null && external.image.filter == newer, "global palette off");
        // Color-only is the user's sole charging cue, even with the other state colors off.
        settings.boltMode = Prefs.BOLT_COLOR;
        state.chargingPaused = state.powerSave = false;
        state.charging = true;
        for (int style : new int[] {Prefs.STYLE_RING, Prefs.STYLE_CAPSULE}) {
            settings.trioStyle = style;
            settings.shadeSystemColors = false;
            TrioAppearance colorOnly = TrioAppearance.of(settings);
            for (ChargeSpeed speed : ChargeSpeed.values()) {
                state.chargingSpeed = speed;
                colors.update(colorOnly.controlCenter, state, image, legacy, external);
                check(oldFill.filter != null && oldFill.color() == TrioRenderer.statusColor(colorOnly, state, state.foreground()),
                        "color-only charge tier must survive the native QS handoff");
                check(external.image.filter == newer, "color-only must leave the system bolt untouched");
            }
            settings.shadeSystemColors = true;
            colors.update(TrioAppearance.of(settings).controlCenter, state, image, legacy, external);
            check(oldFill.filter == null, "explicit system colors win over color-only");
            colors.update(colorOnly.controlCenter, state, image, legacy, external);
            state.charging = false;
            colors.update(colorOnly.controlCenter, state, image, legacy, external);
            check(oldFill.filter == null && external.image.filter == newer, "unplug restores system colors");
            state.charging = true;
        }
        System.out.println("Native QS color overrides and restoration passed");
    }
}

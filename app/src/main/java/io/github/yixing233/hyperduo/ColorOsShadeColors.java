/* SPDX-License-Identifier: GPL-3.0-only */
package io.github.yixing233.hyperduo;

import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.DrawableWrapper;
import android.graphics.drawable.LayerDrawable;
import android.view.View;
import android.widget.ImageView;
import android.widget.ProgressBar;

/** Reversible color overrides for the native ColorOS control center battery. */
final class ColorOsShadeColors {
    private final Tint fill = new Tint();
    private final Tint insideBolt = new Tint();
    private final Tint outsideBolt = new Tint();

    static boolean usePalette(TrioAppearance a, TrioState state) {
        // In color-only mode the fill itself is the charging indicator. Keep it even
        // when the rest of the state palette is off, unless the user chose system colors.
        boolean colorOnly = a.boltMode == Prefs.BOLT_COLOR && state.charging && !state.chargingPaused;
        return a.nativeHeader && !a.shadeSystemColors && (a.roleColors || colorOnly) && state.level >= 0
                && (state.charging || state.chargingPaused || state.powerSave || state.low
                || state.level <= a.lowThreshold || state.level < TrioGeometry.CRITICAL_LEVEL);
    }

    void update(TrioAppearance a, TrioState state, ImageView image, View progress, View charge) {
        if (!usePalette(a, state)) {
            clear();
            return;
        }
        int fg = state.foreground();
        int color = TrioRenderer.statusColor(a, state, fg);
        int bolt = TrioRenderer.boltColor(a, state.chargingSpeed, fg, state.chargingPaused);
        boolean tintBolt = a.roleColors && (state.chargingPaused ? a.pausedGrayAll : state.charging);

        // ColorOS 15–17 draw the text, frame and background separately. Keep those layers
        // intact. The bar's getProgressDrawable() creates a new drawable on level changes.
        Drawable style = image.getVisibility() == View.VISIBLE ? image.getDrawable() : null;
        Object front = field(style, "mCircleFrontPaint");
        Object mark = field(style, "chargingDrawable");
        if (front == null) {
            boolean percentOutside = Boolean.FALSE.equals(field(style, "isShowPercentIn"));
            front = field(style, percentOutside ? "progressDrawable" : "insideDrawable");
            if (!percentOutside) mark = field(style, "chargePaint");
        }
        if (style == null && progress instanceof ProgressBar && progress.getVisibility() == View.VISIBLE) {
            fill.apply(progress, ((ProgressBar) progress).getProgressDrawable(), color);
        } else {
            fill.apply(image, front, color);
        }
        insideBolt.apply(image, tintBolt ? mark : null, bolt);
        outsideBolt.apply(charge, tintBolt && charge instanceof ImageView
                ? ((ImageView) charge).getDrawable() : null, bolt);
    }

    void clear() {
        fill.clear();
        insideBolt.clear();
        outsideBolt.clear();
    }

    private static Object field(Drawable style, String name) {
        return style == null ? null : Refl.get(Refl.field(style.getClass(), name), style);
    }

    // An explicit filter sits above the binder's tint. Removing it reveals the latest
    // system tint, even if a theme or charging state change happened while overridden.
    private static final class Tint {
        private View owner;
        private Object target;
        private ColorFilter previous, installed;
        private int color;

        void apply(View view, Object layer, int next) {
            // LayerDrawable delegates filters to its children. Work on the actual progress
            // layer so we can read its previous filter and leave any background untouched.
            if (layer instanceof LayerDrawable) {
                LayerDrawable layers = (LayerDrawable) layer;
                layer = layers.findDrawableByLayerId(android.R.id.progress);
                if (layer == null && layers.getNumberOfLayers() == 1) layer = layers.getDrawable(0);
            }
            while (layer instanceof DrawableWrapper) layer = ((DrawableWrapper) layer).getDrawable();
            if (!(layer instanceof Paint || layer instanceof Drawable)) layer = null;
            if (layer != target || view != owner) {
                clear();
                if (layer == null) return;
                if (layer instanceof Drawable) ((Drawable) layer).mutate();
                target = layer;
                owner = view;
                previous = filter();
            } else {
                if (target == null) return;
                ColorFilter current = filter();
                if (current == installed && color == next) return;
                if (current != installed) previous = current;
            }
            color = next;
            set(new PorterDuffColorFilter(next, PorterDuff.Mode.SRC_IN));
            // Some OEM drawables accept a filter but expose null from getColorFilter().
            installed = filter();
        }

        void clear() {
            if (target == null) return;
            if (filter() == installed) set(previous);
            target = null;
            owner = null;
            installed = previous = null;
        }

        private ColorFilter filter() {
            return target instanceof Paint ? ((Paint) target).getColorFilter()
                    : ((Drawable) target).getColorFilter();
        }

        private void set(ColorFilter filter) {
            if (target instanceof Paint) ((Paint) target).setColorFilter(filter);
            else ((Drawable) target).setColorFilter(filter);
            owner.invalidate();
        }
    }
}

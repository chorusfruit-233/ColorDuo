/*
 * Copyright (C) 2026 yixing233 and HyperDuo contributors
 * ColorOS adaptation of HyperDuo's ShadeMorph.
 * SPDX-License-Identifier: GPL-3.0-only
 */
package io.github.yixing233.hyperduo;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PathMeasure;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RectF;
import android.view.View;
import android.view.ViewGroup;

/** One QS meter's draw transaction. No overlays or persistent changes to OEM child views. */
final class ColorOsShade {
    private final Paint fade = new Paint();
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path outline = new Path(), segment = new Path();
    private final PathMeasure measure = new PathMeasure();
    private final RectF corner = new RectF();
    private final ShadeGeometry.Frame frame = new ShadeGeometry.Frame();
    private int layer = -1, left, right, height;
    private float progress, density, targetX, targetY, targetW, targetH;
    private boolean rtl, failed;

    private final TrioState state;

    ColorOsShade(TrioState state) {
        this.state = state;
        fade.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_OUT));
        paint.setStrokeCap(Paint.Cap.ROUND);
    }

    boolean begin(Canvas c, ViewGroup meter, View readings, View icon, View content, float fraction) {
        if (failed || layer >= 0 || !ShadeGeometry.transitioning(fraction)) return false;
        // The horizontal style is a FrameLayout with a progress bar. Other styles use the image.
        View target = visible(content) ? content : icon;
        if (!visible(target) || target.getParent() != meter) return false;
        rtl = meter.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
        boolean inside = visible(readings) && readings.getParent() == meter;
        left = inside && !rtl ? readings.getRight() : 0;
        right = inside && rtl ? readings.getLeft() : meter.getWidth();
        height = meter.getHeight();
        if (right <= left || height <= 0 || target.getLeft() < left || target.getRight() > right) return false;
        targetX = (target.getLeft() + target.getRight()) * .5f;
        targetY = (target.getTop() + target.getBottom()) * .5f;
        targetW = target.getWidth();
        targetH = Math.min(target.getHeight(), targetW * .75f);
        density = meter.getResources().getDisplayMetrics().density;
        progress = fraction;
        // Isolate only this meter. The mask below leaves the readings and neighboring icons intact.
        layer = c.saveLayer(0, 0, meter.getWidth(), height, null);
        return true;
    }

    private static boolean visible(View v) {
        return v != null && v.getVisibility() == View.VISIBLE && v.getWidth() > 0 && v.getHeight() > 0;
    }

    void finish(Canvas c, TrioSettings settings, boolean drawn) {
        int saved = layer;
        if (saved < 0) return;
        layer = -1;
        try {
            if (!drawn || !settings.enabled || !settings.shadeNative || state.level < 0) return;
            TrioAppearance a = TrioAppearance.of(settings);
            boolean outside = a.boltMode == Prefs.BOLT_OUTSIDE && (state.charging || state.chargingPaused);
            TrioSizing.Metrics size = TrioSizing.measure(a, density, height, right - left, outside);
            if (size.width <= 0 || size.height <= 0 || size.scale <= 0f) return;
            float originX = rtl ? left : right - size.width;
            float originY = (height - size.height) * .5f;
            float source = ShadeGeometry.sourceAlpha(progress);
            float remaining = 1f - ShadeGeometry.nativeAlpha(progress);
            c.clipRect(left, 0, right, height);
            fade.setAlpha(Math.round(255 * remaining));
            c.drawRect(left, 0, right, height, fade);
            if (source > 0f) {
                int glyph = c.saveLayerAlpha(left, 0, right, height, Math.round(255 * source));
                try {
                    c.translate(originX, originY);
                    TrioRenderer.drawSizedState(c, size.width, size.height, state, settings, size.scale, false, false);
                } finally { c.restoreToCount(glyph); }
            }
            float alpha = (1f - source) * remaining;
            if (alpha <= 0f) return;
            TrioSizing.Bounds bounds = TrioSizing.bounds(a, outside);
            float scale = size.scale;
            float dx = originX + (size.width - bounds.width * scale) * .5f - bounds.x * scale;
            float dy = originY + (size.height - bounds.height * scale) * .5f - bounds.y * scale;
            float cx = a.ring ? TrioGeometry.B_CX : (TrioGeometry.CAP_LEFT + TrioGeometry.capRight()) * .5f;
            float cy = a.ring ? TrioGeometry.B_CY : (TrioGeometry.CAP_TOP + TrioGeometry.CAP_BOTTOM) * .5f;
            float w = a.ring ? 2f * TrioGeometry.B_R : TrioGeometry.capRight() - TrioGeometry.CAP_LEFT;
            float h = a.ring ? w : TrioGeometry.CAP_BOTTOM - TrioGeometry.CAP_TOP;
            float stroke = a.ringStroke * (a.ring ? 1f : TrioGeometry.CAP_STROKE_RATIO);
            frame.set(progress, dx + (cx + a.batteryDx) * scale, dy + (cy + a.batteryDy) * scale,
                    w * scale, h * scale, stroke * scale, targetX, targetY, targetW, targetH);
            drawContour(c, state, a, alpha);
        } catch (Throwable error) {
            failed = true;
            TrioHooks.log(TrioHooks.LOG_WARN, "ColorOS QS transition disabled for this meter: " + error);
        } finally {
            c.restoreToCount(saved);
        }
    }

    /** Keep progress on a clockwise perimeter starting at six o'clock throughout the handoff. */
    private void drawContour(Canvas c, TrioState state, TrioAppearance a, float alpha) {
        float x = frame.x, y = frame.y, r = frame.radius;
        float l = x - frame.width * .5f, t = y - frame.height * .5f;
        float right = l + frame.width, bottom = t + frame.height;
        outline.reset();
        outline.moveTo(x, bottom);
        arc(l, bottom - 2 * r, r, 90);
        arc(l, t, r, 180);
        arc(right - 2 * r, t, r, 270);
        arc(right - 2 * r, bottom - 2 * r, r, 0);
        outline.close();
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(frame.stroke);
        int fg = state.foreground();
        int role = state.chargingPaused ? TrioRenderer.pausedColor(a, fg)
                : TrioRenderer.roleColor(a, state.level, state.charging, state.powerSave,
                        state.low, fg, state.chargingSpeed);
        if (state.chargingPaused && a.pausedGrayAll) fg = role;
        paint.setColor(TrioRenderer.withAlpha(fg, Math.round(a.trackAlpha * alpha)));
        c.drawPath(outline, paint);
        if (state.level > 0) {
            measure.setPath(outline, false);
            segment.reset();
            measure.getSegment(0f, measure.getLength() * Math.min(state.level, 100) / 100f, segment, true);
            paint.setColor(TrioRenderer.withAlpha(role, Math.round((role >>> 24) * alpha)));
            c.drawPath(segment, paint);
        }
        float valueAlpha = ShadeGeometry.valueAlpha(progress);
        if (a.ownsValue() && valueAlpha > 0f) {
            paint.setStyle(Paint.Style.FILL);
            paint.setTextAlign(Paint.Align.CENTER);
            paint.setTypeface(TrioRenderer.typefaceFor(a.valueWeight));
            paint.setTextSize(Math.min(frame.height * .52f, frame.width * .35f));
            paint.setColor(TrioRenderer.withAlpha(fg, Math.round((fg >>> 24) * valueAlpha)));
            c.drawText(Integer.toString(state.level), x, y + paint.getTextSize() * .36f, paint);
        }
    }

    private void arc(float x, float y, float radius, float start) {
        corner.set(x, y, x + 2f * radius, y + 2f * radius);
        outline.arcTo(corner, start, 90f, false);
    }
}

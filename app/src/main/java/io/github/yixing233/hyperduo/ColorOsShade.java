/*
 * Copyright (C) 2026 yixing233 and HyperDuo contributors
 * ColorOS adaptation of HyperDuo's ShadeMorph.
 * SPDX-License-Identifier: GPL-3.0-only
 */
package io.github.yixing233.hyperduo;

import android.graphics.Bitmap;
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
    private final ShadeGeometry.Projection projection = new ShadeGeometry.Projection();
    private final RectF cell = new RectF(), stripCell = new RectF(), row = new RectF();
    private final ShadeSignals signals = new ShadeSignals();
    private ColorOsReadings strip;
    private int layer = -1, left, right, height, targetLeft, targetW;
    private float progress, density, targetX, targetY, targetH;
    private boolean rtl, failed, mirrorFailed, mirrorLogged;

    private final TrioState state;
    private Source source;

    /** A software canvas with a known local transform. Only the static accessories go into
     * the bitmap. Capture the actual fitted anchors, including slot offsets and inline bolts. */
    private static final class Source extends Canvas implements TrioRenderer.ShadeLayer {
        final Bitmap bitmap;
        final float[] matrix = new float[9];
        TrioRenderState snapshot;
        ShadeSignals.Marks marks;
        float valueX, baseline, size, aspect, boltX, boltY, boltHeight, topGap, bottomGap, sideGap;
        int boltColor;
        String digits;

        Source(Bitmap bitmap) {
            super(bitmap);
            this.bitmap = bitmap;
        }

        @SuppressWarnings("deprecation") // Only inspect this bitmap canvas, never a hardware canvas.
        private void transform() {
            getMatrix().getValues(matrix);
        }

        @Override public void value(String text, float x, float y, Paint paint) {
            transform();
            if (paint.getTextAlign() == Paint.Align.LEFT) x += paint.measureText(text) * .5f;
            if (paint.getTextAlign() == Paint.Align.RIGHT) x -= paint.measureText(text) * .5f;
            digits = text;
            valueX = matrix[2] + x * matrix[0];
            baseline = matrix[5] + y * matrix[4];
            size = paint.getTextSize() * matrix[4];
            aspect = matrix[4] == 0f ? 1f : Math.abs(matrix[0] / matrix[4]);
        }

        @Override public void bolt(float x, float y, float height, int color) {
            transform();
            boltX = matrix[2] + x * matrix[0];
            boltY = matrix[5] + y * matrix[4];
            boltHeight = height * matrix[4];
            boltColor = color;
        }

        @Override public void gaps(float top, float bottom, float side) {
            transform();
            topGap = top * matrix[0];
            bottomGap = bottom * matrix[0];
            sideGap = side * matrix[0];
        }

        @Override public boolean mark(int slot, int i, float x, float y, float radius, float half, boolean lit) {
            if (marks == null) return false;
            transform();
            return marks.mark(slot, i, matrix[2] + x * matrix[0], matrix[5] + y * matrix[4],
                    radius * Math.abs(matrix[0]), half * Math.abs(matrix[4]), lit);
        }

        void capture(TrioState state, TrioSettings settings, TrioAppearance a, TrioSizing.Metrics box,
                     ShadeSignals.Marks dots) {
            if (snapshot != null && marks == dots
                    && snapshot.matches(state, a, box.width, box.height, box.scale, false)) return;
            marks = dots;
            if (marks != null) marks.clear();
            digits = null;
            boltHeight = 0f;
            TrioRenderer.drawSizedState(this, box.width, box.height, state, settings, box.scale, true, false);
            snapshot = new TrioRenderState(state, a, box.width, box.height, box.scale, false);
        }
    }

    ColorOsShade(TrioState state) {
        this.state = state;
        fade.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_OUT));
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setFilterBitmap(true);
    }

    private boolean readSlot(ViewGroup meter, View readings, View icon, View content) {
        if (failed || layer >= 0) return false;
        // The horizontal style is a FrameLayout with a progress bar. Other styles use the image.
        View target = visible(content) ? content : icon;
        if (!visible(target) || target.getParent() != meter) return false;
        rtl = meter.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
        boolean inside = visible(readings) && readings.getParent() == meter;
        strip = inside && readings instanceof ColorOsReadings ? (ColorOsReadings) readings : null;
        left = inside && !rtl ? readings.getRight() : 0;
        right = inside && rtl ? readings.getLeft() : meter.getWidth();
        height = meter.getHeight();
        if (right <= left || height <= 0 || target.getLeft() < left || target.getRight() > right) return false;
        targetLeft = target.getLeft();
        targetX = (targetLeft + target.getRight()) * .5f;
        targetY = (target.getTop() + target.getBottom()) * .5f;
        targetW = target.getWidth();
        targetH = Math.min(target.getHeight(), targetW * .75f);
        density = meter.getResources().getDisplayMetrics().density;
        return true;
    }

    boolean begin(Canvas c, ViewGroup meter, View readings, View icon, View content, float fraction) {
        if (!ShadeGeometry.transitioning(fraction) || !readSlot(meter, readings, icon, content)) return false;
        progress = fraction;
        // Isolate only this meter. The mask below leaves the readings and neighboring icons intact.
        layer = c.saveLayer(0, 0, meter.getWidth(), height, null);
        return true;
    }

    private static boolean mapToMirror(RectF out, View view, View root, ViewGroup mirror) {
        if (!visible(view)) return false;
        out.set(0, 0, view.getWidth(), view.getHeight());
        for (View v = view; v != root; ) {
            if (!(v.getParent() instanceof View)) return false;
            View parent = (View) v.getParent();
            if (!v.getMatrix().isIdentity()) v.getMatrix().mapRect(out);
            out.offset(v.getLeft() - parent.getScrollX(), v.getTop() - parent.getScrollY());
            v = parent;
        }
        if (mirror.getLayoutDirection() != View.LAYOUT_DIRECTION_RTL)
            out.offset(mirror.getWidth() - root.getWidth(), 0);
        return !out.isEmpty();
    }

    /**
     * Replay the QS battery and its adjacent readings in the phone row. The frame draws
     * the rest of its original source afterwards, with this cell excluded until the
     * matching after hook. Do not alter a view or invalidate the phone's display list.
     */
    int project(Canvas c, ViewGroup mirror, View root, View image, View phoneStrip, float statusScale,
                ViewGroup meter, View readings, View icon, View content, float position) {
        if (mirrorFailed || !visible(image) || root.getWidth() <= 0 || !(statusScale > 0f)
                || !readSlot(meter, readings, icon, content)) return -1;
        // SystemIconFakeFrame draws root in local coordinates, end-aligned. Window
        // coordinates include the pager translation and belong to a different window.
        if (!mapToMirror(cell, image, root, mirror)) return -1;
        row.set(cell);
        // Only cover the source strip if it really belongs to this replayed row.
        ColorOsReadings original = null;
        if (phoneStrip instanceof ColorOsReadings && mapToMirror(stripCell, phoneStrip, root, mirror)
                && stripCell.bottom > cell.top && stripCell.top < cell.bottom) {
            original = (ColorOsReadings) phoneStrip;
            row.union(stripCell);
        }
        TrioSettings settings = TrioConfig.get();
        if (!settings.enabled || !settings.shadeNative || state.level < 0) return -1;
        TrioAppearance a = TrioAppearance.of(settings);
        boolean outside = a.boltMode == Prefs.BOLT_OUTSIDE && (state.charging || state.chargingPaused);
        TrioSizing.Metrics size = TrioSizing.measure(a, density, height, right - left, outside);
        if (!(size.scale > 0f)) return -1;
        projection.set(position, rtl, cell.width(), cell.height(), statusScale, left, right,
                height, size.width, size.scale, row.width(), meter.getWidth());
        int save = c.save();
        try {
            if (!c.clipRect(row)) return -1;
            if (strip != null) {
                projection.strips(stripCell.left - cell.left, stripCell.top - cell.top,
                        original == null ? 1f : stripCell.width() / original.getWidth(),
                        strip.getLeft(), strip.getTop());
            } else if (original != null && position < .4f) {
                int old = c.saveLayerAlpha(stripCell, Math.round(255 * (1f - ShadeGeometry.ramp(position, .05f, .4f))));
                c.translate(stripCell.left, stripCell.top);
                c.scale(stripCell.width() / original.getWidth(), stripCell.height() / original.getHeight());
                original.draw(c);
                c.restoreToCount(old);
            }
            c.translate(cell.left + projection.x, cell.top + projection.y);
            c.scale(projection.scale, projection.scale);
            // The early frames need no native children. During reveal, keep the
            // layer set so dispatchDraw cannot recursively apply the morph twice.
            progress = position;
            boolean reveal = ShadeGeometry.nativeReveal(position) > 0f;
            if (reveal) {
                layer = c.saveLayer(0, 0, meter.getWidth(), height, null);
                meter.draw(c);
            }
            if (ShadeGeometry.transitioning(position))
                drawTransition(c, settings, a, size, outside, reveal, projection, original);
        } catch (Throwable error) {
            mirrorFailed = true;
            TrioHooks.log(TrioHooks.LOG_WARN, "ColorOS QS mirror unavailable: " + error);
            return -1;
        } finally {
            layer = -1;
            c.restoreToCount(save);
        }
        if (!mirrorLogged && TrioConfig.debugLog()) {
            mirrorLogged = true;
            TrioHooks.log(TrioHooks.LOG_INFO, "ColorOS QS mirror: progress=" + position
                    + " source=" + cell + " slot=" + (right - left) + "x" + height);
        }
        int clip = c.save();
        c.clipOutRect(row);
        return clip;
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
            drawTransition(c, settings, a, size, outside, true, null, null);
        } catch (Throwable error) {
            failed = true;
            TrioHooks.log(TrioHooks.LOG_WARN, "ColorOS QS transition disabled for this meter: " + error);
        } finally {
            c.restoreToCount(saved);
        }
    }

    /** A detached settings sample supplies the target icon and two measured strips.
     * All geometry, masks, text and SIM interpolation below are shared with SystemUI. */
    void preview(Canvas canvas, TrioSettings settings, TrioSizing.Metrics size, int width, int rowHeight,
                 int iconWidth, int iconHeight, float position, ColorOsReadings closed, ColorOsReadings open) {
        TrioAppearance a = TrioAppearance.of(settings);
        progress = position;
        height = rowHeight;
        right = width;
        left = width - Math.max(size.width, iconWidth);
        targetLeft = width - iconWidth;
        targetX = width - iconWidth * .5f;
        targetY = height * .5f;
        targetW = iconWidth;
        targetH = iconHeight;
        strip = open;
        projection.scale = projection.endScale = 1f;
        projection.endX = projection.endY = 0f;
        projection.strips(closed.getLeft() - open.getLeft(), 0, 1f, 0, 0);
        if (settings.shadeNative) {
            boolean outside = a.boltMode == Prefs.BOLT_OUTSIDE && (state.charging || state.chargingPaused);
            drawTransition(canvas, settings, a, size, outside, true, projection, closed);
        } else {
            int save = canvas.save();
            canvas.translate(width - size.width, (height - size.height) * .5f);
            TrioRenderer.drawSizedState(canvas, size.width, size.height, state, settings, size.scale, false, false);
            canvas.restoreToCount(save);
            save = canvas.save();
            canvas.translate(open.getLeft(), 0);
            open.drawTransition(canvas, position, 0f, null, 0f, 0f, 0f, false, projection, closed);
            canvas.restoreToCount(save);
        }
    }

    private void drawTransition(Canvas c, TrioSettings settings, TrioAppearance a,
                                TrioSizing.Metrics size, boolean outside, boolean hasNative,
                                ShadeGeometry.Projection replay, ColorOsReadings original) {
        float originX = rtl ? left : right - size.width;
        float originY = (height - size.height) * .5f;
        if (source == null || source.bitmap.getWidth() != size.width || source.bitmap.getHeight() != size.height)
            source = new Source(Bitmap.createBitmap(size.width, size.height, Bitmap.Config.ARGB_8888));
        boolean moveDots = strip != null && strip.hasSignal() && !a.signalOutOfRing;
        source.capture(state, settings, a, size, moveDots ? signals.start : null);
        int slot = c.save();
        try {
            c.clipRect(left, 0, right, height);
            if (!hasNative || revealNative(c)) drawBattery(c, a, size, outside, originX, originY);
        } finally {
            c.restoreToCount(slot);
        }
        if (strip != null) {
            // The assembled layer can contain a cached copy of all the original children.
            // Erase only our own strip and repaint it outside the native battery clip.
            if (hasNative && !strip.isPreview()) {
                fade.setAlpha(255);
                c.drawRect(strip.getLeft(), strip.getTop(), strip.getRight(), strip.getBottom(), fade);
            }
            int save = c.save();
            try {
                c.translate(strip.getLeft(), strip.getTop());
                float slack = (right - left - size.width) * .5f;
                strip.drawTransition(c, progress, slack, moveDots ? signals : null,
                        originX - strip.getLeft(), originY - strip.getTop(), frame.stroke, rtl, replay, original);
            } finally {
                c.restoreToCount(save);
            }
        }
    }

    private void drawBattery(Canvas c, TrioAppearance a, TrioSizing.Metrics size,
                             boolean outside, float originX, float originY) {
        float accessory = ShadeGeometry.sourceAlpha(progress);
        if (accessory > 0f) {
            paint.setAlpha(Math.round(255 * accessory));
            c.drawBitmap(source.bitmap, originX, originY, paint);
        }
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
        drawContour(c, state, a, ShadeGeometry.outlineAlpha(progress));
        drawReadings(c, a, originX, originY);
    }

    /** As in ShadeMorph, only one battery owns each pixel along the advancing edge.
     * Work on the saved meter layer so no clip or alpha persists on a SystemUI view. */
    private boolean revealNative(Canvas c) {
        c.clipRect(left, 0, right, height);
        int cut = Math.round(targetW * ShadeGeometry.nativeReveal(progress));
        if (cut > 0) {
            // ColorOS may put a charging mark or a separate percentage beside the icon.
            int targetRight = targetLeft + targetW;
            fade.setAlpha(Math.round(255 * (1f - ShadeGeometry.ramp(progress, .72f, .90f))));
            if (left < targetLeft) c.drawRect(left, 0, targetLeft, height, fade);
            if (targetRight < right) c.drawRect(targetRight, 0, right, height, fade);
            if (cut >= targetW) return false;
            c.clipRect(rtl ? targetLeft : targetLeft + cut, 0,
                    rtl ? targetRight - cut : targetRight, height);
        }
        fade.setAlpha(255);
        c.drawRect(left, 0, right, height, fade);
        return true;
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
        int role = TrioRenderer.statusColor(a, state, fg);
        if (state.chargingPaused && a.pausedGrayAll) fg = role;
        measure.setPath(outline, false);
        float gap = 1f - ShadeGeometry.ramp(progress, .06f, .55f);
        paint.setColor(TrioRenderer.withAlpha(fg, Math.round(a.trackAlpha * alpha)));
        trace(c, gap, 1f);
        if (state.level > 0) {
            paint.setColor(TrioRenderer.withAlpha(role, Math.round((role >>> 24) * alpha)));
            trace(c, gap, Math.min(state.level, 100) / 100f);
        }
    }

    /** Close each opening as its contents leave, preserving the fraction of the visible path. */
    private void trace(Canvas c, float gap, float fraction) {
        float half = measure.getLength() * .5f;
        float top = source.topGap * gap, bottom = source.bottomGap * gap;
        float side = Math.max(0f, half - top - bottom);
        float distance = 2f * side * fraction;
        segment.reset();
        measure.getSegment(bottom, bottom + Math.min(side, distance), segment, true);
        if (distance > side) {
            float start = half + top, end = start + distance - side;
            float right = 1.5f * half, cut = source.sideGap * gap;
            if (cut <= 0f) measure.getSegment(start, end, segment, top > 0f);
            else {
                measure.getSegment(start, Math.min(end, right - cut), segment, top > 0f);
                if (end > right + cut) measure.getSegment(right + cut, end, segment, true);
            }
        }
        c.drawPath(segment, paint);
    }

    private void drawReadings(Canvas c, TrioAppearance a, float originX, float originY) {
        if (source.digits != null) {
            float move = ShadeGeometry.valueProgress(progress);
            float size = ShadeGeometry.mix(source.size, targetH * .49f, move);
            paint.setStyle(Paint.Style.FILL);
            paint.setTextAlign(Paint.Align.CENTER);
            paint.setTypeface(TrioRenderer.typefaceFor(a.valueWeight));
            paint.setFakeBoldText(TrioRenderer.fakeBoldFor(a.valueWeight));
            paint.setLetterSpacing(TrioGeometry.VALUE_LETTER_SPACING);
            paint.setTextSize(size);
            paint.setTextScaleX(ShadeGeometry.mix(source.aspect, 1f, move));
            int fg = state.foreground();
            paint.setColor(state.chargingPaused && a.pausedGrayAll ? TrioRenderer.pausedColor(a, fg) : fg);
            c.drawText(source.digits, ShadeGeometry.mix(originX + source.valueX, targetX, move),
                    ShadeGeometry.mix(originY + source.baseline, targetY + size * .36f, move), paint);
        }
        if (source.boltHeight > 0f && progress < .9f) {
            float move = ShadeGeometry.ramp(progress, .06f, .8f);
            float opacity = 1f - ShadeGeometry.ramp(progress, .72f, .90f);
            // The glyph layout is independent of the panel direction. Keep an
            // inline bolt on its original side instead of crossing the digits.
            boolean onLeft = source.digits != null ? source.boltX < source.valueX : rtl;
            float endX = targetLeft + targetW * (onLeft ? .14f : .86f);
            TrioRenderer.drawChargeMark(c, ShadeGeometry.mix(originX + source.boltX, endX, move),
                    ShadeGeometry.mix(originY + source.boltY, targetY, move),
                    ShadeGeometry.mix(source.boltHeight, targetH * .56f, move),
                    TrioRenderer.withAlpha(source.boltColor, Math.round((source.boltColor >>> 24) * opacity)));
        }
    }

    private void arc(float x, float y, float radius, float start) {
        corner.set(x, y, x + 2f * radius, y + 2f * radius);
        outline.arcTo(corner, start, 90f, false);
    }
}

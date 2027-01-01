/*
 * Copyright (C) 2026 yixing233 and HyperDuo contributors
 * Adapted from ShadeMorph for physical SIM slots and ColorOS replay frames.
 * SPDX-License-Identifier: GPL-3.0-only
 */
package io.github.yixing233.hyperduo;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;

/** Interpolate the marks actually drawn at both ends of a gesture, in meter coordinates. */
final class ShadeSignals {
    static final float END = .86f;
    private static final int COUNT = 2 * TrioGeometry.STACK_COLUMNS;

    static final class Marks implements TrioRenderer.SignalSink {
        final float[] x = new float[COUNT], y = new float[COUNT];
        final float[] radius = new float[COUNT], half = new float[COUNT];
        final boolean[] lit = new boolean[COUNT];

        void clear() { java.util.Arrays.fill(radius, 0f); }

        @Override public boolean mark(int slot, int i, float cx, float cy, float r, float height, boolean on) {
            int j = slot * TrioGeometry.STACK_COLUMNS + i;
            // A duplicate configured in another zone still belongs to the fading accessories.
            if (j < 0 || j >= COUNT || radius[j] > 0f) return false;
            x[j] = cx;
            y[j] = cy;
            radius[j] = r;
            half[j] = height;
            lit[j] = on;
            return true;
        }
    }

    final Marks start = new Marks(), end = new Marks();
    private final RectF box = new RectF();
    private final Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG);

    /** A side-by-side layout can reorder SIMs. Follow the same SIM all the way to its new column. */
    void draw(Canvas c, float p, float x, float y, float toX, float toY, float zoom,
              float stroke, int fg, int trackAlpha, boolean movingText) {
        float slide = ShadeGeometry.ramp(p, .01f, .64f);
        float rise = ShadeGeometry.ramp(p, .30f, END);
        // A slot with no starting marks fades in at a fixed destination.
        // Let the adjacent readings vacate it first, in either drag direction.
        float entering = movingText ? ShadeGeometry.ramp(p, ShadeGeometry.OUTLINE_END, .76f)
                : ShadeGeometry.ramp(p, .12f, .42f);
        int inactive = TrioRenderer.withAlpha(fg, trackAlpha);
        for (int j = 0; j < COUNT; j++) {
            boolean from = start.radius[j] > 0f, to = end.radius[j] > 0f;
            if (!from && !to) continue;
            float alpha = !to ? 1f - slide : from ? 1f : entering;
            if (alpha <= 0f) continue;
            boolean lit = from && (!to || slide < .5f) ? start.lit[j] : end.lit[j];
            int color = lit ? fg : inactive;
            ink.setColor(TrioRenderer.withAlpha(color, Math.round((color >>> 24) * alpha)));
            float cx = x + start.x[j], cy = y + start.y[j];
            float r = start.radius[j], half = start.half[j];
            if (to) {
                float tx = toX + end.x[j] * zoom, ty = toY + end.y[j] * zoom;
                float targetR = end.radius[j] * zoom;
                float sign = end.half[j] > end.radius[j] ? -1f : 1f;
                if (from) {
                    r = ShadeGeometry.mix(r, targetR, rise);
                    cx = ShadeGeometry.mix(cx, tx, slide);
                    cy = ShadeGeometry.mix(cy, ty, rise)
                            + sign * (r + stroke * .65f) * 4f * slide * (1f - slide);
                } else {
                    // A SIM that was absent from the glyph appears at its own destination.
                    cx = tx;
                    cy = ty;
                    half = r = targetR * slide;
                }
                half = ShadeGeometry.mix(half, end.half[j] * zoom, rise);
            }
            half = Math.max(r, half);
            box.set(cx - r, cy - half, cx + r, cy + half);
            c.drawRoundRect(box, r, r, ink);
        }
    }
}

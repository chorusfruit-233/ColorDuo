/*
 * Copyright (C) 2026 yixing233 and HyperDuo contributors
 * Adapted for ColorOS by ColorDuo contributors.
 * SPDX-License-Identifier: GPL-3.0-only
 */
package io.github.yixing233.hyperduo;

/** HyperDuo 1.8 gesture timing and the corresponding ColorOS meter geometry. */
final class ShadeGeometry {
    private ShadeGeometry() {}

    static float advance(float position, float target, long elapsedMs, long runningMs) {
        // Ignore time spent holding a stationary finger. Bound each jump even
        // on a cold first draw, but don't leave a stalled fling half painted.
        if (runningMs >= 450L) return target;
        long dt = Math.min(40L, elapsedMs);
        float limit = Math.max(0L, dt) / (target > position ? 215f : 150f);
        float delta = target - position;
        return Math.abs(delta) <= limit ? target : position + Math.copySign(limit, delta);
    }

    static boolean atNative(float position, float target) {
        // The first closing callback often arrives in the same millisecond as bind().
        return position == 1f && target == 1f;
    }

    static boolean transitioning(float position) {
        // A bound opening can spend its first frame at zero. Idle meters use NaN.
        return position >= 0f && position < .92f;
    }

    static float mix(float from, float to, float t) {
        return from + (to - from) * t;
    }

    static float ramp(float x, float begin, float end) {
        float t = Math.max(0f, Math.min(1f, (x - begin) / (end - begin)));
        return t * t * (3f - 2f * t);
    }

    static final float OUTLINE_END = .56f;

    static float outlineProgress(float position) {
        return ramp(position, .035f, OUTLINE_END);
    }

    /** Close the temporary signal gap, then give it back as dots leave the glyph. */
    static float stripShift(float p, boolean rtl, float slack, float signalRoom) {
        float space = Math.max(0, slack) + Math.max(0, signalRoom);
        return (rtl ? -space : space) * (1f - outlineProgress(p));
    }

    static float sourceAlpha(float position) {
        return 1f - ramp(position, .015f, .32f);
    }

    static float valueProgress(float position) {
        return ramp(position, .04f, .56f);
    }

    static float nativeReveal(float position) {
        return ramp(position, .53f, .92f);
    }

    static float outlineAlpha(float position) {
        return 1f - ramp(position, .78f, .92f);
    }

    /** Fit the same header drawing into the cell replayed by SystemIconFakeFrame.
     * At rest the glyph has its status-bar size. By the handoff, align the OEM slot to the end. */
    static final class Projection {
        float x, y, scale, endX, endY, endScale;
        float oldX, oldY, oldScale, newX, newY, newScale;

        void set(float p, boolean rtl, float width, float height, float statusScale,
                 int left, int right, int rowHeight, int glyphWidth, float glyphScale) {
            set(p, rtl, width, height, statusScale, left, right, rowHeight, glyphWidth,
                    glyphScale, width, right - left);
        }

        void set(float p, boolean rtl, float width, float height, float statusScale,
                 int left, int right, int rowHeight, int glyphWidth, float glyphScale,
                 float available, int meterWidth) {
            float t = outlineProgress(p);
            float from = statusScale / glyphScale;
            float to = Math.min(1f, Math.min(available / meterWidth, height / rowHeight));
            float center = rtl ? left + glyphWidth * .5f : right - glyphWidth * .5f;
            float startX = width * .5f - center * from;
            endX = rtl ? -left * to : width - right * to;
            endY = (height - rowHeight * to) * .5f;
            endScale = to;
            scale = mix(from, to, t);
            x = mix(startX, endX, t);
            y = (height - rowHeight * scale) * .5f;
        }

        /** Express both measured reading strips in the current, moving battery canvas. */
        void strips(float statusX, float statusY, float statusScale, float targetX, float targetY) {
            oldScale = statusScale / scale;
            oldX = (statusX - x) / scale - targetX;
            oldY = (statusY - y) / scale - targetY;
            newScale = endScale / scale;
            newX = (endX - x) / scale + targetX * (newScale - 1f);
            newY = (endY - y) / scale + targetY * (newScale - 1f);
        }
    }

    /** Fit between the readings strip and the outside edge without changing row measurements. */
    static final class Frame {
        float x, y, width, height, radius, stroke;
        void set(float p, float startX, float startY, float startW, float startH, float sourceStroke,
                 float targetX, float targetY, float targetW, float targetH) {
            float t = outlineProgress(p);
            x = mix(startX, targetX, t);
            y = mix(startY, targetY, t);
            width = mix(startW, targetW * .90f, t);
            height = mix(startH, targetH * .86f, t);
            radius = Math.min(width, height) * mix(.5f, .28f, t);
            stroke = Math.min(Math.min(width, height) * .25f, mix(sourceStroke, targetH * .085f, t));
        }
    }
}

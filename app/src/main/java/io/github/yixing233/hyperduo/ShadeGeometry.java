/*
 * Copyright (C) 2026 yixing233 and HyperDuo contributors
 * Adapted for ColorOS by ColorDuo contributors.
 * SPDX-License-Identifier: GPL-3.0-only
 */
package io.github.yixing233.hyperduo;

/** A frame is a pure function of this header's expansion, including reversals and held gestures. */
final class ShadeGeometry {
    private ShadeGeometry() {}

    static boolean transitioning(float position) {
        // A missing callback, either resting endpoint or overscroll leaves the native hierarchy alone.
        return position > 0f && position < .92f;
    }

    static float mix(float from, float to, float t) {
        return from + (to - from) * t;
    }

    static float ramp(float x, float begin, float end) {
        float t = Math.max(0f, Math.min(1f, (x - begin) / (end - begin)));
        return t * t * (3f - 2f * t);
    }

    static float outlineProgress(float position) {
        return ramp(position, .10f, .56f);
    }

    static float sourceAlpha(float position) {
        return 1f - ramp(position, .035f, .22f);
    }

    // Neither the capsule clock nor the OEM percentage has a fixed location. Give the
    // moving value sole ownership of the text between these two fully rendered layers.
    static float valueAlpha(float position) {
        return ramp(position, .22f, .31f) * (1f - ramp(position, .46f, .55f));
    }

    static float nativeAlpha(float position) {
        return ramp(position, .55f, .92f);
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

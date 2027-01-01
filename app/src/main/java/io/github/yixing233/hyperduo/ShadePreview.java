/* SPDX-License-Identifier: GPL-3.0-only */
package io.github.yixing233.hyperduo;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.view.View;

/** Detached preview of the two strips and the real transition, with a sample OEM icon. */
final class ShadePreview {
    private final TrioState state;
    private final ColorOsShade transition;
    private final ColorOsReadings closed, open;
    private final float density;
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private String startText, endText;
    private float position;

    ShadePreview(Context context, TrioState state) {
        this.state = state;
        state.mobileService = DuoPolicy.Radio.AVAILABLE;
        state.dataSlot = 0;
        state.slotTypes[1] = "4G";
        closed = new ColorOsReadings(context, state);
        open = new ColorOsReadings(context, state);
        transition = new ColorOsShade(state);
        density = context.getResources().getDisplayMetrics().density;
    }

    void setSample(String start, String end, float progress) {
        startText = start;
        endText = end;
        position = Math.max(0f, Math.min(1f, progress));
    }

    private static int measure(ColorOsReadings strip, TrioAppearance a, String sample, int height) {
        strip.update(a, sample);
        strip.measure(View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        return strip.getMeasuredWidth();
    }

    void draw(Canvas c, int width, int height, TrioSettings settings) {
        TrioAppearance a = TrioAppearance.of(settings);
        TrioRenderer.setFont(a.fontPath);
        state.slotTypes[0] = state.mobileType;
        boolean outside = a.boltMode == Prefs.BOLT_OUTSIDE && (state.charging || state.chargingPaused);
        TrioSizing.Metrics size = TrioSizing.measure(a, density, Math.round(96f * density),
                Math.round(360f * density), outside);
        int rowHeight = Math.max(Math.round(24f * density), size.height);
        int iconW = settings.shadeNative ? Math.round(28f * density) : size.width;
        int iconH = Math.round(15f * density);
        int from = size.width + measure(closed, a, startText, rowHeight);
        int to = iconW + measure(open, a.controlCenter, endText, rowHeight);
        int rowWidth = Math.max(from, to);
        closed.layout(rowWidth - from, 0, rowWidth - size.width, rowHeight);
        open.layout(rowWidth - to, 0, rowWidth - iconW, rowHeight);

        // Keep the same zoom through the entire gesture. Only the row's centre moves.
        float zoom = Math.min(width * .88f / rowWidth, height * .8f / rowHeight);
        float span = ShadeGeometry.mix(from, to, ShadeGeometry.outlineProgress(position));
        int save = c.save();
        c.translate(width * .5f, height * .5f);
        c.scale(zoom, zoom);
        c.translate(span * .5f - rowWidth, rowHeight * -.5f);
        if (settings.shadeNative) {
            // The reveal mask must only erase the synthetic icon, never the settings card.
            c.saveLayer(0f, 0f, rowWidth, rowHeight, null);
            if (ShadeGeometry.nativeReveal(position) > 0f) {
                nativeSample(c, a.controlCenter, rowWidth - iconW, (rowHeight - iconH) * .5f, iconW, iconH);
            }
        }
        transition.preview(c, settings, size, rowWidth, rowHeight, iconW, iconH, position, closed, open);
        c.restoreToCount(save);
    }

    /** The settings process has no ColorOS battery drawable. Reuse its palette decision. */
    private void nativeSample(Canvas c, TrioAppearance a, float x, float y, int w, int h) {
        int fg = state.foreground();
        boolean palette = ColorOsShadeColors.usePalette(a, state);
        boolean charging = state.charging && !state.chargingPaused;
        int color = palette ? TrioRenderer.statusColor(a, state, fg)
                : charging ? 0xff16b84e : state.low ? 0xffeb4438 : fg;
        float r = h * .28f, body = w * .92f, mid = y + h * .5f;
        fill.setColor(TrioRenderer.withAlpha(fg, 65));
        c.drawRoundRect(x, y, x + body, y + h, r, r, fill);
        c.drawRoundRect(x + w * .95f, mid - h * .18f, x + w, mid + h * .18f, r, r, fill);
        fill.setColor(color);
        c.drawRoundRect(x, y, x + body * state.level / 100f, y + h, r, r, fill);
        int ink = state.level < 50 ? fg : Color.luminance(color) > .42f ? Color.BLACK : Color.WHITE;
        fill.setColor(ink);
        fill.setTextAlign(Paint.Align.CENTER);
        fill.setTypeface(Typeface.DEFAULT_BOLD);
        fill.setTextSize(h * .49f);
        fill.setLetterSpacing(TrioGeometry.VALUE_LETTER_SPACING);
        c.drawText(Integer.toString(state.level), x + w * .5f, mid + fill.getTextSize() * .36f, fill);
        if (charging) {
            int bolt = palette && a.roleColors ? TrioRenderer.boltColor(a, state.chargingSpeed, fg, false) : ink;
            // Show a contrasting mark if the selected fill and bolt are identical.
            if (Math.abs(Color.luminance(bolt) - Color.luminance(color)) < .12f) bolt = ink;
            TrioRenderer.drawChargeMark(c, x + w * .81f, mid, h * .5f, bolt);
        }
    }
}

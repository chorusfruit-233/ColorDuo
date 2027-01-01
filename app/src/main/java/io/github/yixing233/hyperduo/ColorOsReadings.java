/*
 * Copyright (C) 2026 ColorDuo contributors
 * Based on HyperDuo by yixing233 and contributors.
 * SPDX-License-Identifier: GPL-3.0-only
 */
package io.github.yixing233.hyperduo;

import android.content.Context;
import android.graphics.Canvas;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

/** Mounts upstream's out-of-ring readings in ColorOS's native system-icons row. */
final class ColorOsReadings extends ViewGroup {
    private final TrioState state;
    private final Signal signal;
    private final TrioHooks.PerfLabel perf;
    private final TrioHooks.OutTypeLabel type;
    private final TrioRenderer.OutsideSignal reading = new TrioRenderer.OutsideSignal();
    private int signalFontGeneration;
    private TrioAppearance appearance;
    private int lastForeground;
    private ColorOsAlerts.Area homeAlert, keyguardAlert;
    private boolean radioNotice, preview;
    private boolean radioNoticeVisible, signalLaidOut, typeLaidOut;

    boolean hasVisibleRadioNotice() { return radioNotice && radioNoticeVisible; }

    public ColorOsReadings(Context context) {
        this(context, null);
    }

    ColorOsReadings(Context context, TrioState state) {
        super(context);
        this.state = state != null ? state : new TrioState(this);
        signal = new Signal(context);
        perf = new TrioHooks.PerfLabel(context);
        type = new TrioHooks.OutTypeLabel(context);
        setupText(perf, false);
        setupText(type, true);
        addView(signal);
        addView(perf);
        addView(type);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    private static void setupText(TextView view, boolean singleLine) {
        view.setGravity(Gravity.CENTER);
        if (singleLine) view.setSingleLine(true);
        else view.setMaxLines(2);
        view.setIncludeFontPadding(false);
        view.setLetterSpacing(TrioGeometry.VALUE_LETTER_SPACING);
        view.setVisibility(GONE);
    }

    void update(TrioAppearance appearance) {
        update(appearance, null);
    }

    /** A non-null sample belongs to a detached preview, with no live telemetry or host callbacks. */
    void update(TrioAppearance appearance, String sample) {
        preview = sample != null;
        boolean layoutChanged=this.appearance!=appearance;
        this.appearance = appearance;
        ColorOsAlerts.Area home = ColorOsAlerts.area(ColorOsAlerts.HOME);
        ColorOsAlerts.Area lock = ColorOsAlerts.area(ColorOsAlerts.KEYGUARD);
        layoutChanged |= homeAlert != home || keyguardAlert != lock;
        homeAlert = home;
        keyguardAlert = lock;
        int generation = TrioRenderer.fontGeneration();
        boolean pair = reading.paired(), labelled = reading.labelled();
        boolean signalChanged = reading.update(appearance, state.mobileLevel, state.slotLevels,
                state.dataSlot, state.mobileType, state.slotTypes, state.wifiPresent);
        layoutChanged |= pair != reading.paired() || labelled != reading.labelled();
        boolean registering = state.mobileService == DuoPolicy.Radio.REGISTERING;
        // Leave unknown service to the system. Warnings use the separate priority text below.
        boolean showSignal = appearance.stackedOut() && state.mobileService == DuoPolicy.Radio.AVAILABLE
                && state.sims > 0;
        signal.setVisibility(showSignal ? VISIBLE : GONE);
        if (layoutChanged || signalChanged || lastForeground != state.foreground()
                || signalFontGeneration != generation) signal.invalidate();
        signalFontGeneration = generation;

        perf.syncOffset(appearance);
        type.syncOffset(appearance);
        String performance = preview ? sample : TrioHooks.perfText(appearance);
        if (!performance.contentEquals(perf.getText())) perf.setText(performance);
        perf.setVisibility(performance.isEmpty() ? GONE : VISIBLE);
        float density = getResources().getDisplayMetrics().density;
        float size = TrioHooks.colorOsPerfSize(performance, appearance, density);
        if (perf.getTextSize() != size) perf.setTextSize(TypedValue.COMPLEX_UNIT_PX, size);
        if (perf.weight != appearance.perfTypeWeight() || perf.fontGeneration != generation) {
            TrioRenderer.styleTextView(perf, appearance.perfTypeWeight());
            perf.weight = appearance.perfTypeWeight();
            perf.fontGeneration = generation;
        }
        int room = TrioHooks.colorOsPerfRoom(density, getHeight());
        float spacing = TrioHooks.perfLineSpacing(perf, performance, room);
        if(perf.getLineSpacingMultiplier()!=spacing)perf.setLineSpacing(0f,spacing);

        radioNotice = appearance.foldsMobile() && DuoPolicy.hasNotice(state.mobileService);
        String network = radioNotice ? ColorOsLabels.radioNotice(getContext(), state.mobileService)
                : registering || appearance.combinedSignal() ? ""
                : appearance.visibleMobileType(state.mobileType, state.wifiPresent);
        if (!network.contentEquals(type.getText()) || type.suffixScale != appearance.typeSuffixScale) {
            TrioHooks.applyOutTypeText(type, network, appearance.typeSuffixScale);
        }
        type.setVisibility((radioNotice || appearance.typeOutOfRing) && !network.isEmpty() ? VISIBLE : GONE);
        size = appearance.outTypeSize * density;
        if (type.getTextSize() != size) type.setTextSize(TypedValue.COMPLEX_UNIT_PX, size);
        if (type.appliedWeight != appearance.typeWeight || type.fontGeneration != generation) {
            TrioRenderer.styleTextView(type, appearance.typeWeight);
            type.appliedWeight = appearance.typeWeight;
            type.fontGeneration = generation;
        }
        int foreground=state.foreground();
        if(perf.getCurrentTextColor()!=foreground)perf.setTextColor(foreground);
        if(type.getCurrentTextColor()!=foreground)type.setTextColor(foreground);
        lastForeground=foreground;
        setVisibility(signal.getVisibility() == VISIBLE || perf.getVisibility() == VISIBLE
                || type.getVisibility() == VISIBLE ? VISIBLE : GONE);
        if(layoutChanged)requestLayout();
    }

    private View[] orderedViews() {
        int[] order = appearance.outOrder;
        View[] views = new View[order.length];
        for (int i = 0; i < order.length; i++) {
            views[i] = switch (order[i]) {
                case Prefs.OUT_SLOT_SIGNAL -> signal;
                case Prefs.OUT_SLOT_READOUTS -> perf;
                case Prefs.OUT_SLOT_TYPE -> type;
                default -> null;
            };
        }
        return views;
    }

    private OutRingLayout.Plan plan(int width, int height, int boundary) {
        View[] views = orderedViews();
        int[] widths = new int[views.length];
        int[] heights = new int[views.length];
        int[] gaps = new int[views.length];
        boolean rtl = getLayoutDirection() == LAYOUT_DIRECTION_RTL;
        int[] margins = TrioHooks.outLabelMargins(this, appearance);
        int inward = rtl ? margins[0] : margins[1];
        int outward = rtl ? margins[1] : margins[0];
        int typeIndex = -1;
        for (int i = 0; i < views.length; i++) {
            View child = views[i];
            if (child == type) typeIndex = i;
            if (child != null && child.getVisibility() == VISIBLE) {
                widths[i] = child == perf
                        ? Math.max(perf.getMeasuredWidth(), TrioHooks.perfWidth(perf, perf.getText().toString()))
                        : child.getMeasuredWidth();
                heights[i] = child.getMeasuredHeight();
            }
            gaps[i] = TrioHooks.outGapFor(appearance.outOrder[i], this, inward, appearance);
        }
        // ColorOS measures this as a sibling of the weighted native icon container. The
        // parent reserves its width; MIUI instead reserves that width with icon padding.
        int[] dropOrder = TrioHooks.outRingDropOrder(appearance);
        if (radioNotice) {
            // An explicit network warning takes priority over optional power and bars.
            int[] priority = new int[dropOrder.length];
            int at = 0;
            for (int index : dropOrder) if (index != typeIndex) priority[at++] = index;
            if (at < priority.length) priority[at] = typeIndex;
            dropOrder = priority;
        }
        return OutRingLayout.solve(width, 0, 0, boundary, height, widths, heights, gaps,
                outward, dropOrder, typeIndex);
    }

    @Override protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        if (appearance == null) {
            setMeasuredDimension(0, 0);
            return;
        }
        float density = getResources().getDisplayMetrics().density;
        int baseHeight = TrioRenderer.outSignalHeight(appearance.outSignalSize, density, appearance);
        int signalHeight = reading.height(baseHeight);
        signal.measure(MeasureSpec.makeMeasureSpec(reading.width(baseHeight, appearance), MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(signalHeight, MeasureSpec.EXACTLY));
        int unspecified = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED);
        perf.measure(unspecified, unspecified);
        type.measure(unspecified, unspecified);
        int height = MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.UNSPECIFIED
                ? Math.max(signalHeight, Math.max(perf.getMeasuredHeight(), type.getMeasuredHeight()))
                : MeasureSpec.getSize(heightMeasureSpec);
        int width = MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.UNSPECIFIED
                ? Integer.MAX_VALUE / 4 : MeasureSpec.getSize(widthMeasureSpec);
        // Measure the natural strip: reducing its reservation would move the native icons
        // into the blocked area and feed a different start position into the next layout.
        OutRingLayout.Plan plan = plan(width, height, 0);
        setMeasuredDimension(resolveSize(plan.reserve, widthMeasureSpec), resolveSize(height, heightMeasureSpec));
    }

    @Override protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        if (appearance == null) return;
        View[] views = orderedViews();
        OutRingLayout.Plan plan = plan(getWidth(), getHeight(), preview ? 0 : ColorOsSizing.stripBoundary(this));
        boolean rtl = getLayoutDirection() == LAYOUT_DIRECTION_RTL;
        boolean noticeVisible = false, showSignal = false, showType = false;
        for (int i = 0; i < views.length; i++) {
            View child = views[i];
            if (child == null || child.getVisibility() != VISIBLE) continue;
            if (plan.widths[i] <= 0) {
                child.setAlpha(0f);
                continue;
            }
            int w = plan.widths[i];
            int h = child.getMeasuredHeight();
            int x = Math.round(rtl ? getWidth() - plan.near[i] : plan.near[i] - w);
            int y = (getHeight() - h) / 2;
            child.setAlpha(plan.scale > 0f ? 1f : 0f);
            child.setPivotX(rtl ? 0f : w);
            child.setPivotY(h / 2f);
            child.setScaleX(plan.scale);
            child.setScaleY(plan.scale);
            child.layout(x, y, x + w, y + h);
            if (plan.scale > 0f && h > 0) {
                if (child == type && radioNotice) noticeVisible = true;
                if (child == type && !radioNotice) showType = true;
                if (child == signal) showSignal = true;
            }
        }
        if (radioNoticeVisible != noticeVisible || signalLaidOut != showSignal || typeLaidOut != showType) {
            radioNoticeVisible = noticeVisible;
            signalLaidOut = showSignal;
            typeLaidOut = showType;
            if (!preview) ColorOsHooks.invalidateHosts();
        }
    }

    private static boolean drawable(View v) {
        return v.getVisibility() == VISIBLE && v.getAlpha() > 0f && v.getWidth() > 0 && v.getHeight() > 0;
    }

    boolean isPreview() { return preview; }

    boolean hasSignal() { return signalLaidOut && drawable(signal) && signal.getScaleX() > 0f; }

    boolean hasType() {
        return (typeLaidOut && !radioNotice && drawable(type)) || (hasSignal() && reading.labelled());
    }

    /**
     * Redraw the three children on the transient meter layer. Reuse their actual pivot,
     * fit, ordering and text layout. No translation or alpha is written into a live view.
     */
    void drawTransition(Canvas c, float p, float slack, ShadeSignals dots, float startX,
                        float startY, float stroke, boolean rtl,
                        ShadeGeometry.Projection replay, ColorOsReadings original) {
        boolean moving = dots != null && hasSignal();
        float shift = ShadeGeometry.stripShift(p, rtl, slack, 0f);
        float room = moving ? signal.getWidth() * signal.getScaleX() : 0f;
        if (replay == null) {
            moveLabel(c, perf, p, rtl, slack, room);
            moveLabel(c, type, p, rtl, slack, room);
        } else {
            // A 150% glyph may start twice as wide as the native icon. Its scale must
            // never be applied to the adjacent text or the leading digits get clipped.
            replayChild(c, original == null ? null : original.perf, perf, p, replay);
            replayChild(c, original == null ? null : original.type, type, p, replay);
            if (!moving) {
                replayChild(c, original == null ? null : original.signal, signal, p, replay);
                return;
            }
        }
        if (!hasSignal()) return;
        if (!moving || p >= ShadeSignals.END) {
            drawAt(c, signal, shift);
            return;
        }
        dots.end.clear();
        reading.targets(dots.end, signal.getWidth(), signal.getHeight(), appearance);
        float zoom = signal.getScaleX();
        float x = signal.getX() + signal.getPivotX() * (1f - zoom);
        float y = signal.getY() + signal.getPivotY() * (1f - zoom);
        if (replay != null) {
            x = replay.newX + x * replay.newScale;
            y = replay.newY + y * replay.newScale;
            zoom *= replay.newScale;
        }
        ColorOsReadings source = replay == null ? this : original;
        boolean movingText = source != null && (drawable(source.perf) || drawable(source.type));
        dots.draw(c, p, startX, startY, x, y, zoom, stroke, state.foreground(),
                appearance.signalTrackAlpha, movingText);
    }

    private static void replayChild(Canvas c, View old, View next, float p, ShadeGeometry.Projection map) {
        boolean before = old != null && drawable(old), after = drawable(next);
        if (!before && !after) return;
        float t = ShadeGeometry.outlineProgress(p);
        float x = 0, y = 0, width = 0, height = 0;
        if (before) {
            float scale = old.getScaleX();
            x = map.oldX + (old.getX() + old.getPivotX() * (1f - scale)) * map.oldScale;
            y = map.oldY + (old.getY() + old.getPivotY() * (1f - scale)) * map.oldScale;
            width = old.getWidth() * scale * map.oldScale;
            height = old.getHeight() * scale * map.oldScale;
        }
        if (after) {
            float scale = next.getScaleX();
            float progress = before ? t : 1f;
            x = ShadeGeometry.mix(x, map.newX + (next.getX() + next.getPivotX() * (1f - scale)) * map.newScale, progress);
            y = ShadeGeometry.mix(y, map.newY + (next.getY() + next.getPivotY() * (1f - scale)) * map.newScale, progress);
            width = ShadeGeometry.mix(width, next.getWidth() * scale * map.newScale, progress);
            height = ShadeGeometry.mix(height, next.getHeight() * scale * map.newScale, progress);
        }
        // The finger may pause at any position. Interpolate the bounds, but
        // never superimpose two different numbers or units in the same cell.
        float reveal = ShadeGeometry.ramp(p, .18f, .48f);
        if (before && after && old instanceof TextView && next instanceof TextView) {
            drawFitted(c, reveal < .5f ? old : next, x, y, width, height, 1f);
            return;
        }
        if (before && reveal < 1f) drawFitted(c, old, x, y, width, height, 1f - reveal);
        if (after && reveal > 0f) drawFitted(c, next, x, y, width, height, reveal);
    }

    private static void drawFitted(Canvas c, View child, float x, float y, float w, float h, float alpha) {
        float scale = Math.min(w / child.getWidth(), h / child.getHeight());
        if (!(scale > 0f)) return;
        int saved = alpha >= 1f ? c.save() : c.saveLayerAlpha(x, y, x + w, y + h, Math.round(255 * alpha));
        try {
            c.translate(x + (w - child.getWidth() * scale) * .5f, y + (h - child.getHeight() * scale) * .5f);
            c.scale(scale, scale);
            child.draw(c);
        } finally {
            c.restoreToCount(saved);
        }
    }

    private void moveLabel(Canvas c, View label, float p, boolean rtl, float slack, float room) {
        if (!drawable(label)) return;
        // Only pieces on the far side of the opening signal slot may use that space.
        boolean pastSignal = rtl ? label.getLeft() >= signal.getLeft() : label.getRight() <= signal.getRight();
        drawAt(c, label, ShadeGeometry.stripShift(p, rtl, slack, pastSignal ? room : 0f));
    }

    private static void drawAt(Canvas c, View child, float dx) {
        int save = c.save();
        try {
            c.translate(child.getLeft() + dx, child.getTop());
            c.concat(child.getMatrix());
            child.draw(c);
        } finally {
            c.restoreToCount(save);
        }
    }

    private final class Signal extends View {
        Signal(Context context) { super(context); }

        @Override protected void onDraw(Canvas canvas) {
            reading.draw(canvas, getWidth(), getHeight(), state.foreground(), appearance);
        }
    }
}

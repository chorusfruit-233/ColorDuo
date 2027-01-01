/*
 * Copyright (C) 2026 yixing233 and HyperDuo contributors
 *
 * This file is part of HyperDuo, released under the GNU General Public
 * License v3.0. See the LICENSE file at the repository root, or
 * <https://www.gnu.org/licenses/gpl-3.0.html>.
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

package io.github.yixing233.hyperduo;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.View;

import java.util.function.Consumer;

/**
 * Draws the "trio" glyph (battery ring + Wi-Fi arcs + signal dots + level indicator)
 * into a host view's canvas, in the 120x120 design space of {@link TrioGeometry}.
 */
public final class TrioRenderer {

    private TrioRenderer() {
    }

    private static final Paint STROKE = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final Paint FILL = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final Paint TEXT = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final Paint WIFI_STANDARD_TEXT = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final Typeface WIFI_STANDARD_FACE = Typeface.create("sans-serif-condensed", Typeface.NORMAL);
    private static final Rect WIFI_STANDARD_INK = new Rect();
    private static final WifiBadge[] WIFI_BADGES = new WifiBadge[24];
    private static int nextWifiBadge;
    private static final float WIFI_BADGE_RIGHT = 34f;
    private static final float WIFI_STANDARD_MAX_OUTLINE = 0.08f;
    static {
        WIFI_STANDARD_TEXT.setTextAlign(Paint.Align.LEFT);
        WIFI_STANDARD_TEXT.setTypeface(WIFI_STANDARD_FACE);
        WIFI_STANDARD_TEXT.setStrokeJoin(Paint.Join.ROUND);
    }
    private static final Path BOLT = buildBolt();
    private static final RectF BOLT_BOUNDS = new RectF();
    static { BOLT.computeBounds(BOLT_BOUNDS, true); }
    private static final Path WIFI_DOT = buildWifiDot();
    private static final RectF ARC = new RectF();
    /** Scratch for the rectangular battery bar; rewritten every frame, never kept. */
    private static final Path RECT_BAR = new Path();
    /**
     * Scratch for the capsule's outline; rebuilt each pass because the gap the
     * dot rows cut changes with the stroke and with the mobile switch.
     */
    private static final Path CAPSULE = new Path();
    private static final TrioGeometry.CapsuleSide CAP_SIDE = new TrioGeometry.CapsuleSide();
    private static final RectF RECT_RECT = new RectF();
    /**
     * Scratch for the ink box {@link #textInkHeight} measures; never kept.
     *
     * <p>An {@link Rect}, not a {@code RectF}: the platform's only
     * {@code getTextBounds} overload that takes a box is
     * {@code getTextBounds(String, int, int, Rect)}, and it reports whole pixels.
     * The desktop shim used to declare a {@code RectF} variant, which made a
     * signature that does not exist on the device compile happily in the harness -
     * it built there and failed only against the real SDK.
     */
    private static final Rect TEXT_INK = new Rect();
    /**
     * Corner radii of the lit bar segment: rounded on the left so it follows the
     * track's capsule, square on the right so the level ends on a clean vertical
     * edge. Order is the {@link Path#addRoundRect} order - TL, TR, BR, BL.
     */
    private static final float[] RECT_RADII = new float[8];

    /**
     * The height of the ink {@code text} actually paints at {@code size}, in the
     * same units.
     *
     * <p>Deliberately not {@code ascent + descent}. Those bounds describe the line
     * box a typesetter reserves - leading above the capitals, room below for
     * descenders - and a digits-only reading draws none of it. At 36pt the metrics
     * are 45 units against 26.3 units of ink, so using them to decide whether a line
     * fits makes every string look about 1.7x taller than it is, and the fit shrinks
     * it accordingly.
     *
     * <p>{@code getTextBounds} reports the real drawn extent, which is what "does
     * this fit in that slot" should be asking.
     */
    private static float textInkHeight(String text, float size) {
        TEXT.setTextSize(size);
        TEXT.getTextBounds(text, 0, text.length(), TEXT_INK);
        return TEXT_INK.bottom - TEXT_INK.top;
    }

    /**
     * A baseline that centres the drawn ink on the slot, given the one the font
     * metrics produce.
     *
     * <p>The metrics version puts the middle of {@code ascent..descent} on the slot
     * centre, but those bounds include the leading a face reserves above its
     * capitals and below its descenders. A digits-only reading draws none of that,
     * so its ink sits high - enough that a line fitted to its third still reached
     * into the arc above it.
     *
     * <p>{@code getTextBounds} reports the real ink box relative to the baseline,
     * which is the same space the font metrics use, so the correction is the
     * difference between the two centres. <b>Both are negative above the
     * baseline</b>: mixing in their absolute values, as an earlier version of this
     * did, adds {@code ascent + descent} instead of subtracting it and pushes the
     * baseline most of a line below the slot.
     */
    private static float inkCentredBaseline(String text, float size, float slotCentre) {
        if (text == null || text.isEmpty() || size <= 0f) {
            return slotCentre;
        }
        TEXT.setTextSize(size);
        TEXT.getTextBounds(text, 0, text.length(), TEXT_INK);
        final Paint.FontMetrics fm = TEXT.getFontMetrics();
        // Both boxes are measured in the same space: y grows downward and the
        // baseline is 0, so `top`/`ascent` are negative. Their centres are therefore
        // comparable directly, and the baseline that centres the ink is the slot
        // centre minus that centre.
        //
        // The previous version mixed the metrics' (ascent + descent) with a baseline
        // built from (ascent - descent), i.e. two different reference points, which
        // pushed every string about 35 units - most of a line - below its slot.
        final float inkCentre = (TEXT_INK.top + TEXT_INK.bottom) * 0.5f;
        return slotCentre - inkCentre;
    }

    /**
     * The weight currently installed on {@link #TEXT}; -1 until first applied.
     *
     * <p>Cached against the installed face rather than per text role: the
     * percentage and the network type can carry different weights and both may
     * be drawn in the same frame, so a role-keyed cache would make the second
     * role skip a swap it still needs. With the shared default (700) this is
     * still zero swaps per frame.
     */
    private static int sTextWeight = -1;

    /**
     * Base face the weight is applied to. {@code Typeface.create(String, int)}
     * only takes a style bitmask, so a numeric weight has to go through the
     * {@code (Typeface, int, boolean)} overload with this as its family.
     */
    private static final Typeface TEXT_BASE = Typeface.create("sans-serif", Typeface.NORMAL);

    /** One request per profile, including pending reads and unavailable files. */
    private static final class FontSelection {
        final String path;
        volatile Typeface face;
        volatile boolean failed;

        FontSelection(String path) { this.path = path; }

        void complete(Typeface loaded) {
            face = loaded;
            failed = loaded == null;
            // A late response only updates its own selection. A reset or another
            // profile keeps its face and metrics until this one is chosen again.
            if (this == currentFont) sFontGeneration++;
        }
    }

    private static volatile FontSelection currentFont = new FontSelection("");
    private static FontSelection previousFont;

    /** Layout and paint caches must refresh on a selection change or a completed read. */
    private static volatile int sFontGeneration;

    interface FontLoader {
        void load(String path, Consumer<Typeface> deliver);
    }

    private static volatile FontLoader fontLoader;

    /** The app previews its private file directly. Only the hooked process needs IPC. */
    static void installFontLoader(FontLoader loader) {
        fontLoader = loader;
        previousFont = null;
        // An early config callback may have tried to read the app's private path
        // before a SystemUI context was available. Retry using the provider.
        if (loader != null && currentFont.failed) {
            String retry = currentFont.path;
            currentFont = new FontSelection("");
            setFont(retry);
        }
    }

    /** Switch between the two styles without starting another read on each draw. */
    static void setFont(String path) {
        final String want = path == null ? "" : path;
        final FontSelection current = currentFont;
        if (want.equals(current.path)) return;

        final FontSelection cached = previousFont;
        previousFont = current;
        sFontGeneration++;
        if (cached != null && want.equals(cached.path)) {
            currentFont = cached;
            return;
        }
        final FontSelection next = new FontSelection(want);
        currentFont = next;
        if (want.isEmpty()) return;
        try {
            FontLoader loader = fontLoader;
            if (loader == null) {
                next.face = Typeface.createFromFile(want);
            } else {
                loader.load(want, next::complete);
            }
        } catch (Throwable inaccessible) {
            next.failed = true;
        }
    }

    static boolean fontFailed() {
        return currentFont.failed;
    }

    static String fontPath() {
        return currentFont.path;
    }

    /**
     * Whether the glyph should embolden {@code weight} synthetically.
     *
     * <p>With the system family {@code Typeface.create(base, weight, false)} has
     * nine real weights to choose from and no help is needed. A user-supplied file
     * usually carries one, so asking for 700 and 300 returns the same face and the
     * weight sliders appear dead. Synthetic emboldening restores a visible
     * difference on the same threshold the platform itself uses for "bold", and
     * because every draw path measures its text <em>after</em> this is applied, the
     * wider synthetic face is what the fit math sees - the digits cannot overflow
     * the space they were sized for.
     */
    static boolean fakeBoldFor(int weight) {
        return currentFont.face != null && weight >= FAKE_BOLD_FROM;
    }

    /** The weight at or above which a custom face is emboldened synthetically. */
    private static final int FAKE_BOLD_FROM = 600;

    /**
     * The font generation {@link #applyWeight} last installed on {@link #TEXT}.
     *
     * <p>Paired with {@link #sTextWeight} so the cache cannot confuse "the same
     * weight" with "the same face": a font swap leaves the weight alone, and on
     * the weight test alone the swap would be skipped.
     */
    private static int sTextGeneration = -1;

    static {
        STROKE.setStyle(Paint.Style.STROKE);
        STROKE.setStrokeCap(Paint.Cap.ROUND);
        STROKE.setStrokeJoin(Paint.Join.ROUND);
        FILL.setStyle(Paint.Style.FILL);
        TEXT.setStyle(Paint.Style.FILL);
        TEXT.setTextAlign(Paint.Align.CENTER);
        TEXT.setLetterSpacing(TrioGeometry.VALUE_LETTER_SPACING);
    }

    // ------------------------------------------------------------------ public

    /** What actually replaces system icons after slot priority, promotion and route selection. */
    static final class Ownership {
        final boolean wifi, mobile, type, clock, value, bolt;
        private static final int SIGNAL = (1 << Prefs.PART_MOBILE) | (1 << Prefs.PART_SIM_1)
                | (1 << Prefs.PART_SIM_2) | (1 << Prefs.PART_SIM_PAIR);
        private static final Ownership NONE = new Ownership(0);

        private Ownership(int mask) {
            wifi = (mask & (1 << Prefs.PART_WIFI)) != 0;
            mobile = (mask & SIGNAL) != 0;
            type = (mask & (1 << Prefs.PART_TYPE)) != 0;
            clock = (mask & (1 << Prefs.PART_CLOCK)) != 0;
            value = (mask & (1 << Prefs.PART_VALUE)) != 0;
            bolt = (mask & (1 << Prefs.PART_BOLT)) != 0;
        }
    }

    static Ownership ownership(TrioState state, TrioAppearance a) {
        if (state == null || !a.glyph || a.nativeHeader) return Ownership.NONE;
        boolean charging = state.charging || state.chargingPaused;
        int wifi = state.wifiPresent ? state.wifiLevel : -1;
        String type = state.mobileService == DuoPolicy.Radio.REGISTERING ? ""
                : a.visibleMobileType(state.mobileType, state.wifiPresent);
        int mask;
        if (a.capsule) {
            TrioAppearance.Capsule frame = a.capsule(state.level, charging, wifi, type, state.sims, state.wifiPresent);
            mask = TrioAppearance.drawnParts(frame.parts, frame.parts.length);
            if (frame.bolt) mask |= 1 << Prefs.PART_BOLT;
            if (frame.dots) mask |= 1 << Prefs.PART_MOBILE;
        } else if (a.ring) {
            TrioAppearance.Ring frame = a.ring(state.level, charging, wifi, type, state.sims, state.wifiPresent);
            mask = TrioAppearance.drawnParts(frame.parts, 3);
            if (frame.bolt) mask |= 1 << Prefs.PART_BOLT;
        } else {
            TrioAppearance.Rect frame = a.rect(state.level, charging, wifi, type, state.sims);
            mask = 0;
            if (frame.bolt) mask |= 1 << Prefs.PART_BOLT;
            if (frame.wifi) mask |= 1 << Prefs.PART_WIFI;
            if (frame.dots) mask |= 1 << Prefs.PART_MOBILE;
            if (frame.value) mask |= 1 << Prefs.PART_VALUE;
            if (frame.type) mask |= 1 << Prefs.PART_TYPE;
        }
        // A deliberate hide (including color-only) remains in effect even without any glyph.
        if (a.boltMode != Prefs.BOLT_NATIVE && !a.boltWanted && !a.integratedBolt())
            mask |= 1 << Prefs.PART_BOLT;
        if (wifi < 0) mask &= ~(1 << Prefs.PART_WIFI);
        if (TrioState.sClockText == null || TrioState.sClockText.isEmpty())
            mask &= ~(1 << Prefs.PART_CLOCK);
        return new Ownership(mask);
    }

    static boolean drawsClock(TrioState state, TrioAppearance appearance) {
        return ownership(state, appearance).clock;
    }

    public static int maxValueSize(TrioAppearance appearance) {
        return Prefs.maxValueSize(appearance.style);
    }

    public static int maxValueEndSize(TrioAppearance appearance) {
        return maxNumberSize(appearance, Prefs.PART_VALUE);
    }

    // A narrow three-column cell can use a slightly condensed face before
    // reducing the font height. Keep the other two cells and their anchors fixed.
    private static final float MEMORY_MIN_SCALE_X = 0.82f;
    static final int PREVIEW_MEMORY_PERCENT = 68;

    public static int maxMemorySize(TrioAppearance a) {
        if (!a.capsule) return maxNumberSize(a, Prefs.PART_MEMORY);
        for (int z = 0; z < a.ringZones.length; z++) {
            if (!a.zoneVisible(z)) continue;
            for (int part : a.ringZones[z]) {
                if (part == Prefs.PART_MEMORY) return capsuleMemoryLimit(a, z);
            }
        }
        return Prefs.MAX_CAPSULE_VALUE_SIZE;
    }

    private static int capsuleMemoryLimit(TrioAppearance a, int zone) {
        setFont(a.fontPath);
        applyWeight(a.memoryWeight);
        int previousLength = TrioGeometry.capsuleLength();
        TrioGeometry.setCapsuleLength(a.capsuleLength);
        try {
            float stroke = a.ringStroke * TrioGeometry.CAP_STROKE_RATIO;
            boolean opening = zone == TrioZones.Zone.TOP.ordinal() || zone == TrioZones.Zone.BOTTOM.ordinal();
            float height = opening ? TrioGeometry.capOpeningTextEm(stroke) : TrioGeometry.capTextMaxSize(stroke);
            float width = opening ? TrioGeometry.capOpeningWidth() : a.capsuleColumns == 3
                    ? TrioGeometry.capColumnWidth(stroke) / MEMORY_MIN_SCALE_X
                    : TrioGeometry.capReadingTrackWidth(stroke);
            // A stable preview sample avoids moving the slider with live RAM use.
            // Wider live readings (notably 100%) still fit at draw time.
            int lo = Prefs.MIN_VALUE_SIZE, hi = Prefs.MAX_CAPSULE_VALUE_SIZE;
            while (lo < hi) {
                int mid = (lo + hi + 1) / 2;
                float em = mid * TrioGeometry.CAP_TEXT_SCALE;
                if (em <= height && textFitWidth(PREVIEW_MEMORY_PERCENT + "%", em, 100) <= width) lo = mid;
                else hi = mid - 1;
            }
            return lo;
        } finally {
            TrioGeometry.setCapsuleLength(previousLength);
        }
    }

    // Only memory and the opening number sliders follow the available slot.
    private static int maxNumberSize(TrioAppearance appearance, int target) {
        if (!appearance.ring) return appearance.capsule
                ? Prefs.MAX_CAPSULE_VALUE_SIZE : Prefs.MAX_VALUE_SIZE;
        setFont(appearance.fontPath);
        applyWeight(readingWeight(appearance, target));
        int[] occupied = new int[3];
        for (int z = 0; z < occupied.length; z++) {
            if (appearance.ringZones[z].length > 0) occupied[z] = appearance.ringZones[z][0];
        }
        final int cap = target == Prefs.PART_VALUE ? Prefs.MAX_RING_VALUE_END_SIZE : Prefs.MAX_RING_VALUE_SIZE;
        int maximum = 0;
        for (int z = 0; z < 3; z++) for (int part : appearance.ringZones[z]) {
            if (part != target) continue;
            if (target == Prefs.PART_VALUE && z == Prefs.ZONE_CENTRE) continue;
            final String wide = part == Prefs.PART_MEMORY ? "100%" : "100";
            final String pair = part == Prefs.PART_MEMORY ? "88%" : "88";
            maximum = Math.max(maximum, Prefs.MIN_VALUE_SIZE);
            for (int size = cap; size >= Prefs.MIN_VALUE_SIZE; size--) {
                if (ringTextSize(wide, size, z, appearance.ringStroke, 100, occupied) >= size - 0.01f
                        && ringTextSize(pair, size, z, appearance.ringStroke, 100, occupied) >= size - 0.01f) {
                    maximum = Math.max(maximum, size);
                    break;
                }
            }
        }
        return maximum == 0 ? cap : maximum;
    }

    private static int readingWeight(TrioAppearance a, int part) {
        return switch (part) {
            case Prefs.PART_MEMORY -> a.memoryWeight;
            case Prefs.PART_VALUE -> a.valueWeight;
            case Prefs.PART_TYPE -> a.typeWeight;
            default -> a.clockWeight;
        };
    }

    private static int ringReadingSize(TrioAppearance a, int part, int zone) {
        return part == Prefs.PART_VALUE && zone != Prefs.ZONE_CENTRE
                ? a.valueEndSize : readingSize(a, part);
    }

    private static int readingSize(TrioAppearance a, int part) {
        return switch (part) {
            case Prefs.PART_MEMORY -> a.memorySize;
            case Prefs.PART_VALUE -> a.valueSize;
            case Prefs.PART_TYPE -> a.typeSize;
            default -> a.clockSize;
        };
    }

    static void draw(Canvas canvas, View host, TrioState s) {
        draw(canvas, host, s, TrioConfig.get());
    }

    /**
     * Draws the glyph with the user's current settings. The text size is applied
     * here rather than in the static initialiser so a live settings change is
     * picked up by the very next frame.
     */
    static void draw(Canvas canvas, View host, TrioState s, TrioSettings cfg) {
        drawState(canvas, host.getWidth(), host.getHeight(), s, cfg);
    }

    /**
     * The same frame for a caller that has a canvas of its own instead of a host
     * view to measure - {@code GlyphDrawable} hands the icon view's own bounds
     * through, and the slot it paints into can be asked for nothing else.
     */
    static void drawState(Canvas canvas, int w, int h, TrioState s, TrioSettings cfg) {
        if (w <= 0 || h <= 0 || s == null || cfg == null) {
            return;
        }
        drawInto(canvas, w, h, s.level, s.charging, s.quickCharging, s.powerSave, s.low,
                s.wifiPresent ? s.wifiLevel : -1, s.mobileLevel, s.slotLevels, s.mobileType,
                s.foreground(), cfg, true, s.wifiPresent, s.dataSlot, s.chargingPaused,
                s.mobileService == DuoPolicy.Radio.REGISTERING, 0f, s.chargingSpeed, s.wifiStandard);
    }

    /** One transition per drawable or preview. Fresh attachments and AOD always start settled. */
    static final class ChargeMotion {
        private int target = -1, mode, style, startRole, startBolt;
        private float startAmount;
        private long start;
        int role, bolt;
        float amount;
        boolean running;

        void reset() {
            target = -1;
            amount = 0f;
            running = false;
        }

        void update(TrioAppearance a, boolean charging, ChargeSpeed speed, boolean paused,
                    boolean animate, int outline, int indicator, long now) {
            int next = charging ? 1 + (speed == null ? 0 : speed.ordinal()) : 0;
            boolean snap = !animate || !a.boltAnimation || !a.animatesCharge() || paused
                    || target < 0 || style != a.style || mode != a.boltMode;
            style = a.style;
            mode = a.boltMode;
            if (snap) {
                target = next;
                running = false;
            } else if (target != next) {
                start = now;
                startAmount = amount;
                startRole = role;
                startBolt = amount > 0f ? bolt : indicator;
                target = next;
                running = true;
            }
            float t = running ? clamp01((now - start) / (charging ? 200f : 150f)) : 1f;
            running = t < 1f;
            float eased = t * t * (3f - 2f * t);
            amount = running ? startAmount + ((charging ? 1f : 0f) - startAmount) * eased
                    : charging ? 1f : 0f;
            role = running ? blend(startRole, outline, eased) : outline;
            bolt = !running ? indicator : charging ? blend(startBolt, indicator, eased) : startBolt;
        }

        private static int blend(int from, int to, float fraction) {
            int color = 0;
            for (int shift = 0; shift < 32; shift += 8) {
                int first = (from >>> shift) & 255;
                int last = (to >>> shift) & 255;
                color |= Math.round(first + (last - first) * fraction) << shift;
            }
            return color;
        }
    }

    private static final Path CHARGE_MARK = buildChargeMark();
    private static final float BOLT_ASPECT = TrioAppearance.BOLT_ASPECT;

    /** A compact, rounded zigzag in a 12 by 20 box, centered on the origin. */
    private static Path buildChargeMark() {
        Path p = new Path();
        p.moveTo(2.65f, -9.55f);
        p.quadTo(3.95f, -10.65f, 3.55f, -8.7f);
        p.lineTo(2.05f, -2.95f);
        p.quadTo(1.9f, -2.35f, 2.55f, -2.35f);
        p.lineTo(5.05f, -2.35f);
        p.quadTo(6.65f, -2.35f, 5.62f, -.9f);
        p.lineTo(-2.65f, 9.55f);
        p.quadTo(-3.95f, 10.65f, -3.55f, 8.7f);
        p.lineTo(-2.05f, 2.95f);
        p.quadTo(-1.9f, 2.35f, -2.55f, 2.35f);
        p.lineTo(-5.05f, 2.35f);
        p.quadTo(-6.65f, 2.35f, -5.62f, .9f);
        p.close();
        return p;
    }

    static void drawChargeMark(Canvas c, float x, float y, float height, int color) {
        if (height <= 0f) return;
        if (c instanceof ShadeLayer) {
            ((ShadeLayer) c).bolt(x, y, height, color);
            return;
        }
        int save = c.save();
        c.translate(x, y);
        c.scale(height * BOLT_ASPECT / 12f, height / 20f);
        FILL.setColor(color);
        c.drawPath(CHARGE_MARK, FILL);
        c.restoreToCount(save);
    }

    private static float contourHeight(TrioAppearance a, float amount) {
        float base = a.ring ? 30f : 20f;
        // Ease past the resting size once, staying within the same host bounds.
        float pop = amount * (1f + .55f * (1f - amount) * amount * amount * 2f);
        return base * a.boltScaleFactor() * pop;
    }

    private static float cutAngle(float cut, float radius) {
        return cut <= 0f ? 0f : (float) Math.toDegrees(Math.asin(Math.min(1f, cut / radius)));
    }

    /** The gap is measured along the vertical axis, including the two rounded stroke caps. */
    private static float contourCut(TrioAppearance a, float mark, float amount, float stroke) {
        return mark <= 0f ? 0f : mark * .5f + (a.boltGap + stroke * .5f) * amount;
    }

    private static float boltY(TrioAppearance a) {
        if (a.capsule) return (TrioGeometry.CAP_TOP + TrioGeometry.CAP_BOTTOM) * .5f;
        return a.splitMode == 1 ? TrioGeometry.splitRing(a).sides[1].cy : TrioGeometry.B_CY;
    }

    /** Called inside the battery transform so the cut and mark follow the same offsets. */
    private static float contour(Canvas c, TrioAppearance a, float mark, float amount,
                                 float stroke, int color) {
        if (mark <= 0f) return 0f;
        float half = mark * BOLT_ASPECT * .5f;
        float right = a.boltEdge();
        float x = Math.min(right, right + stroke * .5f - half);
        drawChargeMark(c, x, boltY(a), mark, color);
        return Math.max(0f, right - stroke * .5f - x + half + 2f * amount);
    }

    /** Physical SIM identity survives reordering from data-first dots to side-by-side bars. */
    interface SignalSink {
        boolean mark(int slot, int index, float x, float y, float radius, float halfHeight, boolean lit);
    }

    /** A transition may extract individual marks. Other canvases retain the ordinary drawing. */
    interface ShadeLayer extends SignalSink {
        default boolean mark(int slot, int index, float x, float y, float radius, float halfHeight, boolean lit) {
            return false;
        }
        void value(String text, float x, float baseline, Paint paint);
        void bolt(float x, float y, float height, int color);
        void gaps(float top, float bottom, float side);
    }

    private static void drawLevel(Canvas c, String text, float x, float baseline) {
        if (c instanceof ShadeLayer) ((ShadeLayer) c).value(text, x, baseline, TEXT);
        else c.drawText(text, x, baseline, TEXT);
    }

    /** Fit the actual digits, gap and bolt together, retaining the cell's own alignment. */
    private static void drawChargeGroup(Canvas c, String text, float size, float x, float y,
                                        float room, float height, SlotAlign align, int fg, int indicator,
                                        TrioAppearance a, float amount) {
        if (size <= 0f || room <= 0f || height <= 0f) return;
        applyWeight(a.valueWeight);
        float ink = textInkHeight(text, size);
        float mark = ink * .85f * a.boltScaleFactor() * amount;
        float tail = mark * BOLT_ASPECT + a.boltGap * amount;
        float width = textFitWidth(text, size, 100) + tail;
        float fit = Math.min(1f, Math.min(room / Math.max(1f, width), height / Math.max(1f, Math.max(ink, mark))));
        if (align == SlotAlign.LEFT) x += width * fit * .5f;
        if (align == SlotAlign.RIGHT) x -= width * fit * .5f;
        float baseline = inkCentredBaseline(text, size * fit, y);
        TEXT.setTextAlign(Paint.Align.CENTER);
        TEXT.setTextSize(size * fit);
        TEXT.setColor(fg);
        drawLevel(c, text, x - tail * fit * .5f, baseline);
        drawChargeMark(c, x + (width - mark * BOLT_ASPECT) * fit * .5f, y, mark * fit, indicator);
    }

    /** Draw a frame using the exact scale already measured for its SystemUI host. */
    static void drawSizedState(Canvas canvas,int w,int h,TrioState s,TrioSettings cfg,
                               float scale,boolean clear) {
        drawSizedState(canvas,w,h,s,cfg,scale,clear,true);
    }

    /** AOD draws the normal charged outline without evaluating or scheduling a flow frame. */
    static void drawSizedState(Canvas canvas,int w,int h,TrioState s,TrioSettings cfg,
                               float scale,boolean clear,boolean allowChargeFlow) {
        drawSizedState(canvas, w, h, s, cfg, scale, clear, allowChargeFlow, null);
    }

    static void drawSizedState(Canvas canvas, int w, int h, TrioState s, TrioSettings cfg,
                               float scale, boolean clear, boolean animate, ChargeMotion motion) {
        if(w<=0 || h<=0 || s==null || cfg==null || scale<=0) return;
        drawInto(canvas,w,h,s.level,s.charging,s.quickCharging,s.powerSave,s.low,
                s.wifiPresent?s.wifiLevel:-1,s.mobileLevel,s.slotLevels,s.mobileType,
                s.foreground(),cfg,clear,s.wifiPresent,s.dataSlot,s.chargingPaused,
                s.mobileService==DuoPolicy.Radio.REGISTERING,scale,s.chargingSpeed,s.wifiStandard,animate,motion);
    }

    /**
     * Renders the glyph into any canvas of the given size. Kept free of
     * {@link View} so the settings app can preview the exact same drawing code
     * instead of a hand-maintained copy of it.
     */
    static void drawInto(Canvas canvas, int w, int h, int level, boolean charging,
                         boolean powerSave, boolean low, int wifiLevel, int mobileLevel,
                         int fg, TrioSettings cfg) {
        drawInto(canvas, w, h, level, charging, false, powerSave, low, wifiLevel, mobileLevel,
                null, null, fg, cfg, true);
    }

    /**
     * @param quickCharging {@code true} while the host reports a fast charger;
     *   only the bolt's colour changes, never its shape or size.
     * @param slotLevels the per-SIM signal levels by slot - SIM 1 first - or
     *   {@code null} when the caller has none, which keeps the single row.
     * @param clearWhenDone {@code true} when this glyph owns the whole canvas
     *   (the hooked view case); {@code false} when drawing onto a canvas that
     *   already holds the settings app's background.
     */
    static void drawInto(Canvas canvas, int w, int h, int level, boolean charging,
                         boolean quickCharging, boolean powerSave, boolean low,
                         int wifiLevel, int mobileLevel, int[] slotLevels, String mobileType,
                         int fg, TrioSettings cfg, boolean clearWhenDone) {
        // Connected, not merely readable: a live signal of 0 is a weak connection, and -1
        // is "no reading" rather than "no Wi-Fi". Neither answers the question the
        // network-type suppression asks. Inferred here so no caller has to know.
        drawInto(canvas, w, h, level, charging, quickCharging, powerSave, low,
                wifiLevel, mobileLevel, slotLevels, mobileType, fg, cfg, clearWhenDone,
                wifiLevel >= 0);
    }

    /**
     * The same, told outright whether Wi-Fi is CONNECTED.
     *
     * <p>{@code wifiConnected} is separate from {@code wifiLevel} on purpose. The level is
     * a signal strength: 0 means a live but weak link, and -1 means this frame has no
     * reading at all - which is also what an unconnected device reports. Deciding a
     * connection from it conflated three states, and the settings preview (a fixed scene,
     * which always carries a level) then read as "Wi-Fi is up" in every scene but one.
     */
    static void drawInto(Canvas canvas, int w, int h, int level, boolean charging,
                         boolean quickCharging, boolean powerSave, boolean low,
                         int wifiLevel, int mobileLevel, int[] slotLevels, String mobileType,
                         int fg, TrioSettings cfg, boolean clearWhenDone,
                         boolean wifiConnected) {
        drawInto(canvas, w, h, level, charging, quickCharging, powerSave, low,
                wifiLevel, mobileLevel, slotLevels, mobileType, fg, cfg, clearWhenDone,
                wifiConnected, 0, false);
    }

    static void drawInto(Canvas canvas, int w, int h, int level, boolean charging,
                         boolean quickCharging, boolean powerSave, boolean low,
                         int wifiLevel, int mobileLevel, int[] slotLevels, String mobileType,
                         int fg, TrioSettings cfg, boolean clearWhenDone,
                         boolean wifiConnected, int dataSlot, boolean chargingPaused) {
        drawInto(canvas, w, h, level, charging, quickCharging, powerSave, low,
                wifiLevel, mobileLevel, slotLevels, mobileType, fg, cfg, clearWhenDone,
                wifiConnected, dataSlot, chargingPaused, false,
                quickCharging ? ChargeSpeed.QUICK : ChargeSpeed.NORMAL);
    }

    static void drawInto(Canvas canvas, int w, int h, int level, boolean charging,
                         boolean quickCharging, boolean powerSave, boolean low,
                         int wifiLevel, int mobileLevel, int[] slotLevels, String mobileType,
                         int fg, TrioSettings cfg, boolean clearWhenDone,
                         boolean wifiConnected, int dataSlot, boolean chargingPaused,
                         ChargeSpeed chargingSpeed) {
        drawInto(canvas, w, h, level, charging, quickCharging, powerSave, low,
                wifiLevel, mobileLevel, slotLevels, mobileType, fg, cfg, clearWhenDone,
                wifiConnected, dataSlot, chargingPaused, false, chargingSpeed);
    }

    private static void drawInto(Canvas canvas, int w, int h, int level, boolean charging,
                                 boolean quickCharging, boolean powerSave, boolean low,
                                 int wifiLevel, int mobileLevel, int[] slotLevels, String mobileType,
                                 int fg, TrioSettings cfg, boolean clearWhenDone,
                                 boolean wifiConnected, int dataSlot, boolean chargingPaused, boolean radioMuted, ChargeSpeed chargingSpeed) {
        drawInto(canvas,w,h,level,charging,quickCharging,powerSave,low,wifiLevel,mobileLevel,
                slotLevels,mobileType,fg,cfg,clearWhenDone,wifiConnected,dataSlot,chargingPaused,radioMuted,0f,chargingSpeed);
    }

    private static void drawInto(Canvas canvas, int w, int h, int level, boolean charging,
                                 boolean quickCharging, boolean powerSave, boolean low,
                                 int wifiLevel, int mobileLevel, int[] slotLevels, String mobileType,
                                 int fg, TrioSettings cfg, boolean clearWhenDone,
                                 boolean wifiConnected, int dataSlot, boolean chargingPaused, boolean radioMuted,
                                 float physicalScale, ChargeSpeed chargingSpeed) {
        drawInto(canvas,w,h,level,charging,quickCharging,powerSave,low,wifiLevel,mobileLevel,
                slotLevels,mobileType,fg,cfg,clearWhenDone,wifiConnected,dataSlot,chargingPaused,
                radioMuted,physicalScale,chargingSpeed,"6");
    }

    private static void drawInto(Canvas canvas, int w, int h, int level, boolean charging,
                                 boolean quickCharging, boolean powerSave, boolean low,
                                 int wifiLevel, int mobileLevel, int[] slotLevels, String mobileType,
                                 int fg, TrioSettings cfg, boolean clearWhenDone,
                                 boolean wifiConnected, int dataSlot, boolean chargingPaused, boolean radioMuted,
                                 float physicalScale, ChargeSpeed chargingSpeed, String wifiStandard) {
        drawInto(canvas,w,h,level,charging,quickCharging,powerSave,low,wifiLevel,mobileLevel,
                slotLevels,mobileType,fg,cfg,clearWhenDone,wifiConnected,dataSlot,chargingPaused,
                radioMuted,physicalScale,chargingSpeed,wifiStandard,true,null);
    }

    static void drawInto(Canvas canvas, int w, int h, int level, boolean charging,
                         boolean quickCharging, boolean powerSave, boolean low,
                         int wifiLevel, int mobileLevel, int[] slotLevels, String mobileType,
                         int fg, TrioSettings cfg, boolean clearWhenDone,
                         boolean wifiConnected, int dataSlot, boolean chargingPaused, boolean radioMuted,
                         float physicalScale, ChargeSpeed chargingSpeed, String wifiStandard,
                         boolean allowChargeFlow, ChargeMotion motion) {
        if (w <= 0 || h <= 0 || cfg == null) {
            return;
        }
        if (radioMuted) mobileType = "";
        if (chargingPaused) {
            // Keep the charging layout and bolt while power is paused.
            charging = true;
            quickCharging = false;
        }
        // Resolve what is on screen once, here, from the single rule source. The
        // layout methods below read positions off it instead of re-deriving the
        // switches themselves, which is what used to let the two arrangements
        // drift apart - and let the documentation drift from both.
        final TrioAppearance appearance = TrioAppearance.of(cfg);
        wifiStandard = cfg.showWifiStandard && wifiConnected && wifiLevel >= 0
                && wifiStandard != null ? wifiStandard : "";
        // Use the same route-aware decision for pixels and layout occupancy.
        final String shownType = appearance.visibleMobileType(mobileType, wifiConnected);
        // The capsule's length belongs to the frame: every horizontal quantity below reads it
        // through TrioGeometry, and setting it here - once, before anything is drawn - is what
        // keeps the outline, the fill, the cells and the hit boxes on one shape.
        TrioGeometry.setCapsuleLength(appearance.capsuleLength);
        // The transform is asked for rather than worked out here, because the
        // settings screen's tappable zones have to land on the very pixels this
        // drawing lands on. Two copies of the fit - one to draw with and one to
        // hit-test with - is precisely how a hot spot drifts off the thing it
        // names. See designTransform.
        int role = chargingPaused ? pausedColor(appearance, fg)
                : roleColor(appearance, level, charging, powerSave, low, fg, chargingSpeed);
        int boltColor = boltColor(appearance, chargingSpeed, fg, chargingPaused);
        float charge = charging ? 1f : 0f;
        if (motion != null) {
            motion.update(appearance, charging, chargingSpeed, chargingPaused, allowChargeFlow,
                    role, boltColor, System.nanoTime() / 1_000_000L);
            charge = motion.amount;
            role = motion.role;
            boltColor = motion.bolt;
        }
        boolean outside = appearance.boltMode == Prefs.BOLT_OUTSIDE && (charging || charge > 0f);
        final float[] transform = new float[3];
        if (!(physicalScale>0
                ? TrioSizing.transform(w,h,appearance,physicalScale,transform,outside)
                : designTransform(w,h,appearance,transform,outside))) {
            return;
        }
        final float scale = transform[0];
        // Both callers - the hooked view and the settings preview - come through
        // here, so this one line is enough to keep the loaded face in step with
        // the setting. The call is free when nothing changed; the load it may
        // trigger happens only on the frame a new path arrives, never per frame.
        setFont(appearance.fontPath);
        // The two arrangements have different ink extents, so each is fitted to
        // the host view with its own box.
        final boolean rect = appearance.rect;
        final boolean capsule = appearance.capsule;

        if (clearWhenDone) {
            // The native onDraw only clears the canvas on its non-legacy path
            // (MiuiBatteryMeterIconView.onDraw L543-544). On the legacy path it just
            // calls super.onDraw and returns, so the framework's battery drawable
            // would show through underneath the glyph. Clear unconditionally: our
            // glyph is the sole content of this view either way.
            canvas.drawColor(0, PorterDuff.Mode.CLEAR);
        }

        // Select both colors from the original status bar tint before replacing it.
        if (chargingPaused && appearance.pausedGrayAll) fg = role;
        final float flowPhase = allowChargeFlow && chargeFlowActive(cfg, level, charging, chargingPaused)
                ? chargeFlowPhase(System.nanoTime(), appearance.chargeFlowSpeed) : -1f;

        // A slot with no reading counts as absent, so a single-SIM device - or a
        // poll that has not answered yet - is not mistaken for a second SIM.
        final int[] slots = (slotLevels != null && slotLevels.length >= TrioState.SIM_SLOTS)
                ? slotLevels : null;
        final int sims = (slots == null) ? 0
                : (slots[0] >= 0 ? 1 : 0) + (slots[1] >= 0 ? 1 : 0);

        final int save = canvas.save();
        canvas.translate(transform[1], transform[2]);
        canvas.scale(scale, scale);

        if (capsule) {
            drawCapsuleLayout(canvas, level, charging, boltColor, wifiLevel, mobileLevel, shownType,
                    slots, sims, role, fg, appearance, wifiConnected, dataSlot, radioMuted, flowPhase, wifiStandard, charge);
        } else if (rect) {
            drawRectLayout(canvas, level, charging, boltColor, wifiLevel, mobileLevel,
                    DuoPolicy.automaticLevels(slots, dataSlot), sims, shownType, role, fg, appearance, radioMuted, wifiStandard);
        } else {
            drawRingLayout(canvas, level, charging, boltColor, wifiLevel, mobileLevel,
                    slots, dataSlot, sims, shownType, role, fg, appearance, wifiConnected, radioMuted, flowPhase, wifiStandard, charge);
        }

        if (outside) {
            float height = appearance.outsideHeight();
            float edge = appearance.outsideStart();
            float x = appearance.outsideEnd() - height * BOLT_ASPECT * .5f;
            drawChargeMark(canvas, edge + (x - edge) * charge,
                    (appearance.ring ? TrioGeometry.B_CY : boltY(appearance)) + appearance.batteryDy,
                    height * charge, boltColor);
        }
        canvas.restoreToCount(save);
    }

    /**
     * The ring arrangement.
     *
     * <p>The canvas is already scaled into the design space and positioned on the ink
     * box, so everything here is plain design-unit drawing.
     *
     * <p>Which piece goes where is not decided here - {@link TrioAppearance.Ring} has
     * already resolved the three slots. This method only draws.
     */
    private static void drawRingLayout(Canvas canvas, int level, boolean charging,
                                       int boltColor, int wifiLevel, int mobileLevel,
                                       int[] slotLevels, int dataSlot, int sims, String mobileType, int role,
                                       int fg, TrioAppearance a, boolean wifiConnected, boolean radioMuted, float flowPhase, String wifiStandard, float charge) {
        final TrioAppearance.Ring r = a.ring(level, charging, wifiLevel, mobileType, sims,
                wifiConnected);
        drawFreeRing(canvas, level, boltColor, wifiLevel, mobileLevel,
                slotLevels, dataSlot, mobileType, role, fg, a, r, radioMuted, flowPhase, wifiStandard, charge);
    }

    /** Explicit slots share the editor's thirds and fit ink on BOTH axes. */
    private static void drawFreeRing(Canvas c, int level, int boltColor, int wifiLevel,
                                     int mobileLevel, int[] levels, int dataSlot, String type, int role, int fg,
                                     TrioAppearance a, TrioAppearance.Ring r, boolean radioMuted, float flowPhase, String wifiStandard, float charge) {
        final float topOpening = ringOpeningDegrees(a,r,0,level,type);
        final float bottomOpening = ringOpeningDegrees(a,r,2,level,type);
        final float sweep = 360f-bottomOpening;
        final float gapStart = topOpening<=0f?0f:0.5f-topOpening/(2f*sweep);
        final float gapEnd = topOpening<=0f?0f:0.5f+topOpening/(2f*sweep);
        // A dedicated inline mark also needs its last few frames on unplug.
        boolean inline = r.inlineBolt || (a.boltMode == Prefs.BOLT_INLINE && r.valueInCentre);
        float mark = a.boltMode == Prefs.BOLT_CONTOUR || (a.boltMode == Prefs.BOLT_INLINE && !inline)
                ? contourHeight(a, charge) : 0f;
        float cut = contourCut(a, mark, charge, a.ringStroke);
        // Only cache the final flow silhouette. The cut changes on each entry frame.
        if (cut > 0f && charge < 1f) flowPhase = -1f;
        final int batterySave=c.save();c.translate(a.batteryDx,a.batteryDy);
        if (c instanceof ShadeLayer) {
            float radius = TrioGeometry.B_R;
            float unit = radius * (float) Math.PI / 360f;
            ((ShadeLayer) c).gaps(unit * topOpening, unit * bottomOpening,
                    radius * (float) Math.toRadians(cutAngle(cut, radius)));
        } else {
            drawBattery(c,flowPhase>=0?0:level,role,fg,a,gapStart,gapEnd,sweep,270f-sweep/2f,true,cut);
            ChargeFlowRenderer.draw(c,level,role,a,flowPhase,gapStart,gapEnd,sweep,270f-sweep/2f,cut);
        }
        float inset = contour(c, a, mark, charge, a.ringStroke, boltColor);
        c.restoreToCount(batterySave);
        for (int z = 0; z < 3; z++) {
            final int part = r.parts[z];
            if (part == Prefs.PART_NONE) continue;
            if (radioMuted && (part == Prefs.PART_MOBILE
                    || part == Prefs.PART_SIM_1 || part == Prefs.PART_SIM_2 || part == Prefs.PART_SIM_PAIR)) continue;
            final float cx = TrioGeometry.B_CX;
            final float cy = TrioGeometry.ZONE_CY[z];
            final float width = 78f - a.ringStroke;
            final float height = z == 0 ? TrioGeometry.DOT_BOX_TOP
                    : z == 1 ? TrioGeometry.DOT_BOX_CENTRE : TrioGeometry.DOT_BOX_BOTTOM;
            final int save = c.save();
            c.translate(cx+a.horizontalOffset(part), cy+a.verticalOffset(part));
            if (z == Prefs.ZONE_CENTRE && inset > 0f) {
                // Reserve the right edge for the mark while keeping the body centred in what remains.
                float span = 2f * TrioGeometry.B_R - a.ringStroke;
                float fit = Math.max(.1f, (span - inset) / span);
                c.translate(-inset * .5f, 0f);
                c.scale(fit, fit);
            }
            if (part == Prefs.PART_WIFI) {
                // The reference bounds include the default stroke. Extra thickness
                // must count before scaling, otherwise the arcs escape their slot.
                final float extra = Math.max(0f, a.arcStroke - TrioGeometry.W_STROKE);
                // The slot fit, then the user's own size inside it.
                final float room = a.splitMode == 1 && z != 1
                        ? Math.min(width, TrioGeometry.splitOpeningWidth(a,z)) : width;
                final float scale = Math.min(room / (TrioGeometry.W_INK_W + extra),
                        height / (TrioGeometry.W_INK_H + extra)) * a.wifiScaleFactor();
                final float wifiCy = a.splitMode == 1
                        ? alignedY(a,z,(TrioGeometry.W_INK_H+extra)*scale/2) : cy;
                c.translate(0, wifiCy-cy);
                c.scale(scale, scale);
                c.translate(-TrioGeometry.W_CX, -TrioGeometry.W_INK_CY);
                // Fit only the badge in the lower-right corner. Arc transforms are unchanged.
                final float radius = z == 1
                        ? (TrioGeometry.B_R-a.ringStroke/2f-1.5f)/scale : Float.POSITIVE_INFINITY;
                final float right = (TrioGeometry.INK_X+TrioGeometry.INK_W-cx-1f)/scale;
                final float bottom = (TrioGeometry.INK_Y+TrioGeometry.INK_H-wifiCy-1f)/scale;
                drawWifiArcs(c,wifiLevel,fg,a,wifiStandard,radius,
                        (wifiCy-TrioGeometry.B_CY)/scale,right,bottom);
            } else if (part == Prefs.PART_BOLT) {
                // The bolt is fitted to its slot, then multiplied by the user's size. The
                // product is NOT re-clamped to the slot: a user asking for a bigger bolt
                // wants it bigger, and the slot is a third of the ring rather than a hard
                // edge. Only the ink centre stays pinned, so growing is symmetric.
                final float fit = Math.min(width / 15f, height / TrioGeometry.BOLT_INK_H);
                final float scale = fit * a.boltScaleFactor();
                if(a.splitMode==1)c.translate(0,alignedY(a,z,TrioGeometry.BOLT_INK_H*scale/2)-cy);
                c.scale(scale, scale);
                c.translate(-TrioGeometry.BOLT_CX_REF, -TrioGeometry.BOLT_INK_CY);
                FILL.setColor(boltColor);
                c.drawPath(BOLT, FILL);
            } else if (a.duoBars && z == Prefs.ZONE_CENTRE && part == Prefs.PART_MOBILE) {
                final int primary = DuoPolicy.primarySlot(dataSlot, levels);
                final int bars = primary < 0 ? mobileLevel : levels[primary];
                final int dots = primary < 0 || a.dataSimOnly ? -1 : levels[1 - primary];
                // Mirror the existing stack so the tallest bar is on the left.
                final float scale = a.signalIconScaleFactor();
                c.scale(-scale, scale);
                c.translate(-width / 2f, -height / 2f);
                drawStack(c, width, height, bars, dots, fg, a, 0f, 0f,
                        c instanceof ShadeLayer ? (ShadeLayer)c : null, Math.max(0, primary), 0, 0);
            } else if (part == Prefs.PART_SIM_PAIR) {
                drawSimPairRing(c, levels, z,
                        4f * a.dotScaleFactor(), fg, a);
            } else if (part == Prefs.PART_MOBILE
                    || part == Prefs.PART_SIM_1 || part == Prefs.PART_SIM_2) {
                // All three are the same drawing: one row of four level beads. They
                // differ only in which reading feeds them - PART_MOBILE is the aggregate
                // meter, the two SIM parts are the individual cards.
                //
                // The row is drawn by ONE routine regardless of which part it is, and
                // that routine already shapes itself by the third it sits in: beads
                // threaded onto the ring's opening at the top and bottom, a compact
                // horizontal row in the middle. Drawing PART_MOBILE through a separate
                // straight-line path was what made "move the signal to the top" turn
                // into a flat row inside a round ring.
                final int rowLevel = part == Prefs.PART_MOBILE
                        ? mobileLevel
                        : (levels == null ? -1 : levels[part == Prefs.PART_SIM_1 ? 0 : 1]);
                final int active = rowLevel < 0 ? 0 : Math.min(4, rowLevel);
                // The user's size multiplies the reference bead; the opening's room still
                // caps it, so a large setting stops growing rather than overrunning the
                // arc's caps. See TrioGeometry.arcRowDotR's four-argument form.
                float radius=TrioGeometry.arcRowDotR(z,a.ringStroke,width,a.dotScaleFactor());
                float[] bounds=TrioGeometry.signalRowBounds(z,a);
                float low=bounds[1]-cy,high=bounds[3]-cy,mid=(low+high)/2;
                float scale=a.signalIconScaleFactor();
                if(a.splitMode==1)c.translate(0,alignedY(a,z,(high-low)*scale/2)-cy-mid);
                c.translate(0,mid);c.scale(scale,scale);c.translate(0,-mid);
                drawArcDotRow(c, signalSlot(part, DuoPolicy.primarySlot(dataSlot, levels)), active, z, radius, fg, a);
            } else {
                final String text = part == Prefs.PART_VALUE ? String.valueOf(level)
                        : part == Prefs.PART_TYPE ? type
                        : part == Prefs.PART_MEMORY ? memoryText()
                        : TrioState.sClockText;
                if (text != null && !text.isEmpty()) {
                    final float requested = ringReadingSize(a, part, z);
                    applyWeight(readingWeight(a, part));
                    TEXT.setTextSize(requested);
                    // Type is fitted to the THIRD it sits in, not to the small
                    // placement box that positions a drawn figure (28/44/20 units).
                    //
                    // The height term measures the INK, not ascent + descent. That
                    // distinction is the whole bug the size setting had: the metrics
                    // reserve leading above the capitals and below the descenders that
                    // a reading never draws - at 36pt they are 45 units against 26.3
                    // units of actual ink - so dividing by them capped every line at
                    // about 58% of the room it really had, and the bottom third came
                    // out around a third of the size asked for.
                    final int suffixScale = part == Prefs.PART_TYPE ? a.typeSuffixScale : 100;
                    boolean inlineValue = inline && charge > 0f && z == Prefs.ZONE_CENTRE && part == Prefs.PART_VALUE;
                    float fitted = z == Prefs.ZONE_CENTRE && part != Prefs.PART_MEMORY && requested > 44f
                            ? fitLargeCentre(c, text, requested, suffixScale, a, r.parts, inlineValue)
                            : ringTextSize(text, requested, z, a.ringStroke, suffixScale, r.parts);
                    if (a.splitMode == 1 && z != 1) {
                        fitted = fitSplitText(text, fitted, TrioGeometry.splitOpeningWidth(a,z), suffixScale);
                    }
                    // Centred in the band, and on its INK rather than its metrics: the
                    // metrics reserve leading above the capitals that a digits-only
                    // string never draws, so a metrics-centred line sits high enough to
                    // touch the arc it was fitted to clear.
                    //
                    // The canvas is already translated to the zone's centre by the
                    // caller, so what the baseline helper wants is that local centre -
                    // 0 - not an absolute design-space y.
                    final float slotCentre = a.splitMode==1
                            ? alignedY(a,z,textInkHeight(text,fitted)/2)-cy
                            : TrioGeometry.zoneTextCy(z,a.ringStroke)-cy;
                    if (inlineValue) {
                        float ink = textInkHeight(text, fitted);
                        float groupHeight = Math.max(ink, ink * .85f * a.boltScaleFactor() * charge);
                        float heightLimit = TrioGeometry.zoneTextRoomH(z, r.parts);
                        float room = TrioGeometry.zoneTextRoomW(z, a.ringStroke, Math.min(heightLimit, groupHeight));
                        drawChargeGroup(c, text, fitted, 0f, slotCentre, room,
                                heightLimit, SlotAlign.CENTRE, fg, boltColor, a, charge);
                        c.restoreToCount(save);
                        continue;
                    }
                    final float baseline = inkCentredBaseline(text, fitted, slotCentre);
                    if (part == Prefs.PART_TYPE) drawType(c, text, 0f, baseline, fitted, fg, a);
                    else {
                        TEXT.setTextAlign(Paint.Align.CENTER);
                        TEXT.setTextSize(fitted);
                        TEXT.setColor(fg);
                        if (part == Prefs.PART_VALUE) drawLevel(c, text, 0f, baseline);
                        else c.drawText(text, 0f, baseline, TEXT);
                    }
                }
            }
            c.restoreToCount(save);
        }
    }

    /** Measured circle openings, shared by drawing and preview hit testing. */
    static float ringOpeningDegrees(TrioAppearance a,TrioAppearance.Ring ring,int zone,
                                    int level,String type) {
        if(zone!=0 && zone!=2) return 0f;
        final int part=ring.parts[zone];
        if(part==Prefs.PART_NONE) return 0f;
        if(a.splitMode==1) return TrioGeometry.ringOpeningDegrees(part);
        final float reach,edgeY;
        if(part==Prefs.PART_BOLT) {
            final float height=zone==0?TrioGeometry.DOT_BOX_TOP:TrioGeometry.DOT_BOX_BOTTOM;
            final float scale=Math.min((78f-a.ringStroke)/15f,height/TrioGeometry.BOLT_INK_H)
                    *a.boltScaleFactor();
            reach=Math.max(TrioGeometry.BOLT_CX_REF-BOLT_BOUNDS.left,
                    BOLT_BOUNDS.right-TrioGeometry.BOLT_CX_REF)*scale;
            edgeY=TrioGeometry.ZONE_CY[zone]+((zone==0?BOLT_BOUNDS.bottom:BOLT_BOUNDS.top)
                    -TrioGeometry.BOLT_INK_CY)*scale;
        } else if(part==Prefs.PART_VALUE || part==Prefs.PART_MEMORY
                || part==Prefs.PART_TYPE || part==Prefs.PART_CLOCK) {
            final String text=part==Prefs.PART_VALUE?String.valueOf(level)
                    :part==Prefs.PART_MEMORY?memoryText()
                    :part==Prefs.PART_TYPE?type:TrioState.sClockText;
            if(text==null || text.isEmpty()) return 0f;
            applyWeight(readingWeight(a, part));
            final float requested = ringReadingSize(a, part, zone);
            final int suffix=part==Prefs.PART_TYPE?a.typeSuffixScale:100;
            final float size=ringTextSize(text,requested,zone,a.ringStroke,suffix,ring.parts);
            reach=centredTextReach(text,size,suffix);
            final float halfHeight=textInkHeight(text,size)/2f;
            edgeY=TrioGeometry.zoneTextCy(zone,a.ringStroke)+(zone==0?halfHeight:-halfHeight);
        } else {
            // Signal rows keep their angular bead spacing; Wi-Fi keeps its existing slot.
            return TrioGeometry.ringOpeningDegrees(part);
        }
        // The round cap reaches half a stroke into the mouth. Keep two design units
        // of visible clearance at the actual ink edge, including font overhang.
        final float clearance=a.ringStroke/2f+2f;
        final double horizontal=Math.asin(Math.min(1f,(Math.max(0f,reach)+clearance)/TrioGeometry.B_R));
        final float edgeDistance=zone==0?TrioGeometry.B_CY-edgeY-clearance
                :edgeY-clearance-TrioGeometry.B_CY;
        final double vertical=Math.acos(Math.max(-1f,Math.min(1f,edgeDistance/TrioGeometry.B_R)));
        return (float)Math.toDegrees(2.0*Math.min(horizontal,vertical));
    }

    /** A column must fit the advance and the ink on both sides of the text anchor. */
    private static float textFitWidth(String text, float size, int suffixScale) {
        float advance = measureType(text, size, suffixScale);
        return Math.max(advance, 2f * centredTextReach(text, size, suffixScale, advance));
    }

    private static float centredTextReach(String text, float size, int suffixScale) {
        return centredTextReach(text, size, suffixScale, measureType(text, size, suffixScale));
    }

    private static float centredTextReach(String text, float size, int suffixScale, float advance) {
        final float left=-advance/2f;
        if(!TrioGeometry.hasShrunkSuffix(text,suffixScale)) {
            TEXT.setTextSize(size);
            TEXT.getTextBounds(text,0,text.length(),TEXT_INK);
            return Math.max(-left-TEXT_INK.left,left+TEXT_INK.right);
        }
        final String base=TrioGeometry.typeBase(text);
        final String suffix=String.valueOf(TrioGeometry.TYPE_SUFFIX);
        TEXT.setTextSize(size);
        final float baseAdvance=TEXT.measureText(base);
        TEXT.getTextBounds(base,0,base.length(),TEXT_INK);
        float min=left+TEXT_INK.left,max=left+TEXT_INK.right;
        TEXT.setTextSize(size*suffixScale/100f);
        TEXT.getTextBounds(suffix,0,suffix.length(),TEXT_INK);
        min=Math.min(min,left+baseAdvance+TEXT_INK.left);
        max=Math.max(max,left+baseAdvance+TEXT_INK.right);
        TEXT.setTextSize(size);
        return Math.max(-min,max);
    }

    /** Advance width alone misses asymmetric glyph overhang at a centred opening. */
    private static float fitSplitText(String text,float requested,float room,int suffixScale) {
        float size=fitSize(text,requested,room,suffixScale);
        if (TrioGeometry.hasShrunkSuffix(text,suffixScale)) return size;
        for (int pass=0;pass<8;pass++) {
            TEXT.setTextSize(size);
            float advance=TEXT.measureText(text);
            TEXT.getTextBounds(text,0,text.length(),TEXT_INK);
            float reach=Math.max(advance/2f-TEXT_INK.left,TEXT_INK.right-advance/2f);
            if (reach*2<=room || reach<=0) break;
            size*=Math.max(.01f,room-1f)/(reach*2);
        }
        return size;
    }

    private static float alignedY(TrioAppearance a,int zone,float halfHeight) {
        float top=TrioGeometry.sideTop(a),bottom=TrioGeometry.sideBottom(a);
        return zone==0 ? top+halfHeight : zone==2 ? bottom-halfHeight : (top+bottom)/2;
    }

    /**
     * HyperDuo 1.8 centre fit. A two-digit level or a long label may grow taller
     * after it fills the chord. Keep the scale local to this cell; the inline
     * group fits the digits and bolt together without stretching the bolt.
     */
    private static float fitLargeCentre(Canvas c, String text, float requested, int suffix,
                                        TrioAppearance a, int[] parts, boolean inline) {
        final boolean value = parts[1] == Prefs.PART_VALUE;
        final float minAspect = inline ? 1f : value ? (text.length() == 2 ? .8f : 1f)
                : Math.max(.72f, 44f / requested);
        final float cy = TrioGeometry.zoneTextCy(1, a.ringStroke);
        float room = TrioGeometry.zoneTextRoomH(1, parts);
        if (!value) {
            room = Math.min(room, TrioGeometry.ZONE_CUT_BOTTOM - TrioGeometry.ZONE_CUT_TOP - 2f);
        } else if (!inline && a.splitMode == 0) {
            // A single row of dots follows the outline and leaves more space
            // than a full band. Paired rows and split arcs have their own bounds.
            room = TrioGeometry.zoneTextRoomH(1);
            for (int z = 0; z <= 2; z += 2) {
                int part = parts[z];
                if (part == Prefs.PART_NONE) continue;
                float edge = z == 0 ? TrioGeometry.ZONE_CUT_TOP : TrioGeometry.ZONE_CUT_BOTTOM;
                if (Prefs.isSignalRow(part) && part != Prefs.PART_SIM_PAIR) {
                    float[] row = TrioGeometry.signalRowBounds(z, a);
                    float half = (row[3] - row[1]) * a.signalIconScaleFactor() * .5f;
                    edge = (row[1] + row[3]) * .5f + (z == 0 ? half : -half) + a.verticalOffset(part);
                }
                float free = (z == 0 ? cy - edge : edge - cy) - 2.5f;
                // Manual offsets may deliberately put a row across the centre.
                // Do not make the digits disappear when there is no free band.
                room = Math.min(room, Math.max(TrioGeometry.zoneTextRoomH(1, parts), 2f * free));
            }
        }
        // Solve (halfWidth*s)^2 + (offset + halfHeight*s)^2 <= radius^2,
        // then remeasure at the chosen size for font hinting and ink overhang.
        final float offset = Math.abs(cy - TrioGeometry.B_CY);
        final float radius = TrioGeometry.B_R - a.ringStroke * .5f - 1.5f;
        final float halfH = Math.max(1f, textInkHeight(text, 256f)) / 512f;
        final float halfW = centredTextReach(text, 256f, suffix) * minAspect / 256f;
        final float sum = halfW * halfW + halfH * halfH;
        final float cap = ((float) Math.sqrt(sum * radius * radius - halfW * halfW * offset * offset)
                - halfH * offset) / sum;
        float size = Math.min(requested, Math.min(Math.max(1f, room) / (2f * halfH), cap));
        for (int pass = 0; pass < 4; pass++) {
            float ink = Math.max(1f, textInkHeight(text, size));
            float edge = offset + ink * .5f;
            float chord = (float) Math.sqrt(Math.max(0f, radius * radius - edge * edge));
            float aspect = chord / Math.max(1f, centredTextReach(text, size, suffix));
            if (ink <= room && aspect >= minAspect) {
                if (aspect < 1f) c.scale(aspect, 1f);
                break;
            }
            size *= Math.max(.1f, Math.min(room / ink, aspect / minAspect)) * .99f;
        }
        return size;
    }

    private static float ringTextSize(String text, float requested, int zone, int stroke, int suffixScale,
                                      int[] parts) {
        final float ink = Math.max(1f, textInkHeight(text, requested));
        final float heightLimit = requested * TrioGeometry.zoneTextRoomH(zone, parts) / ink;
        float fitted = heightLimit;
        for (int pass = 0; pass < 4; pass++) {
            float inkH = Math.max(1f, textInkHeight(text, fitted));
            float next = Math.min(heightLimit, fitSize(text, requested,
                    TrioGeometry.zoneTextRoomW(zone, stroke, inkH), suffixScale));
            if (Math.abs(next - fitted) < 0.05f) return next;
            fitted = next;
        }
        return fitted;
    }

    /**
     * One card's four level dots, laid along the ring's own curve.
     *
     * <p>Drawn on the arc that passes through the slot, concentric with the battery
     * ring, rather than on a horizontal line. The shipped level dots already bend
     * ({@link TrioGeometry#DOTS} is 104.2, 111.2, 111.7, 105.8 - lowest in the
     * middle), and a placed card that drew a straight row would read as a foreign
     * shape inside a round glyph.
     *
     * <p>Which way the curve bends depends on where the third sits. A row in the
     * bottom third belongs to the ring's lower opening and bows <em>downward</em>,
     * matching {@code DOTS}; a row in the top third belongs to the 12 o'clock
     * opening and bows the other way, so it stays concentric instead of dipping
     * toward the ring centre. The middle third has no opening of its own, so its row
     * follows the ring's side curvature and bows toward the centre.
     *
     * <p>The sagitta is derived from the arc's radius rather than picked: for a chord
     * of half-width {@code w} on a circle of radius {@code R}, the rise is
     * {@code R - sqrt(R^2 - w^2)}. That way the row is always a genuine arc - widen
     * it and it bends more, shrink it and it flattens - exactly as a real slice of
     * the ring would.
     *
     * @param active   how many of the four dots are lit, 0..4
     * @param zone     {@code 0} top, {@code 1} middle, {@code 2} bottom
     * @param radius   dot radius, already fitted to the slot
     */
    /** Physical order stays fixed across data-SIM changes; unknown/absent slots draw no row. */
    private static void drawSimPairRing(Canvas c, int[] levels, int zone, float radius,
                                       int fg, TrioAppearance a) {
        float pitch = a.simStackPitch(radius);
        float y = zone == 0 ? 12f + pitch/2 : zone == 2 ? 108f - pitch/2 : TrioGeometry.B_CY;
        if(a.splitMode==1) {
            float low=Float.MAX_VALUE,high=-Float.MAX_VALUE;
            boolean one=a.showSim1 && levels!=null && levels.length>0 && levels[0]>=0;
            boolean two=a.showSim2 && levels!=null && levels.length>1 && levels[1]>=0;
            for(int slot=0;slot<2;slot++) {
                if(!(slot==0?one:two))continue;
                int row=a.pairReverse==1?1-slot:slot;
                float dy=one&&two || a.pairSingle==1 ? (row-.5f)*pitch : 0;
                for(int dot=0;dot<4;dot++) {
                    float bend=a.simDotBend(dot);
                    low=Math.min(low,dy+bend-radius);high=Math.max(high,dy+bend+radius);
                }
            }
            if(low!=Float.MAX_VALUE)y=alignedY(a,zone,(high-low)*a.signalIconScaleFactor()/2)-(high+low)*a.signalIconScaleFactor()/2;
        }
        drawPair(c, levels, 0, y - TrioGeometry.ZONE_CY[zone], radius, fg, a);
    }

    /** All positions use the same local geometry; SIM identity never follows data SIM. */
    private static void drawPair(Canvas c, int[] levels, float cx, float cy, float radius,
                                 int fg, TrioAppearance a) {
        boolean one = a.showSim1 && levels != null && levels.length > 0 && levels[0] >= 0;
        boolean two = a.showSim2 && levels != null && levels.length > 1 && levels[1] >= 0;
        float scale=a.signalIconScaleFactor();
        float pitch = a.simStackPitch(radius);
        for (int slot=0; slot<2; slot++) {
            if (!(slot == 0 ? one : two)) continue;
            int row = a.pairReverse == 1 ? 1-slot : slot;
            float dy = one && two || a.pairSingle == 1 ? (row-.5f)*pitch : 0;
            for (int dot=0; dot<4; dot++) {
                float bend=a.simDotBend(dot);
                FILL.setColor(dot < Math.min(4,levels[slot]) ? fg : withAlpha(fg,a.signalTrackAlpha));
                dot(c, slot, dot, cx+a.pairX+(dot-1.5f)*12f*a.pairPitch/100f*scale,
                        cy+a.pairY+(dy+bend)*scale, radius*scale, dot < levels[slot]);
            }
        }
    }

    private static int signalSlot(int part, int automatic) {
        return part == Prefs.PART_SIM_1 ? 0 : part == Prefs.PART_SIM_2 ? 1 : Math.max(0, automatic);
    }

    private static void dot(Canvas c, int slot, int i, float x, float y, float r, boolean lit) {
        if (!(c instanceof ShadeLayer) || !((ShadeLayer)c).mark(slot, i, x, y, r, r, lit))
            c.drawCircle(x, y, r, FILL);
    }

    private static void drawArcDotRow(Canvas c, int slot, int active, int zone, float radius,
                                      int fg, TrioAppearance a) {
        final int inactive = withAlpha(fg, a.signalTrackAlpha);
        if (zone == 1) {
            // The middle third is not a notch: the ring runs past it on both sides, so
            // there is no bare arc to thread beads onto. It keeps the row it has always
            // had - four dots in a horizontal line, centred in the slot.
            final float step = radius * 3f;
            for (int dot = 0; dot < 4; dot++) {
                FILL.setColor(dot < active ? fg : inactive);
                dot(c, slot, dot, (dot - 1.5f) * step, 0f, radius, dot < active);
            }
            return;
        }
        // In the top and bottom thirds the dots are threaded onto the arc's own centre
        // line, inside the notch where the ring carries no ink - so a bead as thick as
        // the ring reads as the outline cut into segments. Positioning them inside the
        // glyph instead was the earlier mistake: it made the dots shrink as the stroke
        // grew, which is backwards.
        //
        // Placed in the RING's frame, then converted back into this zone's local space
        // (the caller has already translated to (B_CX, ZONE_CY[z])).
        final float rho = TrioGeometry.B_R;
        // The bare arc this row sits in: the 12 o'clock notch above, the ring's own
        // opening below. Both are GAP_WIDTH_DEG wide.
        final float openingRad = (float) Math.toRadians(TrioGeometry.GAP_WIDTH_DEG);
        // Angular inset for the arc's cap plus the end bead's own radius, and a further
        // unit so the two antialiased edges do not meet.
        final float inset = (radius + a.ringStroke * 0.5f + 1f) / rho;
        final float halfAngle = Math.max(0f, openingRad * 0.5f - inset);
        // The row keeps its own span and does NOT grow with the opening: the notch is
        // deliberately wider than the four beads need, so the arc's ends stand clear of
        // them. Spreading the beads to fill whatever the opening allows would cancel
        // that - the further the ends moved, the further the beads would follow, and the
        // clearance would never change.
        //
        // BEAD_SPAN_DEG is the span the four beads occupy, independent of the notch.
        final float beadHalfAngle = (float) Math.toRadians(TrioGeometry.BEAD_SPAN_DEG * 0.5f);
        final float halfCentreAngle = Math.min(halfAngle, beadHalfAngle);
        for (int dot = 0; dot < 4; dot++) {
            final float t = (dot - 1.5f) / 1.5f;
            final float angle = t * halfCentreAngle;
            // Top third: the notch straddles 12 o'clock, above the ring centre.
            // Bottom third: the opening straddles 6 o'clock, below it.
            final float sign = zone == 2 ? 1f : -1f;
            final float ringX = TrioGeometry.B_CX + rho * (float) Math.sin(angle);
            final float ringY = TrioGeometry.B_CY + sign * rho * (float) Math.cos(angle);
            FILL.setColor(dot < active ? fg : inactive);
            dot(c, slot, dot, ringX - TrioGeometry.B_CX,
                    ringY - TrioGeometry.ZONE_CY[zone], radius, dot < active);
        }
    }

    /**
     * The rectangular arrangement: two columns of four level dots, the top slot
     * between them, the enlarged percentage below that, and the battery bar
     * across the bottom.
     *
     * <p>Draw order is back to front and does not depend on which slot is used,
     * because none of the pieces overlap: the bar and the dots are the frame, and
     * the value never reaches either.
     *
     * <p>This arrangement has no notch and no ring centre, so the centring switch
     * means nothing here - and {@link TrioAppearance} already says so, which is
     * what lets the settings screen explain the switch's scope instead of
     * silently ignoring it.
     */
    private static void drawRectLayout(Canvas canvas, int level, boolean charging,
                                       int boltColor, int wifiLevel, int mobileLevel,
                                       int[] slotLevels, int sims, String mobileType, int role,
                                       int fg, TrioAppearance a, boolean radioMuted, String wifiStandard) {
        final TrioAppearance.Rect r = a.rect(level, charging, wifiLevel, mobileType, sims);
        if (r.dots && !radioMuted) {
            drawRectDots(canvas, mobileLevel, slotLevels, r.dual, fg, a);
        }
        drawRectBatteryBar(canvas, level, role, fg, a);

        // One slot at the top, and only one thing in it. The bolt outranks the
        // arcs exactly as it does in the ring arrangement, and the arcs outrank
        // the network type, which shares that slot rather than claiming a second
        // line of its own.
        if (r.bolt) {
            drawRectBolt(canvas, boltColor, a);
        } else if (r.wifi) {
            drawRectWifi(canvas, wifiLevel, fg, a, wifiStandard);
        } else if (r.type) {
            drawRectType(canvas, mobileType, fg, a);
        }

        if (r.value) {
            drawRectValue(canvas, level, fg, a);
        }
    }

    // ---------------------------------------------------------- capsule layout

    /**
     * The capsule arrangement: a stadium outline that <em>is</em> the battery
     * gauge, broken at 12 and 6 o'clock by two four-dot rows, with the time on
     * the left inside and the percentage, the arcs or the bolt on the right.
     *
     * <p>The order of the two outline passes is the whole design. The track is
     * drawn first, in full, in the track colour; then the charged part is drawn
     * over it in the role colour, covering the fraction of the outline's length
     * the level asks for. That is what reads as one line filling up rather than as
     * two lines meeting.
     *
     * <p>Both passes cut their gap at the dot rows, so the outline is drawn as the
     * two open runs it actually is and the two passes align exactly.
     *
     * <p>Nothing here competes for space the way the ring's notch does: the
     * interior is a fixed two-slot strip, so {@code valueCentred} has nothing to
     * move and the readings simply sit side by side.
     */
    private static void drawCapsuleLayout(Canvas canvas, int level, boolean charging,
                                          int boltColor, int wifiLevel, int mobileLevel, String mobileType,
                                          int[] slotLevels, int sims, int role, int fg,
                                          TrioAppearance a, boolean wifiConnected, int dataSlot, boolean radioMuted, float flowPhase, String wifiStandard, float charge) {
        final float stroke = a.ringStroke * TrioGeometry.CAP_STROKE_RATIO;
        final TrioAppearance.Capsule cap =
                a.capsule(level, charging, wifiLevel, mobileType, sims, wifiConnected);

        // The track first, in full, then the charged part over it. `level < 0` is
        // "no reading yet" and fills nothing: painting a whole outline would claim
        // a full battery on a device that had simply not answered.
        STROKE.setStrokeWidth(stroke);
        STROKE.setStyle(Paint.Style.STROKE);
        // One reach per opening, because the two openings no longer necessarily hold the
        // same thing: a dot row is only as wide as its four beads, a reading is as wide as
        // its own ink. The outline is cut back by whichever is there, so a reading sits in a
        // gap the stroke does not run through - which is what makes it legible rather than
        // lost against the line it was drawn over.
        final float topReach = openingReach(cap, TrioZones.Zone.TOP, stroke, level, mobileType, a, wifiStandard);
        final float bottomReach =
                openingReach(cap, TrioZones.Zone.BOTTOM, stroke, level, mobileType, a, wifiStandard);
        boolean inline = a.boltMode == Prefs.BOLT_INLINE
                && (cap.parts[TrioZones.Zone.LEFT.ordinal()] == Prefs.PART_VALUE
                    || cap.parts[Prefs.ZONE_CENTRE] == Prefs.PART_VALUE
                    || cap.parts[Prefs.ZONE_CAPSULE_MIDDLE] == Prefs.PART_VALUE);
        float mark = a.boltMode == Prefs.BOLT_CONTOUR || (a.boltMode == Prefs.BOLT_INLINE && !inline)
                ? contourHeight(a, charge) : 0f;
        float cut = contourCut(a, mark, charge, stroke);
        if (cut > 0f && charge < 1f) flowPhase = -1f;
        final int batterySave=canvas.save();canvas.translate(a.batteryDx,a.batteryDy);
        if (canvas instanceof ShadeLayer) {
            float radius = TrioGeometry.CAP_RADIUS;
            ((ShadeLayer) canvas).gaps(topReach, bottomReach, radius * (float) Math.toRadians(cutAngle(cut, radius)));
        } else {
            buildCapsuleOutline(CAPSULE, topReach, bottomReach, 100, cut);
            STROKE.setColor(withAlpha(fg, a.trackAlpha));
            canvas.drawPath(CAPSULE, STROKE);

            if (level > 0 && flowPhase < 0) {
                STROKE.setColor(role);
                if (level < 100) buildCapsuleOutline(CAPSULE, topReach, bottomReach, level, cut);
                canvas.drawPath(CAPSULE, STROKE);
            }

            ChargeFlowRenderer.draw(canvas,level,role,a,flowPhase,topReach,bottomReach,0,0,cut);
        }
        float inset = Math.max(0f, contour(canvas, a, mark, charge, stroke, boltColor)
                - TrioGeometry.capTextInset());
        canvas.restoreToCount(batterySave);
        if (cap.dots && !radioMuted) {
            drawCapsuleDots(canvas, mobileLevel, slotLevels, cap.dual, stroke, fg, a, cap, dataSlot);
        }

        drawCapsuleCell(canvas, stroke, TrioZones.Zone.TOP, cap, level, boltColor,
                wifiLevel, mobileType, fg, a, wifiStandard, 0f);
        drawCapsuleCell(canvas, stroke, TrioZones.Zone.BOTTOM, cap, level, boltColor,
                wifiLevel, mobileType, fg, a, wifiStandard, 0f);

        // Only the body needs to clear the side mark. Keep the opening rows fixed.
        int bodySave = canvas.save();
        if (inset > 0f) {
            float span = TrioGeometry.capTextRight(stroke) - TrioGeometry.capTextLeft(stroke);
            float fit = Math.max(.1f, (span - inset) / span);
            canvas.translate(TrioGeometry.capTextLeft(stroke), TrioGeometry.capInteriorCy(stroke));
            canvas.scale(fit, fit);
            canvas.translate(-TrioGeometry.capTextLeft(stroke), -TrioGeometry.capInteriorCy(stroke));
        }
        float inlineAmount = inline ? charge : 0f;
        if (a.capsuleColumns == 3 || a.capsuleCentered) {
            drawCapsuleColumns(canvas, stroke, cap, level, boltColor, wifiLevel,
                    mobileType, slotLevels, fg, a, wifiStandard, radioMuted, inlineAmount);
            canvas.restoreToCount(bodySave);
            return;
        }
        drawCapsuleCell(canvas, stroke, TrioZones.Zone.CENTRE, cap, level, boltColor,
                wifiLevel, mobileType, fg, a, wifiStandard, inlineAmount);
        if (!radioMuted && cap.dotParts[TrioZones.Zone.CENTRE.ordinal()] == Prefs.PART_SIM_PAIR) {
            drawPair(canvas, slotLevels, TrioGeometry.capPairCx(stroke,a) + a.capsuleRightDx,
                    TrioGeometry.capInteriorCy(stroke) + a.capsuleRightDy,
                    4f * a.dotScaleFactor(), fg, a);
        }

        // Drawn AFTER the three cells on purpose: the left column and the interior can
        // both hold a reading now, and painting the column last is what keeps a wide
        // piece (the arcs) from being covered by the interior's own ink.
        drawCapsuleLeft(canvas, stroke, cap, level, boltColor, wifiLevel, mobileLevel,
                slotLevels, mobileType, fg, a, wifiStandard, inlineAmount);
        canvas.restoreToCount(bodySave);
    }

    // Use the resolved body slots, so a lone reading recentres when its neighbour
    // disappears. Top and bottom openings do not count as occupied body cells.
    private static int bodyColumns(TrioAppearance a, TrioAppearance.Capsule cap) {
        if (a.capsuleColumns == 3) return 3;
        int left = TrioZones.Zone.LEFT.ordinal(), right = Prefs.ZONE_CENTRE;
        boolean hasLeft = cap.parts[left] != Prefs.PART_NONE || cap.dotParts[left] == Prefs.PART_SIM_PAIR;
        boolean hasRight = cap.parts[right] != Prefs.PART_NONE || cap.dotParts[right] == Prefs.PART_SIM_PAIR;
        return hasLeft && hasRight ? 2 : 1;
    }

    private static float cellWidth(float stroke, int columns) {
        if (columns == 3) return TrioGeometry.capColumnWidth(stroke);
        float span = TrioGeometry.capTextRight(stroke) - TrioGeometry.capTextLeft(stroke);
        return columns == 1 ? span : (span - TrioGeometry.CAP_TEXT_GAP) / 2f;
    }

    private static float cellCentre(float stroke, int columns, int column) {
        if (columns == 3) return TrioGeometry.capColumnCentre(stroke, column);
        float half = cellWidth(stroke, columns) / 2f;
        return column == 0 ? TrioGeometry.capTextLeft(stroke) + half : TrioGeometry.capTextRight(stroke) - half;
    }

    private static void drawCapsuleColumns(Canvas c, float stroke, TrioAppearance.Capsule cap,
            int level, int boltColor, int wifiLevel, String type, int[] slotLevels, int fg,
            TrioAppearance a, String standard, boolean radioMuted, float inlineAmount) {
        int columns = bodyColumns(a, cap);
        float width = cellWidth(stroke, columns);
        for (int column = 0; column < 3; column++) {
            if (column == 1 && columns != 3) continue;
            int zone = column == 0 ? TrioZones.Zone.LEFT.ordinal()
                    : column == 1 ? TrioZones.Zone.MIDDLE.ordinal() : TrioZones.Zone.CENTRE.ordinal();
            int part = cap.parts[zone];
            float dx = column == 0 ? a.capsuleLeftDx : column == 2 ? a.capsuleRightDx : 0;
            float dy = column == 0 ? a.capsuleLeftDy : column == 2 ? a.capsuleRightDy : 0;
            float cx = cellCentre(stroke, columns, column) + dx;
            float cy = TrioGeometry.capInteriorCy(stroke) + dy;
            if (cap.dotParts[zone] == Prefs.PART_SIM_PAIR && !radioMuted) {
                float scale = Math.min(1f, width / (2f * TrioGeometry.capPairHalfWidth(a)));
                int save = c.save();
                c.translate(cx, cy);c.scale(scale, scale);
                drawPair(c, slotLevels, 0, 0, 4f * a.dotScaleFactor(), fg, a);
                c.restoreToCount(save);
            }
            switch (part) {
                case Prefs.PART_CLOCK:
                    drawCapsuleTime(c, stroke, fg, a, cx, cy, -1, SlotAlign.CENTRE, width);break;
                case Prefs.PART_VALUE:
                    drawCapsuleValue(c, stroke, level, fg, a, cx, cy, -1, SlotAlign.CENTRE, width, boltColor, inlineAmount);break;
                case Prefs.PART_MEMORY:
                    drawCapsuleMemory(c, stroke, fg, a, cx, cy, -1, SlotAlign.CENTRE, width);break;
                case Prefs.PART_TYPE:
                    drawCapsuleType(c, stroke, type, fg, a, cx, cy, -1, width,
                            bodyTypeSize(a), SlotAlign.CENTRE);break;
                case Prefs.PART_WIFI:
                    drawCapsuleWifi(c, stroke, wifiLevel, fg, a, cx, cy, standard, false,
                            width, cx + width / 2);break;
                case Prefs.PART_BOLT:
                    drawCapsuleBolt(c, stroke, boltColor, a, cx, cy, width);break;
                default:break;
            }
        }
    }

    /**
     * Draws whatever the capsule's LEFT column holds, at that column's own centre.
     *
     * <p>Deliberately the same vocabulary and the same per-part dispatch as
     * {@link #drawCapsuleCell}: the left column is a body slot like the interior, and a
     * piece dropped there should look the same as the same piece anywhere else. What it
     * does NOT share is the centre - the left column has its own x - and the fact that it
     * can hold a dot row, which a band can and the interior cannot.
     */
    private static void drawCapsuleLeft(Canvas c, float stroke, TrioAppearance.Capsule cap,
                                       int level, int boltColor, int wifiLevel,
                                       int mobileLevel, int[] slotLevels, String type,
                                       int fg, TrioAppearance a, String wifiStandard, float inlineAmount) {
        // From the layout's LEFT cell, the same place the three bands read theirs:
        // the left column is a cell of the capsule now, not a setting beside it.
        final int part = cap.parts[TrioZones.Zone.LEFT.ordinal()];

        if (part == Prefs.PART_NONE) {
            return;
        }
        // Left-aligned against the inner edge: the cell reads as its own column
        // starting at the shape, not as ink floating in the middle of the half-slot.
        // The user's own nudge, added to the cell's centre. Design units, so it
        // scales with the glyph like everything else here.
        // The cell's LEFT EDGE, which is the anchor every piece in it hangs from.
        final float anchor = TrioGeometry.capLeftAlignedX(stroke) + a.capsuleLeftDx;
        final float cy = TrioGeometry.capInteriorCy(stroke) + a.capsuleLeftDy;
        // TEXT is drawn from this anchor (left-aligned, so the anchor is where the ink
        // starts), but an ICON is drawn about its centre - and half an icon is a long way.
        // Sharing one coordinate between the two is what made a Wi-Fi glyph or a bolt sit
        // half its own width to the right of the text it replaced, so a cell holding the
        // same nudge put different pieces in visibly different places.
        //
        // So an icon is centred in a half-step from the anchor: close enough to the edge to
        // read as the start of the row, far enough that the icon is not clipped by the
        // stroke. See capLeftIconCx for the figure.
        final float cx = TrioGeometry.capLeftIconCx(stroke, part) + a.capsuleLeftDx;
        // What the two interior cells actually draw, so each gets the width its own string
        // needs instead of the clock-and-number ratio. See TrioGeometry.capReadingSlotWidth.
        // Dot rows are not offered in this column: drawCapsuleDots paints the two OPENINGS,
        // whose y come from the outline geometry. A row here would need its own baseline.
        // LEFT on every branch: this cell reads from its inner edge, nudge or no nudge.
        final float leftWidth = Math.min(capsuleLeftWidth(cap,stroke,a),
                capsuleBodyWidth(cap, stroke, level, type, a, true, inlineAmount));
        switch (part) {
            case Prefs.PART_CLOCK:
                drawCapsuleTime(c, stroke, fg, a, cx, cy, -1f, SlotAlign.LEFT, leftWidth);
                break;
            case Prefs.PART_MEMORY:
                drawCapsuleMemory(c, stroke, fg, a, cx, cy, -1f, SlotAlign.LEFT, leftWidth);
                break;
            case Prefs.PART_VALUE:
                drawCapsuleValue(c, stroke, level, fg, a, cx, cy, -1f, SlotAlign.LEFT, leftWidth, boltColor, inlineAmount);
                break;
            case Prefs.PART_TYPE:
                drawCapsuleType(c, stroke, type, fg, a, cx, cy, -1f,
                        leftWidth,
                        bodyTypeSize(a), SlotAlign.LEFT);
                break;
            case Prefs.PART_WIFI:
                drawCapsuleWifi(c, stroke, wifiLevel, fg, a, cx, cy, wifiStandard, false);
                break;
            case Prefs.PART_BOLT:
                drawCapsuleBolt(c, stroke, boltColor,
                        a, cx, cy);
                break;
            default:
                break;
        }
    }
    /**
     * Draws whatever {@code band} holds, at that band's own centre.
     *
     * <p>The centre comes from the zone, not from the piece: a bolt and a percentage are laid
     * out differently inside the capsule, but they agree about where each band is, which is
     * the whole point of putting them in bands.
     *
     * <p>The capsule's openings are horizontal strips above and below the outline, and its
     * interior is the right-hand part of the body - the left part belongs to the clock.
     */
    private static void drawCapsuleCell(Canvas c, float stroke, TrioZones.Zone band,
                                        TrioAppearance.Capsule cap, int level,
                                        int boltColor, int wifiLevel, String type,
                                        int fg, TrioAppearance a, String wifiStandard, float inlineAmount) {
        // A cell that draws nothing. The LEFT cell is deliberately not routed here:
        // it has its own centre and its own dispatcher, because it is the one cell
        // whose x is not the bands' shared centre.
        final int part = cap.parts[band.ordinal()];
        if (part == Prefs.PART_NONE) {
            return;
        }
        // The body cell's anchor is its slot's OUTER edge, because the right cell leans right:
        // its ink grows leftwards from the outline, so the edge is what stays put while the
        // reading gets larger, and the pair frames the interior from both sides. The openings
        // are full-width rows and stay centred on the capsule.
        final boolean opening = band == TrioZones.Zone.TOP || band == TrioZones.Zone.BOTTOM;
        final float cx;
        if (opening) {
            cx = TrioGeometry.CAP_INK_X + TrioGeometry.capInkW() * 0.5f;
        } else {
            // TEXT ends at this edge (right-aligned); an ICON is centred on it and would hang
            // half of itself outside the outline. Same split as the left cell, mirrored - see
            // TrioGeometry.capRightIconCx.
            cx = (part == Prefs.PART_BOLT || part == Prefs.PART_WIFI)
                    ? TrioGeometry.capRightIconCx(stroke, part) + a.capsuleRightDx
                    : TrioGeometry.capReadingEdge(stroke, false) + a.capsuleRightDx;
        }
        final float cy;
        switch (band) {
            case TOP:
                // Centred in the strip ABOVE the outline, not on its centreline: the line is
                // the capsule's edge, and a reading anchored to it loses half its ink outside
                // the shape - clipped by the host and painted over by the stroke. See
                // TrioGeometry.capOpeningCy.
                cy = TrioGeometry.capOpeningCy(true, stroke);
                break;
            case BOTTOM:
                cy = TrioGeometry.capOpeningCy(false, stroke);
                break;
            default:
                cy = TrioGeometry.capInteriorCy(stroke) + a.capsuleRightDy;
                break;
        }
        float textWidth = opening ? capsuleSlotWidth(band, openingRoom(band, stroke), stroke, false)
                : capsuleBodyWidth(cap, stroke, level, type, a, false, inlineAmount);
        switch (part) {
            case Prefs.PART_BOLT:
                drawCapsuleBolt(c, stroke, boltColor, a, cx, cy);
                break;
            case Prefs.PART_WIFI:
                drawCapsuleWifi(c, stroke, wifiLevel, fg, a, cx, cy, wifiStandard, opening);
                break;
            // CENTRE on every branch: an opening is a full-width row, so it has no edge to
            // sit against. The right cell of the BODY is the one that leans right.
            case Prefs.PART_VALUE:
                drawCapsuleValue(c, stroke, level, fg, a, cx, cy, openingRoom(band, stroke),
                        opening ? SlotAlign.CENTRE : SlotAlign.RIGHT, textWidth, boltColor, inlineAmount);
                break;
            case Prefs.PART_TYPE:
                drawCapsuleType(c, stroke, type, fg, a, cx, cy, openingRoom(band, stroke),
                        Math.min(textWidth, capsuleSlotWidth(band, openingRoom(band, stroke), stroke, false)),
                        a.typeSize, opening ? SlotAlign.CENTRE : SlotAlign.RIGHT);
                break;
            case Prefs.PART_CLOCK:
                drawCapsuleTime(c, stroke, fg, a, cx, cy, openingRoom(band, stroke),
                        opening ? SlotAlign.CENTRE : SlotAlign.RIGHT, textWidth);
                break;
            case Prefs.PART_MEMORY:
                drawCapsuleMemory(c, stroke, fg, a, cx, cy, openingRoom(band, stroke),
                        opening ? SlotAlign.CENTRE : SlotAlign.RIGHT,
                        Math.min(textWidth, capsuleSlotWidth(band, openingRoom(band, stroke), stroke, false)));
                break;
            default:
                break;
        }
    }

    /**
     * The vertical room a cell gives its reading, or {@code -1} for "the interior's own".
     *
     * <p>An opening's strip is the free space beyond the outline, which is shorter than the
     * body the interior owns; telling the text fit which one applies is what stops a reading
     * in an opening from being sized for the body and then overrunning its band.
     */

    /**
     * The width a reading is fitted to: its row's in an opening, its slot's in the body.
     *
     * <p>Two different questions that used to share one answer. The body really is split into
     * slots - the clock and the percentage sit side by side and have to divide the interior -
     * but an opening is a full-width row, so giving it the right-hand slot's width fitted the
     * text to a third of the space it had.
     *
     * <p>Keyed off the height hint because that is how the cell already says which it is:
     * {@code -1} means "the interior's own", anything else is an opening's room.
     */
    private static float capsuleSlotWidth(TrioZones.Zone band, float heightHint, float stroke,
                                          boolean clock) {
        if (heightHint >= 0f) {
            // An opening is a full-width row. See TrioGeometry.capOpeningWidth.
            return TrioGeometry.capOpeningWidth();
        }
        // The whole track. The two body cells are independent components - each is as wide as
        // its own reading and hangs off its own edge - so neither is handed a share of the
        // interior that the other could shrink. See TrioGeometry.capReadingTrackWidth.
        return TrioGeometry.capReadingTrackWidth(stroke);
    }

    private static float openingRoom(TrioZones.Zone band, float stroke) {
        // An EM, not an ink height: everything downstream of this treats it as a font size.
        // See TrioGeometry.capOpeningTextEm.
        return band == TrioZones.Zone.CENTRE
                ? -1f
                : TrioGeometry.capOpeningTextEm(stroke);
    }

    /** {@code hint < 0} means "use the interior's own limit". */
    private static float effectiveHeightLimit(float hint, float stroke) {
        return hint < 0f ? TrioGeometry.capTextMaxSize(stroke) : hint;
    }

    /** Cut each band for the actual piece, including the stroke's rounded tips. */
    private static float openingReach(TrioAppearance.Capsule cap, TrioZones.Zone band,
                                      float stroke, int level, String type, TrioAppearance a, String wifiStandard) {
        if (cap == null) {
            return 0f;
        }
        if (cap.dotsIn(band)) {
            return TrioGeometry.capSignalReach(stroke, a, cap.dotParts[band.ordinal()]);
        }
        // A cell that draws nothing. The LEFT cell is deliberately not routed here:
        // it has its own centre and its own dispatcher, because it is the one cell
        // whose x is not the bands' shared centre.
        final int part = cap.parts[band.ordinal()];
        if (part == Prefs.PART_NONE) {
            return 0f;
        }
        if (part == Prefs.PART_WIFI && a.showWifiStandard && !wifiStandard.isEmpty()) {
            float markerReach=WIFI_BADGE_RIGHT;
            if(a.wifiStandardScale>100) {
                WifiBadge badge=wifiBadge(a,wifiStandard,Float.POSITIVE_INFINITY,0,WIFI_BADGE_RIGHT,Float.POSITIVE_INFINITY);
                if(badge!=null)markerReach=Math.max(Math.max(Math.abs(badge.mainInk.left),badge.mainInk.right),
                        badge.suffixInk==null?0:badge.suffixInk.right);
            }
            float reach=Math.max(TrioGeometry.W_INK_W/2f
                    +Math.max(0f,a.arcStroke-TrioGeometry.W_STROKE)/2f,markerReach)
                    *TrioGeometry.capWifiScale(stroke)*a.wifiScaleFactor();
            return Math.min(reach,TrioGeometry.capOpeningWidth()/2f)
                    + TrioGeometry.capDotClearance() + stroke*0.5f;
        }
        return TrioGeometry.capPieceReach(part, level, type, stroke,
                TrioGeometry.capOpeningTextRoomH(stroke))
                + TrioGeometry.capDotClearance() + stroke * 0.5f;
    }

    /** Each mirrored side accounts for half the charge, from bottom left to bottom right. */
    private static void buildCapsuleOutline(Path path, float topReach, float bottomReach, int level) {
        buildCapsuleOutline(path, topReach, bottomReach, level, 0f);
    }

    private static void buildCapsuleOutline(Path path, float topReach, float bottomReach, int level, float cut) {
        path.reset();
        if (level <= 0) return;

        CAP_SIDE.set(true, topReach, bottomReach);
        appendCapsuleSide(path, CAP_SIDE, Math.min(level, 50) / 50f, 0f);
        if (level > 50) {
            CAP_SIDE.set(false, topReach, bottomReach);
            appendCapsuleSide(path, CAP_SIDE, (Math.min(level, 100) - 50) / 50f, cut);
        }
    }

    /** Append one continuous contour so only its exposed ends receive the stroke's round cap. */
    private static void appendCapsuleSide(Path path, TrioGeometry.CapsuleSide side, float fraction, float cut) {
        final float radius = TrioGeometry.CAP_RADIUS;
        final float arcLength = (float) Math.toRadians(side.sweep) * radius;
        final float distance = fraction * (side.entry + arcLength + side.exit);
        final float direction = side.direction;
        if (side.entry > 0f) {
            path.moveTo(side.tangent + direction * side.entry, side.startY);
            path.lineTo(side.tangent + direction * Math.max(0f, side.entry - distance), side.startY);
            if (distance <= side.entry) return;
        }
        ARC.set(side.tangent - radius, TrioGeometry.CAP_TOP,
                side.tangent + radius, TrioGeometry.CAP_BOTTOM);
        float along = distance - side.entry;
        float sweep = side.sweep * Math.min(1f, along / arcLength);
        if (cut <= 0f) {
            path.arcTo(ARC, side.startAngle, sweep, side.entry == 0f);
        } else {
            // Skip only the part crossing the mark. The fill endpoint stays at its original level.
            float angle = cutAngle(cut, radius);
            float end = side.startAngle + sweep;
            float upper = Math.min(end, 360f - angle);
            if (upper > side.startAngle)
                path.arcTo(ARC, side.startAngle, upper - side.startAngle, side.entry == 0f);
            float lower = Math.max(side.startAngle, 360f + angle);
            if (end > lower) path.arcTo(ARC, lower, end - lower, true);
            else if (along > arcLength && side.exit > 0f) path.moveTo(side.tangent, side.endY);
        }
        if (along > arcLength && side.exit > 0f) {
            float run = fraction == 1f ? side.exit : along - arcLength;
            path.lineTo(side.tangent + direction * run, side.endY);
        }
    }

    /** Every placed row rides its own opening, including the unlit signal steps. */
    private static void drawCapsuleDots(Canvas c, int level, int[] slotLevels, boolean dual,
                                        float stroke, int fg, TrioAppearance a,
                                        TrioAppearance.Capsule cap, int dataSlot) {
        final boolean topRow = cap == null || cap.dotsIn(TrioZones.Zone.TOP);
        final boolean bottomRow = cap == null || cap.dotsIn(TrioZones.Zone.BOTTOM);
        final boolean topPair = cap != null && cap.dotParts[TrioZones.Zone.TOP.ordinal()] == Prefs.PART_SIM_PAIR;
        final boolean bottomPair = cap != null && cap.dotParts[TrioZones.Zone.BOTTOM.ordinal()] == Prefs.PART_SIM_PAIR;
        final int[] automatic = DuoPolicy.automaticLevels(slotLevels, dataSlot);
        final int top = capsuleSignalLevel(cap, TrioZones.Zone.TOP, slotLevels,
                dual && automatic != null ? automatic[0] : level);
        final int bottom = capsuleSignalLevel(cap, TrioZones.Zone.BOTTOM, slotLevels,
                dual && automatic != null ? automatic[1] : level);
        final int inactive = withAlpha(fg, a.signalTrackAlpha);
        final int topActive = top < 0 ? 0 : Math.min(TrioGeometry.RECT_DOT_ROWS, top);
        final int bottomActive = bottom < 0 ? 0 : Math.min(TrioGeometry.RECT_DOT_ROWS, bottom);
        final float topY = TrioGeometry.capDotTopY();
        final float bottomY = TrioGeometry.capDotBottomY();
        final float radius = TrioGeometry.capDotRadius(a);
        final float iconScale=a.signalIconScaleFactor();
        final float first = TrioGeometry.capDotCx() - TrioGeometry.CAP_DOT_PITCH * iconScale * 1.5f;
        int primary = Math.max(0, DuoPolicy.primarySlot(dataSlot, slotLevels));
        int upper = cap == null ? Prefs.PART_MOBILE : cap.dotParts[TrioZones.Zone.TOP.ordinal()];
        int lower = cap == null ? Prefs.PART_MOBILE : cap.dotParts[TrioZones.Zone.BOTTOM.ordinal()];
        FILL.setStyle(Paint.Style.FILL);

        for (int i = 0; i < TrioGeometry.RECT_DOT_ROWS; i++) {
            final float x = first + i * TrioGeometry.CAP_DOT_PITCH * iconScale;
            if (topRow && !topPair) {
                FILL.setColor(i < topActive ? fg : inactive);
                dot(c, signalSlot(upper, primary), i, x + a.horizontalOffset(upper),
                        topY + a.verticalOffset(upper), radius, i < topActive);
            }
            if (bottomRow && !bottomPair) {
                FILL.setColor(i < bottomActive ? fg : inactive);
                dot(c, signalSlot(lower, dual ? 1 - primary : primary), i, x + a.horizontalOffset(lower),
                        bottomY + a.verticalOffset(lower), radius, i < bottomActive);
            }
        }
        if (topRow && topPair) drawSimPairCapsule(c, slotLevels, true, fg, a);
        if (bottomRow && bottomPair) drawSimPairCapsule(c, slotLevels, false, fg, a);
    }

    private static void drawSimPairCapsule(Canvas c, int[] levels, boolean top,
                                          int fg, TrioAppearance a) {
        drawPair(c, levels, TrioGeometry.capDotCx(),
                top ? TrioGeometry.capDotTopY()+a.simStackPitch(4f*a.dotScaleFactor())/2
                    : TrioGeometry.capDotBottomY()-a.simStackPitch(4f*a.dotScaleFactor())/2,
                4f * a.dotScaleFactor(), fg, a);
    }

    static int capsuleSignalLevel(TrioAppearance.Capsule cap, TrioZones.Zone zone,
                                  int[] physicalLevels, int automatic) {
        if (cap == null) return automatic;
        int part = cap.dotParts[zone.ordinal()];
        if (part == Prefs.PART_SIM_1 || part == Prefs.PART_SIM_2) {
            return physicalLevels == null ? -1 : physicalLevels[part == Prefs.PART_SIM_1 ? 0 : 1];
        }
        return automatic;
    }

    /** Divide the track only on overflow, keeping both anchors and the requested size ratio. */
    private static float capsuleBodyWidth(TrioAppearance.Capsule cap, float stroke,
            int level, String type, TrioAppearance a, boolean left, float inlineAmount) {
        int lp = cap.parts[TrioZones.Zone.LEFT.ordinal()];
        int rp = cap.parts[TrioZones.Zone.CENTRE.ordinal()];
        if (a.capsuleColumns != 2
                || lp == Prefs.PART_NONE || rp == Prefs.PART_NONE)
            return Float.POSITIVE_INFINITY;
        float lw = capsuleReadingWidth(lp, stroke, level, type, a, true);
        float rw = capsuleReadingWidth(rp, stroke, level, type, a, false);
        if (inlineAmount > 0f) {
            applyWeight(a.valueWeight);
            float size = Math.min(a.valueSize * TrioGeometry.CAP_TEXT_SCALE, effectiveHeightLimit(-1, stroke));
            float added = (textInkHeight(String.valueOf(level), size) * .85f * a.boltScaleFactor()
                    * BOLT_ASPECT + a.boltGap) * inlineAmount;
            if (lp == Prefs.PART_VALUE) lw += added;
            if (rp == Prefs.PART_VALUE) rw += added;
        }
        float room = TrioGeometry.capReadingTrackWidth(stroke);
        if (lw + rw <= room) return Float.POSITIVE_INFINITY;
        boolean leftIcon = lp == Prefs.PART_WIFI || lp == Prefs.PART_BOLT;
        boolean rightIcon = rp == Prefs.PART_WIFI || rp == Prefs.PART_BOLT;
        if (leftIcon || rightIcon) return Math.max(1, room - (leftIcon ? lw : rw));
        return Math.max(1, room * (left ? lw : rw) / (lw + rw));
    }

    private static float capsuleReadingWidth(int part, float stroke, int level, String type,
            TrioAppearance a, boolean left) {
        if (part == Prefs.PART_WIFI || part == Prefs.PART_BOLT) {
            float half = part == Prefs.PART_WIFI
                    ? (TrioGeometry.W_INK_W + Math.max(0, a.arcStroke - TrioGeometry.W_STROKE))
                        * capsuleWifiScale(stroke, a, Float.POSITIVE_INFINITY) / 2
                    : TrioGeometry.BOLT_INK_W * TrioGeometry.capBoltScale(stroke) * a.boltScaleFactor() / 2;
            return half + (left ? TrioGeometry.capLeftIconCx(stroke, part) - TrioGeometry.capTextLeft(stroke)
                    : TrioGeometry.capTextRight(stroke) - TrioGeometry.capRightIconCx(stroke, part));
        }
        String text = part == Prefs.PART_CLOCK ? TrioState.sClockText
                : part == Prefs.PART_VALUE ? String.valueOf(level)
                : part == Prefs.PART_MEMORY ? memoryText() : type;
        int setting = part == Prefs.PART_TYPE ? bodyTypeSize(a) : readingSize(a, part);
        applyWeight(readingWeight(a, part));
        float size = Math.min(setting * TrioGeometry.CAP_TEXT_SCALE, effectiveHeightLimit(-1, stroke));
        return text == null || text.isEmpty() ? 0f
                : textFitWidth(text, size, part == Prefs.PART_TYPE ? a.typeSuffixScale : 100);
    }

    /** The time of day, in a capsule cell centred on {@code (cx, cy)}. */
    private static float capsuleLeftWidth(TrioAppearance.Capsule cap,float stroke,TrioAppearance a) {
        if (cap.dotParts[TrioZones.Zone.CENTRE.ordinal()] != Prefs.PART_SIM_PAIR)
            return TrioGeometry.capReadingTrackWidth(stroke);
        float pairLeft=TrioGeometry.capPairCx(stroke,a)+a.capsuleRightDx+a.pairX
                -TrioGeometry.capPairHalfWidth(a);
        return Math.max(1f,pairLeft-TrioGeometry.CAP_TEXT_GAP
                -TrioGeometry.capLeftAlignedX(stroke)-a.capsuleLeftDx);
    }

    private static void drawCapsuleTime(Canvas c, float stroke, int fg, TrioAppearance a,
                                        float cx, float cy, float heightHint, SlotAlign align) {
        drawCapsuleTime(c,stroke,fg,a,cx,cy,heightHint,align,Float.POSITIVE_INFINITY);
    }

    private static void drawCapsuleTime(Canvas c, float stroke, int fg, TrioAppearance a,
                                        float cx, float cy, float heightHint,
                                        SlotAlign align, float widthLimit) {
        final int offsetSave=c.save();c.translate(a.clockDx,a.clockDy);
        try {
        final String text = TrioState.sClockText;
        if (text == null || text.isEmpty()) {
            return;
        }
        // The clock's own size and weight, not the value's: the two readings sit in
        // two slots and are tuned independently, so moving one must not move the
        // other. Both default to the value's, so an untouched install looks the same.
        applyWeight(a.clockWeight);
        // And its own slot width, which is the wider of the two: "19:41" is half
        // again as long as "100" at the same size, so an even split capped the clock
        // at a setting of about 36 whatever the slider said.
        final float size = capsuleTextSize(text, a.clockSize, stroke,
                Math.min(widthLimit,capsuleSlotWidth(TrioZones.Zone.CENTRE, heightHint, stroke, true)),
                100, effectiveHeightLimit(heightHint, stroke));
        TEXT.setTextSize(size);
        TEXT.setColor(fg);
        alignFor(align);
        c.drawText(text, cx, cy + (size * TrioGeometry.CAP_HEIGHT_RATIO) * 0.5f, TEXT);
        } finally { c.restoreToCount(offsetSave); }
    }

    /** The battery percentage, when a capsule cell carries it. */
    private static void drawCapsuleValue(Canvas c, float stroke, int level, int fg,
                                         TrioAppearance a, float cx, float cy,
                                         float heightHint, SlotAlign align, float widthLimit,
                                         int boltColor, float inlineAmount) {
        final int offsetSave=c.save();c.translate(a.valueDx,a.valueDy);
        try {
        final String text = String.valueOf(level);
        applyWeight(a.valueWeight);
        final float size = capsuleTextSize(text, a.valueSize, stroke,
                Math.min(widthLimit,capsuleSlotWidth(TrioZones.Zone.CENTRE, heightHint, stroke, false)),
                100, effectiveHeightLimit(heightHint, stroke));
        if (inlineAmount > 0f) {
            drawChargeGroup(c, text, size, cx, cy, Math.min(widthLimit, TrioGeometry.capReadingTrackWidth(stroke)),
                    TrioGeometry.capInteriorHeight(stroke) * TrioGeometry.CAP_TEXT_HEIGHT_RATIO,
                    align, fg, boltColor, a, inlineAmount);
            return;
        }
        TEXT.setTextSize(size);
        TEXT.setColor(fg);
        alignFor(align);
        drawLevel(c, text, cx, cy + (size * TrioGeometry.CAP_HEIGHT_RATIO) * 0.5f);
        } finally { c.restoreToCount(offsetSave); }
    }

    /**
     * The memory percentage, when a capsule cell carries it.
     *
     * <p>Nothing is drawn before the first sample: {@link TrioState#MEMORY_UNKNOWN} is a
     * real state (the ticker has not run yet, or {@code ActivityManager} refused), and
     * painting a placeholder would show a number the phone never reported.
     */
    private static void drawCapsuleMemory(Canvas c, float stroke, int fg,
                                          TrioAppearance a, float cx, float cy,
                                          float heightHint, SlotAlign align, float widthLimit) {
        final String text = memoryText();
        if (text.isEmpty()) {
            return;
        }
        applyWeight(a.memoryWeight);
        boolean column = a.capsuleColumns == 3 && heightHint < 0;
        float fitWidth = column ? widthLimit / MEMORY_MIN_SCALE_X : widthLimit;
        final float size = capsuleTextSize(text, a.memorySize, stroke, fitWidth,
                100, effectiveHeightLimit(heightHint, stroke));
        TEXT.setTextSize(size);
        TEXT.setColor(fg);
        alignFor(align);
        float baseline = cy + size * TrioGeometry.CAP_HEIGHT_RATIO * 0.5f;
        float width = column ? textFitWidth(text, size, 100) : 0f;
        if (width > widthLimit && widthLimit > 0f) {
            int save = c.save();
            try {
                c.translate(cx, 0f);
                c.scale(widthLimit / width, 1f);
                c.drawText(text, 0f, baseline, TEXT);
            } finally {
                c.restoreToCount(save);
            }
        } else {
            c.drawText(text, cx, baseline, TEXT);
        }
    }

    /**
     * The memory percentage as a drawing string, or {@code ""} before the first sample.
     *
     * <p>One helper rather than the same condition at each arrangement's dispatch: the
     * ring, the capsule and the preview all have to agree about when the piece has ink,
     * and "unknown" must read as nothing rather than as {@code -1%}.
     */
    private static String memoryText() {
        final int percent = TrioState.sMemoryPercent;
        return percent < 0 ? "" : percent + "%";
    }

    /** The network type, when a capsule cell carries it. */
    private static void drawCapsuleType(Canvas c, float stroke, String type, int fg,
                                        TrioAppearance a, float cx, float cy,
                                        float heightHint, float widthLimit, int sizeSetting,
                                        SlotAlign align) {
        final int offsetSave=c.save();c.translate(a.typeDx,a.typeDy);
        try {
        applyWeight(a.typeWeight);
        // Fitted to the width of the cell it is actually in. An opening spans the
        // capsule, a body cell does not, and handing both the opening's width let a
        // reading in the left half lay itself out across the whole body.
        final float size = capsuleTextSize(type, sizeSetting, stroke,
                widthLimit, a.typeSuffixScale,
                effectiveHeightLimit(heightHint, stroke));
        drawType(c, type, cx, cy + (size * TrioGeometry.CAP_HEIGHT_RATIO) * 0.5f,
                size, fg, a, align);
        } finally { c.restoreToCount(offsetSave); }
    }

    /**
     * The one place a capsule reading's size is decided, so the time and the
     * percentage cannot disagree about how big they are.
     *
     * <p>Three bounds, in the order they bind: the height the capsule leaves for
     * text, the width of the slot the reading sits in, and the user's own size
     * setting. The other two arrangements need only the second and third - they
     * are tall enough that the width always binds first - so this is the one
     * place the height has to be stated.
     *
     * <p>The slot width is passed in rather than derived here, because the two
     * slots are no longer the same size: the time's is the wider one, since its
     * string is the longer. Taking a shared width - which is what this did while
     * the interior was split evenly - silently capped the clock at whatever fitted
     * half the capsule.
     */

    /**
     * The type size for a cell inside the capsule body.
     *
     * <p>DEF_TYPE_SIZE is deliberately 0.9 of DEF_VALUE_SIZE: the type is a standalone
     * label when it sits in the ring, and the smaller size is what that context wants.
     * A body cell differs: the label stands beside the percentage at the same height,
     * so an untouched setting is scaled up to the reading beside it. A user who moved
     * the type slider keeps exactly what they chose.
     */
    private static int bodyTypeSize(TrioAppearance a) {
        return a.typeSize == Prefs.DEF_TYPE_SIZE ? Prefs.DEF_VALUE_SIZE : a.typeSize;
    }

    private static float capsuleTextSize(String text, int setting, float stroke,
                                         float slotWidth, int suffixPercent) {
        return capsuleTextSize(text, setting, stroke, slotWidth, suffixPercent,
                TrioGeometry.capTextMaxSize(stroke));
    }

    /**
     * The same, with the vertical room stated by the caller instead of taken from the interior.
     *
     * <p>An opening's strip is shorter than the body, so a piece placed there has to be fitted
     * to that strip rather than to the interior's height. Passing the interior's limit - which
     * is what both opening cells used to do - sized the reading for the middle of the capsule
     * and then drew it out in a band half that tall, so it overran the outline on both sides.
     *
     * @param heightLimit the tallest the line's ink may be, in design units
     */
    private static float capsuleTextSize(String text, int setting, float stroke,
                                         float slotWidth, int suffixPercent,
                                         float heightLimit) {
        final float requested = Math.min(setting * TrioGeometry.CAP_TEXT_SCALE, heightLimit);
        float size = fitSize(text, requested, slotWidth, suffixPercent);
        // Tracking and hinting can leave the last glyph outside its advance.
        // Check both edges at the actual fitted size, including a reduced 5GA suffix.
        for (int i = 0; i < 4 && slotWidth > 0 && slotWidth < Float.POSITIVE_INFINITY; i++) {
            float width = textFitWidth(text, size, suffixPercent);
            if (width <= slotWidth) break;
            size *= Math.max(0.1f, slotWidth - 0.5f) / width;
        }
        return size;
    }

    /** Wi-Fi arcs keep their cell centre; the optional standard uses independent space. */
    private static void drawCapsuleWifi(Canvas c, float stroke, int level, int fg,
                                        TrioAppearance a, float cx, float cy, String wifiStandard, boolean opening) {
        drawCapsuleWifi(c, stroke, level, fg, a, cx, cy, wifiStandard, opening,
                Float.POSITIVE_INFINITY, TrioGeometry.capReadingEdge(stroke, false));
    }

    private static float capsuleWifiScale(float stroke, TrioAppearance a, float width) {
        float extra = Math.max(0, a.arcStroke - TrioGeometry.W_STROKE);
        return Math.min(TrioGeometry.capWifiScale(stroke) * a.wifiScaleFactor(),
                width / (TrioGeometry.W_INK_W + extra));
    }

    private static void drawCapsuleWifi(Canvas c, float stroke, int level, int fg,
            TrioAppearance a, float cx, float cy, String wifiStandard, boolean opening,
            float width, float rightEdge) {
        final int offsetSave=c.save();c.translate(a.wifiDx,a.wifiDy);
        try {
        // The user's size multiplies the fit, and the placement below is recomputed from the
        // product: offset = centre - reference * scale only stays centred while the scale it
        // was derived from is the scale being drawn.
        final float scale = capsuleWifiScale(stroke, a, width);
        final int save = c.save();
        // The caller hands over the CENTRE this cell wants, so the group is placed by
        // subtracting its own ink centre - not by rewriting the right-hand slot's offset.
        // The old expression anchored on capRightCx and then shifted by (cx - capRightCx),
        // which cancels out but only while cx is a CENTRE; once the left cell started
        // passing its own edge it put the arcs half a glyph off.
        c.translate(cx - TrioGeometry.W_CX * scale,
                cy - TrioGeometry.W_INK_CY * scale);
        c.scale(scale, scale);
        float right = opening ? WIFI_BADGE_RIGHT
                : (rightEdge-cx-1f)/scale;
        float bottom = ((opening ? TrioGeometry.CAP_INK_BOTTOM
                : TrioGeometry.capInteriorBottom(stroke))-cy-1f)/scale;
        drawWifiArcs(c,level,fg,a,wifiStandard,Float.POSITIVE_INFINITY,0f,right,bottom);
        c.restoreToCount(save);
        } finally { c.restoreToCount(offsetSave); }
    }

    /**
     * The charging bolt, in a capsule cell centred on {@code (cx, cy)}.
     *
     * <p>The cell's own fit is the base; the user's size multiplies inside that room. The
     * offsets are recomputed from the resulting scale rather than added to the existing
     * pair, because {@code offset = centre - reference * scale} only keeps the ink centred
     * while the scale it was derived from is the scale being drawn.
     */
    private static void drawCapsuleBolt(Canvas c, float stroke, int color, TrioAppearance a,
                                        float cx, float cy) {
        drawCapsuleBolt(c, stroke, color, a, cx, cy, Float.POSITIVE_INFINITY);
    }

    private static void drawCapsuleBolt(Canvas c, float stroke, int color, TrioAppearance a,
                                        float cx, float cy, float width) {
        final int offsetSave=c.save();c.translate(a.boltDx,a.boltDy);
        try {
        final float factor = a.boltScaleFactor();
        final float scale = Math.min(TrioGeometry.capBoltScale(stroke) * factor,
                width / TrioGeometry.BOLT_INK_W);
        final int save = c.save();
        c.translate(cx - TrioGeometry.BOLT_CX_REF * scale,
                cy - TrioGeometry.BOLT_INK_CY * scale);
        c.scale(scale, scale);
        FILL.setStyle(Paint.Style.FILL);
        FILL.setColor(color);
        c.drawPath(BOLT, FILL);
        c.restoreToCount(save);
        } finally { c.restoreToCount(offsetSave); }
    }

    // ------------------------------------------------------ rectangular pieces

    /**
     * The two mirrored dot columns. Both carry the same level: MIUI's own meter
     * is one column, and drawing two of them is what makes the arrangement
     * symmetrical around the text rather than a list of items on one side.
     *
     * <p>In the dual-SIM reading that symmetry becomes the point: the columns are
     * already two, so the left one reports SIM 1 and the right one SIM 2 - each
     * column being one SIM's four steps, the same shape MIUI's own meter has.
     *
     * @param slotLevels per-SIM levels, or {@code null} to repeat {@code level}
     */
    private static void drawRectDots(Canvas c, int level, int[] slotLevels, boolean dual,
                                     int fg, TrioAppearance a) {
        final int left = (dual && slotLevels != null) ? slotLevels[0] : level;
        final int right = (dual && slotLevels != null) ? slotLevels[1] : level;
        final int inactive = withAlpha(fg, a.signalTrackAlpha);
        final int leftActive = left < 0 ? 0 : Math.min(TrioGeometry.RECT_DOT_ROWS, left);
        final int rightActive = right < 0 ? 0 : Math.min(TrioGeometry.RECT_DOT_ROWS, right);
        for (int i = 0; i < TrioGeometry.RECT_DOT_ROWS; i++) {
            final float y = TrioGeometry.RECT_DOT_TOP + i * TrioGeometry.RECT_DOT_STEP;
            FILL.setColor(i < leftActive ? fg : inactive);
            c.drawCircle(TrioGeometry.RECT_DOT_LX+(dual?a.sim1Dx:a.mobileDx), y+(dual?a.sim1Dy:a.mobileDy), TrioGeometry.RECT_DOT_R, FILL);
            FILL.setColor(i < rightActive ? fg : inactive);
            c.drawCircle(TrioGeometry.RECT_DOT_RX+(dual?a.sim2Dx:a.mobileDx), y+(dual?a.sim2Dy:a.mobileDy), TrioGeometry.RECT_DOT_R, FILL);
        }
    }

    /**
     * The battery bar: the track as one capsule across the full width, then the
     * lit part on top of it.
     *
     * <p>The lit part is rounded on the left and square on the right, so its head
     * follows the track's cap while its tail stays a vertical edge wherever the
     * level happens to fall - a capsule at both ends would read as a pill that
     * shrinks, not as a bar that fills. The radii are clamped by the platform when
     * the segment is shorter than the corner, so a low level cannot draw a knot.
     *
     * <p>The thickness still comes from {@code ringStroke}: it is the one stroke
     * setting, and the settings screen relabels that row "bar thickness" for this
     * arrangement. A second key would only add a row that is inert in whichever
     * arrangement the user is not looking at.
     */
    private static void drawRectBatteryBar(Canvas c, int level, int role, int fg,
                                          TrioAppearance a) {
        final int offsetSave=c.save();c.translate(a.batteryDx,a.batteryDy);
        try {
        final float left = TrioGeometry.RECT_BAR_LEFT;
        final float right = TrioGeometry.RECT_BAR_RIGHT;
        final float r = a.ringStroke * 0.5f;
        final float top = TrioGeometry.RECT_BAR_CY - r;
        final float bottom = TrioGeometry.RECT_BAR_CY + r;

        FILL.setColor(withAlpha(fg, a.trackAlpha));
        RECT_RECT.set(left, top, right, bottom);
        c.drawRoundRect(RECT_RECT, r, r, FILL);

        if (level <= 0) {
            return;
        }
        final float cut = left + (right - left) * clamp01(level / 100f);
        RECT_RECT.set(left, top, cut, bottom);
        RECT_RADII[0] = r;
        RECT_RADII[1] = r;
        RECT_RADII[2] = 0f;
        RECT_RADII[3] = 0f;
        RECT_RADII[4] = 0f;
        RECT_RADII[5] = 0f;
        RECT_RADII[6] = r;
        RECT_RADII[7] = r;
        RECT_BAR.reset();
        RECT_BAR.addRoundRect(RECT_RECT, RECT_RADII, Path.Direction.CW);
        FILL.setColor(role);
        c.drawPath(RECT_BAR, FILL);
        } finally { c.restoreToCount(offsetSave); }
    }

    /** The Wi-Fi group moved into the top slot; the arcs themselves are unchanged. */
    private static void drawRectWifi(Canvas c, int level, int fg, TrioAppearance a, String wifiStandard) {
        final int offsetSave=c.save();c.translate(a.wifiDx,a.wifiDy);
        try {
        final int save = c.save();
        c.translate(TrioGeometry.rectWifiOffsetX(), TrioGeometry.rectWifiOffsetY(a.arcStroke));
        final float rectScale = TrioGeometry.RECT_WIFI_SCALE * a.wifiScaleFactor();
        c.scale(rectScale, rectScale);
        final float right = (TrioGeometry.RECT_INK_X+TrioGeometry.RECT_INK_W
                -TrioGeometry.rectWifiOffsetX()-1f)/rectScale-TrioGeometry.W_CX;
        final float bottom = (TrioGeometry.RECT_INK_Y+TrioGeometry.RECT_INK_H
                -TrioGeometry.rectWifiOffsetY(a.arcStroke)-1f)/rectScale-TrioGeometry.W_INK_CY;
        drawWifiArcs(c,level,fg,a,wifiStandard,Float.POSITIVE_INFINITY,0f,right,bottom);
        c.restoreToCount(save);
        } finally { c.restoreToCount(offsetSave); }
    }

    private static void drawRectBolt(Canvas c, int color, TrioAppearance a) {
        final int offsetSave=c.save();c.translate(a.boltDx,a.boltDy);
        try {
        final int save = c.save();
        final float factor = a.boltScaleFactor();
        c.translate(TrioGeometry.rectBoltOffsetX(factor), TrioGeometry.rectBoltOffsetY(factor));
        c.scale(TrioGeometry.BOLT_SCALE * factor, TrioGeometry.BOLT_SCALE * factor);
        FILL.setColor(color);
        c.drawPath(BOLT, FILL);
        c.restoreToCount(save);
        } finally { c.restoreToCount(offsetSave); }
    }

    /**
     * The network type in the top slot, between the dot columns.
     *
     * <p>Sized against {@link TrioGeometry#RECT_TYPE_SCALE} like the percentage
     * is against its own, so the two read as a pair, and shrunk by
     * {@link #fitSize} if the slot is too narrow for it.
     */
    private static void drawRectType(Canvas c, String type, int fg, TrioAppearance a) {
        final int offsetSave=c.save();c.translate(a.typeDx,a.typeDy);
        try {
        final float requested = a.typeSize * TrioGeometry.RECT_TYPE_SCALE;
        applyWeight(a.typeWeight);
        final float size = fitSize(type, requested, TrioGeometry.RECT_TEXT_CLEAR, a.typeSuffixScale);
        drawType(c, type, TrioGeometry.RECT_VALUE_X, TrioGeometry.RECT_TYPE_BASELINE, size, fg, a);
        } finally { c.restoreToCount(offsetSave); }
    }

    /** The percentage, in the middle of the arrangement and at its own scale. */
    private static void drawRectValue(Canvas c, int level, int fg, TrioAppearance a) {
        final int offsetSave=c.save();c.translate(a.valueDx,a.valueDy);
        try {
        final String text = String.valueOf(level);
        final float requested = a.valueSize * TrioGeometry.RECT_VALUE_SCALE;
        applyWeight(a.valueWeight);
        final float size = fitSize(text, requested, TrioGeometry.RECT_TEXT_CLEAR);
        TEXT.setTextSize(size);
        TEXT.setColor(fg);
        c.drawText(text, TrioGeometry.RECT_VALUE_X, TrioGeometry.RECT_VALUE_BASELINE, TEXT);
        } finally { c.restoreToCount(offsetSave); }
    }

    /**
     * The colour of the lit part of the ring and the value text.
     *
     * <p>Priority: charging, then critical battery, then power-save/low battery,
     * then the framework's own foreground. {@code isDarkBackground(fg)} tells
     * which variant of a role colour to use: a light icon colour means the status
     * bar is dark, so the light-background variant applies.
     */
    static int statusColor(TrioAppearance a, TrioState state, int fg) {
        return state.chargingPaused ? pausedColor(a, fg)
                : roleColor(a, state.level, state.charging, state.powerSave, state.low, fg, state.chargingSpeed);
    }

    static int roleColor(TrioAppearance a, int level, boolean charging,
                         boolean powerSave, boolean low, int fg) {
        return roleColor(a, level, charging, powerSave, low, fg, ChargeSpeed.NORMAL);
    }

    static int roleColor(TrioAppearance a, int level, boolean charging,
                         boolean powerSave, boolean low, int fg, ChargeSpeed speed) {
        if (a == null || (!a.roleColors && !(charging && a.boltMode == Prefs.BOLT_COLOR))) {
            return fg;
        }
        final boolean dark = isDarkBackground(fg);
        if (charging) {
            return chargingColor(a, speed, fg);
        }
        if (level >= 0 && level < TrioGeometry.CRITICAL_LEVEL) {
            return dark ? a.criticalOnDark : a.criticalOnLight;
        }
        if (powerSave || low || (level >= 0 && level <= a.lowThreshold)) {
            return dark ? a.lowOnDark : a.lowOnLight;
        }
        return fg;
    }

    static int pausedColor(TrioAppearance a, int fg) {
        if (!a.roleColors) return DuoPolicy.pausedColor(fg);
        int color = isDarkBackground(fg) ? a.chargingPausedOnDark : a.chargingPausedOnLight;
        return (fg & 0xff000000) | (color & 0x00ffffff);
    }

    static int boltColor(TrioAppearance a, ChargeSpeed speed, int fg, boolean paused) {
        if(a==null) return fg;
        if (paused) return a.pausedGrayAll ? pausedColor(a, fg) : fg;
        if(!a.roleColors) return speed!=null && speed!=ChargeSpeed.NORMAL?TrioGeometry.QUICK_CHARGE:fg;
        boolean dark=isDarkBackground(fg);
        if(speed==ChargeSpeed.SUPER) return dark?a.boltSuperChargingOnDark:a.boltSuperChargingOnLight;
        if(speed==ChargeSpeed.FLASH) return dark?a.boltFlashChargingOnDark:a.boltFlashChargingOnLight;
        if(speed==ChargeSpeed.QUICK) return dark?a.boltQuickChargingOnDark:a.boltQuickChargingOnLight;
        return dark?a.boltChargingOnDark:a.boltChargingOnLight;
    }

    static int chargingColor(TrioAppearance a, ChargeSpeed speed, int fg) {
        if (a == null) return fg;
        if (!a.roleColors && a.boltMode != Prefs.BOLT_COLOR) return fg;
        boolean dark = isDarkBackground(fg);
        if (speed == ChargeSpeed.SUPER) return dark ? a.superChargingOnDark : a.superChargingOnLight;
        if (speed == ChargeSpeed.FLASH) return dark ? a.flashChargingOnDark : a.flashChargingOnLight;
        if (speed == ChargeSpeed.QUICK) return dark ? a.quickChargingOnDark : a.quickChargingOnLight;
        return dark ? a.chargingOnDark : a.chargingOnLight;
    }

    /** Pure gating shared by the renderer, preview and host frame scheduling. */
    static boolean chargeFlowActive(TrioSettings cfg, int level, boolean charging, boolean paused) {
        return cfg != null && cfg.enabled && cfg.chargeFlow && level > 0 && charging && !paused;
    }

    static float chargeFlowPhase(long nanos) {
        return chargeFlowPhase(nanos, Prefs.DEF_CHARGE_FLOW_SPEED);
    }

    static float chargeFlowPhase(long nanos, int speed) {
        long period = 160_000_000_000L / Prefs.clamp(speed, Prefs.MIN_CHARGE_FLOW_SPEED, Prefs.MAX_CHARGE_FLOW_SPEED);
        return ((nanos % period + period) % period) / (float) period;
    }

    /** Feather each end independently; the middle remains an opaque highlight. */
    static float chargeFlowGlow(float position, int gradientPercent) {
        float feather=Prefs.clamp(gradientPercent,0,50)/100f;
        if(feather==0)return .96f;
        float ramp=Math.min(1f,Math.max(0f,Math.min(position,1f-position))/feather);
        float value=(float)Math.sin(Math.PI*.5f*ramp);
        return value*value*.96f;
    }

    /** Paint the entire charged run from one continuous arc-length colour field. */
    static void drawChargeFlow(Canvas c,int level,int role,TrioAppearance a,float phase,
                               float p0,float p1,float sweep,float start) {
        ChargeFlowRenderer.draw(c,level,role,a,phase,p0,p1,sweep,start,0f);
    }

    /** The exact static charged silhouette is also the animated fill's coverage mask. */
    static void drawChargeFlowMask(Canvas c,int level,TrioAppearance a,float p0,float p1,float sweep,float start) {
        drawChargeFlowMask(c, level, a, p0, p1, sweep, start, 0f);
    }

    static void drawChargeFlowMask(Canvas c,int level,TrioAppearance a,float p0,float p1,float sweep,float start,float cut) {
        STROKE.setStyle(Paint.Style.STROKE);STROKE.setStrokeCap(Paint.Cap.ROUND);
        if(a.capsule) {
            STROKE.setStrokeWidth(a.ringStroke*TrioGeometry.CAP_STROKE_RATIO);STROKE.setColor(Color.WHITE);
            buildCapsuleOutline(CAPSULE, p0, p1, level, cut);
            c.drawPath(CAPSULE, STROKE);
        } else drawBattery(c,level,Color.WHITE,0,a,p0,p1,sweep,start,false,cut);
    }

    // ----------------------------------------------------------------- battery

    private static void drawBattery(Canvas c, int level, int role, int fg,
                                    TrioAppearance a, float gapStart, float gapEnd,
                                    float sweep, float start) {
        drawBattery(c,level,role,fg,a,gapStart,gapEnd,sweep,start,true,0f);
    }

    /** Masks omit the track: withAlpha replaces even a transparent input's alpha. */
    private static void drawBattery(Canvas c, int level, int role, int fg,
                                    TrioAppearance a, float gapStart, float gapEnd,
                                    float sweep, float start, boolean includeTrack, float cut) {
        STROKE.setStrokeWidth(a.ringStroke);
        if (a.ring && a.splitMode == 1) {
            STROKE.setStrokeCap(a.splitCap == 1 ? Paint.Cap.ROUND : Paint.Cap.BUTT);
            TrioGeometry.SplitRing shape = TrioGeometry.splitRing(a);
            if (includeTrack) {
                STROKE.setColor(withAlpha(fg, a.trackAlpha));
                splitBattery(c, shape, 1f, cut);
            }
            if (level > 0) { STROKE.setColor(role); splitBattery(c, shape, Math.min(1,level/100f), cut); }
            STROKE.setStrokeCap(Paint.Cap.ROUND);
            return;
        }

        if (includeTrack) {
            STROKE.setColor(withAlpha(fg, a.trackAlpha));
            batteryRing(c, 0f, 1f, gapStart, gapEnd, sweep, start, cut);
        }

        if (level > 0) {
            STROKE.setColor(role);
            batteryRing(c, 0f, Math.min(1f, level / 100f), gapStart, gapEnd, sweep, start, cut);
        }
    }

    /**
     * Draws the open battery arc from progress {@code from} to {@code to},
     * skipping the segment hidden behind the top gap.
     *
     * <p>Both ends are progress of the arc that is <em>actually drawn</em>, not
     * of the full path: the two segments the mouth leaves behind divide the
     * level between them, so 50% ends exactly where the left segment does and
     * the mouth never consumes any of it. Measuring over the whole path instead
     * made the level stand still across the entire width of the mouth - the
     * right half did not start filling until the level had climbed past 67%.
     *
     * <p>{@code sweep}/{@code start} are passed in rather than read from
     * {@link TrioGeometry}, because the arc's angular span depends on whether anything
     * occupies the bottom of the ring this frame - see {@code bottomOpen}.
     */
    private static void splitBattery(Canvas c, TrioGeometry.SplitRing shape, float progress, float cut) {
        float target=shape.length*progress;
        for(int side=0;side<2;side++) {
            int first=side*(TrioGeometry.SplitRing.STEPS+1);
            if(target<=shape.distance[first])break;
            float t=1;
            for(int n=1;n<=TrioGeometry.SplitRing.STEPS;n++) {
                int i=first+n;
                if(target<shape.distance[i]) {
                    float span=shape.distance[i]-shape.distance[i-1];
                    t=(n-1+(target-shape.distance[i-1])/span)/TrioGeometry.SplitRing.STEPS;
                    break;
                }
            }
            TrioGeometry.EllipseSide ellipse=shape.sides[side];
            if (side == 1 && cut > 0f) {
                float angle = (float) Math.toRadians(cutAngle(cut, ellipse.ry));
                float upper = (-angle - ellipse.start) / ellipse.sweep;
                float lower = (angle - ellipse.start) / ellipse.sweep;
                splitSegment(c, ellipse, 0f, Math.min(t, upper));
                splitSegment(c, ellipse, Math.max(0f, lower), t);
            } else splitSegment(c, ellipse, 0f, t);
        }
    }

    private static void splitSegment(Canvas c, TrioGeometry.EllipseSide ellipse, float from, float to) {
        if (to <= from) return;
        if (ellipse.rx == 0f) {
            Path line = new Path();
            line.moveTo(ellipse.x(from), ellipse.y(from));
            line.lineTo(ellipse.x(to), ellipse.y(to));
            c.drawPath(line, STROKE);
        } else {
            ARC.set(ellipse.cx - ellipse.rx, ellipse.cy - ellipse.ry,
                    ellipse.cx + ellipse.rx, ellipse.cy + ellipse.ry);
            c.drawArc(ARC, (float) Math.toDegrees(ellipse.start + ellipse.sweep * from),
                    (float) Math.toDegrees(ellipse.sweep * (to - from)), false, STROKE);
        }
    }

    private static void batteryRing(Canvas c, float from, float to, float gapStart, float gapEnd,
                                    float sweep, float start, float cut) {
        from = clamp01(from);
        to = clamp01(to);
        if (to <= from) {
            return;
        }
        final float mouthStart = clamp01(gapStart);
        final float mouthEnd = clamp01(gapEnd);
        // Path length that actually carries ink; the level is spread over it.
        final float drawn = mouthStart + (1f - mouthEnd);
        if (drawn <= 0f) {
            return;
        }
        final float visibleFrom = from * drawn;
        final float visibleTo = to * drawn;
        // First segment: visible progress [0, mouthStart] is path [0, mouthStart].
        final float firstEnd = Math.min(visibleTo, mouthStart);
        if (firstEnd > visibleFrom) {
            arcByProgress(c, visibleFrom, firstEnd, TrioGeometry.B_CX, TrioGeometry.B_CY,
                    TrioGeometry.B_R, sweep, start, cut);
        }
        // Second segment: visible progress (mouthStart, drawn] is path (mouthEnd, 1].
        final float secondFrom = Math.max(visibleFrom, mouthStart);
        if (visibleTo > secondFrom) {
            arcByProgress(c, mouthEnd + secondFrom - mouthStart, mouthEnd + visibleTo - mouthStart,
                    TrioGeometry.B_CX, TrioGeometry.B_CY, TrioGeometry.B_R, sweep, start, cut);
        }
    }

    private static void arcByProgress(Canvas c, float from, float to, float cx, float cy, float r,
                                      float sweep, float start, float cut) {
        float first = start + from * sweep;
        if (cut <= 0f) {
            arc(c, cx, cy, r, first, (to - from) * sweep);
            return;
        }
        float last = start + to * sweep;
        float angle = cutAngle(cut, r);
        float upper = Math.min(last, 360f - angle);
        if (upper > first) arc(c, cx, cy, r, first, upper - first);
        float lower = Math.max(first, 360f + angle);
        if (last > lower) arc(c, cx, cy, r, lower, last - lower);
    }

    private static void arc(Canvas c, float cx, float cy, float r, float startDeg, float sweepDeg) {
        ARC.set(cx - r, cy - r, cx + r, cy + r);
        c.drawArc(ARC, startDeg, sweepDeg, false, STROKE);
    }

    // -------------------------------------------------------------------- wifi


    private static void prepareWifiStandard(TrioAppearance a,float size,float widthScale) {
        WIFI_STANDARD_TEXT.setTextSize(size);
        // Preserve the ink height while using the spare vertical room in this narrow corner.
        WIFI_STANDARD_TEXT.setTextScaleX(widthScale);
        // ROM font aliases can return the same face for every numeric weight. Keep one
        // base outline and apply a visible, continuous stroke over the entire slider range.
        float embolden=size*WIFI_STANDARD_MAX_OUTLINE*(a.wifiStandardWeight-Prefs.MIN_WIFI_STANDARD_WEIGHT)
                /(Prefs.MAX_WIFI_STANDARD_WEIGHT-Prefs.MIN_WIFI_STANDARD_WEIGHT);
        WIFI_STANDARD_TEXT.setStrokeWidth(embolden);
        WIFI_STANDARD_TEXT.setStyle(embolden>0?Paint.Style.FILL_AND_STROKE:Paint.Style.FILL);
    }

    /** Measured badge only. None of these metrics participate in the Wi-Fi arc transform. */
    private static final class WifiBadge {
        final String standard,main;
        final int scale,weight,offsetX,offsetY;
        final float stroke,radius,dy,right,bottom,size,x,baseline,suffixX,suffixOffset,widthScale;
        final RectF mainInk,suffixInk;

        WifiBadge(TrioAppearance a,String standard,float radius,float dy,float right,float bottom,float size,float widthScale) {
            this.standard=standard;main=standard.equals("6E")?"6":standard;
            scale=a.wifiStandardScale;weight=a.wifiStandardWeight;stroke=a.arcStroke;
            offsetX=a.wifiStandardDx;offsetY=a.wifiStandardDy;
            this.radius=radius;this.dy=dy;this.right=right;this.bottom=bottom;this.size=size;this.widthScale=widthScale;
            prepareWifiStandard(a,size,widthScale);
            // Measure the same native outline at every weight, and reserve the heaviest
            // stroke once. Changing weight must not squeeze or resize the glyph again.
            WIFI_STANDARD_TEXT.setStyle(Paint.Style.FILL);WIFI_STANDARD_TEXT.setStrokeWidth(0);
            WIFI_STANDARD_TEXT.getTextBounds(main,0,main.length(),WIFI_STANDARD_INK);
            float pad=size*WIFI_STANDARD_MAX_OUTLINE/2f+0.65f;
            // Main ink starts to the right of the Wi-Fi dot. All text clears the middle arc.
            // Reclaim unused bearing/spacing, retaining one unit beyond the dot's true bounds.
            RectF dotInk=new RectF();WIFI_DOT.computeBounds(dotInk,true);
            float left=Math.min(8.5f,dotInk.right-TrioGeometry.W_CX+1f);
            x=left-WIFI_STANDARD_INK.left+pad+offsetX;
            mainInk=new RectF(x+WIFI_STANDARD_INK.left-pad,WIFI_STANDARD_INK.top-pad,
                    x+WIFI_STANDARD_INK.right+pad,WIFI_STANDARD_INK.bottom+pad);
            if(standard.equals("6E")) {
                // A top-aligned small E uses its ink bearing, not the main glyph's advance.
                prepareWifiStandard(a,size*0.3f,widthScale);
                WIFI_STANDARD_TEXT.setStyle(Paint.Style.FILL);WIFI_STANDARD_TEXT.setStrokeWidth(0);
                WIFI_STANDARD_TEXT.getTextBounds("E",0,1,WIFI_STANDARD_INK);
                pad=size*0.3f*WIFI_STANDARD_MAX_OUTLINE/2f+0.65f;
                suffixX=mainInk.right+0.4f-WIFI_STANDARD_INK.left+pad;
                suffixOffset=mainInk.top-(WIFI_STANDARD_INK.top-pad);
                suffixInk=new RectF(suffixX+WIFI_STANDARD_INK.left-pad,
                        WIFI_STANDARD_INK.top+suffixOffset-pad,
                        suffixX+WIFI_STANDARD_INK.right+pad,
                        WIFI_STANDARD_INK.bottom+suffixOffset+pad);
            } else {suffixX=0;suffixOffset=0;suffixInk=null;}
            float top=Math.min(mainInk.top,suffixInk==null?mainInk.top:suffixInk.top);
            baseline=65.25f+stroke/2f+1.5f-TrioGeometry.W_INK_CY-top+offsetY;
            mainInk.top+=baseline;mainInk.bottom+=baseline;
            if(suffixInk!=null){suffixInk.top+=baseline;suffixInk.bottom+=baseline;}
        }

        boolean matches(TrioAppearance a,String text,float r,float y,float w,float h) {
            return standard.equals(text)&&scale==a.wifiStandardScale&&weight==a.wifiStandardWeight
                    &&offsetX==a.wifiStandardDx&&offsetY==a.wifiStandardDy
                    &&stroke==a.arcStroke&&radius==r&&dy==y&&right==w&&bottom==h;
        }
        boolean fits() {return fits(mainInk)&&(suffixInk==null||fits(suffixInk));}
        private boolean fits(RectF ink) {
            // The small-size baseline is fitted at its original anchor. User offsets
            // move the result without changing its size or causing it to disappear.
            float edge=Math.min(WIFI_BADGE_RIGHT,right);
            if(ink.right-offsetX>edge||ink.bottom-offsetY>Math.min(33f,bottom))return false;
            if(!Float.isFinite(radius))return true;
            float y=Math.max(Math.abs(ink.top-offsetY+dy),Math.abs(ink.bottom-offsetY+dy));
            float x=Math.max(Math.abs(ink.left-offsetX),Math.abs(ink.right-offsetX));
            return x*x+y*y<=radius*radius;
        }
    }

    private static WifiBadge wifiBadge(TrioAppearance a,String text,float radius,float dy,float right,float bottom) {
        for(WifiBadge cached:WIFI_BADGES)
            if(cached!=null&&cached.matches(a,text,radius,dy,right,bottom))return cached;
        WifiBadge badge=fittedWifiBadge(a,text,radius,dy,right,bottom,24f*Math.min(100,a.wifiStandardScale)/100f);
        if(a.wifiStandardScale>100) {
            float base=badge==null?wifiStandardInkHeight(a,text,24f):badge.mainInk.height()-1.3f;
            float fraction=(a.wifiStandardScale-100f)/(Prefs.MAX_WIFI_STANDARD_SCALE-100f);
            float target=base+(wifiSymbolInkHeight(a)*0.95f-base)*fraction;
            float low=0.25f,high=Math.max(24f,target*4f);
            for(int i=0;i<14;i++) {
                float size=(low+high)/2f;
                if(wifiStandardInkHeight(a,text,size)<=target)low=size;else high=size;
            }
            // Large sizes are deliberate. The user owns their position; do not squeeze
            // them back into the old corner or the battery ring's interior.
            badge=new WifiBadge(a,text,radius,dy,right,bottom,low,0.85f);
        }
        WIFI_BADGES[nextWifiBadge]=badge;
        nextWifiBadge=(nextWifiBadge+1)%WIFI_BADGES.length;
        return badge;
    }

    private static float wifiSymbolInkHeight(TrioAppearance a) {
        float bottom=Math.max(TrioGeometry.W_BOTTOM,65.25f+a.arcStroke/2f);
        return bottom-(TrioGeometry.W_TOP-a.arcStroke/2f);
    }

    private static float wifiStandardInkHeight(TrioAppearance a,String text,float size) {
        String main=text.equals("6E")?"6":text;
        prepareWifiStandard(a,size,0.85f);
        WIFI_STANDARD_TEXT.setStyle(Paint.Style.FILL);WIFI_STANDARD_TEXT.setStrokeWidth(0);
        WIFI_STANDARD_TEXT.getTextBounds(main,0,main.length(),WIFI_STANDARD_INK);
        return WIFI_STANDARD_INK.bottom-WIFI_STANDARD_INK.top+size*WIFI_STANDARD_MAX_OUTLINE;
    }

    /** Keep the previous small/default sizes, then grow above 100% toward the full Wi-Fi height. */
    private static WifiBadge fittedWifiBadge(TrioAppearance a,String text,float radius,float dy,
                                              float right,float bottom,float requested) {
        WifiBadge badge=new WifiBadge(a,text,radius,dy,right,bottom,requested,0.85f);
        if(badge.fits())return badge;
        float low=0.25f,high=requested;
        badge=new WifiBadge(a,text,radius,dy,right,bottom,low,0.85f);
        if(!badge.fits())return null;
        for(int i=0;i<12;i++) {
            float size=(low+high)/2f;
            WifiBadge candidate=new WifiBadge(a,text,radius,dy,right,bottom,size,0.85f);
            if(candidate.fits()){low=size;badge=candidate;}else high=size;
        }
        return badge;
    }

    /** Reserve the actual enlarged marker in the host instead of clipping it or shrinking its font. */
    static TrioSizing.Bounds includeWifiStandardBounds(TrioAppearance a,TrioSizing.Bounds original) {
        if(!a.showWifiStandard||!a.ownsWifi()
                ||a.wifiStandardScale<=100&&a.wifiStandardDx==0&&a.wifiStandardDy==0)return original;
        float[] box={original.x,original.y,original.x+original.width,original.y+original.height};
        if(a.ring) {
            // Reveal fallback Wi-Fi slots too: a type/percentage ahead of Wi-Fi can
            // disappear while the measured host remains mounted. Charging can only
            // hide Wi-Fi, so an unplugged frame with missing readings covers both.
            int[] parts=a.ring(-1,false,3,"",0,true).parts;
            for(int z=0;z<3;z++)if(parts[z]==Prefs.PART_WIFI) {
                float extra=Math.max(0,a.arcStroke-TrioGeometry.W_STROKE),width=78f-a.ringStroke;
                float height=z==0?TrioGeometry.DOT_BOX_TOP:z==1?TrioGeometry.DOT_BOX_CENTRE:TrioGeometry.DOT_BOX_BOTTOM;
                float room=a.splitMode==1&&z!=1?Math.min(width,TrioGeometry.splitOpeningWidth(a,z)):width;
                float scale=Math.min(room/(TrioGeometry.W_INK_W+extra),height/(TrioGeometry.W_INK_H+extra))*a.wifiScaleFactor();
                if(scale<=0)continue;
                float cy=a.splitMode==1?alignedY(a,z,(TrioGeometry.W_INK_H+extra)*scale/2):TrioGeometry.ZONE_CY[z];
                float radius=z==1?(TrioGeometry.B_R-a.ringStroke/2f-1.5f)/scale:Float.POSITIVE_INFINITY;
                includeWifiBadge(box,a,TrioGeometry.B_CX,cy,scale,radius,(cy-TrioGeometry.B_CY)/scale,
                        (TrioGeometry.INK_X+TrioGeometry.INK_W-TrioGeometry.B_CX-1f)/scale,
                        (TrioGeometry.INK_Y+TrioGeometry.INK_H-cy-1f)/scale);
            }
        } else if(a.capsule) {
            float stroke=a.ringStroke*TrioGeometry.CAP_STROKE_RATIO;
            int[] parts = a.capsule(-1,false,3,"",0,true).parts;
            float scale=TrioGeometry.capWifiScale(stroke)*a.wifiScaleFactor();
            if(scale>0)for(int z=0;z<parts.length;z++)if(parts[z]==Prefs.PART_WIFI) {
                boolean opening=z==0||z==2;
                float cx=opening?TrioGeometry.CAP_INK_X+TrioGeometry.capInkW()/2:
                        z==3?TrioGeometry.capLeftIconCx(stroke,Prefs.PART_WIFI)+a.capsuleLeftDx:
                        TrioGeometry.capRightIconCx(stroke,Prefs.PART_WIFI)+a.capsuleRightDx;
                float cy=opening?TrioGeometry.capOpeningCy(z==0,stroke):
                        TrioGeometry.capInteriorCy(stroke)+(z==3?a.capsuleLeftDy:a.capsuleRightDy);
                float cellScale = scale, rightEdge = TrioGeometry.capReadingEdge(stroke,false);
                if ((a.capsuleColumns == 3 || a.capsuleCentered) && !opening) {
                    int column = z == 3 ? 0 : z == Prefs.ZONE_CAPSULE_MIDDLE ? 1 : 2;
                    float dx = column == 0 ? a.capsuleLeftDx : column == 2 ? a.capsuleRightDx : 0;
                    float dy = column == 0 ? a.capsuleLeftDy : column == 2 ? a.capsuleRightDy : 0;
                    cy = TrioGeometry.capInteriorCy(stroke) + dy;
                    // Either neighbour can disappear between updates. Reserve for
                    // both the single and paired positions without moving the arcs.
                    for (int columns = a.capsuleCentered ? 1 : 3; columns <= a.capsuleColumns; columns++) {
                        float width = cellWidth(stroke, columns);
                        cx = cellCentre(stroke, columns, column) + dx;
                        cellScale = capsuleWifiScale(stroke,a,width);
                        includeWifiBadge(box,a,cx,cy,cellScale,Float.POSITIVE_INFINITY,0,
                                (width/2-1f)/cellScale,
                                (TrioGeometry.capInteriorBottom(stroke)-cy-1f)/cellScale);
                    }
                    continue;
                }
                includeWifiBadge(box,a,cx,cy,cellScale,Float.POSITIVE_INFINITY,0,
                        opening?WIFI_BADGE_RIGHT:(rightEdge-cx-1f)/cellScale,
                        ((opening?TrioGeometry.CAP_INK_BOTTOM:TrioGeometry.capInteriorBottom(stroke))-cy-1f)/cellScale);
            }
        } else if(a.rect(100,false,3,"5G",2).wifi) {
            float scale=TrioGeometry.RECT_WIFI_SCALE*a.wifiScaleFactor();
            float cx=TrioGeometry.rectWifiOffsetX()+TrioGeometry.W_CX*scale;
            float cy=TrioGeometry.rectWifiOffsetY(a.arcStroke)+TrioGeometry.W_INK_CY*scale;
            includeWifiBadge(box,a,cx,cy,scale,Float.POSITIVE_INFINITY,0,
                    (TrioGeometry.RECT_INK_X+TrioGeometry.RECT_INK_W-cx-1f)/scale,
                    (TrioGeometry.RECT_INK_Y+TrioGeometry.RECT_INK_H-cy-1f)/scale);
        }
        return new TrioSizing.Bounds(box[0],box[1],box[2]-box[0],box[3]-box[1]);
    }

    private static void includeWifiBadge(float[] box,TrioAppearance a,float cx,float cy,float scale,
                                         float radius,float dy,float right,float bottom) {
        // Reserve every supported label so a Wi-Fi protocol transition never changes host size.
        for(String standard:new String[]{"4","5","6","6E","7"}) {
            WifiBadge badge=wifiBadge(a,standard,radius,dy,right,bottom);
            if(badge==null)continue;
            for(int i=0;i<(badge.suffixInk==null?1:2);i++) {
                RectF ink=i==0?badge.mainInk:badge.suffixInk;
                box[0]=Math.min(box[0],cx+ink.left*scale-1);
                box[1]=Math.min(box[1],cy+ink.top*scale-1);
                box[2]=Math.max(box[2],cx+ink.right*scale+1);
                box[3]=Math.max(box[3],cy+ink.bottom*scale+1);
            }
        }
    }

    private static void drawWifiArcs(Canvas c,int level,int fg,TrioAppearance a,String standard,
                                     float radius,float dy,float right,float bottom) {
        drawWifiArcsRaw(c,level,fg,a);
        if(standard==null||standard.isEmpty()||level<0)return;
        WifiBadge badge=wifiBadge(a,standard,radius,dy,right,bottom);
        if(badge==null)return;
        prepareWifiStandard(a,badge.size,badge.widthScale);WIFI_STANDARD_TEXT.setColor(fg);
        c.drawText(badge.main,TrioGeometry.W_CX+badge.x,
                TrioGeometry.W_INK_CY+badge.baseline,WIFI_STANDARD_TEXT);
        if(badge.suffixInk!=null) {
            prepareWifiStandard(a,badge.size*0.3f,badge.widthScale);
            c.drawText("E",TrioGeometry.W_CX+badge.suffixX,
                    TrioGeometry.W_INK_CY+badge.baseline+badge.suffixOffset,WIFI_STANDARD_TEXT);
        }
    }

    private static void drawWifiArcsRaw(Canvas c, int level, int fg, TrioAppearance a) {
        STROKE.setStrokeWidth(a.arcStroke);
        STROKE.setColor(fg);
        if (level >= 3) {
            arc(c, TrioGeometry.W_CX, TrioGeometry.W1_CY, TrioGeometry.W1_R,
                    TrioGeometry.W1_START, TrioGeometry.W1_SWEEP);
            arc(c, TrioGeometry.W_CX, TrioGeometry.W2_CY, TrioGeometry.W2_R,
                    TrioGeometry.W2_START, TrioGeometry.W2_SWEEP);
        } else if (level == 2) {
            arc(c, TrioGeometry.W_CX, TrioGeometry.W2_CY, TrioGeometry.W2_R,
                    TrioGeometry.W2_START, TrioGeometry.W2_SWEEP);
        }
        if (level >= 1 || (level == 0 && (a.duoMode || a.followsTypePosition()))) {
            FILL.setColor(fg);
            c.drawPath(WIFI_DOT, FILL);
        }
    }

    // ------------------------------------------------------------- level dots


    // ------------------------------------------------- out-of-ring signal

    /**
     * Scratch for one capsule bar; rewritten every draw, never kept.
     *
     * <p>The out-of-ring reading is painted on a view of its own rather than
     * inside the glyph's {@code onDraw}, but never reentrantly: it is one view
     * per battery container, and a container paints its children one at a time.
     */
    private static final RectF OUT_BAR = new RectF();

    /**
     * Resolves the two readings the out-of-ring glyph draws: the capsule row, and
     * the dot row beneath it.
     *
     * <p>Row one is the first SIM that answered and row two the second, which is
     * also why the dot row disappears when only one SIM answered. Four ascending
     * bars is what a lone reading looks like, so a single SIM must not be split
     * across two rows just to fill the space.
     *
     * <p>{@code dataSimOnly} collapses the pair the other way: the reading that
     * matters is the data SIM's, and the other one is dropped whether or not it
     * answered. The data SIM keeps the bars, because that is the shape a lone
     * reading has.
     *
     * <p>When telephony never answered, the aggregate reading the glyph itself
     * uses is the last resort, so a missing subscription list does not leave the
     * out-of-ring glyph blank while the in-ring one still reads a level.
     *
     * @param out receives {@code {barLevel, dotLevel}}; a dot level of {@code -1}
     *            means "no second row", and a bar level of {@code -1} means
     *            "nothing to read"
     */
    static int outSignalLevels(boolean dataSimOnly, int mobileLevel, int[] slotLevels,
                               int dataSlot, int[] out) {
        int slot = DuoPolicy.primarySlot(dataSlot, slotLevels);
        out[0] = slot < 0 ? mobileLevel : slotLevels[slot];
        out[1] = !dataSimOnly && slot >= 0 ? slotLevels[1 - slot] : -1;
        return slot;
    }

    /** One measured unit for the outside strip, shared by SystemUI and the editor. */
    static final class OutsideSignal {
        private static final float PAIR_WIDTH = 2.2f;
        private static final float HEADROOM = 1f / 6f;
        private final int[] levels = {-1, -1};
        private int firstSlot;
        private String first = "", second = "";
        private boolean pair;

        boolean update(TrioAppearance a, int mobile, int[] slots, int dataSlot,
                       String primaryType, String[] slotTypes, boolean wifi) {
            int oldFirst = levels[0], oldSecond = levels[1];
            boolean oldPair = pair;
            // Side by side uses physical slot order even when SIM 2 carries data.
            // Stacked bars and the single-data-line option put the data SIM first.
            int preferred = a.parallelSignal && !a.dataSimOnly ? 0 : dataSlot;
            int slot = outSignalLevels(a.dataSimOnly, mobile, slots, preferred, levels);
            firstSlot = Math.max(0, slot);
            pair = a.parallelSignal && levels[1] >= 0;
            String left = "", right = "";
            if (a.combinedSignal() && levels[0] >= 0) {
                left = a.visibleMobileType(a.parallelSignal && slot >= 0
                        ? slotTypes[slot] : primaryType, wifi);
                if (pair) right = a.visibleMobileType(slotTypes[1 - slot], wifi);
            }
            boolean changed = oldFirst != levels[0] || oldSecond != levels[1] || oldPair != pair
                    || !first.equals(left) || !second.equals(right);
            first = left;
            second = right;
            return changed;
        }

        boolean paired() { return pair; }
        boolean labelled() { return !first.isEmpty() || !second.isEmpty(); }

        int width(int baseHeight, TrioAppearance a) {
            int column = outSignalWidth(baseHeight, a);
            return pair ? Math.round(column * PAIR_WIDTH) : column;
        }

        int height(int baseHeight) {
            return labelled() ? baseHeight + Math.round(baseHeight * HEADROOM) : baseHeight;
        }

        private int columnWidth(int width) { return pair ? Math.round(width / PAIR_WIDTH) : width; }

        // Use one inset even if only one SIM has reported a network type.
        private int inset(int height) {
            return labelled() ? height - Math.round(height / (1f + HEADROOM)) : 0;
        }

        /** Use the exact terminal bar/dot geometry, including user offsets and the label inset. */
        void targets(SignalSink sink, int width, int height, TrioAppearance a) {
            int column = columnWidth(width), top = inset(height);
            drawStack(null, column, height - top, levels[0], pair ? -1 : levels[1], 0, a,
                    a.mobileDx, a.mobileDy, sink, firstSlot, 0, top);
            if (pair) drawStack(null, column, height - top, levels[1], -1, 0, a,
                    a.mobileDx, a.mobileDy, sink, 1 - firstSlot, width - column, top);
        }

        void draw(Canvas c, int width, int height, int fg, TrioAppearance a) {
            int column = columnWidth(width);
            int inset = inset(height);
            drawColumn(c, column, height, inset, levels[0], pair ? -1 : levels[1], fg, first, a);
            if (pair) {
                int save = c.save();
                c.translate(width - column, 0);
                drawColumn(c, column, height, inset, levels[1], -1, fg, second, a);
                c.restoreToCount(save);
            }
        }

        private static void drawColumn(Canvas c, int width, int height, int inset, int bars,
                                       int dots, int fg, String type, TrioAppearance a) {
            int signalHeight = height - inset;
            if (!type.isEmpty()) {
                float scale = signalScale(width, signalHeight, a.mobileDx, a.mobileDy);
                float left = signalLeft(width, scale, a.mobileDx);
                float baseline = signalBaseline(signalHeight, dots >= 0, scale, a.mobileDy);
                float gap = Math.max(1f, TrioGeometry.STACK_BAR_W * scale * .24f);
                // Fit above the second bar and stop before the third, including font overhang.
                float room = 2f * TrioGeometry.STACK_PITCH * scale - gap;
                float bottom = inset + baseline - TrioGeometry.STACK_BAR_H[1] * scale - gap;
                if (room > 0 && bottom > 0) {
                    applyWeight(a.typeWeight);
                    float requested = TrioGeometry.STACK_INK_H * scale * a.outTypeSize / a.outSignalSize;
                    float size = fitSize(type, requested, room, a.typeSuffixScale);
                    float reach = centredTextReach(type, size, a.typeSuffixScale);
                    if (2f * reach > room) size *= room / (2f * reach);
                    float ink = textInkHeight(type, size);
                    if (ink > bottom) {
                        size *= bottom / ink;
                        textInkHeight(type, size);
                    }
                    drawType(c, type, left + room * .5f, bottom - Math.max(0, TEXT_INK.bottom), size, fg, a);
                }
            }
            int save = c.save();
            c.translate(0f, inset);
            drawOutSignal(c, width, signalHeight, bars, dots, fg, a);
            c.restoreToCount(save);
        }
    }

    /**
     * How much of the reference box the drawing actually fills, with or without a
     * dot row. Used to centre the ink inside a box that is always
     * {@link TrioGeometry#STACK_INK_H} tall.
     *
     * <p>Deliberately no longer what the scale is divided by. It used to be, and
     * that made a reading without a dot row divide its pixels by a box 209/150
     * times shorter - so the very same four bars came out 1.39x taller beside no
     * dot row than beside one, and the single-SIM reading towered over the
     * dual-SIM one. The box is the reading's frame, not its content.
     */
    static float outSignalInkH(boolean dots) {
        return dots ? TrioGeometry.STACK_INK_H
                : TrioGeometry.STACK_BAR_H[TrioGeometry.STACK_COLUMNS - 1];
    }

    /**
     * The pixel height of the reading's box at the user's {@code sizeDp}, on a
     * display of the given {@code density}.
     *
     * <p>Deliberately independent of any view: the reading's size used to be a
     * share of the row it stood in, so MIUI laying that row out taller - which
     * is exactly what pulling the control centre down does, 88px to 134px on the
     * test device - made the reading grow with it. A dp is fixed.
     *
     * <p>One box for both shapes: a reading with a dot row and one without are
     * given the same box, so switching between them - a second SIM answering, or
     * the data-SIM-only switch - resizes nothing.
     */
    static int outSignalHeight(int sizeDp, float density) {
        if (sizeDp <= 0 || density <= 0f) {
            return 0;
        }
        return Math.max(1, Math.round(sizeDp * density));
    }

    /**
     * The pixel width that gives a box {@code height} pixels tall the reference
     * aspect, dot row or not.
     */
    static int outSignalHeight(int sizeDp,float density,TrioAppearance a) {
        int inkHeight=outSignalHeight(sizeDp,density);
        return inkHeight+(int)Math.ceil(2f*Math.abs(a.mobileDy)*inkHeight/TrioGeometry.STACK_INK_H);
    }

    static int outSignalWidth(int height,TrioAppearance a) {
        if(a.mobileDy==0)return outSignalWidth(height)+(int)Math.ceil(2f*Math.abs(a.mobileDx)*height/TrioGeometry.STACK_INK_H);
        float scale=height/(TrioGeometry.STACK_INK_H+2f*Math.abs(a.mobileDy));
        return Math.max(1,Math.round(TrioGeometry.STACK_INK_W*scale))+(int)Math.ceil(2f*Math.abs(a.mobileDx)*scale);
    }

    static int outSignalWidth(int height) {
        if (height <= 0) {
            return 0;
        }
        return Math.max(1,
                Math.round(height * TrioGeometry.STACK_INK_W / TrioGeometry.STACK_INK_H));
    }

    /**
     * Paints the out-of-ring reading into a canvas of its own, in that canvas's
     * pixel space.
     *
     * <p>Laid out from the reference image's own units rather than from the
     * glyph's 120x120 design space: this reading is not inside the ring, and
     * scaling it by the ink box above would tie a status bar height to a number
     * that describes a battery. The reference units are uniform in both axes, so
     * one scale factor keeps the bar steps, the pitch and the round caps in the
     * proportions the reference draws.
     *
     * <p>A reading below four lights its remaining bars in the track colour
     * instead of drawing a partial row: the row length is the reading, and the
     * unlit part of it is what says how much is missing.
     *
     * @return whether anything was painted
     */
    static boolean drawOutSignal(Canvas c, int width, int height, int bars, int dots,
                                 int fg, TrioAppearance a) {
        return drawStack(c, width, height, bars, dots, fg, a, a.mobileDx, a.mobileDy, null, 0, 0, 0);
    }

    private static float signalScale(float width, float height, float dx, float dy) {
        return Math.min(width / (TrioGeometry.STACK_INK_W + 2f * Math.abs(dx)),
                height / (TrioGeometry.STACK_INK_H + 2f * Math.abs(dy)));
    }

    private static float signalLeft(float width, float scale, float dx) {
        return (width - TrioGeometry.STACK_INK_W * scale) / 2f + dx * scale;
    }

    private static float signalBaseline(float height, boolean dots, float scale, float dy) {
        return (height - outSignalInkH(dots) * scale) / 2f
                + (TrioGeometry.STACK_BAR_H[TrioGeometry.STACK_COLUMNS - 1] + dy) * scale;
    }

    private static boolean drawStack(Canvas c, float width, float height, int bars, int dots,
                                     int fg, TrioAppearance a, float dx, float dy,
                                     SignalSink sink, int slot, float x, float y) {
        if (bars < 0 || width <= 0 || height <= 0) {
            return false;
        }
        final boolean dotRow = dots >= 0;
        final float scale = signalScale(width, height, dx, dy);
        if (scale <= 0f) {
            return false;
        }
        final int columns = TrioGeometry.STACK_COLUMNS;
        final float x0 = signalLeft(width, scale, dx);
        final float baseline = signalBaseline(height, dotRow, scale, dy);
        final float barW = TrioGeometry.STACK_BAR_W * scale;
        final float radius = barW / 2f;
        final float dotR = TrioGeometry.STACK_DOT_D * scale / 2f;
        final float dotCy = baseline
                + (TrioGeometry.STACK_DOT_GAP + TrioGeometry.STACK_DOT_D / 2f) * scale;
        final int inactive = withAlpha(fg, a.signalTrackAlpha);
        for (int i = 0; i < columns; i++) {
            final float left = x0 + i * TrioGeometry.STACK_PITCH * scale;
            float h = TrioGeometry.STACK_BAR_H[i] * scale;
            if ((sink == null || !sink.mark(slot, i, x + left + radius, y + baseline - h / 2,
                    radius, h / 2, i < bars)) && c != null) {
                FILL.setColor(i < bars ? fg : inactive);
                OUT_BAR.set(left, baseline - h, left + barW, baseline);
                c.drawRoundRect(OUT_BAR, radius, radius, FILL);
            }
            if (dotRow && (sink == null || !sink.mark(1 - slot, i, x + left + radius, y + dotCy,
                    dotR, dotR, i < dots)) && c != null) {
                FILL.setColor(i < dots ? fg : inactive);
                c.drawCircle(left + radius, dotCy, dotR, FILL);
            }
        }
        return true;
    }

    // ------------------------------------------------------------ top gap fill

    /**
     * Installs {@code weight} on {@link #TEXT}, skipping the work when that
     * weight is already the installed one. Every draw runs inside onDraw, so the
     * cached comparison keeps a per-frame {@code Typeface} allocation off the hot
     * path. The percentage and the network type share this cache because they
     * share the paint; when they differ both pay one swap per frame, which
     * {@link Typeface#create(Typeface, int, boolean)} answers from its own cache.
     *
     * <p>The font generation is part of the cache key. Without it a weight that
     * did not change would skip the swap even though the face behind it did, and a
     * newly picked font would not appear until something else happened to move
     * the weight.
     */
    private static void applyWeight(int weight) {
        if (weight == sTextWeight && sTextGeneration == sFontGeneration) {
            return;
        }
        TEXT.setTypeface(typefaceFor(weight));
        // Always set, never only when true: a leftover synthetic embolden from a
        // heavier weight would otherwise thicken a face that should be plain.
        TEXT.setFakeBoldText(fakeBoldFor(weight));
        sTextWeight = weight;
        sTextGeneration = sFontGeneration;
    }




    /**
     * Draws the network type at {@code x} on {@code baseline}, shrinking the
     * trailing "A" when the user asked for it.
     *
     * <p>{@code Canvas.drawText(CharSequence, ...)} does <em>not</em> apply
     * spans - only a {@code TextPaint} through {@code StaticLayout} does - so
     * the two sizes are drawn as two runs. The {@link Paint} is left aligned for
     * the duration: {@link #TEXT} is centred, and centring each run separately
     * would stack them on the same spot instead of setting them side by side.
     *
     * <p>The suffix shares the main run's baseline, which is what puts its foot
     * on the same line as the "5G" rather than dropping it into the ring.
     *
     * @param x the centre of the whole label: the single-run path passes it
     *          straight to a centred {@link Paint}, and the two-run path uses it
     *          to centre the block it composes
     */
    /**
     * Sets the shared paint's alignment for one cell's reading.
     *
     * <p>An explicit answer from the caller, never inferred from the coordinate. It WAS
     * inferred, by testing whether the anchor passed in was still the capsule's inner
     * edge - and that test broke the moment the left cell could be nudged: the nudge is
     * added to the anchor before the draw, so dx = 0 read as "left-aligned" while dx = 1
     * read as "centred". Half a label sits between those two answers, so the cell snapped
     * sideways by half its own width as soon as it was nudged off zero, and only then
     * began moving a unit at a time. The alignment is a property of WHICH CELL is drawn,
     * which the caller already knows, so it is passed in rather than guessed.
     */
    private static void alignFor(SlotAlign align) {
        TEXT.setTextAlign(align.paint());
    }

    /**
     * How a capsule reading sits in the space it was given.
     *
     * <p>Three answers, not two, and the third is the point: the capsule's left cell reads
     * from the shape's inner edge and its right cell reads TO it, so the pair frames the
     * interior the way a line of text frames a column. The right cell used to be CENTRED in
     * its own slot, which left a gap of whatever the slot had spare between the reading and
     * the outline - so widening the slot moved the number's left edge instead of its right
     * one, and the pair stopped looking like two columns against the two ends.
     *
     * <p>An opening is a full-width row and stays centred: it spans the whole capsule, so
     * there is no edge for it to sit against.
     */
    enum SlotAlign {
        /** Against the interior's left edge: the capsule's left cell. */
        LEFT(Paint.Align.LEFT),
        /** Centred in its row: an opening, and every arrangement but the capsule. */
        CENTRE(Paint.Align.CENTER),
        /** Against the interior's right edge: the capsule's right cell. */
        RIGHT(Paint.Align.RIGHT);

        final Paint.Align paint;

        SlotAlign(Paint.Align paint) {
            this.paint = paint;
        }

        Paint.Align paint() {
            return paint;
        }

        /** The old boolean's two cases, for the callers that only knew centred or not. */
        static SlotAlign of(boolean startAligned) {
            return startAligned ? LEFT : CENTRE;
        }
    }

    /** Centred label, the form every arrangement but the capsule's left cell wants. */
    private static void drawType(Canvas c, String type, float x, float baseline,
                                 float size, int fg, TrioAppearance a) {
        drawType(c, type, x, baseline, size, fg, a, SlotAlign.CENTRE);
    }

    private static void drawType(Canvas c, String type, float x, float baseline,
                                 float size, int fg, TrioAppearance a,
                                 SlotAlign align) {
        if (!TrioGeometry.hasShrunkSuffix(type, a.typeSuffixScale)) {
            TEXT.setTextAlign(align.paint());
            TEXT.setTextSize(size);
            TEXT.setColor(fg);
            c.drawText(type, x, baseline, TEXT);
            return;
        }
        final String base = TrioGeometry.typeBase(type);
        final String suffix = String.valueOf(TrioGeometry.TYPE_SUFFIX);
        final float suffixSize = size * a.typeSuffixScale / 100f;
        // Measure both runs, then place them as one block. The block is what the alignment
        // applies to - its start, its centre or its end - because the shrunk suffix is part
        // of the label, not a second thing beside it.
        TEXT.setTextAlign(Paint.Align.LEFT);
        TEXT.setColor(fg);
        TEXT.setTextSize(size);
        final float baseWidth = TEXT.measureText(base);
        TEXT.setTextSize(suffixSize);
        final float suffixWidth = TEXT.measureText(suffix);
        final float blockWidth = baseWidth + suffixWidth;
        final float left;
        switch (align) {
            case LEFT:
                left = x;
                break;
            case RIGHT:
                left = x - blockWidth;
                break;
            default:
                left = x - blockWidth * 0.5f;
                break;
        }
        TEXT.setTextSize(size);
        c.drawText(base, left, baseline, TEXT);
        float cursor = left + baseWidth;
        TEXT.setTextSize(suffixSize);
        c.drawText(suffix, cursor, baseline, TEXT);
        // Restore the shared paint's centred default: every other text draw in
        // this renderer relies on it, and this method is not the last per frame.
        TEXT.setTextAlign(Paint.Align.CENTER);
    }

    /**
     * Largest font size at which {@code text} fits in {@code clearWidth} design
     * units, capped by {@code requested}. "100" is far wider than "9", so a
     * long value shrinks instead of overrunning the ring.
     */
    private static float fitSize(String text, float requested, float clearWidth) {
        return fitSize(text, requested, clearWidth, 100);
    }

    /**
     * The same fit, measuring the label the way {@link #drawType} will lay it
     * out: a shrunk trailing "A" carries only {@code scalePercent} of the main
     * size, so it takes less room and the main run is left correspondingly
     * larger. Measuring the whole string at {@code requested} would shrink a
     * label that in fact fits.
     */
    private static float fitSize(String text, float requested, float clearWidth,
                                 int scalePercent) {
        if (clearWidth <= 0f) {
            return requested;
        }
        TEXT.setTextSize(requested);
        final float width = measureType(text, requested, scalePercent);
        if (width <= clearWidth || width <= 0f) {
            return requested;
        }
        return requested * (clearWidth / width);
    }

    /**
     * Width of {@code text} at {@code size}, with the trailing suffix scaled.
     *
     * <p>Leaves {@link #TEXT} at {@code size}, which is what every caller wants
     * next: {@link #fitSize} returns and the draw path re-sets the size anyway.
     */
    private static float measureType(String text, float size, int scalePercent) {
        if (!TrioGeometry.hasShrunkSuffix(text, scalePercent)) {
            TEXT.setTextSize(size);
            return TEXT.measureText(text);
        }
        TEXT.setTextSize(size);
        final float base = TEXT.measureText(TrioGeometry.typeBase(text));
        TEXT.setTextSize(size * scalePercent / 100f);
        final float suffix = TEXT.measureText(String.valueOf(TrioGeometry.TYPE_SUFFIX));
        TEXT.setTextSize(size);
        return base + suffix;
    }

    // ----------------------------------------------------------------- helpers

    private static float clamp01(float v) {
        return v < 0f ? 0f : (v > 1f ? 1f : v);
    }

    static int withAlpha(int color, int alpha) {
        return (color & 0x00FFFFFF) | ((alpha & 0xFF) << 24);
    }

    /**
     * Pixels per design unit for a host of this size: the uniform scale that
     * fits the 120x120 design box into the view, i.e. the same factor
     * {@link #drawInto} applies to its canvas. Anything drawn outside the
     * canvas (the out-of-ring network type label) has to convert its design-unit
     * size with this, or it will not match the glyph next to it.
     */
    static float inkScale(int w, int h) {
        return inkScale(w, h, TrioGeometry.INK_W, TrioGeometry.INK_H);
    }

    /**
     * The fit for whichever arrangement is selected. The settings preview draws
     * its own label beside the glyph, so it has to know the same factor
     * {@link #drawInto} will use - and that depends on the style.
     */
    static float inkScale(int w, int h, boolean rect) {
        return rect
                ? inkScale(w, h, TrioGeometry.RECT_INK_W, TrioGeometry.RECT_INK_H)
                : inkScale(w, h);
    }

    /**
     * The same fit, chosen by the stored style.
     *
     * <p>Distinct from the boolean overload above because the capsule is a third
     * ink box rather than a variant of one of the other two - and because the
     * out-of-ring label has to agree with whichever arrangement is in force.
     */
    static float inkScale(int w, int h, int style) {
        if (style == Prefs.STYLE_RECT) {
            return inkScale(w, h, TrioGeometry.RECT_INK_W, TrioGeometry.RECT_INK_H);
        }
        if (style == Prefs.STYLE_CAPSULE) {
            // The banded box: the capsule plus the strip either opening draws in. See
            // TrioGeometry.CAP_INK_TOP - the box grew in HEIGHT only, so the width-driven fit
            // is unchanged and the capsule is the pixels it always was.
            return inkScale(w, h, TrioGeometry.capInkW(),
                    TrioGeometry.CAP_INK_BOTTOM - TrioGeometry.CAP_INK_TOP);
        }
        return inkScale(w, h);
    }

    /**
     * The same fit for an arbitrary ink box. The two arrangements have different
     * ink extents, so the scale that fits one does not fit the other.
     */
    static float inkScale(int w, int h, float inkW, float inkH) {
        if (w <= 0 || h <= 0) {
            return 0f;
        }
        return Math.min(w / inkW, h / inkH);
    }

    /**
     * The concrete mapping from the 120x120 design box onto a canvas of this
     * size, as {@code {scale, translateX, translateY}}.
     *
     * <p>This is the whole point of the method existing separately: the drawing
     * path and the settings screen's tappable zones must agree about where a
     * design-space point lands, or a hot spot ends up beside the thing it names.
     * Writing the fit out a second time at the hit-testing end would be a second
     * source of truth for the same arithmetic, and the two would drift the first
     * time either one changed.
     *
     * <p>Callers apply it in this order, exactly as the canvas does: translate by
     * the returned offsets, then scale by the returned factor. Canonically
     * {@code device = design * scale + translate}.
     *
     * @param out receives {@code {scale, translateX, translateY}}; untouched when
     *            the method returns false
     * @return false when there is nothing to draw into, with {@code out} left
     *         alone so a caller cannot accidentally use a stale transform
     */
    static boolean designTransform(int w, int h, TrioAppearance appearance, float[] out) {
        return designTransform(w, h, appearance, out, false);
    }

    static boolean designTransform(int w, int h, TrioAppearance appearance, float[] out, boolean outside) {
        if (w <= 0 || h <= 0 || appearance == null || out == null || out.length < 3) {
            return false;
        }
        TrioSizing.Bounds bounds=TrioSizing.bounds(appearance, outside);
        float scale=inkScale(w,h,bounds.width,bounds.height)*Math.min(1f,appearance.glyphFit());
        return TrioSizing.transform(w,h,appearance,scale,out,outside);
    }

    /**
     * The shared text face at a numeric weight. The settings app and the hooked
     * side have to agree on it, and so do the in-canvas glyph and the label view
     * drawn beside it.
     *
     * <p>With a custom font loaded this builds on the user's file instead of the
     * system family. The weight overload still runs, because a font that does
     * carry several weights should use them; for the common single-weight file it
     * returns that one face unchanged, and {@link #fakeBoldFor} supplies the
     * visible difference on top.
     */
    static Typeface typefaceFor(int weight) {
        final Typeface custom = currentFont.face;
        return Typeface.create(custom != null ? custom : TEXT_BASE, weight, false);
    }

    /**
     * Dresses a real {@code TextView} in the shared face at {@code weight}.
     *
     * <p>The canvas path has {@link #applyWeight} to set the face and the embolden
     * flag together, but a view carries them in two places - the view's own
     * typeface and its paint's fake-bold flag - so the pairing belongs here rather
     * than repeated at every call site. Without the paint half, a single-weight
     * custom file leaves the weight sliders looking dead.
     *
     * <p>Unconditional work, guarded by the caller. Its callers already remember
     * "what did I install last time" as a plain number - see {@code PerfLabel} and
     * {@code OutTypeLabel} - and they add {@link #fontGeneration()} to that test.
     * Comparing the installed {@link Typeface} here instead would be wrong:
     * {@code Typeface.create} is only documented to answer an equal face rather
     * than the same instance, so an identity compare can fail on every pass and,
     * because the embolden flag forces a re-layout, put the view into a layout
     * loop.
     */
    static void styleTextView(android.widget.TextView view, int weight) {
        if (view == null) {
            return;
        }
        view.setTypeface(typefaceFor(weight));
        // Always set, never only when true: a leftover synthetic embolden from a
        // heavier weight would otherwise thicken a face that should be plain.
        view.getPaint().setFakeBoldText(fakeBoldFor(weight));
        // The face and the embolden flag both change the measured width, and a
        // TextView keeps its layout until it is asked to re-measure.
        view.requestLayout();
    }

    /**
     * Bumped whenever the loaded font changes.
     *
     * <p>A view's own "last weight" memory is not enough on its own: picking a new
     * font can leave the weight untouched, and the stored number would then say
     * "nothing to do" while the face behind it had moved. Callers fold this into
     * that test so a font swap reaches them exactly once.
     */
    static int fontGeneration() {
        return sFontGeneration;
    }

    // ----------------------------------------------------------- path builders

    /** The charging bolt outline, in 120x120 design units. */
    private static Path buildBolt() {
        final Path p = new Path();
        p.moveTo(62.1f, 2.2f);
        p.quadTo(62.8f, 2.5f, 62.6f, 3.3f);
        p.lineTo(61.2f, 7.8f);
        p.lineTo(65.9f, 7.8f);
        p.quadTo(66.9f, 7.8f, 67.3f, 8.6f);
        p.quadTo(67.6f, 9.3f, 67.0f, 10.0f);
        p.lineTo(57.0f, 21.3f);
        p.quadTo(56.4f, 22.0f, 55.6f, 21.6f);
        p.quadTo(55.0f, 21.3f, 55.3f, 20.5f);
        p.lineTo(57.4f, 14.1f);
        p.lineTo(52.9f, 14.1f);
        p.quadTo(52.0f, 14.1f, 51.6f, 13.3f);
        p.quadTo(51.3f, 12.6f, 51.9f, 12.0f);
        p.lineTo(61.1f, 2.7f);
        p.quadTo(61.6f, 2.1f, 62.1f, 2.2f);
        p.close();
        return p;
    }

    /** The innermost Wi-Fi dot, in 120x120 design units. */
    private static Path buildWifiDot() {
        final Path p = new Path();
        p.moveTo(59.5f, 69.9f);
        p.cubicTo(61.0f, 69.9f, 65.2f, 70.8f, 66.5f, 73.0f);
        p.cubicTo(66.7f, 73.8f, 66.7f, 74.3f, 66.5f, 75.0f);
        p.cubicTo(63.8f, 78.8f, 61.15f, 80.95f, 59.5f, 80.95f);
        p.cubicTo(57.85f, 80.95f, 55.2f, 78.8f, 52.5f, 75.0f);
        p.cubicTo(52.3f, 74.3f, 52.3f, 73.8f, 52.5f, 73.0f);
        p.cubicTo(53.8f, 70.8f, 58.0f, 69.9f, 59.5f, 69.9f);
        p.close();
        return p;
    }

    /** sRGB luminance test: a light icon colour implies a dark status bar. */
    static boolean isDarkBackground(int color) {
        final float lum = (0.2126f * Color.red(color)
                + 0.7152f * Color.green(color)
                + 0.0722f * Color.blue(color)) / 255f;
        return lum > 0.5f;
    }
}

/*
 * Copyright (C) 2026 yixing233 and HyperDuo contributors
 *
 * This file is part of HyperDuo, released under the GNU General Public
 * License v3.0. See the LICENSE file at the repository root, or
 * <https://www.gnu.org/licenses/gpl-3.0.html>.
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

package io.github.yixing233.hyperduo.ui

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.util.Log
import androidx.core.content.edit
import io.github.yixing233.hyperduo.HyperDuoApp
import io.github.yixing233.hyperduo.Prefs
import io.github.yixing233.hyperduo.StyleProfiles
import io.github.yixing233.hyperduo.TrioSettings
import io.github.yixing233.hyperduo.FrameworkService

/**
 * Reads and writes every setting, and mirrors each write to the Xposed
 * framework so the hooked SystemUI process sees it immediately.
 *
 * <p>Two stores are involved and only one of them is authoritative for the
 * hooked process:
 *
 * <ul>
 *   <li>the app's own {@link SharedPreferences} file, which drives this UI and
 *       survives while the framework is absent;
 *   <li>the framework's remote-preference group of the same name, which is what
 *       the hooked process actually reads.
 * </ul>
 *
 * <p>The mirror is therefore not "sync on connect and forget": every single
 * write is pushed, otherwise a value the user changes while the service is
 * bound would never reach SystemUI.
 */
class SettingsRepository(context: Context) {

    private val appContext = context.applicationContext
    private val service: FrameworkService? get() = HyperDuoApp.xposedService

    /** The display density, needed to migrate the retired raw-pixel size key. */
    private val density: Float
        get() = appContext.resources.displayMetrics.density

    private fun preferences() =
        io.github.yixing233.hyperduo.SettingsStore.preferences(appContext)

    init {
        if (!TrioSettings.migrateSignalTrackAlpha(preferences())) {
            Log.w(TAG, "cannot persist independent signal opacity")
        }
        if (!TrioSettings.migrateBoltColors(preferences())) {
            Log.w(TAG, "cannot persist independent bolt colors")
        }
        if (!StyleProfiles.initialize(preferences(), density)) {
            Log.w(TAG, "cannot persist inactive style")
        }
    }

    internal fun backup(): ConfigBackup = ConfigBackup.capture(
        style(), readForStyle(Prefs.STYLE_RING), readForStyle(Prefs.STYLE_CAPSULE),
    )

    internal fun restore(profiles: ImportedProfiles) {
        check(StyleProfiles.restore(preferences(), density, profiles.active, profiles.other))
        syncAllToFramework()
    }

    /** The current values, as the preview should render them. */
    fun read(): TrioSettings = TrioSettings.from(preferences(), density)

    /**
     * The snapshot for a style the user is <em>not</em> currently in.
     *
     * <p>The style tiles need this: each arrangement keeps its own component switches and
     * layout now, so showing the current one under both names would advertise a look that
     * picking that tile does not produce.
     *
     * <p>A pure read of the other arrangement's keys - the stored style is not touched, so
     * nothing observes a transient state and no write is pushed to the hooked process.
     */
    fun readForStyle(style: Int): TrioSettings =
        StyleProfiles.read(preferences(), density, style)

    // ------------------------------------------------------------- appearance

    fun setEnabled(value: Boolean) = writeBoolean(Prefs.KEY_ENABLED, value)
    fun setHideHd(value: Boolean) = writeBoolean(Prefs.KEY_HIDE_HD, value)
    fun setShowWifi(value: Boolean) = writeStyled(style(), Prefs.KEY_SHOW_WIFI) { e, k ->
        e.putBoolean(k, value) }
    fun setShowMobile(value: Boolean) = writeStyled(style(), Prefs.KEY_SHOW_MOBILE) { e, k ->
        e.putBoolean(k, value) }
    fun setShowValue(value: Boolean) = writeStyled(style(), Prefs.KEY_SHOW_VALUE) { e, k ->
        e.putBoolean(k, value) }
    fun setShowBolt(value: Boolean) = writeStyled(style(), Prefs.KEY_SHOW_BOLT) { e, k ->
        e.putBoolean(k, value) }
    fun setDualSim(value: Boolean) = writeStyled(style(), Prefs.KEY_DUAL_SIM) { e, k ->
        e.putBoolean(k, value) }
    /** SIM 1's own row of dots, placed as a component - see [Prefs.KEY_SHOW_SIM_1]. */
    fun setShowSim1(value: Boolean) = writeStyled(style(), Prefs.KEY_SHOW_SIM_1) { e, k ->
        e.putBoolean(k, value) }
    /** SIM 2's own row of dots, placed as a component - see [Prefs.KEY_SHOW_SIM_2]. */
    fun setShowSim2(value: Boolean) = writeStyled(style(), Prefs.KEY_SHOW_SIM_2) { e, k ->
        e.putBoolean(k, value) }
    fun setValueCentred(value: Boolean) = writeStyled(style(), Prefs.KEY_VALUE_CENTRED) { e, k ->
        e.putBoolean(k, value) }
    /** 0 = hidden, 1 = inside the ring, 2 = outside it. */
    fun setMobileTypeMode(value: Int) = writeStyled(style(), Prefs.KEY_MOBILE_TYPE_MODE) { e, k ->
        e.putInt(k, value) }
    /** Stored IDs stay 0 = ring and 2 = capsule; retired ID 1 returns to the ring. */
    fun setTrioStyle(value: Int) {
        SliderWriteQueue.flushPending()
        if (StyleProfiles.select(preferences(), density, value)) syncAllToFramework()
    }

    fun setNavStyle(value: Int) = writeInt(Prefs.KEY_NAV_STYLE, Prefs.normalizeNavStyle(value))
    fun setNavLabels(value: Int) = writeInt(Prefs.KEY_NAV_LABELS, Prefs.normalizeNavLabels(value))

    /**
     * The arrangement the user is currently looking at.
     *
     * <p>Every component switch is written under <em>this</em> style's key, so adjusting the
     * capsule cannot reach into the ring's arrangement - see [Prefs.STYLED_KEYS]. Read fresh
     * from storage rather than cached, because the style is itself a setting and a stale copy
     * would write one arrangement's value into the other.
     */
    private fun style(): Int = Prefs.normalizeTrioStyle(preferences()
        .getInt(Prefs.KEY_TRIO_STYLE, Prefs.DEF_TRIO_STYLE))

    /**
     * Writes one per-arrangement value, to this style's own key.
     *
     * <p>[block] receives the resolved key rather than the base one: the whole point is that
     * the caller does not decide which arrangement it is writing.
     */
    private fun writeStyled(
        style: Int,
        base: String,
        block: (SharedPreferences.Editor, String) -> Unit,
    ) {
        val key = Prefs.styledKey(base, style)
        preferences().edit(commit = true) { block(this, key) }
        push { block(it, key) }
        notifyModule()
    }

    /** Publish one layout edit as a single local/remote transaction and one broadcast. */
    fun applyRingAssignment(next: TrioSettings) {
        if (next.trioStyle == Prefs.STYLE_RING && next.duoMode) {
            val write: (SharedPreferences.Editor) -> Unit = { editor ->
                editor.putString(Prefs.KEY_DUO_TOP, next.encodedDuoTop())
                editor.putInt(Prefs.KEY_BOLT_MODE, next.boltMode)
            }
            preferences().edit(commit = true) { write(this) }
            push(write)
            notifyModule()
            return
        }
        // The arrangement being written is the snapshot's own, not the stored one: the caller
        // built `next` for a specific style, and a layout written under the wrong key would
        // show up in the other arrangement on the next style switch.
        val style = Prefs.normalizeTrioStyle(next.trioStyle)
        val write: (SharedPreferences.Editor) -> Unit = { e ->
            e.putString(Prefs.styledKey(Prefs.KEY_RING_LAYOUT, style),
                Prefs.encodeLayout(next.ringZones))
            e.putBoolean(Prefs.styledKey(Prefs.KEY_SHOW_WIFI, style), next.showWifi)
            e.putBoolean(Prefs.styledKey(Prefs.KEY_SHOW_MOBILE, style), next.showMobile)
            e.putInt(Prefs.styledKey(Prefs.KEY_SIGNAL_MODE, style), next.signalMode)
            e.putBoolean(Prefs.styledKey(Prefs.KEY_SHOW_VALUE, style), next.showValue)
            e.putBoolean(Prefs.styledKey(Prefs.KEY_SHOW_BOLT, style), next.showBolt)
            e.putInt(Prefs.KEY_BOLT_MODE, next.boltMode)
            e.putBoolean(Prefs.styledKey(Prefs.KEY_SHOW_SIM_1, style), next.showSim1)
            e.putBoolean(Prefs.styledKey(Prefs.KEY_SHOW_SIM_2, style), next.showSim2)
            e.putInt(Prefs.styledKey(Prefs.KEY_MOBILE_TYPE_MODE, style), next.mobileTypeMode)
        }
        val editor = preferences().edit()
        write(editor)
        editor.commit()
        push(write)
        notifyModule()
    }

    /**
     * Put a piece at the front of a zone's priority list, or take it out of the layout.
     *
     * <p>Mirrors the old "position" control: 1..3 name a ring zone and 0 (or the external
     * type slot) removes the piece. The three ints are still the three zones, which is why
     * the mapping is kept - the ring's editor drives the priority lists directly.
     */
    fun setSignalLayout(paired: Boolean) {
        val current = TrioSettings.from(preferences(), density)
        applyRingAssignment(io.github.yixing233.hyperduo.TrioZones.withSignalArrangement(current, paired))
    }

    /** Publish the combined bolt menu as one layout/visibility transaction. */
    fun setBoltPosition(position: Int) {
        val current = TrioSettings.from(preferences(), density)
        applyRingAssignment(io.github.yixing233.hyperduo.TrioZones.withBoltPosition(current, position))
    }

    fun setRingPartPosition(part: io.github.yixing233.hyperduo.TrioZones.Part, position: Int) {
        val current = TrioSettings.from(preferences(), density)
        // The choices a caller can pass are the arrangement's own cells, in the order
        // the dropdown lists them. The capsule lists four (top, left, right, bottom)
        // and the ring three, so the mapping from "choice number" to "zone" is read
        // from the same list rather than assumed to be "index - 1". Assuming it was
        // what wrote the capsule's left cell into the bottom zone.
        val slots = if (part == io.github.yixing233.hyperduo.TrioZones.Part.SIM_PAIR) {
            listOf(io.github.yixing233.hyperduo.TrioZones.Zone.TOP,
                io.github.yixing233.hyperduo.TrioZones.Zone.CENTRE,
                io.github.yixing233.hyperduo.TrioZones.Zone.BOTTOM)
        } else io.github.yixing233.hyperduo.TrioZones.zonesFor(current).toList()
        if (position in 1..slots.size) {
            applyRingAssignment(
                io.github.yixing233.hyperduo.TrioZones.withPiece(
                    current, slots[position - 1].ordinal, part)
            )
        } else {
            val next = current.copy()
            if (part == io.github.yixing233.hyperduo.TrioZones.Part.SIM_PAIR
                && current.ringZones.any { it.contains(Prefs.PART_SIM_PAIR) }) next.showMobile = false
            if (part == io.github.yixing233.hyperduo.TrioZones.Part.SIM_1) next.showSim1 = false
            if (part == io.github.yixing233.hyperduo.TrioZones.Part.SIM_2) next.showSim2 = false
            val id = io.github.yixing233.hyperduo.TrioZones.encodePart(part)
            next.ringZones = io.github.yixing233.hyperduo.TrioSettings.copyZones(current.ringZones)
            for (zone in next.ringZones.indices) {
                next.ringZones[zone] = next.ringZones[zone].filter { it != id }.toIntArray()
            }
            if (part == io.github.yixing233.hyperduo.TrioZones.Part.TYPE) {
                next.mobileTypeMode =
                    if (position == slots.size + 1) Prefs.MOBILE_TYPE_OUT_RING
                    else Prefs.MOBILE_TYPE_OFF
            }
            applyRingAssignment(next)
        }
    }
    /**
     * Wi-Fi's switch and slot as one decision: {@code 0} turns the arcs off and takes them
     * out of the layout, and a positive number puts them in that choice of the current
     * arrangement's cells.
     *
     * <p>One call rather than two setters, because the pair has to move together: between a
     * "switch off" write and a "remove from layout" write the module would be asked to draw
     * arcs it has no slot for, or hold a slot it will not fill.
     *
     * <p>The choice is read through the arrangement's own cell list rather than used as a
     * zone ordinal. The capsule has four cells in the order top, left, right, bottom while
     * the zones are stored as top, centre, bottom, left, so "third choice" is the right-hand
     * interior for the capsule and the bottom band for the ring - the two are not the same
     * ordinal, and assuming they were is what wrote the capsule's third choice into the
     * bottom band.
     */
    fun setWifiPosition(position: Int) {
        val current = TrioSettings.from(preferences(), density)
        val slots = io.github.yixing233.hyperduo.TrioZones.zonesFor(current).toList()
        if (position in 1..slots.size) {
            val next = io.github.yixing233.hyperduo.TrioZones.withPiece(
                current, slots[position - 1].ordinal,
                io.github.yixing233.hyperduo.TrioZones.Part.WIFI)
            next.showWifi = true
            applyRingAssignment(next)
        } else {
            val next = current.copy()
            next.showWifi = false
            val id = io.github.yixing233.hyperduo.TrioZones.encodePart(
                io.github.yixing233.hyperduo.TrioZones.Part.WIFI)
            next.ringZones = TrioSettings.copyZones(current.ringZones)
            for (zone in next.ringZones.indices) {
                next.ringZones[zone] = next.ringZones[zone].filter { it != id }.toIntArray()
            }
            applyRingAssignment(next)
        }
    }

    // Keep the existing mode and stacked keys in one edit for both framework variants.
    fun setSignalMode(mode: Int, stacked: Boolean) {
        val style = style()
        val write: (SharedPreferences.Editor) -> Unit = { editor ->
            editor.putInt(Prefs.styledKey(Prefs.KEY_SIGNAL_MODE, style), mode.coerceIn(Prefs.MIN_SIGNAL_MODE, Prefs.MAX_SIGNAL_MODE))
            editor.putBoolean(Prefs.styledKey(Prefs.KEY_STACKED_SIGNAL, style), stacked)
        }
        preferences().edit(commit = true) { write(this) }
        push(write)
        notifyModule()
    }

    fun setTypeOnSignal(value: Boolean) = writeBoolean(Prefs.KEY_TYPE_ON_SIGNAL, value)
    fun setDataSimOnly(value: Boolean) = writeBoolean(Prefs.KEY_DATA_SIM_ONLY, value)
    fun setMeasuredSignal(value: Boolean) = writeBoolean(Prefs.KEY_MEASURED_SIGNAL, value)
    fun setDataRadioType(value: Boolean) = writeBoolean(Prefs.KEY_DATA_RADIO_TYPE, value)
    fun setDuoMode(value: Boolean) = writeBoolean(Prefs.KEY_DUO_MODE, value)
    fun setDuoBars(value: Boolean) = writeBoolean(Prefs.KEY_DUO_BARS, value)

    // ------------------------------------------------------- performance readouts

    fun setShadeNative(value: Boolean) = writeBoolean(Prefs.KEY_SHADE_NATIVE, value)
    fun setShadeSystemColors(value: Boolean) = writeBoolean(Prefs.KEY_SHADE_SYSTEM_COLORS, value)
    fun setShadeSignal(value: Int) = writeInt(Prefs.KEY_SHADE_SIGNAL, value)
    fun setShadeType(value: Int) = writeInt(Prefs.KEY_SHADE_TYPE, value)

    fun setShadeDetails(value: Boolean) {
        val s = read()
        // Freeze the current status-bar pair only on first use. A saved empty row stays empty.
        if (value) writeShadeReadings(s.shadeReading(true) to s.shadeReading(false), enable = true)
        else writeBoolean(Prefs.KEY_SHADE_DETAILS, false)
    }

    fun setShadeReading(top: Boolean, value: Int) =
        writeShadeReadings(shadeReadingsAfter(read(), top, value))

    private fun writeShadeReadings(pair: Pair<Int, Int>, enable: Boolean = false) {
        val write: (SharedPreferences.Editor) -> Unit = { e ->
            e.putInt(Prefs.KEY_SHADE_TOP, pair.first)
            e.putInt(Prefs.KEY_SHADE_BOTTOM, pair.second)
            if (enable) e.putBoolean(Prefs.KEY_SHADE_DETAILS, true)
        }
        preferences().edit(commit = true) { write(this) }
        push(write)
        notifyModule()
    }

    /** Charging power in the out-of-ring strip - see [Prefs.KEY_PERF_POWER]. */
    fun setPerfPower(value: Boolean) = writeBoolean(Prefs.KEY_PERF_POWER, value)
    /** Battery temperature in the out-of-ring strip - see [Prefs.KEY_PERF_TEMP]. */
    fun setPerfTemp(value: Boolean) = writeBoolean(Prefs.KEY_PERF_TEMP, value)
    /** Temperature only while charging - see [Prefs.KEY_PERF_TEMP_CHARGING_ONLY]. */
    fun setPerfTempChargingOnly(value: Boolean) =
        writeBoolean(Prefs.KEY_PERF_TEMP_CHARGING_ONLY, value)
    /** Overall size of the two readouts, in percent - see [Prefs.KEY_PERF_SCALE]. */
    fun setPerfScale(value: Int) = writeInt(Prefs.KEY_PERF_SCALE, value)
    fun setPerfMargin(value: Int) = writeInt(Prefs.KEY_PERF_MARGIN, value)
    /** Weight of the two readouts - see [Prefs.KEY_PERF_WEIGHT]. */
    fun setPerfWeight(value: Int) = writeInt(Prefs.KEY_PERF_WEIGHT, value)

    /** Size of the in-ring charging bolt, in percent - see [Prefs.KEY_BOLT_SCALE]. */
    fun setBoltScale(value: Int) = writeInt(Prefs.KEY_BOLT_SCALE, value)
    fun setBoltMode(value: Int) = writeInt(Prefs.KEY_BOLT_MODE, value)
    fun setBoltGap(value: Int) = writeInt(Prefs.KEY_BOLT_GAP, value)
    fun setInlineBolt(value: Boolean) = writeBoolean(Prefs.KEY_INLINE_BOLT, value)
    fun setBoltAnimation(value: Boolean) = writeBoolean(Prefs.KEY_BOLT_ANIMATION, value)
    /** Wi-Fi arcs' size, in percent; see [Prefs.KEY_WIFI_SCALE]. */
    fun setWifiScale(value: Int) = writeInt(Prefs.KEY_WIFI_SCALE, value)
    fun setShowWifiStandard(value: Boolean) = writeBoolean(Prefs.KEY_SHOW_WIFI_STANDARD, value)
    fun setWifiStandardScale(value: Int) = writeInt(Prefs.KEY_WIFI_STANDARD_SCALE, value)
    fun setWifiStandardWeight(value: Int) = writeInt(Prefs.KEY_WIFI_STANDARD_WEIGHT, value)
    fun setMemoryIntervalSeconds(value: Int) = writeInt(Prefs.KEY_MEMORY_INTERVAL_SECONDS, Prefs.memoryIntervalSeconds(value))
    fun setWifiStandardDx(value: Int) = writeInt(Prefs.KEY_WIFI_STANDARD_DX, value)
    fun setWifiDx(value: Int) = writeInt(Prefs.KEY_WIFI_DX, value)
    fun setWifiDy(value: Int) = writeInt(Prefs.KEY_WIFI_DY, value)
    fun setMobileDx(value: Int) = writeInt(Prefs.KEY_MOBILE_DX, value)
    fun setMobileDy(value: Int) = writeInt(Prefs.KEY_MOBILE_DY, value)
    fun setSim1Dx(value: Int) = writeInt(Prefs.KEY_SIM1_DX, value)
    fun setSim1Dy(value: Int) = writeInt(Prefs.KEY_SIM1_DY, value)
    fun setSim2Dx(value: Int) = writeInt(Prefs.KEY_SIM2_DX, value)
    fun setSim2Dy(value: Int) = writeInt(Prefs.KEY_SIM2_DY, value)
    fun setValueDx(value: Int) = writeInt(Prefs.KEY_VALUE_DX, value)
    fun setValueDy(value: Int) = writeInt(Prefs.KEY_VALUE_DY, value)
    fun setBoltDx(value: Int) = writeInt(Prefs.KEY_BOLT_DX, value)
    fun setBoltDy(value: Int) = writeInt(Prefs.KEY_BOLT_DY, value)
    fun setTypeDx(value: Int) = writeInt(Prefs.KEY_TYPE_DX, value)
    fun setTypeDy(value: Int) = writeInt(Prefs.KEY_TYPE_DY, value)
    fun setClockDx(value: Int) = writeInt(Prefs.KEY_CLOCK_DX, value)
    fun setClockDy(value: Int) = writeInt(Prefs.KEY_CLOCK_DY, value)
    fun setBatteryDx(value: Int) = writeInt(Prefs.KEY_BATTERY_DX, value)
    fun setBatteryDy(value: Int) = writeInt(Prefs.KEY_BATTERY_DY, value)
    fun setPerfDx(value: Int) = writeInt(Prefs.KEY_PERF_DX, value)
    fun setPerfDy(value: Int) = writeInt(Prefs.KEY_PERF_DY, value)

    fun setWifiStandardDy(value: Int) = writeInt(Prefs.KEY_WIFI_STANDARD_DY, value)
    /** Drop the network type while Wi-Fi is up; see [Prefs.KEY_TYPE_HIDE_ON_WIFI]. */
    fun setTypeHideOnWifi(value: Boolean) =
        writeBoolean(Prefs.KEY_TYPE_HIDE_ON_WIFI, value)
    /** While charging the ring centre shows the percentage; see [Prefs.KEY_CHARGING_SHOWS_VALUE]. */
    fun setChargeFlow(value: Boolean) = writeBoolean(Prefs.KEY_CHARGE_FLOW, value)
    fun setChargeFlowSpeed(value: Int) = writeInt(Prefs.KEY_CHARGE_FLOW_SPEED, value.coerceIn(Prefs.MIN_CHARGE_FLOW_SPEED, Prefs.MAX_CHARGE_FLOW_SPEED))
    fun setChargeFlowWidth(value: Int) = writeInt(Prefs.KEY_CHARGE_FLOW_WIDTH, value.coerceIn(Prefs.MIN_CHARGE_FLOW_WIDTH, Prefs.MAX_CHARGE_FLOW_WIDTH))
    fun setChargeFlowGradient(value: Int) = writeInt(Prefs.KEY_CHARGE_FLOW_GRADIENT, value.coerceIn(Prefs.MIN_CHARGE_FLOW_GRADIENT, Prefs.MAX_CHARGE_FLOW_GRADIENT))
    fun setChargeFlowDirection(value: Int) = writeInt(Prefs.KEY_CHARGE_FLOW_DIRECTION, value.coerceIn(0, 1))
    fun setPausedGrayAll(value: Boolean) =
        writeBoolean(Prefs.KEY_PAUSED_GRAY_ALL, value)

    fun setChargingShowsValue(value: Boolean) =
        writeBoolean(Prefs.KEY_CHARGING_SHOWS_VALUE, value)
    fun setLowShowsValue(value: Boolean) = writeBoolean(Prefs.KEY_LOW_SHOWS_VALUE, value)

    /**
     * Size of the ring's level-dot rows, in percent - see [Prefs.KEY_DOT_SCALE].
     *
     * <p>One setter for the top and the bottom rows: they are one piece of ink, and the
     * settings screen offers one row for them.
     */
    fun setDotScale(value: Int) = writeInt(Prefs.KEY_DOT_SCALE, value)
    fun setSplitMode(value: Int) = writeInt(Prefs.KEY_SPLIT_MODE, value.coerceIn(Prefs.MIN_SPLIT_MODE, Prefs.MAX_SPLIT_MODE))
    fun setSplitLink(value: Int) = writeInt(Prefs.KEY_SPLIT_LINK, value.coerceIn(Prefs.MIN_SPLIT_LINK, Prefs.MAX_SPLIT_LINK))
    fun setSplitCap(value: Int) = writeInt(Prefs.KEY_SPLIT_CAP, value.coerceIn(Prefs.MIN_SPLIT_CAP, Prefs.MAX_SPLIT_CAP))
    fun setPairShape(value: Int) = writeInt(Prefs.KEY_PAIR_SHAPE, value.coerceIn(Prefs.MIN_PAIR_SHAPE, Prefs.MAX_PAIR_SHAPE))
    fun setPairMirror(value: Int) = writeInt(Prefs.KEY_PAIR_MIRROR, value.coerceIn(Prefs.MIN_PAIR_MIRROR, Prefs.MAX_PAIR_MIRROR))
    fun setPairReverse(value: Int) = writeInt(Prefs.KEY_PAIR_REVERSE, value.coerceIn(Prefs.MIN_PAIR_REVERSE, Prefs.MAX_PAIR_REVERSE))
    fun setPairSingle(value: Int) = writeInt(Prefs.KEY_PAIR_SINGLE, value.coerceIn(Prefs.MIN_PAIR_SINGLE, Prefs.MAX_PAIR_SINGLE))
    fun setPairPitch(value: Int) = writeInt(Prefs.KEY_PAIR_PITCH, value.coerceIn(Prefs.MIN_PAIR_PITCH, Prefs.MAX_PAIR_PITCH))
    fun setPairBend(value: Int) = writeInt(Prefs.KEY_PAIR_BEND, value.coerceIn(Prefs.MIN_PAIR_BEND, Prefs.MAX_PAIR_BEND))
    fun setPairX(value: Int) = writeInt(Prefs.KEY_PAIR_X, value.coerceIn(Prefs.MIN_PAIR_X, Prefs.MAX_PAIR_X))
    fun setPairY(value: Int) = writeInt(Prefs.KEY_PAIR_Y, value.coerceIn(Prefs.MIN_PAIR_Y, Prefs.MAX_PAIR_Y))
    fun setSplitLeftDistance(value: Int) = writeInt(Prefs.KEY_SPLIT_LEFT_DISTANCE, value.coerceIn(Prefs.MIN_SPLIT_LEFT_DISTANCE, Prefs.MAX_SPLIT_LEFT_DISTANCE))
    fun setSplitLeftBend(value: Int) = writeInt(Prefs.KEY_SPLIT_LEFT_BEND, value.coerceIn(Prefs.MIN_SPLIT_LEFT_BEND, Prefs.MAX_SPLIT_LEFT_BEND))
    fun setSplitLeftHeight(value: Int) = writeInt(Prefs.KEY_SPLIT_LEFT_HEIGHT, value.coerceIn(Prefs.MIN_SPLIT_LEFT_HEIGHT, Prefs.MAX_SPLIT_LEFT_HEIGHT))
    fun setSplitLeftTop(value: Int) = writeInt(Prefs.KEY_SPLIT_LEFT_TOP, value.coerceIn(Prefs.MIN_SPLIT_LEFT_TOP, Prefs.MAX_SPLIT_LEFT_TOP))
    fun setSplitLeftBottom(value: Int) = writeInt(Prefs.KEY_SPLIT_LEFT_BOTTOM, value.coerceIn(Prefs.MIN_SPLIT_LEFT_BOTTOM, Prefs.MAX_SPLIT_LEFT_BOTTOM))
    fun setSplitLeftY(value: Int) = writeInt(Prefs.KEY_SPLIT_LEFT_Y, value.coerceIn(Prefs.MIN_SPLIT_LEFT_Y, Prefs.MAX_SPLIT_LEFT_Y))
    fun setSplitRightDistance(value: Int) = writeInt(Prefs.KEY_SPLIT_RIGHT_DISTANCE, value.coerceIn(Prefs.MIN_SPLIT_RIGHT_DISTANCE, Prefs.MAX_SPLIT_RIGHT_DISTANCE))
    fun setSplitRightBend(value: Int) = writeInt(Prefs.KEY_SPLIT_RIGHT_BEND, value.coerceIn(Prefs.MIN_SPLIT_RIGHT_BEND, Prefs.MAX_SPLIT_RIGHT_BEND))
    fun setSplitRightHeight(value: Int) = writeInt(Prefs.KEY_SPLIT_RIGHT_HEIGHT, value.coerceIn(Prefs.MIN_SPLIT_RIGHT_HEIGHT, Prefs.MAX_SPLIT_RIGHT_HEIGHT))
    fun setSplitRightTop(value: Int) = writeInt(Prefs.KEY_SPLIT_RIGHT_TOP, value.coerceIn(Prefs.MIN_SPLIT_RIGHT_TOP, Prefs.MAX_SPLIT_RIGHT_TOP))
    fun setSplitRightBottom(value: Int) = writeInt(Prefs.KEY_SPLIT_RIGHT_BOTTOM, value.coerceIn(Prefs.MIN_SPLIT_RIGHT_BOTTOM, Prefs.MAX_SPLIT_RIGHT_BOTTOM))
    fun setSplitRightY(value: Int) = writeInt(Prefs.KEY_SPLIT_RIGHT_Y, value.coerceIn(Prefs.MIN_SPLIT_RIGHT_Y, Prefs.MAX_SPLIT_RIGHT_Y))
    fun setSignalIconScale(value: Int) = writeInt(Prefs.KEY_SIGNAL_ICON_SCALE, value.coerceIn(Prefs.MIN_SIGNAL_ICON_SCALE, Prefs.MAX_SIGNAL_ICON_SCALE))
    fun setSimStackGap(value: Int) = writeInt(Prefs.KEY_SIM_STACK_GAP,
        value.coerceIn(Prefs.MIN_SIM_STACK_GAP, Prefs.MAX_SIM_STACK_GAP))

    /**
     * The out-of-ring order, nearest the battery first - see [Prefs.KEY_OUT_ORDER].
     *
     * <p>One write for the whole arrangement rather than a "move this piece" verb: the strip
     * always has exactly three positions, so a swap is expressible as the resulting order
     * and there is no intermediate state another reader could observe.
     */
    fun setOutOrder(order: IntArray) =
        writeString(Prefs.KEY_OUT_ORDER, Prefs.encodeOutOrder(order))
    // ------------------------------------------------------------------- font

    /**
     * Path of the installed font, or the empty string for the system face.
     *
     * See [Prefs.KEY_FONT_PATH]. The caller has already copied the file to a
     * location the hooked process can read; this only records where.
     */
    fun setFontPath(value: String, owner: Int = style()): String {
        val unused = StyleProfiles.replaceFont(preferences(), owner, value)
        if (owner == style()) syncAllToFramework()
        return unused
    }

    // ----------------------------------------------------------------- colours

    fun setRoleColors(value: Boolean) = writeBoolean(Prefs.KEY_ROLE_COLORS, value)
    fun setColorCriticalOnDark(value: Int) = writeInt(Prefs.KEY_COLOR_CRITICAL_ON_DARK, value)
    fun setColorCriticalOnLight(value: Int) = writeInt(Prefs.KEY_COLOR_CRITICAL_ON_LIGHT, value)
    fun setColorChargingOnDark(value: Int) = writeInt(Prefs.KEY_COLOR_CHARGING_ON_DARK, value)
    fun setColorChargingOnLight(value: Int) = writeInt(Prefs.KEY_COLOR_CHARGING_ON_LIGHT, value)
    fun setColorQuickChargingOnDark(value: Int) = writeInt(Prefs.KEY_COLOR_QUICK_CHARGING_ON_DARK, value)
    fun setColorQuickChargingOnLight(value: Int) = writeInt(Prefs.KEY_COLOR_QUICK_CHARGING_ON_LIGHT, value)
    fun setColorFlashChargingOnDark(value: Int) = writeInt(Prefs.KEY_COLOR_FLASH_CHARGING_ON_DARK, value)
    fun setColorFlashChargingOnLight(value: Int) = writeInt(Prefs.KEY_COLOR_FLASH_CHARGING_ON_LIGHT, value)
    fun setColorSuperChargingOnDark(value: Int) = writeInt(Prefs.KEY_COLOR_SUPER_CHARGING_ON_DARK, value)
    fun setColorSuperChargingOnLight(value: Int) = writeInt(Prefs.KEY_COLOR_SUPER_CHARGING_ON_LIGHT, value)
    fun setColorChargingPausedOnDark(value: Int) = writeInt(Prefs.KEY_COLOR_CHARGING_PAUSED_ON_DARK, value)
    fun setColorChargingPausedOnLight(value: Int) = writeInt(Prefs.KEY_COLOR_CHARGING_PAUSED_ON_LIGHT, value)
    fun setColorBoltChargingOnDark(value: Int) = writeInt(Prefs.KEY_COLOR_BOLT_CHARGING_ON_DARK, value)
    fun setColorBoltChargingOnLight(value: Int) = writeInt(Prefs.KEY_COLOR_BOLT_CHARGING_ON_LIGHT, value)
    fun setColorBoltQuickChargingOnDark(value: Int) = writeInt(Prefs.KEY_COLOR_BOLT_QUICK_CHARGING_ON_DARK, value)
    fun setColorBoltQuickChargingOnLight(value: Int) = writeInt(Prefs.KEY_COLOR_BOLT_QUICK_CHARGING_ON_LIGHT, value)
    fun setColorBoltFlashChargingOnDark(value: Int) = writeInt(Prefs.KEY_COLOR_BOLT_FLASH_CHARGING_ON_DARK, value)
    fun setColorBoltFlashChargingOnLight(value: Int) = writeInt(Prefs.KEY_COLOR_BOLT_FLASH_CHARGING_ON_LIGHT, value)
    fun setColorBoltSuperChargingOnDark(value: Int) = writeInt(Prefs.KEY_COLOR_BOLT_SUPER_CHARGING_ON_DARK, value)
    fun setColorBoltSuperChargingOnLight(value: Int) = writeInt(Prefs.KEY_COLOR_BOLT_SUPER_CHARGING_ON_LIGHT, value)
    fun setColorLowOnDark(value: Int) = writeInt(Prefs.KEY_COLOR_LOW_ON_DARK, value)
    fun setColorLowOnLight(value: Int) = writeInt(Prefs.KEY_COLOR_LOW_ON_LIGHT, value)

    fun resetComponentColors(roles: List<String>) {
        val defaults = TrioSettings.defaults().toBundle()
        val keys = mapOf(
            "Low" to "low", "Critical" to "critical", "Charging" to "charging",
            "QuickCharging" to "quick_charging", "FlashCharging" to "flash_charging", "SuperCharging" to "super_charging",
            "ChargingPaused" to "charging_paused",
            "BoltCharging" to "bolt_charging", "BoltQuickCharging" to "bolt_quick_charging",
            "BoltFlashCharging" to "bolt_flash_charging", "BoltSuperCharging" to "bolt_super_charging")
        preferences().edit(commit = true) {
            for (role in roles) for (background in listOf("dark", "light")) {
                val key = "color_${keys.getValue(role)}_on_$background"
                require(defaults.containsKey(key))
                putInt(key, defaults.getInt(key))
            }
        }
        syncAllToFramework()
    }

    /** Restores all role colours to their defaults in one write. */
    fun resetRoleColors() {
        preferences().edit(commit = true) {
            putInt(Prefs.KEY_COLOR_CRITICAL_ON_DARK, Prefs.DEF_COLOR_CRITICAL_ON_DARK)
            putInt(Prefs.KEY_COLOR_CRITICAL_ON_LIGHT, Prefs.DEF_COLOR_CRITICAL_ON_LIGHT)
            putInt(Prefs.KEY_COLOR_CHARGING_ON_DARK, Prefs.DEF_COLOR_CHARGING_ON_DARK)
            putInt(Prefs.KEY_COLOR_CHARGING_ON_LIGHT, Prefs.DEF_COLOR_CHARGING_ON_LIGHT)
            putInt(Prefs.KEY_COLOR_QUICK_CHARGING_ON_DARK, Prefs.DEF_COLOR_QUICK_CHARGING_ON_DARK)
            putInt(Prefs.KEY_COLOR_QUICK_CHARGING_ON_LIGHT, Prefs.DEF_COLOR_QUICK_CHARGING_ON_LIGHT)
            putInt(Prefs.KEY_COLOR_FLASH_CHARGING_ON_DARK, Prefs.DEF_COLOR_FLASH_CHARGING_ON_DARK)
            putInt(Prefs.KEY_COLOR_FLASH_CHARGING_ON_LIGHT, Prefs.DEF_COLOR_FLASH_CHARGING_ON_LIGHT)
            putInt(Prefs.KEY_COLOR_SUPER_CHARGING_ON_DARK, Prefs.DEF_COLOR_SUPER_CHARGING_ON_DARK)
            putInt(Prefs.KEY_COLOR_SUPER_CHARGING_ON_LIGHT, Prefs.DEF_COLOR_SUPER_CHARGING_ON_LIGHT)
            putInt(Prefs.KEY_COLOR_CHARGING_PAUSED_ON_DARK, Prefs.DEF_COLOR_CHARGING_PAUSED_ON_DARK)
            putInt(Prefs.KEY_COLOR_CHARGING_PAUSED_ON_LIGHT, Prefs.DEF_COLOR_CHARGING_PAUSED_ON_LIGHT)
            putInt(Prefs.KEY_COLOR_BOLT_CHARGING_ON_DARK, Prefs.DEF_COLOR_CHARGING_ON_DARK)
            putInt(Prefs.KEY_COLOR_BOLT_CHARGING_ON_LIGHT, Prefs.DEF_COLOR_CHARGING_ON_LIGHT)
            putInt(Prefs.KEY_COLOR_BOLT_QUICK_CHARGING_ON_DARK, Prefs.DEF_COLOR_QUICK_CHARGING_ON_DARK)
            putInt(Prefs.KEY_COLOR_BOLT_QUICK_CHARGING_ON_LIGHT, Prefs.DEF_COLOR_QUICK_CHARGING_ON_LIGHT)
            putInt(Prefs.KEY_COLOR_BOLT_FLASH_CHARGING_ON_DARK, Prefs.DEF_COLOR_FLASH_CHARGING_ON_DARK)
            putInt(Prefs.KEY_COLOR_BOLT_FLASH_CHARGING_ON_LIGHT, Prefs.DEF_COLOR_FLASH_CHARGING_ON_LIGHT)
            putInt(Prefs.KEY_COLOR_BOLT_SUPER_CHARGING_ON_DARK, Prefs.DEF_COLOR_SUPER_CHARGING_ON_DARK)
            putInt(Prefs.KEY_COLOR_BOLT_SUPER_CHARGING_ON_LIGHT, Prefs.DEF_COLOR_SUPER_CHARGING_ON_LIGHT)
            putInt(Prefs.KEY_COLOR_LOW_ON_DARK, Prefs.DEF_COLOR_LOW_ON_DARK)
            putInt(Prefs.KEY_COLOR_LOW_ON_LIGHT, Prefs.DEF_COLOR_LOW_ON_LIGHT)
        }
        syncAllToFramework()
    }

    // ------------------------------------------------------------------ sizing

    fun setLowThreshold(value: Int) = writeInt(Prefs.KEY_LOW_THRESHOLD, value)
    fun setRingStroke(value: Int) = writeInt(Prefs.KEY_RING_STROKE, value)
    fun setArcStroke(value: Int) = writeInt(Prefs.KEY_ARC_STROKE, value)
    fun setValueSize(value: Int) = writeInt(Prefs.KEY_VALUE_SIZE, value)
    fun setValueEndSize(value: Int) = writeInt(Prefs.KEY_VALUE_END_SIZE, value)
    fun setValueWeight(value: Int) = writeInt(Prefs.KEY_VALUE_WEIGHT, value)
    fun setMemorySize(value: Int) = writeInt(Prefs.KEY_MEMORY_SIZE, value)
    fun setMemoryWeight(value: Int) = writeInt(Prefs.KEY_MEMORY_WEIGHT, value)
    fun setClockSize(value: Int) = writeInt(Prefs.KEY_CLOCK_SIZE, value)
    fun setClockWeight(value: Int) = writeInt(Prefs.KEY_CLOCK_WEIGHT, value)
    fun setClockSeconds(value: Boolean) = writeBoolean(Prefs.KEY_CLOCK_SECONDS, value)
    fun setTypeSize(value: Int) = writeInt(Prefs.KEY_TYPE_SIZE, value)
    fun setOutTypeSize(value: Int) = writeInt(Prefs.KEY_OUT_TYPE_SIZE_DP, value)
    fun setOutSignalSize(value: Int) = writeInt(Prefs.KEY_OUT_SIGNAL_SIZE, value)
    fun setOutTypeMarginLeft(value: Int) = writeInt(Prefs.KEY_OUT_TYPE_MARGIN_LEFT, value)
    fun setOutTypeMarginRight(value: Int) = writeInt(Prefs.KEY_OUT_TYPE_MARGIN_RIGHT, value)
    fun setOutSignalMargin(value: Int) = writeInt(Prefs.KEY_OUT_SIGNAL_MARGIN, value)
    fun setTypeSuffixScale(value: Int) = writeInt(Prefs.KEY_TYPE_SUFFIX_SCALE, value)
    fun setTypeWeight(value: Int) = writeInt(Prefs.KEY_TYPE_WEIGHT, value)
    fun setTrackAlpha(value: Int) = writeInt(Prefs.KEY_TRACK_ALPHA, value)
    fun setSignalTrackAlpha(value: Int) = writeInt(Prefs.KEY_SIGNAL_TRACK_ALPHA, value)

    fun setGlyphHalfPct(value: Int) = writeInt(Prefs.KEY_GLYPH_HALF_PCT, value)
    fun setGlyphDx(value: Int) = writeInt(Prefs.KEY_GLYPH_DX, value)
    fun setGlyphDy(value: Int) = writeInt(Prefs.KEY_GLYPH_DY, value)

    /** Interior cell nudges; see [Prefs.KEY_CAPSULE_LEFT_DX]. */
    fun setCapsuleLeftDx(value: Int) = writeInt(Prefs.KEY_CAPSULE_LEFT_DX, value)
    fun setCapsuleLeftDy(value: Int) = writeInt(Prefs.KEY_CAPSULE_LEFT_DY, value)
    fun setCapsuleRightDx(value: Int) = writeInt(Prefs.KEY_CAPSULE_RIGHT_DX, value)
    fun setCapsuleRightDy(value: Int) = writeInt(Prefs.KEY_CAPSULE_RIGHT_DY, value)
    /** Extra straight-run length; see [Prefs.KEY_CAPSULE_LENGTH]. */
    fun setCapsuleLength(value: Int) = writeInt(Prefs.KEY_CAPSULE_LENGTH, value)
    fun setCapsuleColumns(value: Int) = writeInt(Prefs.KEY_CAPSULE_COLUMNS, value.coerceIn(2, 3))
    fun setCapsuleCentered(value: Boolean) = writeBoolean(Prefs.KEY_CAPSULE_CENTERED, value)

    // ---------------------------------------------------------------- advanced

    fun setDebugLog(value: Boolean) = writeBoolean(Prefs.KEY_DEBUG_LOG, value)

    // ----------------------------------------------------------- remote mirror

    /**
     * Pushes every value currently in the app's own file to the framework.
     *
     * <p>Called once when the service binds: while the framework is not
     * connected writes only land in the app's file, so a plain "push on write"
     * would leave SystemUI running with stale values from a previous session.
     */
    fun syncAllToFramework() {
        val snapshot = read()
        push { snapshot.writeTo(it) }
        notifyModule()
    }

    private fun writeBoolean(key: String, value: Boolean) {
        preferences().edit(commit = true) { putBoolean(key, value) }
        push { it.putBoolean(key, value) }
        notifyModule()
    }

    private fun writeInt(key: String, value: Int) {
        preferences().edit(commit = true) { putInt(key, value) }
        push { it.putInt(key, value) }
        notifyModule()
    }

    private fun writeString(key: String, value: String) {
        preferences().edit(commit = true) { putString(key, value) }
        push { it.putString(key, value) }
        notifyModule()
    }


    /**
     * Tells the hooked process to re-read the settings, carrying the whole
     * snapshot in the intent.
     *
     * <p>This is a second, callback-independent path: the framework's
     * remote-preference change callback is the intended mechanism, but it has
     * been observed to stop reaching SystemUI on device - the daemon database
     * held the new value while the status bar kept drawing the old one. The
     * broadcast is sent even when the service is not bound, because the hooked
     * process is up regardless and only needs the extras.
     *
     * <p>Delivery is asynchronous, so no ordering against [push] is needed; both
     * carry the same values.
     */
    private fun notifyModule() {
        runCatching {
            val intent = Intent(Prefs.ACTION_RELOAD)
                .setPackage(Prefs.SYSTEMUI_PACKAGE)
                .putExtras(TrioSettings.from(preferences(), density).toBundle())
            appContext.sendBroadcast(intent)
        }.onFailure { Log.w(TAG, "cannot notify the hooked process", it) }
    }

    /** Applies [block] to the framework's remote preferences, if connected. */
    private fun push(block: (SharedPreferences.Editor) -> Unit) {
        if (!io.github.yixing233.hyperduo.FrameworkBridge.hasRemotePreferences) return
        val bound = service
        if (bound == null) {
            // Not fatal: onServiceBind replays every value through
            // syncAllToFramework(), so the write is not lost. Logged because a
            // silent return here looks exactly like "live updates are broken".
            Log.w(TAG, "framework not bound, settings will sync on connect")
            return
        }
        runCatching {
            val editor = bound.getRemotePreferences(Prefs.NAME).edit()
            block(editor)
            // commit() rather than apply(): the value has to be visible in the
            // hooked process before the next status-bar frame is drawn.
            editor.commit()
        }.onFailure { Log.e(TAG, "cannot push settings to framework", it) }
    }

    private companion object {
        const val TAG = "HyperDuo"
    }
}

/** Picking the occupied line exchanges both values in one preference transaction. */
internal fun shadeReadingsAfter(s: TrioSettings, top: Boolean, value: Int): Pair<Int, Int> {
    val first = s.shadeReading(true)
    val second = s.shadeReading(false)
    if (value != Prefs.READING_NONE && value == (if (top) second else first)) return second to first
    return if (top) value to second else first to value
}

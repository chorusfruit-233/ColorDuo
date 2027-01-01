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

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import io.github.yixing233.hyperduo.R
import io.github.yixing233.hyperduo.TrioAppearance
import io.github.yixing233.hyperduo.TrioSettings
import io.github.yixing233.hyperduo.TrioZones
import io.github.yixing233.hyperduo.Prefs
import top.yukonga.miuix.kmp.basic.DropdownEntry
import top.yukonga.miuix.kmp.basic.DropdownItem
import top.yukonga.miuix.kmp.basic.TooltipBox
import top.yukonga.miuix.kmp.preference.SwitchPreference

/**
 * Content controls shared by General and the visual editor.
 *
 * <p><b>Declaration order is the order they appear in a component's sheet</b>, and it
 * follows one rule: <em>where a thing goes, before how it looks</em>. A row that decides
 * placement comes first, because it answers the question the user opened the sheet with
 * ("where is this drawn?"). Size, weight and colour rows live in [geometrySliders] and
 * come after these, in their own groups.
 */
internal enum class ContentControl(val owner: TrioSettingsPart) {
    // --- placement: where the piece lives -------------------------------------
    /** Master switch, then layout: both decide what exists at all. */
    Enabled(TrioSettingsPart.Appearance),
    Style(TrioSettingsPart.Appearance),
    SplitMode(TrioSettingsPart.Structure),
    SplitLink(TrioSettingsPart.Structure),
    SplitCap(TrioSettingsPart.Structure),
    PausedGray(TrioSettingsPart.Battery),
    ChargeFlow(TrioSettingsPart.Battery),
    ChargeFlowDirection(TrioSettingsPart.Battery),
    // --- per component: its own switch ----------------------------------------
    Wifi(TrioSettingsPart.Wifi),
    WifiStandard(TrioSettingsPart.Wifi),
    /** One position selector for in-glyph, system, stacked and side-by-side readings. */
    Mobile(TrioSettingsPart.Mobile),
    SignalLayout(TrioSettingsPart.Mobile),
    SimPair(TrioSettingsPart.Mobile),
    PairSim1(TrioSettingsPart.Mobile),
    PairSim2(TrioSettingsPart.Mobile),
    DataSim(TrioSettingsPart.Mobile),
    MeasuredSignal(TrioSettingsPart.Mobile),
    Sim1(TrioSettingsPart.Mobile),
    Sim2(TrioSettingsPart.Mobile),
    PairShape(TrioSettingsPart.Mobile),
    PairMirror(TrioSettingsPart.Mobile),
    PairReverse(TrioSettingsPart.Mobile),
    PairSingle(TrioSettingsPart.Mobile),
    Value(TrioSettingsPart.Value),
    /** A charger puts the number in the ring's middle; see Prefs.KEY_CHARGING_SHOWS_VALUE. */
    ChargingShowsValue(TrioSettingsPart.Value),
    LowShowsValue(TrioSettingsPart.Value),
    Bolt(TrioSettingsPart.Bolt),
    BoltAnimation(TrioSettingsPart.Bolt),
    Type(TrioSettingsPart.Type),
    TypeOnSignal(TrioSettingsPart.Type),
    TypeSource(TrioSettingsPart.Type),
    /** Drops the label while the arcs are on; see Prefs.KEY_TYPE_HIDE_ON_WIFI. */
    TypeHideOnWifi(TrioSettingsPart.Type),
    HideHd(TrioSettingsPart.Type),
    // --- readouts and fixed pieces --------------------------------------------
    ShadeNative(TrioSettingsPart.Shade),
    ShadeDetails(TrioSettingsPart.Shade),
    Power(TrioSettingsPart.Readouts),
    Temperature(TrioSettingsPart.Readouts),
    ChargingTemp(TrioSettingsPart.Readouts),
    MemoryPosition(TrioSettingsPart.Memory),
    MemoryInterval(TrioSettingsPart.Memory),
    Clock(TrioSettingsPart.Clock),
    ClockSeconds(TrioSettingsPart.Clock),
    CapsuleColumns(TrioSettingsPart.Structure),
    CapsuleCentered(TrioSettingsPart.Structure),
}

internal fun contentControlsFor(part: TrioSettingsPart, settings: TrioSettings): List<ContentControl> {
    val a = TrioAppearance.of(settings)
    val inside = a.slotted && !a.signalOutOfRing
    val paired = inside && a.hasRingPart(Prefs.PART_SIM_PAIR)
    return ContentControl.entries.filter { control ->
        // Only the top picker owns placement in Duo. Hide the unused controls
        // before building sections so there are no empty headings or inactive rows.
        if (a.duoMode) when (control) {
            ContentControl.Wifi, ContentControl.Clock, ContentControl.Type,
            ContentControl.TypeHideOnWifi, ContentControl.ChargingShowsValue, ContentControl.LowShowsValue, ContentControl.Mobile,
            ContentControl.Sim1, ContentControl.Sim2, ContentControl.SimPair, ContentControl.SignalLayout,
            ContentControl.Value, ContentControl.MemoryPosition -> return@filter false
            else -> Unit
        }
        control.owner == part && control !in listOf(ContentControl.Enabled, ContentControl.Style) && when (control) {
            ContentControl.CapsuleColumns -> a.capsule
            ContentControl.CapsuleCentered -> a.capsule && a.capsuleColumns == 2
            ContentControl.SplitMode, ContentControl.ChargingShowsValue, ContentControl.LowShowsValue -> a.ring
            ContentControl.SplitLink, ContentControl.SplitCap -> a.ring && a.splitMode == 1
            ContentControl.ChargeFlowDirection -> settings.chargeFlow
            ContentControl.BoltAnimation -> a.animatesCharge()
            ContentControl.SignalLayout -> inside
            ContentControl.SimPair, ContentControl.PairSim1, ContentControl.PairSim2,
            ContentControl.PairShape, ContentControl.PairMirror, ContentControl.PairReverse,
            ContentControl.PairSingle -> paired
            ContentControl.Sim1, ContentControl.Sim2 -> inside && !paired
            ContentControl.TypeOnSignal -> a.stackedOut() && a.typeOutOfRing
            ContentControl.DataSim -> if (a.duoMode) a.duoBars
                else a.stackedOut() || (inside && a.hasRingPart(Prefs.PART_MOBILE))
            else -> true
        }
    }.sortedBy { control ->
        if(part!=TrioSettingsPart.Mobile) 0 else listOf(ContentControl.Mobile,
            ContentControl.SignalLayout,ContentControl.SimPair,ContentControl.Sim1,ContentControl.Sim2,
            ContentControl.PairSim1,ContentControl.PairSim2,ContentControl.DataSim,
            ContentControl.PairShape,ContentControl.PairMirror,ContentControl.PairReverse,
            ContentControl.PairSingle,ContentControl.MeasuredSignal).indexOf(control)
    }
}

@Composable
internal fun ContentControlRow(
    control: ContentControl,
    settings: TrioSettings,
    update: ((SettingsRepository) -> Unit) -> Unit,
    ringSettings: TrioSettings = settings,
) {
    val a = TrioAppearance.of(settings)
    val master = listOf(a.glyph to R.string.master_title)
    val positioned = when (control) {
        ContentControl.Value -> TrioZones.Part.VALUE

        // Not a position row: it is a lens over the centre, not a place for the number.
        ContentControl.ChargingShowsValue, ContentControl.LowShowsValue -> null
        ContentControl.Bolt -> null // One combined visibility/position row below.
        ContentControl.Type -> TrioZones.Part.TYPE
        ContentControl.Clock -> TrioZones.Part.CLOCK
        else -> null
    }
    // Wi-Fi is a position row rather than a switch plus a position row: "off" and "nowhere in
    // the ring" are the same intention, so offering both made the user answer the same
    // question twice and made the two controls able to disagree (switch on, nothing placed,
    // no arcs). The row writes both facts in one go - see WifiPositionControl.
    if (control == ContentControl.Bolt) {
        BoltPositionControl(settings, update)
        return
    }
    if (control == ContentControl.Wifi) {
        WifiPositionControl(settings, ringSettings, update)
        return
    }
    if (a.ring && !a.duoMode && positioned != null) {
        RingPositionControl(positioned, ringSettings, update)
        if (control == ContentControl.Type || control == ContentControl.Clock) return
    }
    if (control == ContentControl.Mobile) {
        SignalPositionControl(settings, update)
        return
    }
    // The per-card slot rows exist wherever the arrangement has bands to put a row in: the
    // ring's two openings and the capsule's. Both draw the row as beads/lines in a band, so
    // both can move it. The rectangle cannot - its columns are derived from the mobile switch
    // - so a slot row there would offer a choice that does not exist.
    if (control == ContentControl.Sim1 || control == ContentControl.Sim2) {
        SignalCardPositionControl(
            if (control == ContentControl.Sim1) TrioZones.Part.SIM_1 else TrioZones.Part.SIM_2,
            settings, update, enabled = a.slotted && !a.signalOutOfRing)
        return
    }
    if (control == ContentControl.SimPair) {
        RingPositionControl(TrioZones.Part.SIM_PAIR, ringSettings, update)
        return
    }
    when (control) {
        ContentControl.SimPair -> Unit
        ContentControl.Enabled -> ContentToggle(settings.enabled, R.string.master_title,
            null, emptyList()) { value -> update { it.setEnabled(value) } }
        ContentControl.ShadeNative -> {
            ContentToggle(settings.shadeNative, R.string.shade_native_title,
                R.string.shade_native_summary, master) { value -> update { it.setShadeNative(value) } }
            if (settings.shadeNative) {
                ContentToggle(settings.shadeSystemColors, R.string.shade_system_colors_title,
                    R.string.shade_system_colors_summary, master) { value -> update { it.setShadeSystemColors(value) } }
                ContentChoice(settings.shadeSignal, R.string.shade_signal_title, null,
                    listOf(R.string.stacked_signal_title, R.string.parallel_signal_title,
                        R.string.data_sim_only_title), master) { value -> update { it.setShadeSignal(value) } }
                ContentChoice(settings.shadeType, R.string.shade_type_title, null,
                    listOf(R.string.shade_type_auto, R.string.shade_type_above,
                        R.string.shade_type_beside, R.string.mobile_type_off), master) { value ->
                    update { it.setShadeType(value) }
                }
            }
        }
        ContentControl.ShadeDetails -> {
            ContentToggle(settings.shadeDetails, R.string.shade_details_title,
                R.string.shade_details_summary, master) { value -> update { it.setShadeDetails(value) } }
            if (settings.shadeDetails) {
                val readings = listOf(R.string.mobile_type_off, R.string.perf_power_title,
                    R.string.perf_temp_title, R.string.shade_current, R.string.shade_voltage)
                ContentChoice(settings.shadeReading(true), R.string.shade_top, null, readings, master) { value ->
                    update { it.setShadeReading(true, value) }
                }
                ContentChoice(settings.shadeReading(false), R.string.shade_bottom, null, readings, master) { value ->
                    update { it.setShadeReading(false, value) }
                }
            }
        }
        ContentControl.Style -> {
            val styles = listOf(Prefs.STYLE_RING, Prefs.STYLE_CAPSULE)
            ContentChoice(styles.indexOf(a.style).coerceAtLeast(0), R.string.trio_style_title,
                null,
                listOf(R.string.trio_style_ring, R.string.trio_style_capsule),
                master) { index -> update { it.setTrioStyle(styles[index]) } }
        }
        ContentControl.Wifi -> Unit // Handled above by WifiPositionControl, which returns.
        ContentControl.WifiStandard -> ContentToggle(settings.showWifiStandard,
            R.string.wifi_standard_title, R.string.wifi_standard_summary, master) { value ->
                update { it.setShowWifiStandard(value) }
            }
        ContentControl.Mobile -> Unit
        ContentControl.Sim1, ContentControl.Sim2 -> Unit // Independent placement is the switch.
        ContentControl.PairSim1 -> ContentToggle(
            checked = a.showSim1,
            title = R.string.show_sim_1_title,
            summaryRes = R.string.pair_visibility_summary,
            dependencies = master,
        ) { value -> update { it.setShowSim1(value) } }
        ContentControl.PairSim2 -> ContentToggle(
            checked = a.showSim2,
            title = R.string.show_sim_2_title,
            summaryRes = R.string.pair_visibility_summary,
            dependencies = master,
        ) { value -> update { it.setShowSim2(value) } }
        ContentControl.ChargeFlow -> ContentToggle(settings.chargeFlow,
            R.string.charge_flow_title, R.string.charge_flow_summary, master) { value ->
                update { it.setChargeFlow(value) }
            }
        ContentControl.ChargeFlowDirection -> ContentChoice(settings.chargeFlowDirection,
            R.string.charge_flow_direction_title, null,
            listOf(R.string.charge_flow_clockwise, R.string.charge_flow_counterclockwise),
            master + (settings.chargeFlow to R.string.charge_flow_title)) { value ->
                update { it.setChargeFlowDirection(value) }
            }
        ContentControl.PausedGray -> ContentChoice(if (settings.pausedGrayAll) 1 else 0,
            R.string.paused_gray_title, R.string.paused_gray_summary,
            listOf(R.string.paused_gray_ring, R.string.paused_gray_all), master) { value ->
                update { it.setPausedGrayAll(value == 1) }
            }
        ContentControl.Value -> ContentToggle(a.value, R.string.show_value_title,
            if (a.capsule) R.string.show_value_capsule_summary else null,
            master) { value -> update { it.setShowValue(value) } }
        // A charger puts the number in the ring's middle, whatever the layout arranged
        // there; the centre returns to its own content on unplug. Ring style only - the
        // capsule and the rectangle have no single "middle" to lend.
        ContentControl.LowShowsValue -> ContentToggle(a.lowShowsValue,
            R.string.low_shows_value_title, R.string.low_shows_value_summary, master) { value ->
                update { it.setLowShowsValue(value) }
            }
        ContentControl.ChargingShowsValue -> ContentToggle(a.chargingShowsValue,
            R.string.charging_shows_value_title,
            R.string.charging_shows_value_summary, master) { value ->
                update { it.setChargingShowsValue(value) }
            }
        ContentControl.MeasuredSignal -> ContentToggle(a.measuredSignal,
            R.string.measured_signal_title, R.string.measured_signal_summary, master) { value ->
                update { it.setMeasuredSignal(value) }
            }
        ContentControl.DataSim -> ContentToggle(a.dataSimOnly, R.string.data_sim_only_title,
            null, master) { value -> update { it.setDataSimOnly(value) } }
        ContentControl.SignalLayout -> ContentChoice(
            if (a.hasRingPart(Prefs.PART_SIM_PAIR)) 1 else 0,
            R.string.signal_layout_title, null,
            listOf(R.string.signal_layout_independent, R.string.signal_layout_paired), master,
        ) { value -> update { it.setSignalLayout(value == 1) } }
        ContentControl.SplitMode -> ContentChoice(settings.splitMode, R.string.split_mode_title, null, listOf(R.string.layout_classic, R.string.layout_split), master) { v -> update { it.setSplitMode(v) } }
        ContentControl.SplitLink -> ContentChoice(settings.splitLink, R.string.split_link_title, null, listOf(R.string.option_off, R.string.option_on), master) { v -> update { it.setSplitLink(v) } }
        ContentControl.SplitCap -> ContentChoice(settings.splitCap, R.string.split_cap_title, null, listOf(R.string.option_off, R.string.option_on), master) { v -> update { it.setSplitCap(v) } }
        ContentControl.MemoryPosition -> RingPositionControl(TrioZones.Part.MEMORY, settings, update)
        ContentControl.MemoryInterval -> ContentChoice(listOf(3,5,10).indexOf(settings.memoryIntervalSeconds).coerceAtLeast(0),
            R.string.memory_interval_title,null,listOf(R.string.memory_interval_3,R.string.memory_interval_5,R.string.memory_interval_10),master) { v ->
            update { it.setMemoryIntervalSeconds(listOf(3,5,10)[v]) }
        }
        ContentControl.PairShape -> ContentChoice(settings.pairShape, R.string.pair_shape_title, null, listOf(R.string.dots_curved, R.string.dots_flat), master) { v -> update { it.setPairShape(v) } }
        ContentControl.PairMirror -> ContentChoice(settings.pairMirror, R.string.pair_mirror_title, R.string.pair_mirror_summary, listOf(R.string.option_off, R.string.option_on), master) { v -> update { it.setPairMirror(v) } }
        ContentControl.PairReverse -> ContentChoice(settings.pairReverse, R.string.pair_reverse_title, null, listOf(R.string.option_off, R.string.option_on), master) { v -> update { it.setPairReverse(v) } }
        ContentControl.PairSingle -> ContentChoice(settings.pairSingle, R.string.pair_single_title, null, listOf(R.string.option_off, R.string.option_on), master) { v -> update { it.setPairSingle(v) } }
        ContentControl.Bolt -> Unit // Handled by the combined position row above.
        ContentControl.BoltAnimation -> ContentToggle(settings.boltAnimation, R.string.bolt_animation,
            null, master) { value -> update { it.setBoltAnimation(value) } }
        ContentControl.Type -> ContentChoice(a.typeMode, R.string.show_mobile_type_title,
            null,
            listOf(R.string.mobile_type_off, R.string.mobile_type_inside, R.string.mobile_type_outside),
            master) { value -> update { it.setMobileTypeMode(value) } }
        ContentControl.TypeOnSignal -> ContentToggle(a.typeOnSignal, R.string.type_on_signal_title,
            R.string.type_on_signal_summary, master) { value -> update { it.setTypeOnSignal(value) } }
        ContentControl.TypeSource -> ContentChoice(if (settings.dataRadioType) 1 else 0,
            R.string.type_source_title, R.string.type_source_summary,
            listOf(R.string.type_source_system, R.string.type_source_radio), master) { value ->
                update { it.setDataRadioType(value == 1) }
            }
        // Only meaningful when the label is drawn somewhere: with the type off there is
        // nothing to step aside.
        ContentControl.TypeHideOnWifi -> ContentToggle(settings.typeHideOnWifi,
            R.string.type_hide_on_wifi_title,
            R.string.type_hide_on_wifi_summary, master) { value ->
                update { it.setTypeHideOnWifi(value) }
            }
        ContentControl.HideHd -> ContentToggle(settings.hideHd, R.string.hide_hd_title,
            R.string.hide_hd_summary, master) { value -> update { it.setHideHd(value) } }
        ContentControl.Power -> ContentToggle(settings.perfPower, R.string.perf_power_title,
            null, master) { value -> update { it.setPerfPower(value) } }
        ContentControl.Temperature -> ContentToggle(settings.perfTemp, R.string.perf_temp_title,
            null, master) { value -> update { it.setPerfTemp(value) } }
        ContentControl.ChargingTemp -> ContentToggle(settings.perfTempChargingOnly,
            R.string.perf_temp_charging_only_title,
            R.string.perf_temp_charging_only_summary, master) { value ->
                update { it.setPerfTempChargingOnly(value) }
            }
        ContentControl.Clock -> Unit // Capsule placement is edited in its cells.
        ContentControl.ClockSeconds -> ContentToggle(settings.clockSeconds, R.string.clock_seconds_title,
            R.string.clock_seconds_summary, master) { value -> update { it.setClockSeconds(value) } }
        ContentControl.CapsuleCentered -> ContentToggle(a.capsuleCentered,
            R.string.capsule_centered_title, R.string.capsule_centered_summary, master) { value ->
                update { it.setCapsuleCentered(value) }
            }
        ContentControl.CapsuleColumns -> ContentChoice(settings.capsuleColumns - 2,
            R.string.capsule_columns_title, null,
            listOf(R.string.capsule_columns_two, R.string.capsule_columns_three), master) { value ->
                update { it.setCapsuleColumns(value + 2) }
            }
    }
}

/** The actual menu used by both arrangements, with no separate visibility switch. */
internal fun boltPositionOptions(settings: TrioSettings): List<Int> {
    val positions = if (TrioAppearance.of(settings).duoMode) listOf(R.string.bolt_follow)
    else listOf(R.string.bolt_hidden, R.string.bolt_native) +
        TrioZones.boltPositionZones(settings).map { zone ->
            when (zone) {
                TrioZones.Zone.TOP -> R.string.drawing_hint_top
                TrioZones.Zone.MIDDLE -> R.string.drawing_hint_centre
                TrioZones.Zone.LEFT -> R.string.drawing_hint_left
                TrioZones.Zone.CENTRE -> if (settings.trioStyle == Prefs.STYLE_CAPSULE)
                    R.string.drawing_hint_right else R.string.drawing_hint_centre
                else -> R.string.drawing_hint_bottom
            }
        }
    val styles = listOf(R.string.bolt_outside, R.string.bolt_contour, R.string.bolt_inline, R.string.bolt_color)
    return if (settings.duoMode && settings.trioStyle == Prefs.STYLE_RING)
        positions + styles + listOf(R.string.bolt_native, R.string.bolt_hidden) else positions + styles
}

internal fun boltChoice(settings: TrioSettings, options: List<Int>): Int = when (settings.boltMode) {
    Prefs.BOLT_COLOR -> options.indexOf(R.string.bolt_color)
    Prefs.BOLT_NATIVE -> options.indexOf(R.string.bolt_native)
    Prefs.BOLT_HIDDEN -> options.indexOf(R.string.bolt_hidden).coerceAtLeast(0)
    Prefs.BOLT_OUTSIDE -> options.indexOf(R.string.bolt_outside)
    Prefs.BOLT_CONTOUR -> options.indexOf(R.string.bolt_contour)
    Prefs.BOLT_INLINE -> options.indexOf(R.string.bolt_inline)
    else -> if (TrioAppearance.of(settings).duoMode) 0 else TrioZones.boltPosition(settings)
}

@Composable
private fun BoltPositionControl(
    settings: TrioSettings,
    update: ((SettingsRepository) -> Unit) -> Unit,
) {
    val options = boltPositionOptions(settings)
    val selected = boltChoice(settings, options)
    ContentChoice(
        selected = selected,
        title = R.string.ring_position_bolt,
        summaryRes = when (options[selected]) {
            R.string.bolt_color -> R.string.bolt_color_hint
            R.string.bolt_native -> R.string.bolt_native_hint
            R.string.bolt_outside -> R.string.bolt_outside_hint
            R.string.bolt_contour -> R.string.bolt_contour_hint
            R.string.bolt_inline -> R.string.bolt_inline_hint
            else -> R.string.show_bolt_summary
        },
        options = options,
        dependencies = listOf(settings.enabled to R.string.master_title),
    ) { position ->
        update { repo ->
            when (options[position]) {
                R.string.bolt_color -> repo.setBoltMode(Prefs.BOLT_COLOR)
                R.string.bolt_native -> repo.setBoltMode(Prefs.BOLT_NATIVE)
                R.string.bolt_hidden -> repo.setBoltMode(Prefs.BOLT_HIDDEN)
                R.string.bolt_outside -> repo.setBoltMode(Prefs.BOLT_OUTSIDE)
                R.string.bolt_contour -> repo.setBoltMode(Prefs.BOLT_CONTOUR)
                R.string.bolt_inline -> repo.setBoltMode(Prefs.BOLT_INLINE)
                R.string.bolt_follow -> repo.setBoltMode(Prefs.BOLT_FOLLOW)
                else -> repo.setBoltPosition(position)
            }
        }
    }
    val a = TrioAppearance.of(settings)
    if (a.inlineBoltAvailable()) {
        ContentToggle(a.inlineBolt, R.string.inline_bolt_title, R.string.inline_bolt_summary,
            listOf(settings.enabled to R.string.master_title)) { value -> update { it.setInlineBolt(value) } }
    }
}

@Composable
private fun SignalPositionControl(
    settings: TrioSettings,
    update: ((SettingsRepository) -> Unit) -> Unit,
) {
    val selected = when {
        settings.signalMode == Prefs.SIGNAL_PARALLEL -> 3
        settings.signalMode == Prefs.SIGNAL_IN_RING -> 0
        settings.stackedSignal -> 2
        else -> 1
    }
    ContentChoice(
        selected = selected,
        title = R.string.ring_position_mobile,
        summaryRes = if (selected == 3) R.string.parallel_signal_summary else null,
        options = listOf(R.string.signal_mode_in_ring, R.string.signal_mode_out_ring,
            R.string.stacked_signal_title, R.string.parallel_signal_title),
        dependencies = listOf(settings.enabled to R.string.master_title),
        onChange = { value ->
            val mode = when (value) {
                0 -> Prefs.SIGNAL_IN_RING
                3 -> Prefs.SIGNAL_PARALLEL
                else -> Prefs.SIGNAL_OUT_RING
            }
            update { it.setSignalMode(mode, value == 2) }
        },
    )
}

/**
 * Whether the signal is drawn inside the glyph, which is what enables the per-card rows.
 *
 * <p>Covers the capsule as well as the ring: both draw the rows in a band, so both can place
 * them. The rectangle cannot, and [TrioAppearance.slotted] is what the callers gate on, so
 * this only has to answer the shared part.
 */
private fun signalInsideRing(a: TrioAppearance): Boolean =
    a.mobile && a.slotted && !a.signalOutOfRing

/** The two openings have the same identity in a ring and in either capsule. */
internal enum class SignalCardPosition(val zone: TrioZones.Zone?, val title: Int) {
    Hidden(null, R.string.signal_hidden),
    Top(TrioZones.Zone.TOP, R.string.drawing_hint_top),
    Bottom(TrioZones.Zone.BOTTOM, R.string.drawing_hint_bottom);

    fun applyTo(settings: TrioSettings, part: TrioZones.Part): TrioSettings {
        val first = part == TrioZones.Part.SIM_1
        val twin = if (first) TrioZones.Part.SIM_2 else TrioZones.Part.SIM_1
        if (zone != null && visible(settings, twin) == this) return settings
        if (zone != null && placement(settings, part) != this) {
            return TrioZones.withPiece(settings, zone.ordinal, part)
        }
        // Keep the entire candidate list. Re-inserting the SIM at index 0 on
        // restore would silently move it ahead of the user's Wi-Fi or bolt.
        return settings.copy().also {
            if (first) it.showSim1 = zone != null else it.showSim2 = zone != null
            if (zone != null) it.showMobile = true
        }
    }

    companion object {
        fun placement(settings: TrioSettings, part: TrioZones.Part): SignalCardPosition {
            val id = TrioZones.encodePart(part)
            return entries.firstOrNull { it.zone != null && id in settings.ringZones[it.zone.ordinal] }
                ?: Hidden
        }

        fun visible(settings: TrioSettings, part: TrioZones.Part): SignalCardPosition {
            val shown = if (part == TrioZones.Part.SIM_1) settings.showSim1 else settings.showSim2
            return if (shown) placement(settings, part) else Hidden
        }
    }
}

@Composable
private fun SignalCardPositionControl(
    part: TrioZones.Part,
    settings: TrioSettings,
    update: ((SettingsRepository) -> Unit) -> Unit,
    enabled: Boolean,
) {
    val first = part == TrioZones.Part.SIM_1
    val twin = if (first) TrioZones.Part.SIM_2 else TrioZones.Part.SIM_1
    val current = SignalCardPosition.visible(settings, part)
    val saved = SignalCardPosition.placement(settings, part)
    val taken = SignalCardPosition.visible(settings, twin)
    ContentChoice(
        selected = current.ordinal,
        title = if (first) R.string.ring_position_sim_1 else R.string.ring_position_sim_2,
        summaryRes = null,
        options = SignalCardPosition.entries.map {
            if (current == SignalCardPosition.Hidden && it == saved && it != taken) {
                when (it) {
                    SignalCardPosition.Top -> R.string.signal_restore_top
                    SignalCardPosition.Bottom -> R.string.signal_restore_bottom
                    SignalCardPosition.Hidden -> it.title
                }
            } else it.title
        },
        dependencies = listOf(settings.enabled to R.string.master_title),
        enabled = enabled,
        blockedIndices = if (taken.zone == null) emptySet() else setOf(taken.ordinal),
        onChange = { value -> update { it.setSignalCardPosition(part, SignalCardPosition.entries[value]) } },
    )
}

/**
 * Wi-Fi's position, with "off" as one of the choices.
 *
 * <p>Wi-Fi is the one piece whose switch and position always changed together: switching it
 * off and removing it from the ring produced the same picture, and switching it on with
 * nothing placed produced none. Two rows for one decision invited the pair to disagree, so
 * they are one row here - index 0 means off-and-unplaced, 1..3 mean on-and-in-that-third.
 *
 * <p>Both facts are written together through [SettingsRepository.setWifiPosition], because
 * writing them separately would leave a frame in between where the switch and the layout
 * disagree.
 */
@Composable
private fun WifiPositionControl(
    settings: TrioSettings,
    ringSettings: TrioSettings,
    update: ((SettingsRepository) -> Unit) -> Unit,
) {
    val id = TrioZones.encodePart(TrioZones.Part.WIFI)
    // The capsule has FOUR cells and the ring three, so the list of choices - and the
    // mapping from a stored zone back to a row in it - is per-arrangement, exactly as
    // RingPositionControl does it. This row used to take the array INDEX as the answer
    // and pair it with a fixed three-band list, which in the capsule named the wrong
    // cell: Zone order is TOP, CENTRE, BOTTOM, LEFT, so a piece in the left cell sits at
    // index 3 - read as "fourth choice", which in a four-item list is the BOTTOM label.
    // The list had no Left entry at all, so there was no way to name that cell either.
    val capsule = ringSettings.trioStyle == Prefs.STYLE_CAPSULE
    val slots = TrioZones.zonesFor(ringSettings).toList()
    val placedAt = ringSettings.ringZones.indexOfFirst { it.contains(id) }
    val slotIndex = if (placedAt < 0) 0 else slots.indexOf(TrioZones.Zone.entries[placedAt]) + 1
    // Off wins over "placed somewhere": a switch that is off draws no arcs whatever the
    // layout says, so reporting a slot here would name a place that produces nothing.
    val selected = if (!settings.showWifi) 0 else slotIndex
    ContentChoice(selected, R.string.ring_position_wifi, null,
        listOf(R.string.ring_position_native) + slots.map { zone ->
            when (zone) {
                TrioZones.Zone.TOP -> R.string.drawing_hint_top
                TrioZones.Zone.MIDDLE -> R.string.drawing_hint_centre
                TrioZones.Zone.LEFT -> R.string.drawing_hint_left
                TrioZones.Zone.CENTRE -> if (capsule) R.string.drawing_hint_right
                    else R.string.drawing_hint_centre
                else -> R.string.drawing_hint_bottom
            }
        },
        listOf(settings.enabled to R.string.master_title)) { value ->
        update { it.setWifiPosition(value) }
    }
}

/**
 * The one option every position dropdown has to be able to refuse: the ring's middle does
 * not hold a signal row.
 *
 * <p>Written as a set of option indices rather than as a boolean so the caller can add the
 * options it has its own reason to disable - the third the other card already holds - and
 * hand one set to [ContentChoice]. The index is the zone's ordinal plus one: zero is "not
 * placed" in every one of these dropdowns, and 1..3 mirror the three bands.
 *
 * <p>Only meaningful where the row is actually a ring row. The per-card rows are ring-only,
 * and the Wi-Fi row never names a signal row, so in practice this is the card rows' own
 * constant - kept a function so the arithmetic cannot be written slightly differently in
 * two places.
 */
private fun middleBlocked(part: TrioZones.Part): Set<Int> =
    if (TrioZones.isSignalRow(part)) setOf(TrioZones.Zone.CENTRE.ordinal + 1) else emptySet()

@Composable
private fun RingPositionControl(
    part: TrioZones.Part,
    settings: TrioSettings,
    update: ((SettingsRepository) -> Unit) -> Unit,
) {
    val id = TrioZones.encodePart(part)
    // Which zone's list currently holds this piece, or 0 for "not placed".
    //
    // The dropdown is a shortcut into the priority lists, not a second source of truth: it
    // reads where the piece sits and writes the same layout the editor's list edits. A piece
    // in more than one zone cannot happen (placing moves it), so one answer is enough.
    val zones = settings.ringZones
    // The capsule has FOUR cells (top, left, right, bottom) and the ring has three, so
    // the list of choices is per-arrangement. It used to be a fixed [native, top,
    // centre, bottom]: in the capsule the cell at index 3 is the LEFT one, and that
    // list labelled it 涓嬮儴 - a piece sitting on the left reported itself as being at
    // the bottom. The order here is also the order the reader sees, so it has to match
    // the tab strip.
    val slots = if (part == TrioZones.Part.SIM_PAIR) {
        listOf(TrioZones.Zone.TOP, TrioZones.Zone.CENTRE, TrioZones.Zone.BOTTOM)
    } else TrioZones.zonesFor(settings).toList()
    // The stored index is a ZONE ordinal, and the choices are listed in [slots] order.
    // Translate one into the other rather than assuming they agree - that assumption
    // is what produced the wrong label.
    val placedAt = zones.indexOfFirst { it.contains(id) }
    val slotIndex = if (placedAt < 0) 0 else slots.indexOf(TrioZones.Zone.entries[placedAt]) + 1
    val outOfRing = part == TrioZones.Part.TYPE
            && settings.mobileTypeMode == Prefs.MOBILE_TYPE_OUT_RING
    val selected = if (outOfRing) slots.size + 1 else slotIndex
    // The row's title is the SLOT it picks, never the component's own switch name.
    // Reusing the switch title put "显示移动信号点" above "显示移动信号点" - two rows
    // with the same name and different meanings, which reads as a duplicate bug rather
    // than as "choose the slot, then switch it on".
    val title = when (part) {
        TrioZones.Part.WIFI -> R.string.ring_position_wifi
        TrioZones.Part.MOBILE -> R.string.ring_position_mobile
        TrioZones.Part.SIM_1 -> R.string.ring_position_sim_1
        TrioZones.Part.SIM_2 -> R.string.ring_position_sim_2
        TrioZones.Part.SIM_PAIR -> R.string.sim_pair_position_title
        TrioZones.Part.VALUE -> R.string.ring_position_value
        TrioZones.Part.BOLT -> R.string.ring_position_bolt
        TrioZones.Part.TYPE -> R.string.ring_position_type
        TrioZones.Part.CLOCK -> R.string.ring_position_clock
        TrioZones.Part.MEMORY -> R.string.ring_position_memory
    }
    val paired = part == TrioZones.Part.SIM_PAIR
    val unplaced = if (paired) emptyList() else listOf(if (part == TrioZones.Part.TYPE || part == TrioZones.Part.MEMORY) R.string.signal_hidden else R.string.ring_position_native)
    val choice = if (paired) (selected - 1).coerceAtLeast(0) else selected
    ContentChoice(choice, title,
        null,
        unplaced + slots.map { zone ->
            when (zone) {
                TrioZones.Zone.TOP -> R.string.drawing_hint_top
                TrioZones.Zone.MIDDLE -> R.string.drawing_hint_centre
                TrioZones.Zone.LEFT -> R.string.drawing_hint_left
                TrioZones.Zone.CENTRE -> if (settings.trioStyle == Prefs.STYLE_CAPSULE)
                    R.string.drawing_hint_right else R.string.drawing_hint_centre
                else -> R.string.drawing_hint_bottom
            }
        } +
            if (part == TrioZones.Part.TYPE) listOf(R.string.mobile_type_outside) else emptyList(),
        listOf(settings.enabled to R.string.master_title),
        // A signal row cannot be put in the middle band - see [middleBlocked]. The row is
        // mostly used by pieces that have no such restriction, so the set is empty for them
        // and [ContentChoice] takes its plain path.
        blockedIndices = if (part == TrioZones.Part.SIM_PAIR) emptySet() else middleBlocked(part),
    ) { value ->
        update { it.setRingPartPosition(part, if (paired) value + 1 else value) }
    }
}

/**
 * A switch row, optionally with a description under its title.
 *
 * <p>[summaryRes] is null for the rows that explain themselves: the master switch
 * (whose own title already says what it turns on) and the ring-position dropdown
 * (whose options name the slots). Miuix drops the description line entirely when
 * the summary is null, so the row is not left with an empty second line.
 */
@Composable
private fun ContentToggle(
    checked: Boolean,
    title: Int,
    summaryRes: Int?,
    dependencies: List<Pair<Boolean, Int>>,
    onChange: (Boolean) -> Unit,
) {
    ContentGate(dependencies) {
        SwitchPreference(
            checked = checked,
            title = stringResource(title),
            summary = summaryRes?.let { stringResource(it) },
            insideMargin = SettingsItemMargin,
            enabled = dependencies.all { it.first },
            onCheckedChange = onChange,
        )
    }
}

/**
 * A dropdown row, optionally with a description and with individual options disabled.
 *
 * <p>[blockedIndices] is for the options that exist but may not be chosen right now - the
 * third already held by the other card. Disabling the entry rather than dropping it keeps
 * the list the same length as the other cards' lists, so the numeric order the row writes
 * stays the same everywhere.
 *
 * @param enabled a gate independent of [dependencies]: the row can be live while depending
 *   on nothing, which is what the per-card rows need when the signal is outside the ring.
 */
@Composable
internal fun ContentChoice(
    selected: Int,
    title: Int,
    summaryRes: Int?,
    options: List<Int>,
    dependencies: List<Pair<Boolean, Int>>,
    enabled: Boolean = true,
    blockedIndices: Set<Int> = emptySet(),
    onChange: (Int) -> Unit,
) {
    ContentGate(dependencies) {
        if (blockedIndices.isEmpty()) {
            GlassDropdownPreference(
                items = options.map { stringResource(it) },
                selectedIndex = selected,
                title = stringResource(title),
                summary = summaryRes?.let { stringResource(it) },
                insideMargin = SettingsItemMargin,
                enabled = enabled && dependencies.all { it.first },
                onSelectedIndexChange = onChange,
            )
        } else {
            GlassDropdownPreference(
                entry = DropdownEntry(
                    items = options.mapIndexed { index, res ->
                        DropdownItem(
                            text = stringResource(res),
                            enabled = index !in blockedIndices,
                            selected = index == selected,
                            // The list carries its own per-item state, so each entry has
                            // to report its own choice back.
                            onClick = { onChange(index) },
                        )
                    },
                    enabled = enabled && dependencies.all { it.first },
                ),
                title = stringResource(title),
                summary = summaryRes?.let { stringResource(it) },
                insideMargin = SettingsItemMargin,
                enabled = enabled && dependencies.all { it.first },
            )
        }
    }
}

@Composable
private fun ContentGate(dependencies: List<Pair<Boolean, Int>>, content: @Composable () -> Unit) {
    val missing = dependencies.firstOrNull { !it.first }
    val hint = missing?.let { stringResource(R.string.gate_hint, stringResource(it.second)) }
    TooltipBox(text = hint.orEmpty(), enabled = hint != null, content = content)
}

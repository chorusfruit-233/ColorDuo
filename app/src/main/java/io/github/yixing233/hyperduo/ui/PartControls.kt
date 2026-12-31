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

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import io.github.yixing233.hyperduo.Prefs
import io.github.yixing233.hyperduo.R
import io.github.yixing233.hyperduo.TrioAppearance
import io.github.yixing233.hyperduo.TrioRenderer
import io.github.yixing233.hyperduo.TrioSettings
import io.github.yixing233.hyperduo.TrioZones
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TooltipBox
import top.yukonga.miuix.kmp.overlay.OverlayBottomSheet
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.backdrops.layerBackdrop

/**
 * One switchable component, paired with the title the settings screen shows for
 * it. The drawing page needs the name as well as the identity, because the dialog
 * it opens is titled with it.
 */
internal enum class TrioSettingsPart(val part: TrioZones.Part?, val labelRes: Int) {
    Structure(null, R.string.structure_title),
    Appearance(null, R.string.drawing_part_appearance),
    Battery(null, R.string.drawing_part_battery),
    Readouts(null, R.string.perf_pair_title),
    Shade(null, R.string.group_shade),
    Wifi(TrioZones.Part.WIFI, R.string.show_wifi_title),
    /**
     * The signal card, and the one place a per-card row is chosen.
     *
     * <p>SIM 1 and SIM 2 used to be cards of their own, which meant two cards in the
     * component library whose sheets were one shared set of settings - there was no
     * second thing to set, so the second card could only repeat the first. The two
     * cards are one kind of ink (a row of level dots, from one set of geometry
     * constants); what differs between them is which reading they show. So they are
     * rows inside this card instead: "show mobile dots" is the aggregate meter, and
     * the two per-card rows sit under it.
     */
    Mobile(TrioZones.Part.MOBILE, R.string.show_mobile_title),
    Value(TrioZones.Part.VALUE, R.string.show_value_title),
    Bolt(TrioZones.Part.BOLT, R.string.show_bolt_title),
    Type(TrioZones.Part.TYPE, R.string.show_mobile_type_title),
    Memory(TrioZones.Part.MEMORY, R.string.drawing_occupant_memory),
    Clock(TrioZones.Part.CLOCK, R.string.drawing_occupant_clock),
    ;

    companion object {
        /**
         * The entry for {@code part}, or null when it has no row of its own.
         *
         * <p>SIM 1 and SIM 2 have no card of their own any more, so they resolve to the
         * signal card: tapping either card's ink on the preview opens the one sheet that
         * offers both switches.
         */
        fun of(part: TrioZones.Part?): TrioSettingsPart? = when (part) {
            null -> null
            TrioZones.Part.TYPE -> Wifi
            TrioZones.Part.SIM_1, TrioZones.Part.SIM_2, TrioZones.Part.SIM_PAIR -> Mobile
            else -> entries.firstOrNull { it.part == part }
        }
    }
}

/**
 * The sections of the size page. The drawing page's per-part dialog reuses the
 * same rows, so the two places that can change a size share one definition or
 * they drift - which is the failure this file exists to prevent.
 */
internal enum class GeometryGroup(val titleRes: Int) {
    Scale(R.string.group_scale),
    Stroke(R.string.group_stroke),
    Text(R.string.group_text),
    Type(R.string.group_type),
    OutSignal(R.string.group_out_signal),
    Track(R.string.group_track),
}

/**
 * Font weights snap in hundreds: 100, 200, ... 900.
 *
 * <p>Lives here rather than on the settings screen because the weight rows do: the
 * three sliders that use it are rows of [geometrySliders], and a step restated at
 * each of them is three copies of one number. It was `WEIGHT_STEP` beside the old
 * hand-written `geometryTab`, which left it dead the moment the rows moved here.
 */
private const val WEIGHT_STEP = 100

/**
 * One size row, described once.
 *
 * <p>Every field is a function of the appearance rather than a captured value,
 * because several rows rename themselves for the rectangular arrangement and
 * every row's gate has to follow the current snapshot.
 *
 * @param part which component this row sizes, or null when it belongs to the
 *   glyph as a whole rather than to one switchable piece. The drawing page's
 *   long-press dialog filters on this.
 */
internal enum class SliderScope { Shared, GroupPlacement, SplitLeft, SplitRight, CapsuleStructure, PairedSignal }

internal class SliderSpec(
    val group: GeometryGroup,
    val part: TrioZones.Part?,
    val min: Int,
    val max: Int,
    /**
     * The ceiling for the current appearance, when it is not a constant.
     *
     * <p>Only the percentage uses it: a placed reading in the ring is sized by the third it
     * sits in, which can carry far more than the fixed slots of the capsule and rectangle.
     * Defaults to [max], so every other row keeps its constant span.
     */
    val maxFor: (TrioAppearance) -> Int = { max },
    val read: (TrioSettings) -> Int,
    val write: (SettingsRepository, Int) -> Unit,
    val titleRes: (TrioAppearance) -> Int,
    val summaryRes: (TrioAppearance) -> Int,
    val enabled: (TrioAppearance) -> Boolean,
    /** The gates whose titles explain a greyed-out row, in reading order. */
    val hints: (TrioAppearance) -> List<Pair<Boolean, Int>> = { emptyList() },
    val step: Int = 1,
    val suffix: String? = null,
    val halfUnits: Boolean = false,
    val editorOwner: TrioSettingsPart = TrioSettingsPart.Appearance,
    val scope: SliderScope = SliderScope.Shared,
)

/**
 * Every size row in the module, as one table.
 *
 * <p>Both the size page and the drawing page's part dialog render from this list,
 * so a new slider is added here rather than in two places. The order within a
 * group is the order the size page shows.
 *
 * <p>The gates are the rule the whole settings screen follows: a row may be gated
 * by <em>other</em> switches but never by its own value, or switching it off would
 * disable the row and it could never be turned back on. See the note on the
 * percentage-weight row, which is gated on the percentage switch rather than on
 * the rule that decides whether a percentage is drawn.
 */
private val sliderTable by lazy { buildGeometrySliders() }
internal fun geometrySliders(): List<SliderSpec> = sliderTable
private fun buildGeometrySliders(): List<SliderSpec> {
    val value = TrioZones.Part.VALUE
    val wifi = TrioZones.Part.WIFI
    val mobile = TrioZones.Part.MOBILE
    val type = TrioZones.Part.TYPE
    val bolt = TrioZones.Part.BOLT
    return listOf(
        SliderSpec(group = GeometryGroup.Text, part = TrioZones.Part.WIFI,
            min = Prefs.MIN_WIFI_STANDARD_OFFSET, max = Prefs.MAX_WIFI_STANDARD_OFFSET,
            read = { it.wifiDx }, write = { r, v -> r.setWifiDx(v) },
            titleRes = { R.string.wifi_dx_title }, summaryRes = { R.string.component_dx_summary },
            enabled = { it.glyph }, editorOwner = TrioSettingsPart.Wifi),
        SliderSpec(group = GeometryGroup.Text, part = TrioZones.Part.WIFI,
            min = Prefs.MIN_WIFI_STANDARD_OFFSET, max = Prefs.MAX_WIFI_STANDARD_OFFSET,
            read = { it.wifiDy }, write = { r, v -> r.setWifiDy(v) },
            titleRes = { R.string.wifi_dy_title }, summaryRes = { R.string.component_dy_summary },
            enabled = { it.glyph }, editorOwner = TrioSettingsPart.Wifi),
        SliderSpec(group = GeometryGroup.Text, part = TrioZones.Part.MOBILE,
            min = Prefs.MIN_WIFI_STANDARD_OFFSET, max = Prefs.MAX_WIFI_STANDARD_OFFSET,
            read = { it.mobileDx }, write = { r, v -> r.setMobileDx(v) },
            titleRes = { R.string.mobile_dx_title }, summaryRes = { R.string.component_dx_summary },
            enabled = { it.glyph }, editorOwner = TrioSettingsPart.Mobile),
        SliderSpec(group = GeometryGroup.Text, part = TrioZones.Part.MOBILE,
            min = Prefs.MIN_WIFI_STANDARD_OFFSET, max = Prefs.MAX_WIFI_STANDARD_OFFSET,
            read = { it.mobileDy }, write = { r, v -> r.setMobileDy(v) },
            titleRes = { R.string.mobile_dy_title }, summaryRes = { R.string.component_dy_summary },
            enabled = { it.glyph }, editorOwner = TrioSettingsPart.Mobile),
        SliderSpec(group = GeometryGroup.Text, part = TrioZones.Part.MOBILE,
            min = Prefs.MIN_WIFI_STANDARD_OFFSET, max = Prefs.MAX_WIFI_STANDARD_OFFSET,
            read = { it.sim1Dx }, write = { r, v -> r.setSim1Dx(v) },
            titleRes = { R.string.sim1_dx_title }, summaryRes = { R.string.component_dx_summary },
            enabled = { it.glyph }, editorOwner = TrioSettingsPart.Mobile),
        SliderSpec(group = GeometryGroup.Text, part = TrioZones.Part.MOBILE,
            min = Prefs.MIN_WIFI_STANDARD_OFFSET, max = Prefs.MAX_WIFI_STANDARD_OFFSET,
            read = { it.sim1Dy }, write = { r, v -> r.setSim1Dy(v) },
            titleRes = { R.string.sim1_dy_title }, summaryRes = { R.string.component_dy_summary },
            enabled = { it.glyph }, editorOwner = TrioSettingsPart.Mobile),
        SliderSpec(group = GeometryGroup.Text, part = TrioZones.Part.MOBILE,
            min = Prefs.MIN_WIFI_STANDARD_OFFSET, max = Prefs.MAX_WIFI_STANDARD_OFFSET,
            read = { it.sim2Dx }, write = { r, v -> r.setSim2Dx(v) },
            titleRes = { R.string.sim2_dx_title }, summaryRes = { R.string.component_dx_summary },
            enabled = { it.glyph }, editorOwner = TrioSettingsPart.Mobile),
        SliderSpec(group = GeometryGroup.Text, part = TrioZones.Part.MOBILE,
            min = Prefs.MIN_WIFI_STANDARD_OFFSET, max = Prefs.MAX_WIFI_STANDARD_OFFSET,
            read = { it.sim2Dy }, write = { r, v -> r.setSim2Dy(v) },
            titleRes = { R.string.sim2_dy_title }, summaryRes = { R.string.component_dy_summary },
            enabled = { it.glyph }, editorOwner = TrioSettingsPart.Mobile),
        SliderSpec(group = GeometryGroup.Text, part = TrioZones.Part.VALUE,
            min = Prefs.MIN_WIFI_STANDARD_OFFSET, max = Prefs.MAX_WIFI_STANDARD_OFFSET,
            read = { it.valueDx }, write = { r, v -> r.setValueDx(v) },
            titleRes = { R.string.value_dx_title }, summaryRes = { R.string.component_dx_summary },
            enabled = { it.glyph }, editorOwner = TrioSettingsPart.Value),
        SliderSpec(group = GeometryGroup.Text, part = TrioZones.Part.VALUE,
            min = Prefs.MIN_WIFI_STANDARD_OFFSET, max = Prefs.MAX_WIFI_STANDARD_OFFSET,
            read = { it.valueDy }, write = { r, v -> r.setValueDy(v) },
            titleRes = { R.string.value_dy_title }, summaryRes = { R.string.component_dy_summary },
            enabled = { it.glyph }, editorOwner = TrioSettingsPart.Value),
        SliderSpec(group = GeometryGroup.Text, part = TrioZones.Part.BOLT,
            min = Prefs.MIN_WIFI_STANDARD_OFFSET, max = Prefs.MAX_WIFI_STANDARD_OFFSET,
            read = { it.boltDx }, write = { r, v -> r.setBoltDx(v) },
            titleRes = { R.string.bolt_dx_title }, summaryRes = { R.string.component_dx_summary },
            enabled = { it.glyph }, editorOwner = TrioSettingsPart.Bolt),
        SliderSpec(group = GeometryGroup.Text, part = TrioZones.Part.BOLT,
            min = Prefs.MIN_WIFI_STANDARD_OFFSET, max = Prefs.MAX_WIFI_STANDARD_OFFSET,
            read = { it.boltDy }, write = { r, v -> r.setBoltDy(v) },
            titleRes = { R.string.bolt_dy_title }, summaryRes = { R.string.component_dy_summary },
            enabled = { it.glyph }, editorOwner = TrioSettingsPart.Bolt),
        SliderSpec(group = GeometryGroup.Text, part = TrioZones.Part.TYPE,
            min = Prefs.MIN_WIFI_STANDARD_OFFSET, max = Prefs.MAX_WIFI_STANDARD_OFFSET,
            read = { it.typeDx }, write = { r, v -> r.setTypeDx(v) },
            titleRes = { R.string.type_dx_title }, summaryRes = { R.string.component_dx_summary },
            enabled = { it.glyph }, editorOwner = TrioSettingsPart.Wifi),
        SliderSpec(group = GeometryGroup.Text, part = TrioZones.Part.TYPE,
            min = Prefs.MIN_WIFI_STANDARD_OFFSET, max = Prefs.MAX_WIFI_STANDARD_OFFSET,
            read = { it.typeDy }, write = { r, v -> r.setTypeDy(v) },
            titleRes = { R.string.type_dy_title }, summaryRes = { R.string.component_dy_summary },
            enabled = { it.glyph }, editorOwner = TrioSettingsPart.Wifi),
        SliderSpec(group = GeometryGroup.Text, part = TrioZones.Part.CLOCK,
            min = Prefs.MIN_WIFI_STANDARD_OFFSET, max = Prefs.MAX_WIFI_STANDARD_OFFSET,
            read = { it.clockDx }, write = { r, v -> r.setClockDx(v) },
            titleRes = { R.string.clock_dx_title }, summaryRes = { R.string.component_dx_summary },
            enabled = { it.glyph }, editorOwner = TrioSettingsPart.Clock),
        SliderSpec(group = GeometryGroup.Text, part = TrioZones.Part.CLOCK,
            min = Prefs.MIN_WIFI_STANDARD_OFFSET, max = Prefs.MAX_WIFI_STANDARD_OFFSET,
            read = { it.clockDy }, write = { r, v -> r.setClockDy(v) },
            titleRes = { R.string.clock_dy_title }, summaryRes = { R.string.component_dy_summary },
            enabled = { it.glyph }, editorOwner = TrioSettingsPart.Clock),
        SliderSpec(group = GeometryGroup.Text, part = null,
            min = Prefs.MIN_WIFI_STANDARD_OFFSET, max = Prefs.MAX_WIFI_STANDARD_OFFSET,
            read = { it.batteryDx }, write = { r, v -> r.setBatteryDx(v) },
            titleRes = { R.string.battery_dx_title }, summaryRes = { R.string.component_dx_summary },
            enabled = { it.glyph }, editorOwner = TrioSettingsPart.Battery),
        SliderSpec(group = GeometryGroup.Text, part = null,
            min = Prefs.MIN_WIFI_STANDARD_OFFSET, max = Prefs.MAX_WIFI_STANDARD_OFFSET,
            read = { it.batteryDy }, write = { r, v -> r.setBatteryDy(v) },
            titleRes = { R.string.battery_dy_title }, summaryRes = { R.string.component_dy_summary },
            enabled = { it.glyph }, editorOwner = TrioSettingsPart.Battery),
        SliderSpec(group = GeometryGroup.Text, part = null,
            min = Prefs.MIN_WIFI_STANDARD_OFFSET, max = Prefs.MAX_WIFI_STANDARD_OFFSET,
            read = { it.perfDx }, write = { r, v -> r.setPerfDx(v) },
            titleRes = { R.string.perf_dx_title }, summaryRes = { R.string.component_dx_summary },
            enabled = { it.glyph }, editorOwner = TrioSettingsPart.Readouts),
        SliderSpec(group = GeometryGroup.Text, part = null,
            min = Prefs.MIN_WIFI_STANDARD_OFFSET, max = Prefs.MAX_WIFI_STANDARD_OFFSET,
            read = { it.perfDy }, write = { r, v -> r.setPerfDy(v) },
            titleRes = { R.string.perf_dy_title }, summaryRes = { R.string.component_dy_summary },
            enabled = { it.glyph }, editorOwner = TrioSettingsPart.Readouts),
        SliderSpec(group = GeometryGroup.Track, part = null,
            min = Prefs.MIN_CHARGE_FLOW_SPEED, max = Prefs.MAX_CHARGE_FLOW_SPEED, read = { it.chargeFlowSpeed },
            write = { r, v -> r.setChargeFlowSpeed(v) }, titleRes = { R.string.charge_flow_speed_title },
            summaryRes = { R.string.charge_flow_speed_summary }, enabled = { it.glyph && it.chargeFlow },
            hints = { listOf(it.glyph to R.string.master_title, it.chargeFlow to R.string.charge_flow_title) },
            suffix = "%", editorOwner = TrioSettingsPart.Battery),
        SliderSpec(group = GeometryGroup.Track, part = null,
            min = Prefs.MIN_CHARGE_FLOW_WIDTH, max = Prefs.MAX_CHARGE_FLOW_WIDTH, read = { it.chargeFlowWidth },
            write = { r, v -> r.setChargeFlowWidth(v) }, titleRes = { R.string.charge_flow_width_title },
            summaryRes = { R.string.charge_flow_width_summary }, enabled = { it.glyph && it.chargeFlow },
            hints = { listOf(it.glyph to R.string.master_title, it.chargeFlow to R.string.charge_flow_title) },
            suffix = "%", editorOwner = TrioSettingsPart.Battery),
        SliderSpec(group = GeometryGroup.Track, part = null,
            min = Prefs.MIN_CHARGE_FLOW_GRADIENT, max = Prefs.MAX_CHARGE_FLOW_GRADIENT, read = { it.chargeFlowGradient },
            write = { r, v -> r.setChargeFlowGradient(v) }, titleRes = { R.string.charge_flow_gradient_title },
            summaryRes = { R.string.charge_flow_gradient_summary }, enabled = { it.glyph && it.chargeFlow },
            hints = { listOf(it.glyph to R.string.master_title, it.chargeFlow to R.string.charge_flow_title) },
            suffix = "%", editorOwner = TrioSettingsPart.Battery),
        SliderSpec(scope = SliderScope.PairedSignal, group = GeometryGroup.Type, part = mobile,
            min = Prefs.MIN_PAIR_PITCH, max = Prefs.MAX_PAIR_PITCH, read = { it.pairPitch },
            write = { r, v -> r.setPairPitch(v) }, titleRes = { R.string.pair_pitch_title },
            summaryRes = { R.string.geometry_value_summary }, enabled = { it.glyph && it.slotted }, editorOwner = TrioSettingsPart.Mobile),
        SliderSpec(scope = SliderScope.PairedSignal, group = GeometryGroup.Type, part = mobile,
            min = Prefs.MIN_PAIR_BEND, max = Prefs.MAX_PAIR_BEND, read = { it.pairBend },
            write = { r, v -> r.setPairBend(v) }, titleRes = { R.string.pair_bend_title },
            summaryRes = { R.string.geometry_value_summary }, enabled = { it.glyph && it.slotted }, editorOwner = TrioSettingsPart.Mobile),
        SliderSpec(scope = SliderScope.PairedSignal, group = GeometryGroup.Type, part = mobile,
            min = Prefs.MIN_PAIR_X, max = Prefs.MAX_PAIR_X, read = { it.pairX },
            write = { r, v -> r.setPairX(v) }, titleRes = { R.string.pair_x_title },
            summaryRes = { R.string.geometry_value_summary }, enabled = { it.glyph && it.slotted }, editorOwner = TrioSettingsPart.Mobile),
        SliderSpec(scope = SliderScope.PairedSignal, group = GeometryGroup.Type, part = mobile,
            min = Prefs.MIN_PAIR_Y, max = Prefs.MAX_PAIR_Y, read = { it.pairY },
            write = { r, v -> r.setPairY(v) }, titleRes = { R.string.pair_y_title },
            summaryRes = { R.string.geometry_value_summary }, enabled = { it.glyph && it.slotted }, editorOwner = TrioSettingsPart.Mobile),
        SliderSpec(scope = SliderScope.SplitLeft, group = GeometryGroup.Stroke, part = null,
            min = Prefs.MIN_SPLIT_LEFT_DISTANCE, max = Prefs.MAX_SPLIT_LEFT_DISTANCE, read = { it.splitLeftDistance },
            write = { r, v -> r.setSplitLeftDistance(v) }, titleRes = { R.string.split_left_distance_title },
            summaryRes = { R.string.geometry_value_summary }, enabled = { it.glyph && it.ring && it.splitMode == 1 }, editorOwner = TrioSettingsPart.Structure),
        SliderSpec(scope = SliderScope.SplitLeft, group = GeometryGroup.Stroke, part = null,
            min = Prefs.MIN_SPLIT_LEFT_BEND, max = Prefs.MAX_SPLIT_LEFT_BEND, read = { it.splitLeftBend },
            write = { r, v -> r.setSplitLeftBend(v) }, titleRes = { R.string.split_left_bend_title },
            summaryRes = { R.string.geometry_value_summary }, enabled = { it.glyph && it.ring && it.splitMode == 1 }, editorOwner = TrioSettingsPart.Structure),
        SliderSpec(scope = SliderScope.SplitLeft, group = GeometryGroup.Stroke, part = null,
            min = Prefs.MIN_SPLIT_LEFT_HEIGHT, max = Prefs.MAX_SPLIT_LEFT_HEIGHT, read = { it.splitLeftHeight },
            write = { r, v -> r.setSplitLeftHeight(v) }, titleRes = { R.string.split_left_height_title },
            summaryRes = { R.string.geometry_value_summary }, enabled = { it.glyph && it.ring && it.splitMode == 1 }, editorOwner = TrioSettingsPart.Structure),
        SliderSpec(scope = SliderScope.SplitLeft, group = GeometryGroup.Stroke, part = null,
            min = Prefs.MIN_SPLIT_LEFT_TOP, max = Prefs.MAX_SPLIT_LEFT_TOP, read = { it.splitLeftTop },
            write = { r, v -> r.setSplitLeftTop(v) }, titleRes = { R.string.split_left_top_title },
            summaryRes = { R.string.geometry_value_summary }, enabled = { it.glyph && it.ring && it.splitMode == 1 }, editorOwner = TrioSettingsPart.Structure),
        SliderSpec(scope = SliderScope.SplitLeft, group = GeometryGroup.Stroke, part = null,
            min = Prefs.MIN_SPLIT_LEFT_BOTTOM, max = Prefs.MAX_SPLIT_LEFT_BOTTOM, read = { it.splitLeftBottom },
            write = { r, v -> r.setSplitLeftBottom(v) }, titleRes = { R.string.split_left_bottom_title },
            summaryRes = { R.string.geometry_value_summary }, enabled = { it.glyph && it.ring && it.splitMode == 1 }, editorOwner = TrioSettingsPart.Structure),
        SliderSpec(scope = SliderScope.SplitLeft, group = GeometryGroup.Stroke, part = null,
            min = Prefs.MIN_SPLIT_LEFT_Y, max = Prefs.MAX_SPLIT_LEFT_Y, read = { it.splitLeftY },
            write = { r, v -> r.setSplitLeftY(v) }, titleRes = { R.string.split_left_y_title },
            summaryRes = { R.string.geometry_value_summary }, enabled = { it.glyph && it.ring && it.splitMode == 1 }, editorOwner = TrioSettingsPart.Structure),
        SliderSpec(scope = SliderScope.SplitRight, group = GeometryGroup.Stroke, part = null,
            min = Prefs.MIN_SPLIT_RIGHT_DISTANCE, max = Prefs.MAX_SPLIT_RIGHT_DISTANCE, read = { it.splitRightDistance },
            write = { r, v -> r.setSplitRightDistance(v) }, titleRes = { R.string.split_right_distance_title },
            summaryRes = { R.string.geometry_value_summary }, enabled = { it.glyph && it.ring && it.splitMode == 1 }, editorOwner = TrioSettingsPart.Structure),
        SliderSpec(scope = SliderScope.SplitRight, group = GeometryGroup.Stroke, part = null,
            min = Prefs.MIN_SPLIT_RIGHT_BEND, max = Prefs.MAX_SPLIT_RIGHT_BEND, read = { it.splitRightBend },
            write = { r, v -> r.setSplitRightBend(v) }, titleRes = { R.string.split_right_bend_title },
            summaryRes = { R.string.geometry_value_summary }, enabled = { it.glyph && it.ring && it.splitMode == 1 }, editorOwner = TrioSettingsPart.Structure),
        SliderSpec(scope = SliderScope.SplitRight, group = GeometryGroup.Stroke, part = null,
            min = Prefs.MIN_SPLIT_RIGHT_HEIGHT, max = Prefs.MAX_SPLIT_RIGHT_HEIGHT, read = { it.splitRightHeight },
            write = { r, v -> r.setSplitRightHeight(v) }, titleRes = { R.string.split_right_height_title },
            summaryRes = { R.string.geometry_value_summary }, enabled = { it.glyph && it.ring && it.splitMode == 1 }, editorOwner = TrioSettingsPart.Structure),
        SliderSpec(scope = SliderScope.SplitRight, group = GeometryGroup.Stroke, part = null,
            min = Prefs.MIN_SPLIT_RIGHT_TOP, max = Prefs.MAX_SPLIT_RIGHT_TOP, read = { it.splitRightTop },
            write = { r, v -> r.setSplitRightTop(v) }, titleRes = { R.string.split_right_top_title },
            summaryRes = { R.string.geometry_value_summary }, enabled = { it.glyph && it.ring && it.splitMode == 1 }, editorOwner = TrioSettingsPart.Structure),
        SliderSpec(scope = SliderScope.SplitRight, group = GeometryGroup.Stroke, part = null,
            min = Prefs.MIN_SPLIT_RIGHT_BOTTOM, max = Prefs.MAX_SPLIT_RIGHT_BOTTOM, read = { it.splitRightBottom },
            write = { r, v -> r.setSplitRightBottom(v) }, titleRes = { R.string.split_right_bottom_title },
            summaryRes = { R.string.geometry_value_summary }, enabled = { it.glyph && it.ring && it.splitMode == 1 }, editorOwner = TrioSettingsPart.Structure),
        SliderSpec(scope = SliderScope.SplitRight, group = GeometryGroup.Stroke, part = null,
            min = Prefs.MIN_SPLIT_RIGHT_Y, max = Prefs.MAX_SPLIT_RIGHT_Y, read = { it.splitRightY },
            write = { r, v -> r.setSplitRightY(v) }, titleRes = { R.string.split_right_y_title },
            summaryRes = { R.string.geometry_value_summary }, enabled = { it.glyph && it.ring && it.splitMode == 1 }, editorOwner = TrioSettingsPart.Structure),
        SliderSpec(
            group = GeometryGroup.Text,
            part = TrioZones.Part.CLOCK,
            min = Prefs.MIN_CLOCK_SIZE,
            max = Prefs.MAX_CLOCK_SIZE,
            maxFor = { if (it.capsule) Prefs.MAX_CAPSULE_CLOCK_SIZE else Prefs.MAX_CLOCK_SIZE },
            read = { it.clockSize },
            write = { r, v -> r.setClockSize(v) },
            titleRes = { R.string.clock_size_title },
            summaryRes = { R.string.clock_size_summary },
            enabled = { it.glyph },
            hints = { listOf(it.glyph to R.string.master_title) },
        ),
        SliderSpec(
            group = GeometryGroup.Text,
            part = TrioZones.Part.CLOCK,
            min = Prefs.MIN_CLOCK_WEIGHT,
            max = Prefs.MAX_CLOCK_WEIGHT,
            step = WEIGHT_STEP,
            read = { it.clockWeight },
            write = { r, v -> r.setClockWeight(v) },
            titleRes = { R.string.clock_weight_title },
            summaryRes = { R.string.clock_weight_summary },
            enabled = { it.glyph },
            hints = { listOf(it.glyph to R.string.master_title) },
        ),
        SliderSpec(scope = SliderScope.CapsuleStructure, editorOwner = TrioSettingsPart.Structure,
            group = GeometryGroup.Scale,
            part = null,
            min = Prefs.MIN_CAPSULE_NUDGE_X,
            max = Prefs.MAX_CAPSULE_NUDGE_X,
            read = { it.capsuleLeftDx },
            write = { r, v -> r.setCapsuleLeftDx(v) },
            titleRes = { R.string.capsule_nudge_left_dx_title },
            summaryRes = { R.string.capsule_nudge_left_dx_summary },
            enabled = { it.glyph && it.capsule },
        ),
        SliderSpec(scope = SliderScope.CapsuleStructure, editorOwner = TrioSettingsPart.Structure,
            group = GeometryGroup.Scale,
            part = null,
            min = Prefs.MIN_CAPSULE_NUDGE,
            max = Prefs.MAX_CAPSULE_NUDGE,
            read = { it.capsuleLeftDy },
            write = { r, v -> r.setCapsuleLeftDy(v) },
            titleRes = { R.string.capsule_nudge_left_dy_title },
            summaryRes = { R.string.capsule_nudge_left_dy_summary },
            enabled = { it.glyph && it.capsule },
        ),
        SliderSpec(scope = SliderScope.CapsuleStructure, editorOwner = TrioSettingsPart.Structure,
            group = GeometryGroup.Scale,
            part = null,
            // Mirrored span: the right cell leans right, so its travel is to the LEFT.
            min = Prefs.MIN_CAPSULE_NUDGE_X_RIGHT,
            max = Prefs.MAX_CAPSULE_NUDGE_X_RIGHT,
            read = { it.capsuleRightDx },
            write = { r, v -> r.setCapsuleRightDx(v) },
            titleRes = { R.string.capsule_nudge_right_dx_title },
            summaryRes = { R.string.capsule_nudge_right_dx_summary },
            enabled = { it.glyph && it.capsule },
        ),
        SliderSpec(scope = SliderScope.CapsuleStructure, editorOwner = TrioSettingsPart.Structure,
            group = GeometryGroup.Scale,
            part = null,
            min = Prefs.MIN_CAPSULE_NUDGE,
            max = Prefs.MAX_CAPSULE_NUDGE,
            read = { it.capsuleRightDy },
            write = { r, v -> r.setCapsuleRightDy(v) },
            titleRes = { R.string.capsule_nudge_right_dy_title },
            summaryRes = { R.string.capsule_nudge_right_dy_summary },
            enabled = { it.glyph && it.capsule },
        ),
        // How long the capsule is. The straight runs between its two caps are the only part of
        // the shape that can change without changing its form: the caps keep their radius, the
        // height does not move, and every proportion the design states against the height is
        // untouched. This is what "make the capsule wider" means physically.
        SliderSpec(scope = SliderScope.CapsuleStructure, editorOwner = TrioSettingsPart.Structure,
            group = GeometryGroup.Scale,
            part = null,
            min = Prefs.MIN_CAPSULE_LENGTH,
            max = Prefs.MAX_CAPSULE_LENGTH,
            read = { it.capsuleLength },
            write = { r, v -> r.setCapsuleLength(v) },
            titleRes = { R.string.capsule_length_title },
            summaryRes = { R.string.capsule_length_summary },
            enabled = { it.glyph && it.capsule },
        ),
        SliderSpec(
            group = GeometryGroup.Scale,
            part = null,
            min = 2 * Prefs.MIN_GLYPH_SCALE,
            max = 2 * Prefs.MAX_GLYPH_SCALE,
            read = { Math.round(it.glyphScale * 2) },
            write = { r, v -> r.setGlyphHalfPct(v) },
            titleRes = { R.string.glyph_scale_title },
            summaryRes = { R.string.glyph_scale_summary },
            enabled = { it.glyph }, suffix = "%", halfUnits = true, scope = SliderScope.GroupPlacement,
        ),
        SliderSpec(
            group = GeometryGroup.Scale, part = null,
            min = -Prefs.MAX_GLYPH_OFFSET, max = Prefs.MAX_GLYPH_OFFSET,
            read = { it.glyphDx }, write = { r, v -> r.setGlyphDx(v) },
            titleRes = { R.string.glyph_dx_title }, summaryRes = { R.string.glyph_dx_summary },
            enabled = { it.glyph }, suffix = " dp", halfUnits = true, scope = SliderScope.GroupPlacement,
        ),
        SliderSpec(
            group = GeometryGroup.Scale, part = null,
            min = -Prefs.MAX_GLYPH_OFFSET, max = Prefs.MAX_GLYPH_OFFSET,
            read = { it.glyphDy }, write = { r, v -> r.setGlyphDy(v) },
            titleRes = { R.string.glyph_dy_title }, summaryRes = { R.string.glyph_dy_summary },
            enabled = { it.glyph }, suffix = " dp", halfUnits = true, scope = SliderScope.GroupPlacement,
        ),
        SliderSpec(
            group = GeometryGroup.Scale,
            part = null,
            min = Prefs.MIN_PERF_SCALE,
            max = Prefs.MAX_PERF_SCALE,
            read = { it.perfScale },
            editorOwner = TrioSettingsPart.Readouts,
            write = { r, v -> r.setPerfScale(v) },
            titleRes = { R.string.perf_scale_title },
            summaryRes = { R.string.perf_scale_summary },
            // Gated on the two readout switches rather than on their own values:
            // a reading that is not drawn has no size to set. Gating on
            // perfAnywhere() is safe because that is the OR of two other rows,
            // never this one's own.
            enabled = { it.glyph && it.perfAnywhere() },
            hints = { a ->
                listOf(a.glyph to R.string.master_title, a.perfAnywhere() to R.string.perf_pair_title)
            },
            suffix = "%",
        ),
        SliderSpec(
            group = GeometryGroup.Scale,
            part = null,
            editorOwner = TrioSettingsPart.Readouts,
            min = 0,
            max = Prefs.MAX_PERF_MARGIN,
            read = { it.perfMargin },
            write = { r, v -> r.setPerfMargin(v) },
            titleRes = { R.string.perf_margin_title },
            summaryRes = { R.string.perf_margin_summary },
            enabled = { it.glyph && it.perfAnywhere() },
            suffix = "dp",
        ),
        SliderSpec(
            group = GeometryGroup.Scale,
            part = null,
            min = Prefs.MIN_PERF_WEIGHT,
            max = Prefs.MAX_PERF_WEIGHT,
            step = WEIGHT_STEP,
            read = { it.perfWeight },
            editorOwner = TrioSettingsPart.Readouts,
            write = { r, v -> r.setPerfWeight(v) },
            titleRes = { R.string.perf_weight_title },
            summaryRes = { R.string.perf_weight_summary },
            enabled = { it.glyph && it.perfAnywhere() },
            hints = { a ->
                listOf(a.glyph to R.string.master_title, a.perfAnywhere() to R.string.perf_pair_title)
            },
        ),
        SliderSpec(
            group = GeometryGroup.Stroke,
            part = null,
            min = Prefs.MIN_RING_STROKE,
            max = Prefs.MAX_RING_STROKE,
            read = { it.ringStroke },
            editorOwner = TrioSettingsPart.Battery,
            write = { r, v -> r.setRingStroke(v) },
            // One stroke setting, two names: the rectangle spends it on the bar's
            // thickness, the ring on the outline's width.
            titleRes = { if (it.rect) R.string.stroke_title_rect else R.string.stroke_title },
            summaryRes = { if (it.rect) R.string.stroke_summary_rect else R.string.stroke_summary },
            enabled = { it.glyph },
        ),
        SliderSpec(
            group = GeometryGroup.Stroke,
            part = wifi,
            min = Prefs.MIN_ARC_STROKE,
            max = Prefs.MAX_ARC_STROKE,
            read = { it.arcStroke },
            write = { r, v -> r.setArcStroke(v) },
            titleRes = { R.string.arc_stroke_title },
            // In the rectangle the arc group hangs off the top slot by its own
            // stroke, so this slider moves the arcs as well as thickening them.
            summaryRes = {
                if (it.rect) R.string.arc_stroke_summary_rect else R.string.arc_stroke_summary
            },
            enabled = { it.glyph },
        ),
        SliderSpec(
            group = GeometryGroup.Stroke,
            part = wifi,
            min = Prefs.MIN_WIFI_SCALE,
            max = Prefs.MAX_WIFI_SCALE,
            read = { it.wifiScale },
            write = { r, v -> r.setWifiScale(v) },
            titleRes = { R.string.wifi_scale_title },
            summaryRes = { R.string.wifi_scale_summary },
            // Multiplies inside the room the arrangement fits the arcs to, so a large value
            // crowded against a thick stroke stops growing instead of crossing the notch.
            enabled = { it.glyph },
            suffix = "%",
        ),
        SliderSpec(
            group = GeometryGroup.Text,
            part = wifi,
            min = Prefs.MIN_WIFI_STANDARD_SCALE,
            max = Prefs.MAX_WIFI_STANDARD_SCALE,
            read = { it.wifiStandardScale },
            write = { r, v -> r.setWifiStandardScale(v) },
            titleRes = { R.string.wifi_standard_scale_title },
            summaryRes = { R.string.wifi_standard_scale_summary },
            enabled = { it.glyph },
            suffix = "%",
        ),
        SliderSpec(
            group = GeometryGroup.Text,
            part = wifi,
            min = Prefs.MIN_WIFI_STANDARD_WEIGHT,
            max = Prefs.MAX_WIFI_STANDARD_WEIGHT,
            read = { it.wifiStandardWeight },
            write = { r, v -> r.setWifiStandardWeight(v) },
            titleRes = { R.string.wifi_standard_weight_title },
            summaryRes = { R.string.wifi_standard_weight_summary },
            enabled = { it.glyph },
            step = 100,
        ),
        SliderSpec(
            group = GeometryGroup.Text,
            part = wifi,
            min = Prefs.MIN_WIFI_STANDARD_OFFSET,
            max = Prefs.MAX_WIFI_STANDARD_OFFSET,
            read = { it.wifiStandardDx },
            write = { r, v -> r.setWifiStandardDx(v) },
            titleRes = { R.string.wifi_standard_dx_title },
            summaryRes = { R.string.wifi_standard_dx_summary },
            enabled = { it.glyph },
        ),
        SliderSpec(
            group = GeometryGroup.Text,
            part = wifi,
            min = Prefs.MIN_WIFI_STANDARD_OFFSET,
            max = Prefs.MAX_WIFI_STANDARD_OFFSET,
            read = { it.wifiStandardDy },
            write = { r, v -> r.setWifiStandardDy(v) },
            titleRes = { R.string.wifi_standard_dy_title },
            summaryRes = { R.string.wifi_standard_dy_summary },
            enabled = { it.glyph },
        ),
        SliderSpec(
            group = GeometryGroup.Text,
            part = value,
            min = Prefs.MIN_VALUE_SIZE,
            max = Prefs.MAX_VALUE_SIZE,
            maxFor = { TrioRenderer.maxValueSize(it) },
            read = { it.valueSize },
            write = { r, v -> r.setValueSize(v) },
            titleRes = { if (it.ring) R.string.value_centre_size_title else R.string.value_size_title },
            summaryRes = { R.string.value_size_summary },
            enabled = { it.glyph },
        ),
        SliderSpec(
            group = GeometryGroup.Text,
            part = value,
            min = Prefs.MIN_VALUE_SIZE,
            max = Prefs.MAX_RING_VALUE_SIZE,
            maxFor = { TrioRenderer.maxValueEndSize(it) },
            read = { it.valueEndSize },
            write = { r, v -> r.setValueEndSize(v) },
            titleRes = { R.string.value_end_size_title },
            summaryRes = { R.string.value_size_summary },
            enabled = { it.glyph },
        ),
        SliderSpec(
            group = GeometryGroup.Text,
            part = value,
            min = Prefs.MIN_VALUE_WEIGHT,
            max = Prefs.MAX_VALUE_WEIGHT,
            step = WEIGHT_STEP,
            read = { it.valueWeight },
            write = { r, v -> r.setValueWeight(v) },
            titleRes = { R.string.value_weight_title },
            summaryRes = { R.string.value_weight_summary },
            enabled = { it.glyph && it.value },
            hints = { a -> listOf(a.glyph to R.string.master_title, a.value to R.string.show_value_title) },
        ),
        SliderSpec(
            group = GeometryGroup.Text,
            part = TrioZones.Part.MEMORY,
            min = Prefs.MIN_VALUE_SIZE,
            max = Prefs.MAX_VALUE_SIZE,
            maxFor = { TrioRenderer.maxMemorySize(it) },
            read = { it.memorySize },
            write = { r, v -> r.setMemorySize(v) },
            titleRes = { R.string.memory_size_title },
            summaryRes = { if (it.capsule && it.capsuleColumns == 3) R.string.memory_size_columns_summary
                else R.string.value_size_summary },
            enabled = { it.glyph },
        ),
        SliderSpec(
            group = GeometryGroup.Text,
            part = TrioZones.Part.MEMORY,
            min = Prefs.MIN_VALUE_WEIGHT,
            max = Prefs.MAX_VALUE_WEIGHT,
            step = WEIGHT_STEP,
            read = { it.memoryWeight },
            write = { r, v -> r.setMemoryWeight(v) },
            titleRes = { R.string.memory_weight_title },
            summaryRes = { R.string.value_weight_summary },
            enabled = { it.glyph },
        ),
        SliderSpec(
            group = GeometryGroup.Type,
            part = bolt,
            min = Prefs.MIN_BOLT_GAP,
            max = Prefs.MAX_BOLT_GAP,
            read = { it.boltGap },
            write = { r, v -> r.setBoltGap(v) },
            titleRes = { R.string.bolt_gap },
            summaryRes = { R.string.bolt_gap_summary },
            enabled = { it.glyph && (it.integratedBolt() || it.inlineBolt) },
        ),
        SliderSpec(
            group = GeometryGroup.Type,
            part = bolt,
            min = Prefs.MIN_BOLT_SCALE,
            max = Prefs.MAX_BOLT_SCALE,
            read = { it.boltScale },
            write = { r, v -> r.setBoltScale(v) },
            titleRes = { R.string.bolt_scale_title },
            summaryRes = { R.string.bolt_scale_summary },
            // Gated on the bolt being PLACED, not on drawsBolt(): that predicate folds in
            // whether charging is happening right now, so gating on it would grey the row out
            // every time the charger was unplugged - which is exactly when nobody is looking
            // at it. There is no switch of its own any more, so the hint names the layout.
            enabled = { it.glyph && it.hasBolt() },
            hints = { a ->
                listOf(a.glyph to R.string.master_title, a.hasBolt() to R.string.bolt_scale_placed_hint)
            },
            suffix = "%",
        ),
        /**
         * The ring's level-dot size - one row for both the top and the bottom row.
         *
         * <p>Owned by [TrioZones.Part.MOBILE] because that is the card the dot ink belongs
         * to, and the two per-card rows share it: the ink is one kind of thing (a row of
         * four beads) and the geometry that sizes it is one set of constants, so a second
         * slider for the cards would be two names for one bead.
         *
         * <p>Gated on the arrangement rather than on a switch. The row sizes ink that only
         * the ring has an opening for; the capsule's rows fit their own outline and the
         * rectangle's columns are square, so on those two the setting would do nothing and
         * a live slider that does nothing is worse than a greyed one that says why. It is
         * not gated on the mobile switches either - a user who has just turned the dots off
         * still needs to set the size before turning them back on, which is the same rule
         * every other size row follows.
         */
        SliderSpec(scope = SliderScope.PairedSignal,
            group = GeometryGroup.Type,
            part = mobile,
            min = Prefs.MIN_SIM_STACK_GAP,
            max = Prefs.MAX_SIM_STACK_GAP,
            read = { it.simStackGap },
            write = { r, v -> r.setSimStackGap(v) },
            titleRes = { R.string.sim_stack_gap_title },
            summaryRes = { R.string.sim_stack_gap_summary },
            enabled = { it.glyph && it.slotted },
            hints = { a -> listOf(a.glyph to R.string.master_title) },
            suffix = "%",
        ),
        SliderSpec(
            group = GeometryGroup.Type,
            part = mobile,
            min = Prefs.MIN_DOT_SCALE,
            max = Prefs.MAX_DOT_SCALE,
            read = { it.dotScale },
            write = { r, v -> r.setDotScale(v) },
            titleRes = { R.string.dot_scale_title },
            summaryRes = { R.string.dot_scale_summary },
            enabled = { it.glyph && it.slotted },
            hints = { a ->
                listOf(a.glyph to R.string.master_title)
            },
            suffix = "%",
        ),
        SliderSpec(
            group = GeometryGroup.Type,
            part = mobile,
            min = Prefs.MIN_SIGNAL_ICON_SCALE,
            max = Prefs.MAX_SIGNAL_ICON_SCALE,
            read = { it.signalIconScale },
            write = { r, v -> r.setSignalIconScale(v) },
            titleRes = { R.string.signal_icon_scale_title },
            summaryRes = { if (it.capsule) R.string.capsule_signal_scale_summary
                else R.string.signal_icon_scale_summary },
            enabled = { it.glyph && it.slotted },
            hints = { a ->
                listOf(a.glyph to R.string.master_title)
            },
            suffix = "%",
        ),
        SliderSpec(
            group = GeometryGroup.Type,
            part = type,
            min = Prefs.MIN_TYPE_SIZE,
            max = Prefs.MAX_TYPE_SIZE,
            maxFor = { if (it.capsule) Prefs.MAX_CAPSULE_TYPE_SIZE else Prefs.MAX_TYPE_SIZE },
            read = { it.typeSize },
            write = { r, v -> r.setTypeSize(v) },
            titleRes = { R.string.type_size_title },
            summaryRes = { R.string.type_size_summary },
            enabled = { it.glyph && it.typeInRing },
            hints = { a ->
                listOf(
                    a.glyph to R.string.master_title,
                    a.typeInRing to R.string.show_mobile_type_title,
                )
            },
        ),
        SliderSpec(
            group = GeometryGroup.Type,
            part = type,
            min = Prefs.MIN_OUT_TYPE_SIZE_DP,
            max = Prefs.MAX_OUT_TYPE_SIZE_DP,
            read = { it.outTypeSize },
            write = { r, v -> r.setOutTypeSize(v) },
            titleRes = { R.string.out_type_size_title },
            summaryRes = { R.string.out_type_size_summary },
            enabled = { it.glyph && it.typeOutOfRing },
            hints = { a ->
                listOf(
                    a.glyph to R.string.master_title,
                    a.typeOutOfRing to R.string.show_mobile_type_title,
                )
            },
            suffix = "dp",
        ),
        SliderSpec(
            group = GeometryGroup.Type,
            part = type,
            min = Prefs.MIN_TYPE_SUFFIX_SCALE,
            max = Prefs.MAX_TYPE_SUFFIX_SCALE,
            read = { it.typeSuffixScale },
            write = { r, v -> r.setTypeSuffixScale(v) },
            titleRes = { R.string.type_suffix_scale_title },
            summaryRes = { R.string.type_suffix_scale_summary },
            // A property of the label itself rather than of either position, so
            // "a network type is drawn somewhere" is the right gate.
            enabled = { it.glyph && it.typeAnywhere() },
            hints = { a ->
                listOf(
                    a.glyph to R.string.master_title,
                    a.typeAnywhere() to R.string.show_mobile_type_title,
                )
            },
        ),
        SliderSpec(
            group = GeometryGroup.Type,
            part = type,
            min = Prefs.MIN_OUT_TYPE_MARGIN,
            max = Prefs.MAX_OUT_TYPE_MARGIN,
            read = { it.outTypeMarginLeft },
            write = { r, v -> r.setOutTypeMarginLeft(v) },
            titleRes = { R.string.out_type_margin_left_title },
            summaryRes = { R.string.out_type_margin_left_summary },
            enabled = { it.glyph && it.typeOutOfRing },
            hints = { a ->
                listOf(
                    a.glyph to R.string.master_title,
                    a.typeOutOfRing to R.string.show_mobile_type_title,
                )
            },
            suffix = "dp",
        ),
        SliderSpec(
            group = GeometryGroup.Type,
            part = type,
            min = Prefs.MIN_OUT_TYPE_MARGIN,
            max = Prefs.MAX_OUT_TYPE_MARGIN,
            read = { it.outTypeMarginRight },
            write = { r, v -> r.setOutTypeMarginRight(v) },
            titleRes = { R.string.out_type_margin_right_title },
            summaryRes = { R.string.out_type_margin_right_summary },
            enabled = { it.glyph && it.typeOutOfRing },
            hints = { a ->
                listOf(
                    a.glyph to R.string.master_title,
                    a.typeOutOfRing to R.string.show_mobile_type_title,
                )
            },
            suffix = "dp",
        ),
        SliderSpec(
            group = GeometryGroup.Type,
            part = type,
            min = Prefs.MIN_TYPE_WEIGHT,
            max = Prefs.MAX_TYPE_WEIGHT,
            step = WEIGHT_STEP,
            read = { it.typeWeight },
            write = { r, v -> r.setTypeWeight(v) },
            titleRes = { R.string.type_weight_title },
            summaryRes = { R.string.type_weight_summary },
            enabled = { it.glyph && it.typeAnywhere() },
            hints = { a ->
                listOf(
                    a.glyph to R.string.master_title,
                    a.typeAnywhere() to R.string.show_mobile_type_title,
                )
            },
        ),
        SliderSpec(
            group = GeometryGroup.OutSignal,
            part = mobile,
            min = Prefs.MIN_OUT_SIGNAL_SIZE,
            max = Prefs.MAX_OUT_SIGNAL_SIZE,
            read = { it.outSignalSize },
            write = { r, v -> r.setOutSignalSize(v) },
            titleRes = { R.string.out_signal_size_title },
            summaryRes = { R.string.out_signal_size_summary },
            enabled = { it.glyph && it.stackedOut() },
            hints = { a ->
                listOf(
                    a.glyph to R.string.master_title,
                    a.stackedOut() to R.string.ring_position_mobile,
                )
            },
            suffix = "dp",
        ),
        SliderSpec(
            group = GeometryGroup.OutSignal,
            part = mobile,
            min = Prefs.MIN_OUT_SIGNAL_MARGIN,
            max = Prefs.MAX_OUT_SIGNAL_MARGIN,
            read = { it.outSignalMargin },
            write = { r, v -> r.setOutSignalMargin(v) },
            titleRes = { R.string.out_signal_margin_title },
            summaryRes = { R.string.out_signal_margin_summary },
            enabled = { it.glyph && it.stackedOut() },
            hints = { a ->
                listOf(
                    a.glyph to R.string.master_title,
                    a.stackedOut() to R.string.ring_position_mobile,
                )
            },
            suffix = "dp",
        ),
        SliderSpec(
            group = GeometryGroup.Track,
            part = mobile,
            min = Prefs.MIN_SIGNAL_TRACK_ALPHA,
            max = Prefs.MAX_SIGNAL_TRACK_ALPHA,
            read = { it.signalTrackAlpha },
            write = { r, v -> r.setSignalTrackAlpha(v) },
            titleRes = { R.string.signal_track_alpha_title },
            summaryRes = { R.string.signal_track_alpha_summary },
            enabled = { it.glyph && it.foldsMobile() },
            hints = { a -> listOf(
                a.glyph to R.string.master_title,
                a.foldsMobile() to R.string.show_mobile_title,
            ) },
        ),
        SliderSpec(
            group = GeometryGroup.Track,
            part = null,
            min = Prefs.MIN_TRACK_ALPHA,
            max = Prefs.MAX_TRACK_ALPHA,
            read = { it.trackAlpha },
            editorOwner = TrioSettingsPart.Battery,
            write = { r, v -> r.setTrackAlpha(v) },
            titleRes = { R.string.track_alpha_title },
            summaryRes = { R.string.track_alpha_summary },
            enabled = { it.glyph },
        ),
    )
}

/** The rows that size one component, for the drawing page's long-press dialog. */
internal fun slidersForPart(part: TrioZones.Part): List<SliderSpec> =
    geometrySliders().filter { it.part == part }

/**
 * The capsule container's own parameters: its length and the two interior cells' offsets.
 *
 * <p>Here rather than in a sheet because these size the CONTAINER, not a component. They
 * used to sit under "Appearance" in the component list, two taps away from the layout that
 * arranges the capsule, which made changing the shape a trip between two sections.
 *
 * <p>The page that draws the layout calls this under its own list, and only while the
 * capsule is the arrangement in force: for a ring these keys mean nothing.
 */
@Composable
internal fun CapsuleContainerRows(
    settings: TrioSettings,
    update: ((SettingsRepository) -> Unit) -> Unit,
    modifier: Modifier = Modifier,
) {
    val specs = capsuleContainerSliders()
    if (specs.isEmpty()) {
        return
    }
    val a = remember(settings) { TrioAppearance.of(settings) }
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ContentControlRow(ContentControl.CapsuleColumns, settings, update)
        if (a.capsuleColumns == 2) ContentControlRow(ContentControl.CapsuleCentered, settings, update)
        var expanded by rememberSaveable(a.style) { mutableStateOf(false) }
        ArrowPreference(title = stringResource(R.string.advanced_capsule),
            summary = stringResource(if (expanded) R.string.advanced_hide else R.string.advanced_show),
            onClick = { expanded = !expanded })
        if (expanded) Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp)) {
        specs.forEach { spec ->
            val hint = gateHintFor(spec, a)
            if (hint == null) {
                SliderRow(spec, settings, update)
            } else {
                TooltipBox(text = hint, enabled = true) {
                    SliderRow(spec, settings, update)
                }
            }
        }
    }
    }
}

internal fun capsuleContainerSliders(): List<SliderSpec> =
    geometrySliders().filter { it.scope == SliderScope.CapsuleStructure }

internal fun visibleParameter(spec: SliderSpec,a: TrioAppearance): Boolean {
    if (spec.part == TrioZones.Part.BOLT && a.boltMode != Prefs.BOLT_FOLLOW && !a.integratedBolt()) return false
    if (spec.part == TrioZones.Part.BOLT) return when (spec.titleRes(a)) {
        R.string.bolt_dx_title, R.string.bolt_dy_title -> !a.integratedBolt()
        R.string.bolt_gap -> a.integratedBolt() || a.inlineBolt
        else -> true
    }
    if (spec.part == TrioZones.Part.VALUE) return when (spec.titleRes(a)) {
        R.string.value_end_size_title -> a.ring
        R.string.value_centre_size_title -> !a.duoMode
        else -> true
    }
    if (spec.part == TrioZones.Part.TYPE && a.combinedSignal()) return when (spec.titleRes(a)) {
        R.string.type_dx_title, R.string.type_dy_title, R.string.type_size_title,
        R.string.out_type_margin_left_title, R.string.out_type_margin_right_title -> false
        else -> true
    }
    if(spec.part!=TrioZones.Part.MOBILE)return true
    val id=spec.titleRes(a)
    val paired=a.slotted&&!a.signalOutOfRing&&a.hasRingPart(Prefs.PART_SIM_PAIR)
    return when(id) {
        R.string.mobile_dx_title,R.string.mobile_dy_title -> !paired && (a.signalOutOfRing || a.rect || a.hasRingPart(Prefs.PART_MOBILE))
        R.string.sim1_dx_title,R.string.sim1_dy_title -> !paired && !a.signalOutOfRing && (a.rect && a.dualSim || a.drawsSim1())
        R.string.sim2_dx_title,R.string.sim2_dy_title -> !paired && !a.signalOutOfRing && (a.rect && a.dualSim || a.drawsSim2())
        R.string.signal_icon_scale_title,R.string.dot_scale_title -> !a.signalOutOfRing
        R.string.sim_stack_gap_title -> paired
        R.string.pair_bend_title -> paired&&a.pairShape!=1
        else -> true
    }
}

internal fun parameterOrder(spec: SliderSpec,a: TrioAppearance): Int {
    val titles=listOf(
        R.string.wifi_scale_title,R.string.arc_stroke_title,R.string.wifi_dx_title,R.string.wifi_dy_title,
        R.string.wifi_standard_scale_title,R.string.wifi_standard_weight_title,R.string.wifi_standard_dx_title,R.string.wifi_standard_dy_title,
        R.string.type_size_title,R.string.out_type_size_title,R.string.type_weight_title,R.string.type_suffix_scale_title,
        R.string.type_dx_title,R.string.type_dy_title,R.string.out_type_margin_left_title,R.string.out_type_margin_right_title,
        R.string.signal_icon_scale_title,R.string.out_signal_size_title,R.string.dot_scale_title,R.string.signal_track_alpha_title,
        R.string.mobile_dx_title,R.string.mobile_dy_title,R.string.out_signal_margin_title,
        R.string.sim1_dx_title,R.string.sim1_dy_title,R.string.sim2_dx_title,R.string.sim2_dy_title,
        R.string.pair_x_title,R.string.pair_y_title,R.string.sim_stack_gap_title,R.string.pair_pitch_title,R.string.pair_bend_title)
    val index=titles.indexOf(spec.titleRes(a))
    return if(index<0)1000 else index
}

internal fun parameterHeading(spec: SliderSpec,a: TrioAppearance): Int? {
    val id=spec.titleRes(a)
    return when {
        spec.part==TrioZones.Part.TYPE -> R.string.parameters_network_type
        spec.part==TrioZones.Part.WIFI -> if(id in listOf(R.string.wifi_standard_scale_title,R.string.wifi_standard_weight_title,R.string.wifi_standard_dx_title,R.string.wifi_standard_dy_title)) R.string.parameters_wifi_standard else R.string.parameters_wifi
        spec.part==TrioZones.Part.MOBILE -> when(id) {
            R.string.mobile_dx_title,R.string.mobile_dy_title,R.string.out_signal_margin_title -> R.string.parameters_mobile
            R.string.sim1_dx_title,R.string.sim1_dy_title -> R.string.parameters_sim1
            R.string.sim2_dx_title,R.string.sim2_dy_title -> R.string.parameters_sim2
            else -> R.string.parameters_pair
        }
        else -> null
    }
}

internal fun slidersForEditor(part: TrioSettingsPart, a: TrioAppearance): List<SliderSpec> {
    val rows = when (part) {
        TrioSettingsPart.Structure, TrioSettingsPart.Appearance, TrioSettingsPart.Battery, TrioSettingsPart.Readouts ->
            geometrySliders().filter { it.part == null && it.editorOwner == part }
        else -> part.part?.let(::slidersForPart).orEmpty()
    }
    return rows.filter { spec ->
        visibleParameter(spec,a) && when (spec.scope) {
            SliderScope.Shared -> true
            SliderScope.GroupPlacement -> false
            SliderScope.CapsuleStructure -> a.capsule // Its dedicated, scrollable sheet owns these.
            SliderScope.SplitLeft -> a.ring && a.splitMode == 1
            SliderScope.SplitRight -> a.ring && a.splitMode == 1 && a.splitLink == 0
            SliderScope.PairedSignal -> a.slotted && !a.signalOutOfRing && a.hasRingPart(Prefs.PART_SIM_PAIR)
        }
    }
}

/**
 * The role colours a component's ink takes, so the dialog can offer them.
 *
 * <p>Only two pieces are coloured by role: the percentage takes the low and
 * critical colours, and the bolt takes the charging one. The arcs and the level
 * dots follow the status bar's foreground, so they have no colour of their own to
 * offer and say so instead of showing a row that would do nothing.
 */
internal fun roleColorsForPart(part: TrioZones.Part): List<RoleColor> = when (part) {
    TrioZones.Part.VALUE -> emptyList()
    TrioZones.Part.BOLT -> listOf(RoleColor.BoltCharging, RoleColor.BoltQuickCharging,
        RoleColor.BoltFlashCharging, RoleColor.BoltSuperCharging)
    else -> emptyList()
}

internal fun roleColorsForEditor(part: TrioSettingsPart): List<RoleColor> = when (part) {
    TrioSettingsPart.Appearance -> emptyList()
    TrioSettingsPart.Battery -> listOf(RoleColor.Low, RoleColor.Charging, RoleColor.QuickCharging,
        RoleColor.FlashCharging, RoleColor.SuperCharging, RoleColor.Critical,
        RoleColor.ChargingPaused)
    else -> part.part?.let(::roleColorsForPart).orEmpty()
}


/**
 * The long-press dialog: the rows that size the tapped component, plus the role
 * colours it takes, both editable in place.
 *
 * <p>It renders [SliderSpec]s from the same table the size page uses, so a change
 * to a row's range, gate or wording lands in both places at once. The rows keep
 * their own gates rather than being hidden: a greyed-out row that names what is
 * holding it shut tells the user why the value they came to change has no effect,
 * where a missing row would leave them wondering whether they had opened the wrong
 * dialog. A component with no size and no colour of its own says so outright.
 *
 * <p>The colour rows reuse the page's own picker rather than a second one, which
 * is why [onEditColor] is a callback: the picker is a dialog of its own and two
 * dialogs stacked is a state the page already models, so the parent keeps owning
 * it.
 */
@Composable
internal fun PartSettingsSheet(
    show: Boolean,
    part: TrioSettingsPart,
    settings: TrioSettings,
    update: ((SettingsRepository) -> Unit) -> Unit,
    onEditColor: (RoleColor) -> Unit,
    onResetColors: () -> Unit,
    onDismiss: () -> Unit,
    onDismissFinished: () -> Unit,
    preview: (@Composable () -> Unit)? = null,
    ringSettings: TrioSettings = settings,
) {
    // Old preview/outside shortcuts resolve to the same canonical network editor.
    if (part == TrioSettingsPart.Type) {
        PartSettingsSheet(show, TrioSettingsPart.Wifi, settings, update, onEditColor,
            onResetColors, onDismiss, onDismissFinished, preview, ringSettings)
        return
    }
    val a = remember(settings) { TrioAppearance.of(settings) }
    val configuration = LocalConfiguration.current
    val compact = configuration.screenHeightDp < 600 || configuration.fontScale > 1.3f
    val maxHeight = (configuration.screenHeightDp * 0.72f).dp
    // The system's gesture bar (or nav bar) overlays the bottom of the window, so the
    // sheet's last row has to stay above it. Only the bottom inset is taken: the sheet
    // is anchored to the bottom edge, and adding the side/top insets there would shift
    // its full-bleed background away from the screen edge.
    val bottomInset = WindowInsets.navigationBars.asPaddingValues()
        .calculateBottomPadding()
    val sheetBackdrop = rememberLayerBackdrop()

    OverlayBottomSheet(
        show = show,
        // Recorded on the sheet itself, not on the content inside it. `layerBackdrop` captures
        // the subtree the modifier is attached to, and `LayerBackdrop.drawBackdrop` measures
        // the offset between the recorded node and the popup with `positionInWindow` on each.
        // Attaching it to an inner Column made that offset a sheet-internal one while the
        // dropdown is positioned in window space, so the sample landed outside the recorded
        // bitmap and came back blank - the blur ran, over nothing. On the sheet's own
        // modifier the recorded box is the whole panel, which is also what a dropdown opened
        // from inside it should be frosting.
        modifier = Modifier.layerBackdrop(sheetBackdrop),
        title = stringResource(R.string.drawing_settings_title,
            stringResource(if (part == TrioSettingsPart.Battery && a.ring) R.string.drawing_part_ring else part.labelRes)),
        onDismissRequest = onDismiss,
        onDismissFinished = onDismissFinished,
    ) {
        CompositionLocalProvider(LocalDropdownBackdrop provides sheetBackdrop) {
            Column(
                modifier = Modifier.fillMaxWidth().heightIn(max = maxHeight)
                    .padding(bottom = bottomInset),
            ) {
                if (!compact) preview?.invoke()
                Column(modifier = Modifier.weight(1f, fill = false)
                    .verticalScroll(rememberScrollState()).padding(horizontal = 4.dp)) {
                    if (compact) preview?.invoke()
                    PartSettingsContent(part, settings, update, onEditColor, onResetColors, ringSettings)
                }
            }
        }
    }
}

@Composable
private fun EditorHeading(titleRes: Int) {
    Text(
        stringResource(titleRes),
        style = MiuixTheme.textStyles.footnote1,
        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        modifier = Modifier.padding(horizontal = 18.dp, vertical = 8.dp),
    )
}

/** The phone sheet and wide editor use exactly the same controls and storage paths. */
@Composable
internal fun PartSettingsContent(
    selected: TrioSettingsPart,
    settings: TrioSettings,
    update: ((SettingsRepository) -> Unit) -> Unit,
    onEditColor: (RoleColor) -> Unit,
    onResetColors: () -> Unit,
    ringSettings: TrioSettings = settings,
) {
    val part = if (selected == TrioSettingsPart.Type) TrioSettingsPart.Wifi else selected
    val a = remember(settings) { TrioAppearance.of(settings) }
    val rows = slidersForEditor(part, a) +
        if (part == TrioSettingsPart.Wifi) slidersForEditor(TrioSettingsPart.Type, a) else emptyList()
    val controls = contentControlsFor(part, settings) +
        if (part == TrioSettingsPart.Wifi) contentControlsFor(TrioSettingsPart.Type, settings) else emptyList()
    val tiers = listOf(RoleColor.Charging, RoleColor.QuickCharging, RoleColor.FlashCharging, RoleColor.SuperCharging)
    val colors = when {
        part != TrioSettingsPart.Bolt -> roleColorsForEditor(part)
        a.boltMode == Prefs.BOLT_COLOR -> tiers
        a.boltMode == Prefs.BOLT_NATIVE || a.boltMode == Prefs.BOLT_HIDDEN -> emptyList()
        else -> roleColorsForEditor(part)
    }
    fun colorEnabled(role: RoleColor) = a.glyph && (a.roleColors ||
        (a.boltMode == Prefs.BOLT_COLOR && role in tiers))
    if (part == TrioSettingsPart.Appearance) {
        ArrowPreference(title = stringResource(R.string.color_reset_all), onClick = onResetColors)
    }
    if (controls.isNotEmpty()) EditorHeading(R.string.edit_display)
    controls.filter { advancedGroup(it) == null && it != ContentControl.PairShape }
        .forEach { control -> ContentControlRow(control, settings, update, ringSettings) }
    if (part != TrioSettingsPart.Wifi && (rows.isNotEmpty() || colors.isNotEmpty()))
        EditorHeading(R.string.edit_appearance)
    if (rows.isEmpty() && colors.isEmpty() && controls.isEmpty() && part != TrioSettingsPart.Appearance) {
        Text(
            text = stringResource(R.string.drawing_settings_none),
            style = MiuixTheme.textStyles.footnote1,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            modifier = Modifier.padding(vertical = 8.dp),
        )
    }

    if (part == TrioSettingsPart.Appearance) {
        SwitchPreference(
            checked = a.roleColors,
            title = stringResource(R.string.color_role_title),
            insideMargin = SettingsItemMargin,
            enabled = a.glyph,
            onCheckedChange = { value -> update { it.setRoleColors(value) } },
        )

    }

    if (part == TrioSettingsPart.Battery || part == TrioSettingsPart.Value && a.lowShowsValue) {
        IntSlider(
            value = settings.lowThreshold,
            min = Prefs.MIN_LOW_THRESHOLD,
            max = Prefs.MAX_LOW_THRESHOLD,
            title = stringResource(R.string.low_threshold_title),
            summary = stringResource(
                R.string.low_threshold_summary,
                Prefs.DEF_LOW_THRESHOLD,
                Prefs.MIN_LOW_THRESHOLD,
                Prefs.MAX_LOW_THRESHOLD,
            ),
            enabled = a.glyph && (a.roleColors || a.lowShowsValue),
            onValueChange = { value -> update { it.setLowThreshold(value) } },
        )
    }
    if (colors.isNotEmpty() && colors.none(::colorEnabled)) EditorHeading(R.string.colors_global_hint)
    rows.filter { it.enabled(a) && visibleParameter(it,a) && !isAdvancedSlider(it, a) }
        .sortedBy { parameterOrder(it,a) }.forEach { spec ->
        SliderRow(spec, settings, update)
    }

    if(ContentControl.PairShape in controls) ContentControlRow(ContentControl.PairShape,settings,update,ringSettings)

    colors.forEach { role ->
        ArrowPreference(
            title = stringResource(role.labelRes),
            summary = stringResource(R.string.color_field_summary),
            insideMargin = SettingsItemMargin,
            startAction = {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Swatch(colorFor(settings, role, onDark = true))
                    Swatch(colorFor(settings, role, onDark = false))
                }
            },
            // Gated on the same two switches the colour page uses: with
            // per-role colours off these values are not read at all, so
            // editing them here would change nothing on screen.
            enabled = colorEnabled(role),
            onClick = { onEditColor(role) },
        )
    }

    // Each disclosure owns its controls and sliders as children AFTER its row.
    advancedGroupsFor(rows, controls, a).forEach { group ->
        androidx.compose.runtime.key(part, group, a.style) {
            AdvancedParameterSection(group, part, rows, controls, a, settings,
                update, ringSettings)
        }
    }

    if (colors.isNotEmpty()) {
        ArrowPreference(
            title = stringResource(R.string.color_reset_component),
            summary = stringResource(R.string.color_reset_summary),
            insideMargin = SettingsItemMargin,
            enabled = colors.any(::colorEnabled),
            onClick = { update { it.resetComponentColors(colors.map { role -> role.name }) } },
        )
    }
}

/** One size row, rendered from its spec. Shared by the page and this dialog. */
@Composable
internal fun SliderRow(
    spec: SliderSpec,
    settings: TrioSettings,
    update: ((SettingsRepository) -> Unit) -> Unit,
) {
    val a = remember(settings) { TrioAppearance.of(settings) }
    val maximum = spec.maxFor(a)
    val unit = if (spec.halfUnits) 2 else 1
    val defaults = remember { TrioSettings.defaults() }
    IntSlider(
        value = spec.read(settings).coerceAtMost(maximum),
        min = spec.min,
        max = maximum,
        step = spec.step,
        title = stringResource(spec.titleRes(a)),
        summary = if (spec.part == TrioZones.Part.VALUE) null else stringResource(
            spec.summaryRes(a),
            spec.read(defaults).coerceIn(spec.min, maximum) / unit,
            spec.min / unit,
            maximum / unit,
        ),
        enabled = spec.enabled(a),
        valueTextSuffix = spec.suffix,
        halfUnits = spec.halfUnits,
        identity = spec,
        onValueChange = { v -> update { r -> spec.write(r, v) } },
    )
}

/**
 * The reason a row in the dialog is greyed out, or null when it is live.
 *
 * <p>The first dependency that is switched off wins, so a row needing two names
 * the one the user is likeliest to fix first. Same rule and same wording as the
 * size page's own gate hint.
 */
@Composable
private fun gateHintFor(spec: SliderSpec, a: TrioAppearance): String? {
    val missing = spec.hints(a).firstOrNull { !it.first } ?: return null
    return stringResource(R.string.gate_hint, stringResource(missing.second))
}

private fun isPositionSlider(spec: SliderSpec, a: TrioAppearance): Boolean =
    spec.titleRes(a) in listOf(R.string.wifi_dx_title, R.string.wifi_dy_title, R.string.mobile_dx_title, R.string.mobile_dy_title, R.string.sim1_dx_title, R.string.sim1_dy_title, R.string.sim2_dx_title, R.string.sim2_dy_title, R.string.value_dx_title, R.string.value_dy_title, R.string.bolt_dx_title, R.string.bolt_dy_title, R.string.type_dx_title, R.string.type_dy_title, R.string.clock_dx_title, R.string.clock_dy_title, R.string.battery_dx_title, R.string.battery_dy_title, R.string.perf_dx_title, R.string.perf_dy_title, R.string.wifi_standard_dx_title, R.string.wifi_standard_dy_title)

internal fun isAdvancedSlider(spec: SliderSpec, a: TrioAppearance): Boolean =
    isPositionSlider(spec, a) || spec.part in listOf(TrioZones.Part.WIFI,TrioZones.Part.TYPE) ||
    spec.scope in listOf(SliderScope.SplitLeft, SliderScope.SplitRight, SliderScope.CapsuleStructure) ||
    spec.titleRes(a) in listOf(R.string.pair_pitch_title,R.string.pair_bend_title,R.string.pair_x_title,
        R.string.pair_y_title,R.string.sim_stack_gap_title,R.string.out_signal_margin_title,R.string.out_type_margin_left_title,
        R.string.out_type_margin_right_title,R.string.type_suffix_scale_title)

/** One functional owner per disclosure; never split advanced controls above its trigger. */
internal enum class AdvancedGroup(val titleRes: Int) {
    LeftArc(R.string.advanced_left_arc), RightArc(R.string.advanced_right_arc),
    Capsule(R.string.advanced_capsule), DualSim(R.string.advanced_dual_sim),
    NetworkType(R.string.advanced_network_type), Position(R.string.advanced_parameters_title)
}

internal fun advancedGroup(control: ContentControl): AdvancedGroup? = when (control) {
    ContentControl.PairMirror, ContentControl.PairReverse, ContentControl.PairSingle -> AdvancedGroup.Position
    else -> null
}

internal fun advancedGroup(spec: SliderSpec, a: TrioAppearance): AdvancedGroup? = when {
    spec.part in listOf(TrioZones.Part.WIFI,TrioZones.Part.TYPE) -> AdvancedGroup.Position
    isPositionSlider(spec, a) -> AdvancedGroup.Position
    spec.scope == SliderScope.SplitLeft -> AdvancedGroup.LeftArc
    spec.scope == SliderScope.SplitRight -> AdvancedGroup.RightArc
    spec.scope == SliderScope.CapsuleStructure -> AdvancedGroup.Capsule
    spec.scope == SliderScope.PairedSignal -> AdvancedGroup.Position
    isAdvancedSlider(spec, a) && spec.part == TrioZones.Part.MOBILE -> AdvancedGroup.Position
    else -> null
}

internal fun advancedGroupsFor(rows: List<SliderSpec>, controls: List<ContentControl>,
    a: TrioAppearance): List<AdvancedGroup> = AdvancedGroup.entries.filter { group ->
        controls.any { advancedGroup(it) == group } ||
            rows.any { it.enabled(a) && visibleParameter(it,a) && advancedGroup(it, a) == group }
    }

@Composable
private fun AdvancedParameterSection(group: AdvancedGroup, part: TrioSettingsPart,
    rows: List<SliderSpec>, controls: List<ContentControl>, a: TrioAppearance,
    settings: TrioSettings, update: ((SettingsRepository) -> Unit) -> Unit,
    ringSettings: TrioSettings) {
    var expanded by rememberSaveable(part, group, a.style) { mutableStateOf(false) }
    val childControls = controls.filter { advancedGroup(it) == group }
    val childRows = rows.filter { it.enabled(a) && visibleParameter(it,a) && advancedGroup(it, a) == group }.sortedBy { parameterOrder(it,a) }
    Column(Modifier.fillMaxWidth()) {
        ArrowPreference(
            title = stringResource(group.titleRes),
            summary = stringResource(if (expanded) R.string.advanced_hide else R.string.advanced_show),
            onClick = { expanded = !expanded })
        if (expanded) {
            Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp)) {
                val sections=childRows.groupBy { parameterHeading(it,a) }.toMutableMap()
                if(childControls.isNotEmpty()&&!sections.containsKey(R.string.parameters_pair))sections[R.string.parameters_pair]=emptyList()
                sections.forEach { (heading,sectionRows) ->
                    if(heading!=null) Text(stringResource(heading))
                    sectionRows.forEach { spec -> SliderRow(spec, settings, update) }
                    if(heading==R.string.parameters_pair) childControls.forEach { control ->
                        ContentControlRow(control, settings, update, ringSettings)
                    }
                }
            }
        }
    }
}

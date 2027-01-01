package io.github.yixing233.hyperduo.ui

import androidx.compose.ui.unit.dp
import io.github.yixing233.hyperduo.Prefs
import io.github.yixing233.hyperduo.R
import io.github.yixing233.hyperduo.TrioAppearance
import io.github.yixing233.hyperduo.TrioSettings
import io.github.yixing233.hyperduo.TrioZones
import org.junit.Assert.*
import org.junit.Test

/** Execute the same row selectors and slider specs that the Compose sheets use. */
class LayoutControlsTest {
    @Test fun twoPaneLayoutRequiresUsableLandscapeWidthAndHeight() {
        assertFalse(useTwoPanes(411.dp, 914.dp))
        assertFalse(useTwoPanes(914.dp, 411.dp))
        assertFalse(useTwoPanes(799.dp, 600.dp))
        assertFalse(useTwoPanes(800.dp, 800.dp))
        assertFalse(useTwoPanes(840.dp, 920.dp))
        assertTrue(useTwoPanes(800.dp, 480.dp))
        assertTrue(useTwoPanes(1100.dp, 700.dp))
    }

    @Test fun groupedEditorsAndOverallPlacementEachHaveOneOwner() {
        val placement = geometrySliders().filter { it.scope == SliderScope.GroupPlacement }
        for (style in listOf(Prefs.STYLE_RING, Prefs.STYLE_CAPSULE)) {
            val s = settings(style)
            val a = TrioAppearance.of(s)
            val groups = componentGroups(s)
            assertEquals(listOf(R.string.group_appearance, R.string.group_network,
                R.string.group_charge, R.string.group_other), groups.map { it.first })
            val parts = groups.flatMap { it.second }
            assertEquals(parts.distinct(), parts)
            assertEquals(TrioSettingsPart.entries.toSet() - TrioSettingsPart.Type, parts.toSet())
            assertEquals(listOf(R.string.glyph_scale_title, R.string.glyph_dx_title, R.string.glyph_dy_title),
                placement.map { it.titleRes(a) })
            assertTrue(placement.all { it.halfUnits && it.step == 1 })
            assertTrue(parts.flatMap { slidersForEditor(it, a) }.none { it in placement })
        }
    }

    @Test fun perStyleFontsKeepReadableFileNames() {
        org.junit.Assert.assertEquals("Clock.ttf", FontInstaller.fileLabel("/fonts/duo-123456-Clock.ttf"))
        org.junit.Assert.assertEquals("Old.ttf", FontInstaller.fileLabel("/fonts/Old.ttf"))
    }

    @Test fun clockSecondsRemainEditableInBothSlottedStyles() {
        for (style in listOf(Prefs.STYLE_RING, Prefs.STYLE_CAPSULE)) {
            val s = settings(style)
            assertTrue(contentControlsFor(TrioSettingsPart.Clock, s).contains(ContentControl.ClockSeconds))
            assertFalse(s.clockSeconds)
        }
    }

    @Test fun thirdCapsuleCellIsOptionalAndUsesTheSamePlacementOrder() {
        val s = settings(Prefs.STYLE_CAPSULE)
        assertEquals(2, s.capsuleColumns)
        assertTrue(contentControlsFor(TrioSettingsPart.Structure, s).contains(ContentControl.CapsuleColumns))
        assertFalse(contentControlsFor(TrioSettingsPart.Structure, settings()).contains(ContentControl.CapsuleColumns))
        assertFalse(TrioZones.zonesFor(s).contains(TrioZones.Zone.MIDDLE))
        s.capsuleColumns = 3
        assertEquals(listOf(TrioZones.Zone.TOP, TrioZones.Zone.LEFT, TrioZones.Zone.MIDDLE,
            TrioZones.Zone.CENTRE, TrioZones.Zone.BOTTOM), TrioZones.zonesFor(s).toList())
        val moved = TrioZones.withBoltPosition(s, 4)
        assertEquals(4, TrioZones.boltPosition(moved))
        assertTrue(moved.ringZones[TrioZones.Zone.MIDDLE.ordinal].contains(Prefs.PART_BOLT))
    }

    @Test fun memoryRefreshIntervalHasItsOwnComponentControl() {
        val controls=contentControlsFor(TrioSettingsPart.Memory,settings())
        assertTrue(controls.contains(ContentControl.MemoryInterval))
        assertEquals(3,settings().memoryIntervalSeconds)
    }

    @Test fun chargingPercentageOverrideIsOnlyOfferedForRingStyles() {
        for (splitMode in 0..1) {
            val ring = settings().apply { this.splitMode = splitMode }
            assertTrue(contentControlsFor(TrioSettingsPart.Value, ring)
                .contains(ContentControl.ChargingShowsValue))
        }
        val capsuleFromRing = settings(Prefs.STYLE_CAPSULE).apply { chargingShowsValue = true }
        assertEquals(listOf(ContentControl.Value), contentControlsFor(TrioSettingsPart.Value, capsuleFromRing))
    }

    private fun settings(style: Int = Prefs.STYLE_RING) = TrioSettings.defaults().apply {
        trioStyle = style
        enabled = true
        signalMode = Prefs.SIGNAL_IN_RING
    }

    @Test fun largeTextUsesTheRequestedRangeAndKeepsTheShippedDefaults() {
        for (style in listOf(Prefs.STYLE_RING, Prefs.STYLE_CAPSULE, Prefs.STYLE_RECT)) {
            val s = settings(style)
            val a = TrioAppearance.of(s)
            fun checkRow(title: Int, default: Int, ceiling: Int) {
                val row = geometrySliders().single { it.titleRes(a) == title }
                assertEquals(default, row.read(s))
                assertEquals(ceiling, row.maxFor(a))
            }
            val textMax = if (a.ring) 64 else if (a.capsule) 80 else 44
            checkRow(if (a.ring) R.string.value_centre_size_title else R.string.value_size_title,
                36, if (a.rect) 44 else 80)
            checkRow(R.string.clock_size_title, 36, textMax)
            checkRow(R.string.type_size_title, 32, textMax)
        }
    }

    @Test fun independentCardsRememberTheirOpeningAndPriorityInEveryLayout() {
        val one = TrioZones.Part.SIM_1
        val two = TrioZones.Part.SIM_2
        for (style in listOf(Prefs.STYLE_RING, Prefs.STYLE_CAPSULE)) for (columns in 2..3) {
            val initial = settings(style).apply {
                capsuleColumns = columns
                ringZones = Prefs.decodeLayout("|||")
            }
            val bottom = SignalCardPosition.Bottom.applyTo(initial, two)
            assertArrayEquals(intArrayOf(Prefs.PART_SIM_2), bottom.ringZones[Prefs.ZONE_BOTTOM])
            assertSame(bottom, SignalCardPosition.Bottom.applyTo(bottom, one))
            val hidden = SignalCardPosition.Hidden.applyTo(bottom, two)
            assertFalse(TrioAppearance.of(hidden).drawsSim2())
            if (style == Prefs.STYLE_CAPSULE) {
                assertFalse(TrioAppearance.of(hidden).capsule(88, false, -1, "", 2).dots)
            }
            val both = SignalCardPosition.Top.applyTo(bottom, one)
            val original = TrioZones.withPiece(both, TrioZones.Zone.TOP.ordinal, TrioZones.Part.WIFI)
            val saved = Prefs.encodeLayout(original.ringZones)
            val paused = SignalCardPosition.Hidden.applyTo(original, one)
            assertEquals(SignalCardPosition.Hidden, SignalCardPosition.visible(paused, one))
            assertEquals(SignalCardPosition.Top, SignalCardPosition.placement(paused, one))
            assertTrue(TrioAppearance.of(paused).drawsSim2())
            assertEquals(saved, Prefs.encodeLayout(paused.ringZones))
            val restored = SignalCardPosition.Top.applyTo(paused, one)
            assertEquals(saved, Prefs.encodeLayout(restored.ringZones))
            assertTrue(TrioAppearance.of(restored).drawsSim1())
            assertTrue(TrioAppearance.of(restored).drawsSim2())
            assertTrue(original.showSim1)
            assertFalse(paused.showSim1)
        }
    }

    @Test fun firstBatchControlsFollowTheCurrentStyle() {
        val ring = settings()
        fun valueTitles(s: TrioSettings): List<Int> {
            val a = TrioAppearance.of(s)
            return slidersForEditor(TrioSettingsPart.Value, a).map { it.titleRes(a) }
        }
        assertTrue(ContentControl.LowShowsValue in contentControlsFor(TrioSettingsPart.Value, ring))
        assertTrue(R.string.value_centre_size_title in valueTitles(ring))
        assertTrue(R.string.value_end_size_title in valueTitles(ring))
        ring.duoMode = true
        assertFalse(ContentControl.LowShowsValue in contentControlsFor(TrioSettingsPart.Value, ring))
        assertFalse(R.string.value_centre_size_title in valueTitles(ring))
        assertTrue(R.string.value_end_size_title in valueTitles(ring))
        val cap = settings(Prefs.STYLE_CAPSULE)
        assertTrue(R.string.value_size_title in valueTitles(cap))
        assertFalse(R.string.value_end_size_title in valueTitles(cap))
        assertTrue(ContentControl.CapsuleCentered in contentControlsFor(TrioSettingsPart.Structure, cap))
        cap.capsuleColumns = 3
        assertFalse(ContentControl.CapsuleCentered in contentControlsFor(TrioSettingsPart.Structure, cap))
        val a = TrioAppearance.of(cap)
        assertTrue(slidersForEditor(TrioSettingsPart.Readouts, a).any { it.titleRes(a) == R.string.perf_margin_title })
    }

    @Test fun duoOnlyOffersDataLineFilteringForBars() {
        val s = settings().apply {
            duoMode = true
            duoBars = true
            ringZones = Prefs.decodeLayout("3||9|")
            showSim1 = true
        }
        assertTrue(ContentControl.DataSim in contentControlsFor(TrioSettingsPart.Mobile, s))
        assertFalse(ContentControl.SignalLayout in contentControlsFor(TrioSettingsPart.Mobile, s))
        assertFalse(ContentControl.ChargingShowsValue in contentControlsFor(TrioSettingsPart.Value, s))
        assertTrue(ContentControl.TypeSource in contentControlsFor(TrioSettingsPart.Type, s))
        s.duoBars = false
        assertFalse(ContentControl.DataSim in contentControlsFor(TrioSettingsPart.Mobile, s))
    }

    @Test fun overallScaleControlAllowsThreeHundredPercent() {
        val s = settings()
        val a = TrioAppearance.of(s)
        val row = geometrySliders().single { it.titleRes(a) == R.string.glyph_scale_title }
        assertTrue(row.halfUnits)
        assertEquals(60, row.min / 2)
        assertEquals(300, row.maxFor(a) / 2)
        assertEquals(100f, s.glyphScale, 0f)
        assertEquals(301, row.read(s.copy().apply { glyphScale = 150.5f }))
        for (id in listOf(R.string.glyph_dx_title, R.string.glyph_dy_title)) {
            val placement = geometrySliders().single { it.titleRes(a) == id }
            assertTrue(placement.halfUnits)
            assertEquals(-12, placement.min)
            assertEquals(12, placement.max)
            assertEquals(0, placement.read(s))
        }
    }

    @Test fun overallScaleUpdatePreservesLayoutAndTypography() {
        val original = settings().apply {
            ringZones = Prefs.decodeLayout("4,3|1,5|7|")
            valueSize = 40
            showBolt = false
        }
        val update = original.copy().apply { glyphScale = 250.5f }
        assertTrue(original.applyKeyFrom(update, Prefs.KEY_GLYPH_SCALE))
        assertEquals(250.5f, original.glyphScale, 0f)
        assertTrue(original.ringZones.contentDeepEquals(update.ringZones))
        assertEquals(40, original.valueSize)
        assertFalse(original.showBolt)
    }

    @Test fun capsuleStructureContainsOnlyItsFiveEditableParameters() {
        val a = TrioAppearance.of(settings(Prefs.STYLE_CAPSULE))
        val rows = capsuleContainerSliders()
        val expected = setOf(R.string.capsule_length_title, R.string.capsule_nudge_left_dx_title,
            R.string.capsule_nudge_left_dy_title, R.string.capsule_nudge_right_dx_title,
            R.string.capsule_nudge_right_dy_title)
        assertEquals(5, rows.size)
        assertEquals(expected, rows.map { it.titleRes(a) }.toSet())
        assertTrue(rows.all { it.enabled(a) })
    }

    @Test fun splitParametersFollowTheActiveStructureAndLinkMode() {
        val s = settings().apply { splitMode = 1 }
        val linked = slidersForEditor(TrioSettingsPart.Structure, TrioAppearance.of(s))
        assertEquals(6, linked.count { it.scope == SliderScope.SplitLeft })
        assertFalse(linked.any { it.scope == SliderScope.SplitRight })
        s.splitLink = 0
        val independent = slidersForEditor(TrioSettingsPart.Structure, TrioAppearance.of(s))
        assertEquals(6, independent.count { it.scope == SliderScope.SplitRight })
        s.trioStyle = Prefs.STYLE_CAPSULE
        assertTrue(slidersForEditor(TrioSettingsPart.Structure, TrioAppearance.of(s))
            .all { it.scope == SliderScope.CapsuleStructure })
        assertFalse(contentControlsFor(TrioSettingsPart.Appearance, s).contains(ContentControl.SplitMode))
    }

    @Test fun independentSignalsHavePositionsWithoutDuplicateVisibilitySwitches() {
        val s = settings()
        val rows = contentControlsFor(TrioSettingsPart.Mobile, s)
        assertEquals(1, rows.count { it == ContentControl.SignalLayout })
        assertTrue(rows.containsAll(listOf(ContentControl.Sim1, ContentControl.Sim2)))
        assertFalse(rows.any { it in listOf(ContentControl.SimPair, ContentControl.PairSim1,
            ContentControl.PairSim2, ContentControl.PairMirror) })
        assertFalse(slidersForEditor(TrioSettingsPart.Mobile, TrioAppearance.of(s))
            .any { it.scope == SliderScope.PairedSignal })
    }

    @Test fun pairedSignalsHaveOnePositionAndNoIndependentPositionRows() {
        for (style in listOf(Prefs.STYLE_RING, Prefs.STYLE_CAPSULE)) {
            val s = TrioZones.withSignalArrangement(settings(style), true)
            val rows = contentControlsFor(TrioSettingsPart.Mobile, s)
            assertEquals(1, rows.count { it == ContentControl.SimPair })
            assertTrue(rows.indexOf(ContentControl.SignalLayout) < rows.indexOf(ContentControl.SimPair))
            assertTrue(rows.indexOf(ContentControl.SimPair) < rows.indexOf(ContentControl.PairMirror))
            assertTrue(rows.containsAll(listOf(ContentControl.PairSim1, ContentControl.PairSim2,
                ContentControl.PairMirror)))
            assertFalse(rows.any { it == ContentControl.Sim1 || it == ContentControl.Sim2 })
            assertEquals(5, slidersForEditor(TrioSettingsPart.Mobile, TrioAppearance.of(s))
                .count { it.scope == SliderScope.PairedSignal })
        }
    }

    @Test fun hidingBothCardsDoesNotHideTheControlsNeededToRestoreThem() {
        val s = TrioZones.withSignalArrangement(settings(), true)
        s.showSim1 = false
        s.showSim2 = false
        val rows = contentControlsFor(TrioSettingsPart.Mobile, s)
        assertTrue(rows.containsAll(listOf(ContentControl.SimPair, ContentControl.PairSim1, ContentControl.PairSim2)))
        assertFalse(TrioAppearance.of(s).drawsSimPair())
        val unchanged = TrioZones.withSignalArrangement(s, true)
        assertFalse(unchanged.showSim1 || unchanged.showSim2)
    }

    @Test fun outsideSignalUsesOneSelectorAndOnlyOffersLabelsOnModuleBars() {
        for (style in listOf(Prefs.STYLE_RING, Prefs.STYLE_CAPSULE)) {
            val s = TrioZones.withSignalArrangement(settings(style), true)
            s.mobileTypeMode = Prefs.MOBILE_TYPE_OUT_RING
            s.typeOnSignal = true
            fun labelSwitch() = ContentControl.TypeOnSignal in contentControlsFor(TrioSettingsPart.Type, s)
            assertFalse(labelSwitch())
            s.signalMode = Prefs.SIGNAL_OUT_RING
            s.stackedSignal = false
            assertFalse(labelSwitch())
            assertFalse(ContentControl.DataSim in contentControlsFor(TrioSettingsPart.Mobile, s))
            for (mode in listOf(Prefs.SIGNAL_OUT_RING, Prefs.SIGNAL_PARALLEL)) {
                s.signalMode = mode
                s.stackedSignal = mode == Prefs.SIGNAL_OUT_RING
                val rows = contentControlsFor(TrioSettingsPart.Mobile, s)
                assertEquals(1, rows.count { it == ContentControl.Mobile })
                assertTrue(ContentControl.DataSim in rows)
                assertFalse(rows.any { it == ContentControl.SignalLayout || it == ContentControl.SimPair ||
                    it == ContentControl.Sim1 || it == ContentControl.Sim2 })
                assertTrue(labelSwitch())
                val a = TrioAppearance.of(s)
                val fields = slidersForEditor(TrioSettingsPart.Type, a).map { it.titleRes(a) }
                assertTrue(R.string.out_type_size_title in fields && R.string.type_weight_title in fields)
                assertFalse(fields.any { it in listOf(R.string.type_dx_title, R.string.type_dy_title,
                    R.string.out_type_margin_left_title, R.string.out_type_margin_right_title) })
            }
            s.mobileTypeMode = Prefs.MOBILE_TYPE_IN_RING
            assertFalse(labelSwitch())
            s.mobileTypeMode = Prefs.MOBILE_TYPE_OUT_RING
            if (style == Prefs.STYLE_RING) {
                s.duoMode = true
                assertFalse(labelSwitch())
            }
        }
    }

    @Test fun signalOpacityHasOneIndependentControlForEverySignalArrangement() {
        for (style in listOf(Prefs.STYLE_RING, Prefs.STYLE_CAPSULE)) {
            for (paired in listOf(false, true)) {
                val placed = TrioZones.withPiece(settings(style), 0, TrioZones.Part.SIM_1)
                val s = TrioZones.withSignalArrangement(placed, paired).apply {
                    trackAlpha = 53
                    signalTrackAlpha = 180
                }
                for (outside in listOf(false, true)) {
                    s.signalMode = if (outside) Prefs.SIGNAL_OUT_RING else Prefs.SIGNAL_IN_RING
                    s.stackedSignal = outside
                    val a = TrioAppearance.of(s)
                    val row = slidersForEditor(TrioSettingsPart.Mobile, a)
                        .single { it.titleRes(a) == R.string.signal_track_alpha_title }
                    assertTrue("style=$style paired=$paired outside=$outside", row.enabled(a))
                    assertEquals(180, row.read(s))
                    assertEquals(0, row.min)
                    assertEquals(255, row.maxFor(a))
                    assertFalse(slidersForEditor(TrioSettingsPart.Battery, a).contains(row))
                    assertEquals(53, slidersForEditor(TrioSettingsPart.Battery, a)
                        .single { it.titleRes(a) == R.string.track_alpha_title }.read(s))
                    if (outside) {
                        s.stackedSignal = false
                        assertFalse(row.enabled(TrioAppearance.of(s)))
                    }
                }
            }
        }
    }

    @Test fun switchingArrangementAtomicallyReplacesTheSignalPlacement() {
        var s = TrioZones.withPiece(settings(), 0, TrioZones.Part.SIM_1)
        s = TrioZones.withPiece(s, 2, TrioZones.Part.SIM_2)
        s = TrioZones.withSignalArrangement(s, true)
        assertEquals(listOf(Prefs.PART_SIM_PAIR), s.ringZones.flatMap { it.toList() }.filter { Prefs.isSignalRow(it) })
        s = TrioZones.withSignalArrangement(s, false)
        assertEquals(listOf(Prefs.PART_SIM_1, Prefs.PART_SIM_2),
            s.ringZones.flatMap { it.toList() }.filter { Prefs.isSignalRow(it) })
        assertTrue(s.showSim1 && s.showSim2)
    }

    @Test fun pairedPlacementReplacesTheLegacyAggregateAsWell() {
        val old = settings().apply { ringZones = Prefs.decodeLayout("2|||") }
        val next = TrioZones.withSignalArrangement(old, true)
        assertEquals(listOf(Prefs.PART_SIM_PAIR), next.ringZones.flatMap { it.toList() }.filter { Prefs.isSignalRow(it) })
    }

    @Test fun batteryAndBoltEditorsHaveIndependentColorRows() {
        val battery = roleColorsForEditor(TrioSettingsPart.Battery)
        val bolt = roleColorsForEditor(TrioSettingsPart.Bolt)
        assertEquals(listOf(RoleColor.Low, RoleColor.Charging, RoleColor.QuickCharging,
            RoleColor.FlashCharging, RoleColor.SuperCharging, RoleColor.Critical, RoleColor.ChargingPaused), battery)
        assertEquals(4, bolt.size)
        assertTrue(battery.toSet().intersect(bolt.toSet()).isEmpty())
        assertTrue(roleColorsForEditor(TrioSettingsPart.Appearance).isEmpty())
        assertEquals(listOf(RoleColor.BoltCharging, RoleColor.BoltQuickCharging,
            RoleColor.BoltFlashCharging, RoleColor.BoltSuperCharging), bolt)
    }

    @Test fun colorPickersReadTheSelectedComponentAndTheme() {
        val s = settings().apply {
            chargingPausedOnDark = 0xff111222.toInt()
            chargingPausedOnLight = 0xff333444.toInt()
            flashChargingOnDark = 0xffa12233.toInt()
            flashChargingOnLight = 0xffb23344.toInt()
            boltFlashChargingOnDark = 0xff1122aa.toInt()
            boltFlashChargingOnLight = 0xff2233bb.toInt()
        }
        assertEquals(s.chargingPausedOnDark, colorFor(s, RoleColor.ChargingPaused, true))
        assertEquals(s.chargingPausedOnLight, colorFor(s, RoleColor.ChargingPaused, false))
        assertEquals(s.flashChargingOnDark, colorFor(s, RoleColor.FlashCharging, true))
        assertEquals(s.flashChargingOnLight, colorFor(s, RoleColor.FlashCharging, false))
        assertEquals(s.boltFlashChargingOnDark, colorFor(s, RoleColor.BoltFlashCharging, true))
        assertEquals(s.boltFlashChargingOnLight, colorFor(s, RoleColor.BoltFlashCharging, false))
    }

    @Test fun hdVisibilityHasOneIndependentSwitchEvenWhenNetworkTypeIsOff() {
        for (style in listOf(Prefs.STYLE_RING, Prefs.STYLE_CAPSULE)) {
            val s = settings(style).apply { mobileTypeMode = Prefs.MOBILE_TYPE_OFF }
            assertEquals(1, contentControlsFor(TrioSettingsPart.Type, s)
                .count { it == ContentControl.HideHd })
            s.hideHd = true
            assertEquals(1, contentControlsFor(TrioSettingsPart.Type, s)
                .count { it == ContentControl.HideHd })
        }
    }

    @Test fun controlCenterOwnsItsReadingsAndSignalLayout() {
        for (s in listOf(settings(), settings(Prefs.STYLE_CAPSULE), settings().apply { duoMode = true })) {
            assertEquals(1, partsForPage(s).count { it == TrioSettingsPart.Shade })
            assertEquals(listOf(ContentControl.ShadeNative, ContentControl.ShadeDetails),
                contentControlsFor(TrioSettingsPart.Shade, s))
            s.perfPower = true
            s.perfTemp = false
            val base = TrioAppearance.of(s)
            assertSame(base, base.controlCenter)
            assertEquals(Prefs.READING_POWER, s.shadeReading(true))
            assertEquals(Prefs.READING_NONE, s.shadeReading(false))
            s.shadeDetails = true
            s.shadeTop = Prefs.READING_CURRENT
            s.shadeBottom = Prefs.READING_VOLTAGE
            val a = TrioAppearance.of(s)
            assertEquals(listOf("9.6W"), sampleReadings(a))
            assertEquals(listOf("1.20A", "8.00V"), sampleReadings(a.controlCenter))
            assertEquals(Prefs.READING_VOLTAGE to Prefs.READING_CURRENT,
                shadeReadingsAfter(s, true, Prefs.READING_VOLTAGE))
            assertEquals(Prefs.READING_VOLTAGE to Prefs.READING_CURRENT,
                shadeReadingsAfter(s, false, Prefs.READING_CURRENT))
            assertEquals(Prefs.READING_NONE to Prefs.READING_VOLTAGE,
                shadeReadingsAfter(s, true, Prefs.READING_NONE))
            s.shadeBottom = s.shadeTop
            assertEquals(listOf("1.20A"), sampleReadings(TrioAppearance.of(s).controlCenter))
            s.shadeNative = true
            s.shadeSignal = Prefs.SHADE_PARALLEL
            s.shadeType = Prefs.SHADE_TYPE_ABOVE
            val qs = TrioAppearance.of(s).controlCenter
            assertTrue(qs.nativeHeader && qs.parallelSignal && qs.combinedSignal())
            assertFalse(qs.ownsWifi())
            assertEquals("5G", qs.visibleMobileType("5G", true))
            assertFalse(TrioAppearance.of(s).nativeHeader)
        }
    }

    @Test fun boltHasOneMenuWithHiddenNativeAndTheActualStylePositions() {
        val ring = settings()
        assertEquals(listOf(ContentControl.Bolt), contentControlsFor(TrioSettingsPart.Bolt, ring))
        assertEquals(listOf(R.string.bolt_hidden, R.string.bolt_native,
            R.string.drawing_hint_top, R.string.drawing_hint_centre, R.string.drawing_hint_bottom,
            R.string.bolt_outside, R.string.bolt_contour, R.string.bolt_inline, R.string.bolt_color),
            boltPositionOptions(ring))
        val capsule = settings(Prefs.STYLE_CAPSULE)
        assertEquals(listOf(ContentControl.Bolt), contentControlsFor(TrioSettingsPart.Bolt, capsule))
        assertEquals(listOf(R.string.bolt_hidden, R.string.bolt_native,
            R.string.drawing_hint_top, R.string.drawing_hint_left,
            R.string.drawing_hint_right, R.string.drawing_hint_bottom,
            R.string.bolt_outside, R.string.bolt_contour, R.string.bolt_inline, R.string.bolt_color), boltPositionOptions(capsule))
    }

    @Test fun implicitAndExplicitNativeBoltExposeTheSameControls() {
        val part = TrioSettingsPart.Bolt
        for (style in listOf(Prefs.STYLE_RING, Prefs.STYLE_CAPSULE)) {
            val s = settings(style).apply { showBolt = true; roleColors = true }
            for (mode in listOf(Prefs.BOLT_FOLLOW, Prefs.BOLT_NATIVE, Prefs.BOLT_HIDDEN)) {
                s.boltMode = mode
                val a = TrioAppearance.of(s)
                assertFalse(a.drawsBolt())
                assertTrue(slidersForEditor(part, a).isEmpty())
                assertTrue(roleColorsForEditor(part, a).isEmpty())
            }
            s.boltMode = Prefs.BOLT_NATIVE
            s.shadeNative = true
            assertEquals(roleColorsForEditor(part), roleColorsForEditor(part, TrioAppearance.of(s)))
            s.shadeSystemColors = true
            assertTrue(roleColorsForEditor(part, TrioAppearance.of(s)).isEmpty())
            s.roleColors = false
            s.boltMode = Prefs.BOLT_COLOR
            assertEquals(listOf(RoleColor.Charging, RoleColor.QuickCharging, RoleColor.FlashCharging,
                RoleColor.SuperCharging), roleColorsForEditor(part, TrioAppearance.of(s)))
        }
    }

    @Test fun integratedBoltChoicesExposeOnlyApplicableControls() {
        val choices = mapOf(Prefs.BOLT_OUTSIDE to R.string.bolt_outside,
            Prefs.BOLT_CONTOUR to R.string.bolt_contour, Prefs.BOLT_INLINE to R.string.bolt_inline)
        for (s in listOf(settings(), settings(Prefs.STYLE_CAPSULE), settings().apply { duoMode = true })) {
            val options = boltPositionOptions(s)
            if (s.duoMode) assertEquals(listOf(R.string.bolt_follow) + choices.values +
                listOf(R.string.bolt_color, R.string.bolt_native, R.string.bolt_hidden), options)
            for ((mode, label) in mapOf(Prefs.BOLT_COLOR to R.string.bolt_color,
                Prefs.BOLT_NATIVE to R.string.bolt_native)) {
                s.boltMode = mode
                assertEquals(label, options[boltChoice(s, options)])
                assertTrue(slidersForEditor(TrioSettingsPart.Bolt, TrioAppearance.of(s)).isEmpty())
                assertEquals(mode == Prefs.BOLT_COLOR, ContentControl.BoltAnimation in
                    contentControlsFor(TrioSettingsPart.Bolt, s))
            }
            for ((mode, label) in choices) {
                s.boltMode = mode
                val appearance = TrioAppearance.of(s)
                assertEquals(label, options[boltChoice(s, options)])
                assertEquals(listOf(ContentControl.Bolt, ContentControl.BoltAnimation),
                    contentControlsFor(TrioSettingsPart.Bolt, s))
                val sliders = slidersForEditor(TrioSettingsPart.Bolt, appearance)
                assertEquals(setOf(R.string.bolt_gap, R.string.bolt_scale_title),
                    sliders.map { it.titleRes(appearance) }.toSet())
            }
        }
    }

    @Test fun boltMenuReadsLegacyHiddenStateAndRestoresPlacementInOneChoice() {
        val old = TrioZones.withPiece(settings(Prefs.STYLE_CAPSULE),
            TrioZones.Zone.LEFT.ordinal, TrioZones.Part.BOLT).apply { showBolt = false }
        assertEquals(TrioZones.BOLT_POSITION_HIDDEN, TrioZones.boltPosition(old))
        val placed = TrioZones.withBoltPosition(old, 3)
        assertEquals(R.string.drawing_hint_left, boltPositionOptions(placed)[TrioZones.boltPosition(placed)])
        assertTrue(TrioAppearance.of(placed).drawsBolt())
        assertFalse(old.showBolt)
        val native = TrioZones.withBoltPosition(placed, TrioZones.BOLT_POSITION_NATIVE)
        assertEquals(R.string.bolt_native, boltPositionOptions(native)[TrioZones.boltPosition(native)])
        assertFalse(TrioAppearance.of(native).hidesNativeBolt())
    }
    @Test fun canonicalOwnersAndCachedSliders() {
        assertSame(geometrySliders(), geometrySliders())
        assertTrue(contentControlsFor(TrioSettingsPart.Appearance, settings()).isEmpty())
        assertTrue(contentControlsFor(TrioSettingsPart.Battery, settings()).contains(ContentControl.PausedGray))
        assertEquals(TrioSettingsPart.Wifi, TrioSettingsPart.of(TrioZones.Part.TYPE))
        assertFalse(partsForPage(settings()).contains(TrioSettingsPart.Type))
    }
    @Test fun advancedSectionsOwnAllTheirControlsWithoutLeakingIntoBasicRows() {
        val s = settings().apply { splitMode = 1; splitLink = 0 }
        var a = TrioAppearance.of(s)
        val structure = slidersForEditor(TrioSettingsPart.Structure, a)
        assertEquals(listOf(AdvancedGroup.LeftArc, AdvancedGroup.RightArc),
            advancedGroupsFor(structure, contentControlsFor(TrioSettingsPart.Structure,s), a))
        s.splitLink = 1; a = TrioAppearance.of(s)
        assertEquals(listOf(AdvancedGroup.LeftArc), advancedGroupsFor(
            slidersForEditor(TrioSettingsPart.Structure,a), emptyList(), a))
        val paired = TrioZones.withPiece(settings(),TrioZones.Zone.CENTRE.ordinal,TrioZones.Part.SIM_PAIR)
        a = TrioAppearance.of(paired)
        val controls = contentControlsFor(TrioSettingsPart.Mobile,paired)
        val rows = slidersForEditor(TrioSettingsPart.Mobile,a)
        assertEquals(listOf(AdvancedGroup.Position), advancedGroupsFor(rows,controls,a))
        for (control in listOf(ContentControl.PairMirror,ContentControl.PairReverse,ContentControl.PairSingle)) {
            assertTrue(controls.contains(control))
            assertEquals(AdvancedGroup.Position, advancedGroup(control))
        }
        assertTrue(rows.filter { isAdvancedSlider(it,a) }.all { advancedGroup(it,a) in listOf(AdvancedGroup.Position) })
        val capsule = settings(Prefs.STYLE_CAPSULE); a = TrioAppearance.of(capsule)
        assertEquals(listOf(AdvancedGroup.Capsule), advancedGroupsFor(
            slidersForEditor(TrioSettingsPart.Structure,a), emptyList(),a))
        val network = TrioZones.withPiece(settings(),TrioZones.Zone.CENTRE.ordinal,TrioZones.Part.TYPE)
        a = TrioAppearance.of(network)
        assertEquals(listOf(AdvancedGroup.Position), advancedGroupsFor(
            slidersForEditor(TrioSettingsPart.Type,a), contentControlsFor(TrioSettingsPart.Type,network),a))
        val independent = settings(); a = TrioAppearance.of(independent)
        assertTrue(advancedGroupsFor(slidersForEditor(TrioSettingsPart.Mobile,a),
            contentControlsFor(TrioSettingsPart.Mobile,independent),a).isEmpty())
        val placed=TrioZones.withPiece(independent,TrioZones.Zone.TOP.ordinal,TrioZones.Part.MOBILE)
        a=TrioAppearance.of(placed)
        assertEquals(listOf(AdvancedGroup.Position),advancedGroupsFor(slidersForEditor(TrioSettingsPart.Mobile,a),
            contentControlsFor(TrioSettingsPart.Mobile,placed),a))
    }
    @Test fun componentOffsetsAndExistingProtocolOffsetsAreAdvancedOnly() {
        // Only a placed custom bolt owns its position. The empty layout uses the system one.
        val a = TrioAppearance.of(TrioZones.withPiece(settings(), TrioZones.Zone.TOP.ordinal, TrioZones.Part.BOLT))
        val titles = listOf(R.string.wifi_dx_title,R.string.wifi_dy_title,R.string.mobile_dx_title,R.string.mobile_dy_title,R.string.sim1_dx_title,R.string.sim1_dy_title,
            R.string.sim2_dx_title,R.string.sim2_dy_title,R.string.value_dx_title,R.string.value_dy_title,R.string.bolt_dx_title,R.string.bolt_dy_title,R.string.type_dx_title,R.string.type_dy_title,
            R.string.clock_dx_title,R.string.clock_dy_title,R.string.battery_dx_title,R.string.battery_dy_title,R.string.perf_dx_title,R.string.perf_dy_title,
            R.string.wifi_standard_dx_title,R.string.wifi_standard_dy_title)
        for (title in titles) {
            val row=geometrySliders().single { it.titleRes(a)==title }
            assertTrue(isAdvancedSlider(row,a))
            assertEquals(AdvancedGroup.Position,advancedGroup(row,a))
            assertEquals(-40,row.min);assertEquals(40,row.max)
        }
        for (part in listOf(TrioSettingsPart.Wifi,TrioSettingsPart.Mobile,TrioSettingsPart.Value,
            TrioSettingsPart.Bolt,TrioSettingsPart.Type,TrioSettingsPart.Clock,
            TrioSettingsPart.Battery,TrioSettingsPart.Readouts)) {
            assertTrue(slidersForEditor(part,a).any { advancedGroup(it,a)==AdvancedGroup.Position })
        }
    }

    @Test fun wifiAdvancedParametersAreGroupedAndOrderedByObject() {
        val a=TrioAppearance.of(settings())
        val rows=slidersForEditor(TrioSettingsPart.Wifi,a)+slidersForEditor(TrioSettingsPart.Type,a)
        assertTrue(rows.all { isAdvancedSlider(it,a)&&advancedGroup(it,a)==AdvancedGroup.Position })
        val sections=rows.sortedBy { parameterOrder(it,a) }.map { parameterHeading(it,a) }.distinct()
        assertEquals(listOf(R.string.parameters_wifi,R.string.parameters_wifi_standard,R.string.parameters_network_type),sections)
        val wifi=rows.filter { parameterHeading(it,a)==R.string.parameters_wifi }.sortedBy { parameterOrder(it,a) }
        assertEquals(listOf(R.string.wifi_scale_title,R.string.arc_stroke_title,R.string.wifi_dx_title,R.string.wifi_dy_title),wifi.map { it.titleRes(a) })
    }

    @Test fun signalPositionControlsFollowTheSelectedArrangement() {
        val paired=TrioZones.withPiece(settings(),TrioZones.Zone.CENTRE.ordinal,TrioZones.Part.SIM_PAIR)
        val a=TrioAppearance.of(paired)
        val rows=slidersForEditor(TrioSettingsPart.Mobile,a)
        assertFalse(rows.any { it.titleRes(a) in listOf(R.string.mobile_dx_title,R.string.mobile_dy_title,R.string.sim1_dx_title,R.string.sim1_dy_title,R.string.sim2_dx_title,R.string.sim2_dy_title) })
        assertTrue(rows.any { it.titleRes(a)==R.string.pair_y_title })
        val flat=TrioAppearance.of(paired.copy().apply { pairShape=1 })
        assertFalse(slidersForEditor(TrioSettingsPart.Mobile,flat).any { it.titleRes(flat)==R.string.pair_bend_title })
    }

    @Test fun wifiStandardSizeAndWeightAreIndependentFromTheWholeIcon() {
        val s = settings().apply { wifiScale = 150; wifiStandardScale = 225; wifiStandardWeight = 900 }
        val a = TrioAppearance.of(s)
        val rows = slidersForEditor(TrioSettingsPart.Wifi, a)
        val size = rows.single { it.titleRes(a) == R.string.wifi_standard_scale_title }
        val weight = rows.single { it.titleRes(a) == R.string.wifi_standard_weight_title }
        assertEquals(50, size.min); assertEquals(250, size.max)
        assertEquals(100, weight.min); assertEquals(1000, weight.max)
        assertEquals(225, size.read(s)); assertEquals(900, weight.read(s))
        assertEquals(150, s.wifiScale)
        assertTrue(size.enabled(a) && weight.enabled(a))
    }

    @Test fun memoryEditorIsReachableAndIndependentOfBattery() {
        for (style in listOf(Prefs.STYLE_RING, Prefs.STYLE_CAPSULE)) {
            val s = settings(style).apply {
                showValue = false
                valueSize = 40
                valueWeight = 800
                memorySize = 19
                memoryWeight = 300
            }
            assertEquals(1, partsForPage(s).count { it == TrioSettingsPart.Memory })
            assertEquals(TrioSettingsPart.Memory, TrioSettingsPart.of(TrioZones.Part.MEMORY))
            assertEquals(listOf(ContentControl.MemoryPosition, ContentControl.MemoryInterval),
                contentControlsFor(TrioSettingsPart.Memory, s))
            val a = TrioAppearance.of(s)
            val rows = slidersForEditor(TrioSettingsPart.Memory, a)
            assertEquals(mapOf(R.string.memory_size_title to 19, R.string.memory_weight_title to 300),
                rows.associate { it.titleRes(a) to it.read(s) })
            assertTrue(rows.all { it.enabled(a) && it.part == TrioZones.Part.MEMORY })
            val battery = slidersForEditor(TrioSettingsPart.Value, a)
            val sizeTitle = if (a.ring) R.string.value_centre_size_title else R.string.value_size_title
            assertEquals(40, battery.single { it.titleRes(a) == sizeTitle }.read(s))
            assertEquals(800, battery.single { it.titleRes(a) == R.string.value_weight_title }.read(s))
        }
    }

    @Test fun signalOffsetsFollowActualSlotsAndRectangleFallbacks() {
        val empty = settings().apply {
            showMobile = true; showSim1 = true; showSim2 = true
            ringZones = Prefs.decodeLayout("|||")
        }
        fun titles(s: TrioSettings): Set<Int> {
            val a = TrioAppearance.of(s)
            return slidersForEditor(TrioSettingsPart.Mobile, a).map { it.titleRes(a) }.toSet()
        }
        assertFalse(titles(empty).contains(R.string.sim1_dx_title))
        assertFalse(titles(empty).contains(R.string.sim2_dy_title))
        val sim = TrioZones.withPiece(empty, TrioZones.Zone.TOP.ordinal, TrioZones.Part.SIM_1)
        assertTrue(titles(sim).containsAll(listOf(R.string.sim1_dx_title, R.string.sim1_dy_title)))
        val rect = empty.copy().apply { trioStyle = Prefs.STYLE_RECT; dualSim = true; showSim1 = false; showSim2 = false }
        assertTrue(titles(rect).containsAll(listOf(R.string.mobile_dx_title, R.string.mobile_dy_title,
            R.string.sim1_dx_title, R.string.sim1_dy_title, R.string.sim2_dx_title, R.string.sim2_dy_title)))
        rect.dualSim = false
        assertFalse(titles(rect).contains(R.string.sim1_dx_title))
        assertFalse(titles(rect).contains(R.string.sim2_dy_title))
    }
}

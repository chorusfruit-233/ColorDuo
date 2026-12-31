// SPDX-License-Identifier: GPL-3.0-only
package io.github.yixing233.hyperduo.ui

import io.github.yixing233.hyperduo.Prefs
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class ConfigBackupTest {
    private val backup = ConfigBackup("ColorDuo", 1, Prefs.STYLE_RING,
        mapOf("layout" to JsonPrimitive("7||8|"), "level" to JsonPrimitive(3)),
        mapOf("enabled" to JsonPrimitive(true)))

    private val shade = mapOf(
        Prefs.KEY_SHADE_NATIVE to JsonPrimitive(false),
        Prefs.KEY_SHADE_SYSTEM_COLORS to JsonPrimitive(false),
        Prefs.KEY_SHADE_DETAILS to JsonPrimitive(false),
        Prefs.KEY_SHADE_TOP to JsonPrimitive(Prefs.READING_FOLLOW),
        Prefs.KEY_SHADE_BOTTOM to JsonPrimitive(Prefs.READING_FOLLOW),
        Prefs.KEY_SHADE_SIGNAL to JsonPrimitive(Prefs.SHADE_STACKED),
        Prefs.KEY_SHADE_TYPE to JsonPrimitive(Prefs.SHADE_TYPE_AUTO),
    )
    private val bolt = mapOf(
        Prefs.KEY_BOLT_MODE to JsonPrimitive(Prefs.BOLT_FOLLOW),
        Prefs.KEY_BOLT_GAP to JsonPrimitive(3),
        Prefs.KEY_BOLT_ANIMATION to JsonPrimitive(true),
    )

    @Test fun roundTrip() {
        assertEquals(backup, ConfigBackup.read(backup.encode().byteInputStream()))
    }

    @Test fun rejectInvalidEncodingAndNonPrimitiveSettings() {
        assertThrows(java.nio.charset.CharacterCodingException::class.java) {
            ConfigBackup.read(byteArrayOf(0xc3.toByte(), 0x28).inputStream())
        }
        assertThrows(IllegalArgumentException::class.java) {
            ConfigBackup.read(backup.encode().replace("true", "[true]").byteInputStream())
        }
    }

    @Test fun versionOneInheritsEachProfilesOwnOpeningSize() {
        for (size in listOf(24, 40)) {
            val old = mapOf(Prefs.KEY_VALUE_SIZE to JsonPrimitive(size),
                "protocol_first" to JsonPrimitive(true))
            val upgraded = backup.upgradedToV7(old)
            assertEquals(JsonPrimitive(size), upgraded[Prefs.KEY_VALUE_END_SIZE])
            assertEquals(JsonPrimitive(false), upgraded[Prefs.KEY_LOW_SHOWS_VALUE])
            assertEquals(JsonPrimitive(false), upgraded[Prefs.KEY_CAPSULE_CENTERED])
            assertEquals(JsonPrimitive(2), upgraded[Prefs.KEY_PERF_MARGIN])
            assertEquals(JsonPrimitive(false), upgraded[Prefs.KEY_TYPE_ON_SIGNAL])
            assertEquals(upgraded, backup.copy(version = 7).upgradedToV7(upgraded))
            assertThrows(IllegalArgumentException::class.java) { backup.upgradedToV7(upgraded) }
        }
    }

    @Test fun retireProtocolSwitchWithoutChangingEitherPalette() {
        val colors = mapOf(
            Prefs.KEY_COLOR_FLASH_CHARGING_ON_LIGHT to JsonPrimitive(0xff102030.toInt()),
            Prefs.KEY_COLOR_BOLT_SUPER_CHARGING_ON_DARK to JsonPrimitive(0xffabcdef.toInt()),
        )
        val v2 = backup.copy(version = 2)
        for (enabled in listOf(true, false)) {
            assertEquals(colors + bolt + shade + (Prefs.KEY_TYPE_ON_SIGNAL to JsonPrimitive(false)),
                v2.upgradedToV7(colors + ("protocol_first" to JsonPrimitive(enabled))))
        }
        assertThrows(IllegalArgumentException::class.java) { v2.upgradedToV7(colors) }
        assertThrows(IllegalArgumentException::class.java) {
            v2.upgradedToV7(colors + ("protocol_first" to JsonPrimitive("true")))
        }
    }

    @Test fun olderOutsideReadingsKeepSeparateNetworkLabels() {
        val v3 = backup.copy(version = 3)
        for (stacked in listOf(true, false)) {
            val old = mapOf(Prefs.KEY_SIGNAL_MODE to JsonPrimitive(Prefs.SIGNAL_OUT_RING),
                Prefs.KEY_STACKED_SIGNAL to JsonPrimitive(stacked))
            val next = old + bolt + shade + (Prefs.KEY_TYPE_ON_SIGNAL to JsonPrimitive(false))
            assertEquals(next, v3.upgradedToV7(old))
            assertThrows(IllegalArgumentException::class.java) { v3.upgradedToV7(next) }
        }
    }

    @Test fun oldBackupsKeepBoltVisibilityAndPlacement() {
        val v4 = backup.copy(version = 4)
        for (shown in listOf(true, false)) {
            val old = mapOf(Prefs.KEY_SHOW_BOLT to JsonPrimitive(shown),
                Prefs.KEY_RING_LAYOUT to JsonPrimitive("5|4,3|7|"))
            assertEquals(old + bolt + shade, v4.upgradedToV7(old))
            for ((key, value) in bolt) {
                assertThrows(IllegalArgumentException::class.java) { v4.upgradedToV7(old + (key to value)) }
            }
        }
    }

    @Test fun versionFiveBackupsKeepCurrentPanelAndReadouts() {
        val v5 = backup.copy(version = 5)
        val old = bolt + mapOf(Prefs.KEY_PERF_POWER to JsonPrimitive(true))
        assertEquals(old + shade, v5.upgradedToV7(old))
        for ((key, value) in shade) {
            assertThrows(IllegalArgumentException::class.java) { v5.upgradedToV7(old + (key to value)) }
        }
    }

    @Test fun versionSixKeepsNativeBatteryAndInheritsTheSelectedPalette() {
        val v6 = backup.copy(version = 6)
        val old = (shade - Prefs.KEY_SHADE_SYSTEM_COLORS) + mapOf(
            Prefs.KEY_SHADE_NATIVE to JsonPrimitive(true),
            Prefs.KEY_COLOR_SUPER_CHARGING_ON_DARK to JsonPrimitive(0xff31aabc.toInt()),
        )
        val next = old + (Prefs.KEY_SHADE_SYSTEM_COLORS to JsonPrimitive(false))
        assertEquals(next, v6.upgradedToV7(old))
        assertThrows(IllegalArgumentException::class.java) { v6.upgradedToV7(next) }
        for (restore in listOf(false, true)) {
            val current = next + (Prefs.KEY_SHADE_SYSTEM_COLORS to JsonPrimitive(restore))
            assertEquals(current, backup.copy(version = 7).upgradedToV7(current))
        }
    }

    @Test fun oldBackupsConvertEachScaleOnceAndRejectMixedUnits() {
        for (scale in listOf(60, 97, 150, 300)) {
            val old = bolt + mapOf(Prefs.KEY_GLYPH_SCALE to JsonPrimitive(scale))
            val v7 = backup.copy(version = 7)
            val next = v7.upgraded(old)
            assertEquals(JsonPrimitive(false), next[Prefs.KEY_INLINE_BOLT])
            assertThrows(IllegalArgumentException::class.java) {
                v7.upgraded(old + (Prefs.KEY_BOLT_MODE to JsonPrimitive(Prefs.BOLT_NATIVE)))
            }
            assertEquals(JsonPrimitive(scale * 2), next[Prefs.KEY_GLYPH_HALF_PCT])
            assertEquals(JsonPrimitive(0), next[Prefs.KEY_GLYPH_DX])
            assertEquals(JsonPrimitive(0), next[Prefs.KEY_GLYPH_DY])
            assertEquals(next, backup.copy(version = 8).upgraded(next))
            assertThrows(IllegalArgumentException::class.java) { v7.upgraded(old + next) }
        }
        for (bad in listOf(JsonPrimitive("100"), JsonPrimitive(301), JsonPrimitive(59))) {
            assertThrows(IllegalArgumentException::class.java) {
                backup.copy(version = 7).upgraded(mapOf(Prefs.KEY_GLYPH_SCALE to bad))
            }
        }
    }

    @Test fun rejectInvalidDocuments() {
        for (text in listOf("", "{}", backup.encode().dropLast(1),
            backup.copy(format = "other").encode(), backup.copy(version = 9).encode(),
            backup.copy(active = -1).encode(), backup.encode() + " ".repeat(131072))) {
            assertThrows(IllegalArgumentException::class.java) { ConfigBackup.read(text.byteInputStream()) }
        }
    }
}

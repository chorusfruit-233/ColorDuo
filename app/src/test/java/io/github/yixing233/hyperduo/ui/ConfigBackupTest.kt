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
            val upgraded = backup.upgraded(old)
            assertEquals(JsonPrimitive(size), upgraded[Prefs.KEY_VALUE_END_SIZE])
            assertEquals(JsonPrimitive(false), upgraded[Prefs.KEY_LOW_SHOWS_VALUE])
            assertEquals(JsonPrimitive(false), upgraded[Prefs.KEY_CAPSULE_CENTERED])
            assertEquals(JsonPrimitive(2), upgraded[Prefs.KEY_PERF_MARGIN])
            assertEquals(upgraded, backup.copy(version = 3).upgraded(upgraded))
            assertThrows(IllegalArgumentException::class.java) { backup.upgraded(upgraded) }
        }
    }

    @Test fun retireProtocolSwitchWithoutChangingEitherPalette() {
        val colors = mapOf(
            Prefs.KEY_COLOR_FLASH_CHARGING_ON_LIGHT to JsonPrimitive(0xff102030.toInt()),
            Prefs.KEY_COLOR_BOLT_SUPER_CHARGING_ON_DARK to JsonPrimitive(0xffabcdef.toInt()),
        )
        val v2 = backup.copy(version = 2)
        for (enabled in listOf(true, false)) {
            assertEquals(colors, v2.upgraded(colors + ("protocol_first" to JsonPrimitive(enabled))))
        }
        assertThrows(IllegalArgumentException::class.java) { v2.upgraded(colors) }
        assertThrows(IllegalArgumentException::class.java) {
            v2.upgraded(colors + ("protocol_first" to JsonPrimitive("true")))
        }
    }

    @Test fun rejectInvalidDocuments() {
        for (text in listOf("", "{}", backup.encode().dropLast(1),
            backup.copy(format = "other").encode(), backup.copy(version = 4).encode(),
            backup.copy(active = -1).encode(), backup.encode() + " ".repeat(131072))) {
            assertThrows(IllegalArgumentException::class.java) { ConfigBackup.read(text.byteInputStream()) }
        }
    }
}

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

    @Test fun rejectInvalidDocuments() {
        for (text in listOf("", "{}", backup.encode().dropLast(1),
            backup.copy(format = "other").encode(), backup.copy(version = 2).encode(),
            backup.copy(active = -1).encode(), backup.encode() + " ".repeat(131072))) {
            assertThrows(IllegalArgumentException::class.java) { ConfigBackup.read(text.byteInputStream()) }
        }
    }
}

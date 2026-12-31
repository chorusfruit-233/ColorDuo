// SPDX-License-Identifier: GPL-3.0-only
package io.github.yixing233.hyperduo.ui

import io.github.yixing233.hyperduo.Prefs
import io.github.yixing233.hyperduo.TrioSettings
import java.io.InputStream
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int

internal class ImportedProfiles(val active: TrioSettings, val other: TrioSettings)

/** Only the public settings snapshot travels. Storage metadata and device paths stay local. */
@Serializable
internal data class ConfigBackup(
    val format: String,
    val version: Int,
    val active: Int,
    val ring: Map<String, JsonPrimitive>,
    val capsule: Map<String, JsonPrimitive>,
) {
    fun encode() = Json.encodeToString(serializer(), this)

    fun validate(): ImportedProfiles {
        val first = decode(Prefs.STYLE_RING, upgraded(ring))
        val second = decode(Prefs.STYLE_CAPSULE, upgraded(capsule))
        // Shared controls have only one stored value, regardless of which profile is active.
        require(first.enabled == second.enabled && first.hideHd == second.hideHd &&
            first.navStyle == second.navStyle && first.navLabels == second.navLabels)
        return if (active == Prefs.STYLE_RING) ImportedProfiles(first, second)
            else ImportedProfiles(second, first)
    }

    // Test1/2 (v1) and test3 (v2) both saved a per-style protocol switch.
    // Discard only that boolean, then validate all other keys, including the palettes.
    internal fun upgraded(profile: Map<String, JsonPrimitive>): Map<String, JsonPrimitive> {
        if (version == VERSION) return profile
        require(version == 1 || version == 2)
        val oldSwitch = profile["protocol_first"]
        require(oldSwitch == JsonPrimitive(true) || oldSwitch == JsonPrimitive(false))
        val migrated = profile - "protocol_first"
        if (version == 2) return migrated
        val added = mapOf(
            Prefs.KEY_VALUE_END_SIZE to requireNotNull(profile[Prefs.KEY_VALUE_SIZE]),
            Prefs.KEY_LOW_SHOWS_VALUE to JsonPrimitive(Prefs.DEF_LOW_SHOWS_VALUE),
            Prefs.KEY_CAPSULE_CENTERED to JsonPrimitive(Prefs.DEF_CAPSULE_CENTERED),
            Prefs.KEY_PERF_MARGIN to JsonPrimitive(Prefs.DEF_PERF_MARGIN),
        )
        require(added.keys.none { it in profile })
        return migrated + added
    }

    companion object {
        private const val FORMAT = "ColorDuo"
        private const val VERSION = 3
        private const val LIMIT = 128 * 1024

        fun capture(active: Int, ring: TrioSettings, capsule: TrioSettings) =
            ConfigBackup(FORMAT, VERSION, active, portable(ring), portable(capsule))

        fun read(input: InputStream): ConfigBackup {
            val bytes = ByteArray(LIMIT + 1)
            var count = 0
            while (count < bytes.size) {
                val n = input.read(bytes, count, bytes.size - count)
                if (n < 0) break
                require(n > 0)
                count += n
            }
            require(count in 1..LIMIT)
            val text = bytes.decodeToString(0, count, throwOnInvalidSequence = true)
            val file = Json.decodeFromString(serializer(), text)
            require(file.format == FORMAT && file.version in 1..VERSION)
            require(file.active == Prefs.STYLE_RING || file.active == Prefs.STYLE_CAPSULE)
            return file
        }

        @Suppress("DEPRECATION")
        private fun portable(settings: TrioSettings): Map<String, JsonPrimitive> {
            val values = settings.toBundle()
            return values.keySet().minus(Prefs.KEY_FONT_PATH).minus(Prefs.KEY_DEBUG_LOG)
                .sorted().associateWith { key ->
                    when (val value = values.get(key)) {
                        is Boolean -> JsonPrimitive(value)
                        is Int -> JsonPrimitive(value)
                        is String -> JsonPrimitive(value)
                        else -> error("Unsupported preference")
                    }
                }
        }

        // Validate against the same per-style keys, types and ranges used by SystemUI.
        @Suppress("DEPRECATION")
        private fun decode(style: Int, profile: Map<String, JsonPrimitive>): TrioSettings {
            val template = TrioSettings.defaults().apply { trioStyle = style }
            require(profile.keys == portable(template).keys)
            val values = template.toBundle()
            for ((key, value) in profile) {
                when (values.get(key)) {
                    is Boolean -> values.putBoolean(key, value.boolean)
                    is Int -> values.putInt(key, value.int)
                    is String -> values.putString(key, value.content)
                }
            }
            val result = TrioSettings.fromBundle(values)
            require(result.trioStyle == style && portable(result) == profile)
            return result
        }
    }
}

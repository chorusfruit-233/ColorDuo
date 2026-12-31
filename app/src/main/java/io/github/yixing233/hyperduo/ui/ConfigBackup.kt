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

    // Each schema must contain exactly its own keys. Migrate both styles independently.
    internal fun upgraded(profile: Map<String, JsonPrimitive>): Map<String, JsonPrimitive> {
        if (version == VERSION) return profile
        val previous = upgradedToV7(profile)
        val key = Prefs.KEY_GLYPH_SCALE
        val original = requireNotNull(previous[key])
        val scale = original.int
        require(original == JsonPrimitive(scale) && scale in Prefs.MIN_GLYPH_SCALE..Prefs.MAX_GLYPH_SCALE)
        val mode = requireNotNull(previous[Prefs.KEY_BOLT_MODE])
        require(mode == JsonPrimitive(mode.int) && mode.int in Prefs.BOLT_FOLLOW..Prefs.BOLT_INLINE)
        val additions = mapOf(
            Prefs.KEY_INLINE_BOLT to JsonPrimitive(false),
            Prefs.KEY_GLYPH_HALF_PCT to JsonPrimitive(2 * scale),
            Prefs.KEY_GLYPH_DX to JsonPrimitive(0),
            Prefs.KEY_GLYPH_DY to JsonPrimitive(0),
        )
        require(additions.keys.none { it in previous })
        return previous - key + additions
    }

    internal fun upgradedToV7(profile: Map<String, JsonPrimitive>): Map<String, JsonPrimitive> {
        if (version == 7) return profile
        require(version in 1..6)
        require(Prefs.KEY_SHADE_SYSTEM_COLORS !in profile)
        val systemColors = Prefs.KEY_SHADE_SYSTEM_COLORS to JsonPrimitive(false)
        if (version == 6) return profile + systemColors
        val shade = mapOf(
            systemColors,
            Prefs.KEY_SHADE_NATIVE to JsonPrimitive(false),
            Prefs.KEY_SHADE_DETAILS to JsonPrimitive(false),
            Prefs.KEY_SHADE_TOP to JsonPrimitive(Prefs.READING_FOLLOW),
            Prefs.KEY_SHADE_BOTTOM to JsonPrimitive(Prefs.READING_FOLLOW),
            Prefs.KEY_SHADE_SIGNAL to JsonPrimitive(Prefs.SHADE_STACKED),
            Prefs.KEY_SHADE_TYPE to JsonPrimitive(Prefs.SHADE_TYPE_AUTO),
        )
        require(shade.keys.none { it in profile })
        if (version == 5) return profile + shade
        val bolt = mapOf(
            Prefs.KEY_BOLT_MODE to JsonPrimitive(Prefs.BOLT_FOLLOW),
            Prefs.KEY_BOLT_GAP to JsonPrimitive(Prefs.DEF_BOLT_GAP),
            Prefs.KEY_BOLT_ANIMATION to JsonPrimitive(Prefs.DEF_BOLT_ANIMATION),
        )
        require(bolt.keys.none { it in profile })
        if (version == 4) return profile + shade + bolt
        require(Prefs.KEY_TYPE_ON_SIGNAL !in profile)
        val migrated = profile + shade + bolt + (Prefs.KEY_TYPE_ON_SIGNAL to JsonPrimitive(Prefs.DEF_TYPE_ON_SIGNAL))
        if (version == 3) return migrated
        val oldSwitch = profile["protocol_first"]
        require(oldSwitch == JsonPrimitive(true) || oldSwitch == JsonPrimitive(false))
        val withoutProtocol = migrated - "protocol_first"
        if (version == 2) return withoutProtocol
        val added = mapOf(
            Prefs.KEY_VALUE_END_SIZE to requireNotNull(profile[Prefs.KEY_VALUE_SIZE]),
            Prefs.KEY_LOW_SHOWS_VALUE to JsonPrimitive(Prefs.DEF_LOW_SHOWS_VALUE),
            Prefs.KEY_CAPSULE_CENTERED to JsonPrimitive(Prefs.DEF_CAPSULE_CENTERED),
            Prefs.KEY_PERF_MARGIN to JsonPrimitive(Prefs.DEF_PERF_MARGIN),
        )
        require(added.keys.none { it in profile })
        return withoutProtocol + added
    }

    companion object {
        private const val FORMAT = "ColorDuo"
        private const val VERSION = 8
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

/* SPDX-License-Identifier: GPL-3.0-only */
package io.github.yixing233.hyperduo;

import java.util.HashSet;
import java.util.Collection;
import java.util.Set;

/** ROM-independent rules used by the ColorOS adapter. */
final class ColorOsPolicy {
    private ColorOsPolicy() {}

    // Verified with BatteryPropertiesRegistrar.getProperty(CURRENT_NOW), the OPLUS
    // BatteryService dump and the current_now node. Other builds keep the Android uA contract.
    private static final String ONEPLUS_FIRMWARE =
            "OnePlus/PJZ110/OP5D0DL1:17/CP2A.260605.016/V.487427a-2227f32-224bc4c:user/release-keys";
    private static final String OPPO_PMX_FIRMWARE =
            "OPPO/PMX110/OP659FL1:17/CP2A.260605.016/C.34208f1-dbc5d7-d921b4:user/release-keys";

    // #29: 67 matching framework/HAL sample pairs on this specific ColorOS build.
    private static final String GM1910_FIRMWARE =
            "OnePlus/GM1910/OnePlus7Pro:17/CP2A.260605.016/B.aa44f1_1b9f17a_1b7f6b9:user/release-keys";

    static boolean batteryReportsMilliamps(String fingerprint) {
        return ONEPLUS_FIRMWARE.equals(fingerprint) || OPPO_PMX_FIRMWARE.equals(fingerprint)
                || GM1910_FIRMWARE.equals(fingerprint);
    }

    // Issue #5: this firmware exposes 4474 mV in sysfs but broadcasts only 4 mV.
    static boolean batteryVoltageNodeReportsMillivolts(String fingerprint) {
        return OPPO_PMX_FIRMWARE.equals(fingerprint);
    }

    static int batteryCurrentMicroAmps(String fingerprint, int reported) {
        if (reported == Integer.MIN_VALUE || !batteryReportsMilliamps(fingerprint)) return reported;
        try {
            return Math.multiplyExact(reported, 1000);
        } catch (ArithmeticException overflow) {
            return Integer.MIN_VALUE;
        }
    }

    /** Oplus aging_ffc_data: version, series-cell count, reserved, debug cycles, cycles. */
    static int batterySeriesCells(String agingFfcData) {
        if (agingFfcData == null) return 0;
        String[] fields = agingFfcData.trim().split(",", -1);
        if (fields.length < 5 || (fields.length - 5) % 2 != 0) return 0;
        try {
            for (String field : fields) {
                Integer.parseInt(field.trim());
            }
            if (Integer.parseInt(fields[0].trim()) < 0 || Integer.parseInt(fields[4].trim()) < 0) return 0;
            if (Integer.parseInt(fields[2].trim()) != 0) return 0;
            int cells = Integer.parseInt(fields[1].trim());
            return cells == 1 || cells == 2 ? cells : 0;
        } catch (NumberFormatException malformed) {
            return 0;
        }
    }

    /** Only the reference OnePlus 13 firmware has a verified two-cell hardware fallback. */
    static int batterySeriesCells(String fingerprint, int detected) {
        if (detected == 1 || detected == 2) return detected;
        return ONEPLUS_FIRMWARE.equals(fingerprint) ? 2 : 0;
    }

    /** Do not multiply a pack voltage, a parallel pack or an unknown topology. */
    static int batteryPackVoltageMilliVolts(int reported, int seriesCells, int measuredPack) {
        if (seriesCells != 2 || reported <= 0 || reported > 5000) return reported;
        if (measuredPack > 5000 && measuredPack <= 10000) return measuredPack;
        return reported * 2;
    }

    // Experimental 0..4 scale. Require power and give it twice the weight of each
    // quality metric. Ignore unavailable/out-of-range values, including MAX_VALUE.
    static int measuredLevel(boolean nr, int rsrp, int rsrq, int sinr) {
        if (rsrp < (nr ? -156 : -140) || rsrp > (nr ? -31 : -43)) return -1;
        int sum = 2 * bars(rsrp, -120, -110, -100, -90);
        int weight = 2;
        if (rsrq >= (nr ? -43 : -34) && rsrq <= (nr ? 20 : 3)) {
            sum += bars(rsrq, -19, -15, -12, -9);
            weight++;
        }
        if (sinr >= (nr ? -23 : -20) && sinr <= (nr ? 40 : 30)) {
            sum += bars(sinr, -5, 0, 10, 20);
            weight++;
        }
        return Math.round((float) sum / weight);
    }

    private static int bars(int value, int poor, int fair, int good, int excellent) {
        return value >= excellent ? 4 : value >= good ? 3 : value >= fair ? 2 : value >= poor ? 1 : 0;
    }

    static int mobileLevel(int level, int numberOfLevels, boolean inService) {
        if (!inService) return 0;
        if (level < 0 || numberOfLevels < 2) return -1;
        return Math.round(Math.min(level, numberOfLevels - 1) * 4f / (numberOfLevels - 1));
    }

    /** Read the backing field first: OEM callers can inline a getter completely. */
    static Object nativeMember(Object owner, String fieldName, String getterName) {
        if (owner == null) return null;
        java.lang.reflect.Field field = Refl.field(owner.getClass(), fieldName);
        return field != null ? Refl.get(field, owner) : Refl.callByName(owner, getterName);
    }

    /** Native ColorOS labels are models, rather than CharSequences like the upstream input. */
    static String networkType(Object model) {
        if (model instanceof CharSequence) return model.toString();
        Object mapped = nativeMember(model, "networkTypeTextModel", "getNetworkTypeTextModel");
        if (mapped != null) model = mapped;
        Object text = nativeMember(model, "networkTypeText", "getNetworkTypeText");
        if (text instanceof CharSequence) return text.toString();
        if (text == null) text = model;
        Object prefix = nativeMember(text, "prefix", "getPrefix");
        Object suffix = nativeMember(text, "suffix", "getSuffix");
        String label = (prefix instanceof CharSequence ? prefix.toString() : "")
                + (suffix instanceof CharSequence ? suffix.toString() : "");
        if (!label.isEmpty()) return label;
        // ColorOS 15/16 expose NetworkTypeIconModel, without the OS17 text model.
        // Its name is a TelephonyIcons identifier, not arbitrary display/debug text.
        Object name = nativeMember(model, "name", "getName");
        if (!(name instanceof String)) return "";
        return switch ((String) name) {
            case "G", "E", "1X", "3G", "H", "H+", "4G", "4G+", "LTE", "LTE+",
                    "4G LTE", "4G LTE+", "5Ge", "5G", "5G+", "5GA" -> (String) name;
            // Keep ColorDuo's existing ColorOS 5GA alias independent of Android NR_ADVANCED.
            case "5G_PLUS_PLUS_6Rx" -> "5GA";
            // Internal QTI tiers and the pre-override group do not establish the displayed suffix.
            case "5GBasic", "5GBasic_6Rx", "5GSA", "5G_PLUS", "5GUWB", "5GUWB_6Rx",
                    "5G_PLUS_PLUS" -> "5G";
            default -> ""; // WFC, disabled data and unknown states fall back to telephony.
        };
    }

    // The UI flow can carry Icon.Resource.res or NetworkTypeIconModel.iconId.
    // Carrier overrides may change the drawable while retaining the original group name.
    static String networkDrawable(Object icon, java.util.function.IntFunction<String> resourceName) {
        if (icon == null || icon instanceof CharSequence) return "";
        Object id = nativeMember(icon, "res", "getRes");
        if (!(id instanceof Integer)) id = nativeMember(icon, "iconId", "getIconId");
        if (!(id instanceof Integer) || (Integer) id == 0) return "";
        try {
            return resourceName.apply((Integer) id);
        } catch (RuntimeException missingResource) {
            return "";
        }
    }

    static String drawableType(String name) {
        // Match complete RAT suffixes only. Unknown vendor assets retain the model fallback.
        if (name == null) return "";
        if (name.endsWith("_mobiledata")) name = name.substring(0, name.length() - "_mobiledata".length());
        if (name.endsWith("_3_5g") || name.endsWith("_3_5g_plus")) return "";
        if (name.endsWith("_5ga") || name.endsWith("_5g_a")) return "5GA";
        if (name.endsWith("_5g_plus") || name.endsWith("_5gplus")) return "5G+";
        if (name.endsWith("_5g")) return "5G";
        if (name.endsWith("_4g_plus") || name.endsWith("_4gplus")) return "4G+";
        if (name.endsWith("_4g")) return "4G";
        return "";
    }

    /** Android network/override constants, kept numeric so these rules run without Android. */
    static String radioType(int displayNetwork, int override, int data, int voice) {
        int network = data != 0 ? data : displayNetwork != 0 ? displayNetwork : voice;
        if (displayNetwork != 0 && (data == 0 || data == displayNetwork)) {
            // CarrierConfig maps NR states to display overrides, not a universal logo.
            // Only native text or a recognized drawable establishes the enhanced label.
            boolean lte = displayNetwork == 13 || displayNetwork == 19;
            if ((lte || displayNetwork == 20) && (override == 3 || override == 4 || override == 5))
                return "5G"; // NSA, legacy NSA mmWave, NR_ADVANCED
            if (lte && (override == 1 || override == 2)) return "4G+";
        }
        return switch (network) {
            case 1 -> "G";
            case 2 -> "E";
            case 3, 5, 6, 12, 17 -> "3G";
            case 4, 7 -> "1X";
            case 8, 9, 10 -> "H";
            case 15 -> "H+";
            case 13 -> "4G";
            case 19 -> "4G+";
            case 20 -> "5G";
            case 16 -> "G";
            default -> "";
        };
    }

    // NSA capability (display override 3) alone does not imply an active NR secondary cell.
    static String dataType(int data, Object nrState) {
        if (data == 13 || data == 19) return Integer.valueOf(3).equals(nrState) ? "5G" : "4G";
        return radioType(0, 0, data, 0);
    }

    static String chooseNetworkType(String rendered, String mapped, String wrapper,
                                    String cellular, String radio) {
        // Keep the original 5GA group priority below bound text. For ordinary vs plus,
        // the UI icon is more specific than the group it was derived from.
        if (rendered != null && !rendered.isEmpty()) return rendered;
        if ("5GA".equals(mapped)) return mapped;
        for (String label : new String[] {wrapper, cellular, mapped, radio}) {
            if (label != null && !label.isEmpty()) return label;
        }
        return "";
    }

    /** A cold repository must not suppress a working live connection or rendered Wi-Fi model. */
    static int wifiLevel(Boolean connected, int platformLevel, Boolean renderedConnected,
                         int renderedLevel, int repositoryLevel, boolean carrierMerged) {
        if (carrierMerged || Boolean.FALSE.equals(connected)) return -1;
        if (Boolean.FALSE.equals(renderedConnected) && !Boolean.TRUE.equals(connected)) return -1;
        if (validWifiLevel(renderedLevel)) return renderedLevel;
        if (validWifiLevel(repositoryLevel)) return repositoryLevel;
        return Boolean.TRUE.equals(connected) && validWifiLevel(platformLevel) ? platformLevel : -1;
    }

    private static boolean validWifiLevel(int level) { return level >= 0 && level <= 4; }

    static boolean wifiPresent(Boolean connected, int level, Boolean rendered, boolean carrierMerged) {
        if (carrierMerged) return false;
        if (connected != null) return connected;
        return level >= 0 || Boolean.TRUE.equals(rendered);
    }

    /** ColorOS strips InnerClass annotations, so getSimpleName() is not a reliable type test. */
    static int wifiModelLevel(Class<?> activeType, Object model) {
        if (activeType == null || !activeType.isInstance(model)) return -1;
        Object value;
        try {
            java.lang.reflect.Method getter = model.getClass().getMethod("getLevel");
            getter.setAccessible(true);
            value = getter.invoke(model);
        } catch (ReflectiveOperationException | RuntimeException missingGetter) {
            try {
                java.lang.reflect.Field field = model.getClass().getDeclaredField("level");
                field.setAccessible(true);
                value = field.get(model);
            } catch (ReflectiveOperationException | RuntimeException missingField) {
                return -1;
            }
        }
        int level = value instanceof Number ? ((Number) value).intValue() : -1;
        return validWifiLevel(level) ? level : -1;
    }

    /** Remembers only slots this adapter added; existing block lists belong to their owners. */
    static final class SlotOwnership {
        private final Set<String> added = new HashSet<>();

        boolean sync(Collection<String> nativeSlots, Set<String> requested) {
            boolean changed = false;
            for (String slot : new HashSet<>(added)) {
                if (!requested.contains(slot)) {
                    changed |= nativeSlots.remove(slot);
                    added.remove(slot);
                }
            }
            for (String slot : requested) {
                if (!nativeSlots.contains(slot) && nativeSlots.add(slot)) {
                    added.add(slot);
                    changed = true;
                }
            }
            return changed;
        }
    }
}

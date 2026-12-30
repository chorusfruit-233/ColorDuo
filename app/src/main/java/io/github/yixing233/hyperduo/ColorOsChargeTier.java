/* SPDX-License-Identifier: GPL-3.0-only */
package io.github.yixing233.hyperduo;

import java.util.Objects;

/** Select a user palette from the native status bar's charging decision. */
final class ColorOsChargeTier {
    interface Colors { Integer get(String name); }

    final ChargeSpeed speed;
    final String source;

    private ColorOsChargeTier(ChargeSpeed speed, String source) {
        this.speed = speed;
        this.source = source;
    }

    static ColorOsChargeTier resolve(boolean charging, Object charge, Object viewModel, Object battery,
                                     ColorOsChargeSpeed.Sample sample, Colors colors) {
        return resolve(charging, charge, viewModel, battery, sample, colors, false);
    }

    static ColorOsChargeTier resolve(boolean charging, Object charge, Object viewModel, Object battery,
                                     ColorOsChargeSpeed.Sample sample, Colors colors, boolean protocolFirst) {
        if (!charging) return new ColorOsChargeTier(ChargeSpeed.NORMAL, "inactive");

        if (sample == null) sample = ColorOsChargeSpeed.Sample.UNKNOWN;
        ChargeSpeed protocol = sample.speed;
        if (!Boolean.FALSE.equals(Refl.callByName(charge, "getCharging"))) {
            // Heat is a separate orange indication, never a flash charging tier.
            if (flag(charge, "getHeatStateActive")) return regular(charge, protocol, "heat");
            if (protocolFirst) {
                if (protocol != null) return new ColorOsChargeTier(protocol, "protocol");
                // Some devices deny access to protocol_type but expose protocol flags.
                if (flag(charge, "getSuperVoocCharging"))
                    return new ColorOsChargeTier(ChargeSpeed.SUPER, "protocol_flags");
                if (flag(charge, "getUfcsCharging") || flag(charge, "getVoocCharging")
                        || flag(charge, "getWirelessVoocCharging"))
                    return new ColorOsChargeTier(ChargeSpeed.FLASH, "protocol_flags");
                if (flag(charge, "getPdCharging") || flag(charge, "getPpsCharging"))
                    return new ColorOsChargeTier(ChargeSpeed.QUICK, "protocol_flags");
            }
            ChargeSpeed display = displayedSpeed(charge, viewModel, battery, colors);
            if (display == ChargeSpeed.NORMAL) return green(charge, sample, "system_color");
            if (display != null) return new ColorOsChargeTier(display, "system_color");

            if (charge != null) return modelTier(charge, sample);
        }
        return fallback(protocol);
    }

    private static ColorOsChargeTier modelTier(Object charge, ColorOsChargeSpeed.Sample sample) {
        // Hidden battery styles can skip the color update. Mirror the 15–17
        // ChargeStateModel rules only as fallback. This is chargerWattageOrigin,
        // not the instantaneous battery-side power shown by the module.
        Object special = Refl.callByName(charge, "getVoocSpecialColorShow");
        if (Boolean.FALSE.equals(special)) return green(charge, sample, "system_model");
        Object superVooc = Refl.callByName(charge, "getSuperVoocCharging");
        Object wireless = Refl.callByName(charge, "getWirelessVoocCharging");
        Object watts = Refl.callByName(charge, "getChargerWattage");
        if (Boolean.TRUE.equals(superVooc) && watts instanceof Integer && (Integer) watts > 0) {
            if ((Integer) watts >= 100) return new ColorOsChargeTier(ChargeSpeed.SUPER, "system_model");
            if ((Integer) watts >= 33) return new ColorOsChargeTier(ChargeSpeed.FLASH, "system_model");
        }
        if (Boolean.TRUE.equals(wireless)) return new ColorOsChargeTier(ChargeSpeed.FLASH, "wireless_vooc");
        if (Boolean.TRUE.equals(special) && superVooc instanceof Boolean && watts instanceof Integer)
            return green(charge, sample, "system_model");
        ChargeSpeed protocol = sample.speed;
        // Older/incomplete models may expose only a subset of the flags.
        if (Boolean.TRUE.equals(superVooc) && !(watts instanceof Integer)) return new ColorOsChargeTier(ChargeSpeed.SUPER, "native_flags");
        if (flag(charge, "getVoocCharging")) return new ColorOsChargeTier(ChargeSpeed.FLASH, "native_flags");
        if (protocol == null && flag(charge, "getUfcsCharging"))
            return new ColorOsChargeTier(ChargeSpeed.FLASH, "native_flags");
        if (protocol == null) return regular(charge, null, "native_flags");
        return fallback(protocol);
    }

    private static ColorOsChargeTier fallback(ChargeSpeed protocol) {
        return protocol == null ? new ColorOsChargeTier(ChargeSpeed.NORMAL, "fallback_normal")
                : new ColorOsChargeTier(protocol, "oplus_sysfs");
    }

    private static boolean flag(Object model, String getter) {
        return Boolean.TRUE.equals(Refl.callByName(model, getter));
    }

    // Green covers ordinary and quick charging. UFCS and VOOC share a FLASH
    // fallback, so distinguish them before discarding the protocol subtype.
    private static ColorOsChargeTier green(Object charge, ColorOsChargeSpeed.Sample sample, String source) {
        if (sample.subtype == ColorOsChargeSpeed.UFCS || flag(charge, "getUfcsCharging"))
            return new ColorOsChargeTier(ChargeSpeed.QUICK, source);
        return regular(charge, sample.speed, source);
    }

    private static ColorOsChargeTier regular(Object charge, ChargeSpeed protocol, String source) {
        boolean quick = protocol == ChargeSpeed.QUICK || flag(charge, "getFastCharging")
                || flag(charge, "getQuickCharging") || flag(charge, "getPdCharging")
                || flag(charge, "getPpsCharging");
        return new ColorOsChargeTier(quick ? ChargeSpeed.QUICK : ChargeSpeed.NORMAL, source);
    }

    private static ChargeSpeed displayedSpeed(Object charge, Object viewModel, Object battery, Colors colors) {
        // A newly negotiated StateFlow may precede this host's next color update.
        Object bound = ColorOsPolicy.nativeMember(viewModel, "chargeState", "getChargeState");
        if (bound != null && !Objects.equals(charge, bound)) return null;
        Object style = ColorOsPolicy.nativeMember(viewModel, "batteryStyle", "getBatteryStyle");
        if (Integer.valueOf(2).equals(Refl.callByName(style, "getIconStyle"))) return null;
        Object selected = bound == null ? null
                : ColorOsPolicy.nativeMember(viewModel, "chargeIconColor", "getChargeIconColor");
        // A late-attached meter may expose the rendered icon but no view model.
        if (selected == null && flag(battery, "getSpecialProgressColor"))
            selected = Refl.callByName(battery, "getProgressColor");
        if (!(selected instanceof Integer) || (Integer) selected == 0) return null;

        // These are resource names used by updateChargeColor, NOT protocol IDs.
        // Resolve the device's actual theme and decline ambiguous overlay colors.
        boolean purple = selected.equals(colors.get("battery_progress_bar_color_pps"));
        boolean blue = selected.equals(colors.get("battery_progress_bar_color_svooc1"));
        boolean green = selected.equals(colors.get("battery_progress_bar_color_vooc"));
        if ((purple ? 1 : 0) + (blue ? 1 : 0) + (green ? 1 : 0) != 1) return null;
        return purple ? ChargeSpeed.SUPER : blue ? ChargeSpeed.FLASH : ChargeSpeed.NORMAL;
    }
}

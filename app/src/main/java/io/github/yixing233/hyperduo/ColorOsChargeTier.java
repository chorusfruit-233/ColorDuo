/* SPDX-License-Identifier: GPL-3.0-only */
package io.github.yixing233.hyperduo;

/** The ring and bolt share a tier, each with its own user-selected palette. */
final class ColorOsChargeTier {
    static final ColorOsChargeTier INACTIVE = new ColorOsChargeTier(ChargeSpeed.NORMAL, "inactive");
    static final ColorOsChargeTier HEAT = new ColorOsChargeTier(ChargeSpeed.NORMAL, "heat");
    final ChargeSpeed speed;
    final String source;

    ColorOsChargeTier(ChargeSpeed speed, String source) {
        this.speed = speed;
        this.source = source;
    }

    static ColorOsChargeTier resolve(boolean charging, Object model, ColorOsChargeTier indication) {
        if (!charging) return INACTIVE;
        if (indication != null) return indication;

        // If the keyguard API is absent, use the flags set by SystemUI itself.
        // Wireless VOOC can set both wireless and super charging flags.
        if (model != null && !Boolean.FALSE.equals(Refl.callByName(model, "getCharging"))) {
            if (flag(model, "getHeatStateActive")) return HEAT;
            if (flag(model, "getWirelessVoocCharging")) return new ColorOsChargeTier(ChargeSpeed.FLASH, "system_model");
            if (flag(model, "getSuperVoocCharging")) return new ColorOsChargeTier(ChargeSpeed.SUPER, "system_model");
            if (flag(model, "getVoocCharging")) return new ColorOsChargeTier(ChargeSpeed.FLASH, "system_model");
            if (flag(model, "getFastCharging") || flag(model, "getQuickCharging"))
                return new ColorOsChargeTier(ChargeSpeed.QUICK, "system_model");
        }
        return new ColorOsChargeTier(ChargeSpeed.NORMAL, "fallback_normal");
    }

    private static boolean flag(Object model, String getter) {
        return Boolean.TRUE.equals(Refl.callByName(model, getter));
    }
}

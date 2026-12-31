/* SPDX-License-Identifier: GPL-3.0-only */
package io.github.yixing233.hyperduo;

import java.lang.reflect.Method;

/** Read the indication selected by ColorOS even when the keyguard isn't visible. */
final class ColorOsChargeIndicator {
    interface Strings { String get(String name); }

    final Method changed;
    private final Method getInstance, getChargeInfo;
    private volatile Object lastStatus;
    private volatile boolean dirty = true;
    // Shared by all meters on the main thread. Never retain a Context or translated strings.
    private long expires;
    private ColorOsChargeTier cached;

    ColorOsChargeIndicator(Class<?> controller, Class<?> status, Class<?> utils, Class<?> context) {
        changed = status == null ? null : Refl.method(controller, "fireAdditionalBatteryStateChanged", status);
        getInstance = Refl.method(controller, "getInstance");
        getChargeInfo = status == null ? null : Refl.method(utils, "getChargeInfo", context, boolean.class, status);
    }

    void updated(Object status) {
        // The controller mutates the same OplusAddBatteryStatus throughout a connection.
        lastStatus = status;
        dirty = true;
    }

    void invalidate() {
        lastStatus = null;
        dirty = true;
    }

    ColorOsChargeTier read(Object context, Strings strings, long now) {
        boolean changedSinceRead = dirty;
        if (!changedSinceRead && now < expires) return cached;
        dirty = false;
        Object status = lastStatus;
        if ((status == null || !changedSinceRead) && getInstance != null) {
            // Late attachment and module reload can happen mid-charge, before the next callback.
            Object controller = Refl.invoke(getInstance, getInstance.getDeclaringClass());
            Object current = ColorOsPolicy.nativeMember(controller, "oplusAddBatteryStatus", "getOplusAddBatteryStatus");
            if (current != null) status = current;
        }
        cached = readStatus(context, strings, status);
        // A missed or inlined callback must not pin the last indication indefinitely.
        expires = now + (cached == null || cached == ColorOsChargeTier.INACTIVE ? 1_000L : 15_000L);
        return cached;
    }

    private ColorOsChargeTier readStatus(Object context, Strings strings, Object status) {
        if (status == null) return null;
        if (Boolean.FALSE.equals(Refl.callByName(status, "isRealCharging"))) return ColorOsChargeTier.INACTIVE;
        if (Boolean.TRUE.equals(ColorOsPolicy.nativeMember(status, "isHeatStateActive", "isHeatStateActive")))
            return ColorOsChargeTier.HEAT;

        // On 15–17 the first component is the selected, unformatted resource template.
        // false requests the charging tip without the alternate accessory indication.
        if (getChargeInfo != null) {
            Object pair = Refl.invokeArgs(getChargeInfo, getChargeInfo.getDeclaringClass(),
                    new Object[] {context, false, status});
            Object key = ColorOsPolicy.nativeMember(pair, "first", "getFirst");
            ChargeSpeed selected = match(key, strings);
            if (selected != null) return new ColorOsChargeTier(selected, "system_indication");
        }

        // Missing or identical translations. Follow the same OplusAddBatteryStatus
        // branches as ChargeUtils. Wireless VOOC can also report isSuperVoocCharge.
        if (Boolean.TRUE.equals(Refl.callByName(status, "isWirelessVoocCharge")))
            return new ColorOsChargeTier(ChargeSpeed.FLASH, "system_status");
        if (Boolean.TRUE.equals(ColorOsPolicy.nativeMember(status, "isWirelessCharging", "isWirelessNormalCharge")))
            return new ColorOsChargeTier(ChargeSpeed.NORMAL, "system_status");
        if (Boolean.TRUE.equals(Refl.callByName(status, "isSuperVoocCharge")))
            return new ColorOsChargeTier(ChargeSpeed.SUPER, "system_status");
        // Remaining display cases of getChargeInfo on ColorOS 15–17.
        Object technology = Refl.callByName(status, "getChargerTechnology");
        if (Integer.valueOf(2).equals(technology)) return new ColorOsChargeTier(ChargeSpeed.FLASH, "system_status");
        if (Integer.valueOf(1).equals(technology)) return new ColorOsChargeTier(ChargeSpeed.QUICK, "system_status");
        return Integer.valueOf(0).equals(technology) ? new ColorOsChargeTier(ChargeSpeed.NORMAL, "system_status") : null;
    }

    private static ChargeSpeed match(Object key, Strings strings) {
        if (!(key instanceof String) || ((String) key).isEmpty()) return null;
        // Match the device's own resources in its active locale. No language-specific parsing.
        boolean normal = key.equals(strings.get("keyguard_charging_progress"))
                || key.equals(strings.get("keyguard_wireless_charging_progress"));
        boolean quick = key.equals(strings.get("keyguard_charging_progress_fastcharge"));
        boolean flash = key.equals(strings.get("keyguard_charging_progress_vooc"))
                || key.equals(strings.get("keyguard_charging_progress_airvooc"));
        boolean superFlash = key.equals(strings.get("keyguard_charging_progress_supervooc"))
                || key.equals(strings.get("keyguard_charging_progress_pps")); // UltraDart variant
        if ((normal ? 1 : 0) + (quick ? 1 : 0) + (flash ? 1 : 0) + (superFlash ? 1 : 0) != 1) return null;
        return superFlash ? ChargeSpeed.SUPER : flash ? ChargeSpeed.FLASH : quick ? ChargeSpeed.QUICK : ChargeSpeed.NORMAL;
    }
}

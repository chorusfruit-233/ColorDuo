/* SPDX-License-Identifier: GPL-3.0-only */
package io.github.yixing233.hyperduo;

import android.Manifest;
import android.content.Context;
import android.os.Build;
import android.provider.Settings;
import android.telephony.ServiceState;
import android.telephony.SubscriptionInfo;
import android.telephony.SubscriptionManager;
import android.telephony.TelephonyManager;
import androidx.annotation.RequiresPermission;
import java.util.ArrayList;
import java.util.List;

/** One bounded telephony snapshot shared by all status-bar, keyguard and QS hosts. */
final class ColorOsRadio {
    static final class Sample {
        final List<SubscriptionInfo> subscriptions;
        final int dataId;
        final int dataSlot;
        final DuoPolicy.Radio[] services;
        private final ServiceState[] registration;
        final DuoPolicy.Radio radio;
        final DuoPolicy.Radio reportedRadio;

        Sample(List<SubscriptionInfo> subscriptions, int dataId, int dataSlot,
               DuoPolicy.Radio[] services, DuoPolicy.Radio radio) {
            this(subscriptions, dataId, dataSlot, services, radio, radio, null);
        }

        private Sample(List<SubscriptionInfo> subscriptions, int dataId, int dataSlot,
                       DuoPolicy.Radio[] services, DuoPolicy.Radio radio, DuoPolicy.Radio reportedRadio,
                       ServiceState[] registration) {
            this.subscriptions = subscriptions;
            this.dataId = dataId;
            this.dataSlot = dataSlot;
            this.services = services;
            this.registration = registration;
            this.radio = radio;
            this.reportedRadio = reportedRadio;
        }

        Sample displayedAs(DuoPolicy.Radio displayed) {
            return new Sample(subscriptions, dataId, dataSlot, services, displayed, reportedRadio, registration);
        }

        // Reuse the existing WWAN snapshot. No extra per-host TelephonyManager calls.
        String dataType(int slot) {
            if (registration == null || slot < 0 || slot >= registration.length) return "";
            ServiceState state = registration[slot];
            Object rat = Refl.callByName(state, "getDataNetworkType");
            if (!(rat instanceof Integer data)) return "";
            Object nr = data == 13 || data == 19 ? Refl.callByName(state, "getNrState") : null;
            return ColorOsPolicy.dataType(data, nr);
        }

        String registrationKey() {
            int[] ids = {-1, -1};
            if (subscriptions != null) for (SubscriptionInfo info : subscriptions) {
                if (info != null && info.getSimSlotIndex() >= 0 && info.getSimSlotIndex() < ids.length) {
                    ids[info.getSimSlotIndex()] = info.getSubscriptionId();
                }
            }
            return dataId + ":" + ids[0] + ":" + ids[1];
        }
    }

    private long nextSample;
    private Sample latest = unknown();
    private final DuoPolicy.RadioStability stability = new DuoPolicy.RadioStability();

    synchronized Sample sample(Context context, long now) {
        if (now < nextSample) return latest;
        nextSample = now + 1000L;
        Sample reported = read(context);
        latest = reported.displayedAs(stability.filter(reported.radio, reported.registrationKey(),
                reported.subscriptions != null && !reported.subscriptions.isEmpty(), now));
        return latest;
    }

    private static Sample unknown() {
        return new Sample(null, -1, -1,
                new DuoPolicy.Radio[] {DuoPolicy.Radio.UNKNOWN, DuoPolicy.Radio.UNKNOWN}, DuoPolicy.Radio.UNKNOWN);
    }

    /** Missing access is unknown, distinct from a successful query returning no SIMs. */
    @RequiresPermission(value = Manifest.permission.READ_PHONE_STATE, conditional = true)
    static List<SubscriptionInfo> activeSubscriptions(Context host, SubscriptionManager manager) {
        if (!SystemUiPermissions.phoneState(host)) return null;
        try {
            return manager.getActiveSubscriptionInfoList();
        } catch (SecurityException denied) {
            return null;
        }
    }

    // Called only after a successful subscription read. Older releases may require
    // location access. On newer ones ask explicitly for a location-free snapshot.
    @RequiresPermission(allOf = {Manifest.permission.READ_PHONE_STATE,
            Manifest.permission.ACCESS_COARSE_LOCATION}, conditional = true)
    private static ServiceState serviceState(Context host, TelephonyManager line) {
        if (Build.VERSION.SDK_INT >= 33) {
            return line.getServiceState(TelephonyManager.INCLUDE_LOCATION_DATA_NONE);
        }
        if (!SystemUiPermissions.has(host, Manifest.permission.ACCESS_COARSE_LOCATION)
                && !SystemUiPermissions.has(host, Manifest.permission.ACCESS_FINE_LOCATION)) return null;
        return line.getServiceState();
    }

    private static Sample read(Context context) {
        try {
            if (Settings.Global.getInt(context.getContentResolver(), Settings.Global.AIRPLANE_MODE_ON, 0) != 0) {
                return new Sample(List.of(), -1, -1, unknown().services, DuoPolicy.Radio.AIRPLANE);
            }
            SubscriptionManager manager = context.getSystemService(SubscriptionManager.class);
            TelephonyManager telephony = context.getSystemService(TelephonyManager.class);
            if (manager == null || telephony == null) return unknown();
            List<SubscriptionInfo> active = activeSubscriptions(context, manager);
            if (active == null) return unknown();
            List<SubscriptionInfo> subscriptions = new ArrayList<>(active);
            int dataId = SubscriptionManager.getDefaultDataSubscriptionId();
            int dataSlot = -1;
            DuoPolicy.Radio[] services = unknown().services;
            ServiceState[] registration = new ServiceState[services.length];
            for (SubscriptionInfo info : subscriptions) {
                if (info == null) continue;
                int slot = info.getSimSlotIndex();
                if (slot < 0 || slot >= services.length) continue;
                if (info.getSubscriptionId() == dataId) dataSlot = slot;
                try {
                    ServiceState service = serviceState(context, telephony.createForSubscriptionId(info.getSubscriptionId()));
                    if (service != null) {
                        Object data = Refl.callByName(service, "getDataRegistrationState");
                        if (!(data instanceof Number)) data = Refl.callByName(service, "getDataRegState");
                        if (Integer.valueOf(0).equals(data)) registration[slot] = service;
                        Object emergency = Refl.callByName(service, "isEmergencyOnly");
                        services[slot] = DuoPolicy.service(service.getState(),
                                data instanceof Number ? ((Number) data).intValue() : -1,
                                emergency instanceof Boolean ? (Boolean) emergency : null, searching(service));
                    }
                } catch (RuntimeException unavailable) { /* preserve UNKNOWN for this line */ }
            }
            // During re-enable the default ID can still refer to an inactive subscription.
            // Resolve one real line so the host does not paint an unavailable cached ID.
            if (dataSlot < 0 && !subscriptions.isEmpty()) {
                for (SubscriptionInfo info : subscriptions) {
                    if (info == null) continue;
                    int slot = info.getSimSlotIndex();
                    if (slot < 0 || slot >= services.length) continue;
                    if (dataSlot < 0 || (services[dataSlot] != DuoPolicy.Radio.AVAILABLE
                            && services[slot] == DuoPolicy.Radio.AVAILABLE)) {
                        dataSlot = slot;
                        dataId = info.getSubscriptionId();
                    }
                }
            }
            Boolean present = subscriptions.isEmpty() ? simPresent(telephony) : Boolean.TRUE;
            DuoPolicy.Radio radio = DuoPolicy.radio(false, subscriptions.size(), present, dataSlot, services);
            return new Sample(subscriptions, dataId, dataSlot, services, radio, radio, registration);
        } catch (RuntimeException unavailable) {
            return unknown();
        }
    }

    private static Boolean searching(ServiceState state) {
        Object registrations = Refl.callByName(state, "getNetworkRegistrationInfoList");
        if (!(registrations instanceof Iterable<?>)) return null;
        Boolean known = null;
        for (Object info : (Iterable<?>) registrations) {
            Object transport = Refl.callByName(info, "getTransportType");
            // WWAN only; a Wi-Fi/IMS registration cannot mute cellular service.
            if (!(transport instanceof Number) || ((Number) transport).intValue() != 1) continue;
            Object value = Refl.callByName(info, "isNetworkSearching");
            if (!(value instanceof Boolean)) value = Refl.callByName(info, "isSearching");
            if (Boolean.TRUE.equals(value)) return Boolean.TRUE;
            if (Boolean.FALSE.equals(value)) known = Boolean.FALSE;
        }
        return known;
    }

    @SuppressWarnings("deprecation") // getPhoneCount is the only option on Android 10.
    private static Boolean simPresent(TelephonyManager telephony) {
        boolean unknown = false;
        int count = Build.VERSION.SDK_INT >= 30 ? telephony.getActiveModemCount() : telephony.getPhoneCount();
        int modems = Math.max(1, Math.min(2, count));
        for (int slot = 0; slot < modems; slot++) {
            int state = telephony.getSimState(slot);
            if (state == TelephonyManager.SIM_STATE_UNKNOWN) unknown = true;
            else if (state != TelephonyManager.SIM_STATE_ABSENT) return Boolean.TRUE;
        }
        return unknown ? null : Boolean.FALSE;
    }
}

/*
 * Copyright (C) 2026 yixing233 and HyperDuo contributors
 *
 * This file is part of HyperDuo, released under the GNU General Public
 * License v3.0. See the LICENSE file at the repository root, or
 * <https://www.gnu.org/licenses/gpl-3.0.html>.
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

package io.github.yixing233.hyperduo;

import android.content.BroadcastReceiver;
import android.content.Context;
import java.lang.ref.WeakReference;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

/**
 * Event-driven battery state for the status-bar performance readouts: the
 * charging power and the battery temperature.
 *
 * <p>Why the framework and not the filesystem: this module runs inside SystemUI
 * as {@code android.uid.systemui}, and every kernel-side route is closed to it.
 * {@code /sys/class/power_supply/battery/} refuses even a rooted shell, the
 * health HAL answers {@code FAILED_TRANSACTION} to {@code dumpsys
 * android.hardware.health.IHealth/default}, and {@code dumpsys battery} is a
 * shell tool rather than an API. What is left is the pair the platform itself
 * uses: the sticky {@code ACTION_BATTERY_CHANGED} broadcast for the temperature
 * and the voltage, and {@link BatteryManager} for the current.
 *
 * <p>Copied in shape from {@link WifiPresence}, for the same reasons: the
 * broadcast is sticky and cheap to re-read, a bounded low-frequency watchdog
 * recovers from a delivery the ROM dropped, and nothing here is ever called from
 * the per-frame drawing path.
 */
final class BatteryPresence {

    private static boolean registered;
    private static boolean watchdogStarted;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final long READOUT_INTERVAL_MILLIS = 3000L;
    private static final long POWER_HOLD_MILLIS = 2 * READOUT_INTERVAL_MILLIS;
    private static final long POWER_AWAITING_WAKE = -1L;
    // Main-thread display state. A zero plug type means there is no value to hold.
    private static int powerHoldPlug;
    private static long powerHoldUntil;
    private static long powerWokeAt = Long.MIN_VALUE;
    // ColorDuo reload lifecycle.
    static { ColorOsReload.watch(MAIN); }
    // End ColorDuo reload lifecycle.
    private static Runnable pendingRefresh;
    private static volatile WeakReference<Context> samplingContext = new WeakReference<>(null);
    private static long nextSampleAt,scheduledAt=-1,lastInterval;
    private static int lastDemand=-1;
    // Only the main thread inspects views. Workers consume the resulting demand flag.
    private static volatile boolean shadeVisible;

    private static boolean wantsPower(TrioAppearance a) {
        return a.perfPower || (shadeVisible && a.controlCenter.perfPower);
    }

    private static boolean wantsElectric(TrioAppearance a, int kind) {
        return shadeVisible && a.controlCenter.usesReading(kind);
    }

    private static final Runnable WATCHDOG=()->{scheduledAt=-1;refreshNow();};
    static void pause() {
        schedule(-1);
        nextSampleAt = 0;
        powerHoldPlug = 0;
        powerWokeAt = Long.MIN_VALUE;
    }
    private static void schedule(long at) {
        if(scheduledAt==at)return;
        MAIN.removeCallbacks(WATCHDOG);scheduledAt=at;
        if(at>=0)MAIN.postDelayed(WATCHDOG,Math.max(0,at-SystemClock.uptimeMillis()));
    }
    static void refreshNow() {
        if(ColorOsReload.retiring)return;
        if(Looper.myLooper()!=Looper.getMainLooper()){MAIN.post(BatteryPresence::refreshNow);return;}
        Context context = samplingContext.get();
        if(!PowerSampling.active(context)) {
            schedule(-1);nextSampleAt=0;lastDemand=-1;powerHoldPlug=0;
            shadeVisible = false;
            TrioState.sCentiAmps = TrioState.sCentiVolts = -1;
            if (ColorOsHooks.isInstalled()) {
                powerWokeAt = POWER_AWAITING_WAKE;
                clearDisplayedPower();
            }
            if(pendingRefresh!=null){MAIN.removeCallbacks(pendingRefresh);pendingRefresh=null;}
            return;
        }
        TrioAppearance a=TrioConfig.appearance();
        boolean show = a.controlCenter.independentReadings && ColorOsHooks.controlCenterVisible();
        if (show != shadeVisible) {
            shadeVisible = show;
            nextSampleAt = 0;
            if (!show) TrioState.sCentiAmps = TrioState.sCentiVolts = -1;
        }
        boolean power = wantsPower(a);
        boolean temp = a.perfTemp || (show && a.controlCenter.perfTemp);
        boolean amps = wantsElectric(a, Prefs.READING_CURRENT);
        boolean volts = wantsElectric(a, Prefs.READING_VOLTAGE);
        if (!power) {
            powerHoldPlug = 0;
            powerWokeAt = Long.MIN_VALUE;
        } else if (powerWokeAt == POWER_AWAITING_WAKE) {
            beginPowerWakeWindow();
        }
        boolean readouts = amps || volts || (power && TrioState.sChargingAttached)
                || (temp && (!a.perfTempChargingOnly || TrioState.sChargingAttached));
        long interval=readouts?READOUT_INTERVAL_MILLIS:15000L;
        int demand = (power ? 1 : 0) | (temp ? 2 : 0) | (a.perfTempChargingOnly ? 4 : 0)
                | (amps ? 8 : 0) | (volts ? 16 : 0);
        if(interval!=lastInterval||demand!=lastDemand){nextSampleAt=0;lastInterval=interval;lastDemand=demand;}
        long now=SystemClock.uptimeMillis();
        if(now>=nextSampleAt){nextSampleAt=now+interval;refresh(context);}
        schedule(nextSampleAt);
    }

    // Called on the main thread after an asynchronous charger cache miss. The
    // regular worker rechecks plug/status and the sample's age before publishing.
    static void onChargerReady() {
        Context context = samplingContext.get();
        TrioAppearance a = TrioConfig.appearance();
        if (PowerSampling.active(context) && (wantsPower(a) || wantsElectric(a, Prefs.READING_CURRENT)
                || wantsElectric(a, Prefs.READING_VOLTAGE))) refresh(context);
    }

    private BatteryPresence() {}

    static synchronized void start(Context supplied) {
        // ColorDuo reload lifecycle.
        if (ColorOsReload.retiring) return;
        // End ColorDuo reload lifecycle.
        final Context context = supplied.getApplicationContext();
        if (context == null) return;
        if (!watchdogStarted) {
            watchdogStarted=true;
            samplingContext = new WeakReference<>(context);
            PowerSampling.watch(context, BatteryPresence::refreshNow);
            MAIN.post(BatteryPresence::refreshNow);
        }
        if (registered) return;
        final IntentFilter filter = new IntentFilter(Intent.ACTION_BATTERY_CHANGED);
        filter.addAction(Intent.ACTION_USER_PRESENT);
        final BroadcastReceiver receiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context ignored, Intent intent) {
                if (Intent.ACTION_USER_PRESENT.equals(intent.getAction())) {
                    // The display can already be interactive on the lock screen.
                    if (ColorOsHooks.isInstalled() && PowerSampling.active(context)
                            && wantsPower(TrioConfig.appearance())) {
                        beginPowerWakeWindow();
                        nextSampleAt = 0;
                        refreshNow();
                    }
                    return;
                }
                // Re-read the sticky intent rather than trust this delivery's
                // extras: the two must not be able to disagree.
                refresh(context);
                scheduleRefresh(context);
            }
        };
        try {
            if (Build.VERSION.SDK_INT >= 33) {
                // BATTERY_CHANGED and USER_PRESENT are protected system broadcasts.
                context.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED);
            } else {
                context.registerReceiver(receiver, filter);
            }
            registered = true;
            // ColorDuo reload lifecycle.
            ColorOsReload.watch(context, receiver, filter);
            // End ColorDuo reload lifecycle.
            refresh(context);
        } catch (RuntimeException ignored) {
            // A ROM that refuses the registration leaves the readouts on their
            // "unknown" state rather than crashing SystemUI.
        }
    }

    // A broadcast can arrive before the charge counter and the current have both
    // settled, so the frame after it is re-read once. The same coalescer serves
    // a burst of deliveries.
    private static void scheduleRefresh(final Context context) {
        // ColorDuo reload lifecycle.
        if (ColorOsReload.retiring || !PowerSampling.active(context)) return;
        // End ColorDuo reload lifecycle.
        MAIN.post(new Runnable() {
            @Override public void run() {
                if(!PowerSampling.active(context))return;
                if (pendingRefresh != null) MAIN.removeCallbacks(pendingRefresh);
                pendingRefresh = new Runnable() {
                    @Override public void run() { pendingRefresh=null;nextSampleAt=0;refreshNow(); }
                };
                MAIN.postDelayed(pendingRefresh, 1000L);
            }
        });
    }

    private static void refresh(Context context) {
        // ColorDuo reload lifecycle.
        if (ColorOsReload.retiring) return;
        // End ColorDuo reload lifecycle.
        if(!TrioConfig.get().enabled)return;
        if (ColorOsHooks.dispatchBatteryRefresh(() -> refresh(context))) return;
        try {
            final Intent battery = context.registerReceiver(null,
                    new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            if (battery == null) {
                return;
            }
            final int plugged = battery.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0);
            final int status = battery.getIntExtra(BatteryManager.EXTRA_STATUS,
                    BatteryManager.BATTERY_STATUS_UNKNOWN);
            final int temperature = battery.getIntExtra(BatteryManager.EXTRA_TEMPERATURE,
                    Integer.MIN_VALUE);
            final int voltage = battery.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0);
            // "An external source is attached" is deliberately wider than
            // "status == charging": once the battery is full the platform flips
            // the status to FULL and stops pushing current, and a readout that
            // vanished at 100% would be at its most confusing exactly where a
            // user looks for it.
            final boolean attached = plugged != 0
                    || status == BatteryManager.BATTERY_STATUS_CHARGING
                    || status == BatteryManager.BATTERY_STATUS_FULL;
            // ColorOS readouts follow actual charging, not merely an attached cable.
            final boolean colorOs = ColorOsHooks.isInstalled();
            final boolean readoutActive = colorOs
                    ? ColorOsHooks.batteryStatus(status, plugged) : attached;
            final int whole = (temperature == Integer.MIN_VALUE)
                    ? TrioState.TEMP_UNKNOWN
                    : Math.round(temperature / 10f);
            TrioAppearance appearance=TrioConfig.appearance();
            boolean visible=PowerSampling.active(context);
            boolean powerWanted = visible && wantsPower(appearance) && readoutActive && (!colorOs || plugged != 0);
            boolean amps = visible && wantsElectric(appearance, Prefs.READING_CURRENT);
            boolean volts = visible && wantsElectric(appearance, Prefs.READING_VOLTAGE);
            long sampledAt = powerWanted && colorOs ? SystemClock.elapsedRealtime() : 0;
            int current = powerWanted || amps ? currentNow(context) : Integer.MIN_VALUE;
            int powerVoltage = voltage;
            // A single sample serves both surfaces, including the series-pack voltage correction.
            if ((powerWanted || amps || volts) && colorOs) {
                ColorOsBattery.Sample sample = ColorOsHooks.batterySample(current, voltage);
                current = sample.currentMicroAmps;
                powerVoltage = sample.voltageMilliVolts;
            }
            float watts = powerWanted ? wattsOf(current, powerVoltage) : TrioState.POWER_UNKNOWN;
            boolean tempWanted = visible && (appearance.perfTemp || (shadeVisible && appearance.controlCenter.perfTemp))
                    && (!appearance.perfTempChargingOnly || readoutActive);
            int centiAmps = amps && current != Integer.MIN_VALUE
                    ? (int) ((Math.abs((long) current) + 5000) / 10000) : -1;
            int centiVolts = volts && powerVoltage > 0 ? (powerVoltage + 5) / 10 : -1;
            publish(readoutActive, watts, tempWanted ? whole : TrioState.TEMP_UNKNOWN,
                    colorOs && powerWanted ? plugged : 0, sampledAt, centiAmps, centiVolts);
        } catch (RuntimeException ignored) {
            // Permissions/ROM differences must not crash SystemUI.
        }
    }

    /**
     * The battery current in microamperes, or {@link Integer#MIN_VALUE} when the
     * platform will not answer.
     */
    private static int currentNow(Context context) {
        try {
            final BatteryManager manager = context.getSystemService(BatteryManager.class);
            if (manager == null) {
                return Integer.MIN_VALUE;
            }
            return manager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW);
        } catch (RuntimeException ignored) {
            return Integer.MIN_VALUE;
        }
    }

    /**
     * The power going into the battery, in watts, from its own current and its
     * own voltage.
     *
     * <p>Deliberately the battery's side of the circuit rather than the
     * charger's negotiated limit: the negotiated figure is fixed for the whole
     * session and would sit there unchanged while the real power tapered away,
     * which is the opposite of what a performance readout is for.
     *
     * <p>The sign of {@code current_now} is not portable, so only its magnitude
     * is used. This platform answers with a <em>negative</em> current while the
     * battery is charging - measured at -204000 uA against 4008 mV with USB
     * powered, status charging and the charge counter rising - while other
     * platforms answer positive for the same situation. Reading the sign as
     * "discharging" therefore turned every real charging current into 0 and the
     * status bar sat on "0.0W" until a sampling glitch happened to land on a
     * positive value. The magnitude is the current actually flowing either way,
     * and the caller only draws it while something is attached.
     *
     * <p>Not being able to ask is a different answer, and it is
     * {@link TrioState#POWER_UNKNOWN} rather than 0. {@code getIntProperty}
     * answers {@code Integer.MIN_VALUE} when the platform does not implement the
     * property, and the voltage is absent on a device that does not report it;
     * folding either into 0 would put a "0.0W" next to the temperature that
     * claims a reading the platform never gave. A measured zero stays distinct
     * from an unavailable sample.
     */
    private static float wattsOf(int currentMicroAmps, int voltageMilliVolts) {
        if (currentMicroAmps == Integer.MIN_VALUE || voltageMilliVolts <= 0) {
            return TrioState.POWER_UNKNOWN;
        }
        return Math.abs(currentMicroAmps) * (voltageMilliVolts / 1000f) / 1000000f;
    }

    private static void clearDisplayedPower() {
        if (!Float.isNaN(TrioState.sChargePowerW)) {
            TrioState.sChargePowerW = TrioState.POWER_UNKNOWN;
            if (TrioState.sChargingAttached) TrioHooks.invalidateHosts();
        }
    }

    private static void beginPowerWakeWindow() {
        powerWokeAt = SystemClock.elapsedRealtime();
        if (Math.round(TrioState.sChargePowerW * 10f) == 0) clearDisplayedPower();
    }

    private static float displayedPower(float watts, int chargingPlug, long sampledAt) {
        if (chargingPlug == 0) {
            powerHoldPlug = 0;
            return watts;
        }
        // Ignore an in-flight sample from before sampling was resumed.
        if (powerWokeAt == POWER_AWAITING_WAKE || sampledAt < powerWokeAt) {
            return TrioState.sChargePowerW;
        }
        final long now = SystemClock.elapsedRealtime();
        // Follow the same rounding as the label. Reuse a recent reading when
        // available, or leave the power blank while the gauge wakes up.
        // Only a useful sample renews the deadline, even during broadcast bursts.
        if (Math.round(watts * 10f) > 0) {
            powerHoldPlug = chargingPlug;
            powerHoldUntil = now + POWER_HOLD_MILLIS;
            return watts;
        }
        if (chargingPlug == powerHoldPlug && now < powerHoldUntil) {
            return TrioState.sChargePowerW;
        }
        powerHoldPlug = 0;
        return now < powerWokeAt + POWER_HOLD_MILLIS ? TrioState.POWER_UNKNOWN : watts;
    }

    private static void publish(boolean attached, float watts, int temperature, int chargingPlug, long sampledAt, int amps, int volts) {
        if (ColorOsHooks.dispatchBatteryPublish(() -> publish(attached, watts, temperature, chargingPlug,
                sampledAt, amps, volts))) return;
        final boolean beforeAttached = TrioState.sChargingAttached;
        final TrioAppearance a = TrioConfig.appearance();
        final String before = TrioHooks.perfText(a);
        final String header = shadeVisible ? TrioHooks.perfText(a.controlCenter) : "";
        TrioState.sChargingAttached = attached;
        TrioState.sChargePowerW = displayedPower(watts, wantsPower(a) ? chargingPlug : 0, sampledAt);
        TrioState.sBatteryTempC = temperature;
        TrioState.sCentiAmps = shadeVisible ? amps : -1;
        TrioState.sCentiVolts = shadeVisible ? volts : -1;
        if (beforeAttached != attached || !before.equals(TrioHooks.perfText(a))
                || (shadeVisible && !header.equals(TrioHooks.perfText(a.controlCenter)))) {
            TrioHooks.invalidateHosts();
        }
    }
}

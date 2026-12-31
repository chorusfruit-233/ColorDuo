/* SPDX-License-Identifier: GPL-3.0-only */
package io.github.yixing233.hyperduo;

/** A configured candidate does not replace anything until it wins the current frame. */
public final class FrameOwnershipTest {
    private static int checks;
    private static void check(boolean ok, String message) {
        checks++;
        if (!ok) throw new AssertionError(message);
    }

    public static void main(String[] args) {
        for (int style : new int[]{Prefs.STYLE_RING, Prefs.STYLE_CAPSULE}) {
            TrioSettings s = TrioSettings.defaults();
            s.enabled = s.showBolt = s.showWifi = s.showValue = s.showMobile = s.showSim1 = true;
            s.trioStyle = style;
            s.typeHideOnWifi = s.duoMode = s.lowShowsValue = s.chargingShowsValue = false;
            s.mobileTypeMode = Prefs.MOBILE_TYPE_IN_RING;
            s.signalMode = Prefs.SIGNAL_IN_RING;
            s.ringZones = Prefs.decodeLayout("4,1,5|3|7|");
            TrioState v = new TrioState();
            v.level = 50;
            v.mobileService = DuoPolicy.Radio.AVAILABLE;
            v.wifiPresent = true;
            v.wifiLevel = 3;
            v.slotLevels = new int[]{4, -1};
            v.sims = 1;
            v.mobileType = "5G";
            TrioAppearance a = TrioAppearance.of(s);
            TrioRenderer.Ownership o = TrioRenderer.ownership(v, a);
            check(o.wifi && !o.type && !o.bolt, "Wi-Fi owns the slot at rest");
            check(o.value && o.mobile && !o.clock, "percentage and named SIM are drawn");
            v.charging = true;
            o = TrioRenderer.ownership(v, a);
            check(!o.wifi && !o.type && o.bolt, "charging displaces Wi-Fi");
            v.charging = false;
            v.chargingPaused = true;
            check(TrioRenderer.ownership(v, a).bolt, "bypass uses the charging layout");
            v.chargingPaused = false;
            v.wifiPresent = false;
            o = TrioRenderer.ownership(v, a);
            check(!o.wifi && o.type && !o.bolt, "network fallback");
            v.mobileService = DuoPolicy.Radio.REGISTERING;
            check(!TrioRenderer.ownership(v, a).type, "muted network has no label");
            s.ringZones = Prefs.decodeLayout("|4,3||");
            v.charging = true;
            o = TrioRenderer.ownership(v, TrioAppearance.of(s));
            check(!o.mobile && o.bolt && !o.value, "displaced percentage is returned");
            s.boltMode = Prefs.BOLT_NATIVE;
            o = TrioRenderer.ownership(v, TrioAppearance.of(s));
            check(!o.bolt && o.value, "system bolt with percentage");
            s.boltMode = Prefs.BOLT_COLOR;
            o = TrioRenderer.ownership(v, TrioAppearance.of(s));
            check(o.bolt && o.value, "intentional color-only hide");
            s.enabled = false;
            o = TrioRenderer.ownership(v, TrioAppearance.of(s));
            check(!o.bolt && !o.value && !o.mobile && !o.wifi && !o.type && !o.clock, "master off");
        }
        TrioSettings s = TrioSettings.defaults();
        s.enabled = s.showValue = s.showBolt = s.chargingShowsValue = true;
        s.trioStyle = Prefs.STYLE_RING;
        s.ringZones = Prefs.decodeLayout("|4||");
        TrioState state = new TrioState();
        state.level = 88;
        state.charging = true;
        TrioRenderer.Ownership o = TrioRenderer.ownership(state, TrioAppearance.of(s));
        check(o.value && !o.bolt, "center promotion releases the replaced bolt");
        s.inlineBolt = true;
        o = TrioRenderer.ownership(state, TrioAppearance.of(s));
        check(o.value && o.bolt, "inline fallback claims the bolt");
        System.out.println("Per-frame ownership: " + checks + " checks passed");
    }
}

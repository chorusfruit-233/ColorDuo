package io.github.yixing233.hyperduo;

import java.util.HashSet;
import java.util.Set;

/** Run with tests/coloros-policy.sh; no Android runtime or phone is needed. */
public final class ColorOsPolicyTest {
    public static void main(String[] args) {
        int missing = Integer.MAX_VALUE;
        equal(-1, ColorOsPolicy.measuredLevel(true, missing, -10, 15), "missing NR power");
        equal(-1, ColorOsPolicy.measuredLevel(false, -150, -10, 15), "invalid LTE power");
        equal(0, ColorOsPolicy.measuredLevel(true, -125, -20, -10), "weak NR");
        equal(4, ColorOsPolicy.measuredLevel(false, -90, -9, 20), "excellent LTE");
        equal(2, ColorOsPolicy.measuredLevel(true, -110, missing, missing), "power only");
        equal(2, ColorOsPolicy.measuredLevel(true, -90, -21, -10), "quality reduces bars");
        equal(3, ColorOsPolicy.measuredLevel(false, -90, missing, -10), "missing quality ignored");
        equal(4, ColorOsPolicy.mobileLevel(4, 5, true), "four-bar full service");
        equal(4, ColorOsPolicy.mobileLevel(5, 6, true), "five-bar full service");
        equal(2, ColorOsPolicy.mobileLevel(3, 6, true), "five-bar intermediate service");
        equal(4, ColorOsPolicy.mobileLevel(9, 6, true), "out-of-range native level");
        equal(0, ColorOsPolicy.mobileLevel(4, 5, false), "cached strength after service loss");
        equal(-1, ColorOsPolicy.mobileLevel(-1, 5, true), "unknown strength");
        equal(-1, ColorOsPolicy.mobileLevel(0, 1, true), "unknown scale");

        check(ColorOsPolicy.networkType(new NetworkTypeModel(new NetworkTypeText("5G", "A"))).equals("5GA"),
                "ColorOS network model joins the native prefix and suffix");
        check(ColorOsPolicy.networkType(new GetterNetworkModel()).equals("5GA"),
                "interface-backed network models resolve through public getters");
        check(ColorOsPolicy.networkType(new NetworkIconModel()).equals("5GA"),
                "pre-visibility network identity uses the same native mapping");
        check(ColorOsPolicy.networkType(new NetworkTypeModel(new NetworkTypeText("4G", "+"))).equals("4G+"),
                "native carrier suffix is preserved");
        check(ColorOsPolicy.networkType(new NetworkTypeModel(new NetworkTypeText("5G", null))).equals("5G"),
                "missing suffix does not print null");
        check(ColorOsPolicy.networkType("LTE").equals("LTE"), "plain text is accepted");
        check(ColorOsPolicy.networkType(new NetworkTypeText("5G", "+")).equals("5G+"),
                "a direct native text model is accepted without an extra wrapper");
        check(ColorOsPolicy.chooseNetworkType("", "", "", "", "5G").equals("5G"),
                "disconnected Wi-Fi and cold native flows still expose the registered RAT");
        check(ColorOsPolicy.chooseNetworkType("", "", "4G+", "3G", "4G").equals("4G+"),
                "empty binder text must not stop fallback through the wrapper flow");
        check(ColorOsPolicy.chooseNetworkType("5GA", "4G+", "", "", "5G").equals("5GA"),
                "preserve carrier-specific native display text ahead of generic telephony");
        check(ColorOsPolicy.drawableType("ic_3_5g_plus_mobiledata").isEmpty(), "3.5G is not NR");
        check(ColorOsPolicy.drawableType("ic_5g_e_mobiledata").isEmpty(), "5Ge is not NR");
        check(ColorOsPolicy.drawableType("ic_unknown").isEmpty(), "unknown drawable keeps fallback");
        check(ColorOsPolicy.dataType(19, null).equals("4G"), "LTE CA is LTE in data mode");
        check(ColorOsPolicy.dataType(3, 3).equals("3G"), "stale NR state cannot override UMTS");
        check(ColorOsPolicy.radioType(13, 3, 13, 0).equals("5G"), "NSA over LTE is 5G");
        check(ColorOsPolicy.radioType(13, 5, 13, 0).equals("5G"), "NSA advanced alone lacks branding");
        check(ColorOsPolicy.radioType(20, 5, 20, 0).equals("5G"), "SA advanced alone lacks branding");
        check(ColorOsPolicy.radioType(13, 1, 13, 0).equals("4G+"), "LTE CA stays LTE");
        check(ColorOsPolicy.radioType(20, 1, 20, 0).equals("5G"), "LTE override cannot demote NR");
        check(ColorOsPolicy.radioType(3, 5, 3, 0).equals("3G"), "invalid advanced override");
        check(ColorOsPolicy.drawableType("ic_5g_plus_plus_6rx_mobiledata").isEmpty(), "6Rx is not a 5GA logo");
        check(ColorOsPolicy.drawableType("ic_5g_a_mobiledata").equals("5GA"), "explicit 5G-A logo");
        check(ColorOsPolicy.radioType(13, 3, 3, 0).equals("3G"), "stale override cannot mask a RAT change");
        check(ColorOsPolicy.radioType(0, 0, 0, 13).equals("4G"), "voice registration when data is off");
        check(ColorOsPolicy.radioType(0, 0, 0, 0).isEmpty(), "unknown never fabricates service");
        check(ColorOsPolicy.networkType(new NetworkTypeModel(null)).isEmpty(), "explicit native clearing is retained");
        check(ColorOsPolicy.networkType(null).isEmpty(), "missing model clears the label");
        check(ColorOsPolicy.networkType(new Object()).isEmpty(), "unknown models do not print a debug toString");
        for (String label : new String[] {"LTE", "LTE+", "4G LTE", "4G+", "5Ge", "5GA"}) {
            check(label.equals(ColorOsPolicy.networkType(new LegacyIconModel(label))),
                    "OS15/16 native icon groups preserve their carrier label: " + label);
        }
        check("5G".equals(ColorOsPolicy.networkType(new LegacyIconModel("5GBasic_6Rx"))), "basic NR alias");
        for (String group : new String[] {"5G_PLUS", "5GUWB", "5GUWB_6Rx", "5G_PLUS_PLUS"}) {
            check("5G".equals(ColorOsPolicy.networkType(new LegacyIconModel(group))), "ambiguous group " + group);
        }
        check("5G+".equals(ColorOsPolicy.networkType(new LegacyIconModel("5G+"))), "literal plus label");
        check("5GA".equals(ColorOsPolicy.networkType(new LegacyIconModel("5G_PLUS_PLUS_6Rx"))), "advanced NR alias");
        check("5G".equals(ColorOsPolicy.chooseNetworkType("5G", "5GA", "", "", "")), "bound text wins");
        check("LTE+".equals(ColorOsPolicy.networkType(new GetterLegacyIcon())), "old icon group getter fallback");
        for (String hidden : new String[] {"Unknown", "DataDisabled", "NotDefaultData", "WFC", "CWF", "debug"}) {
            check(ColorOsPolicy.networkType(new LegacyIconModel(hidden)).isEmpty(), "non-RAT state is not a label");
        }
        FieldOnlyMobile inlined = new FieldOnlyMobile();
        check(ColorOsPolicy.nativeMember(inlined, "icon", "getIcon") == inlined.icon,
                "constructor observation can read a flow without any getter call");
        check(ColorOsPolicy.nativeMember(inlined, "networkTypeText", "getNetworkTypeText") == inlined.networkTypeText,
                "inlined network type getter retains the backing flow");

        equal(3, ColorOsPolicy.wifiLevel(true, 3, null, -1, -1, false),
                "connected Wi-Fi survives a cold Inactive repository (alpha1 regression)");
        equal(3, ColorOsPolicy.wifiLevel(true, 3, false, -1, -1, false),
                "reconnect overrides the previous disconnected rendering snapshot");
        equal(2, ColorOsPolicy.wifiLevel(true, 4, true, 2, 4, false),
                "the native rendered level takes precedence over cached repository strength");
        equal(-1, ColorOsPolicy.wifiLevel(false, 4, true, 4, 4, false),
                "turning off Wi-Fi clears stale connected models and cached RSSI");
        check(!ColorOsPolicy.wifiPresent(false, -1, true, false),
                "a stale rendered Active cannot keep hiding RAT text after platform disconnect");
        check(ColorOsPolicy.wifiPresent(true, -1, false, false),
                "a connected network hides RAT even before its strength arrives");
        equal(2, ColorOsPolicy.wifiLevel(null, -1, true, 2, -1, false),
                "native rendering works when framework queries are unavailable");
        equal(-1, ColorOsPolicy.wifiLevel(null, -1, false, -1, 4, false),
                "native disconnect beats a stale repository when the framework is unknown");
        equal(0, ColorOsPolicy.wifiLevel(true, 0, null, -1, -1, false),
                "zero is a valid connected signal level");
        equal(-1, ColorOsPolicy.wifiLevel(null, 3, null, -1, -1, false),
                "unknown connectivity does not claim Wi-Fi from an old RSSI reading alone");
        equal(-1, ColorOsPolicy.wifiLevel(true, 4, false, -1, -1, true),
                "carrier-merged Wi-Fi stays in the native cellular channel");
        equal(-1, ColorOsPolicy.wifiLevel(true, 8, null, -1, -1, false),
                "invalid levels leave the native icon available");
        WifiNetworkModel$Active stripped = new WifiNetworkModel$Active();
        check(!stripped.getClass().getSimpleName().equals("Active"),
                "fixture reproduces a binary nested name without InnerClass annotations");
        equal(3, ColorOsPolicy.wifiModelLevel(WifiNetworkModel$Active.class, stripped),
                "annotation-stripped Active model is recognized by its actual runtime type");
        equal(-1, ColorOsPolicy.wifiModelLevel(WifiNetworkModel$Active.class, new Unrelated$Active()),
                "an unrelated Active class must not claim the Wi-Fi icon");
        equal(2, ColorOsPolicy.wifiModelLevel(FieldOnlyActive.class, new FieldOnlyActive()),
                "a removed getter can fall back to the native model field");
        equal(-1, ColorOsPolicy.wifiModelLevel(null, stripped), "missing model type keeps native fallback");

        ColorOsPolicy.SlotOwnership owner = new ColorOsPolicy.SlotOwnership();
        Set<String> nativeSlots = new HashSet<>(Set.of("alarm_clock", "wifi"));
        check(owner.sync(nativeSlots, Set.of("wifi", "mobile", "stacked_mobile")), "enable changes slots");
        check(nativeSlots.containsAll(Set.of("alarm_clock", "wifi", "mobile", "stacked_mobile")), "merge slots");
        check(!owner.sync(nativeSlots, Set.of("wifi", "mobile", "stacked_mobile")), "repeat does not request layout");
        check(owner.sync(nativeSlots, Set.of("wifi")), "release mobile independently");
        check(nativeSlots.equals(Set.of("wifi", "alarm_clock")), "preserve pre-existing slots");
        check(!owner.sync(nativeSlots, Set.of()), "pre-existing wifi never became ours");
        nativeSlots.remove("wifi");
        check(owner.sync(nativeSlots, Set.of("wifi")), "claim wifi after other owner releases it");
        check(owner.sync(nativeSlots, Set.of()), "disable releases own wifi");
        check(nativeSlots.equals(Set.of("alarm_clock")), "disable retains unrelated system policy");
        check(!owner.sync(nativeSlots, Set.of()), "repeated disable is idempotent");
        java.util.List<String> legacySlots = new java.util.ArrayList<>(java.util.List.of("wifi", "alarm_clock"));
        ColorOsPolicy.SlotOwnership legacyOwner = new ColorOsPolicy.SlotOwnership();
        check(legacyOwner.sync(legacySlots, Set.of("wifi", "mobile")), "list-backed ignored slots accept handoff");
        check(!legacyOwner.sync(legacySlots, Set.of("wifi", "mobile")), "list-backed repeat does not duplicate");
        check(legacySlots.size() == 3, "pre-existing list entries are not duplicated");
        check(legacyOwner.sync(legacySlots, Set.of()), "list-backed ownership releases only our additions");
        check(legacySlots.equals(java.util.List.of("wifi", "alarm_clock")), "existing native policy survives release");
        ColorOsPolicy.SlotOwnership hdOwner = new ColorOsPolicy.SlotOwnership();
        Set<String> hdSlots = new HashSet<>(Set.of("alarm_clock"));
        check(hdOwner.sync(hdSlots, Set.of("volte")), "HD hide is registered before a native child exists");
        check(!hdOwner.sync(hdSlots, Set.of("volte")), "repeated HD hide is stable");
        check(hdOwner.sync(hdSlots, Set.of()), "HD switch off hands the native slot back immediately");
        check(hdSlots.equals(Set.of("alarm_clock")), "HD handoff preserves unrelated native slots");
        hdSlots.add("volte");
        check(!hdOwner.sync(hdSlots, Set.of("volte")), "an existing system HD block is not claimed");
        check(!hdOwner.sync(hdSlots, Set.of()) && hdSlots.contains("volte"),
                "HD handoff leaves a user's native hidden-HD setting intact");
        System.out.println("ColorOS network models, Wi-Fi resolution, signal normalization and slot restoration passed");
    }

    private static void equal(int expected, int actual, String message) {
        if (expected != actual) throw new AssertionError(message + ": " + actual + " != " + expected);
    }
    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
}

// Top-level classes containing '$' deliberately have no enclosing/inner-class metadata,
// matching the Active class in SystemUI 17.99.02. A normal nested test class would hide the bug.
final class WifiNetworkModel$Active {
    public int getLevel() { return 3; }
}
final class Unrelated$Active {
    public int getLevel() { return 4; }
}
final class FieldOnlyActive {
    public final int level = 2;
}
final class LegacyIconModel {
    public final String name;
    LegacyIconModel(String name) { this.name = name; }
}
final class GetterLegacyIcon {
    public String getName() { return "LTE+"; }
}
final class NetworkTypeModel {
    private final Object networkTypeText;
    NetworkTypeModel(Object networkTypeText) { this.networkTypeText = networkTypeText; }
}
final class NetworkTypeText {
    private final String prefix;
    private final String suffix;
    NetworkTypeText(String prefix, String suffix) { this.prefix = prefix; this.suffix = suffix; }
}
final class FieldOnlyMobile {
    final Object icon = new Object();
    final Object networkTypeText = new Object();
}
final class GetterNetworkModel {
    public Object getNetworkTypeText() { return new GetterNetworkTypeText(); }
}
final class GetterNetworkTypeText {
    public String getPrefix() { return "5G"; }
    public String getSuffix() { return "A"; }
}
final class NetworkIconModel {
    public Object getNetworkTypeTextModel() { return new GetterNetworkModel(); }
}

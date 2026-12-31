package io.github.yixing233.hyperduo;

import java.util.ArrayList;
import java.util.List;

/** Reference-layout relationships, with independent rows in the same shade window. */
public final class ColorOsLayoutTest {
    static final class Node {
        final String id;
        final boolean icons;
        Node parent;
        final List<Node> children = new ArrayList<>();
        Node(String id) { this(id, false); }
        Node(String id, boolean icons) { this.id = id; this.icons = icons; }
        Node add(Node child) { child.parent = this; children.add(child); return child; }
    }
    static final ColorOsLayout.Tree<Node> TREE = new ColorOsLayout.Tree<>() {
        public Node parent(Node node) { return node.parent; }
        public String id(Node node) { return node.id; }
        public int childCount(Node node) { return node.children.size(); }
        public Node childAt(Node node, int index) { return node.children.get(index); }
        public boolean isIconContainer(Node node) { return node.icons; }
    };
    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
    public static void main(String[] args) {
        Node window = new Node("shade_window");
        Node main = window.add(new Node("phone_status_bar")).add(new Node("system_icons"));
        Node mainIcons = main.add(new Node("statusIcons", true));
        Node mainMeter = main.add(new Node("battery"));
        Node keyguard = window.add(new Node("keyguard_header")).add(new Node("system_icons"));
        Node keyguardIcons = keyguard.add(new Node("statusIcons", true));
        Node keyguardMeter = keyguard.add(new Node("battery"));
        Node header = window.add(new Node("quick_settings_container")).add(new Node("header"));
        Node qs = header.add(new Node("quick_qs_status_icons"));
        Node qsIcons = qs.add(new Node("icons")).add(new Node("statusIcons", true));
        Node qsMeter = qs.add(new Node("batteryRemainingIcon"));
        check(ColorOsLayout.iconsFor(mainMeter, TREE) == mainIcons, "main uses its own icons");
        check(ColorOsLayout.iconsFor(keyguardMeter, TREE) == keyguardIcons, "lock screen uses its own icons");
        check(ColorOsLayout.iconsFor(qsMeter, TREE) == qsIcons, "QS finds the nested icons beside its battery");

        // OS 15–17 build a separate QS page beside the notification page. The root has no id.
        Node pager = window.add(new Node("panel_view_pager"));
        Node controls = pager.add(new Node("no-id"));
        Node container = controls.add(new Node("qs_container_area_layout"))
                .add(new Node("qs_status_bar_container_layout"));
        Node splitHeader = container.add(new Node("header"));
        Node splitMeter = splitHeader.add(new Node("quick_qs_status_icons")).add(new Node("batteryRemainingIcon"));
        check(ColorOsLayout.controlHeaderFor(splitMeter, TREE) == splitHeader, "separate QS header selected");
        Node replay = container.parent.add(new Node("separateqs_fake_status_layout"))
                .add(new Node("qs_fake_statusicon_container")).add(new Node("SystemIconFakeFrame"));
        Node combined = header.parent.add(new Node("qs_fake_status_layout"))
                .add(new Node("qs_fake_statusicon_container")).add(new Node("SystemIconFakeFrame"));
        check(ColorOsLayout.controlMirrorPanel(replay, TREE) == container.parent
                && ColorOsLayout.controlMirrorPanel(combined, TREE) == header.parent, "match the exact QS roots");
        check(!ColorOsLayout.inPanel(header, ColorOsLayout.controlMirrorPanel(replay, TREE), TREE),
                "a separate mirror may not render a combined header");
        for (String id : List.of("qs_keyguard_fake_statusicon_container", "simple_qs_fake_statusbar_icons_container",
                "qs_fake_pricacy_container", "qs_fake_clock_container")) {
            Node unrelated = replay.parent.parent.add(new Node(id)).add(new Node("frame"));
            check(ColorOsLayout.controlMirrorPanel(unrelated, TREE) == null, "ignore " + id);
        }
        Node notify = pager.add(new Node("notification_panel")).add(new Node("notification_container_parent"));
        Node other = notify.add(new Node("split_shade_status_bar")).add(new Node("rightLayout"))
                .add(new Node("quick_qs_status_icons")).add(new Node("batteryRemainingIcon"));
        check(ColorOsLayout.controlHeaderFor(other, TREE) == null, "split-shade notification row is independent");

        Node simple = notify.add(new Node("qs_frame")).add(new Node("simple_qs_footer"))
                .add(new Node("simple_qs_container")).add(new Node("header_container"))
                .add(new Node("header")).add(new Node("quick_qs_status_icons")).add(new Node("batteryRemainingIcon"));
        check(ColorOsLayout.controlHeaderFor(qsMeter, TREE) == header, "ColorOS control panel identified");
        for (Node n : List.of(simple, mainMeter, keyguardMeter))
            check(ColorOsLayout.controlHeaderFor(n, TREE) == null, "no alternate readings on another surface");

        // ColorOS moves a status row to a fake container during notification transitions.
        main.parent.children.remove(main);
        window.add(new Node("simple_qs_fake_statusbar_icons_container")).add(main);
        check(ColorOsLayout.iconsFor(mainMeter, TREE) == mainIcons,
                "a relocated row keeps working without a PhoneStatusBarView ancestor");
        Node orphan = window.add(new Node("unrelated_header")).add(new Node("battery"));
        check(ColorOsLayout.iconsFor(orphan, TREE) == null, "an unbound meter cannot steal another page's icons");
        Node nested = main.add(new Node("system_icons"));
        Node nestedIcons = nested.add(new Node("statusIcons", true));
        Node nestedMeter = nested.add(new Node("battery"));
        check(ColorOsLayout.iconsFor(mainMeter, TREE) == mainIcons, "outer row excludes nested surface");
        check(ColorOsLayout.iconsFor(nestedMeter, TREE) == nestedIcons, "nearest row wins");
        qs.add(new Node("another_icon_container", true));
        check(ColorOsLayout.iconsFor(qsMeter, TREE) == null, "ambiguous rows keep their native icons");
        qs.children.remove(qs.children.size() - 1);
        qs.children.remove(qsMeter);
        main.add(qsMeter);
        check(ColorOsLayout.iconsFor(qsMeter, TREE) == mainIcons, "reparenting resolves a fresh local owner");
        System.out.println("ColorOS main/keyguard/QS row isolation and reparenting passed");
    }
}

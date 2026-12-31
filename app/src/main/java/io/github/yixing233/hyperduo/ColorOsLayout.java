/* SPDX-License-Identifier: GPL-3.0-only */
package io.github.yixing233.hyperduo;

import java.util.ArrayList;
import java.util.List;

/** Resolves each meter's own icon row, including notification/QS headers and keyguard. */
final class ColorOsLayout {
    private ColorOsLayout() {}

    interface Tree<N> {
        N parent(N node);
        String id(N node);
        int childCount(N node);
        N childAt(N node, int index);
        boolean isIconContainer(N node);
    }

    private static boolean isRow(String id) {
        return "system_icons".equals(id) || "quick_qs_status_icons".equals(id);
    }

    static <N> N rowFor(N meter, Tree<N> tree) {
        for (N parent = tree.parent(meter); parent != null; parent = tree.parent(parent)) {
            if (isRow(tree.id(parent))) return parent;
        }
        return null;
    }

    /** Both panels include the same quick_status_bar_expanded_header on ColorOS 15–17. */
    static <N> N controlHeaderFor(N meter, Tree<N> tree) {
        N row = rowFor(meter, tree);
        if (row == null || !"quick_qs_status_icons".equals(tree.id(row))) return null;
        N header = null;
        for (N parent = tree.parent(row); parent != null; parent = tree.parent(parent)) {
            String id = tree.id(parent);
            if ("header".equals(id) && header == null) header = parent;
            // In separate mode the QS plugin inserts the header into the status bar
            // container at runtime. The qs_panel.xml ancestor is absent on this path.
            if ("qs_status_bar_container_layout".equals(id)) return header != null ? header : parent;
            if ("quick_settings_container".equals(id)) return header;
            if ("simple_qs_footer".equals(id) || "header_container".equals(id)
                    || "split_shade_status_bar".equals(id) || "keyguard_header".equals(id)
                    || "status_bar".equals(id)) return null;
        }
        return null;
    }

    /** The early QS icons and the real header are siblings, never use their shared window. */
    static <N> N controlMirrorPanel(N frame, Tree<N> tree) {
        N icons = tree.parent(frame);
        if (icons == null || !"qs_fake_statusicon_container".equals(tree.id(icons))) return null;
        for (N parent = tree.parent(icons); parent != null; parent = tree.parent(parent)) {
            String id = tree.id(parent);
            if ("qs_container_area_layout".equals(id) || "quick_settings_container".equals(id)) return parent;
            if ("simple_qs_footer".equals(id) || "panel_view_pager".equals(id)) break;
        }
        return null;
    }

    /** The pager and notification page share a window. Match the specific QS page by identity. */
    static <N> boolean inPanel(N header, N panel, Tree<N> tree) {
        for (N current = header; current != null; current = tree.parent(current)) {
            if (current == panel) return true;
        }
        return false;
    }

    static <N> N iconsFor(N meter, Tree<N> tree) {
        N row = rowFor(meter, tree);
        if (row == null) return null;
        List<N> found = new ArrayList<>(2);
        collect(row, row, meter, tree, found);
        // An ambiguous row must not hide another surface's icons.
        return found.size() == 1 ? found.get(0) : null;
    }

    private static <N> void collect(N node, N row, N meter, Tree<N> tree, List<N> found) {
        if (node == meter || found.size() > 1) return;
        if (node != row && isRow(tree.id(node))) return;
        if (tree.isIconContainer(node)) {
            found.add(node);
            return;
        }
        for (int i = 0; i < tree.childCount(node); i++) {
            collect(tree.childAt(node, i), row, meter, tree, found);
        }
    }
}

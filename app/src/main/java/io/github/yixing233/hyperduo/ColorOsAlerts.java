/* SPDX-License-Identifier: GPL-3.0-only */
package io.github.yixing233.hyperduo;

import android.graphics.Rect;

import java.util.List;

/** Screen-space exclusion published by Oplus HiddenIconDispatcherImpl on ColorOS 15–17. */
final class ColorOsAlerts {
    private ColorOsAlerts() {}

    static final int HOME = 1, KEYGUARD = 2;
    private static volatile Area home = Area.EMPTY, keyguard = Area.EMPTY;

    static Area area(int location) {
        return location == HOME ? home : location == KEYGUARD ? keyguard : Area.EMPTY;
    }

    static boolean active() { return home != Area.EMPTY || keyguard != Area.EMPTY; }

    static boolean update(Object location, Object areas) {
        if (!(location instanceof Enum<?>)) return false;
        String name = ((Enum<?>) location).name();
        int target = "HOME".equals(name) ? HOME : "KEYGUARD".equals(name) ? KEYGUARD : 0;
        if (target == 0 || (areas != null && !(areas instanceof List<?>))) return false;
        // Snapshot primitive coordinates. The plugin reuses its list and Rect objects.
        int left = Integer.MAX_VALUE, right = 0;
        if (areas != null) for (Object item : (List<?>) areas) {
            if (!(item instanceof Rect)) continue;
            Rect rect = (Rect) item;
            if (rect.left < 0 || rect.right <= rect.left || rect.bottom <= rect.top) continue;
            left = Math.min(left, rect.left);
            right = Math.max(right, rect.right);
        }
        return replace(target, right > left ? new Area(left, right) : Area.EMPTY);
    }

    private static synchronized boolean replace(int location, Area next) {
        Area previous = area(location);
        if (previous.left == next.left && previous.right == next.right) return false;
        if (location == HOME) home = next;
        else keyguard = next;
        return true;
    }

    static int[] snapshot() {
        Area h = home, k = keyguard;
        return new int[] {h.left, h.right, k.left, k.right};
    }

    static void restore(Object snapshot) {
        if (!(snapshot instanceof int[]) || ((int[]) snapshot).length != 4) return;
        int[] a = (int[]) snapshot;
        replace(HOME, a[1] > a[0] ? new Area(a[0], a[1]) : Area.EMPTY);
        replace(KEYGUARD, a[3] > a[2] ? new Area(a[2], a[3]) : Area.EMPTY);
    }

    static final class Area {
        static final Area EMPTY = new Area(0, 0);
        final int left, right;
        private Area(int left, int right) { this.left = left; this.right = right; }

        /** Available width measured inwards from the physical end of an end-aligned child. */
        int room(int windowWidth, int end, boolean rtl, int gap) {
            // The firmware publishes centered rectangles. Ignore stale portrait data on rotation.
            if (this == EMPTY || windowWidth <= 0 || end < 0 || end > windowWidth
                    || Math.abs((long) left + right - windowWidth) > 2L * gap + 2)
                return Integer.MAX_VALUE;
            return Math.max(0, (rtl ? left - end : end - right) - gap);
        }
    }
}

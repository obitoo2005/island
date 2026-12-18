package dev.island.fixture;

import android.accessibilityservice.AccessibilityServiceInfo;
import android.app.UiAutomation;
import android.graphics.Rect;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;

/**
 * Emulator diagnostic. Lists every window that accessibility reports, with its type, whether it is
 * active or focused, its bounds, whether its root can be read, and whether the given text is in
 * it. The check runs it, through IslandSmoke with the windowText argument, when uiautomator can
 * only return a null root, to show which window is the cause. It reads only the emulator's own
 * test screens.
 */
final class WindowText {
    private WindowText() {}

    // Test APK only. Export exactly the fields used by the host assertions and tap helper.
    private static void append(StringBuilder xml, AccessibilityNodeInfo node, int depth) {
        if (node == null || depth > 60 || xml.length() > 200000) return;
        Rect r = new Rect();
        node.getBoundsInScreen(r);
        if (!node.isPassword() && node.isVisibleToUser() && !r.isEmpty()) {
            xml.append("<node text=\"").append(escape(node.getText()))
                    .append("\" resource-id=\"").append(escape(node.getViewIdResourceName()))
                    .append("\" content-desc=\"").append(escape(node.getContentDescription()))
                    .append("\" class=\"").append(escape(node.getClassName()))
                    .append("\" bounds=\"[").append(r.left).append(',').append(r.top)
                    .append("][").append(r.right).append(',').append(r.bottom).append("]\"/>");
        }
        for (int i = 0; i < node.getChildCount(); i++) append(xml, node.getChild(i), depth + 1);
    }

    private static String escape(CharSequence value) {
        return value == null ? "" : android.text.TextUtils.htmlEncode(value.toString().replace('\n', ' ').replace('\r', ' '));
    }

    static String list(UiAutomation ui, String find) {
        StringBuilder text = new StringBuilder();
        try {
            AccessibilityServiceInfo info = ui.getServiceInfo();
            info.flags |= AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS | AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS;
            ui.setServiceInfo(info);
            try {
                ui.waitForIdle(300, 2_000);
            } catch (java.util.concurrent.TimeoutException busy) {
                text.append("screen still changing\n");
            }
            text.append("rootInActiveWindow=").append(ui.getRootInActiveWindow() == null ? "null" : "present").append('\n');
            Rect bounds = new Rect();
            boolean found = false;
            for (AccessibilityWindowInfo window : ui.getWindows()) {
                window.getBoundsInScreen(bounds);
                AccessibilityNodeInfo root = window.getRoot();
                if ("@xml".equals(find)) {
                    if (root != null && (window.isFocused() || window.isActive())
                            && window.getType() == AccessibilityWindowInfo.TYPE_APPLICATION
                            && "dev.island.astra".contentEquals(String.valueOf(root.getPackageName()))) {
                        StringBuilder xml = new StringBuilder("<hierarchy>");
                        append(xml, root, 0);
                        return "\n" + xml.append("</hierarchy>") + "\n";
                    }
                    continue;
                }
                boolean has = root != null && !find.isEmpty() && !root.findAccessibilityNodeInfosByText(find).isEmpty();
                found |= has;
                text.append("window id=").append(window.getId()).append(" type=").append(window.getType())
                        .append(" layer=").append(window.getLayer()).append(" active=").append(window.isActive())
                        .append(" focused=").append(window.isFocused()).append(" bounds=").append(bounds.toShortString())
                        .append(" title=").append(window.getTitle()).append(" root=").append(root == null ? "null"
                                : root.getPackageName()).append(has ? " contains-text" : "").append('\n');
            }
            text.append("found=").append(found).append('\n');
        } catch (RuntimeException failed) {
            text.append("failed: ").append(failed.getClass().getSimpleName()).append('\n');
        }
        return text.toString();
    }
}

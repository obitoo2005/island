package dev.island.fixture;

import android.accessibilityservice.AccessibilityServiceInfo;
import android.app.Instrumentation;
import android.app.UiAutomation;
import android.graphics.Rect;
import android.os.Bundle;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;

/**
 * Emulator diagnostic. Lists every window that accessibility reports, with its type, whether it is
 * active or focused, its bounds, whether its root can be read, and whether the given text is in
 * it. The check runs it when uiautomator can only return a null root, to show which window is the
 * cause. It reads only the emulator's own test screens.
 */
public final class WindowText extends Instrumentation {
    private String find = "";

    @Override public void onCreate(Bundle arguments) {
        if (arguments != null && arguments.getString("find") != null) find = arguments.getString("find");
        start();
    }

    @Override public void onStart() {
        Bundle out = new Bundle();
        StringBuilder text = new StringBuilder();
        try {
            UiAutomation ui = getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES);
            AccessibilityServiceInfo info = ui.getServiceInfo();
            info.flags |= AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS;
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
        out.putString(Instrumentation.REPORT_KEY_STREAMRESULT, text.toString());
        finish(0, out);
    }
}

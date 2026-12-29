package com.afran.voicecontrol;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.graphics.Path;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

import java.util.List;

public class ControlAccessibilityService extends AccessibilityService {

    private static ControlAccessibilityService instance;

    public static ControlAccessibilityService get() {
        return instance;
    }

    public static boolean isRunning() {
        return instance != null;
    }

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        instance = this;
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        // We only need global actions + gestures, no event handling.
    }

    @Override
    public void onInterrupt() {
    }

    @Override
    public void onDestroy() {
        if (instance == this) instance = null;
        super.onDestroy();
    }

    @Override
    public boolean onUnbind(android.content.Intent intent) {
        instance = null;
        return super.onUnbind(intent);
    }

    public boolean goHome() {
        return performGlobalAction(GLOBAL_ACTION_HOME);
    }

    public boolean goBack() {
        return performGlobalAction(GLOBAL_ACTION_BACK);
    }

    public boolean openRecents() {
        return performGlobalAction(GLOBAL_ACTION_RECENTS);
    }

    public boolean openNotifications() {
        return performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS);
    }

    public boolean takeScreenshot() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            return performGlobalAction(GLOBAL_ACTION_TAKE_SCREENSHOT);
        }
        return false;
    }

    public boolean lockScreen() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            return performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN);
        }
        return false;
    }

    /** Swipe vertically. direction: +1 = scroll down (finger moves up), -1 = scroll up. */
    public boolean swipeVertical(int direction) {
        DisplayMetrics dm = getResources().getDisplayMetrics();
        float x = dm.widthPixels / 2f;
        float yStart = direction > 0 ? dm.heightPixels * 0.75f : dm.heightPixels * 0.25f;
        float yEnd = direction > 0 ? dm.heightPixels * 0.25f : dm.heightPixels * 0.75f;
        return swipe(x, yStart, x, yEnd);
    }

    /** Swipe horizontally. direction: +1 = next (finger moves left), -1 = previous. */
    public boolean swipeHorizontal(int direction) {
        DisplayMetrics dm = getResources().getDisplayMetrics();
        float y = dm.heightPixels / 2f;
        float xStart = direction > 0 ? dm.widthPixels * 0.85f : dm.widthPixels * 0.15f;
        float xEnd = direction > 0 ? dm.widthPixels * 0.15f : dm.widthPixels * 0.85f;
        return swipe(xStart, y, xEnd, y);
    }

    public boolean tapCenter() {
        DisplayMetrics dm = getResources().getDisplayMetrics();
        return swipe(dm.widthPixels / 2f, dm.heightPixels / 2f,
                dm.widthPixels / 2f, dm.heightPixels / 2f, 60);
    }

    /**
     * After we open a WhatsApp chat with the message pre-filled, keep looking
     * for WhatsApp's Send button for a few seconds and tap it automatically.
     */
    public void scheduleWhatsAppAutoSend(String expectedText) {
        scheduleAutoSend(expectedText);
    }

    /** Generic: after opening a chat/compose screen with text pre-filled,
     *  find and tap the Send button (WhatsApp, Gmail). */
    private final Handler autoSendHandler = new Handler(Looper.getMainLooper());
    private Runnable autoSendTask;

    public void scheduleAutoSend(String expectedText) {
        scheduleAutoSend(expectedText, null);
    }

    /** expectedKind: "whatsapp" / "gmail" / "sms" — Send is only tapped
     *  inside that app, never in another app's draft. */
    public void scheduleAutoSend(String expectedText, String expectedKind) {
        if (autoSendTask != null) autoSendHandler.removeCallbacks(autoSendTask);
        Handler handler = autoSendHandler;
        final int[] attempts = {0};
        Runnable[] task = new Runnable[1];
        task[0] = () -> {
            attempts[0]++;
            if (clickSendButton(expectedText, expectedKind)) return;
            if (attempts[0] < 12) handler.postDelayed(task[0], 500);
        };
        autoSendTask = task[0];
        handler.postDelayed(task[0], 1200);
    }

    private boolean clickSendButton(String expectedText, String expectedKind) {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return false;
        String pkg = String.valueOf(root.getPackageName());
        if (expectedKind != null) {
            boolean kindOk;
            switch (expectedKind) {
                case "whatsapp":
                    kindOk = pkg.equals("com.whatsapp") || pkg.equals("com.whatsapp.w4b");
                    break;
                case "gmail":
                    kindOk = pkg.equals("com.google.android.gm");
                    break;
                case "sms":
                    kindOk = pkg.contains("messaging") || pkg.equals("com.android.mms");
                    break;
                default:
                    kindOk = true;
            }
            if (!kindOk) return false;
        }
        String sendId;
        if (pkg.equals("com.whatsapp") || pkg.equals("com.whatsapp.w4b")) {
            sendId = pkg + ":id/send";
        } else if (pkg.equals("com.google.android.gm")) {
            sendId = "com.google.android.gm:id/send";
        } else if (pkg.equals("com.google.android.apps.messaging")
                || pkg.equals("com.samsung.android.messaging")
                || pkg.equals("com.android.mms")) {
            sendId = pkg + ":id/send_message_button";
        } else {
            return false;
        }
        // Safety: only click if our prefilled message is actually on screen,
        // so a draft in another chat is never sent by mistake.
        if (expectedText != null && !expectedText.isEmpty()
                && !editableFieldHasText(root, expectedText.trim())) {
            return false;
        }
        List<AccessibilityNodeInfo> byId =
                root.findAccessibilityNodeInfosByViewId(sendId);
        for (AccessibilityNodeInfo node : byId) {
            if (node.isClickable() && node.isEnabled()) {
                return node.performAction(AccessibilityNodeInfo.ACTION_CLICK);
            }
        }
        // Fallback: content description "Send" (or Bangla "পাঠান")
        return clickByDescription(root, "Send") || clickByDescription(root, "পাঠান");
    }

    /** The prefilled message must be the exact text of an editable field,
     *  so old chat history containing the same words never triggers Send. */
    private boolean editableFieldHasText(AccessibilityNodeInfo node, String needle) {
        if (node == null) return false;
        if (node.isEditable()) {
            CharSequence text = node.getText();
            if (text != null && text.toString().trim().equals(needle)) return true;
        }
        for (int i = 0; i < node.getChildCount(); i++) {
            if (editableFieldHasText(node.getChild(i), needle)) return true;
        }
        return false;
    }

    private boolean clickByDescription(AccessibilityNodeInfo node, String desc) {
        if (node == null) return false;
        CharSequence cd = node.getContentDescription();
        if (cd != null && desc.equalsIgnoreCase(cd.toString().trim())
                && node.isClickable() && node.isEnabled()) {
            return node.performAction(AccessibilityNodeInfo.ACTION_CLICK);
        }
        for (int i = 0; i < node.getChildCount(); i++) {
            if (clickByDescription(node.getChild(i), desc)) return true;
        }
        return false;
    }

    /** Type text into the currently focused text field (keyboard access). */
    public boolean typeText(String text, boolean append) {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return false;
        AccessibilityNodeInfo focused = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
        if (focused == null || !focused.isEditable()) return false;
        String newText = text;
        if (append) {
            CharSequence current = focused.getText();
            if (current != null && current.length() > 0
                    && !current.toString().equals(String.valueOf(focused.getHintText()))) {
                newText = current + " " + text;
            }
        }
        android.os.Bundle args = new android.os.Bundle();
        args.putCharSequence(
                AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, newText);
        return focused.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args);
    }

    public boolean clearFocusedField() {
        return typeText("", false);
    }

    private boolean swipe(float x1, float y1, float x2, float y2) {
        return swipe(x1, y1, x2, y2, 300);
    }

    private boolean swipe(float x1, float y1, float x2, float y2, long durationMs) {
        Path path = new Path();
        path.moveTo(x1, y1);
        path.lineTo(x2, y2);
        GestureDescription gesture = new GestureDescription.Builder()
                .addStroke(new GestureDescription.StrokeDescription(path, 0, durationMs))
                .build();
        return dispatchGesture(gesture, null, null);
    }
}

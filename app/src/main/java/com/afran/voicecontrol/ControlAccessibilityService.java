package com.afran.voicecontrol;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.graphics.Bitmap;
import android.graphics.Path;
import android.graphics.Rect;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.Base64;
import android.util.DisplayMetrics;
import android.view.Display;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

import java.io.ByteArrayOutputStream;
import java.util.List;
import java.util.concurrent.Executors;

public class ControlAccessibilityService extends AccessibilityService {

    private static ControlAccessibilityService instance;

    private static final java.util.concurrent.ExecutorService SHOT_EXECUTOR =
            Executors.newSingleThreadExecutor();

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

    // ---------- Screen AI (Joyride-style screen control, own engine) ----------

    /** Tap at normalized 0..1000 coordinates (as the AI returns them). */
    public boolean tapAt1000(int x1000, int y1000) {
        DisplayMetrics dm = getResources().getDisplayMetrics();
        float x = clamp1000(x1000) / 1000f * dm.widthPixels;
        float y = clamp1000(y1000) / 1000f * dm.heightPixels;
        return swipe(x, y, x, y, 70);
    }

    public boolean longPressAt1000(int x1000, int y1000) {
        DisplayMetrics dm = getResources().getDisplayMetrics();
        float x = clamp1000(x1000) / 1000f * dm.widthPixels;
        float y = clamp1000(y1000) / 1000f * dm.heightPixels;
        return swipe(x, y, x, y, 650);
    }

    public boolean swipe1000(int x1, int y1, int x2, int y2) {
        DisplayMetrics dm = getResources().getDisplayMetrics();
        return swipe(clamp1000(x1) / 1000f * dm.widthPixels,
                clamp1000(y1) / 1000f * dm.heightPixels,
                clamp1000(x2) / 1000f * dm.widthPixels,
                clamp1000(y2) / 1000f * dm.heightPixels, 350);
    }

    private static int clamp1000(int v) {
        return Math.max(0, Math.min(1000, v));
    }

    public String foregroundPackage() {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        return root == null ? "" : String.valueOf(root.getPackageName());
    }

    public static class ScreenDump {
        public String pkg = "";
        public String elements = "";
        public boolean hasPasswordField = false;
    }

    /** Visible texts/buttons with normalized bounds, for the AI to ground on. */
    public ScreenDump dumpScreen() {
        ScreenDump dump = new ScreenDump();
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return dump;
        dump.pkg = String.valueOf(root.getPackageName());
        DisplayMetrics dm = getResources().getDisplayMetrics();
        StringBuilder sb = new StringBuilder();
        int[] budget = {400, 0}; // nodes to visit, lines emitted
        dumpNode(root, sb, dm, budget, dump, 0);
        dump.elements = sb.toString();
        return dump;
    }

    private void dumpNode(AccessibilityNodeInfo node, StringBuilder sb,
                          DisplayMetrics dm, int[] budget, ScreenDump dump, int depth) {
        if (node == null || depth > 30 || budget[0]-- <= 0 || budget[1] >= 120) return;
        if (node.isVisibleToUser()) {
            if (node.isPassword()) dump.hasPasswordField = true;
            CharSequence text = node.getText();
            CharSequence desc = node.getContentDescription();
            String label = text != null && text.length() > 0 ? text.toString()
                    : desc != null ? desc.toString() : "";
            label = label.replaceAll("\\s+", " ").trim();
            if (!label.isEmpty() && !node.isPassword()) {
                if (label.length() > 80) label = label.substring(0, 80);
                Rect b = new Rect();
                node.getBoundsInScreen(b);
                if (b.width() > 0 && b.height() > 0) {
                    int cx = (int) ((b.centerX() / (float) dm.widthPixels) * 1000);
                    int cy = (int) ((b.centerY() / (float) dm.heightPixels) * 1000);
                    sb.append("- \"").append(label).append("\" at (")
                            .append(clamp1000(cx)).append(",").append(clamp1000(cy)).append(")");
                    if (node.isClickable()) sb.append(" [tap]");
                    if (node.isEditable()) sb.append(" [edit]");
                    if (node.isScrollable()) sb.append(" [scroll]");
                    if (node.isFocused()) sb.append(" [focused]");
                    sb.append("\n");
                    budget[1]++;
                }
            }
        }
        for (int i = 0; i < node.getChildCount(); i++) {
            dumpNode(node.getChild(i), sb, dm, budget, dump, depth + 1);
        }
    }

    public interface ShotCallback {
        /** Base64 JPEG (scaled down), or null if capture is unavailable. */
        void onShot(String base64Jpeg);
    }

    /** Capture the screen as a small JPEG for the vision model (API 30+). */
    public void captureScreenshot(ShotCallback callback) {
        if (Build.VERSION.SDK_INT < 30) {
            callback.onShot(null);
            return;
        }
        try {
            takeScreenshot(Display.DEFAULT_DISPLAY,
                    SHOT_EXECUTOR,
                    new TakeScreenshotCallback() {
                        @Override
                        public void onSuccess(ScreenshotResult result) {
                            String encoded = null;
                            try {
                                Bitmap bmp = Bitmap.wrapHardwareBuffer(
                                        result.getHardwareBuffer(), result.getColorSpace());
                                if (bmp != null) {
                                    Bitmap soft = bmp.copy(Bitmap.Config.ARGB_8888, false);
                                    bmp.recycle();
                                    if (soft != null) {
                                        int w = soft.getWidth(), h = soft.getHeight();
                                        if (w > 720) {
                                            Bitmap scaled = Bitmap.createScaledBitmap(
                                                    soft, 720, h * 720 / w, true);
                                            soft.recycle();
                                            soft = scaled;
                                        }
                                        ByteArrayOutputStream out = new ByteArrayOutputStream();
                                        soft.compress(Bitmap.CompressFormat.JPEG, 65, out);
                                        soft.recycle();
                                        encoded = Base64.encodeToString(
                                                out.toByteArray(), Base64.NO_WRAP);
                                    }
                                }
                            } catch (Exception ignored) {
                            } finally {
                                try { result.getHardwareBuffer().close(); }
                                catch (Exception ignored) { }
                            }
                            callback.onShot(encoded);
                        }

                        @Override
                        public void onFailure(int errorCode) {
                            callback.onShot(null);
                        }
                    });
        } catch (Exception e) {
            callback.onShot(null);
        }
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

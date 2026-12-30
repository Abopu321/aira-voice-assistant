package com.afran.voicecontrol;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Screen AI — Joyride/Skydive-style screen control, but Aira's own engine:
 * no ChatGPT Pro, no WebRTC. Each step Aira takes a screenshot (plus the
 * accessibility element list), sends it to the user's own free Gemini key
 * (or OpenAI / Groq text-only), gets back ONE JSON action
 * (tap / swipe / type / open app / back / done / ask), performs it via
 * Accessibility, then looks at the new screen. Max 12 steps.
 *
 * Safety: only runs on an explicit "screen dekhe ..." command, stops on
 * "thamo", refuses password fields and banking/wallet apps, and the model
 * is told to ask before anything like paying, sending money or deleting.
 */
public class ScreenAgent {

    private static final int MAX_STEPS = 12;
    private static final long MAX_RUNTIME_MS = 3 * 60 * 1000;

    private static volatile boolean running = false;
    private static volatile int generation = 0;

    public interface Listener {
        void onProgress(String msg);
        void onDone(String msg);
    }

    public static boolean isRunning() {
        return running;
    }

    public static void stop() {
        running = false;
        generation++;
    }

    public static boolean enabled(Context ctx) {
        return ctx.getSharedPreferences("aira", Context.MODE_PRIVATE)
                .getBoolean("screen_ai_enabled", true);
    }

    public static void setEnabled(Context ctx, boolean on) {
        ctx.getSharedPreferences("aira", Context.MODE_PRIVATE).edit()
                .putBoolean("screen_ai_enabled", on).apply();
    }

    public static void start(Context ctx, String task, Listener listener) {
        stop();
        final int gen = ++generation;
        running = true;
        final Context appCtx = ctx.getApplicationContext();
        final Handler main = new Handler(Looper.getMainLooper());
        new Thread(() -> {
            String result;
            try {
                result = runLoop(appCtx, task, gen, msg ->
                        main.post(() -> listener.onProgress(msg)));
            } catch (Exception e) {
                result = "Screen AI te problem holo (" + e.getClass().getSimpleName()
                        + "). Abar try koro.";
            }
            if (gen != generation) return; // stopped/replaced: stay silent,
            // the stop command already spoke its own confirmation.
            running = false;
            final String finalResult = result;
            main.post(() -> listener.onDone(finalResult));
        }, "aira-screen-agent").start();
    }

    private interface Progress {
        void report(String msg);
    }

    private static String runLoop(Context ctx, String task, int gen,
                                  Progress progress) throws Exception {
        long startedAt = System.currentTimeMillis();
        // Give Aira time to move to the background so we see the real screen.
        Thread.sleep(1000);
        List<String> history = new ArrayList<>();
        String lastSignature = "";
        int repeatCount = 0;

        for (int step = 1; step <= MAX_STEPS; step++) {
            if (!running || gen != generation) return "Screen AI thamiye dilam.";
            if (System.currentTimeMillis() - startedAt > MAX_RUNTIME_MS) {
                return "Onek khon hoye geche, Screen AI thamiye dilam.";
            }
            ControlAccessibilityService svc = ControlAccessibilityService.get();
            if (svc == null) {
                return "Age Settings theke Aira Accessibility on koro, "
                        + "na hole screen control hobe na.";
            }
            ControlAccessibilityService.ScreenDump dump = svc.dumpScreen();
            if (ctx.getPackageName().equals(dump.pkg)) {
                // Still looking at Aira herself: go home and look again.
                svc.goHome();
                Thread.sleep(900);
                dump = svc.dumpScreen();
            }
            if (dump.hasPasswordField) {
                return "Screen e password field dekhlam, safetyr jonno thamlam. "
                        + "Password/OTP er kaj tumi nije koro, tarpor abar bolo.";
            }
            if (isSensitiveApp(dump.pkg)) {
                return "Eta banking/wallet app mone hocche, safetyr jonno "
                        + "Screen AI ekhane kaj korbe na.";
            }

            String shot = null;
            if (!"groq".equals(AiBrain.screenProvider(ctx))) {
                shot = captureBlocking(svc);
            }
            String prompt = buildPrompt(task, dump, history, shot != null);
            String aiText = AiBrain.askVisionBlocking(ctx, prompt, shot);
            if (!running || gen != generation) return "Screen AI thamiye dilam.";
            if (aiText.startsWith("ERROR:")) {
                return "AI theke answer pai nai — " + aiText.substring(6).trim()
                        + ". Internet ar API key check koro.";
            }
            JSONObject action = parseAction(aiText);
            if (action == null) {
                history.add("Step " + step + ": AI er answer bujha jay nai, abar try");
                continue;
            }
            String kind = action.optString("action", "").trim().toLowerCase(Locale.ROOT);
            String reason = action.optString("reason", "").trim();
            String signature = kind + ":" + action.optInt("x", -1) + ","
                    + action.optInt("y", -1) + ":" + action.optString("text", "");
            if (signature.equals(lastSignature)) {
                if (++repeatCount >= 3) {
                    return "Ek e jaygay bar bar try koreo egote parlam na. "
                            + "Tumi ekbar screen ta dekhe bolo ki korte hobe.";
                }
            } else {
                repeatCount = 0;
                lastSignature = signature;
            }

            switch (kind) {
                case "done": {
                    String msg = action.optString("message", "").trim();
                    return msg.isEmpty() ? "Kaj hoye geche." : msg;
                }
                case "ask": {
                    String q = action.optString("message", "").trim();
                    return q.isEmpty()
                            ? "Bujhte parchi na, arektu clear kore bolo to?"
                            : q;
                }
                case "tap": {
                    int x = action.optInt("x", 500), y = action.optInt("y", 500);
                    svc.tapAt1000(x, y);
                    history.add("Step " + step + ": tap (" + x + "," + y + ") " + reason);
                    progress.report("Screen AI step " + step + ": tap korchi"
                            + (reason.isEmpty() ? "" : " — " + reason));
                    break;
                }
                case "long_press": {
                    int x = action.optInt("x", 500), y = action.optInt("y", 500);
                    svc.longPressAt1000(x, y);
                    history.add("Step " + step + ": long press (" + x + "," + y + ") " + reason);
                    progress.report("Screen AI step " + step + ": long press korchi");
                    break;
                }
                case "swipe": {
                    svc.swipe1000(action.optInt("x", 500), action.optInt("y", 700),
                            action.optInt("x2", 500), action.optInt("y2", 300));
                    history.add("Step " + step + ": swipe " + reason);
                    progress.report("Screen AI step " + step + ": scroll korchi");
                    break;
                }
                case "type": {
                    String text = action.optString("text", "");
                    boolean append = action.optBoolean("append", false);
                    boolean ok = !text.isEmpty() && svc.typeText(text, append);
                    history.add("Step " + step + ": type \"" + text + "\""
                            + (ok ? "" : " FAILED (no focused field - tap the field first)"));
                    progress.report("Screen AI step " + step + ": likhchi \"" + text + "\"");
                    break;
                }
                case "open_app": {
                    String app = action.optString("app", "").trim();
                    String opened = app.isEmpty() ? null
                            : CommandEngine.openAppByNamePublic(ctx, app);
                    history.add("Step " + step + ": open app \"" + app + "\""
                            + (opened == null ? " FAILED (app not found)" : ""));
                    progress.report("Screen AI step " + step + ": " + app + " khulchi");
                    Thread.sleep(1200);
                    break;
                }
                case "key": {
                    String key = action.optString("key", "").trim().toLowerCase(Locale.ROOT);
                    boolean ok;
                    switch (key) {
                        case "home": ok = svc.goHome(); break;
                        case "recents": ok = svc.openRecents(); break;
                        case "notifications": ok = svc.openNotifications(); break;
                        default: ok = svc.goBack(); key = "back"; break;
                    }
                    history.add("Step " + step + ": key " + key + (ok ? "" : " FAILED"));
                    progress.report("Screen AI step " + step + ": " + key);
                    break;
                }
                case "wait": {
                    long ms = Math.max(300, Math.min(3000, action.optLong("ms", 1000)));
                    history.add("Step " + step + ": wait " + ms + "ms");
                    Thread.sleep(ms);
                    break;
                }
                default:
                    history.add("Step " + step + ": unknown action \"" + kind + "\"");
                    break;
            }
            // Let the screen settle (also respects screenshot rate limits).
            Thread.sleep(1200);
        }
        return MAX_STEPS + " step try korechi, kaj ta sesh korte parlam na. "
                + "Arekbar clear kore bolo, ba screen ta nije ektu egiye dao.";
    }

    private static boolean isSensitiveApp(String pkg) {
        String p = pkg == null ? "" : pkg.toLowerCase(Locale.ROOT);
        return p.contains("bkash") || p.contains("nagad") || p.contains("rocket")
                || p.contains("bank") || p.contains("wallet")
                || p.contains("upay") || p.contains("mycash");
    }

    private static String captureBlocking(ControlAccessibilityService svc)
            throws InterruptedException {
        CountDownLatch latch = new CountDownLatch(1);
        String[] holder = new String[1];
        svc.captureScreenshot(base64 -> {
            holder[0] = base64;
            latch.countDown();
        });
        latch.await(6, TimeUnit.SECONDS);
        return holder[0];
    }

    private static JSONObject parseAction(String aiText) {
        try {
            String text = aiText.replaceAll("(?s)```[a-z]*", "").replace("`", "").trim();
            int start = text.indexOf('{');
            int end = text.lastIndexOf('}');
            if (start < 0 || end <= start) return null;
            return new JSONObject(text.substring(start, end + 1));
        } catch (Exception e) {
            return null;
        }
    }

    private static String buildPrompt(String task,
                                      ControlAccessibilityService.ScreenDump dump,
                                      List<String> history, boolean hasShot) {
        StringBuilder sb = new StringBuilder();
        sb.append("You are Aira, an AI agent controlling an Android phone for Afran, ")
                .append("who speaks Bangla/Banglish/English. Look at the current screen")
                .append(hasShot ? " (screenshot attached)" : " (no screenshot, element list only)")
                .append(" and choose the SINGLE next action toward the task.\n\n")
                .append("TASK: ").append(task).append("\n")
                .append("Current app package: ").append(dump.pkg).append("\n\n")
                .append("Visible elements (label at center, coordinates 0-1000):\n")
                .append(dump.elements.isEmpty() ? "(none readable)\n" : dump.elements)
                .append("\nActions already taken:\n");
        if (history.isEmpty()) sb.append("(none yet)\n");
        for (String h : history) sb.append(h).append("\n");
        sb.append("\nReply with ONLY one JSON object, no other text. Examples:\n")
                .append("{\"action\":\"tap\",\"x\":500,\"y\":820,\"reason\":\"Search button\"}\n")
                .append("{\"action\":\"long_press\",\"x\":500,\"y\":500,\"reason\":\"...\"}\n")
                .append("{\"action\":\"swipe\",\"x\":500,\"y\":700,\"x2\":500,\"y2\":300,\"reason\":\"scroll down\"}\n")
                .append("{\"action\":\"type\",\"text\":\"hello\",\"append\":false,\"reason\":\"...\"}\n")
                .append("{\"action\":\"open_app\",\"app\":\"YouTube\",\"reason\":\"...\"}\n")
                .append("{\"action\":\"key\",\"key\":\"back\",\"reason\":\"...\"} ")
                .append("(key: back|home|recents|notifications)\n")
                .append("{\"action\":\"wait\",\"ms\":1500,\"reason\":\"loading\"}\n")
                .append("{\"action\":\"done\",\"message\":\"<short Banglish result for Afran>\"}\n")
                .append("{\"action\":\"ask\",\"message\":\"<short Banglish question for Afran>\"}\n\n")
                .append("Rules:\n")
                .append("- Coordinates are 0-1000. Prefer the exact element center from the list.\n")
                .append("- To type: first tap the text field (unless it shows [focused]), ")
                .append("then use type in the next step.\n")
                .append("- If the needed app is not open, use open_app.\n")
                .append("- If the task is a question about the screen, answer with done.\n")
                .append("- Use done ONLY when the task is visibly complete.\n")
                .append("- NEVER pay, send money, delete, uninstall, enter passwords/OTP, ")
                .append("submit logins, or confirm purchases. Use ask instead.\n")
                .append("- Do not tap ads. Do not repeat a failed action the same way.\n")
                .append("- reason/message: short, in Banglish like Afran speaks.");
        return sb.toString();
    }
}

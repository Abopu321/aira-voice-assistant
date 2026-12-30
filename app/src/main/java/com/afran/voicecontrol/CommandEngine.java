package com.afran.voicecontrol;

import android.Manifest;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.database.Cursor;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraManager;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Build;
import android.provider.AlarmClock;
import android.provider.ContactsContract;
import android.provider.MediaStore;
import android.provider.Settings;
import android.view.KeyEvent;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Parses a voice command (Bangla script, Banglish roman, or English)
 * and performs the action. Returns a short reply to show / speak back.
 *
 * Contact names are matched fuzzily: saying "Niloy" finds contacts saved
 * as "niloy92", "niloy fnd", "Niloy Bhai" etc. If several match equally,
 * Aira lists them and the next reply ("1", "prothom ta", or the saved
 * name) picks one.
 */
public class CommandEngine {

    /** Prefix meaning: caller should ask the AI brain with the rest. */
    public static final String AI_MARKER = "\u0001AI:";

    /** Prefix meaning: caller should run Screen AI with the rest as task. */
    public static final String SCREEN_MARKER = "\u0001SCREEN:";

    private static boolean torchOn = false;

    // Pending disambiguation: "2 ta Niloy pailam, konta?"
    private static String pendingType;      // call / sms / whatsapp / email
    private static String pendingMessage;
    private static String pendingSubject;
    private static LinkedHashMap<String, String> pendingCandidates;

    // Pending action confirmation: "Niloy ke call dibo? Ha bolo."
    private static String confirmType;
    private static String confirmName;
    private static String confirmValue;
    private static String confirmMessage;
    private static String confirmSubject;
    private static long pendingSinceMs = 0;
    private static final long PENDING_EXPIRY_MS = 2 * 60 * 1000;

    public static String execute(Context ctx, String rawInput) {
        if (rawInput == null) return "Kichu shunte pai nai.";
        String cmd = rawInput.trim().toLowerCase(Locale.ROOT);
        // Bangla digits (০১২৩...) -> ASCII so numbers/times parse
        StringBuilder digitFix = new StringBuilder(cmd);
        for (int i = 0; i < digitFix.length(); i++) {
            char c = digitFix.charAt(i);
            if (c >= '\u09E6' && c <= '\u09EF') digitFix.setCharAt(i, (char) ('0' + c - '\u09E6'));
        }
        cmd = digitFix.toString();
        cmd = cmd.replaceFirst("^(hey\\s+|hi\\s+|হেই\\s+)?(aira|ayra|aayra|আইরা|আয়রা)[\\s,।.!?]*", "");
        cmd = cmd.replaceAll("[।.!?]+$", "").trim();
        if (cmd.isEmpty()) return "Bolo, shunchi. Ki korte hobe?";

        try {
            if ((confirmType != null || pendingCandidates != null)
                    && System.currentTimeMillis() - pendingSinceMs > PENDING_EXPIRY_MS) {
                clearConfirmation();
                clearPending();
            }
            // ---- Pending action confirmation ("ha" / "na") ----
            if (confirmType != null) {
                String handled = handleConfirmation(ctx, cmd);
                if (handled != null) return handled;
                clearConfirmation();
            }

            // ---- Screen AI (Joyride-style, no Pro): "screen dekhe ..." ----
            if (ScreenAgent.isRunning() && containsAny(cmd, "thamo", "stop",
                    "screen bondho", "screen thamo", "থামো")) {
                ScreenAgent.stop();
                return "Screen AI thamiye dilam.";
            }
            String screenTask = extractScreenTask(cmd, rawInput);
            if (screenTask != null) {
                if (!ScreenAgent.enabled(ctx)) {
                    return "Screen AI off ache. Settings theke Screen AI on koro.";
                }
                if (!ControlAccessibilityService.isRunning()) {
                    return "Age Aira Accessibility on koro, na hole ami screen "
                            + "dekhte/control korte parbo na.";
                }
                if (!AiBrain.hasScreenKey(ctx)) {
                    return "Screen AI er jonno free Gemini API key lagbe. "
                            + "Settings > AI Brain e key ta save koro "
                            + "(aistudio.google.com/apikey theke free paba). Pro lagbe na.";
                }
                if (screenTask.isEmpty()) {
                    return "Evabe bolo: \"screen dekhe YouTube khule lofi gan "
                            + "search koro\" ba \"screen dekhe bolo ki ache\".";
                }
                return SCREEN_MARKER + screenTask;
            }

            // ---- Persistent memory ----
            String memoryReply = handleMemoryCommand(ctx, cmd, rawInput);
            if (memoryReply != null) return memoryReply;

            // ---- Permission check ----
            if (containsAny(cmd, "permission check", "permission gula", "permission gulo",
                    "সব permission", "permission ki ki")) {
                return permissionSummary(ctx);
            }

            // ---- Pending contact choice ("1" / "prothom ta" / saved name) ----
            if (pendingCandidates != null) {
                String picked = handlePendingChoice(ctx, cmd);
                if (picked != null) return picked;
                // Not a choice -> treat as a brand new command.
                clearPending();
            }

            // ---- Aira personality ----
            if (isExactish(cmd, "tomar nam ki", "tumi ke", "your name", "তোমার নাম কি", "তুমি কে")) {
                return "Ami Aira, tomar nijer voice assistant. Bolo, ki korte hobe?";
            }
            if (isExactish(cmd, "hello", "hi", "hey", "salam", "assalamu alaikum",
                    "আসসালামু আলাইকুম", "হ্যালো")) {
                return "Hello Afran! Bolo, ki korte hobe?";
            }
            if (isExactish(cmd, "dhonnobad", "thank you", "thanks", "ধন্যবাদ", "onek dhonnobad")) {
                return "Welcome! Aro kichu lagle bolo.";
            }
            if (isExactish(cmd, "kemon acho", "how are you", "কেমন আছো", "aira kemon acho")) {
                return "Ami bhalo achi, shunte ready. Tumi bolo, ki korte hobe?";
            }

            // ---- WhatsApp message ----
            if (cmd.contains("whatsapp") || cmd.contains("হোয়াটসঅ্যাপ")) {
                String[] parsed = parseWhatsApp(cmd);
                if (parsed != null) {
                    return contactAction(ctx, "whatsapp", parsed[0], parsed[1], null);
                }
                if (!isExactish(cmd, "whatsapp kholo", "open whatsapp")) {
                    return "Evabe bolo: \"WhatsApp e Niloy ke bolo ami ashtesi\"";
                }
            }

            // ---- SMS ----
            if (cmd.contains("sms") || cmd.contains("এসএমএস") || cmd.contains("message pathao")) {
                String[] parsed = parseMessageCommand(cmd, "sms|এসএমএস");
                if (parsed == null && cmd.contains("message pathao")) {
                    parsed = parseGenericMessage(cmd);
                }
                if (parsed != null) {
                    return contactAction(ctx, "sms", parsed[0], parsed[1], null);
                }
                return "Evabe bolo: \"Niloy ke SMS pathao ami ashtesi\"";
            }

            // ---- Email ----
            if (cmd.contains("email") || cmd.contains("mail") || cmd.contains("ইমেইল")
                    || cmd.contains("মেইল")) {
                String[] parsed = parseMessageCommand(cmd, "email|mail|ইমেইল|মেইল");
                if (parsed != null) {
                    String subject = "Message from Afran";
                    String body = parsed[1];
                    Matcher sm = Pattern.compile("^(?:subject|bisoy|বিষয়)\\s+(.+?)\\s+(?:body|lekha|লেখা)\\s+(.+)$")
                            .matcher(body);
                    if (sm.matches()) {
                        subject = sm.group(1).trim();
                        body = sm.group(2).trim();
                    }
                    return contactAction(ctx, "email", parsed[0], body, subject);
                }
                if (containsAny(cmd, "kholo", "check", "open", "dekho")) {
                    String opened = openAppByName(ctx, "gmail");
                    if (opened != null) return "Gmail khullam.";
                }
                if (!isExactish(cmd, "gmail kholo", "email kholo", "open gmail")) {
                    return "Evabe bolo: \"Niloy ke email pathao kalke meeting ache\"";
                }
            }

            // ---- Call by name or number ----
            String callTarget = parseCall(cmd);
            if (callTarget != null) {
                return contactAction(ctx, "call", callTarget, null, null);
            }

            // ---- Keyboard typing ----
            if (containsAny(cmd, "muche dao", "clear koro", "সব মুছে দাও")) {
                return accessibility(ctx, svc -> svc.clearFocusedField(),
                        "Lekha muche dilam.");
            }
            String typeText = extractAfter(cmd, "likho ", "lekho ", "type koro ",
                    "type ", "লেখো ", "লিখো ");
            if (typeText != null && !typeText.isEmpty()) {
                String text = typeText;
                return accessibility(ctx, svc -> svc.typeText(text, true),
                        "Likhe dilam: \"" + text + "\"");
            }

            // ---- Torch / flashlight ----
            if (containsAny(cmd, "torch", "flashlight", "flash light", "টর্চ", "ফ্ল্যাশ", "light jalao", "light on", "light off", "bati jalao")) {
                boolean turnOff = containsAny(cmd, "off", "bondho", "বন্ধ", "nibhao", "নিভাও");
                return setTorch(ctx, !turnOff);
            }

            // ---- Volume ----
            if (containsAny(cmd, "volume", "sound", "awaj", "আওয়াজ", "ভলিউম")) {
                AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
                if (containsAny(cmd, "mute", "chup", "silent", "bondho", "off", "বন্ধ", "চুপ")) {
                    am.adjustStreamVolume(AudioManager.STREAM_MUSIC,
                            AudioManager.ADJUST_MUTE, AudioManager.FLAG_SHOW_UI);
                    return "Mute kore dilam.";
                }
                boolean down = containsAny(cmd, "down", "kom", "কম", "low", "aste", "আস্তে");
                int dir = down ? AudioManager.ADJUST_LOWER : AudioManager.ADJUST_RAISE;
                for (int i = 0; i < 3; i++) {
                    am.adjustStreamVolume(AudioManager.STREAM_MUSIC, dir,
                            i == 2 ? AudioManager.FLAG_SHOW_UI : 0);
                }
                return down ? "Volume komiye dilam." : "Volume bariye dilam.";
            }

            // ---- Brightness ----
            if (containsAny(cmd, "brightness", "ব্রাইটনেস")
                    || (containsAny(cmd, "alo", "আলো") && containsAny(cmd, "baraw", "komaw", "বাড়াও", "কমাও"))) {
                if (!Settings.System.canWrite(ctx)) {
                    ctx.startActivity(new Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS,
                            Uri.parse("package:" + ctx.getPackageName()))
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                    return "Brightness control er jonno ei permission ta on kore dao.";
                }
                boolean down = containsAny(cmd, "down", "kom", "কম", "low");
                int cur = Settings.System.getInt(ctx.getContentResolver(),
                        Settings.System.SCREEN_BRIGHTNESS, 128);
                int next = Math.max(10, Math.min(255, cur + (down ? -60 : 60)));
                Settings.System.putInt(ctx.getContentResolver(),
                        Settings.System.SCREEN_BRIGHTNESS_MODE,
                        Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL);
                Settings.System.putInt(ctx.getContentResolver(),
                        Settings.System.SCREEN_BRIGHTNESS, next);
                return down ? "Brightness komiye dilam." : "Brightness bariye dilam.";
            }

            // ---- Music / media ----
            if (containsAny(cmd, "porer gan", "next song", "next track", "পরের গান")) {
                return mediaKey(ctx, KeyEvent.KEYCODE_MEDIA_NEXT, "Porer gan chalalam.");
            }
            if (containsAny(cmd, "ager gan", "previous song", "আগের গান")) {
                return mediaKey(ctx, KeyEvent.KEYCODE_MEDIA_PREVIOUS, "Ager gan chalalam.");
            }
            if (containsAny(cmd, "gan bondho", "gan thamaw", "pause", "গান বন্ধ", "গান থামাও")) {
                return mediaKey(ctx, KeyEvent.KEYCODE_MEDIA_PAUSE, "Gan thamiye dilam.");
            }
            if (containsAny(cmd, "gan chalao", "play music", "play song", "গান চালাও")) {
                return mediaKey(ctx, KeyEvent.KEYCODE_MEDIA_PLAY, "Gan chalalam.");
            }

            // ---- Accessibility global actions ----
            if (isExactish(cmd, "home", "home jao", "home e jao", "হোম", "বাড়ি যাও")) {
                return accessibility(ctx, svc -> svc.goHome(), "Home e gelam.");
            }
            if (isExactish(cmd, "back", "back jao", "pichone jao", "ফিরে যাও", "ব্যাক")) {
                return accessibility(ctx, svc -> svc.goBack(), "Back gelam.");
            }
            if (containsAny(cmd, "recent", "রিসেন্ট")) {
                return accessibility(ctx, svc -> svc.openRecents(), "Recent apps khullam.");
            }
            if (containsAny(cmd, "notification", "নোটিফিকেশন")) {
                return accessibility(ctx, svc -> svc.openNotifications(), "Notification khullam.");
            }
            if (containsAny(cmd, "screenshot", "স্ক্রিনশট")) {
                return accessibility(ctx, svc -> svc.takeScreenshot(), "Screenshot nilam.");
            }
            if (containsAny(cmd, "lock koro", "lock the phone", "phone lock", "লক করো")) {
                return performContactAction(ctx, "lock", "phone", "-", null, null, false);
            }
            if (containsAny(cmd, "scroll down", "niche jao", "niche scroll", "নিচে যাও", "নিচে স্ক্রল")) {
                return accessibility(ctx, svc -> svc.swipeVertical(1), "Scroll down korlam.");
            }
            if (containsAny(cmd, "scroll up", "upore jao", "upore scroll", "উপরে যাও", "উপরে স্ক্রল")) {
                return accessibility(ctx, svc -> svc.swipeVertical(-1), "Scroll up korlam.");
            }
            if (containsAny(cmd, "next page", "porer page", "swipe left", "পরের পেজ")) {
                return accessibility(ctx, svc -> svc.swipeHorizontal(1), "Next page e gelam.");
            }
            if (containsAny(cmd, "previous page", "ager page", "swipe right", "আগের পেজ")) {
                return accessibility(ctx, svc -> svc.swipeHorizontal(-1), "Previous page e gelam.");
            }
            if (isExactish(cmd, "tap", "click", "ট্যাপ", "ক্লিক")) {
                return accessibility(ctx, svc -> svc.tapCenter(), "Tap korlam.");
            }

            // ---- Time / date ----
            if (containsAny(cmd, "time koto", "koyta baje", "what time", "কয়টা বাজে", "সময় কত")) {
                String t = new SimpleDateFormat("h:mm a", Locale.ENGLISH).format(new Date());
                return "Ekhon " + t + " baje.";
            }
            if (containsAny(cmd, "ajke ki bar", "what day", "আজকে কি বার", "তারিখ")) {
                String d = new SimpleDateFormat("EEEE, d MMMM yyyy", Locale.ENGLISH).format(new Date());
                return "Ajke " + d + ".";
            }

            // ---- Alarm / timer ----
            if (cmd.contains("alarm") || cmd.contains("অ্যালার্ম")) {
                return setAlarm(ctx, cmd);
            }
            if (cmd.contains("timer") || cmd.contains("টাইমার")) {
                return setTimer(ctx, cmd);
            }

            // ---- Settings shortcuts ----
            if (containsAny(cmd, "airplane", "flight mode", "বিমান")) {
                ctx.startActivity(new Intent(Settings.ACTION_AIRPLANE_MODE_SETTINGS)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                return "Airplane mode settings khullam.";
            }
            if (containsAny(cmd, "wifi", "ওয়াইফাই")) {
                ctx.startActivity(new Intent(Settings.ACTION_WIFI_SETTINGS)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                return "Wi-Fi settings khullam.";
            }
            if (containsAny(cmd, "bluetooth", "ব্লুটুথ")) {
                ctx.startActivity(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                return "Bluetooth settings khullam.";
            }
            if (isExactish(cmd, "settings", "settings kholo", "open settings", "সেটিংস")) {
                ctx.startActivity(new Intent(Settings.ACTION_SETTINGS)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                return "Settings khullam.";
            }

            // ---- Camera ----
            if (containsAny(cmd, "camera kholo", "open camera", "ক্যামেরা খোলো", "ছবি তোলো")) {
                ctx.startActivity(new Intent(MediaStore.ACTION_IMAGE_CAPTURE)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                return "Camera khullam.";
            }

            // ---- YouTube search ----
            if (cmd.contains("youtube") || cmd.contains("ইউটিউব")) {
                String ytQuery = extractYouTubeQuery(cmd);
                if (ytQuery != null && !ytQuery.isEmpty()) {
                    Intent yt = new Intent(Intent.ACTION_SEARCH);
                    yt.setPackage("com.google.android.youtube");
                    yt.putExtra("query", ytQuery);
                    yt.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    try {
                        ctx.startActivity(yt);
                    } catch (Exception e) {
                        ctx.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(
                                "https://www.youtube.com/results?search_query="
                                        + Uri.encode(ytQuery)))
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                    }
                    return "YouTube e \"" + ytQuery + "\" search korlam.";
                }
            }

            // ---- Web search ----
            String query = extractSearchQuery(cmd);
            if (query != null && !query.isEmpty()) {
                ctx.startActivity(new Intent(Intent.ACTION_VIEW,
                        Uri.parse("https://www.google.com/search?q=" + Uri.encode(query)))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                return "Google e \"" + query + "\" search korlam.";
            }

            // ---- Open an app ----
            String appName = extractAppName(cmd);
            if (appName != null) {
                String opened = openAppByName(ctx, appName);
                if (opened != null) return opened + " khullam.";
                return "\"" + appName + "\" name kono app pai nai.";
            }

            // ---- AI brain fallback ----
            if (AiBrain.hasKey(ctx)) {
                return AI_MARKER + rawInput;
            }
            return "Bujhlam na: \"" + rawInput + "\". App e AI API key dile "
                    + "ami aro onek kichu bujhbo, nahole command list theke try koro.";
        } catch (Exception e) {
            return "Sorry, kaj ta korte parlam na. (" + e.getClass().getSimpleName() + ")";
        }
    }

    // ---------- contact actions (call / sms / whatsapp / email) ----------

    public static boolean hasPending() {
        return confirmType != null || pendingCandidates != null;
    }

    private static String contactAction(Context ctx, String type, String nameOrNumber,
                                        String message, String subject) {
        if (message != null && (message.isEmpty()
                || message.matches("^(pathao|koro|bolo|dao|পাঠাও|করো|বলো)$"))) {
            return "Ki pathabo bolo, jemon: \"" + nameOrNumber
                    + " ke bolo ami ashtesi\".";
        }
        if (nameOrNumber.startsWith("e ")) nameOrNumber = nameOrNumber.substring(2).trim();
        String digits = nameOrNumber.replaceAll("[^0-9+]", "");
        boolean looksLikeNumber = digits.length() >= 3
                && nameOrNumber.replaceAll("[0-9+\\s-]", "").isEmpty();
        boolean looksLikeEmail = nameOrNumber.contains("@");

        if (looksLikeNumber && !type.equals("email")) {
            return performContactAction(ctx, type, nameOrNumber,
                    normalizeBdNumber(digits), message, subject, false);
        }
        if (looksLikeEmail && type.equals("email")) {
            return performContactAction(ctx, type, nameOrNumber,
                    nameOrNumber, message, subject, false);
        }

        if (ctx.checkSelfPermission(Manifest.permission.READ_CONTACTS)
                != PackageManager.PERMISSION_GRANTED) {
            return "Contact khujte permission lagbe. App er Setup 4 theke Contacts permission dao.";
        }

        LinkedHashMap<String, String> matches =
                findContactsFuzzy(ctx, nameOrNumber, type.equals("email"));
        if (matches.isEmpty()) {
            return "\"" + nameOrNumber + "\" name kachakachi kono contact pai nai. "
                    + "Contact e jemon save ache temon bolo.";
        }
        if (matches.size() > 1) {
            pendingType = type;
            pendingMessage = message;
            pendingSubject = subject;
            pendingCandidates = matches;
            pendingSinceMs = System.currentTimeMillis();
            StringBuilder sb = new StringBuilder();
            sb.append(matches.size()).append(" ta \"").append(nameOrNumber)
                    .append("\" pailam: ");
            int i = 1;
            for (String n : matches.keySet()) {
                sb.append(i++).append(". ").append(n).append("  ");
            }
            sb.append("Konta? Number bolo, ba saved name ta bolo.");
            return sb.toString();
        }
        Map.Entry<String, String> only = matches.entrySet().iterator().next();
        String value = type.equals("email") ? only.getValue()
                : normalizeBdNumber(only.getValue());
        return performContactAction(ctx, type, only.getKey(), value, message, subject, false);
    }

    private static String handlePendingChoice(Context ctx, String cmd) {
        if (isExactish(cmd, "batil", "cancel", "bad dao", "thak", "বাতিল")) {
            clearPending();
            return "Thik ache, batil kore dilam.";
        }
        List<Map.Entry<String, String>> list =
                new ArrayList<>(pendingCandidates.entrySet());

        Integer index = parseChoiceIndex(cmd);
        Map.Entry<String, String> chosen = null;
        if (index != null && index >= 1 && index <= list.size()) {
            chosen = list.get(index - 1);
        } else {
            // 1) exact saved name wins ("niloy fnd" != "niloy92")
            for (Map.Entry<String, String> e : list) {
                if (e.getKey().toLowerCase(Locale.ROOT).equals(cmd)) {
                    chosen = e;
                    break;
                }
            }
            // 2) normalized match only if exactly one candidate matches
            if (chosen == null) {
                String spokenNorm = normalizeName(cmd);
                Map.Entry<String, String> found = null;
                int count = 0;
                for (Map.Entry<String, String> e : list) {
                    if (normalizeName(e.getKey()).equals(spokenNorm)) {
                        found = e;
                        count++;
                    }
                }
                if (count == 1) chosen = found;
                else if (count > 1) {
                    return "Ekadhik match ache, number diye bolo: 1, 2...";
                }
            }
        }
        if (chosen == null) return null;

        String type = pendingType, message = pendingMessage, subject = pendingSubject;
        clearPending();
        String value = type.equals("email") ? chosen.getValue()
                : normalizeBdNumber(chosen.getValue());
        return performContactAction(ctx, type, chosen.getKey(), value, message, subject, false);
    }

    private static Integer parseChoiceIndex(String cmd) {
        String c = cmd.replaceAll("[^0-9০-৯a-z\\s]", "").trim();
        Map<String, Integer> words = new LinkedHashMap<>();
        words.put("1", 1); words.put("১", 1); words.put("prothom", 1);
        words.put("first", 1); words.put("ek number", 1); words.put("1 number", 1);
        words.put("2", 2); words.put("২", 2); words.put("dwitiyo", 2);
        words.put("second", 2); words.put("dui number", 2); words.put("2 number", 2);
        words.put("3", 3); words.put("৩", 3); words.put("tritiyo", 3);
        words.put("third", 3); words.put("3 number", 3);
        words.put("4", 4); words.put("৪", 4); words.put("choturtho", 4);
        words.put("4 number", 4);
        for (Map.Entry<String, Integer> e : words.entrySet()) {
            if (c.equals(e.getKey()) || c.equals(e.getKey() + " ta")
                    || c.equals(e.getKey() + "ta")) {
                return e.getValue();
            }
        }
        return null;
    }

    private static void clearPending() {
        pendingType = null;
        pendingMessage = null;
        pendingSubject = null;
        pendingCandidates = null;
    }

    private static String performContactAction(Context ctx, String type,
                                               String displayName, String value,
                                               String message, String subject,
                                               boolean confirmed) {
        if (value == null) {
            return displayName + " er number/email ta thik moto bujhlam na.";
        }
        // Confirmation system: ask before consequential actions.
        if (!confirmed && AiraMemory.confirmActions(ctx)) {
            confirmType = type;
            confirmName = displayName;
            confirmValue = value;
            confirmMessage = message;
            confirmSubject = subject;
            pendingSinceMs = System.currentTimeMillis();
            return confirmationPrompt(type, displayName, message);
        }
        switch (type) {
            case "lock": {
                return accessibility(ctx, svc -> svc.lockScreen(),
                        "Phone lock kore dilam.");
            }
            case "call": {
                if (ctx.checkSelfPermission(Manifest.permission.CALL_PHONE)
                        == PackageManager.PERMISSION_GRANTED) {
                    ctx.startActivity(new Intent(Intent.ACTION_CALL,
                            Uri.parse("tel:" + value))
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                    return displayName + " ke call dicchi…";
                }
                ctx.startActivity(new Intent(Intent.ACTION_DIAL,
                        Uri.parse("tel:" + value))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                return displayName + " er call screen khullam. Setup 6 theke Call "
                        + "permission dile direct call hoye jabe.";
            }
            case "sms": {
                Intent i = new Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:" + value));
                i.putExtra("sms_body", message);
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                ctx.startActivity(i);
                ControlAccessibilityService svc = ControlAccessibilityService.get();
                if (svc != null) {
                    svc.scheduleAutoSend(message, "sms");
                    return displayName + " ke SMS pathiye dicchi: \"" + message + "\"";
                }
                return displayName + " er SMS lekha ready, Send chap dao. "
                        + "(Accessibility ON thakle auto send hoto.)";
            }
            case "whatsapp": {
                Uri uri = Uri.parse("https://api.whatsapp.com/send?phone="
                        + value.replace("+", "") + "&text=" + Uri.encode(message));
                Intent intent = new Intent(Intent.ACTION_VIEW, uri)
                        .setPackage("com.whatsapp")
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                try {
                    ctx.startActivity(intent);
                } catch (Exception e) {
                    try {
                        intent.setPackage("com.whatsapp.w4b");
                        ctx.startActivity(intent);
                    } catch (Exception e2) {
                        return "WhatsApp app pai nai phone e.";
                    }
                }
                ControlAccessibilityService svc = ControlAccessibilityService.get();
                if (svc != null) {
                    svc.scheduleAutoSend(message, "whatsapp");
                    return displayName + " ke WhatsApp e pathiye dicchi: \"" + message + "\"";
                }
                return displayName + " er WhatsApp chat khullam, message lekha ache — "
                        + "Send chap dao. (Accessibility ON thakle auto send hoto.)";
            }
            case "email": {
                Intent i = new Intent(Intent.ACTION_SENDTO,
                        Uri.parse("mailto:" + value));
                i.putExtra(Intent.EXTRA_SUBJECT, subject);
                i.putExtra(Intent.EXTRA_TEXT, message);
                i.setPackage("com.google.android.gm");
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                try {
                    ctx.startActivity(i);
                } catch (Exception e) {
                    i.setPackage(null);
                    ctx.startActivity(Intent.createChooser(i, "Email pathao")
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                    return displayName + " ke email lekha ready, Send chap dao.";
                }
                ControlAccessibilityService svc = ControlAccessibilityService.get();
                if (svc != null) {
                    svc.scheduleAutoSend(message, "gmail");
                    return displayName + " ke email pathiye dicchi: \"" + message + "\"";
                }
                return displayName + " ke email lekha ready, Send chap dao. "
                        + "(Accessibility ON thakle auto send hoto.)";
            }
        }
        return "Bujhlam na.";
    }


    // ---------- confirmation + memory + permissions ----------

    private static String confirmationPrompt(String type, String name, String message) {
        String action;
        switch (type) {
            case "call": action = name + " ke call dibo"; break;
            case "sms": action = name + " ke SMS pathabo: \"" + message + "\""; break;
            case "whatsapp": action = name + " ke WhatsApp e pathabo: \"" + message + "\""; break;
            case "email": action = name + " ke email pathabo: \"" + message + "\""; break;
            case "lock": action = "phone lock kore dibo"; break;
            default: action = name + " er kaj ta korbo"; break;
        }
        return action + "? Ha bolo, na hole na bolo.";
    }

    private static String handleConfirmation(Context ctx, String cmd) {
        if (isExactish(cmd, "ha", "haa", "yes", "ok", "okay", "thik ache",
                "হ্যাঁ", "হা", "ঠিক আছে", "ha dao", "ha pathao", "ha koro",
                "ha call dao", "ok koro", "ok dao", "ok pathao",
                "dao", "pathao", "koro")) {
            String type = confirmType, name = confirmName, value = confirmValue;
            String message = confirmMessage, subject = confirmSubject;
            clearConfirmation();
            return performContactAction(ctx, type, name, value, message, subject, true);
        }
        if (isExactish(cmd, "na", "no", "batil", "cancel", "bad dao", "thak",
                "na thak", "না", "বাতিল")) {
            clearConfirmation();
            return "Thik ache, korlam na.";
        }
        return null; // not a yes/no: treat as a new command
    }

    private static void clearConfirmation() {
        confirmType = null;
        confirmName = null;
        confirmValue = null;
        confirmMessage = null;
        confirmSubject = null;
    }

    private static String handleMemoryCommand(Context ctx, String cmd, String rawInput) {
        // "mone rakho amar basha dhaka" / "remember my birthday is ..."
        String fact = extractAfter(cmd, "mone rakho ", "mone rekho ", "remember ",
                "মনে রাখো ", "মনে রেখো ");
        if (fact != null && !fact.isEmpty()) {
            // keep the user's original casing for names etc.
            int idx = rawInput.toLowerCase(Locale.ROOT).indexOf(fact);
            if (idx >= 0) fact = rawInput.substring(idx).trim();
            AiraMemory.remember(ctx, fact);
            return "Mone rekhe dilam: \"" + fact + "\".";
        }
        if (containsAny(cmd, "ki ki mone ache", "tomar memory", "memory te ki",
                "কি কি মনে আছে")) {
            java.util.List<String> mem = AiraMemory.memories(ctx);
            if (mem.isEmpty()) {
                return "Ekhono kichu mone rakhi nai. Bolo: mone rakho ...";
            }
            StringBuilder sb = new StringBuilder("Amar mone ache: ");
            for (int i = 0; i < mem.size(); i++) {
                sb.append(i + 1).append(". ").append(mem.get(i)).append("  ");
            }
            return sb.toString();
        }
        if (containsAny(cmd, "sob bhule jao", "memory clear", "সব ভুলে যাও")) {
            AiraMemory.forgetAll(ctx);
            return "Sob bhule gelam, memory khali.";
        }
        String forget = extractAfter(cmd, "bhule jao ", "ভুলে যাও ");
        if (forget != null && !forget.isEmpty()) {
            int removed = AiraMemory.forgetMatching(ctx, forget);
            return removed > 0 ? "Bhule gelam." : "Oita amar mone chilo na.";
        }
        return null;
    }

    private static String permissionSummary(Context ctx) {
        StringBuilder sb = new StringBuilder("Permission obostha: ");
        sb.append("Mic ").append(mark(ctx, Manifest.permission.RECORD_AUDIO));
        sb.append(", Contacts ").append(mark(ctx, Manifest.permission.READ_CONTACTS));
        sb.append(", Call ").append(mark(ctx, Manifest.permission.CALL_PHONE));
                sb.append(", Accessibility ")
                .append(ControlAccessibilityService.isRunning() ? "ache" : "NAI");
        sb.append(", Floating button ")
                .append(Settings.canDrawOverlays(ctx) ? "ache" : "NAI");
        sb.append(". Jeta NAI, setup theke on kore dao.");
        return sb.toString();
    }

    private static String mark(Context ctx, String permission) {
        return ctx.checkSelfPermission(permission)
                == PackageManager.PERMISSION_GRANTED ? "ache" : "NAI";
    }

    // ---------- command parsers ----------

    private static String[] parseWhatsApp(String cmd) {
        String[][] patterns = {
            {"^(?:whatsapp|হোয়াটসঅ্যাপ)(?:\\s*(?:e|te|এ|তে|ে))?\\s+(.+?)\\s*(?:ke|কে)\\s+(?:bolo|বলো|message\\s+pathao|message\\s+dao|pathao|পাঠাও|likho|লেখো)\\s+(.+)$"},
            {"^(.+?)\\s*(?:ke|কে)\\s+(?:whatsapp|হোয়াটসঅ্যাপ)(?:\\s*(?:koro|করো|e\\s+bolo|এ\\s+বলো|e\\s+message\\s+pathao))?\\s+(.+)$"},
            {"^send\\s+(?:a\\s+)?whatsapp\\s+(?:message\\s+)?to\\s+(.+?)\\s+(?:saying|that|message)\\s+(.+)$"},
            {"^(?:whatsapp|হোয়াটসঅ্যাপ)\\s+(?:message\\s+)?(.+?)\\s*(?:ke|কে)\\s+(.+)$"},
        };
        return matchPatterns(cmd, patterns);
    }

    /** "<name> ke sms/email pathao <msg>" or "sms/email pathao <name> ke <msg>" */
    private static String[] parseMessageCommand(String cmd, String keyword) {
        String[][] patterns = {
            {"^(.+?)\\s*(?:ke|কে)\\s+(?:" + keyword + ")\\s+(?:pathao|পাঠাও|dao|দাও|koro|করো|send\\s+koro)?\\s*(.+)$"},
            {"^(?:" + keyword + ")\\s+(?:pathao|পাঠাও|dao|দাও)\\s+(.+?)\\s*(?:ke|কে)\\s+(.+)$"},
            {"^send\\s+(?:" + keyword + ")\\s+to\\s+(.+?)\\s+(?:saying|that|message)\\s+(.+)$"},
        };
        return matchPatterns(cmd, patterns);
    }

    private static String[] parseGenericMessage(String cmd) {
        String[][] patterns = {
            {"^(.+?)\\s*(?:ke|কে)\\s+message\\s+pathao\\s+(.+)$"},
        };
        return matchPatterns(cmd, patterns);
    }

    /** "niloy re call de", "niloy ke call koro", "call koro niloy ke", "call niloy" */
    private static String parseCall(String cmd) {
        String[][] patterns = {
            {"^(.+?)\\s*(?:ke|re|কে|রে)\\s+(?:call|phone|কল|ফোন)\\s*(?:de|dao|koro|দে|দাও|করো)?$"},
            {"^(?:call|phone|কল|ফোন)\\s+(?:koro|dao|de|করো|দাও|দে)?\\s*(.+?)(?:\\s*(?:ke|re|কে|রে))?$"},
        };
        String[] m = matchPatterns(cmd, patterns);
        if (m == null) return null;
        String target = m[0].trim();
        if (target.isEmpty() || target.equals("koro") || target.equals("dao")
                || target.contains("history") || target.contains("kholo")
                || target.contains("list")) return null;
        return target;
    }

    private static String[] matchPatterns(String cmd, String[][] patterns) {
        for (String[] p : patterns) {
            Matcher m = Pattern.compile(p[0]).matcher(cmd);
            if (m.matches()) {
                String name = m.group(1).trim();
                String rest = m.groupCount() >= 2 && m.group(2) != null
                        ? m.group(2).trim() : "";
                if (!name.isEmpty() && !name.equals("kholo") && !name.equals("open")) {
                    return new String[]{name, rest};
                }
            }
        }
        return null;
    }

    // ---------- fuzzy contact matching ----------

    private static final String[] FILLER_TOKENS = {
            "fnd", "frnd", "friend", "bhai", "vai", "bro", "brother", "sir",
            "mama", "chacha", "kaka", "apu", "didi", "office", "home",
            "personal", "old", "new", "number", "sim", "gp", "bl", "robi",
            "airtel", "banglalink", "teletalk", "bd", "bangladesh"
    };

    /** "niloy92" -> "niloy", "niloy fnd" -> "niloy", "Niloy Bhai" -> "niloy" */
    static String normalizeName(String name) {
        String n = name.toLowerCase(Locale.ROOT)
                .replaceAll("[0-9০-৯]", " ")
                .replaceAll("[^a-z\\u0980-\\u09FF\\s]", " ");
        StringBuilder sb = new StringBuilder();
        for (String token : n.trim().split("\\s+")) {
            boolean filler = false;
            for (String f : FILLER_TOKENS) {
                if (token.equals(f)) { filler = true; break; }
            }
            if (!filler && !token.isEmpty()) {
                if (sb.length() > 0) sb.append(' ');
                sb.append(token);
            }
        }
        String result = sb.toString().trim();
        // Contact saved only as "Mama"/"Apu"/"Bhai": keep the name itself.
        if (result.isEmpty()) result = n.trim().replaceAll("\\s+", " ");
        return result;
    }

    private static int nameScore(String contactName, String targetNorm) {
        String norm = normalizeName(contactName);
        if (norm.isEmpty() || targetNorm.isEmpty()) return 0;
        if (norm.equals(targetNorm)) return 100;
        if (norm.startsWith(targetNorm + " ")) return 90;
        String first = norm.split("\\s+")[0];
        String targetFirst = targetNorm.split("\\s+")[0];
        if (first.equals(targetFirst)) return 85;
        boolean allTokens = true;
        for (String t : targetNorm.split("\\s+")) {
            if (!(" " + norm + " ").contains(" " + t + " ")) { allTokens = false; break; }
        }
        if (allTokens) return 80;
        if (targetNorm.length() >= 4 && (" " + norm + " ").contains(" " + targetNorm + " ")) return 75;
        if (targetNorm.length() >= 4 && levenshtein(norm, targetNorm) <= 1) return 70;
        if (targetFirst.length() >= 4 && levenshtein(first, targetFirst) <= 1) return 65;
        return 0;
    }

    private static int levenshtein(String a, String b) {
        int[][] dp = new int[a.length() + 1][b.length() + 1];
        for (int i = 0; i <= a.length(); i++) dp[i][0] = i;
        for (int j = 0; j <= b.length(); j++) dp[0][j] = j;
        for (int i = 1; i <= a.length(); i++) {
            for (int j = 1; j <= b.length(); j++) {
                int cost = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                dp[i][j] = Math.min(Math.min(dp[i - 1][j] + 1, dp[i][j - 1] + 1),
                        dp[i - 1][j - 1] + cost);
            }
        }
        return dp[a.length()][b.length()];
    }

    /**
     * Returns the best-matching contacts (name -> phone or email).
     * Only contacts tied at the top score are returned, deduped by value,
     * so the caller can ask "konta?" when there are several.
     */
    private static LinkedHashMap<String, String> findContactsFuzzy(
            Context ctx, String spokenName, boolean wantEmail) {
        String target = normalizeName(spokenName);
        LinkedHashMap<String, String> best = new LinkedHashMap<>();
        int bestScore = 0;

        Uri uri = wantEmail
                ? ContactsContract.CommonDataKinds.Email.CONTENT_URI
                : ContactsContract.CommonDataKinds.Phone.CONTENT_URI;
        String nameCol = wantEmail
                ? ContactsContract.CommonDataKinds.Email.DISPLAY_NAME
                : ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME;
        String valueCol = wantEmail
                ? ContactsContract.CommonDataKinds.Email.ADDRESS
                : ContactsContract.CommonDataKinds.Phone.NUMBER;

        Cursor cursor = ctx.getContentResolver().query(uri,
                new String[]{nameCol, valueCol}, null, null, nameCol + " ASC");
        if (cursor != null) {
            while (cursor.moveToNext()) {
                String name = cursor.getString(0);
                String value = cursor.getString(1);
                if (name == null || value == null) continue;
                int score = nameScore(name, target);
                if (score < 60) continue;
                String dedupeKey = wantEmail
                        ? value.toLowerCase(Locale.ROOT)
                        : String.valueOf(normalizeBdNumber(value));
                if (score > bestScore) {
                    bestScore = score;
                    best.clear();
                    best.put(name, value);
                } else if (score == bestScore) {
                    boolean duplicate = false;
                    for (String existing : best.values()) {
                        String existingKey = wantEmail
                                ? existing.toLowerCase(Locale.ROOT)
                                : String.valueOf(normalizeBdNumber(existing));
                        if (existingKey.equals(dedupeKey)) {
                            duplicate = true;
                            break;
                        }
                    }
                    if (!duplicate && best.size() < 5) {
                        // Same saved name, different number: label by last digits
                        // so the user can tell them apart when choosing.
                        String key = name;
                        if (best.containsKey(key)) {
                            String digitsOnly = value.replaceAll("[^0-9]", "");
                            String tail = digitsOnly.length() >= 4
                                    ? digitsOnly.substring(digitsOnly.length() - 4)
                                    : value;
                            key = name + " (" + tail + ")";
                        }
                        best.put(key, value);
                    }
                }
            }
            cursor.close();
        }
        return best;
    }

    /** 01712345678 -> +8801712345678 ; 88017... -> +88017... ; +880... stays. */
    private static String normalizeBdNumber(String raw) {
        String n = raw.replaceAll("[^0-9+]", "");
        if (n.startsWith("+")) return n.length() >= 8 ? n : null;
        if (n.length() >= 3 && n.length() <= 6) return n; // short codes: 999, 16247
        if (n.startsWith("880")) return "+" + n;
        if (n.startsWith("01") && n.length() == 11) return "+880" + n.substring(1);
        if (n.startsWith("1") && n.length() == 10) return "+880" + n;
        return n.length() >= 7 ? "+" + n : null;
    }

    // ---------- misc actions ----------

    private static String mediaKey(Context ctx, int keyCode, String reply) {
        AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
        am.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, keyCode));
        am.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, keyCode));
        return reply;
    }

    private static String setAlarm(Context ctx, String cmd) {
        Matcher m = Pattern.compile("(\\d{1,2})(?::(\\d{2}))?").matcher(cmd);
        if (!m.find()) return "Koytay alarm dibo bolo, jemon: sokal 7 tay alarm dao.";
        int hour = Integer.parseInt(m.group(1));
        int minute = m.group(2) != null ? Integer.parseInt(m.group(2)) : 0;
        if (cmd.contains("sare") || cmd.contains("সাড়ে")) minute = 30;
        if (hour > 23 || minute > 59) {
            return "Time ta thik nai. Jemon bolo: sokal 7 tay alarm dao.";
        }
        if (containsAny(cmd, "bikel", "sandha", "pm", "বিকেল", "সন্ধ্যা") && hour < 12) {
            hour += 12;
        }
        if (containsAny(cmd, "rat", "রাত")) {
            if (hour == 12) hour = 0;
            else if (hour < 12) hour += 12;
        }
        if (containsAny(cmd, "dupur", "দুপুর") && hour < 12) hour += 12;
        Intent i = new Intent(AlarmClock.ACTION_SET_ALARM)
                .putExtra(AlarmClock.EXTRA_HOUR, hour)
                .putExtra(AlarmClock.EXTRA_MINUTES, minute)
                .putExtra(AlarmClock.EXTRA_MESSAGE, "Aira alarm")
                .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        ctx.startActivity(i);
        return String.format(Locale.ENGLISH, "Alarm dilam %d:%02d te.", hour, minute);
    }

    private static String setTimer(Context ctx, String cmd) {
        Matcher m = Pattern.compile("(\\d+)\\s*(minute|min|second|sec|মিনিট|সেকেন্ড)")
                .matcher(cmd);
        if (!m.find()) {
            Matcher bare = Pattern.compile("(\\d+)").matcher(cmd);
            if (bare.find()) {
                int mins = Integer.parseInt(bare.group(1));
                Intent i = new Intent(AlarmClock.ACTION_SET_TIMER)
                        .putExtra(AlarmClock.EXTRA_LENGTH, mins * 60)
                        .putExtra(AlarmClock.EXTRA_MESSAGE, "Aira timer")
                        .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                ctx.startActivity(i);
                return mins + " minute er timer dilam.";
            }
            return "Koto minute er timer bolo, jemon: 5 minute timer dao.";
        }
        int amount = Integer.parseInt(m.group(1));
        boolean seconds = containsAny(m.group(2), "second", "sec", "সেকেন্ড");
        int totalSeconds = seconds ? amount : amount * 60;
        Intent i = new Intent(AlarmClock.ACTION_SET_TIMER)
                .putExtra(AlarmClock.EXTRA_LENGTH, totalSeconds)
                .putExtra(AlarmClock.EXTRA_MESSAGE, "Aira timer")
                .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        ctx.startActivity(i);
        return amount + (seconds ? " second" : " minute") + " er timer dilam.";
    }

    private static String setTorch(Context ctx, boolean on) {
        try {
            CameraManager cm = (CameraManager) ctx.getSystemService(Context.CAMERA_SERVICE);
            for (String id : cm.getCameraIdList()) {
                if (cm.getCameraCharacteristics(id)
                        .get(android.hardware.camera2.CameraCharacteristics.FLASH_INFO_AVAILABLE)
                        == Boolean.TRUE) {
                    cm.setTorchMode(id, on);
                    torchOn = on;
                    return on ? "Torch jaliye dilam." : "Torch bondho kore dilam.";
                }
            }
            return "Ei phone e torch pai nai.";
        } catch (CameraAccessException e) {
            return "Torch jalate parlam na, camera onno app use kortese mone hoy.";
        }
    }

    // ---------- small helpers ----------

    private interface AccessAction {
        boolean run(ControlAccessibilityService svc);
    }

    private static String accessibility(Context ctx, AccessAction action, String successMsg) {
        ControlAccessibilityService svc = ControlAccessibilityService.get();
        if (svc == null) {
            ctx.startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            return "Age Accessibility settings theke \"Aira\" on kore dao, tarpor abar bolo.";
        }
        return action.run(svc) ? successMsg : "Kaj ta holo na, abar try koro.";
    }

    private static String extractAfter(String cmd, String... prefixes) {
        for (String p : prefixes) {
            if (cmd.startsWith(p)) return cmd.substring(p.length()).trim();
        }
        return null;
    }

    private static String extractSearchQuery(String cmd) {
        String[] prefixes = {"search koro ", "search ", "google e search koro ", "google search "};
        for (String p : prefixes) {
            if (cmd.startsWith(p)) return cmd.substring(p.length()).trim();
        }
        if (cmd.contains(" search koro")) {
            return cmd.replace(" search koro", "").replace("google e ", "").trim();
        }
        return null;
    }

    private static String extractYouTubeQuery(String cmd) {
        String q = cmd;
        // quoted part wins: search kor "raad vai yt" ...
        int first = q.indexOf('"');
        int last = q.lastIndexOf('"');
        if (first >= 0 && last > first) {
            return q.substring(first + 1, last).trim();
        }
        q = q.replaceAll("(?i)youtube( open)?( kore)?( e)?", " ")
                .replaceAll("(?i)search( koro| kor| kore)?", " ")
                .replaceAll("(?i)\\b(open|kore|kholo|chalao|video|channel|chanal)\\b", " ")
                .replaceAll("\\s+", " ").trim();
        if (q.length() < 2) return null;
        if (!cmd.contains("search")) return null;
        return q;
    }

    private static String extractAppName(String cmd) {
        String[] suffixes = {" kholo", " open koro", " chalao", " খোলো", " চালাও"};
        for (String s : suffixes) {
            if (cmd.endsWith(s)) return cmd.substring(0, cmd.length() - s.length()).trim();
        }
        if (cmd.startsWith("open ")) return cmd.substring(5).trim();
        if (cmd.startsWith("kholo ")) return cmd.substring(6).trim();
        return null;
    }

    /** Screen AI task after "screen dekhe / screen e / joyride mode ...",
     *  preserving the original casing (for typing). Null = not a screen command. */
    private static String extractScreenTask(String cmd, String rawInput) {
        // Only at the start, so a message body containing "screen dekhe"
        // (e.g. WhatsApp e bolo screen dekhe asho) is never hijacked.
        boolean trigger = cmd.startsWith("screen dekhe") || cmd.startsWith("স্ক্রিন দেখে")
                || cmd.startsWith("screen control") || cmd.startsWith("screen agent")
                || cmd.startsWith("joyride mode")
                || cmd.startsWith("screen e ") || cmd.startsWith("screen-e ");
        if (!trigger) return null;
        Matcher m = Pattern.compile(
                "(?i)(screen\\s*(dekhe|control|agent|e\\b|-e\\b)|joyride\\s*mode|স্ক্রিন\\s*দেখে)[\\s,:-]*")
                .matcher(rawInput);
        String task = m.find() ? rawInput.substring(m.end()).trim() : rawInput.trim();
        return task.replaceAll("[।.!?]+$", "").trim();
    }

    /** For ScreenAgent's open_app action. Returns the app label or null. */
    public static String openAppByNamePublic(Context ctx, String appName) {
        return openAppByName(ctx, appName);
    }

    private static String openAppByName(Context ctx, String appName) {
        PackageManager pm = ctx.getPackageManager();
        Intent main = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> apps = pm.queryIntentActivities(main, 0);
        String target = appName.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
        if (target.isEmpty()) return null;
        ResolveInfo best = null;
        int bestScore = 0;
        for (ResolveInfo info : apps) {
            String label = info.loadLabel(pm).toString()
                    .toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
            if (label.isEmpty()) continue;
            int score = label.equals(target) ? 100
                    : label.startsWith(target) ? 80
                    : label.contains(target) ? 60 : 0;
            if (score > bestScore) {
                bestScore = score;
                best = info;
            }
        }
        if (best == null) return null;
        Intent launch = pm.getLaunchIntentForPackage(best.activityInfo.packageName);
        if (launch == null) return null;
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        ctx.startActivity(launch);
        return best.loadLabel(pm).toString();
    }

    private static boolean containsAny(String cmd, String... needles) {
        for (String n : needles) {
            if (cmd.contains(n)) return true;
        }
        return false;
    }

    private static boolean isExactish(String cmd, String... options) {
        for (String o : options) {
            if (cmd.equals(o)) return true;
        }
        return false;
    }
}

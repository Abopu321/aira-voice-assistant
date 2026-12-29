package com.afran.voicecontrol;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;

import java.util.ArrayList;
import java.util.List;

/**
 * Aira's persistent memory: facts the user tells her to remember,
 * recent conversation history, and her settings. Everything is stored
 * on the phone only (SharedPreferences) and survives app restarts.
 */
public class AiraMemory {

    private static final String PREFS = "aira";
    private static final String KEY_MEMORIES = "memories";
    private static final String KEY_HISTORY = "history";
    private static final String KEY_CONFIRM = "confirm_actions";
    private static final String KEY_CONVERSATION = "conversation_mode";
    private static final int MAX_HISTORY = 20;

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    // ---------- long-term facts ----------

    public static List<String> memories(Context ctx) {
        List<String> out = new ArrayList<>();
        try {
            JSONArray arr = new JSONArray(prefs(ctx).getString(KEY_MEMORIES, "[]"));
            for (int i = 0; i < arr.length(); i++) out.add(arr.getString(i));
        } catch (Exception ignored) {
        }
        return out;
    }

    public static void remember(Context ctx, String fact) {
        List<String> list = memories(ctx);
        if (!list.contains(fact)) list.add(fact);
        saveList(ctx, KEY_MEMORIES, list);
    }

    /** Removes memories containing the given text. Returns how many were removed. */
    public static int forgetMatching(Context ctx, String text) {
        List<String> list = memories(ctx);
        int before = list.size();
        String needle = text.toLowerCase().trim();
        list.removeIf(m -> {
            for (String token : m.toLowerCase().split("[^\\p{L}\\p{N}]+")) {
                if (token.equals(needle)) return true;
            }
            return m.toLowerCase().contains(needle) && needle.length() >= 4;
        });
        saveList(ctx, KEY_MEMORIES, list);
        return before - list.size();
    }

    public static void forgetAll(Context ctx) {
        saveList(ctx, KEY_MEMORIES, new ArrayList<>());
        saveList(ctx, KEY_HISTORY, new ArrayList<>());
    }

    // ---------- conversation history ----------

    public static void addHistory(Context ctx, String userText, String airaReply) {
        List<String> list = history(ctx);
        list.add("User: " + userText);
        list.add("Aira: " + airaReply);
        while (list.size() > MAX_HISTORY) list.remove(0);
        saveList(ctx, KEY_HISTORY, list);
    }

    public static List<String> history(Context ctx) {
        List<String> out = new ArrayList<>();
        try {
            JSONArray arr = new JSONArray(prefs(ctx).getString(KEY_HISTORY, "[]"));
            for (int i = 0; i < arr.length(); i++) out.add(arr.getString(i));
        } catch (Exception ignored) {
        }
        return out;
    }

    /** Context block fed to the AI brain so she remembers across sessions. */
    public static String contextForAi(Context ctx) {
        StringBuilder sb = new StringBuilder();
        List<String> mem = memories(ctx);
        if (!mem.isEmpty()) {
            sb.append("\nThings you remember about the user:\n");
            int from = Math.max(0, mem.size() - 20);
            for (int i = from; i < mem.size(); i++) {
                sb.append("- ").append(mem.get(i)).append("\n");
            }
        }
        List<String> hist = history(ctx);
        if (!hist.isEmpty()) {
            sb.append("\nRecent conversation:\n");
            for (String h : hist) sb.append(h).append("\n");
        }
        return sb.toString();
    }

    // ---------- settings ----------

    /** Ask "ha bolo?" before call/SMS/WhatsApp/email/lock. Default ON. */
    public static boolean confirmActions(Context ctx) {
        return prefs(ctx).getBoolean(KEY_CONFIRM, true);
    }

    public static void setConfirmActions(Context ctx, boolean on) {
        prefs(ctx).edit().putBoolean(KEY_CONFIRM, on).apply();
    }

    /** Keep listening after each reply for natural back-and-forth chat. */
    public static boolean conversationMode(Context ctx) {
        return prefs(ctx).getBoolean(KEY_CONVERSATION, false);
    }

    public static void setConversationMode(Context ctx, boolean on) {
        prefs(ctx).edit().putBoolean(KEY_CONVERSATION, on).apply();
    }

    private static void saveList(Context ctx, String key, List<String> list) {
        JSONArray arr = new JSONArray();
        for (String s : list) arr.put(s);
        prefs(ctx).edit().putString(key, arr.toString()).apply();
    }
}

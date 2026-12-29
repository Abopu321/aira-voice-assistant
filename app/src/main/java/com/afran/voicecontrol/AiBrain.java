package com.afran.voicecontrol;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.Executors;

/**
 * Aira's AI brain (optional). If the user saves a free Gemini API key
 * (from aistudio.google.com/apikey), any command the built-in parser
 * doesn't understand is sent to the AI, which either:
 *   - translates it into one of Aira's known commands, or
 *   - answers the question directly ("ANSWER: ...").
 * The key is stored only on the phone (SharedPreferences).
 */
public class AiBrain {

    private static final String PREFS = "aira";
    private static final String KEY_API = "gemini_api_key";
    private static final String[] MODELS = {
            "gemini-2.5-flash", "gemini-flash-latest", "gemini-2.0-flash"
    };
    private static final java.util.concurrent.ExecutorService EXECUTOR =
            Executors.newSingleThreadExecutor();

    public interface Callback {
        void onResult(String aiOutput);
    }

    public static boolean hasKey(Context ctx) {
        return !getKey(ctx).isEmpty();
    }

    public static String getKey(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString(KEY_API, "").trim();
    }

    public static void saveKey(Context ctx, String key) {
        SharedPreferences.Editor e =
                ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit();
        e.putString(KEY_API, key.replaceAll("\\s+", "")).apply();
    }

    private static final String SYSTEM_PROMPT =
            "You are Aira, a Bangladeshi voice assistant controlling an Android phone. "
            + "The user speaks Bangla, Banglish (Bangla in English letters) or English. "
            + "Convert the user's request into EXACTLY ONE of these commands, outputting "
            + "only the command, nothing else:\n"
            + "- <app name> kholo            (open an app)\n"
            + "- whatsapp e <name> ke bolo <message>\n"
            + "- <name> ke sms pathao <message>\n"
            + "- <name> ke email pathao <message>\n"
            + "- <name> ke call koro\n"
            + "- torch on / torch off\n"
            + "- volume baraw / volume komaw / mute\n"
            + "- brightness baraw / brightness komaw\n"
            + "- home jao / back jao / scroll down / scroll up / screenshot nao / phone lock koro\n"
            + "- camera kholo / wifi / bluetooth / settings kholo\n"
            + "- search koro <query>\n"
            + "- likho <text>                (type text into the focused field)\n"
            + "- gan chalao / gan bondho / porer gan\n"
            + "- koyta baje\n"
            + "If the user is asking a question or chatting (not a phone action), "
            + "reply with: ANSWER: <short friendly answer in the same language style "
            + "the user used, max 2 sentences>\n"
            + "Never explain. Output only the command or the ANSWER line.";

    public static void askAsync(Context ctx, String userText, Callback callback) {
        String apiKey = getKey(ctx);
        Handler main = new Handler(Looper.getMainLooper());
        EXECUTOR.execute(() -> {
            String result;
            try {
                result = callGemini(apiKey, userText, AiraMemory.contextForAi(ctx));
            } catch (Exception e) {
                result = "ANSWER: Sorry, AI brain e connect korte parlam na ("
                        + e.getClass().getSimpleName() + "). Internet check koro.";
            }
            String finalResult = result;
            main.post(() -> callback.onResult(finalResult));
        });
    }

    private static String callGemini(String apiKey, String userText, String memoryContext) throws Exception {
        String lastError = "";
        for (String model : MODELS) {
            String[] outcome = callModel(apiKey, model, userText, memoryContext);
            if (outcome[0] != null) return outcome[0];
            lastError = outcome[1];
            // Only try the next model when this one is unavailable.
            if (!lastError.contains("(404)") && !lastError.contains("(400)")) break;
        }
        return "ANSWER: " + lastError;
    }

    /** Returns {result, null} on success or {null, errorMessage}. */
    private static String[] callModel(String apiKey, String model,
                                      String userText, String memoryContext) throws Exception {
        URL url = new URL("https://generativelanguage.googleapis.com/v1beta/models/"
                + model + ":generateContent");
        HttpURLConnection conn = (HttpURLConnection) url.openConnection();
        conn.setRequestMethod("POST");
        conn.setRequestProperty("Content-Type", "application/json");
        conn.setRequestProperty("x-goog-api-key", apiKey);
        conn.setConnectTimeout(15000);
        conn.setReadTimeout(30000);
        conn.setDoOutput(true);

        JSONObject body = new JSONObject();
        JSONObject system = new JSONObject();
        system.put("parts", new JSONArray().put(
                new JSONObject().put("text", SYSTEM_PROMPT + memoryContext)));
        body.put("systemInstruction", system);
        JSONObject content = new JSONObject();
        content.put("parts", new JSONArray().put(
                new JSONObject().put("text", userText)));
        body.put("contents", new JSONArray().put(content));

        try (OutputStream os = conn.getOutputStream()) {
            os.write(body.toString().getBytes(StandardCharsets.UTF_8));
        }

        int code = conn.getResponseCode();
        java.io.InputStream stream = code == 200
                ? conn.getInputStream() : conn.getErrorStream();
        if (stream == null) {
            return new String[]{null, "AI API error (" + code + "). API key ta thik ache kina dekho."};
        }
        BufferedReader reader = new BufferedReader(new InputStreamReader(
                stream, StandardCharsets.UTF_8));
        StringBuilder sb = new StringBuilder();
        String line;
        while ((line = reader.readLine()) != null) sb.append(line);
        reader.close();

        if (code != 200) {
            String detail = "";
            try {
                detail = new JSONObject(sb.toString()).getJSONObject("error")
                        .optString("message", "");
            } catch (Exception ignored) {
            }
            if (detail.length() > 140) detail = detail.substring(0, 140);
            return new String[]{null, "AI API error (" + code + ")"
                    + (detail.isEmpty() ? "" : ": " + detail)};
        }
        JSONObject resp = new JSONObject(sb.toString());
        if (!resp.has("candidates") || resp.getJSONArray("candidates").length() == 0) {
            return new String[]{"ANSWER: Eita niye ami bolte parbo na, onno kichu bolo.", null};
        }
        return new String[]{resp.getJSONArray("candidates").getJSONObject(0)
                .getJSONObject("content").getJSONArray("parts")
                .getJSONObject(0).getString("text").trim()
                .replaceAll("(?s)```[a-z]*", "").replace("`", "").trim(), null};
    }
}

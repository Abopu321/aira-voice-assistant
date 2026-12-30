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
    // Free-tier Gemini models (Dec 2026). gemini-2.5-flash is deprecated.
    private static final String[] MODELS = {
            "gemini-3.8-flash", "gemini-3.6-flash", "gemini-3.5-flash-lite",
            "gemini-4-hydrogen", "gemini-flash-latest"
    };

    public static final String[] PROVIDERS = {"gemini", "groq", "openai"};

    public static String provider(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString("ai_provider", "gemini");
    }

    public static void setProvider(Context ctx, String provider) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString("ai_provider", provider).apply();
    }

    public static String keyFor(Context ctx, String provider) {
        if ("gemini".equals(provider)) return getKey(ctx);
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString("api_key_" + provider, "").trim();
    }

    public static void saveKeyFor(Context ctx, String provider, String key) {
        if ("gemini".equals(provider)) {
            saveKey(ctx, key);
            return;
        }
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString("api_key_" + provider, key.replaceAll("\\s+", ""))
                .apply();
    }
    private static final java.util.concurrent.ExecutorService EXECUTOR =
            Executors.newSingleThreadExecutor();

    public interface Callback {
        void onResult(String aiOutput);
    }

    public static boolean hasKey(Context ctx) {
        return !keyFor(ctx, provider(ctx)).isEmpty();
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
            + "- screen dekhe <task>       (look at the screen and do a "
            + "multi-step task inside apps, e.g. screen dekhe YouTube khule "
            + "lofi gan search koro)\n"
            + "If the user is asking a question or chatting (not a phone action), "
            + "reply with: ANSWER: <short friendly answer in the same language style "
            + "the user used, max 2 sentences>\n"
            + "Never explain. Output only the command or the ANSWER line.";

    public static void askAsync(Context ctx, String userText, Callback callback) {
        String provider = provider(ctx);
        String apiKey = keyFor(ctx, provider);
        Handler main = new Handler(Looper.getMainLooper());
        EXECUTOR.execute(() -> {
            String result;
            try {
                result = "gemini".equals(provider)
                        ? callGemini(apiKey, userText, AiraMemory.contextForAi(ctx))
                        : callOpenAiCompatible(provider, apiKey, userText,
                                AiraMemory.contextForAi(ctx));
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

    /** Groq and OpenAI share the OpenAI chat-completions format. */
    private static String callOpenAiCompatible(String provider, String apiKey,
                                               String userText,
                                               String memoryContext) throws Exception {
        boolean groq = "groq".equals(provider);
        String endpoint = groq
                ? "https://api.groq.com/openai/v1/chat/completions"
                : "https://api.openai.com/v1/chat/completions";
        String[] models = groq
                ? new String[]{"openai/gpt-oss-20b", "openai/gpt-oss-120b",
                        "qwen/qwen3.8-27b"}
                : new String[]{"gpt-5-mini", "gpt-4o-mini"};
        String lastError = "";
        for (String model : models) {
            HttpURLConnection conn = (HttpURLConnection)
                    new URL(endpoint).openConnection();
            conn.setRequestMethod("POST");
            conn.setRequestProperty("Content-Type", "application/json");
            conn.setRequestProperty("Authorization", "Bearer " + apiKey);
            conn.setConnectTimeout(15000);
            conn.setReadTimeout(30000);
            conn.setDoOutput(true);
            JSONObject body = new JSONObject();
            body.put("model", model);
            JSONArray messages = new JSONArray();
            messages.put(new JSONObject().put("role", "system")
                    .put("content", SYSTEM_PROMPT + memoryContext));
            messages.put(new JSONObject().put("role", "user")
                    .put("content", userText));
            body.put("messages", messages);
            body.put("max_tokens", 300);
            try (OutputStream os = conn.getOutputStream()) {
                os.write(body.toString().getBytes(StandardCharsets.UTF_8));
            }
            int code = conn.getResponseCode();
            java.io.InputStream stream = code == 200
                    ? conn.getInputStream() : conn.getErrorStream();
            StringBuilder sb = new StringBuilder();
            if (stream != null) {
                try (BufferedReader reader = new BufferedReader(
                        new InputStreamReader(stream, StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = reader.readLine()) != null) sb.append(line);
                }
            }
            if (code == 200) {
                JSONObject resp = new JSONObject(sb.toString());
                return resp.getJSONArray("choices").getJSONObject(0)
                        .getJSONObject("message").getString("content").trim()
                        .replaceAll("(?s)```[a-z]*", "").replace("`", "").trim();
            }
            String detail = "";
            try {
                detail = new JSONObject(sb.toString()).getJSONObject("error")
                        .optString("message", "");
            } catch (Exception ignored) {
            }
            if (detail.length() > 140) detail = detail.substring(0, 140);
            lastError = provider + " API error (" + code + ")"
                    + (detail.isEmpty() ? "" : ": " + detail);
            if (code != 404 && code != 400) break;
        }
        return "ANSWER: " + lastError;
    }

    // ---------- Screen AI vision (blocking; call from a worker thread) ----------

    /** Which provider Screen AI will use: Gemini first (free + vision). */
    public static String screenProvider(Context ctx) {
        if (!getKey(ctx).isEmpty()) return "gemini";
        return provider(ctx);
    }

    public static boolean hasScreenKey(Context ctx) {
        return !keyFor(ctx, screenProvider(ctx)).isEmpty();
    }

    /**
     * Send a prompt plus an optional base64 JPEG screenshot, return the
     * model's raw text. On failure returns "ERROR: ..." (never throws).
     * Groq models here are text-only, so the image is dropped for Groq
     * and the caller relies on the accessibility element list instead.
     */
    public static String askVisionBlocking(Context ctx, String prompt,
                                           String base64Jpeg) {
        String provider = screenProvider(ctx);
        String apiKey = keyFor(ctx, provider);
        if (apiKey.isEmpty()) return "ERROR: API key nai";
        try {
            if ("gemini".equals(provider)) {
                return callGeminiVision(apiKey, prompt, base64Jpeg);
            }
            return callOpenAiVision(provider, apiKey, prompt,
                    "groq".equals(provider) ? null : base64Jpeg);
        } catch (Exception e) {
            return "ERROR: " + e.getClass().getSimpleName();
        }
    }

    private static String callGeminiVision(String apiKey, String prompt,
                                           String base64Jpeg) throws Exception {
        String lastError = "";
        for (String model : MODELS) {
            URL url = new URL("https://generativelanguage.googleapis.com/v1beta/models/"
                    + model + ":generateContent");
            HttpURLConnection conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("POST");
            conn.setRequestProperty("Content-Type", "application/json");
            conn.setRequestProperty("x-goog-api-key", apiKey);
            conn.setConnectTimeout(15000);
            conn.setReadTimeout(45000);
            conn.setDoOutput(true);

            JSONArray parts = new JSONArray();
            parts.put(new JSONObject().put("text", prompt));
            if (base64Jpeg != null) {
                parts.put(new JSONObject().put("inline_data", new JSONObject()
                        .put("mime_type", "image/jpeg")
                        .put("data", base64Jpeg)));
            }
            JSONObject body = new JSONObject();
            body.put("contents", new JSONArray().put(
                    new JSONObject().put("parts", parts)));
            body.put("generationConfig", new JSONObject()
                    .put("temperature", 0.1)
                    .put("responseMimeType", "application/json"));
            try (OutputStream os = conn.getOutputStream()) {
                os.write(body.toString().getBytes(StandardCharsets.UTF_8));
            }
            int code = conn.getResponseCode();
            String respText = readAll(code == 200
                    ? conn.getInputStream() : conn.getErrorStream());
            if (code == 200) {
                JSONObject resp = new JSONObject(respText);
                if (!resp.has("candidates") || resp.getJSONArray("candidates").length() == 0) {
                    return "ERROR: AI kono answer dilo na";
                }
                return resp.getJSONArray("candidates").getJSONObject(0)
                        .getJSONObject("content").getJSONArray("parts")
                        .getJSONObject(0).getString("text").trim();
            }
            lastError = "Gemini API error (" + code + ")"
                    + errorDetail(respText);
            if (code != 404 && code != 400) break;
        }
        return "ERROR: " + lastError;
    }

    private static String callOpenAiVision(String provider, String apiKey,
                                           String prompt,
                                           String base64Jpeg) throws Exception {
        boolean groq = "groq".equals(provider);
        String endpoint = groq
                ? "https://api.groq.com/openai/v1/chat/completions"
                : "https://api.openai.com/v1/chat/completions";
        String[] models = groq
                ? new String[]{"openai/gpt-oss-20b", "openai/gpt-oss-120b",
                        "qwen/qwen3.8-27b"}
                : new String[]{"gpt-5-mini", "gpt-4o-mini"};
        String lastError = "";
        for (String model : models) {
            HttpURLConnection conn = (HttpURLConnection)
                    new URL(endpoint).openConnection();
            conn.setRequestMethod("POST");
            conn.setRequestProperty("Content-Type", "application/json");
            conn.setRequestProperty("Authorization", "Bearer " + apiKey);
            conn.setConnectTimeout(15000);
            conn.setReadTimeout(45000);
            conn.setDoOutput(true);
            JSONArray content = new JSONArray();
            content.put(new JSONObject().put("type", "text").put("text", prompt));
            if (base64Jpeg != null) {
                content.put(new JSONObject().put("type", "image_url")
                        .put("image_url", new JSONObject().put("url",
                                "data:image/jpeg;base64," + base64Jpeg)));
            }
            JSONObject body = new JSONObject();
            body.put("model", model);
            body.put("messages", new JSONArray().put(new JSONObject()
                    .put("role", "user").put("content", content)));
            body.put("max_tokens", 500);
            body.put("temperature", 0.1);
            try (OutputStream os = conn.getOutputStream()) {
                os.write(body.toString().getBytes(StandardCharsets.UTF_8));
            }
            int code = conn.getResponseCode();
            String respText = readAll(code == 200
                    ? conn.getInputStream() : conn.getErrorStream());
            if (code == 200) {
                JSONObject resp = new JSONObject(respText);
                return resp.getJSONArray("choices").getJSONObject(0)
                        .getJSONObject("message").getString("content").trim();
            }
            lastError = provider + " API error (" + code + ")"
                    + errorDetail(respText);
            if (code != 404 && code != 400) break;
        }
        return "ERROR: " + lastError;
    }

    private static String readAll(java.io.InputStream stream) throws Exception {
        if (stream == null) return "";
        StringBuilder sb = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) sb.append(line);
        }
        return sb.toString();
    }

    private static String errorDetail(String respText) {
        try {
            String detail = new JSONObject(respText).getJSONObject("error")
                    .optString("message", "");
            if (detail.length() > 140) detail = detail.substring(0, 140);
            return detail.isEmpty() ? "" : ": " + detail;
        } catch (Exception ignored) {
            return "";
        }
    }
}

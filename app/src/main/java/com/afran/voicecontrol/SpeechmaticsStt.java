package com.afran.voicecontrol;

import android.content.Context;
import android.content.SharedPreferences;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Speechmatics speech-to-text (batch API, Bengali enhanced model).
 * Records until ~1.2s of silence, uploads WAV, polls for transcript.
 * The API key is entered by the user in Settings and stored on-device.
 */
public class SpeechmaticsStt {

    public interface Callback {
        void onResult(String text);
        void onError(String message);
    }

    private static final String[] HOSTS = {
            "https://eu1.asr.api.speechmatics.com/v2",
            "https://asr.api.speechmatics.com/v2",
            "https://eu2.asr.api.speechmatics.com/v2",
            "https://us1.asr.api.speechmatics.com/v2"
    };
    private static String base = HOSTS[0];
    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor();
    private static volatile boolean recording = false;
    private static volatile boolean stopRequested = false;

    public static String getKey(Context ctx) {
        return ctx.getSharedPreferences("aira", Context.MODE_PRIVATE)
                .getString("speechmatics_api_key", "").trim();
    }

    public static void saveKey(Context ctx, String key) {
        SharedPreferences.Editor e =
                ctx.getSharedPreferences("aira", Context.MODE_PRIVATE).edit();
        e.putString("speechmatics_api_key", key.replaceAll("\\s+", "")).apply();
    }

    public static boolean enabled(Context ctx) {
        return ctx.getSharedPreferences("aira_voice", Context.MODE_PRIVATE)
                .getBoolean("speechmatics_enabled", false) && !getKey(ctx).isEmpty();
    }

    public static void setEnabled(Context ctx, boolean on) {
        ctx.getSharedPreferences("aira_voice", Context.MODE_PRIVATE).edit()
                .putBoolean("speechmatics_enabled", on).apply();
    }

    public static boolean isRecording() {
        return recording;
    }

    public static void stopRecording() {
        stopRequested = true;
    }

    public static void listen(Context ctx, Callback callback) {
        Handler main = new Handler(Looper.getMainLooper());
        String apiKey = getKey(ctx);
        recording = true;
        stopRequested = false;
        EXECUTOR.execute(() -> {
            try {
                byte[] wav = recordWav();
                recording = false;
                if (wav == null || wav.length < 8000) {
                    main.post(() -> callback.onError("Kichu shunte pai nai, abar bolo."));
                    return;
                }
                String jobId = null;
                Exception lastError = null;
                for (String host : HOSTS) {
                    base = host;
                    try {
                        jobId = createJob(apiKey, wav);
                        break;
                    } catch (Exception e) {
                        lastError = e;
                        if (e.getMessage() == null
                                || !e.getMessage().contains("key kaj")) throw e;
                    }
                }
                if (jobId == null) throw lastError;
                String transcript = pollTranscript(apiKey, jobId);
                if (transcript == null || transcript.trim().isEmpty()) {
                    main.post(() -> callback.onError("Speechmatics kichu bujhte parlo na."));
                } else {
                    String text = transcript.trim();
                    main.post(() -> callback.onResult(text));
                }
            } catch (Exception e) {
                recording = false;
                String msg = e.getMessage() != null ? e.getMessage()
                        : e.getClass().getSimpleName();
                main.post(() -> callback.onError("Speechmatics error: " + msg));
            }
        });
    }

    private static byte[] recordWav() throws Exception {
        int sampleRate = 16000;
        int minBuffer = AudioRecord.getMinBufferSize(sampleRate,
                AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
        AudioRecord recorder = new AudioRecord(MediaRecorder.AudioSource.MIC,
                sampleRate, AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT, Math.max(minBuffer * 2, 32000));
        ByteArrayOutputStream pcm = new ByteArrayOutputStream();
        short[] buffer = new short[1600];
        recorder.startRecording();
        long start = System.currentTimeMillis();
        long lastSpeech = start;
        boolean heardSpeech = false;
        double noiseFloor = 120;
        int frames = 0;
        try {
            while (!stopRequested) {
                int read = recorder.read(buffer, 0, buffer.length);
                if (read <= 0) continue;
                double sum = 0;
                for (int i = 0; i < read; i++) {
                    sum += (double) buffer[i] * buffer[i];
                    pcm.write(buffer[i] & 0xff);
                    pcm.write((buffer[i] >> 8) & 0xff);
                }
                double rms = Math.sqrt(sum / read);
                long now = System.currentTimeMillis();
                frames++;
                if (frames <= 3 && !heardSpeech) {
                    noiseFloor = Math.max(80, Math.min(noiseFloor, rms));
                }
                double threshold = Math.max(180, noiseFloor * 2.2);
                if (rms > threshold) {
                    heardSpeech = true;
                    lastSpeech = now;
                }
                if (heardSpeech && now - lastSpeech > 1600) break;
                if (!heardSpeech && now - start > 8000) break;
                if (now - start > 15000) break;
            }
        } finally {
            try {
                recorder.stop();
                recorder.release();
            } catch (Exception ignored) {
            }
        }
        if (!heardSpeech && !stopRequested) return null;
        return wavHeader(pcm.toByteArray(), sampleRate);
    }

    private static byte[] wavHeader(byte[] pcm, int sampleRate) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        int dataLen = pcm.length;
        out.write("RIFF".getBytes(StandardCharsets.US_ASCII));
        writeIntLE(out, 36 + dataLen);
        out.write("WAVEfmt ".getBytes(StandardCharsets.US_ASCII));
        writeIntLE(out, 16);
        writeShortLE(out, 1);
        writeShortLE(out, 1);
        writeIntLE(out, sampleRate);
        writeIntLE(out, sampleRate * 2);
        writeShortLE(out, 2);
        writeShortLE(out, 16);
        out.write("data".getBytes(StandardCharsets.US_ASCII));
        writeIntLE(out, dataLen);
        out.write(pcm);
        return out.toByteArray();
    }

    private static void writeIntLE(ByteArrayOutputStream out, int v) {
        out.write(v & 0xff);
        out.write((v >> 8) & 0xff);
        out.write((v >> 16) & 0xff);
        out.write((v >> 24) & 0xff);
    }

    private static void writeShortLE(ByteArrayOutputStream out, int v) {
        out.write(v & 0xff);
        out.write((v >> 8) & 0xff);
    }

    private static String createJob(String apiKey, byte[] wav) throws Exception {
        String boundary = "aira" + System.currentTimeMillis();
        HttpURLConnection conn = (HttpURLConnection)
                new URL(base + "/jobs").openConnection();
        conn.setRequestMethod("POST");
        conn.setRequestProperty("Authorization", "Bearer " + apiKey);
        conn.setRequestProperty("Content-Type",
                "multipart/form-data; boundary=" + boundary);
        conn.setConnectTimeout(15000);
        conn.setReadTimeout(30000);
        conn.setDoOutput(true);
        String config = "{\"type\":\"transcription\",\"transcription_config\":"
                + "{\"language\":\"bn\",\"operating_point\":\"enhanced\"}}";
        try (OutputStream os = conn.getOutputStream()) {
            os.write(("--" + boundary + "\r\n"
                    + "Content-Disposition: form-data; name=\"config\"\r\n\r\n"
                    + config + "\r\n").getBytes(StandardCharsets.UTF_8));
            os.write(("--" + boundary + "\r\n"
                    + "Content-Disposition: form-data; name=\"data_file\"; "
                    + "filename=\"command.wav\"\r\n"
                    + "Content-Type: audio/wav\r\n\r\n")
                    .getBytes(StandardCharsets.UTF_8));
            os.write(wav);
            os.write(("\r\n--" + boundary + "--\r\n")
                    .getBytes(StandardCharsets.UTF_8));
        }
        String body = readBody(conn);
        if (conn.getResponseCode() == 401 || conn.getResponseCode() == 403) {
            throw new Exception("key kaj korche na ("
                    + conn.getResponseCode() + "). Settings e notun "
                    + "Speechmatics key bosao.");
        }
        if (conn.getResponseCode() >= 300) {
            throw new Exception("job create " + conn.getResponseCode());
        }
        return new JSONObject(body).getString("id");
    }

    private static String pollTranscript(String apiKey, String jobId) throws Exception {
        for (int i = 0; i < 40; i++) {
            Thread.sleep(1000);
            HttpURLConnection conn = (HttpURLConnection)
                    new URL(base + "/jobs/" + jobId).openConnection();
            conn.setRequestProperty("Authorization", "Bearer " + apiKey);
            conn.setConnectTimeout(10000);
            conn.setReadTimeout(15000);
            String body = readBody(conn);
            if (conn.getResponseCode() >= 300) {
                throw new Exception("job check " + conn.getResponseCode());
            }
            JSONObject job = new JSONObject(body).optJSONObject("job");
            String status = job != null ? job.optString("status") : "";
            if ("done".equals(status)) break;
            if ("rejected".equals(status) || "deleted".equals(status)
                    || "expired".equals(status)) {
                throw new Exception("job " + status);
            }
            if (i == 39) throw new Exception("timeout, transcript ashte deri hocche");
        }
        HttpURLConnection conn = (HttpURLConnection) new URL(
                base + "/jobs/" + jobId + "/transcript?format=json-v2")
                .openConnection();
        conn.setRequestProperty("Authorization", "Bearer " + apiKey);
        conn.setConnectTimeout(10000);
        conn.setReadTimeout(15000);
        String body = readBody(conn);
        if (conn.getResponseCode() >= 300) {
            throw new Exception("transcript " + conn.getResponseCode());
        }
        JSONObject resp = new JSONObject(body);
        JSONArray results = resp.optJSONArray("results");
        if (results == null) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < results.length(); i++) {
            JSONObject item = results.getJSONObject(i);
            JSONArray alternatives = item.optJSONArray("alternatives");
            if (alternatives == null || alternatives.length() == 0) continue;
            String content = alternatives.getJSONObject(0).optString("content");
            if (content.isEmpty()) continue;
            if ("punctuation".equals(item.optString("type"))) {
                sb.append(content);
            } else {
                if (sb.length() > 0) sb.append(' ');
                sb.append(content);
            }
        }
        return sb.toString();
    }

    private static String readBody(HttpURLConnection conn) throws Exception {
        InputStream stream = conn.getResponseCode() < 300
                ? conn.getInputStream() : conn.getErrorStream();
        if (stream == null) return "";
        StringBuilder sb = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) sb.append(line);
        }
        return sb.toString();
    }

    private static String trim(String s) {
        return s.length() > 160 ? s.substring(0, 160) : s;
    }
}

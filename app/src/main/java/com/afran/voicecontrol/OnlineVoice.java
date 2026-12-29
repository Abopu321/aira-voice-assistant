package com.afran.voicecontrol;

import android.content.Context;
import android.content.SharedPreferences;
import android.media.MediaPlayer;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * High-quality online Bangla voice (Google Translate TTS, female bn voice).
 * Needs internet; caller falls back to the offline neural voice on failure.
 */
public class OnlineVoice {

    public interface DoneCallback {
        void onDone(boolean success);
    }

    private static OnlineVoice instance;
    private final Context appContext;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private MediaPlayer player;
    private volatile boolean speaking = false;
    private volatile int generation = 0;

    private OnlineVoice(Context ctx) {
        appContext = ctx.getApplicationContext();
    }

    public static synchronized OnlineVoice get(Context ctx) {
        if (instance == null) instance = new OnlineVoice(ctx);
        return instance;
    }

    public static boolean enabled(Context ctx) {
        return ctx.getSharedPreferences("aira_voice", Context.MODE_PRIVATE)
                .getBoolean("online_voice_enabled", true);
    }

    public static void setEnabled(Context ctx, boolean on) {
        SharedPreferences.Editor e = ctx
                .getSharedPreferences("aira_voice", Context.MODE_PRIVATE).edit();
        e.putBoolean("online_voice_enabled", on).apply();
    }

    public boolean isSpeaking() {
        return speaking;
    }

    public boolean speak(String text, DoneCallback callback) {
        if (text == null || text.trim().isEmpty()) return false;
        final int gen = ++generation;
        speaking = true;
        executor.execute(() -> {
            boolean success = false;
            try {
                String bangla = BanglaText.toBangla(text);
                for (String chunk : chunks(bangla)) {
                    if (gen != generation) return;
                    File mp3 = download(chunk);
                    if (mp3 == null) break;
                    if (gen != generation) return;
                    playFile(mp3, gen);
                    success = true;
                }
            } catch (Throwable ignored) {
            } finally {
                if (gen == generation) {
                    speaking = false;
                    if (callback != null) {
                        boolean ok = success;
                        new android.os.Handler(android.os.Looper.getMainLooper())
                                .post(() -> callback.onDone(ok));
                    }
                }
            }
        });
        return true;
    }

    private List<String> chunks(String text) {
        List<String> out = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        for (String sentence : text.split("(?<=[.!?\\u0964])\\s+")) {
            if (cur.length() + sentence.length() > 180 && cur.length() > 0) {
                out.add(cur.toString());
                cur = new StringBuilder();
            }
            if (cur.length() > 0) cur.append(' ');
            cur.append(sentence);
        }
        if (cur.length() > 0) out.add(cur.toString());
        return out;
    }

    private File download(String chunk) {
        try {
            String url = "https://translate.google.com/translate_tts?ie=UTF-8"
                    + "&client=tw-ob&tl=bn&q="
                    + URLEncoder.encode(chunk, StandardCharsets.UTF_8.name());
            HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
            conn.setRequestProperty("User-Agent", "Mozilla/5.0");
            conn.setConnectTimeout(8000);
            conn.setReadTimeout(12000);
            if (conn.getResponseCode() != 200) return null;
            File file = File.createTempFile("aira-voice", ".mp3",
                    appContext.getCacheDir());
            try (InputStream in = conn.getInputStream();
                 FileOutputStream out = new FileOutputStream(file)) {
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            }
            return file.length() > 1000 ? file : null;
        } catch (Exception e) {
            return null;
        }
    }

    private void playFile(File file, int gen) throws Exception {
        MediaPlayer local = new MediaPlayer();
        player = local;
        local.setDataSource(file.getAbsolutePath());
        local.prepare();
        try {
            local.setPlaybackParams(local.getPlaybackParams()
                    .setSpeed(Math.max(0.85f,
                            Math.min(1.3f, AiraVoice.rate(appContext) * 1.08f))));
        } catch (Exception ignored) {
        }
        local.start();
        while (local.isPlaying() && gen == generation) {
            Thread.sleep(80);
        }
        try {
            local.stop();
            local.release();
        } catch (Exception ignored) {
        }
        if (player == local) player = null;
        //noinspection ResultOfMethodCallIgnored
        file.delete();
    }

    public void stop() {
        generation++;
        speaking = false;
        if (player != null) {
            try {
                player.stop();
                player.release();
            } catch (Exception ignored) {
            }
            player = null;
        }
    }
}

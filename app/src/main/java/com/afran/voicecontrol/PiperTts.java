package com.afran.voicecontrol;

import android.content.Context;
import android.content.SharedPreferences;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;

import com.k2fsa.sherpa.onnx.GeneratedAudio;
import com.k2fsa.sherpa.onnx.OfflineTts;
import com.k2fsa.sherpa.onnx.OfflineTtsConfig;
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig;
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Offline neural Bangla voice (VITS model bundled in assets, run by
 * sherpa-onnx). Falls back silently to system TTS if it cannot load.
 */
public class PiperTts {

    public interface DoneCallback {
        void onDone(boolean success);
    }

    private static PiperTts instance;
    private final Context appContext;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private OfflineTts tts;
    private volatile boolean loadFailed = false;
    private volatile boolean speaking = false;
    private AudioTrack track;
    private volatile int generation = 0;

    private PiperTts(Context ctx) {
        appContext = ctx.getApplicationContext();
    }

    public static synchronized PiperTts get(Context ctx) {
        if (instance == null) instance = new PiperTts(ctx);
        return instance;
    }

    public static boolean enabled(Context ctx) {
        return prefs(ctx).getBoolean("piper_enabled", true);
    }

    public static void setEnabled(Context ctx, boolean on) {
        prefs(ctx).edit().putBoolean("piper_enabled", on).apply();
    }

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences("aira_voice", Context.MODE_PRIVATE);
    }

    public boolean isSpeaking() {
        return speaking;
    }

    /** Returns true if the text will be spoken by the neural voice. */
    public boolean speak(String text, DoneCallback callback) {
        if (loadFailed || text == null || text.trim().isEmpty()) return false;
        final int gen = ++generation;
        speaking = true;
        executor.execute(() -> {
            boolean success = false;
            try {
                if (gen != generation) return;
                if (tts == null) {
                    OfflineTtsVitsModelConfig vits = new OfflineTtsVitsModelConfig();
                    vits.setModel("tts/model.onnx");
                    vits.setTokens("tts/tokens.txt");
                    OfflineTtsModelConfig model = new OfflineTtsModelConfig();
                    model.setVits(vits);
                    model.setNumThreads(2);
                    OfflineTtsConfig config = new OfflineTtsConfig();
                    config.setModel(model);
                    config.setSilenceScale(0.08f);
                    tts = new OfflineTts(appContext.getAssets(), config);
                }
                float speed = Math.max(0.7f,
                        Math.min(1.35f, AiraVoice.rate(appContext) * 1.15f));
                // Sentence by sentence: faster start, interruptible.
                for (String sentence : BanglaText.toBangla(text)
                        .split("(?<=[.!?\u0964])\\s+")) {
                    if (gen != generation) return;
                    if (sentence.trim().isEmpty()) continue;
                    GeneratedAudio audio = tts.generate(sentence, 0, speed);
                    if (gen != generation) return;
                    play(audio, gen);
                    success = true;
                }
            } catch (Throwable t) {
                if (tts == null) loadFailed = true;
                success = false;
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

    private void play(GeneratedAudio audio, int gen) {
        float[] samples = audio.getSamples();
        int sampleRate = audio.getSampleRate();
        if (samples == null || samples.length == 0) return;
        int bufferSize = AudioTrack.getMinBufferSize(sampleRate,
                AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_FLOAT);
        AudioTrack local = new AudioTrack.Builder()
                .setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANT)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build())
                .setAudioFormat(new AudioFormat.Builder()
                        .setSampleRate(sampleRate)
                        .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build())
                .setBufferSizeInBytes(Math.max(bufferSize, samples.length * 4))
                .setTransferMode(AudioTrack.MODE_STATIC)
                .build();
        track = local;
        local.write(samples, 0, samples.length, AudioTrack.WRITE_BLOCKING);
        local.play();
        long durationMs = (long) (samples.length * 1000L / sampleRate);
        long end = System.currentTimeMillis() + durationMs + 150;
        while (System.currentTimeMillis() < end && gen == generation) {
            try {
                Thread.sleep(80);
            } catch (InterruptedException ignored) {
                break;
            }
        }
        try {
            local.stop();
            local.release();
        } catch (Exception ignored) {
        }
        if (track == local) track = null;
    }

    public void stop() {
        generation++;
        speaking = false;
        if (track != null) {
            try {
                track.pause();
                track.flush();
                track.stop();
                track.release();
            } catch (Exception ignored) {
            }
            track = null;
        }
    }
}

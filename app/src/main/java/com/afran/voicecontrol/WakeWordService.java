package com.afran.voicecontrol;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.widget.Toast;

import com.k2fsa.sherpa.onnx.FeatureConfig;
import com.k2fsa.sherpa.onnx.KeywordSpotter;
import com.k2fsa.sherpa.onnx.KeywordSpotterConfig;
import com.k2fsa.sherpa.onnx.KeywordSpotterResult;
import com.k2fsa.sherpa.onnx.OnlineModelConfig;
import com.k2fsa.sherpa.onnx.OnlineStream;
import com.k2fsa.sherpa.onnx.OnlineTransducerModelConfig;

/**
 * Offline "Hey Aira" wake word using sherpa-onnx keyword spotting.
 * No internet, no beeping, low battery. On detection it opens Aira
 * already listening for the command.
 */
public class WakeWordService extends Service {

    private static WakeWordService instance;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private volatile boolean running = false;
    private volatile boolean paused = false;
    private Thread thread;
    private AudioRecord audioRecord;
    private KeywordSpotter spotter;
    private OnlineStream stream;

    public static boolean isRunning() {
        return instance != null;
    }

    /** Pause wake listening while the main screen is listening (mic conflict). */
    public static void pauseFor(long millis) {
        if (instance == null) return;
        instance.paused = true;
        instance.handler.removeCallbacksAndMessages(null);
        instance.handler.postDelayed(() -> instance.paused = false, millis);
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        instance = this;
        try {
            startInForeground();
        } catch (Exception e) {
            stopSelf();
            return START_NOT_STICKY;
        }
        if (!running) {
            running = true;
            thread = new Thread(this::listenLoop, "aira-kws");
            thread.start();
        }
        return START_STICKY;
    }

    private void startInForeground() {
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            nm.createNotificationChannel(new NotificationChannel(
                    "aira_wake", "Hey Aira mode", NotificationManager.IMPORTANCE_LOW));
        }
        Intent open = new Intent(this, MainActivity.class);
        PendingIntent pi = PendingIntent.getActivity(this, 0, open,
                PendingIntent.FLAG_IMMUTABLE);
        Notification notification = new Notification.Builder(this, "aira_wake")
                .setContentTitle("Aira shunche")
                .setContentText("\"Hey Aira\" bolo, offline kaj korbe")
                .setSmallIcon(R.drawable.ic_wave)
                .setContentIntent(pi)
                .setOngoing(true)
                .build();
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(42, notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE);
        } else {
            startForeground(42, notification);
        }
    }

    private boolean initSpotter() {
        try {
            OnlineTransducerModelConfig transducer = new OnlineTransducerModelConfig();
            transducer.setEncoder("kws/encoder.onnx");
            transducer.setDecoder("kws/decoder.onnx");
            transducer.setJoiner("kws/joiner.onnx");
            OnlineModelConfig model = new OnlineModelConfig();
            model.setTransducer(transducer);
            model.setTokens("kws/tokens.txt");
            model.setNumThreads(1);
            model.setModelType("zipformer2");
            FeatureConfig feat = new FeatureConfig();
            feat.setSampleRate(16000);
            feat.setFeatureDim(80);
            KeywordSpotterConfig config = new KeywordSpotterConfig();
            config.setFeatConfig(feat);
            config.setModelConfig(model);
            config.setKeywordsFile("kws/keywords.txt");
            config.setKeywordsScore(2.0f);
            config.setKeywordsThreshold(0.25f);
            spotter = new KeywordSpotter(getAssets(), config);
            stream = spotter.createStream("");
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    private void listenLoop() {
        if (!initSpotter()) {
            handler.post(() -> Toast.makeText(this,
                    "Hey Aira engine load holo na", Toast.LENGTH_LONG).show());
            stopSelf();
            return;
        }
        int sampleRate = 16000;
        int minBuffer = AudioRecord.getMinBufferSize(sampleRate,
                AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
        try {
            audioRecord = new AudioRecord(MediaRecorder.AudioSource.MIC,
                    sampleRate, AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT, Math.max(minBuffer * 2, 32000));
            audioRecord.startRecording();
        } catch (Exception e) {
            stopSelf();
            return;
        }
        short[] buffer = new short[1600];
        long lastTrigger = 0;
        boolean recording = true;
        while (running) {
            if (paused) {
                // Release the mic so the main screen recognizer can use it.
                if (recording) {
                    try { audioRecord.stop(); } catch (Exception ignored) { }
                    recording = false;
                }
                sleep(200);
                continue;
            }
            if (!recording) {
                try {
                    audioRecord.startRecording();
                    spotter.reset(stream);
                    recording = true;
                } catch (Exception e) {
                    sleep(500);
                    continue;
                }
            }
            int read;
            try {
                read = audioRecord.read(buffer, 0, buffer.length);
            } catch (Exception e) {
                break;
            }
            if (read <= 0) {
                sleep(50);
                continue;
            }
            float[] samples = new float[read];
            for (int i = 0; i < read; i++) samples[i] = buffer[i] / 32768.0f;
            try {
                stream.acceptWaveform(samples, sampleRate);
                while (spotter.isReady(stream)) {
                    spotter.decode(stream);
                    KeywordSpotterResult result = spotter.getResult(stream);
                    String keyword = result.getKeyword();
                    if (keyword != null && !keyword.isEmpty()) {
                        spotter.reset(stream);
                        long now = System.currentTimeMillis();
                        if (now - lastTrigger > 3000) {
                            lastTrigger = now;
                            onWakeWord();
                        }
                    }
                }
            } catch (Throwable t) {
                sleep(300);
            }
        }
        cleanup();
    }

    private void onWakeWord() {
        paused = true;
        handler.post(() -> {
            try {
                Vibrator vibrator = getSystemService(Vibrator.class);
                if (vibrator != null) {
                    vibrator.vibrate(VibrationEffect.createOneShot(
                            80, VibrationEffect.DEFAULT_AMPLITUDE));
                }
            } catch (Exception ignored) {
            }
            MainActivity.autostartRequested = true;
            Intent i = new Intent(this, MainActivity.class);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                    | Intent.FLAG_ACTIVITY_CLEAR_TOP
                    | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            // Full-screen intent notification bypasses background-launch
            // restrictions; direct startActivity is the fast path.
            try {
                startActivity(i);
            } catch (Exception ignored) {
            }
            PendingIntent full = PendingIntent.getActivity(this, 43, i,
                    PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
            NotificationManager nm = getSystemService(NotificationManager.class);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                nm.createNotificationChannel(new NotificationChannel(
                        "aira_wake_alert", "Hey Aira", NotificationManager.IMPORTANCE_HIGH));
            }
            Notification alert = new Notification.Builder(this, "aira_wake_alert")
                    .setContentTitle("Aira shunche")
                    .setContentText("Command bolo")
                    .setSmallIcon(R.drawable.ic_wave)
                    .setContentIntent(full)
                    .setFullScreenIntent(full, true)
                    .setAutoCancel(true)
                    .setTimeoutAfter(8000)
                    .build();
            nm.notify(43, alert);
            handler.postDelayed(() -> paused = false, 25000);
        });
    }

    private void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException ignored) {
        }
    }

    private void cleanup() {
        try {
            if (audioRecord != null) {
                audioRecord.stop();
                audioRecord.release();
                audioRecord = null;
            }
        } catch (Exception ignored) {
        }
        try {
            if (stream != null) stream.release();
            if (spotter != null) spotter.release();
        } catch (Throwable ignored) {
        }
        stream = null;
        spotter = null;
    }

    @Override
    public void onDestroy() {
        running = false;
        if (instance == this) instance = null;
        handler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }
}

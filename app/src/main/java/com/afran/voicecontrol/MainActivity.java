package com.afran.voicecontrol;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.speech.tts.TextToSpeech;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Locale;

public class MainActivity extends Activity {

    /** Set only by Aira's own services right before launching this screen. */
    public static volatile boolean autostartRequested = false;

    private static final int REQ_MIC = 101;

    private TextView statusView;
    private TextView heardView;
    private Button micButton;
    private EditText inputBox;
    private SpeechRecognizer recognizer;
    private TextToSpeech tts;
    private boolean listening = false;
    private boolean floatingOn = false;
    private boolean activityResumed = false;
    private TextView permSummary;
    private boolean listenAfterSpeak = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        buildUi();
        setupTts();
        if (autostartRequested) {
            autostartRequested = false;
            micButton.postDelayed(this::startListening, 400);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        activityResumed = true;
        if (permSummary != null) {
            permSummary.setText(permissionSummaryText());
        }
    }

    @Override
    protected void onPause() {
        activityResumed = false;
        super.onPause();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (autostartRequested) {
            autostartRequested = false;
            micButton.postDelayed(this::startListening, 300);
        }
    }

    private String permissionSummaryText() {
        return "Mic: " + onOff(checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                == PackageManager.PERMISSION_GRANTED)
                + "   Accessibility: "
                + onOff(ControlAccessibilityService.isRunning())
                + "   Contacts: "
                + onOff(checkSelfPermission(Manifest.permission.READ_CONTACTS)
                == PackageManager.PERMISSION_GRANTED)
                + "\nCall: " + onOff(checkSelfPermission(Manifest.permission.CALL_PHONE)
                == PackageManager.PERMISSION_GRANTED)
                + "   Hey Aira: " + onOff(WakeWordService.isRunning())
                + "   Floating: " + onOff(FloatingButtonService.isRunning());
    }

    private String onOff(boolean on) {
        return on ? "ON" : "OFF";
    }

    // ---------------- UI ----------------

    private void buildUi() {
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(Color.parseColor("#0F0F1A"));
        scroll.setFillViewport(true);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(24), dp(40), dp(24), dp(40));
        scroll.addView(root, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        android.widget.ImageView logo = new android.widget.ImageView(this);
        logo.setImageResource(R.drawable.aira_logo);
        logo.setScaleType(android.widget.ImageView.ScaleType.FIT_CENTER);
        logo.setAdjustViewBounds(true);
        LinearLayout.LayoutParams logoLp = new LinearLayout.LayoutParams(dp(120), dp(120));
        logoLp.gravity = Gravity.CENTER_HORIZONTAL;
        logo.setLayoutParams(logoLp);
        root.addView(logo);
        root.addView(spacer(12));
        TextView title = text("Aira", 36, "#FFFFFF", true);
        title.setGravity(Gravity.CENTER);
        root.addView(title);
        TextView subtitle = text("Hey Aira bolo, phone kaj korbe.", 15, "#A5A5C0", false);
        subtitle.setGravity(Gravity.CENTER);
        root.addView(subtitle);
        root.addView(spacer(28));

        micButton = new Button(this);
        micButton.setText("AIRA KE BOLO");
        micButton.setCompoundDrawablesWithIntrinsicBounds(0, R.drawable.ic_mic, 0, 0);
        micButton.setTextSize(24);
        micButton.setTextColor(Color.WHITE);
        micButton.setTypeface(Typeface.DEFAULT_BOLD);
        micButton.setBackground(rounded("#7C3AED", 100));
        LinearLayout.LayoutParams micLp = new LinearLayout.LayoutParams(dp(220), dp(220));
        micLp.gravity = Gravity.CENTER_HORIZONTAL;
        micButton.setLayoutParams(micLp);
        micButton.setOnClickListener(v -> {
            // Interruption: tap while Aira is speaking to cut her off and talk.
            if (airaSpeaking()) {
                stopSpeaking();
                startListening();
            } else if (listening) {
                stopListening();
            } else {
                startListening();
            }
        });
        root.addView(micButton);
        root.addView(spacer(20));

        heardView = text("", 17, "#C4B5FD", false);
        heardView.setGravity(Gravity.CENTER);
        root.addView(heardView);

        statusView = text("Mic button e tap kore command bolo.", 16, "#E5E5F0", false);
        statusView.setGravity(Gravity.CENTER);
        root.addView(statusView);
        root.addView(spacer(28));

        // Type-a-command row (testing / quiet places)
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        inputBox = new EditText(this);
        inputBox.setHint("Ba ekhane command likho…");
        inputBox.setHintTextColor(Color.parseColor("#6B6B85"));
        inputBox.setTextColor(Color.WHITE);
        inputBox.setBackground(rounded("#1E1E33", 16));
        inputBox.setPadding(dp(16), dp(14), dp(16), dp(14));
        LinearLayout.LayoutParams inputLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        inputBox.setLayoutParams(inputLp);
        row.addView(inputBox);
        Button runBtn = smallButton("Chalao", "#7C3AED");
        runBtn.setOnClickListener(v -> {
            String cmd = inputBox.getText().toString().trim();
            if (!cmd.isEmpty()) handleCommand(cmd);
        });
        row.addView(runBtn);
        root.addView(row);
        root.addView(spacer(24));
        Button settingsBtn = new Button(this);
        settingsBtn.setText("Settings");
        settingsBtn.setCompoundDrawablesWithIntrinsicBounds(
                R.drawable.ic_settings, 0, 0, 0);
        settingsBtn.setCompoundDrawablePadding(dp(12));
        settingsBtn.setTextColor(Color.WHITE);
        settingsBtn.setTextSize(17);
        settingsBtn.setGravity(Gravity.CENTER);
        settingsBtn.setPadding(dp(18), dp(14), dp(18), dp(14));
        settingsBtn.setBackground(rounded("#1E1E33", 16));
        LinearLayout.LayoutParams settingsLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        settingsBtn.setLayoutParams(settingsLp);
        settingsBtn.setOnClickListener(v ->
                startActivity(new Intent(this, SettingsActivity.class)));
        root.addView(settingsBtn);
        root.addView(spacer(12));
        permSummary = text("", 13, "#A5A5C0", false);
        permSummary.setGravity(Gravity.CENTER);
        root.addView(permSummary);

        setContentView(scroll);
    }

    private TextView text(String s, int sp, String color, boolean bold) {
        TextView tv = new TextView(this);
        tv.setText(s);
        tv.setTextSize(sp);
        tv.setTextColor(Color.parseColor(color));
        if (bold) tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        return tv;
    }

    private android.view.View spacer(int h) {
        android.view.View v = new android.view.View(this);
        v.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(h)));
        return v;
    }

    private Button smallButton(String label, String color) {
        Button b = new Button(this);
        b.setText(label);
        b.setTextColor(Color.WHITE);
        b.setBackground(rounded(color, 16));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(dp(10), 0, 0, 0);
        b.setLayoutParams(lp);
        return b;
    }

    private Button setupButton(String label, int iconRes,
                               android.view.View.OnClickListener click) {
        Button b = new Button(this);
        b.setText(label);
        b.setCompoundDrawablesWithIntrinsicBounds(iconRes, 0, 0, 0);
        b.setCompoundDrawablePadding(dp(14));
        b.setTextColor(Color.WHITE);
        b.setTextSize(15);
        b.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        b.setSingleLine(false);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setPadding(dp(18), dp(14), dp(18), dp(14));
        b.setBackground(rounded("#1E1E33", 16));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, dp(5), 0, dp(5));
        b.setLayoutParams(lp);
        b.setOnClickListener(click);
        return b;
    }

    private GradientDrawable rounded(String color, int radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(Color.parseColor(color));
        d.setCornerRadius(dp(radiusDp));
        return d;
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }

    // ---------------- Speech in / out ----------------

    private void setupTts() {
        tts = new TextToSpeech(this, status -> {
            tts.setOnUtteranceProgressListener(
                    new android.speech.tts.UtteranceProgressListener() {
                @Override public void onStart(String id) { }
                @Override public void onError(String id) { }
                @Override public void onDone(String id) {
                    if (!id.equals(lastUtteranceId)) return;
                    // Natural conversation: after replying, listen again.
                    boolean shouldListen = listenAfterSpeak
                            || AiraMemory.conversationMode(MainActivity.this);
                    listenAfterSpeak = false;
                    if (shouldListen && !listening) {
                        runOnUiThread(() -> micButton.postDelayed(() -> {
                            if (activityResumed && !listening) startListening();
                        }, 500));
                    }
                }
            });
            if (status == TextToSpeech.SUCCESS) {
                ttsReady = true;
                AiraVoice.configure(this, tts);
                if (pendingSpeak != null) {
                    String msg = pendingSpeak;
                    pendingSpeak = null;
                    speak(msg);
                }
            }
        });
    }

    private void speak(String msg) {
        // 1) Online Bangla voice (best quality), 2) offline neural,
        // 3) system voice.
        if (OnlineVoice.enabled(this)) {
            boolean started = OnlineVoice.get(this).speak(msg, success -> {
                if (!success) speakOffline(msg);
                else afterSpeak();
            });
            if (started) return;
        }
        speakOffline(msg);
    }

    private void speakOffline(String msg) {
        if (PiperTts.enabled(this)) {
            boolean started = PiperTts.get(this).speak(msg, success -> {
                if (!success) {
                    if (tts != null && ttsReady) {
                        lastUtteranceId = "aira-" + System.currentTimeMillis();
                        tts.speak(msg, TextToSpeech.QUEUE_FLUSH, null, lastUtteranceId);
                        return;
                    }
                }
                afterSpeak();
            });
            if (started) return;
        }
        if (tts == null || !ttsReady) {
            pendingSpeak = msg;
            return;
        }
        lastUtteranceId = "aira-" + System.currentTimeMillis();
        tts.speak(msg, TextToSpeech.QUEUE_FLUSH, null, lastUtteranceId);
    }

    private void afterSpeak() {
        boolean shouldListen = listenAfterSpeak
                || AiraMemory.conversationMode(MainActivity.this);
        listenAfterSpeak = false;
        if (shouldListen && !listening) {
            runOnUiThread(() -> micButton.postDelayed(() -> {
                if (activityResumed && !listening) startListening();
            }, 400));
        }
    }

    private boolean airaSpeaking() {
        return OnlineVoice.get(this).isSpeaking()
                || PiperTts.get(this).isSpeaking()
                || (tts != null && tts.isSpeaking());
    }

    private void stopSpeaking() {
        OnlineVoice.get(this).stop();
        PiperTts.get(this).stop();
        if (tts != null) tts.stop();
    }

    private void showMemory() {
        java.util.List<String> mem = AiraMemory.memories(this);
        String body = mem.isEmpty()
                ? "Ekhono kichu mone rakhe nai.\n\nBolo: \u201Cmone rakho amar basha Dhaka\u201D"
                : String.join("\n", mem);
        new android.app.AlertDialog.Builder(this)
                .setTitle("Aira'r memory")
                .setMessage(body)
                .setPositiveButton("Thik ache", null)
                .show();
    }

    private void requestMic() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_MIC);
        } else {
            Toast.makeText(this, "Mic permission already ache", Toast.LENGTH_SHORT).show();
        }
    }

    private boolean listenWhenMicGranted = false;
    private int aiGeneration = 0;
    private int conversationErrors = 0;
    private String lastPartial = "";
    private int noMatchRetries = 0;
    private String lastUtteranceId = "";
    private String pendingSpeak = null;
    private boolean ttsReady = false;

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions,
                                           int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (listenWhenMicGranted
                && checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                == PackageManager.PERMISSION_GRANTED) {
            listenWhenMicGranted = false;
            startListening();
        }
    }

    private void requestContacts() {
        if (checkSelfPermission(Manifest.permission.READ_CONTACTS)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.READ_CONTACTS}, 102);
        } else {
            Toast.makeText(this, "Contacts permission already ache", Toast.LENGTH_SHORT).show();
        }
    }

    private void requestCallSms() {
        java.util.List<String> needed = new java.util.ArrayList<>();
        if (checkSelfPermission(Manifest.permission.CALL_PHONE)
                != PackageManager.PERMISSION_GRANTED) {
            needed.add(Manifest.permission.CALL_PHONE);
        }
        if (needed.isEmpty()) {
            Toast.makeText(this, "Call permission already ache",
                    Toast.LENGTH_SHORT).show();
        } else {
            requestPermissions(needed.toArray(new String[0]), 104);
        }
    }

    private void startListening() {
        if (listening) return;
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            listenWhenMicGranted = true;
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_MIC);
            return;
        }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            setStatus("Ei phone e voice recognition nai. Google app update kore dekho.");
            return;
        }
        WakeWordService.pauseFor(30000);
        if (SpeechmaticsStt.enabled(this)) {
            listening = true;
            micButton.setText("Shunchi...");
            setStatus("Bolo, Speechmatics diye shunchi...");
            SpeechmaticsStt.listen(this, new SpeechmaticsStt.Callback() {
                @Override public void onResult(String text) {
                    listening = false;
                    micButton.setText("AIRA KE BOLO");
                    micButton.setCompoundDrawablesWithIntrinsicBounds(
                            0, R.drawable.ic_mic, 0, 0);
                    conversationErrors = 0;
                    handleCommand(text);
                }
                @Override public void onError(String message) {
                    listening = false;
                    micButton.setText("AIRA KE BOLO");
                    micButton.setCompoundDrawablesWithIntrinsicBounds(
                            0, R.drawable.ic_mic, 0, 0);
                    setStatus(message + " Google diye shunchi...");
                    // fall back to Google recognition so the command still works
                    SpeechmaticsStt.setEnabled(MainActivity.this, false);
                    micButton.postDelayed(() -> {
                        if (activityResumed && !listening) startListening();
                    }, 600);
                }
            });
            return;
        }
        if (recognizer == null) {
            recognizer = SpeechRecognizer.createSpeechRecognizer(this);
            recognizer.setRecognitionListener(new RecognitionListener() {
                @Override public void onReadyForSpeech(Bundle p) {
                    listening = true;
                    micButton.setText("Shunchi...");
                    setStatus("Bolo, shunchi…");
                }
                @Override public void onBeginningOfSpeech() { }
                @Override public void onRmsChanged(float rms) { }
                @Override public void onBufferReceived(byte[] b) { }
                @Override public void onEndOfSpeech() {
                    listening = false;
                    micButton.setText("AIRA KE BOLO");
        micButton.setCompoundDrawablesWithIntrinsicBounds(0, R.drawable.ic_mic, 0, 0);
                }
                @Override public void onError(int error) {
                    listening = false;
                    if ((error == SpeechRecognizer.ERROR_NO_MATCH
                            || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT)
                            && lastPartial != null && lastPartial.trim().length() > 2) {
                        String heard = lastPartial;
                        lastPartial = "";
                        handleCommand(heard);
                        return;
                    }
                    if ((error == SpeechRecognizer.ERROR_NO_MATCH
                            || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT
                            || error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY
                            || error == SpeechRecognizer.ERROR_CLIENT)
                            && activityResumed && noMatchRetries < 1) {
                        noMatchRetries++;
                        setStatus("Abar shunchi, ektu jore bolo...");
                        micButton.postDelayed(() -> {
                            if (activityResumed && !listening) startListening();
                        }, 900);
                        return;
                    }
                    micButton.setText("AIRA KE BOLO");
                    if (AiraMemory.conversationMode(MainActivity.this)
                            && activityResumed
                            && (error == SpeechRecognizer.ERROR_NO_MATCH
                            || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT)
                            && ++conversationErrors <= 3) {
                        micButton.postDelayed(() -> {
                            if (activityResumed && !listening) startListening();
                        }, 800);
                        return;
                    }
        micButton.setCompoundDrawablesWithIntrinsicBounds(0, R.drawable.ic_mic, 0, 0);
                    if (error == SpeechRecognizer.ERROR_NO_MATCH
                            || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) {
                        setStatus("Kichu shunte pai nai, abar bolo.");
                    } else if (error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
                        setStatus("Mic permission dao age (Setup 1).");
                    } else {
                        setStatus("Voice recognition error (" + error + "). Internet on ache to?");
                    }
                }
                @Override public void onResults(Bundle results) {
                    conversationErrors = 0;
                    noMatchRetries = 0;
                    lastPartial = "";
                    ArrayList<String> matches = results.getStringArrayList(
                            SpeechRecognizer.RESULTS_RECOGNITION);
                    if (matches != null && !matches.isEmpty()) {
                        handleCommand(matches.get(0));
                    } else {
                        setStatus("Kichu shunte pai nai, abar bolo.");
                    }
                }
                @Override public void onPartialResults(Bundle partial) {
                    ArrayList<String> matches = partial.getStringArrayList(
                            SpeechRecognizer.RESULTS_RECOGNITION);
                    if (matches != null && !matches.isEmpty()) {
                        lastPartial = matches.get(0);
                        heardView.setText("“" + matches.get(0) + "”");
                    }
                }
                @Override public void onEvent(int type, Bundle params) { }
            });
        }
        Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "bn-BD");
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "bn-BD");
        intent.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);
        intent.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5);
        intent.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 2200);
        intent.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1800);
        intent.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 1200);
        listening = true;
        try {
            recognizer.startListening(intent);
        } catch (Exception e) {
            listening = false;
            setStatus("Mic busy ache, ek second por abar bolo.");
        }
    }

    private void stopListening() {
        SpeechmaticsStt.stopRecording();
        if (recognizer != null) recognizer.cancel();
        listening = false;
        micButton.setText("AIRA KE BOLO");
        micButton.setCompoundDrawablesWithIntrinsicBounds(0, R.drawable.ic_mic, 0, 0);
    }

    private void handleCommand(String cmd) {
        heardView.setText("\u201C" + cmd + "\u201D");
        String lower = cmd.trim().toLowerCase(java.util.Locale.ROOT);
        if (lower.equals("thamo") || lower.equals("stop") || lower.equals("chup")
                || lower.equals("chup koro")) {
            ScreenAgent.stop();
            stopSpeaking();
            setStatus("Thamlam. Bolo, ki bolba?");
            return;
        }
        if (lower.equals("bye") || lower.equals("ar lagbe na")
                || lower.equals("kotha sesh") || lower.equals("bye aira")) {
            AiraMemory.setConversationMode(this, false);
            String reply = "Thik ache, bye Afran! Lagle abar dako.";
            setStatus(reply);
            speak(reply);
            return;
        }
        String reply = CommandEngine.execute(this, cmd);
        if (reply.startsWith(CommandEngine.SCREEN_MARKER)) {
            String task = reply.substring(CommandEngine.SCREEN_MARKER.length());
            String startMsg = "Thik ache, screen dekhe kaj ta kori. "
                    + "Thamate chaile Aira khule thamo bolo.";
            setStatus(startMsg + "\nTask: " + task);
            speak(startMsg);
            AiraMemory.addHistory(this, cmd, startMsg);
            // Step aside so Screen AI sees the app behind Aira, not Aira.
            moveTaskToBack(true);
            ScreenAgent.start(this, task, new ScreenAgent.Listener() {
                @Override public void onProgress(String msg) {
                    if (!isDestroyed()) setStatus(msg);
                }
                @Override public void onDone(String msg) {
                    if (isDestroyed()) return;
                    setStatus(msg);
                    speak(msg);
                    AiraMemory.addHistory(MainActivity.this, cmd, msg);
                }
            });
            return;
        }
        if (reply.startsWith(CommandEngine.AI_MARKER)) {
            setStatus("Aira bhabche...");
            final int generation = ++aiGeneration;
            AiBrain.askAsync(this, cmd, aiOutput -> {
                if (generation != aiGeneration || isDestroyed()) return;
                String finalReply;
                if (aiOutput.startsWith("ANSWER:")) {
                    finalReply = aiOutput.substring("ANSWER:".length()).trim();
                } else {
                    // AI translated it into a known command: run it.
                    finalReply = CommandEngine.execute(this, aiOutput);
                    if (finalReply.startsWith(CommandEngine.SCREEN_MARKER)) {
                        handleCommand(aiOutput);
                        return;
                    }
                    if (finalReply.startsWith(CommandEngine.AI_MARKER)) {
                        finalReply = "Bujhlam na, arekbar onno bhabe bolo.";
                    }
                }
                setStatus(finalReply);
                if (finalReply.contains("Ha bolo") || finalReply.contains("Konta?")) {
                    listenAfterSpeak = true;
                }
                speak(finalReply);
                AiraMemory.addHistory(this, cmd, finalReply);
            });
            return;
        }
        setStatus(reply);
        if (reply.contains("Ha bolo") || reply.contains("Konta?")) {
            listenAfterSpeak = true;
        }
        speak(reply);
        AiraMemory.addHistory(this, cmd, reply);
    }

    private void setStatus(String msg) {
        statusView.setText(msg);
    }

    // ---------------- Wake word ("Hey Aira") ----------------

    private boolean wakeOn = false;

    private void toggleWakeWord() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_MIC);
            Toast.makeText(this, "Age mic permission dao", Toast.LENGTH_SHORT).show();
            return;
        }
        if (android.os.Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 103);
        }
        if (WakeWordService.isRunning()) {
            stopService(new Intent(this, WakeWordService.class));
            wakeOn = false;
            Toast.makeText(this, "\u201CHey Aira\u201D mode OFF", Toast.LENGTH_SHORT).show();
        } else {
            Intent i = new Intent(this, WakeWordService.class);
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                startForegroundService(i);
            } else {
                startService(i);
            }
            wakeOn = true;
            Toast.makeText(this,
                    "\u201CHey Aira\u201D mode ON \u2014 ekhon bolo: Aira, YouTube kholo",
                    Toast.LENGTH_LONG).show();
        }
    }

    // ---------------- Floating button ----------------

    private void toggleFloating() {
        if (!Settings.canDrawOverlays(this)) {
            startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + getPackageName())));
            Toast.makeText(this, "Permission diye fire eshe abar tap koro",
                    Toast.LENGTH_LONG).show();
            return;
        }
        if (FloatingButtonService.isRunning()) {
            stopService(new Intent(this, FloatingButtonService.class));
            floatingOn = false;
            Toast.makeText(this, "Floating button OFF", Toast.LENGTH_SHORT).show();
        } else {
            startService(new Intent(this, FloatingButtonService.class));
            floatingOn = true;
            Toast.makeText(this, "Floating mic ON — jekono app er upor theke tap koro",
                    Toast.LENGTH_LONG).show();
        }
    }

    @Override
    protected void onDestroy() {
        if (recognizer != null) recognizer.destroy();
        if (tts != null) tts.shutdown();
        super.onDestroy();
    }
}

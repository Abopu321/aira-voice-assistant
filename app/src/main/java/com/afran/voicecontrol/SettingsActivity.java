package com.afran.voicecontrol;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.speech.tts.TextToSpeech;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import java.util.List;
import java.util.Locale;

/**
 * Aira settings page: every permission/mode with a live ON/OFF badge so it is
 * always clear what is granted and what is not, plus voice tuning and AI key.
 */
public class SettingsActivity extends Activity {

    private LinearLayout root;
    private TextToSpeech tts;
    private boolean ttsReady = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        buildUi();
        tts = new TextToSpeech(this, status -> {
            if (status == TextToSpeech.SUCCESS) {
                ttsReady = true;
                AiraVoice.configure(this, tts);
            }
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        buildUi(); // refresh every ON/OFF badge
    }

    @Override
    protected void onDestroy() {
        if (tts != null) {
            tts.stop();
            tts.shutdown();
        }
        super.onDestroy();
    }

    private void buildUi() {
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(Color.parseColor("#0F0F1A"));
        scroll.setFillViewport(true);
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(20), dp(32), dp(20), dp(40));
        scroll.addView(root, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        setContentView(scroll);

        TextView title = text("Settings", 30, "#FFFFFF", true);
        root.addView(title);
        root.addView(text("Prottek tar pashe ON/OFF dekhabe — konta dewa ache, "
                + "konta baki, ek najore bujhba.", 14, "#A5A5C0", false));
        root.addView(spacer(20));

        root.addView(section("Permission"));
        root.addView(row("Mic permission", "Aira tomar kotha shunbe",
                R.drawable.ic_mic_small, hasPerm(Manifest.permission.RECORD_AUDIO),
                v -> requestPermissions(
                        new String[]{Manifest.permission.RECORD_AUDIO}, 201)));
        root.addView(row("Accessibility", "Home/back/scroll/screenshot/lock + auto-send",
                R.drawable.ic_accessibility, ControlAccessibilityService.isRunning(),
                v -> startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))));
        root.addView(row("Contacts permission", "Nam diye call/message khujbe",
                R.drawable.ic_contacts, hasPerm(Manifest.permission.READ_CONTACTS),
                v -> requestPermissions(
                        new String[]{Manifest.permission.READ_CONTACTS}, 202)));
        root.addView(row("Call permission", "Direct call dibe",
                R.drawable.ic_call, hasPerm(Manifest.permission.CALL_PHONE),
                v -> requestPermissions(
                        new String[]{Manifest.permission.CALL_PHONE}, 203)));
        if (Build.VERSION.SDK_INT >= 33) {
            root.addView(row("Notification permission", "Hey Aira mode er notification",
                    R.drawable.ic_key, hasPerm(Manifest.permission.POST_NOTIFICATIONS),
                    v -> requestPermissions(
                            new String[]{Manifest.permission.POST_NOTIFICATIONS}, 204)));
        }
        root.addView(row("Floating button permission", "Onno app er upor Aira button",
                R.drawable.ic_float, Settings.canDrawOverlays(this),
                v -> startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:" + getPackageName())))));

        root.addView(spacer(16));
        root.addView(section("Mode"));
        root.addView(row("Floating mic button", "Screen er upor choto Aira logo thakbe",
                R.drawable.ic_float, FloatingButtonService.isRunning(),
                v -> toggleFloating()));
        root.addView(row("Hey Aira mode", "Button charai daklei shunbe (offline, battery kom khabe)",
                R.drawable.ic_wave, WakeWordService.isRunning(),
                v -> toggleWake()));
        root.addView(row("Conversation mode", "Reply er por nijei abar shunbe",
                R.drawable.ic_chat, AiraMemory.conversationMode(this), v -> {
                    AiraMemory.setConversationMode(this,
                            !AiraMemory.conversationMode(this));
                    buildUi();
                }));
        root.addView(row("Confirmation system", "Call/SMS/email er age \"Ha bolo?\" jiggash korbe",
                R.drawable.ic_shield, AiraMemory.confirmActions(this), v -> {
                    AiraMemory.setConfirmActions(this,
                            !AiraMemory.confirmActions(this));
                    buildUi();
                }));

        root.addView(spacer(16));
        root.addView(section("Aira'r voice"));
        root.addView(row("Online Bangla voice (sera quality)",
                "Internet thakle Google er Bangla meye voice e bolbe",
                R.drawable.ic_wave, OnlineVoice.enabled(this), v -> {
                    boolean turningOn = !OnlineVoice.enabled(this);
                    OnlineVoice.setEnabled(this, turningOn);
                    buildUi();
                    if (turningOn) testVoice();
                }));
        root.addView(row("Bangla neural voice (offline backup)",
                "Internet na thakle offline voice e bolbe",
                R.drawable.ic_spark, PiperTts.enabled(this), v -> {
                    boolean turningOn = !PiperTts.enabled(this);
                    PiperTts.setEnabled(this, turningOn);
                    buildUi();
                    if (turningOn) testVoice();
                }));
        root.addView(row("Voice language: "
                        + ("bn".equals(AiraVoice.language(this)) ? "Bangla" : "English"),
                "Tap kore bodlao — konta bhalo lage shune dekho",
                R.drawable.ic_wave, null, v -> {
                    AiraVoice.setLanguage(this,
                            "bn".equals(AiraVoice.language(this)) ? "en" : "bn");
                    if (ttsReady) AiraVoice.configure(this, tts);
                    buildUi();
                    testVoice();
                }));
        root.addView(sliderRow("Kotha bolar speed", AiraVoice.rate(this), 0.7f, 1.3f,
                value -> {
                    AiraVoice.setRate(this, value);
                    if (ttsReady) AiraVoice.configure(this, tts);
                }));
        root.addView(sliderRow("Voice er pitch (chikon/mota)", AiraVoice.pitch(this),
                0.7f, 1.5f, value -> {
                    AiraVoice.setPitch(this, value);
                    if (ttsReady) AiraVoice.configure(this, tts);
                }));
        Button testBtn = actionButton("Voice test koro", "#7C3AED");
        testBtn.setOnClickListener(v -> testVoice());
        root.addView(testBtn);
        root.addView(text("Tip: voice aro bhalo chaile phone er Settings > "
                + "Text-to-speech > Google voice data theke Bangla voice download "
                + "kore nio, Aira nijei sera ta beche nibe.", 13, "#A5A5C0", false));

        root.addView(spacer(16));
        root.addView(section("AI Brain (optional, free)"));
        String provider = AiBrain.provider(this);
        String providerName = "groq".equals(provider) ? "Groq (free)"
                : "openai".equals(provider) ? "OpenAI" : "Gemini (free)";
        root.addView(row("AI provider: " + providerName,
                "Tap kore bodlao: Gemini / Groq / OpenAI — je kono ekta key dilei hobe",
                R.drawable.ic_spark, null, v -> {
                    String cur = AiBrain.provider(this);
                    String next = "gemini".equals(cur) ? "groq"
                            : "groq".equals(cur) ? "openai" : "gemini";
                    AiBrain.setProvider(this, next);
                    buildUi();
                }));
        root.addView(row(providerName + " API key", AiBrain.hasKey(this)
                        ? "Key save ache"
                        : "Key nai — Gemini: aistudio.google.com/apikey, "
                                + "Groq: console.groq.com/keys",
                R.drawable.ic_spark, AiBrain.hasKey(this), null));
        LinearLayout keyRow = new LinearLayout(this);
        keyRow.setOrientation(LinearLayout.HORIZONTAL);
        EditText keyBox = new EditText(this);
        keyBox.setHint(providerName + " API key paste koro…");
        keyBox.setInputType(android.text.InputType.TYPE_CLASS_TEXT
                | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
        keyBox.setHintTextColor(Color.parseColor("#6B6B85"));
        keyBox.setTextColor(Color.WHITE);
        keyBox.setBackground(rounded("#1E1E33", 16));
        keyBox.setPadding(dp(16), dp(14), dp(16), dp(14));
        keyBox.setLayoutParams(new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        keyRow.addView(keyBox);
        Button saveBtn = smallButton("Save", "#7C3AED");
        saveBtn.setOnClickListener(v -> {
            String key = keyBox.getText().toString().trim();
            if (key.isEmpty()) {
                Toast.makeText(this, "Age key ta paste koro", Toast.LENGTH_SHORT).show();
                return;
            }
            AiBrain.saveKeyFor(this, AiBrain.provider(this), key);
            keyBox.setText("");
            Toast.makeText(this, "AI Brain ON", Toast.LENGTH_SHORT).show();
            buildUi();
        });
        keyRow.addView(saveBtn);
        root.addView(keyRow);
        Button apiTestBtn = actionButton("API test koro", "#0EA5E9");
        apiTestBtn.setOnClickListener(v -> {
            if (!AiBrain.hasKey(this)) {
                Toast.makeText(this, "Age key save koro", Toast.LENGTH_SHORT).show();
                return;
            }
            Toast.makeText(this, "Test kortesi...", Toast.LENGTH_SHORT).show();
            AiBrain.askAsync(this, "koyta baje", out ->
                    Toast.makeText(this, out, Toast.LENGTH_LONG).show());
        });
        root.addView(apiTestBtn);
        if (AiBrain.hasKey(this)) {
            Button keyDeleteBtn = actionButton("API key muche dao", "#DC2626");
            keyDeleteBtn.setOnClickListener(v -> {
                AiBrain.saveKeyFor(this, AiBrain.provider(this), "");
                Toast.makeText(this, "Key muche dilam", Toast.LENGTH_SHORT).show();
                buildUi();
            });
            root.addView(keyDeleteBtn);
        }

        root.addView(spacer(16));
        root.addView(section("Screen AI (Joyride mode, Pro lagbe na)"));
        root.addView(row("Screen AI",
                ScreenAgent.enabled(this)
                        ? "ON — \"screen dekhe ...\" bollei Aira screen dekhe "
                                + "tap/swipe/type kore kaj korbe (free Gemini key diye)"
                        : "OFF — on korle \"screen dekhe ...\" command kaj korbe",
                R.drawable.ic_spark, ScreenAgent.enabled(this), v -> {
                    ScreenAgent.setEnabled(this, !ScreenAgent.enabled(this));
                    buildUi();
                }));
        root.addView(text("Kivabe bolba: \"screen dekhe YouTube khule lofi gan "
                + "search koro\", \"screen dekhe bolo ki ache\", \"screen e "
                + "settings khule wifi on koro\". Thamate: Aira khule \"thamo\" bolo. "
                + "Privacy: shudhu command dilei screenshot tomar nijer API key diye "
                + "AI te jay; password field ar banking/wallet app e Screen AI "
                + "nijei theme jay. Taka pathano/delete type kaj e age jiggesh korbe.",
                13, "#A5A5C0", false));

        root.addView(spacer(16));
        root.addView(section("Speechmatics (voice shona)"));
        root.addView(row("Speechmatics diye shuno",
                "Google er bodle Speechmatics Bangla recognition (key lagbe)",
                R.drawable.ic_mic, SpeechmaticsStt.enabled(this), v -> {
                    SpeechmaticsStt.setEnabled(this,
                            !SpeechmaticsStt.enabled(this));
                    buildUi();
                }));
        LinearLayout smRow = new LinearLayout(this);
        smRow.setOrientation(LinearLayout.HORIZONTAL);
        EditText smBox = new EditText(this);
        smBox.setHint("Speechmatics API key paste koro...");
        smBox.setInputType(android.text.InputType.TYPE_CLASS_TEXT
                | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
        smBox.setHintTextColor(Color.parseColor("#6B6B85"));
        smBox.setTextColor(Color.WHITE);
        smBox.setBackground(rounded("#1E1E33", 16));
        smBox.setPadding(dp(16), dp(14), dp(16), dp(14));
        smBox.setLayoutParams(new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        smRow.addView(smBox);
        Button smSave = smallButton("Save", "#7C3AED");
        smSave.setOnClickListener(v -> {
            String key = smBox.getText().toString().trim();
            if (key.isEmpty()) {
                Toast.makeText(this, "Age key ta paste koro",
                        Toast.LENGTH_SHORT).show();
                return;
            }
            SpeechmaticsStt.saveKey(this, key);
            SpeechmaticsStt.setEnabled(this, true);
            smBox.setText("");
            Toast.makeText(this, "Speechmatics ON", Toast.LENGTH_SHORT).show();
            buildUi();
        });
        smRow.addView(smSave);
        root.addView(smRow);

        root.addView(spacer(16));
        root.addView(section("Memory"));
        root.addView(row("Aira'r memory dekho",
                AiraMemory.memories(this).size() + " ta jinish mone ache",
                R.drawable.ic_memory, null, v -> showMemory()));
        root.addView(spacer(24));
        root.addView(text("Aira v3.6 — tomar nijer voice assistant", 13, "#6B6B85", false));
    }

    // ---------------- actions ----------------

    private void toggleFloating() {
        if (FloatingButtonService.isRunning()) {
            stopService(new Intent(this, FloatingButtonService.class));
        } else {
            if (!Settings.canDrawOverlays(this)) {
                Toast.makeText(this, "Age floating button permission dao",
                        Toast.LENGTH_LONG).show();
                startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:" + getPackageName())));
                return;
            }
            startService(new Intent(this, FloatingButtonService.class));
        }
        root.postDelayed(this::buildUi, 400);
    }

    private void toggleWake() {
        if (WakeWordService.isRunning()) {
            stopService(new Intent(this, WakeWordService.class));
        } else {
            if (!hasPerm(Manifest.permission.RECORD_AUDIO)) {
                Toast.makeText(this, "Age mic permission dao", Toast.LENGTH_LONG).show();
                requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 201);
                return;
            }
            Intent i = new Intent(this, WakeWordService.class);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(i);
            } else {
                startService(i);
            }
        }
        root.postDelayed(this::buildUi, 400);
    }

    private void testVoice() {
        if (OnlineVoice.enabled(this)) {
            boolean started = OnlineVoice.get(this).speak(
                    "Assalamu alaikum Afran, ami Aira. Ekhon amar voice ta kemon "
                            + "lagche bolo to?", success -> {
                        if (!success) testOfflineVoice();
                    });
            if (started) return;
        }
        testOfflineVoice();
    }

    private void testOfflineVoice() {
        if (PiperTts.enabled(this)) {
            boolean started = PiperTts.get(this).speak(
                    "Assalamu alaikum Afran, ami Aira. Ekhon amar voice ta kemon "
                            + "lagche bolo to?", null);
            if (started) return;
        }
        if (!ttsReady) {
            Toast.makeText(this, "Voice ready hocche, ek second por abar try koro",
                    Toast.LENGTH_SHORT).show();
            return;
        }
        AiraVoice.configure(this, tts);
        tts.speak("Assalamu alaikum Afran, ami Aira. Ekhon amar voice ta kemon "
                        + "lagche bolo to?",
                TextToSpeech.QUEUE_FLUSH, null, "test");
    }

    private void showMemory() {
        List<String> mem = AiraMemory.memories(this);
        String body = mem.isEmpty()
                ? "Ekhono kichu mone nai. Bolo: \"Mone rakho amar basha Dhaka\""
                : String.join("\n• ", mem);
        new AlertDialog.Builder(this)
                .setTitle("Aira'r memory")
                .setMessage(mem.isEmpty() ? body : "• " + body)
                .setPositiveButton("Thik ache", null)
                .show();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions,
                                           int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        buildUi();
    }

    private boolean hasPerm(String perm) {
        return checkSelfPermission(perm) == PackageManager.PERMISSION_GRANTED;
    }

    // ---------------- UI helpers ----------------

    private interface SliderListener {
        void onValue(float value);
    }

    private View sliderRow(String label, float current, float min, float max,
                           SliderListener listener) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(rounded("#1E1E33", 16));
        box.setPadding(dp(18), dp(14), dp(18), dp(10));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, dp(5), 0, dp(5));
        box.setLayoutParams(lp);
        TextView tv = text(label + ": "
                + String.format(Locale.ENGLISH, "%.2f", current), 15, "#FFFFFF", false);
        box.addView(tv);
        SeekBar bar = new SeekBar(this);
        bar.setMax(100);
        bar.setProgress((int) ((current - min) / (max - min) * 100));
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                float value = min + (max - min) * progress / 100f;
                tv.setText(label + ": " + String.format(Locale.ENGLISH, "%.2f", value));
                listener.onValue(value);
            }

            @Override public void onStartTrackingTouch(SeekBar seekBar) { }

            @Override public void onStopTrackingTouch(SeekBar seekBar) { testVoice(); }
        });
        box.addView(bar);
        return box;
    }

    /** One settings row: icon, title, subtitle, and a clear ON/OFF badge. */
    private View row(String title, String subtitle, int iconRes, Boolean on,
                     View.OnClickListener click) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.HORIZONTAL);
        box.setGravity(Gravity.CENTER_VERTICAL);
        box.setBackground(rounded("#1E1E33", 16));
        box.setPadding(dp(18), dp(14), dp(14), dp(14));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, dp(5), 0, dp(5));
        box.setLayoutParams(lp);

        TextView icon = new TextView(this);
        icon.setCompoundDrawablesWithIntrinsicBounds(iconRes, 0, 0, 0);
        box.addView(icon);

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.setPadding(dp(14), 0, dp(10), 0);
        texts.setLayoutParams(new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        texts.addView(text(title, 16, "#FFFFFF", true));
        texts.addView(text(subtitle, 13, "#A5A5C0", false));
        box.addView(texts);

        if (on != null) {
            TextView badge = new TextView(this);
            badge.setText(on ? "ON" : "OFF");
            badge.setTextColor(Color.WHITE);
            badge.setTextSize(13);
            badge.setTypeface(Typeface.DEFAULT_BOLD);
            badge.setGravity(Gravity.CENTER);
            badge.setPadding(dp(14), dp(6), dp(14), dp(6));
            badge.setBackground(rounded(on ? "#16A34A" : "#DC2626", 100));
            box.addView(badge);
        }
        if (click != null) box.setOnClickListener(click);
        return box;
    }

    private TextView section(String s) {
        TextView tv = text(s, 18, "#FFFFFF", true);
        tv.setPadding(0, dp(6), 0, dp(4));
        return tv;
    }

    private Button actionButton(String label, String color) {
        Button b = new Button(this);
        b.setText(label);
        b.setTextColor(Color.WHITE);
        b.setTextSize(16);
        b.setBackground(rounded(color, 16));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, dp(5), 0, dp(5));
        b.setLayoutParams(lp);
        return b;
    }

    private Button smallButton(String label, String color) {
        Button b = new Button(this);
        b.setText(label);
        b.setTextColor(Color.WHITE);
        b.setBackground(rounded(color, 16));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(dp(10), 0, 0, 0);
        b.setLayoutParams(lp);
        return b;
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

    private View spacer(int h) {
        View v = new View(this);
        v.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(h)));
        return v;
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
}

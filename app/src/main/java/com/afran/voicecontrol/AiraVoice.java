package com.afran.voicecontrol;

import android.content.Context;
import android.content.SharedPreferences;
import android.speech.tts.TextToSpeech;
import android.speech.tts.Voice;

import java.util.Locale;
import java.util.Set;

/**
 * Aira's speaking voice. Picks the highest-quality voice the phone has
 * (Google network voices sound far more human than the default local one),
 * and applies the user's pitch/speed settings.
 */
public class AiraVoice {

    private static final String PREFS = "aira_voice";

    public static float rate(Context ctx) {
        return prefs(ctx).getFloat("rate", 0.98f);
    }

    public static float pitch(Context ctx) {
        return prefs(ctx).getFloat("pitch", 1.08f);
    }

    /** "bn" = Bangla voice, "en" = English voice. */
    public static String language(Context ctx) {
        return prefs(ctx).getString("language", "bn");
    }

    public static void setRate(Context ctx, float v) {
        prefs(ctx).edit().putFloat("rate", v).apply();
    }

    public static void setPitch(Context ctx, float v) {
        prefs(ctx).edit().putFloat("pitch", v).apply();
    }

    public static void setLanguage(Context ctx, String v) {
        prefs(ctx).edit().putString("language", v).apply();
    }

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** Call after TTS init succeeds. */
    public static void configure(Context ctx, TextToSpeech tts) {
        String lang = language(ctx);
        Locale wanted = "en".equals(lang) ? Locale.US : new Locale("bn", "BD");
        int r = tts.setLanguage(wanted);
        if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED) {
            tts.setLanguage(Locale.ENGLISH);
        }
        // Pick the best available voice for the language: highest quality,
        // preferring a female-sounding network voice when present.
        try {
            Set<Voice> voices = tts.getVoices();
            if (voices != null) {
                Voice best = null;
                int bestScore = -1;
                for (Voice v : voices) {
                    if (v.getLocale() == null) continue;
                    String vLang = v.getLocale().getLanguage();
                    if (!vLang.equals(wanted.getLanguage())) continue;
                    int score = v.getQuality() * 10;
                    if (v.isNetworkConnectionRequired()) score += 25;
                    String name = v.getName().toLowerCase(Locale.ROOT);
                    if (name.contains("female") || name.contains("-f-")
                            || name.contains("f00") || name.contains("f01")) score += 15;
                    if (v.getFeatures() != null
                            && v.getFeatures().contains("notInstalled")) score -= 100;
                    if (score > bestScore) {
                        bestScore = score;
                        best = v;
                    }
                }
                if (best != null) tts.setVoice(best);
            }
        } catch (Exception ignored) {
            // Some TTS engines throw on getVoices; default voice still works.
        }
        tts.setSpeechRate(rate(ctx));
        tts.setPitch(pitch(ctx));
    }
}

# Aira bug hunt — 2026-12-29 night (v1.6 -> v1.7)

## Fixed in v1.7
1. **Play Protect hard block (v1.6 fix):** SEND_SMS / QUERY_ALL_PACKAGES / CAMERA /
   FLASHLIGHT permissions removed. SMS now goes through the SMS app compose
   screen + Accessibility auto-send, like WhatsApp.
2. **Wake word false positive:** "bhaira" contained "aira" and triggered Aira.
   Wake words now need word boundaries.
3. **Wake-mode confirmation dead end:** "Aira, ha" was too short and just opened
   the app. Short answers (ha/na/yes/no/1/2/3/prothom ta) now execute directly.
4. **Mic conflict:** "Hey Aira" loop and the main screen fought over the
   microphone. Main screen now pauses the wake loop while it listens.
5. **Confirmation prompt didn't listen:** after "Ha bolo?" / "Konta?" the app
   now auto-listens for the answer (even without conversation mode).
6. **Yes/no too strict:** "ha call dao" / "ok koro" / "na thak" now work,
   while "hajar" / "namaz" don't false-trigger.
7. **Stale pending actions:** an unanswered confirmation/choice expired never;
   a later unrelated "ha" could place an old call. Now expires after 2 minutes.
8. **Duplicate contact names:** two contacts saved with the exact same name but
   different numbers overwrote each other. Both are kept and labelled with the
   last 4 digits for the choice list.
9. **Toggle state after rotation/reopen:** floating/wake toggles used in-memory
   flags that reset while services kept running (inverted toggle). They now
   read the real service state.
10. **Auto-send stacking:** repeated scheduleAutoSend calls could stack and tap
    Send twice. Previous pending auto-send is now cancelled.
11. **Typing hint bug:** hint text comparison always failed, so typing could
    prepend the field's hint. Fixed.
12. **API key in URL:** Gemini key moved from query string to x-goog-api-key
    header; shared executor instead of leaking one per request; empty
    candidates (safety block) handled with a proper reply.
13. **"Sob bhule jao"** now also clears conversation history, not just facts.
14. **Wake service crash risk:** Android 14+ refusing a microphone foreground
    service on background restart now stops the service instead of crashing.
15. **Parser gaps:** "light jalao", "volume bondho/off" (mute), "gmail check
    koro", "call history kholo" (no longer treated as a person), "sare 7 tay
    alarm" = 7:30, "5 timer" defaults to minutes.
16. **Conversation mode** no longer starts listening after the app has been
    backgrounded by a command that opened another app.
17. Wake-mode commands now also record conversation history.

## Known limitations (not bugs)
- Voice recognition needs internet (Google service); wake loop can beep on
  some phones and uses extra battery.
- Contact search runs on the main thread; very large contact lists
  (thousands) may cause a brief pause.
- Auto-send depends on WhatsApp/Gmail/SMS app Send button ids/descriptions;
  a future update of those apps could break it (message stays typed, user
  taps Send manually).
- Play Protect may still warn/block on some devices because of Accessibility;
  temporarily turning off Play Protect scanning during install is the
  workaround, then turn it back on.

## Round 2 (independent review) — fixed in v1.8
- **CRITICAL: INTERNET permission was missing** — AI Brain could never work.
  Also added SET_ALARM permission and allowBackup=false (API key/memory
  no longer extractable via backup).
- Message-body hijack: "WhatsApp e Niloy ke bolo torch on koro" turned the
  torch on. Structured message/call/typing commands now parse first.
- Auto-send now verifies the prefilled message text is on screen before
  tapping Send (never sends a draft from another chat).
- Bangla হ্যাঁ/না confirmation never matched (Java \b is ASCII-only). Fixed.
- Alarm validation (25 tay / 7:99 rejected, dupur 1 = 13:00, rat 12 = 00:00,
  Bangla digits ৭টা parse).
- Pending choice: exact saved name wins; "niloy fnd" no longer picks niloy92.
- Empty-body messages ("Niloy ke SMS pathao") no longer send the word "pathao".
- Wake loop: in-flight guard, error backoff, stops on permission/language
  errors, restarts listening from TTS onDone (no longer hears its own voice),
  pending answers work without repeating "Aira", top recognition result only,
  wake word must be at sentence start, silence extra fixed to long.
- Permission grant now resumes listening; wake pause happens after checks.
- Fuzzy matching: short names ("ma") no longer match Mamun/Kamal; same number
  in +880 vs 017 format dedupes.
- Conversation mode: stale utterance callbacks ignored, re-listens on silence
  (limited), AI results are generation-checked and dropped if stale/destroyed.
- Floating button: crash guards, drag clamped to screen, cancel handled.
- Other apps can no longer launch Aira with autostart to turn the mic on.
- Forget-memory uses word matching ("bhule jao ma" no longer wipes everything
  containing "ma"); memory facts keep original casing; AI context capped.
- Tap gesture is 60ms (was 300ms long-press); accessibility instance cleared
  on destroy; app-open matching scored and skips empty labels; short codes
  (999) dial directly; package-visibility queries for WhatsApp/Gmail/SMS;
  adaptive launcher icon.

## Round 3 (first real-device test) — fixed in v2.0
- **ROOT CAUSE of clipped quadrant UI + "built for an older version" dialog:**
  AndroidManifest had no <uses-sdk> and the manual aapt2 build passed no
  --target-sdk-version, so the APK defaulted to targetSdk < 4. Android ran
  Aira in ancient compatibility mode (normal-screen only, scaled quadrant,
  legacy implied permissions). Fixed: uses-sdk min 26 / target 34 in the
  manifest, supports-screens anyDensity, and build-apk.sh now passes
  --min-sdk-version 26 --target-sdk-version 34. Verified with aapt2 badging.
- Also v1.9: root layout MATCH_PARENT inside ScrollView + fillViewport.

## Round 3x (2026-12-29 night, v3.0 -> v3.1)
Three independent reviews (new sherpa/Piper code, command engine, UI/packaging).
Fixed in v3.1: resources.arsc was compressed (Android 11+ install failure);
wake service held mic while main screen listened (now stops AudioRecord on
pause); background activity launch (full-screen intent notification added);
neural voice failure silently swallowed reply (now falls back to system TTS);
Piper track race + sentence-chunked interruptible speech; VIBRATE permission;
auto-send bound to intended app + exact editable-field text + flagReportViewIds
+ WhatsApp Business send id/fallback; "Mama/Apu/Bhai" contacts now match;
personality replies no longer hijack message bodies; trailing punctuation
stripped; confirmation yes/no stricter; Rahim no longer matches Rahima;
BanglaText converts mixed-script per word; recognizer cancel on stop tap;
AI-path confirmation auto-listens; neural-voice toggle no longer tests when
turning off. Signing keystore backed up as aira-signing.keystore.bak.
Known remaining: arm64-only APK; Bangla-script contact/app names; message
body lowercase; settings rebuild loses unsaved API key text.

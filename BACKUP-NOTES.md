# Aira backup notes
- Source code: app/src/main/java/com/afran/voicecontrol/
- Build: ./build-apk.sh (needs toolchain/ JDK17+Android SDK34 and sherpa/ jars:
  sherpa-onnx 1.13.8 AAR classes.jar + kotlin-stdlib + arm64 .so libs +
  KWS gigaspeech int8 model + Bangla VITS int8 model in assets)
- aira-signing.keystore.bak = APK signing key. KEEP PRIVATE. Without it,
  future APKs cannot update the installed app.
- Version at backup: v3.1 (versionCode 14), 2026-12-29.

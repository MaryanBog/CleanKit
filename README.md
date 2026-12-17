# CleanKit — Native Android Utilities Hub (KMP + Compose Multiplatform)

**CleanKit** is a lightweight, 100% offline hub of native Android system utilities — built with zero ads, zero subscriptions, no watermarks, and no data collection. Powered by Kotlin Multiplatform and Compose Multiplatform using pure Android native APIs.

## Four Native Tools on One Table

1. **Screen Recorder (1080p • 60 FPS)** — Screen capture with internal audio (`AudioPlaybackCapture`), microphone, 5s countdown, and Zero-Loss Video Trimmer (`Movies/CleanRec`).
2. **Smart Voice Recorder (MIC • DSP)** — Screen-off background AAC (`.m4a`) recording with hardware `NoiseSuppressor` & `AutomaticGainControl` (plus software DSP fallback), waveform visualizer, and built-in player (`Music/CleanKit`).
3. **Zero-Loss Audio Extractor (M4A)** — Instant `.m4a` audio track extraction from any video without re-encoding (`MediaExtractor` + `MediaMuxer`).
4. **Hidden Android Settings (OS Intents)** — Direct shortcuts to Notification History, Radio Info (4G/5G & dBm), Battery Optimization, App Usage Access, Developer Options, and Device Status.

## Google Play Store Listing (English)

* **App Name:** `CleanKit: Recorder & Tools`
* **Short Description:** `Ad-free screen & voice recorder, zero-loss audio extractor & hidden settings.`
* **Full Description:**

CleanKit is a lightweight, 100% offline toolbox of native Android utilities — with zero ads, zero subscriptions, no watermarks, and no tracking.

Four essential tools on one clean table:

1. SCREEN RECORDER (1080p • 60 FPS)
• Record your screen with internal system audio, microphone, or both.
• 5-second countdown with live timer and Stop button in the notification shade.
• Built-in Zero-Loss Video Trimmer — cut clips instantly without re-encoding.
• Saved directly to your public Movies folder.

2. SMART VOICE RECORDER (DSP & Screen-Off)
• Record clear voice memos in AAC (.m4a) even when your screen is locked.
• Uses hardware Noise Suppressor & Automatic Gain Control (with smart software DSP fallback).
• Live voice waveform, built-in audio player, and instant sharing.

3. ZERO-LOSS AUDIO EXTRACTOR
• Extract original audio tracks from any video file into .m4a in a split second without quality loss.
• Listen to or share extracted tracks right inside the app.

4. HIDDEN ANDROID SETTINGS
• One-tap shortcuts to deep built-in system screens: Notification History, Phone & Radio Info (4G/5G mode & dBm signal), Battery Optimization, App Usage Access, and Developer Options.
• Automatically checks firmware compatibility on your device.

Why CleanKit?
• No internet permission — your files never leave your phone.
• Ultra-lightweight (~6 MB) — built purely on native Android media APIs.
• Instant language switcher (English, Русский, 中文).

## Roadmap (v2.1+ — 6-Card Table)

5. **Text Studio (`Offline TTS & Teleprompter`)**
   * **Offline Voiceover (`TTS`):** Paste any script and synthesize clean narrator audio directly to `.wav` without internet (`TextToSpeech.synthesizeToFile`) with language (`RU / EN / ZH`), speed (`0.7x–1.5x`), and pitch controls.
   * **Floating Teleprompter:** Semi-transparent scrolling script overlay on top of the camera app for smooth talking-head videos without losing eye contact.

6. **Media Workshop (`Frame • Mute • Speed • Compress • EXIF`)**
   * **Cover Frame Grabber:** Extract crisp, full-resolution `.jpg` frames from any video timestamp (`MediaMetadataRetriever`) for TikTok, Reels, and Shorts thumbnails.
   * **Zero-Loss Video Muter:** Strip audio tracks from videos in a split second without re-encoding (`MediaExtractor` + `MediaMuxer`).
   * **Speed Ramp (`0.5x – 2.0x`):** Speed up or slow down videos without quality loss by remuxing timestamps.
   * **Video Compressor:** Shrink heavy 4K/1080p clips into lightweight `720p`/`1080p` files via native `MediaCodec`.
   * **Photo EXIF Cleaner:** Strip hidden GPS location, camera model, and timestamps from images before sharing.

7. **Hidden Settings Smart Upgrade**
   * Automatically route users to **About Phone / Software Info** when Developer Options are not yet enabled on the device.

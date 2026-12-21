# VeloTube

A Material 3 Expressive YouTube client for Android powered by **SmartTube's `MediaServiceCore`** backend, built with Kotlin, Jetpack Compose, and Media3 / ExoPlayer.

## Features
- **Material 3 Expressive UI** — dynamic Material You colors (Android 12+), pure `#000000` AMOLED dark mode toggle, rounded expressive shapes, floating bottom navigation bar, springy interaction physics, and **no heavy real-time blurs** for smooth performance on low-end phones.
- **SmartTube Backend (`MediaServiceCore`)** — Home, Trending, Music, Gaming, News, Sports, Live feeds, Search with live suggestions, Subscriptions, Channel pages, Watch History, and Playlists.
- **Google Account Login** — SmartTube device-code sign-in (`yt.be/activate`, no MicroG needed) with multi-account switcher and guest mode fallback.
- **Media3 / ExoPlayer Playback** — background audio via `MediaSessionService`, Picture-in-Picture (PiP), quality & speed pickers, chapters, and low-end-tuned buffer sizing.
- **SponsorBlock & DeArrow** — auto-skip sponsor/self-promo/intro/outro segments with timeline markers and toast notifications, plus DeArrow clean titles & thumbnails.
- **Shorts** — vertical swipe feed with ExoPlayer playback.
- **Comments** — modal comments sheet with nested replies & pagination.

## Building
```bash
# Prerequisites: Android SDK (API 35 & 36), JDK 21 (or 17), Gradle 8.8
gradle :app:assembleDebug
```
The compiled debug APK is written to `app/build/outputs/apk/debug/app-debug.apk`.

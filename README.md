# Mirunema Android

Zero-dependency Android Mobile & Android TV streaming app (package `com.lk21.cinema`, v2.0.0) in a matte black (`#0A0A0B`) and crimson (`#E50914`) UI. Aggregates movies, series, and anime with built-in ad/popup blocking, DNS-over-HTTPS (DoH), and a custom OSD over WebView playback.

> Personal/hobby project. Content is scraped from third-party public sites; availability depends on upstream domains and embed servers.

## Features

- **Multi-source catalog** — LK21 (movies), NontonDrama (series), and Animasu (anime) with category browsing by type, year, and region.
- **Live search & history** — Instant suggestions while typing and persisted search history (`SearchHistoryStore`). Android TV D-pad and on-screen keyboard supported.
- **Continue Watching & Watchlist** — Local resume positions per movie/episode (`WatchHistoryStore`) and saved favorites (`FavoritesStore`).
- **Custom Player OSD & Gestures** — Single WebView playback with the Mirunema Frontier HUD overlay (`PlayerHudOverlay`), cross-origin iframe `postMessage` bridge (`AdBlockFilter.IFRAME_BRIDGE_JS`) for auto-play and remote controls across CAST, P2P, HYDRAX, and anime mirrors:
  - Double-tap center to play/pause, double-tap left/right to seek (configurable 5–60s step).
  - Left-side vertical swipe for brightness, right-side for volume.
  - Auto-landscape on play, Picture-in-Picture (PiP), playback speed, quality/server switcher, and episode prev/next.
  - Buffering indicator and automatic stall recovery (auto-nudge `play()` at 7s, micro-seek at 12s, server-switch hint at 14s).
- **DNS-over-HTTPS (DoH) & Loopback Proxy** — Built-in zero-dependency DoH resolver (`DohNetwork`) supporting Cloudflare (`1.1.1.1`), Google (`8.8.8.8`), or system DNS, with TTL cache, DNS prefetching, retry/backoff, and an optional local HTTP/CONNECT proxy for WebView streams.
- **Ad & Popup Shield** — Blocks known ad hosts, popups, and external link escapes inside the player WebView.
- **Android TV Ready** — Leanback launcher banner, D-pad focus & virtual cursor overlay (`CursorOverlayView`), Home Screen Channels & Watch Next integration (`TvChannelsHelper`, `TvChannelReceiver`), and `mirunema://detail` deep links.
- **Pixel-sharp Assets** — Programmatic UI with 28+ native XML `VectorDrawable` icons and bundled fonts (`Chakra Petch`, `Inter`, `Space Mono`). No external Gradle dependencies.

## Project Structure

```
lk21-android/
├── app/src/main/
│   ├── AndroidManifest.xml
│   ├── java/com/lk21/cinema/
│   │   ├── MainActivity.kt         # Home catalog, filters, search, TV focus
│   │   ├── DetailActivity.kt       # Synopsis, watchlist, server/episode picker
│   │   ├── PlayerActivity.kt       # WebView player, DoH interception, bridge, PiP
│   │   ├── PlayerHudOverlay.kt     # Frontier OSD, seekbar, gesture indicators
│   │   ├── SettingsActivity.kt     # Playback, gesture, shield, and DoH settings
│   │   ├── AboutActivity.kt        # App info & documentation
│   │   ├── DohNetwork.kt           # DoH resolver + loopback HTTP/CONNECT proxy
│   │   ├── Lk21Client.kt           # LK21 / NontonDrama scraper & HTTP retries
│   │   ├── AnimasuClient.kt        # Animasu anime scraper & mirror decoder
│   │   ├── AdBlockFilter.kt        # Ad host filter + iframe postMessage bridge JS
│   │   ├── AppSettings.kt          # SharedPreferences wrapper
│   │   ├── PosterLoader.kt         # Concurrent image loader with disk cache
│   │   ├── FavoritesStore.kt       # Saved watchlist persistence
│   │   ├── WatchHistoryStore.kt    # Resume timestamps & last episode state
│   │   ├── SearchHistoryStore.kt   # Recent queries persistence
│   │   ├── TvChannelsHelper.kt     # Android TV Home Screen Channels & Watch Next
│   │   ├── TvChannelReceiver.kt    # Boot/EPG channel initialization receiver
│   │   ├── CursorOverlayView.kt    # Virtual D-pad cursor for Android TV
│   │   ├── Models.kt               # Shared data models
│   │   └── UiStyle.kt              # Palette, typography, and view helpers
│   └── res/
│       ├── drawable/               # XML VectorDrawables & seekbar shapes
│       └── font/                   # Bundled TTF fonts
├── build.sh                        # Convenience debug build (+ optional adb install)
└── app/build.gradle.kts            # compileSdk 35, minSdk 26, targetSdk 35, JVM 17
```

## Build & Install

### Requirements

- JDK 17 (`JAVA_HOME`)
- Android SDK 35 (`ANDROID_HOME`)
- Optional: `adb` for device installation

### Commands

Create `local.properties` pointing to your Android SDK if it does not exist:

```properties
sdk.dir=/path/to/android-sdk
```

Build debug APK:

```bash
./build.sh
# or directly:
./gradlew assembleDebug
```

Build and install to a connected device or TV:

```bash
./build.sh --install
```

Output APK: `app/build/outputs/apk/debug/app-debug.apk`.

## Configuration (In-App Settings)

| Category | Setting | Default |
|---|---|---|
| Playback | Preferred server | `CAST` |
| Playback | Default quality | `Auto` |
| Playback | Default speed | `1.0x` |
| Playback | Auto-landscape on play | On |
| Playback | Auto-next episode | On |
| Playback | Remember resume position | On |
| Controls | Swipe gestures (brightness/volume) | On |
| Controls | Double-tap center pause | On |
| Controls | Seek step | `10s` (5–60s) |
| Shield | Strict popup shield | On |
| Shield | Block ad hosts | On |
| Network & DNS | DNS-over-HTTPS (DoH) | `Cloudflare (1.1.1.1)` (`Google` / `Off` available) |
| Network & DNS | Route video streams via DoH | On |
| Discovery | Live suggestions / Continue Watching / Search history / Auto subtitles | On |

## Upstream Domains & Troubleshooting

- **Movies:** `tv13.lk21official.cc`
- **Series:** `tv1.nontondrama.vip`
- **Anime:** `animasu.love` (redirects to `v21.animasu.dog`; matched via `animasu.` in `AnimasuClient.isAnimasuUrl`)
- **CAST embeds returning 403 / "embedding blocked":** Ensure custom headers (such as `X-Embed-Origin: videonode.de`) are forwarded. If a specific embed host breaks behind the local DoH proxy, toggle **Route Video Streams via DoH** off in Settings.
- **Slow buffering:** Switch server via the player Server picker, or switch DoH provider between Cloudflare and Google in Settings.
- **Android TV empty channel warning:** Ensure the receiver has initialized channels after first launch or boot; `TvChannelReceiver` listens for `INITIALIZE_PROGRAMS` and `BOOT_COMPLETED`.

## License

Private repository — all rights reserved. Made by dzalik.

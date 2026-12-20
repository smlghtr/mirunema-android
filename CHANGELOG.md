# Changelog

All notable changes to Mirunema Android (`com.lk21.cinema`) are documented here.
Format loosely follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/).

## [2.1.0] - 2026-12-20

### Added
- **In-app update checker & installer (`AppUpdater.kt`, `ApkFileProvider.kt`):** Check GitHub Releases directly from Settings, download the latest APK with progress bar and cancel button, and launch the Android package installer without opening a browser.
- **Dynamic version labels:** Settings header, updater row, About row, and footnote now read `versionName` from `PackageInfo`.

## [2.0.0] - 2026-12-20

### Added
- **DNS-over-HTTPS (DoH) & loopback proxy (`DohNetwork.kt`):** Zero-dependency resolver supporting Cloudflare (`1.1.1.1` / `1.0.0.1`), Google (`8.8.8.8` / `8.8.4.4`), and Off (system DNS) with 60–600s TTL cache, DNS prefetching, IPv4 A-record resolution, and local `127.0.0.1` HTTP/CONNECT proxy preserving TLS SNI.
- **Network & DNS settings:** Added DoH provider picker and `Route Video Streams via DoH` toggle in `SettingsActivity` / `AppSettings`.
- **Player buffering & stall recovery:** Centered crimson buffering spinner, `BUFFERING` HUD state, auto-`play()` nudge at 7s stall, `+0.1s` micro-seek nudge at 12s stall, slow-server pill at 14s stall, and `onReceivedError` recovery prompt.
- **Cross-origin iframe `postMessage` bridge (`AdBlockFilter.IFRAME_BRIDGE_JS`):** Restores Mirunema OSD control, state sync, and auto-play across embedded CAST, P2P, HYDRAX, and anime players.
- **Anime source (`AnimasuClient.kt`):** Added Animasu scraping with episode listing and base64 mirror decoding (`ok.ru`, Dailymotion, AbyssPlayer).
- **Android TV Home Screen Channels & Watch Next:** Added `TvChannelsHelper`, `TvChannelReceiver`, and `mirunema://detail` deep links for launcher recommendation rows.
- **Mirunema rebrand & UI redesign:** Matte black (`#0A0A0B`) + crimson (`#E50914`) design system from `design/mirunema-redesign.figcraft`, 28+ native XML `VectorDrawable` icons, and bundled `Chakra Petch`, `Inter`, and `Space Mono` fonts.
- **Settings & About screens:** Added `SettingsActivity` (playback, gestures, shield, network, discovery toggles) and `AboutActivity` documentation page.

### Changed
- **HTTP resilience:** Bumped thread pools in `Lk21Client` and `PosterLoader` from 4 to 6; routed catalog, detail, poster, and bridge fetches through `DohNetwork.openConnection` with retry/backoff (up to 3 attempts on `502`/`503`/`504` or network errors) and DNS invalidation on failure.
- **Player architecture:** Consolidated to a single WebView + Mirunema Frontier OSD (`PlayerHudOverlay`) with `WebSettings.LOAD_DEFAULT` caching and `DohNetwork.prefetchUrls` on launch and episode switch.
- **Clean player chrome:** Removed centered paused/resumed toast obscuring the OSD; moved `"Made by dzalik"` strictly to `AboutActivity`.

### Fixed
- **CAST `"embedding blocked on this site"` (403):** Changed `DohNetwork.proxyWebRequest` from a narrow 7-header allowlist to forwarding all `request.requestHeaders` except hop-by-hop headers (and `accept-encoding` on `Range` requests), preserving `X-Embed-Origin: videonode.de` and `Cookie` fallback.
- **Anime server routing:** Updated `AnimasuClient.isAnimasuUrl` to match `animasu.` instead of only `animasu.love` after upstream redirected to `v21.animasu.dog`; added `v21.animasu.dog` to startup DoH prefetch.
- **Redirect retry loop bug:** Fixed `Lk21Client.httpGet` to `break` out of the 5-hop redirect loop on retryable failures instead of continuing remaining hops.
- **Android TV search keyboard:** Fixed search input focus handling so the on-screen keyboard opens reliably on TV.
- **Player gesture UX:** Removed disruptive on-screen drag-to-seek; kept seeking on the duration slider and double-tap left/right, with swipe-up/down reserved for brightness and volume.

## [1.0.0] - 2026-12-01

### Added
- Initial native Android Mobile & Android TV app (`com.lk21.cinema`) with zero external Gradle dependencies.
- LK21 (movies) and NontonDrama (series) catalog scraping, search with live suggestions, and filtering by type, year, and region.
- Episode selector, quality/server switcher, local watchlist (`FavoritesStore`), watch history/resume (`WatchHistoryStore`), and search history (`SearchHistoryStore`).
- Built-in WebView ad/popup blocking and external-link prevention.
- Notch/punch-hole display cutout handling, auto-landscape fullscreen playback, double-tap seek/pause, brightness/volume swipe gestures, back-button navigation, and Android TV D-pad cursor overlay.

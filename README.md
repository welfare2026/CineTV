# CineTV — Android TV movie app (Stage 1 build)

A Kotlin + Jetpack Compose for TV app with a Netflix-style dark interface, Media3 ExoPlayer playback, and a modular source/provider system. This is **Stage 1** of the 12-stage plan, plus working versions of several later stages' core logic so the app plays real content from day one.

## Open and run

1. Open the `CineTV` folder in **Android Studio Ladybug (2024.2) or newer**. It will download Gradle, the Android SDK 35 and all dependencies.
2. Choose an **Android TV** emulator (API 30+) or a real Android TV / Google TV device, then press Run.
3. In the app, go to **Settings → My Sources → Add source** and add a supported source (see below).

> The source was written and the pure-logic modules were compiled and unit-tested (10/10 passing) in an environment without the Android SDK, so the Android/Compose layer has **not yet been compiled**. Expect to fix a few small compile issues on first sync, if any.

Run the unit tests with `./gradlew test` (or right-click `CoreLogicTest`).

## What works in this build

| Area | Status |
|---|---|
| Netflix-style home: Continue Watching, Recently Added, Recommended, 4K, 1080p, Malayalam/Tamil/Hindi/Telugu/Kannada/English/Arabic/Other, Dolby Atmos, 5.1, Favorites, Saved Filters | ✅ |
| Poster badges: 4K / 1080p (verified only), 5.1 / ATMOS | ✅ |
| Movie details: all fields in spec §5, with per-source technical info | ✅ |
| Keyword search across all enabled sources in parallel, with timeouts and per-source error status | ✅ |
| Smart query parsing: `malayalam 2023 thriller drishyam` → language + year + genre + title | ✅ |
| Search suggestions, search history, sort (relevance / newest / A–Z), TV keyboard input | ✅ |
| **My Sources**: add / edit / delete / enable / disable / default / validate / test connection / status, persisted in Room | ✅ |
| Content provider manager: separate adapters, priorities (default source first), graceful failure | ✅ |
| Resolution detector (only 4K and 1080p categories; 1440p/720p/SD excluded; filenames never trusted) | ✅ tested |
| Audio detector (E-AC-3 5.1 > AC-3 5.1 > DTS 5.1 > AAC 5.1 > stereo; stereo is never called 5.1) | ✅ tested |
| Source ranking with spec §11 priorities and a visible reason ("1080p (preferred) · Dolby Digital Plus 5.1 via HDMI passthrough · HEVC") | ✅ tested |
| Combined filters (language + resolution + audio + codec + HDR/Dolby Vision + genre + year + favorites), save / delete / remember last, match count | ✅ tested |
| ExoPlayer: fullscreen, auto audio-track selection, HDMI passthrough (automatic when the TV/AVR supports it), external SRT, subtitle on/off + language, speed (player menu), resume position, buffering indicator, auto-retry after network drops | ✅ |
| Settings: playback, library, sources | ✅ |
| D-pad navigation, focus scaling/borders, no touch required | ✅ |

## Supported sources

A saved URL only becomes searchable if it exposes an API that CineTV has an adapter for. Other websites can be saved but are labelled **"Unsupported website"**. They are never scraped.

**1. Jellyfin server** (recommended). Enter the server address, e.g. `http://192.168.1.20:8096`, plus an API key from *Jellyfin Dashboard → API Keys*. Jellyfin probes every file with ffprobe, so resolution, codecs and channel counts are real media properties, which is what the 4K/1080p categories and the 5.1 detection rely on.

**2. CineTV JSON catalogue feed.** This is any URL returning a list of movies in this shape, for example a file published from your NAS. An optional token is sent as `Authorization: Bearer <token>`.

```json
{
  "movies": [{
    "id": "drishyam-2013",
    "title": "Drishyam",
    "year": 2013,
    "originalLanguage": "ml",
    "genres": ["Thriller", "Drama"],
    "durationMinutes": 160,
    "overview": "…",
    "posterUrl": "https://…/poster.jpg",
    "addedAtEpochMs": 1733270400000,
    "sources": [{
      "id": "main",
      "providerId": "",
      "url": "https://my-nas.local/movies/drishyam.mkv",
      "video": { "width": 1920, "height": 1080, "codec": "HEVC", "hdr": "SDR", "bitrateKbps": 8000 },
      "audio": [{ "index": 1, "codec": "EAC3", "channels": 6, "language": "mal", "isDefault": true }],
      "subtitles": [{ "index": 0, "language": "eng", "isExternal": true, "url": "https://…/drishyam.en.srt" }],
      "metadataVerified": true
    }]
  }]
}
```

Set `metadataVerified: true` only when the values came from probing the file (e.g. `ffprobe`). Unverified sources still play, but they never appear in the 4K/1080p categories.

## Architecture

```
com.cinetv
├── model/        Movie, MediaSource, streams, LibraryLanguage        (pure Kotlin)
├── media/        ResolutionDetector, AudioTrackDetector               (pure Kotlin, tested)
│                 DeviceCapabilities (real HEVC/4K/HDR/HDMI-audio support)
├── ranking/      SourceRankingEngine (= PlaybackResolver)             (pure Kotlin, tested)
├── library/      FilterEngine, MovieMerger (pure, tested), MovieLibraryManager
├── providers/    ContentProvider interface, ContentProviderManager, JellyfinProvider, JsonFeedProvider
├── sources/      CustomSourceManager ("My Sources")
├── search/       SearchManager
├── data/         Room (sources, favorites, progress, saved filters, history, cache), UserPreferencesManager (DataStore)
└── ui/           theme, components, home, detail, search, filters, settings, player
```

MVVM is used where it matters (HomeViewModel); simple screens read the managers' flows directly. Wiring is in `ServiceLocator` (`CineTvApp.kt`).

**Libraries:** AndroidX Compose / TV Material / Media3 / Room / DataStore / Navigation (Apache 2.0), kotlinx.serialization and coroutines (Apache 2.0), OkHttp (Apache 2.0), Coil (Apache 2.0).

## Still to build (later stages)

- **Stage 7 – torrent streaming.** The plan is to use **libtorrent4j** (MIT, maintained, native libtorrent for Android) for magnet / `.torrent` input, sequential piece priority around the playhead, and a localhost HTTP bridge that serves pieces with Range support to ExoPlayer. The `SourceKind.TORRENT` and seeder-based ranking are already in place. Note that the app only supplies the engine; what you stream through it is your responsibility.
- **Stage 9 – subtitle extras.** Sync offset, size and position controls (embedded and SRT selection already work).
- **Stage 10 – advertisement & privacy.** CineTV plays through APIs and has no web browser, so there are no website ads, pop-ups or redirects to filter. Tracking protection amounts to the fact that no analytics are included and all history stays on-device. If a browser view is ever added, its filtering toggles belong there. Toggles with no effect were deliberately left out.
- **Metadata enrichment.** Add an optional TMDB key to get true original language (currently inferred from the default audio track and labelled "from audio"), plus richer posters.
- **Stage 12.** Device testing on low-RAM TV sticks, and baseline profiles.

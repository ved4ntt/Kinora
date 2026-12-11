# Kinora native architecture

```
native/
  shared/        Kotlin Multiplatform (Android + Windows/JVM)
    commonMain/core     pure Kotlin, no dependencies, unit-tested: JSON, add-on protocol, stream ranking, playback recovery policy,
                        subtitle helpers, account-data merge, sign-in link parsing
    commonMain/data     HTTP transport interface, Supabase client (Auth + kinora_users over plain HTTPS), repository (add-ons, catalogs,
                        search, details, sources, library, history, sync), playback preferences
    commonMain/player   PlayerEngine interface + PlayerController (retry / switch engine / next source / resume)
    commonMain/ui       Compose UI: design tokens, liquid glass, dock, Home, Details, Search, Library, Settings, Auth, Player
    androidMain         Media3 engine, libVLC engine, decoder detection, SharedPreferences
    desktopMain         libmpv engine (JNA), %APPDATA% store, back-button bus
  androidApp/    manifest, MainActivity, launcher icons       (applicationId app.kinora.next, installs beside the old app)
  desktopApp/    window (frameless, own minimal buttons, confirm on quit), jpackage config, bundles libmpv-2.dll
  supabase/xperience/   the private Xperience proxy (already deployed)
  tools/         unit tests, asset pipeline (icons from assets/kinora-source.png, Manrope fonts)
```

## Playback engines (evaluation)

| Platform | Primary | Fallback | Why |
|---|---|---|---|
| Android | **Media3 / ExoPlayer** | **libVLC** (LGPL) | Media3 uses the phone's hardware decoders and the system's HDR and Dolby output: best battery, smoothest 4K. It cannot decode DTS / TrueHD or some odd containers, and its ASS support is basic. libVLC covers exactly those, in software. |
| Android, **mpv** | not adopted | | There is no mpv build for Android whose licence I could verify as LGPL; building one is its own project. `PlayerEngine` is built so an `MpvAndroidEngine` can be added without touching the UI. |
| Windows | **libmpv** | none | GPU rendering (d3d11, `gpu-next`), hardware decoding (`auto-safe`), HDR tone-mapping, libass subtitles, every codec and audio format in software if needed. |
| Web | HTML5 + HLS/DASH | | unchanged for now; capability detection reuses the same ranking rules. |

### How reliability is built in
* **Ranking** (`StreamRanking`): reads quality, codec, 10-bit, HDR / Dolby Vision, audio, size and source type from the text sources provide; hides cam / sample copies; applies a quality floor; checks what this device can play; prefers what the measured connection can sustain; honours add-on priority and language.
* **Engine chain per stream**: the first engine that can fully play it goes first (DTS on Android starts in libVLC, not Media3), the others stay as fallbacks.
* **Recovery** (`PlaybackPolicy` + `PlayerController`): 403 / 416 try browser-like then minimal request headers; timeouts and network errors retry with backoff; decoder / format / audio errors switch engine; dead links and web pages skip to the next source; a stall in the middle resumes from the same position. The first-picture deadline grows while bytes are arriving.
* Links are cleaned for strict players (spaces, brackets, accents); `proxyHeaders` from the add-on are always sent.

## Xperience
Server-side: the signed link is in `app_secrets`; the edge function `xperience` forwards manifest / catalog / meta / stream / subtitles for signed-in users only. The apps and the website treat it as a normal built-in add-on, so **every catalog it lists becomes a Home row** and its streams join the source list. Nothing about the rows is hard-coded. Signed out, the add-on is simply absent.

## Data compatibility
The apps read and write the same `kinora_users` row as the website (same keys, same merge rule), so library, history, reactions, watched episodes and added add-ons follow the account across web, Android and Windows. Keys the native apps do not know are preserved.

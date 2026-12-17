# Changelog

## 0.5.1

First release of the fully native Kotlin apps (Android and Windows). The website and the old Capacitor / Electron apps are no longer part of this repository.

### New
- **Native apps.** Android: Kotlin + Jetpack Compose. Windows: Kotlin + Compose Multiplatform with libmpv. One shared code base for both.
- **Kinora design.** Liquid-glass dock (kept), a new *Spotlight* banner with a thumbnail rail, Continue Watching cards with a progress ring, poster cards with rating chips and hover details, teal actions, accent section titles.
- **Home, Explore, Search, Library, Details, Settings.** Explore has Movies / Series, every catalog the sources offer, genre chips and endless scrolling. Details has Overview (story, facts, cast with photos, trailers), Episodes and Sources tabs.
- **Sources are back.** Your private sources (CNCVerse, HdHub, PenguPlay, AIOMetadata) and Xperience are kept on Kinora's own server and given to the app only when you are signed in, so no link or token is inside any app. They are placed in front of every other source. Public add-ons (Cinemeta, TMDB, Netflix catalogs, OpenSubtitles) are built in; you can still add your own add-on links.
- **Player.** Exact source picking from the Sources tab, speed control, next-episode button and automatic next episode, track and subtitle menu, source list with reasons, landscape on Android, resume from where you stopped.
- **Account sync.** Library, history, reactions, watched episodes and add-ons sync with the same account data as the website.
- **Faster start.** The first rows, banner titles, their artwork and your connection speed load behind the logo (a few seconds longer), so Home opens full. The first rows of Home are also kept from the last run.

### Playback fixes
- Hosts that answer **428** (PenguPlay) were never retried with another request style. Now a plain User-Agent is tried first for them, and the app remembers which hosts need it.
- A browser User-Agent is sent by default; IPv4 is tried first; video hosts with expired or self-signed certificates play (video hosts only; accounts and add-on servers stay strict).
- Links that look like playlists but are plain files (and playlists without a ".m3u8" in the link) are recognised by asking the host what they are.
- Source choosing uses your measured connection speed, so a stream your connection cannot sustain is not chosen first; camera recordings are hidden; the quality floor is respected.
- Failover: retries, other request styles, switching between players (Media3 / libVLC on Android), then the next source, resuming at the same position.

### Fixed
- Black box behind movie title logos in the banner and on details pages.
- The old K logo: the new logo is used for the app icons, the splash and inside the apps.
- Windows: frameless window dragging, Alt+Left and mouse-back handling, confirm on quit.

### Licences
- No code was copied from the Nuvio repositories (GPL-3.0) or from `nuvio-libass` (no licence). libmpv for Windows is an LGPL build, shipped as a separate replaceable DLL. See `native/docs/LICENSES.md`.

### Not done yet
Profile chooser and avatar designer, watch party, Live TV, skip-intro buttons, MDBList ratings on the details page, an update checker, diagnostics screen, Google sign-in on Windows, torrent playback, audio passthrough settings.

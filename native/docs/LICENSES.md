# Licences: what Kinora (proprietary) may use

Kinora is closed source. A copyleft licence (GPL, AGPL) on code we copy or **link** would force Kinora's own source open, so nothing under one is copied or linked.
"Checked" means the licence file of the repository was read; the rest is from the project's published licence.

## The repositories you listed

| Repository | Licence found | Decision |
|---|---|---|
| NuvioMedia/NuvioMobile | GPL-3.0 (checked) | **Not used.** Studied for ideas only; no code copied. |
| NuvioMedia/NuvioDesktop | GPL-3.0 (checked) | **Not used.** Same. |
| NuvioMedia/nuvio-usenet-engine | GPL-3.0 (checked) | **Not used.** |
| NuvioMedia/nuvio-libass | **No licence file** in the repository, and its README says it is derived from Plezy (GPL-3.0, checked) and libass-android | **Blocked.** Without a licence nobody may reuse it, and the Plezy ancestry makes it GPL. Not used. |
| Laskco/mpvNova | MIT (checked) | Not needed. Its code is MIT, but the native mpv/FFmpeg libraries it bundles carry their own licences. We use our own libmpv setup (below). |
| Laskco/mpvNova-libass | ISC (checked) | Permissive and usable, but libass is already inside the libmpv build and libVLC, so nothing extra is needed. |
| Laskco/introdb-tools-and-submissions | **No licence file** | **Not copied.** IntroDB's public API is used the way the website already does. |
| Laskco/MALSync | GPL-3.0 (checked) | **Not used.** |

## Players

| Component | Licence | How it is used |
|---|---|---|
| **libmpv (Windows)** | mpv is GPL-2.0+ by default and **LGPL-2.1+ only when built that way** (checked in mpv's `Copyright` file) | Only an **LGPL build** (`mpv-dev-lgpl-*` from zhongfly/mpv-winbuild) is loaded, as a separate, replaceable `libmpv-2.dll` next to the app, with the LGPL text and the source link shipped beside it. **A GPL build must never be loaded in-process.** The CI step downloads the LGPL archive and fails if it is missing. |
| Media3 / ExoPlayer (Android) | Apache-2.0 | Primary Android engine. |
| libVLC for Android | LGPL-2.1+ | Fallback engine, loaded as separate shared libraries (dynamic linking), not modified. |
| libass | ISC | Inside libmpv and libVLC. The Nuvio build is not used. |

## Libraries in the apps

Kotlin, Compose Multiplatform, kotlinx.coroutines, OkHttp, Coil, Haze: Apache-2.0. JNA: dual LGPL-2.1 / Apache-2.0 (used under Apache-2.0). Manrope font: SIL OFL 1.1 (free to embed).

## Things in the existing repository you should look at

1. **The current Windows (Electron) build ships `mpv.exe` from a GPL build** (shinchiro). Running it as a separate program does not make Kinora GPL, but distributing it means you must ship the GPL text and offer the corresponding source. The native Windows app avoids this by using the LGPL build.
2. **`android-overrides/` contains the Android signing keystore and its passwords in plain text.** Anyone who can read the repository can sign apps as Kinora. Move the key to GitHub Secrets (the new workflow already reads `KINORA_KEYSTORE_B64` and friends) and treat the old key as exposed.
3. **`www/kfix.js` contains add-on links with personal tokens** (for example the CNC, 4KHDHub and Pengu add-ons). Anything shipped in a website or an APK can be read. Xperience is already handled server-side; these can be moved behind the same kind of proxy.
4. `worker.js` / `wrangler.toml` are Cloudflare leftovers although the project is meant to be Cloudflare-free.

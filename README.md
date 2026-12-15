# Kinora

Streaming app for Android and Windows, written in Kotlin.

| Part | Technology |
|---|---|
| Android | Kotlin, Jetpack Compose, Media3 (libVLC fallback) |
| Windows | Kotlin, Compose Multiplatform, libmpv |
| Shared code | Kotlin Multiplatform: add-on protocol, stream ranking, playback recovery, account sync, UI |
| Accounts and data | Supabase |

Everything lives in `native/`. Start with `native/docs/ARCHITECTURE.md`; `native/docs/STATUS.md` says what is verified; `native/docs/LICENSES.md` lists the licence rules (Kinora is closed source).

**Builds:** GitHub Actions `Build Android` and `Build Windows` run on every push that touches `native/` and publish the APK / Windows zip as a release.

The website and the old Capacitor / Electron apps were moved out of this repository (they are in the `Kinora-web` folder next to it).

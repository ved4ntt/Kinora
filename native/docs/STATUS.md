# Status: what is verified and what is not

**Built from a sandbox without access to Android / Compose build tools, so the apps have NOT been compiled or run yet.** Be ready for a few compile errors on the first CI run; they will be small and mechanical.

| Part | State |
|---|---|
| Pure core (`commonMain/core`): JSON, add-on protocol, ranking, recovery policy, subtitles, sync merge, sign-in links, time | **Compiled and tested: 184 checks pass** (`bash native/tools/run_core_tests.sh`) |
| Asset pipeline (icons, .ico, in-app mark, fonts) | **Run and inspected**; icon checked at 48 px to 1024 px |
| CI workflows | YAML validated, **not run** |
| Xperience edge function + secret | **Deployed** to the Supabase project (ACTIVE). **Not called end to end** (the sandbox cannot reach the provider or Supabase). Test it signed in. |
| Website (`www/kxperience.js`) | syntax-checked, not run in a browser |
| Data layer, UI, Android engines, Windows libmpv engine, apps | **Written carefully, never compiled.** Syntax-checked only. |
| libmpv drawing under Compose controls on Windows | relies on `compose.interop.blending`; **needs a real test**. If the controls do not show over the video, tell me and I switch to a transparent overlay window. |

## Not ported yet
Profile chooser and avatar designer, watch party, Live TV, IntroDB skip buttons, MDBList ratings, TMDB cast photos and trailers, update checker, diagnostics, Explore pills / genre pickers, Google sign-in on Windows, landscape lock on Android, torrent / P2P, audio passthrough settings, speed test.

## Try it
1. Unzip into the repository root (it adds `native/` files and two workflows).
2. Push. GitHub > Actions > **Native Android (Kotlin)** and **Native Windows (Kotlin)** > Run workflow. Download the APK / the portable zip from the run.
3. For Google sign-in on Android add `app.kinora.next://auth` under Supabase > Authentication > URL Configuration > Redirect URLs.
4. Sign in (Xperience rows appear only when signed in).

# Open Vehicle Diagnostic — instructions for AI coding sessions

Android diagnostic workspace app (Kotlin, classic Views/XML, no Compose).
Owner is a hobbyist working on a VW CC; explain things plainly, avoid git
jargon, and keep `main` as the single live version.

## Repository layout
- `icar-diagnostic/` — the Android app (Gradle project root).
- `app/src/main/java/com/openicar/diagnostic/obd/` — OBD/ELM327 engine:
  transports (`BluetoothClassicElmTransport`, `BluetoothLeElmTransport`,
  `WifiElmTransport`, `UsbElmTransport`), `ElmHandshake`, `ObdSession`,
  `ObdConnectionManager`, config in `ObdConnectionPreferences`
  (`ObdConnectionConfig` → nested `EcuConnectionSettings` +
  `AdvancedElmSettings`), JSON import/export in `ObdConfigCodec` (v2).
- `app/src/main/java/com/openicar/diagnostic/performance/` — phone-sensor features
  (`GForceMeter`, `ForwardAxisLearner`, `LapTimer`, `MotionSensorSource`). Pure
  Kotlin maths plus one thin `SensorManager` wrapper; no OBD bus traffic.
- `app/src/main/java/com/openicar/diagnostic/ui/` — activities. Settings is a
  hub (`SettingsActivity`) with sub-pages: Adapter, ECU, AdvancedElm, Logs,
  AccountSecurity.
- Tests: `app/src/test/java/com/openicar/diagnostic/` (JUnit4, fake
  transports; no Robolectric).

## Build & test
```
cd icar-diagnostic
./gradlew testDebugUnitTest assembleDebug --console=plain
```
- Build output is redirected to `$TMPDIR/open-vehicle-diagnostic-build/`
  (see root `build.gradle.kts`) — the APK is NOT under `app/build/`.
- CI: `.github/workflows/android.yml` builds and uploads the debug APK as an
  artifact on every push to `main`. If a sandbox cannot reach
  `dl.google.com`, rely on CI for compile verification.

## Workflow rules
- Develop on a feature branch, then fast-forward `main` and push — `main`
  must always hold the current live version because multiple AI assistants
  (Claude, Codex) work on this repo at different times.
- Another assistant may have pushed to `main` while you worked: always
  `git fetch origin main` and rebase before merging.
- Completed app updates should also be saved to the owner's Google Drive
  folder "Current ODB App" and installed on their phone (they handle
  sideloading; CI artifacts are the easiest source).
- Never commit: `.codex-remote-attachments`, `.memory`, `replit-obd-source`,
  `vw-cc-2014-rag`, `qa-output`, bugreport ZIPs, generated APKs, or bundled
  `.so` binaries.
- Bump `versionCode`/`versionName` in `app/build.gradle.kts` on **every** build
  the owner will install and test — feedback is matched to a specific version.
- **Every file the app writes gets the app version in its name.** Route all
  export/log/save filenames through `ExportNaming` (`stamped` / `stampedStem` /
  `appVersion`) — never hand-roll a name. Covered today: app + adapter rolling
  logs, log/config/terminal exports, telemetry folder saves, performance-session
  reports. Any new save
  feature must use `ExportNaming` too. See `READ_FIRST_AGENT.md` for the "why".

## Engine invariants (learned from real-hardware debugging)
- ELM327 replies may be spaceless (`ATS0`) and may carry CAN headers —
  parsers scan for markers (`49 02`, `62 F1 90`) instead of fixed offsets.
  Do not "fix" this to expect space-delimited payloads.
- The transports append `\r` to every command; `\n` in the custom init
  string is only a UI-side separator.
- `ATSP0` auto-search makes the first `0100` take 2–15 s; the connection
  check timeout is user-configurable (`AdvancedElmSettings.ioTimeoutSeconds`,
  default 15 s). Don't shorten it.
- Cheap clones need: post-connect warm-up + buffer drain, ~20 ms pre-write
  delay, whole-handshake retries, and RFCOMM socket fallbacks. These are all
  configurable via `AdvancedElmSettings`; keep defaults matching Car Scanner.
- USB ELM327 cables (CH340) require DTR/RTS asserted after open and usually
  run at 38400 baud; baud 0 means auto-detect sweep.
- New `ObdConnectionConfig` fields must be added to: the data class,
  SharedPreferences load/save, `ObdConfigCodec` encode/decode (with
  `current` fallbacks for backward compatibility), and the validator.
  Constructor parameters on engine classes need default values so existing
  tests compile.

## UI conventions
- shadcn/ui dark theme (github.com/shadcn-ui/ui, zinc scale) ported to native
  tokens, with the owner's red `#DC2626` as primary/accent: near-black
  `#09090B` canvas, `#18181B` cards with hairline `#27272A` borders, red
  primary buttons with white text, muted `#A1A1AA` secondary text, red
  edge-glow on pressed/selected panels; amber warns, green confirms; 8–10dp
  radii, flat (no elevation). Custom-background buttons need
  `backgroundTint @null` in their style or Material tints them colorPrimary. `colors.xml` holds the palette; `values-night` deepens
  surfaces further. The custom dials/graphs (rose loader, gauges, telemetry
  charts) keep their own colors — do not retheme them. Keep
  `assets/hero/hero.html` and `particles.html` colours in sync when retheming.
- Section headers use `Text.Section`; help popups are clickable body-text
  TextViews opening AlertDialogs; new settings get a one-line subtitle plus
  a verbose ⓘ dialog.
- The nightingale-rose loader (`NightingaleProgressView`) doubles as the
  future logo; its colors live in `colors.xml` (`rose_*`) for retheming.
- Do not clear trouble codes without explicit confirmation. Demo data never
  auto-starts.

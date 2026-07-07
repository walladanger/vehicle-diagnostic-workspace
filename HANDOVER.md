# HANDOVER — version numbers & version-stamped save files

**Read this before you ship the owner a build to test.** It exists so the next
assistant never breaks the two rules the owner cares most about: every test
build gets a new version number, and every file the app saves carries that
version in its name. `READ_FIRST_AGENT.md` explains *why* these matter to the
owner; this sheet is the concrete *how*.

---

## 1. Bump the version on EVERY build the owner will install

The owner installs your build on their phone and sends feedback ("on 0.6.3 the
codes now show"). If two different builds share a version number, that feedback
can't be matched to the right code. So the version must move every single time —
even for a one-line fix.

**Where:** `icar-diagnostic/app/build.gradle.kts`, in `defaultConfig`:

```kotlin
versionCode = 13          // whole number — add 1 every build
versionName = "0.6.3"     // human version — bump the last part for small fixes
```

**Every build you ship:**
- `versionCode` → add exactly 1 (it must always increase; Android uses it to
  decide an install is an "update", so updates install over the top without an
  uninstall).
- `versionName` → bump it too (e.g. `0.6.3` → `0.6.4` for a fix,
  `0.6.x` → `0.7.0` for a bigger feature). This is the number the owner sees and
  quotes back to you.

**When you report the build to the owner, always state the version number.**

## 2. Every saved file must carry the version — use `ExportNaming`

Any file the app writes — exported logs, saved configs, terminal dumps,
telemetry downloads, the internal rolling logs — must have the app version in
its filename. That way any file the owner keeps or sends back traces straight to
the build that made it.

**Never hand-roll a filename.** Route it through the one helper:
`icar-diagnostic/app/src/main/java/com/openicar/diagnostic/ExportNaming.kt`

```kotlin
// Full name: "adapter-log-v0.6.3-20260707-142530.txt"
val name = ExportNaming.stamped(context, prefix = "adapter-log", extension = "txt")

// Name stem only, if you add your own ".json" / ".csv":
val stem = ExportNaming.stampedStem(context, prefix = "config")   // config-v0.6.3-20260707-142530

// Just the sanitised version string, if you need it on its own:
val v = ExportNaming.appVersion(context)                          // "0.6.3"
```

The version comes from the installed package's `versionName`, so as long as you
did step 1, the stamp is automatically correct.

**Any NEW save/export/download feature must call `ExportNaming` too** — this is
how the rule stays true for features that don't exist yet. Covered today: app +
adapter rolling logs, log/config/terminal exports, telemetry folder saves.

## 3. Quick checklist before you say a test build is ready

- [ ] `versionCode` +1 and `versionName` bumped in `app/build.gradle.kts`.
- [ ] Any file-saving code you touched or added uses `ExportNaming`.
- [ ] Work merged into `main` and pushed.
- [ ] The cloud build (GitHub Actions) went **green** — waited and checked.
- [ ] Told the owner the **version number** and reminded them to download it in
      Chrome and keep a copy in Google Drive.

*(Build commands, folder layout, and engine quirks live in `CLAUDE.md`. How the
owner likes to be communicated with lives in `READ_FIRST_AGENT.md`.)*

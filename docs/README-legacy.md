# Open Vehicle Diagnostic

An Android OBD-II diagnostic app for the home mechanic. Connect a cheap
ELM327 adapter (Bluetooth, BLE, Wi-Fi, or USB) and read what the car is
actually telling you.

The app lives in [`icar-diagnostic/`](../icar-diagnostic/) (Kotlin, classic
Android Views — no Compose).

## What it does

- **Connect** over Bluetooth Classic, Bluetooth LE, Wi-Fi, or USB, with
  auto-reconnect and adapter tuning for cheap ELM327 clones.
- **Live data** — real-time gauges for the core engine values, with recording
  to JSON/CSV (version- and VIN-stamped) plus playback and analytics.
- **Trouble codes** — scan stored, pending, and permanent codes across modules,
  read the freeze-frame snapshot captured when a code set, and clear codes
  (only ever with explicit confirmation).
- **Vehicle info** — decode and save the VIN, make/model, and calibration IDs
  per car in a local garage.
- **Terminal & tools** — send raw ELM327/OBD commands, watch passive CAN
  traffic, and build custom PIDs.
- **Never-delete logs** — app and adapter logs are kept and exportable, and the
  app saves a log on crash.

## Build & test

```
cd icar-diagnostic
./gradlew testDebugUnitTest assembleDebug --console=plain
```

Every push to `main` is built and tested by GitHub Actions
([`.github/workflows/android.yml`](../.github/workflows/android.yml)), which
publishes the installable debug APK to a rolling "latest build" release.

## For contributors (including AI assistants)

- [`CLAUDE.md`](../CLAUDE.md) — build commands, layout, and engine invariants.
- [`READ_FIRST_AGENT.md`](../READ_FIRST_AGENT.md) — how the owner likes to work.
- [`HANDOVER.md`](../HANDOVER.md) — version-numbering and version-stamped-file rules.
- [`DEEPSCAN_FEATURE_PLAN.md`](../DEEPSCAN_FEATURE_PLAN.md) — feature roadmap.

# Open Vehicle Diagnostic

An Android OBD-II diagnostic app for the home mechanic. Connect a cheap ELM327 adapter (Bluetooth, BLE, Wi-Fi, or USB) and read what the car is actually telling you.

![CI](https://img.shields.io/github/actions/workflow/status/walladanger/vehicle-diagnostic-workspace/android.yml?branch=main&label=CI)
![Release](https://img.shields.io/github/v/release/walladanger/vehicle-diagnostic-workspace)

![Hero](icar-diagnostic/app/src/main/assets/hero/photos/cc-hero-enginebay.jpg)

## Features

- **Connect** over Bluetooth Classic, Bluetooth LE, Wi-Fi, or USB, with auto-reconnect and adapter tuning for cheap ELM327 clones.
- **Live data** — real-time gauges for the core engine values, with recording to JSON/CSV (version- and VIN-stamped) plus playback and analytics.
- **Trouble codes** — scan stored, pending, and permanent codes across modules, read the freeze-frame snapshot captured when a code set, and clear codes (only ever with explicit confirmation).
- **Vehicle info** — decode and save the VIN, make/model, and calibration IDs per car in a local garage.
- **Terminal & tools** — send raw ELM327/OBD commands, watch passive CAN traffic, and build custom PIDs.
- **Never-delete logs** — app and adapter logs are kept and exportable, and the app saves a log on crash.

## Architecture

```mermaid
flowchart TD
    ELM327[ELM327 adapter] --> obd
    obd --> diagnostic
    obd --> telemetry
    diagnostic --> ui
    telemetry --> ui
    obd --> records
    obd --> export
    obd --> report
```

The application is written in Kotlin with classic Android Views (no Compose) located in `icar-diagnostic/`. The core packages include `ui`, `obd`, `data`, `diagnostic`, `model`, `records`, `performance`, `vag`, `report`, `telemetry`, and `export`.

## Quick start

```bash
cd icar-diagnostic
./gradlew testDebugUnitTest assembleDebug --console=plain
```

Every push to `main` is built and tested by GitHub Actions ([`.github/workflows/android.yml`](.github/workflows/android.yml)), which publishes the installable debug APK to a rolling "latest build" release ([v0.6.45](https://github.com/walladanger/vehicle-diagnostic-workspace/releases/latest)).

## Configuration

| Variable | Purpose | Default |
|----------|---------|---------|
| `VAG_DATA_DIR` | Used in the test suite to point at an unpacked V34.30 folder for VAG pack decoding. | (None) |

## Screenshots

<!-- SCREENSHOT PLACEHOLDER: hero image of the live data gauges dashboard -->
_Screenshot coming soon._

## Roadmap

- Searchable catalog of all 51 recovered service families.
- Safe simulated procedure runtime.
- Landscape home shell.
- Legacy-compatible ComboRecord export for diagnostic grid pages.

See also the following developer documents:
- [`CLAUDE.md`](CLAUDE.md)
- [`READ_FIRST_AGENT.md`](READ_FIRST_AGENT.md)
- [`HANDOVER.md`](HANDOVER.md)
- [`DEEPSCAN_FEATURE_PLAN.md`](DEEPSCAN_FEATURE_PLAN.md)
- [Legacy Root README](docs/README-legacy.md)
- [Legacy App README](docs/README-icar-legacy.md)

## License & credits

No license file yet (all rights reserved).

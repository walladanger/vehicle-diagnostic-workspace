# Open Vehicle Diagnostic

An Android OBD-II diagnostic app for the home mechanic.

![CI](https://img.shields.io/github/actions/workflow/status/walladanger/vehicle-diagnostic-workspace/android.yml?branch=main&label=CI)
![Release](https://img.shields.io/github/v/release/walladanger/vehicle-diagnostic-workspace)

![Hero](icar-diagnostic/app/src/main/assets/hero/photos/cc-hero-enginebay.jpg)

## Features

- Connect over Bluetooth Classic, Bluetooth LE, Wi-Fi, or USB.
- Live data with real-time gauges.
- Trouble codes scanning and clearing.
- Vehicle info and VIN decoding.
- Export ComboRecord functionality for diagnostic grid pages.

## Architecture

```mermaid
flowchart TD
    ui --> obd
    ui --> data
    obd --> export
    data --> export
    ui --> vag
```

The application features modules including `ui`, `obd`, `data`, `export`, and `vag`. The `obd` module communicates with the vehicle, while `ui` presents the data visually. `data` and `export` handle persisting and sharing the logs.

## Quick start

```bash
cd icar-diagnostic
./gradlew testDebugUnitTest assembleDebug
```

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

## License & credits

No explicit license provided.

Based on the licensed feature and architecture inventory in the parent workspace.

See old detailed documentation at [docs/README-legacy.md](docs/README-legacy.md) and [docs/README-icar-legacy.md](docs/README-icar-legacy.md).

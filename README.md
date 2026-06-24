# Authorized Android APK analysis pipeline

Project-specific visual documentation is in [APP_MAP.md](APP_MAP.md), with deeper
architecture notes in [ANALYSIS.md](ANALYSIS.md).

This workspace contains a repeatable Windows PowerShell pipeline for recovering:

- Android layouts, drawables, menus, navigation resources, strings, and manifest data
- Java-like decompiled source and smali for tracing UI events into application logic
- Candidate network endpoints, Bluetooth/USB/socket integrations, and API bindings
- Candidate automotive service actions such as maintenance reset, EPB, DPF, ABS,
  actuator, adaptation, and calibration routines
- Native library and multidex inventories

Use it only with applications you own or are authorized and licensed to analyze.
Open source still has license and attribution requirements. Decompiler output is not
equivalent to the original source repository, build files, comments, or signing keys.

## Run

1. Put the APK anywhere convenient.
2. Open PowerShell in this folder.
3. Run:

```powershell
Set-ExecutionPolicy -Scope Process Bypass
.\analyze-apk.ps1 -ApkPath "C:\full\path\to\your-app.apk"
```

To include a directory of external Android `.so` modules:

```powershell
.\analyze-apk.ps1 `
  -ApkPath "C:\full\path\to\your-app.apk" `
  -NativeLibraryRoot "C:\full\path\to\manufacturer-libraries"
```

The first run downloads official Jadx and Apktool release assets into `.tools`.
Later runs reuse them. Each APK gets a timestamped directory under `analysis`.

For a fully offline repeat run after tools have been downloaded:

```powershell
.\analyze-apk.ps1 -ApkPath "C:\full\path\to\your-app.apk" -SkipDownloads
```

## Output

Start with `analysis\<app>-<timestamp>\START-HERE.txt`. The most useful reports are:

- `ui-files.csv`: screen layouts, menus, navigation graphs, and XML resources
- `ui-binding-hits.csv`: likely click handlers and screen-to-code connections
- `network-and-backend-hits.csv`: endpoints and transport/client integrations
- `service-action-hits.csv`: candidate vehicle service and diagnostic routines
- `possible-secrets-review-do-not-reuse.csv`: credentials that must not be copied
- `external-native-libraries`: hashes, ELF architecture, printable strings, and
  service-related string hits from standalone manufacturer modules

The `apktool` directory contains decoded resources and smali. The `jadx` directory
contains Java-like source. Neither should be treated as clean, buildable source.

## Safe reconstruction workflow

1. Confirm the upstream repository and its license before copying implementation.
2. Build a fresh Android project and recreate the UI from licensed resources.
3. Turn the service-action report into a documented command catalog.
4. Implement transports behind interfaces and test against recorded/simulated data.
5. Validate hazardous routines on a bench rig before considering a real vehicle.

The pipeline intentionally performs static analysis only. It does not connect to a
vehicle or transmit diagnostic, parking-brake, actuator, coding, or reset commands.

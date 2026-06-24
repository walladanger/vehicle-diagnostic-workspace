# Legacy diagnostic application architecture

See [APP_MAP.md](APP_MAP.md) for the visual page map, option catalog, navigation
flows, and frontend-to-native control loop.

## Artifacts analyzed

- `MAIN_APP.apk` V10.13, package `com.imsd.pd5x`
- `DIAG_APP.apk` V10.37, package `com.imsd.diagur5x`
- 23 standalone manufacturer libraries from `libMakeSo`
- Jadx 1.5.5 and Apktool 3.0.2 static-analysis output

Primary completed runs:

- `analysis/MAIN_APP-20260619-232725`
- `analysis/DIAG_APP-20260619-233052`

## System shape

`MAIN_APP` is the device shell and product launcher. It owns the home screen,
service-feature catalog, update/download behavior, boot receivers, device setup, and
selection of diagnostic software. It launches or coordinates `DIAG_APP`.

`DIAG_APP` is a generic diagnostic UI runtime. Its Android layer contains reusable
activities, adapters, charts, DTC views, data-stream views, PDF output, input dialogs,
and models such as `SBlkBtn`, `SBlkGrid`, `SBlkText`, `SBlkProgress`, and
`SBlkOpPath`.

The actual manufacturer-specific menus and diagnostic workflows are predominantly
native. Java calls `libDiagJNI.so` through `JniHandler`; the JNI layer loads or
interfaces with the selected manufacturer `.so` module.

```mermaid
flowchart LR
    A["MAIN_APP<br/>launcher and service catalog"] --> B["DIAG_APP<br/>generic Android renderer"]
    B --> C["JniHandler / libDiagJNI.so"]
    C --> D["Manufacturer module<br/>libVag.so, libBmw.so, etc."]
    D --> E["Menu/page blocks, DTCs,<br/>data streams, service routines"]
    E --> B
```

Important JNI calls include `DiagLaunch`, `getMenuPath`, `nativeGetByteArray`,
`lowlevelmain`, `lowleveluiresult`, `inputResult`, `dataStreamAction`,
`readTextById`, and `readUnitBySblk`.

This means the UI is partly static Android XML and partly generated dynamically from
native `SBlk` page descriptions. Recreating only the APK layouts would miss much of
the diagnostic interface.

## Recovered UI surface

- MAIN_APP: 268 layout/menu/navigation/XML files
- DIAG_APP: 214 layout/menu/navigation/XML files
- MAIN_APP has 3,029 candidate UI-binding hits
- DIAG_APP has 2,525 candidate UI-binding hits

The decoded resources include icons, drawables, strings, dimensions, themes, and
layouts needed to study the existing visual system. A fresh app should reproduce the
interaction model with newly licensed graphics rather than trying to rebuild the
decompiled APK directly.

## Service catalog

The MAIN_APP resources expose 51 named service categories, including:

- Oil reset, EPB, DPF/GPF, BMS, TPMS, injector coding, AdBlue, and NOx reset
- ABS bleeding, SAS, transmission control, clutch, throttle/ETC, and EGR
- Immobilizer, odometer, radar/camera, cruise-control, and headlamp functions
- Air suspension, high-voltage battery, water pump, turbocharger, and fuel pump
- ECU reset, vehicle setup, VIN/mileage verification, and miscellaneous routines

High-risk categories have explicit two-stage warnings in MAIN_APP. Those controls
should remain in any replacement application.

## Native evidence

All 23 external libraries are 32-bit ARM ELF binaries. The largest are:

- `libVag.so`: 75,262,412 bytes, 616,196 printable strings
- `libBmw.so`: 19,311,884 bytes, 124,890 printable strings
- `libPorsche.so`: 3,386,052 bytes

VAG strings identify concrete workflow families for EPB brake-pad replacement,
brake bleeding, G85 steering-angle calibration, battery adaptation/replacement,
oil adaptation, and DPF/OPF service regeneration. BMW strings similarly expose EPB,
DPF regeneration, bleeding, calibration, and adaptation families.

These names establish capability and workflow structure. They do not by themselves
fully document the transport packets, security access, timing, model prerequisites,
or recovery behavior required to execute a routine safely.

## Reconstruction boundary

The extraction pipeline is complete and repeatable. Building an independent app now
requires a clean Android project with:

1. A new UI layer based on the recovered screen and state inventory.
2. A typed page/block model replacing the native `SBlk` rendering contract.
3. A transport interface for the supported diagnostic adapter.
4. Manufacturer plugins and a normalized service-action catalog.
5. Simulation and recorded-session tests before any bench or vehicle execution.

No extracted credential, license check, signing key, or private endpoint should be
copied into the replacement application.

# Plan: bringing DeepScan's features into our app (and the "Windows app" question)

This is a plain-English gap analysis and roadmap. It compares **CaRPM DeepScan**
(a paid Windows OBD-II app — see the uploaded PDF) against **our app** (Open
Vehicle Diagnostic, Android). It answers two things:

1. What would it take to add DeepScan's features to our Android app?
2. Should we build a Windows version too?

**Short verdict.** We are much closer to DeepScan than it looks — roughly
two-thirds of what DeepScan does, we already do in some form. The real gaps are
a handful of "shop/professional" features (branded PDF reports, customer
database, licence tiers) and a few desktop-flavoured tools (Python console,
Wireshark export). Most of the remaining value belongs on **Android**, not a new
Windows app. I'd only consider Windows for the 3–4 features that genuinely need
a big screen and a keyboard. Details below.

---

## 1. What we already have (matches DeepScan today)

Before listing gaps, it's worth being clear how much overlaps already, so we
don't rebuild things we own:

| DeepScan feature | Our equivalent | Notes |
|---|---|---|
| Connect over Bluetooth / USB / WiFi | ✅ All four (BT Classic, BLE, USB, WiFi) | We also do BLE, which their doc doesn't mention. |
| Auto-reconnect with 2/4/8s backoff | ✅ `ObdConnectionManager` reconnect | Same idea, same backoff. |
| Connection status (ELM version, protocol) | ✅ Connection panel | |
| Terminal tab (send AT/OBD, TX/RX colour) | ✅ `DiagnosticToolsActivity` terminal | Send commands, export log (version-stamped). |
| Passive CAN monitor (AT MA) | ✅ Monitor panel in Diagnostic Tools | This is the core of their "Super Miner". |
| Custom PID Builder (name/mode/pid/unit/min/max/bytes/formula) | ✅ `CustomPidRepository` + PID panel | Field-for-field the same as DeepScan's. |
| Read DTCs: stored (03), pending (07) | ✅ `EcuScanActivity`, `ObdSession` | Multi-module scan incl. UDS 19 02 for ABS/airbag/etc. |
| Clear DTCs (Mode 04) with confirmation | ✅ EcuScan "Clear codes" | Confirmation-gated, as we require. |
| Live data / gauges | ✅ Gauge dashboard + telemetry charts + playback | |
| VIN decode (year/make/model) | ✅ `VinDecoder` + hero banner | |
| Vehicle profiles per VIN | ✅ `GarageActivity` / `GarageRepository` | Auto-saved on connect. |
| Session recording + browse | ✅ `RecordsActivity` / ComboRecord | Their "Data tab". |
| Export (config/logs) with stamped names | ✅ `ExportNaming` | |
| Special-functions catalog (30+ services) | ⚠️ `ServiceCatalog` has 30+ entries | The **list/UI** exists; whether each actually runs a real routine on the VW needs checking (see gap #9). |

So the honest framing for the owner: we're not starting from zero — we're
filling gaps in a mature app.

---

## 2. The gaps — feature by feature, with effort

Effort: **S** = about a day, **M** = a few days, **L** = a week+, **XL** =
multi-week. "Needs data source" means DeepScan leans on their paid cloud (carpm
API) for content we'd have to source ourselves.

| # | DeepScan feature | Our status | Effort | Belongs on |
|---|---|---|---|---|
| 1 | **Freeze-frame (Mode 02)** — snapshot of data when a code set | ✅ Done (v0.6.6) | S | Android |
| 2 | **Permanent DTCs (Mode 0A)** — codes you can't clear | ✅ Done (v0.6.35) | S | Android |
| 3 | **O₂ monitor (Mode 05) / on-board monitors (Mode 06)** — PASS/FAIL test results | Missing | M | Android |
| 4 | **Mode 09 extras** — Calibration IDs / CVN beyond VIN | ✅ Done (ECU name, calibration ID, CVN) | S | Android |
| 5 | **Health Score gauge (0–100)** — one number summarising health | ✅ Done (`VehicleHealth`, `HealthScoreView` on the Scan screen) | S | Android |
| 6 | **Readiness monitors** ("ready for emissions test?") | ✅ Done (`ObdReadiness`, Emissions button) | M | Android |
| 7 | **Branded PDF scan report** (logo, shop info, DTCs, log) | ✅ Done (`BrandedReportPdf`, Export customer report on the Scan screen) | M | Android (share/print) |
| 8 | **Multi-channel live graph (up to 8) with Graphs/Dials/Merge views** | ✅ Done (`LiveGraphActivity`, all 14 channels) | M | Android |
| 9 | **Special Functions that actually execute** (throttle reset, DPF regen, oil reset, ABS bleed…) | Catalog exists; real routines uncertain | L–XL, **needs data source** | Android |
| 10 | **Manufacturer PIDs (Mode 22)** — VW-specific live values | Missing (we have UDS plumbing) | M–L, **needs data source** | Android |
| 11 | **Enriched DTC descriptions** (causes/symptoms/fixes) | Basic table only | M, **needs data source** | Android |
| 12 | **Excel command sets** (import a batch of commands, run all) | Missing | M | **Windows-leaning** |
| 13 | **Customer CRM** (name/phone/notes, session history per VIN) | Partial (garage profiles) | M | Either |
| 14 | **Customer Export Pack** (ZIP: PDF + CSV + VIN JSON) | ✅ Done (`CustomerExportPack`) | S (after #7) | Android |
| 15 | **Python scripting console** | Missing | L | **Windows only** (hard on Android) |
| 16 | **PCAP / Wireshark export of CAN capture** | Missing (we capture, don't export .pcap) | S–M | **Windows-leaning** |
| 17 | **AT command reference (99 commands, searchable)** | Missing | S | Android |
| 18 | **Licence tiers / activation (ECDSA .lic)** | Missing | L | **Skip** (see below) |
| 19 | **Shop branding settings** (name/address/logo) | ✅ Done (Settings → Report details; logo not yet) | S | Android (feeds #7) |
| 20 | **First-run wizard + user segment (Enthusiast/Pro/Dev)** | Missing | M | Optional |

---

## 3. Recommended Android roadmap (in order)

Grouped so each phase ships something the owner can feel, newest value first.
Every phase = version bump + cloud build + release, per our normal rules.

**Phase 1 — "Read everything the car will tell us" — ✅ COMPLETE (as of v0.6.35)**
- Freeze-frame (Mode 02): decoder, `ObdSession.readFreezeFrame()`, shown after an
  ECU scan whenever codes were found. Shipped v0.6.6.
- Mode 09 extras: ECU name, calibration ID and CVN read on connect and shown in
  the vehicle info block.
- Permanent DTCs (Mode 0A): the decoder and `readPermanentDtcs()` existed but
  were only reachable during a powertrain module scan — the "Fault codes" button
  never showed them. v0.6.35 merges stored + pending + permanent through one
  `mergeDtcsByCode` helper (permanent label wins, since "you can't clear this" is
  the most useful thing to tell the driver) and explains permanent codes in both
  the results list and the clear-codes confirmation.

**Phase 2 — "Make the dashboard tell a story" (S–M) — DONE**
- Readiness monitors are already done (`ObdReadiness` + the Emissions button).
- ✅ Health Score gauge (0–100). `VehicleHealth` scores a scan from the codes plus
  readiness; `HealthScoreView` draws it above the results on the Scan screen, with
  the reasons underneath so the number always explains itself. The scan now reads
  readiness automatically so monitors count toward the score.
- ✅ Live-graph view. `LiveGraphActivity` ("Graphs / Dials" on the dashboard) shows the
  polled channels three ways: Graphs (one strip per channel on its own scale), Dials
  (grid, colour-coded by each channel's warning/critical thresholds) and Merge (all
  channels overlaid on shared 0–1 axes to compare shape and timing). History lives in
  one `LiveTraceBuffer`, so switching mode keeps the trace. Channels are pickable from
  all 14 `LiveMetric`s.

**Phase 3 — "Reports the owner can keep/share" (M) — DONE**
- ✅ Shop branding settings (#19): Settings → Report details. All optional; blank
  prints a generic heading. Stored on the phone only. A logo image is still to do.
- ✅ Branded PDF report (#7): `BrandedReportPdf` lays out a letterhead, the health
  score with its reasons, a per-module code table and readiness. Printed black on
  white regardless of app theme so it does not eat a cartridge.
- ✅ Customer Export Pack (#14): `CustomerExportPack` zips PDF + CSV + JSON. Entry
  names inside the ZIP are version-stamped too, since files travel once unzipped.
- Both reachable from "Export customer report" on the Scan screen, after a scan.

**Phase 4 — "Deeper VW-specific diagnostics" (L, needs a data source)**
- Manufacturer Mode 22 PIDs + enriched DTC text + real Special Functions.
- **This is the hard part and the honest blocker:** DeepScan buys this content
  from their cloud API. We'd need our own source — the `vw-cc-2014-rag` and
  `replit-obd-source` material already in the workspace may cover a lot of it,
  which is exactly why they're in the repo. This phase is where we decide how
  much VW-specific depth is worth building.

**Phase 5 — nice-to-haves**
- AT command reference panel (#17), Excel command sets (#12).

I'd **skip** licence tiers (#18) entirely — that's DeepScan's paywall
machinery. This is your personal app; there's nothing to gate.

---

## 4. The "Windows app" question — my honest take

DeepScan is a Windows app, and a few of its features only make sense with a big
screen, a keyboard, and a file system: the **Python console**, **Excel command
sets**, **Wireshark/PCAP analysis**, and dense multi-tab pro workflows.

But here's the practical reality for how you actually use this — standing at the
VW with a phone and a Bluetooth/WiFi dongle:

- **~90% of the value lives on the phone.** Reading codes, live data, clearing
  faults, special functions, reports you can text to yourself — all better on
  Android, in your hand, at the car.
- **A Windows app is a whole second codebase.** Our app is Kotlin/Android. A
  native Windows app wouldn't share that code. Options if we ever wanted one:
  - *Compose Multiplatform / Kotlin Multiplatform* — could share the OBD engine
    (`obd/` package) between Android and Windows. Realistic but a big lift (XL).
  - *A thin desktop tool* just for the desktop-only features (PCAP analysis,
    scripting) — smaller, but still a separate thing to maintain.

**Recommendation:** keep building on Android. If a desktop need becomes real,
the first sensible step is a **small companion tool** for the genuinely
desktop-only jobs (open a saved capture in Wireshark, run a Python script
against a log) rather than reimplementing the whole app for Windows. If you ever
do want a full Windows version, we'd do it by sharing our existing OBD engine via
Kotlin Multiplatform — but that's a project in its own right, not a feature.

---

## 5. What I'd do next (pick any)

- **Just say "Phase 1"** and I'll add freeze-frame, permanent codes, and
  calibration IDs on top of today's parser fix — quick, safe, visible.
- Or tell me which single feature you want most and I'll scope it tightly.
- Anything touching **Special Functions on a real car** I'll treat carefully:
  those send live commands to ECUs, and we never run risky routines (or clear
  codes) without you confirming.

*Nothing in this plan is built yet — it's the map. Say the word on where to
start.*

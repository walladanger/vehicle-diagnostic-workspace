# VAG data pack (V34.30) — decode notes

Working notes for turning the bundled `icar-diagnostic/app/src/main/assets/vag/VAG.zip`
(the Launch/xTool-style V34.30 pack) into usable diagnostic data. Personal/authorized
use only — this is a third-party commercial database; do not publish or redistribute the
decoded content.

## Solved

- **Text encoding = XOR 0x06.** All human-readable text in the language databases
  (`VAG_EN.vdb` and the `VAG_Xn.vdb` translations) is a single-byte XOR with 0x06.
  Decoding yields the full English corpus: DTC descriptions
  ("Turbocharger/Supercharger 'B' - Underboost Condition"), measured-value labels
  ("Terminal 15 Off", "Short Circuit"), engine/ECU variant text. ~1.2M strings.
  Implemented in `vag/VagPackDecoder.kt`.
- **`EcuVariantsLib.bin`** is mostly plaintext: fixed-width, `~`(0x7E)-padded variant
  names like `EV_Brake1ESP90iBOSCH_003`, `BV_ImmobUDS`. Recoverable by string extraction.
- **String-table framing (`VAG_EN.vdb`)**: records are delimited by `0x00`; each record
  is a small binary header (`00 07 <sub> 00`) followed by XOR-0x06 text.

## Not yet solved — the code → text linkage

- **`DtcLib.bin`** (47 MB) is NOT text. It is a table of fixed-width **12-byte binary
  records**. Read as three little-endian uint32 columns, and after XOR 0x06 each column's
  low byte is a **sequential counter** — i.e. these are internal IDs/indices, not the DTC
  number itself.
- So mapping a scanned code (e.g. P0299) to its description is a **relational lookup**
  across several tables — likely `DtcLib.bin` -> `OdxLib.bin` / `GfsHsqlText.bin`
  (note: "Hsql" ⇒ HSQLDB) -> the `VAG_EN` string table. This schema still needs to be
  reverse-engineered. This is the next chunk of work and is non-trivial.

## Useful next steps

1. Decode `EcuVariantsLib.bin` into an ECU/variant list (easy) -> richer ECU names.
2. Reverse the `DtcLib.bin` 12-byte record fields and how they index the string table, to
   produce `{DTC code -> description}`; verify against P0299 -> "…Underboost…".
3. Same idea for measured values (`LdsLib.bin`/`BasLib.bin`) -> Mode 22 PID labels/scaling.
4. Extract the useful tables into a compact SQLite and ship that instead of the 225 MB pack.

## Reproduce (host, read-only)

```python
import subprocess
buf = subprocess.run(["unzip","-p","VAG.zip","VAG/V34.30/VAG_EN.vdb"],
                     capture_output=True).stdout
text = bytes(b ^ 0x06 for b in buf)   # -> readable English strings
```

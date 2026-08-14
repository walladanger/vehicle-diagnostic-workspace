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
- **String-table framing (`VAG_EN.vdb`)**: records are delimited by `0x00`; each record
  is a small binary header (`00 07 <sub> 00`) followed by XOR-0x06 text.
- **`EcuVariantsLib.bin` is fully solved, exact fixed-width records — no XOR.** Confirmed
  against the real V34.30 pack (3,304,342 bytes): a 4-byte file header, then exactly 31,173
  fixed **106-byte slots**. Each slot is a 6-byte header (2 bytes of hash/bucket address —
  slots are NOT in insertion or alphabetical order — then a constant 4-byte tag
  `25 61 93 C5`) followed by the name, `~` (0x7E) padded out to 100 bytes. Every slot in the
  real pack is populated (no empty ones), giving names like `EV_Brake1ESP90iBOSCH_003`,
  `BV_ImmobUDS`, `GV_ECM16TDI011AU21X_190` (three prefixes seen: `EV_`/`BV_`/`GV_`).
  Implemented as `VagPackDecoder.extractEcuVariantNames()`. Generic `extractStrings()` must
  NOT be used on this file — `~` is itself printable ASCII, so it would merge every name
  with its trailing padding into one string instead of splitting on it.

## Not yet solved — the code → text linkage

- **`DtcLib.bin`** (47,155,494 bytes) is confirmed to be a **6-byte file header + exactly
  3,929,624 fixed 12-byte binary records** (`(47155494 - 6) / 12` divides exactly). Read as
  three little-endian uint32 columns.
- **New finding: `DtcLib.bin` shares `EcuVariantsLib.bin`'s hash-bucket storage engine.**
  Byte offset 6 of every 12-byte `DtcLib.bin` record cycles through the exact same
  descend-by-2/ascend-by-1 pattern (`108, 109, 106, 107, 104, 105, ...`) as the leading
  header byte of every `EcuVariantsLib.bin` slot, with the same ~16-record page grouping
  early in the file (breaking down into smaller irregular groups later — consistent with
  real hash-bucket collisions rather than a flat positional index). This means these
  `Lib.bin` files are pages of one shared hashed-record store, not independent flat arrays,
  and at least part of each 12-byte `DtcLib.bin` record (very likely bytes 6-7, by analogy
  with `EcuVariantsLib.bin`'s 2-byte bucket address) is storage housekeeping, not a
  semantic foreign key. Byte 0 and byte 5/9 positions were checked and are constant tag
  bytes (0x75, 0x67...), also housekeeping, not content.
- **Ruled out:** the "low byte is a sequential counter, therefore these are indices" framing
  from the previous note is only half right — it's a hash-bucket slot number, not a
  monotonic row ID, so it can't be used directly as an array index into another file.
- **Ruled out:** none of the three `DtcLib.bin` uint32 columns are a direct byte offset into
  `VAG_EN.vdb` — their values run into the hundreds of millions/billions, while
  `VAG_EN.vdb` is only 52,348,235 bytes.
- **Ruled out:** `DtcLib.bin`/`OdxLib.bin`/`GfsHsqlText.bin` are not XOR-0x06 text like
  `VAG_EN.vdb`. All three have an anomalously high *raw* printable-ASCII byte ratio
  (~0.77-0.82) even before any XOR — the opposite of what plain binary integers would show —
  so whatever encodes their numeric fields keeps byte values printable-biased. This is
  likely what's producing `EcuVariantsLib.bin`'s bucket bytes and constant tag bytes too.
- So mapping a scanned code (e.g. P0299) to its description is still a **relational
  lookup**, likely `DtcLib.bin` -> `OdxLib.bin` / `GfsHsqlText.bin` (note: "Hsql" ⇒ HSQLDB,
  reinforcing the "one shared DB engine" read above) -> the `VAG_EN` string table — but now
  with housekeeping bytes identified well enough to exclude from the search, narrowing where
  a real content/key field could be hiding (candidates: `DtcLib.bin` record bytes 2-4 and
  8-11, which don't show the bucket-cycling pattern).

## Useful next steps

1. ~~Decode `EcuVariantsLib.bin` into an ECU/variant list~~ — done, see Solved above.
2. Narrow `DtcLib.bin`'s remaining non-housekeeping bytes (2-4, 8-11) and search them for a
   plausible key: try VAG's internal 5-digit fault numbers (distinct from the OBD P-code —
   e.g. VCDS/OBDeleven show both "P0299" and a VAG-specific number for the same fault) if a
   real scan tool's output is available to anchor the search, since that internal number is
   more likely what these tables key on than the OBD-standard code text.
3. Consider parsing `GfsHsqlText.bin`/`OdxLib.bin` with the same hash-bucket-page model as
   `EcuVariantsLib.bin`/`DtcLib.bin` (constant tag + 2-byte bucket address + content) instead
   of treating each file as its own puzzle — the shared engine is confirmed, so a decoder for
   one page format may transfer.
4. Same idea for measured values (`LdsLib.bin`/`BasLib.bin`) -> Mode 22 PID labels/scaling.
5. Extract the useful tables into a compact SQLite and ship that instead of the 225 MB pack.

## Reproduce (host, read-only)

```python
import subprocess
buf = subprocess.run(["unzip","-p","VAG.zip","VAG/V34.30/VAG_EN.vdb"],
                     capture_output=True).stdout
text = bytes(b ^ 0x06 for b in buf)   # -> readable English strings
```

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
  is a small binary header (`00 07 <sub> 00`) followed by XOR-0x06 text. Confirmed against
  the real pack: the "Underboost Condition" record's raw header bytes are
  `00 07 33 00`, i.e. `sub = 0x33`. `sub` is too small a field (1 byte) to be a unique
  index across ~1.2M strings, so it's some other per-record attribute (language sub-table?
  text kind?), not the foreign key we'd want for a `DtcLib.bin` cross-reference. Not pursued
  further this session — see "DtcLib.bin" below.
- **`EcuVariantsLib.bin` — fully decoded and shipped.** Fixed-width table of ECU/software
  variant names (`EV_Brake1ESP90iBOSCH_003`, `BV_ImmobUDS`, `GV_...`). Verified layout
  against the real bundled file: 4-byte file header, then exactly 31,173 fixed 106-byte
  records (`(3,304,342 - 4) / 106 = 31,173` exactly, no remainder). Each record is a 6-byte
  binary prefix (varies per record, looks like an id/checksum, not needed) + the variant
  name + `~` (0x7E) padding to fill the record. Decoded all 31,173 records with **zero**
  blank/garbled names - prefixes break down as `EV_` (24,725 - "Engine Variant"?), `BV_`
  (5,470 - "Body Variant"?), `GV_` (673 - "Gateway Variant"?), plus a handful of others.
  Implemented in `vag/EcuVariantsDecoder.kt`, wired into `VagDataPackActivity` (shows
  variant count + a decoded sample) for both the bundled pack and a user-picked folder.

## Not yet solved — the code → text linkage (DtcLib.bin)

- **`DtcLib.bin`** (47 MB) is NOT text and is NOT the simple "12-byte record, 3×uint32
  column, low byte = sequential counter" structure an earlier pass through this file
  guessed. Re-examined this session with the real bundled file:
  - Assuming a 6-byte header + 12-byte records (chosen because `47,155,494 mod 12 = 6`,
    consistent with several other candidate record sizes all landing on the same
    remainder), the byte that actually *varies* between consecutive records sits at
    **index 2 of each 4-byte little-endian word** (i.e. bits 16-23), not index 0 (the low
    byte) as previously assumed. Tracked that varying byte (after XOR 0x06) across dozens
    of records and its progression is irregular, not a clean +1 counter - the "sequential
    counter" hypothesis does not hold up. Either the 6-byte header offset is wrong, the
    record size isn't really 12 bytes, or there's additional structure (variable-length
    entries, multiple sub-tables concatenated, etc.) not yet identified.
  - Tried anchoring via a known value instead of guessing structure: searched `DtcLib.bin`
    for the raw 2-byte OBD code for P0299 (`0x02 0x99`, and byte-swapped `0x99 0x02`, both
    raw and XOR-0x06'd). The byte-swapped raw pattern `99 02` does appear, but only about
    as often as pure chance would predict for any arbitrary 2-byte sequence in a 47 MB file
    (~700 expected hits), so this did not confirm anything on its own - would need to be
    combined with surrounding context (e.g. what's immediately adjacent to a hit) to be
    useful, which wasn't reached this session.
  - **Conclusion: still unsolved.** Do not guess a mapping from these dead ends into
    shipping code - a wrong `{code -> description}` table in a vehicle diagnostic tool is
    worse than not having one. Whoever picks this up next should treat the above as "ruled
    out" starting points, not a foundation to build directly on.

## Useful next steps

1. ~~Decode `EcuVariantsLib.bin` into an ECU/variant list~~ - **done**, see Solved above.
2. Reverse the `DtcLib.bin` record fields and how they index the string table, to
   produce `{DTC code -> description}`; verify against P0299 -> "…Underboost…". Consider:
   dumping `DtcLib.bin` alongside `OdxLib.bin` and `GfsHsqlText.bin` (note: "Hsql" ⇒
   HSQLDB - `GfsHsqlText.bin` may itself be a serialized HSQLDB table/log, worth checking
   for HSQLDB's own file magic/header before assuming it's pack-specific framing) in a hex
   editor side by side, or look for public documentation/forum posts on the Launch/xTool
   V34.xx "GDS" pack format rather than reverse-engineering blind.
3. Same idea for measured values (`LdsLib.bin`/`BasLib.bin`) -> Mode 22 PID labels/scaling.
4. Extract the useful tables into a compact SQLite and ship that instead of the 225 MB pack.

## Reproduce (host, read-only)

```python
import subprocess
buf = subprocess.run(["unzip","-p","VAG.zip","VAG/V34.30/VAG_EN.vdb"],
                     capture_output=True).stdout
text = bytes(b ^ 0x06 for b in buf)   # -> readable English strings
```

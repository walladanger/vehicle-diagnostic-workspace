# VAG data pack (V34.30) — decode notes

Working notes for turning the bundled `icar-diagnostic/app/src/main/assets/vag/VAG.zip`
(the Launch/xTool-style V34.30 pack) into usable diagnostic data. Personal/authorized
use only — this is a third-party commercial database; do not publish or redistribute the
decoded content.

## Reference test case — a real fault from the owner's CC

From an OBDeleven scan of the owner's Passat CC (14 Aug 2026), a genuine, currently-active
fault, in all three forms a VAG tool shows it:

| Form | Value |
|---|---|
| OBD-II P-code | `P0299` |
| VAG/UDS 5-char code + failure-type byte | `B1788` + `F0` (OBDeleven's "control module" field showed `B1788F0`) |
| Description (OBDeleven's own text) | "Turbo/Super Charger Underboost" |

Any future decode attempt should be checked against this — it's a real, verified triple,
not a guess. `B1788`'s raw 16-bit ISO 15031-6 encoding is `0x9788` (B=`10`, subtype
`1`=`01` -> top nibble `1001`=`0x9`, then hex digits `788`). `P0299`'s raw 16-bit encoding
is `0x0299` (P-codes encode directly as their 3 hex digits).

The description text "Turbo/Super Charger Underboost" (verbatim) exists in `VAG_EN.vdb`
at two byte offsets: **35660213** and **38365212**, both immediately after the usual
`00 07 <sub> 00` record header (both happened to have `sub = 0x19`, but see the ruled-out
note below — that looks like coincidence, not a meaningful ID).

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
- **Tested against the real P0299/B1788 fault above and ruled out (this session):**
  - Plain ASCII digit strings (`"0299"`, `"1788"`, `"B1788"`, `"P0299"`), raw and XOR-0x06,
    do not appear meaningfully in `DtcLib.bin`, `OdxLib.bin`, or `GfsHsqlText.bin`. The
    handful of raw ASCII `"1788"`/`"0299"` hits in `OdxLib.bin` are false positives — parts
    of unrelated ascending integer sequences (`...50298, 50299, 50300...`), not DTC keys.
  - The standard ISO 15031-6 16-bit binary encodings (`0x0299` for P0299, `0x9788` for
    B1788), tried in both byte orders and both raw/XOR-0x06, mostly don't appear meaningfully
    either. The one seemingly promising hit — `0x9788` appearing 16 times in raw `DtcLib.bin`
    — turned out to be a false positive too: all 16 hits sit inside byte-for-byte identical
    14-byte blocks (`65 51 81 34 65 41 97 88 65 61 54 34 65 51`), i.e. one constant/default
    record template repeated verbatim in many places, not a real reference to this DTC.
  - `sub = 0x19` matching between `VAG_EN.vdb`'s two "Turbo/Super Charger Underboost"
    occurrences (see reference test case above) is very likely coincidence, not a meaningful
    shared ID — `sub` is one byte (256 possible values) shared across ~1.2M strings, so it
    can't be a unique identifier, and a systematic check across ~200k strings found `sub`
    does NOT correlate with string length or anything else obvious either.
  - **What this rules out:** the code → text link is not a plain numeric/ASCII key sitting
    directly in these three files at the byte level. It's either encoded some other way
    (e.g. through the same printable-byte-biased scheme guessed at above, not yet decoded),
    or the real key field lives somewhere not yet searched (`GfsRule.bin`, `Rule.bin`,
    `Condition.bin`, `ConstIDLib.bin` are all unexplored).
  - **New lead, not yet followed up:** `GfsHsqlText.bin` (and to a lesser extent `OdxLib.bin`)
    shows its own repeating framing token around field boundaries — sequences shaped like
    `65 6X ?? ?? 65 61` recur before/after content, distinct from `DtcLib.bin`'s flat 12-byte
    records. This looks like `GfsHsqlText.bin` has its own discoverable record structure
    that hasn't been mapped out yet.

## `GfsHsqlText.bin` record structure — mapped this session

Confirmed: the file is (almost entirely) a flat run of fixed **4-byte units**, each
`[2-byte little-endian value][2-byte type tag]`. Verified two ways: (1) every 4-byte-aligned
unit was classified across the whole 8,837,820-byte file, and (2) the printable-ASCII runs
were checked against literal English words and rejected — see ruled-out below.

Three tag values dominate completely (99% combined):

| Tag bytes | Reads as | Share of all units | Behavior |
|---|---|---|---|
| `65 61` | "ea" | 51.9% (1,147,260) | Content field — value range spread broadly, no obvious clustering |
| `65 64` | "ed" | 33.3% (736,476) | Content field — essentially **exactly one per record** (736,476 ≈ total record count) |
| `64 61` | "da" | 12.8% (283,537) | Values cluster tightly in narrow numeric bands that jump between clusters — the same "hash-bucket address" fingerprint already confirmed in `EcuVariantsLib.bin` and `DtcLib.bin`. Almost certainly storage housekeeping, not content, consistent with those two files. |

Records are 3 of these 4-byte units = **12 bytes**, matching `DtcLib.bin`'s record size. The
usual shape is two "ea"-tagged fields plus one "ed"-tagged field (confirmed as a clean `AAD`
repeat over long stretches, e.g. bytes 76-1648); the "da" tag substitutes for one of the two
"ea" slots in some records (never for the "ed" slot).

**Ruled out (this session):**
- **Not literal embedded English text**, despite the filename and the tags spelling "ea"/"ed"
  in ASCII. Extracting raw printable-ASCII runs (same method that correctly recovered real
  words from `EcuVariantsLib.bin`) produces garbage like `edo,eaQnea`, `edo,ea/nea}` — an
  artifact of the binary tag bytes rendering as printable, not real prose. `VAG_EN.vdb` is
  still the only file with genuine sentence-shaped text.
- **Not one flat, globally-aligned array.** The "ed" tag's byte offset mod 12 is NOT constant
  across the file — it lands at all three possible remainders (0, 4, 8), each with hundreds
  of thousands of hits (280,718 / 275,951 / 179,806). So like `DtcLib.bin` and
  `EcuVariantsLib.bin`, this is page/bucket-based storage where different regions start their
  12-byte records at different phases — not a single header-then-array layout, even though
  the arithmetic (`8,837,820 / 12` exactly) would tempt you to assume one.
- **Tested the P0299/B1788 reference values** (299, `0x0299`, 1788, `0x1788`, `0x9788`,
  `0x88F0`, `0xF0`) as the *value* half of "ea"/"ed"/"da" units. No standout: each candidate
  got single-digit-to-teens hit counts, indistinguishable from what a random 16-bit value
  would get by chance across ~1.9M tagged units. No field is uniquely or heavily associated
  with this DTC.

**What this narrows down:** the "ed" field is the most promising lead for next time — it's
the one field guaranteed present in every record (unlike the optional/substitutable "ea"
slots), so it's the best candidate for "the" content field per record, if each record
represents one fact. Not yet tested: whether "ed" values as a whole fall within the size of
a table we already know (`EcuVariantsLib.bin`'s 31,173 slots, `DtcLib.bin`'s 3,929,624
records, `VAG_EN.vdb`'s ~1.23M strings) — that would suggest what it indexes into.

## Useful next steps

1. ~~Decode `EcuVariantsLib.bin` into an ECU/variant list~~ — done, see Solved above.
2. ~~Get a real scan tool's code + description to anchor the search~~ — done, see the
   reference test case above (P0299 / B1788-F0 / "Turbo/Super Charger Underboost"). Use it
   to check any future theory: if a proposed decoding doesn't reproduce this exact triple,
   the theory is wrong.
3. ~~Map `GfsHsqlText.bin`'s own apparent record framing~~ — done, see above: 4-byte
   `[value][tag]` units, 3 per 12-byte record, tags `ea`/`ed`/`da`. The P0299/B1788 values
   don't show up distinctively in it though, so the linkage is still open.
4. Pull every "ed"-tagged value out of `GfsHsqlText.bin` (~736K of them) and check their
   range/distribution against the known table sizes above — narrows what they could index.
5. Search `GfsRule.bin`, `Rule.bin`, `Condition.bin`, and `ConstIDLib.bin` for the P0299/
   B1788 reference values — not yet tried.
6. If another version of this pack (any V-number, VW/Audi/Skoda/Seat all share the format)
   becomes available, diff it structurally against V34.30 — bytes that move together when
   one DTC entry changes between versions are the strongest signal of a real linkage, and
   this static single-pack byte-hunting approach is running out of cheap wins.
7. Same idea for measured values (`LdsLib.bin`/`BasLib.bin`) -> Mode 22 PID labels/scaling.
8. Extract the useful tables into a compact SQLite and ship that instead of the 225 MB pack.

## Reproduce (host, read-only)

```python
import subprocess
buf = subprocess.run(["unzip","-p","VAG.zip","VAG/V34.30/VAG_EN.vdb"],
                     capture_output=True).stdout
text = bytes(b ^ 0x06 for b in buf)   # -> readable English strings
```

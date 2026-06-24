# VAG Native Architecture

## Confirmed Runtime Boundary

The local `libVag.so` is a 32-bit ARM EABI shared object. It exports both the
Java JNI surface and the manufacturer diagnostic implementation.

Confirmed JNI entry points include:

- `DiagLaunch`
- `getMenuPath`
- `nativeGetByteArray`
- `readTextById`
- `readUnitBySblk`
- `dataStreamAction`
- `inputResult`
- `lowlevelmain`
- `lowleveluiresult`

The Android UI passes a UTF-8, `@`-delimited launch record:

```text
deviceSerial@makeValue@language@dataPath@function@version@dataEnabled@unitSystem@mode
```

History mode appends a tenth history-path field.

## Data And UI Engine

The module exports readers for the VAG database set, including:

- `VAG_xml_ServiceLib_ReadItem`
- `VAG_xml_ReadServiceCfg`
- `xml_ReadVehInfoItem`
- `vdb_read_id_data`
- `VAG_xml_GetSysScanInfo`
- `VAG_xml_ReadRuleInfo`

It also creates the native page/block structures consumed by the Android UI:

- `sblk_create_byid`
- `sblk_text_read`
- `ui_InitDtc`
- `ui_ShowDtc`
- `ui_InitMultiMenu`
- `ui_ShowMultiMenu`
- `lowlevel_create_main`

This confirms the `.bin` and `.vdb` files are indexed native data tables, while
`libVag.so` supplies their decoder and the page-state machine.

## Protocol Engine

Confirmed VAG link and session implementations include:

- UDS and extended UDS
- KWP2000
- TP 1.6
- TP 2.0
- DoIP support in the common communication layer

Representative exports:

- `VAG_Setlink_UDS`
- `VAG_Setlink_EXUDS`
- `VAG_Setlink_KWP2000`
- `VAG_Setlink_TP16`
- `VAG_Setlink_TP20`
- `VAG_diagSession_ChangeUds`
- `VAG_comm_SendRecvByCmdIDWithDataRecord`
- `comm_SendRecv`

## Adapter Boundary

The native strings include `/dev/ttyACM0` and `ttyS1`. Read-only inspection of
the PDX5 shows UART devices and no currently attached USB-host adapter. The most
likely arrangement is:

1. `/dev/ttyACM0` when the external diagnostic interface enumerates over USB.
2. A hardware UART endpoint on product variants using an internal interface.

No bytes were transmitted while establishing these facts.

## Safe Implementation Direction

The replacement app now contains:

- A parser for the confirmed native launch contract.
- Protocol and transport interfaces independent of Android UI.
- A read-only service policy.

The initial policy permits only diagnostic session control, DTC reads,
identifier/data reads, and tester-present. It blocks ECU reset, DTC clearing,
security access, writes, I/O control, routines, download, and transfer services.

The next implementation milestone is a bench adapter transport with recorded
request/response fixtures. It must be tested without a vehicle before enabling
any live identification request.

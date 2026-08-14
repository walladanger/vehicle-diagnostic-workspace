# VW CC signalset derivation report
Derived from `OBDb/Volkswagen-CC` test fixtures (`tests/test_cases/2012` and `tests/test_cases/2013`).
- **125 of 251** named signals got a formula that was verified against every one of its logged test cases (not just the points used to solve it).
  - **48 high confidence** (4+ independent logged readings all agree with the formula).
  - **49 medium confidence** (3 readings agree).
  - **28 low confidence** (only 2 readings — the formula is exactly solved but unverified against a 3rd independent point; in the app pack these are labelled '(2-pt, unverified)'). Confirm on the car before trusting these.
- **111** signals had only one usable logged reading — not enough to solve for a formula (need at least 2 distinct raw/decoded pairs). Left out entirely rather than guessed.
- **6** signals are bitfield/enum values (readiness flags, DTC counts, etc.) with non-numeric expected values — out of scope for a linear formula.
- **9** signals had 2+ points but no consistent raw value across them (a genuine data gap, not a formula problem).

## How the byte window was picked
With only 2-3 logged readings, several different byte offsets/lengths can mathematically satisfy the same handful of points (see `candidate_windows` in the raw data). The script breaks ties by preferring, in order: the window starting at byte 0, the window that spans the whole observed response payload, and the simplest (smallest denominator) formula — this matches how these DIDs are conventionally laid out and correctly recovered the standard SAE formula for every known PID it was checked against (e.g. RPM = (A*256+B)/4). It is a heuristic, not a proof, for the non-standard VOLKSWAGEN_* signals.

## Names and units
Standard SAE J1979 PIDs (RPM, ECT, MAF, VSS, etc.) use their real J1979 names/units. VOLKSWAGEN_* custom signals have names/units *inferred* from their identifier text — the test fixtures carry no unit metadata at all. Spot-check before relying on them.

## App pack (`pid_packs/volkswagen_cc.json`)
70 PIDs, all on ECU 7E0, all mode+pid unique (the app's `CustomPidDefinition` has no byte-offset or session field, so it can only represent one signal per command and can't require a diagnostic session before reading).

**7 signals were dropped because their command already has a different signal representing it in this pack** (the command's response payload carries more than one signal, and the app format can't distinguish them by byte offset) — the higher-confidence one was kept:
- `7E0.221139` — VOLKSWAGEN_PQ35_AVG_CYCLE_CON
- `7E0.221148` — VOLKSWAGEN_MISFIRES_1000REV_C3
- `7E0.221149` — VOLKSWAGEN_MISFIRES_1000REV_C4
- `7E0.22114F` — VOLKSWAGEN_PQ35_SOOT_MASS_CALC
- `7E0.2211BD` — VOLKSWAGEN_PQ35_OIL_LVL_CRIT
- `7E0.2211BE` — VOLKSWAGEN_PQ35_OIL_T_2
- `7E0.2211CC` — VOLKSWAGEN_BOOST_REGULATOR_FEEDBACK

**13 signals were dropped because their command requires a diagnostic session (`din`)** that the app's normal connection flow never enters — importing them would silently fail or misread on cars that enforce it:
- `7E0.22100C` — VOLKSWAGEN_PQ35_FUEL_LVL_2
- `7E0.221044` — VOLKSWAGEN_DPF_SFC_T
- `7E0.22105C` — VOLKSWAGEN_PQ35_GEN_LOAD
- `7E0.22105E` — VOLKSWAGEN_PQ35_BAT_V_2
- `7E0.22113D` — VOLKSWAGEN_PQ35_O2_SEN_1_LAMBDA
- `7E0.22114E` — VOLKSWAGEN_PQ35_SOOT_MASS_MEAS
- `7E0.2214F5` — VOLKSWAGEN_PQ35_DIFF_P
- `7E0.2215B8` — VOLKSWAGEN_MQB_DPF_DIFF_P_DYNAMIC_OFFSET
- `7E0.221628` — VOLKSWAGEN_PQ35_INTERCOOLER_AIR_OUTPUT_T
- `7E0.22162F` — VOLKSWAGEN_MQB_DPF_AIR_P_SENSOR_RAW_VALUE
- `7E0.22163C` — VOLKSWAGEN_PQ35_POST_INJ_1_QTY_SPEC
- `7E0.2216A9` — VOLKSWAGEN_PQ35_ODO_2
- `7E0.22178C` — VOLKSWAGEN_PQ35_OIL_ASH_RESIDUE

## Upstream OBDb submission (`vw-cc-signalset/default.json`)
Only the **75 high+medium confidence** signals (3+ agreeing logged readings) across **75 commands** went into the file submitted upstream to `OBDb/Volkswagen-CC`. The **28 low-confidence (2-point)** signals below were deliberately held back -- they're mathematically exact fits but unverified against a 3rd independent reading, and this signalset feeds other people's tools (Car Scanner etc.) if merged. Confirm these on the car and they become good follow-up PRs:
- `714.77E.22224B` — VOLKSWAGEN_DASH_OIL_THERMAL_WEAR
- `746.7B0.22260C` — VOLKSWAGEN_CLIMATE_FR_L_DEFL_T
- `746.7B0.22260C` — VOLKSWAGEN_FRONT_LEFT_DEFLECTOR_T
- `746.7B0.22260D` — VOLKSWAGEN_CLIMATE_FR_R_DEFL_T
- `746.7B0.22260D` — VOLKSWAGEN_FRONT_RIGHT_DEFLECTOR_T
- `746.7B0.22261E` — VOLKSWAGEN_RECIRC_FLAP_ACT_STEPS
- `7E0.7E8.010C` — RPM
- `7E0.7E8.0123` — FRP
- `7E0.7E8.0131` — CLR_DIST
- `7E0.7E8.013C` — CATEMP11
- `7E0.7E8.013E` — CATEMP12
- `7E0.7E8.22104B` — VOLKSWAGEN_PQ35_AC_COMP_TRQ
- `7E0.7E8.22105E` — VOLKSWAGEN_PQ35_BAT_V_2
- `7E0.7E8.2210C2` — VOLKSWAGEN_PQ35_EGR_DUTY
- `7E0.7E8.221153` — VOLKSWAGEN_EM_TORQ_1
- `7E0.7E8.2211A6` — VOLKSWAGEN_PQ35_LIM_ACCEL_PED
- `7E0.7E8.221341` — VOLKSWAGEN_PQ35_CAMS_END
- `7E0.7E8.221354` — VOLKSWAGEN_PQ35_SOOT_IDX
- `7E0.7E8.2214F5` — VOLKSWAGEN_PQ35_DIFF_P
- `7E0.7E8.221626` — VOLKSWAGEN_PQ35_RADIATOR_OUTPUT_COOLANT_T_ACTUAL
- `7E0.7E8.22162D` — VOLKSWAGEN_PQ35_FUEL_T
- `7E0.7E8.22162F` — VOLKSWAGEN_MQB_DPF_AIR_P_SENSOR_RAW_VALUE
- `7E0.7E8.22163C` — VOLKSWAGEN_PQ35_POST_INJ_1_QTY_SPEC
- `7E0.7E8.2216A9` — VOLKSWAGEN_PQ35_ODO_2
- `7E0.7E8.22178C` — VOLKSWAGEN_PQ35_OIL_ASH_RESIDUE
- `7E0.7E8.22F40D` — VOLKSWAGEN_VSS_V2
- `7E0.7E8.22F421` — VOLKSWAGEN_MIL_DIST
- `7E0.7E8.22F430` — VOLKSWAGEN_WARM_UPS

**16 signals were dropped as genuine bit-range conflicts**, not aliases: running the official `OBDb/.schemas` overlap checker found cases where two differently-named signals in the same command resolved to the same bits but with *different* formulas (e.g. `LAMBDA11_VOLT` vs `O2S11_VOLT` on the standard `0124` PID) -- meaning at least one derivation picked the wrong byte window. Since I can't tell which one is right from the data alone, both sides were dropped rather than guessing:
- `746.7B0.222612` — VOLKSWAGEN_CLIMATE_T_AFTER_EVAP
- `746.7B0.222612` — VOLKSWAGEN_T_AFTER_EVAPORATOR
- `746.7B0.222613` — VOLKSWAGEN_CABIN_T
- `746.7B0.222613` — VOLKSWAGEN_HVAC_IAT
- `7E0.7E8.0124` — LAMBDA11_VOLT
- `7E0.7E8.0124` — O2S11_VOLT
- `7E0.7E8.221148` — VOLKSWAGEN_MISFIRES_1000REV_C3
- `7E0.7E8.221148` — VOLKSWAGEN_PQ35_FUEL_METER
- `7E0.7E8.221149` — VOLKSWAGEN_MISFIRES_1000REV_C4
- `7E0.7E8.221149` — VOLKSWAGEN_PQ35_BOOST_P_CMD
- `7E0.7E8.22114F` — VOLKSWAGEN_MISFIRES_C1
- `7E0.7E8.22114F` — VOLKSWAGEN_PQ35_SOOT_MASS_CALC
- `7E0.7E8.2211BD` — VOLKSWAGEN_OIL_LEVEL_WARN
- `7E0.7E8.2211BD` — VOLKSWAGEN_PQ35_OIL_LVL_CRIT
- `7E0.7E8.2211BE` — VOLKSWAGEN_EOT_V2
- `7E0.7E8.2211BE` — VOLKSWAGEN_PQ35_OIL_T_2

Every submitted signal's `fmt.min`/`fmt.max` is the full raw-bit-range the formula can decode to (e.g. a 2-byte field's 0..65535 run through its formula), not a physically-sensible operating range -- I don't have domain knowledge of real-world limits for the VOLKSWAGEN_* signals. The OBDb decoder *clamps* to `[min, max]`, so these are deliberately permissive placeholders rather than guessed tight bounds; tightening them to real physical limits is a good follow-up for someone who knows the car's actual sensor ranges.

## Signals needing more logged data (only 1 test case)
- `746.7B0.222611` — VOLKSWAGEN_CLIMATE_LEG_DEFL_T
- `746.7B0.222611` — VOLKSWAGEN_LEG_DEFLECTOR_T
- `746.7B0.222620` — VOLKSWAGEN_RECIRC_FLAP_STOP_FRESH
- `746.7B0.222621` — VOLKSWAGEN_RECIRC_FLAP_STOP_RECIRC
- `7E0.7E8.0101` — ACRF_RDY
- `7E0.7E8.0101` — ACRF_SUP
- `7E0.7E8.0101` — AIR_RDY
- `7E0.7E8.0101` — AIR_SUP
- `7E0.7E8.0101` — CAT_RDY
- `7E0.7E8.0101` — CAT_SUP
- `7E0.7E8.0101` — CCM_RDY
- `7E0.7E8.0101` — CCM_SUP
- `7E0.7E8.0101` — DTC_CNT
- `7E0.7E8.0101` — EGR_RDY
- `7E0.7E8.0101` — EGR_SUP
- `7E0.7E8.0101` — EVAP_RDY
- `7E0.7E8.0101` — EVAP_SUP
- `7E0.7E8.0101` — FUEL_RDY
- `7E0.7E8.0101` — FUEL_SUP
- `7E0.7E8.0101` — HCAT_RDY
- `7E0.7E8.0101` — HCAT_SUP
- `7E0.7E8.0101` — HTR_RDY
- `7E0.7E8.0101` — HTR_SUP
- `7E0.7E8.0101` — MIL
- `7E0.7E8.0101` — MIS_RDY
- `7E0.7E8.0101` — MIS_SUP
- `7E0.7E8.0101` — O2S_RDY
- `7E0.7E8.0101` — O2S_SUP
- `7E0.7E8.0106` — SHRTFT1
- `7E0.7E8.0107` — LONGFT1
- `7E0.7E8.010E` — SPARKADV
- `7E0.7E8.010F` — IAT
- `7E0.7E8.0121` — MIL_DIST
- `7E0.7E8.012E` — EVAP_PCT
- `7E0.7E8.0130` — WARM_UPS
- `7E0.7E8.0133` — BARO
- `7E0.7E8.0141` — ACRFCMPL
- `7E0.7E8.0141` — ACRF_ENA
- `7E0.7E8.0141` — AIR_CMPL
- `7E0.7E8.0141` — AIR_ENA
- `7E0.7E8.0141` — CAT_CMPL
- `7E0.7E8.0141` — CAT_ENA
- `7E0.7E8.0141` — CCM_CMPL
- `7E0.7E8.0141` — CCM_ENA
- `7E0.7E8.0141` — EGR_CMPL
- `7E0.7E8.0141` — EGR_ENA
- `7E0.7E8.0141` — EVAPCMPL
- `7E0.7E8.0141` — EVAP_ENA
- `7E0.7E8.0141` — FUEL_CMPL
- `7E0.7E8.0141` — FUEL_ENA
- `7E0.7E8.0141` — HCATCMPL
- `7E0.7E8.0141` — HCAT_ENA
- `7E0.7E8.0141` — HTR_CMPL
- `7E0.7E8.0141` — HTR_ENA
- `7E0.7E8.0141` — MIS_CMPL
- `7E0.7E8.0141` — MIS_ENA
- `7E0.7E8.0141` — O2S_CMPL
- `7E0.7E8.0141` — O2S_ENA
- `7E0.7E8.0142` — VPWR
- `7E0.7E8.0143` — LOAD_ABS
- `7E0.7E8.0144` — EQ_RAT
- `7E0.7E8.0145` — TP_R
- `7E0.7E8.0147` — TP_B
- `7E0.7E8.0149` — APP_D
- `7E0.7E8.014A` — APP_E
- `7E0.7E8.014C` — TAC_PCT
- `7E0.7E8.0156` — LGSO2FT1
- `7E0.7E8.2210D0` — VOLKSWAGEN_PQ35_INJ_1_RAIL_P_1
- `7E0.7E8.2210D1` — VOLKSWAGEN_PQ35_INJ_3_RAIL_P_1
- `7E0.7E8.2210D2` — VOLKSWAGEN_PQ35_INJ_3_RAIL_P_2
- `7E0.7E8.2210D3` — VOLKSWAGEN_PQ35_INJ_2_RAIL_P_1
- `7E0.7E8.2210D6` — VOLKSWAGEN_PQ35_INJ_1_RAIL_P_2
- `7E0.7E8.2210D8` — VOLKSWAGEN_PQ35_INJ_4_RAIL_P_2
- `7E0.7E8.2210D9` — VOLKSWAGEN_PQ35_INJ_2_RAIL_P_2
- `7E0.7E8.2210DC` — VOLKSWAGEN_PQ35_INJ_1_RAIL_P_3
- `7E0.7E8.2210DD` — VOLKSWAGEN_PQ35_INJ_3_RAIL_P_3
- `7E0.7E8.2210DE` — VOLKSWAGEN_PQ35_INJ_4_RAIL_P_3
- `7E0.7E8.2210DF` — VOLKSWAGEN_PQ35_INJ_2_RAIL_P_3
- `7E0.7E8.2210E3` — VOLKSWAGEN_PQ35_TRQ_RED_EXH_T
- `7E0.7E8.2210E4` — VOLKSWAGEN_PQ35_REG_FACTOR
- `7E0.7E8.2210F1` — VOLKSWAGEN_PQ35_DPF_DIFF_P_OFFSET
- `7E0.7E8.221111` — VOLKSWAGEN_PQ35_RAD_COOL_T_CMD
- `7E0.7E8.221114` — VOLKSWAGEN_PQ35_COOL_FAN_2_DUTY
- `7E0.7E8.22111F` — VOLKSWAGEN_PQ35_PREHEAT_T
- `7E0.7E8.221129` — VOLKSWAGEN_PQ35_COMPRESSION_TEST_CYL_1
- `7E0.7E8.22112A` — VOLKSWAGEN_PQ35_COMP_TEST_CYL_2
- `7E0.7E8.22112B` — VOLKSWAGEN_PQ35_COMP_TEST_CYL_3
- `7E0.7E8.22112C` — VOLKSWAGEN_ACT
- `7E0.7E8.22112C` — VOLKSWAGEN_PQ35_COMP_TEST_CYL_4
- `7E0.7E8.221131` — VOLKSWAGEN_PQ35_POST_INJ_3_START
- `7E0.7E8.22115C` — VOLKSWAGEN_PQ35_SRV_REGEN_STAT
- `7E0.7E8.221164` — VOLKSWAGEN_HVBAT_SOC_DISP
- `7E0.7E8.221164` — VOLKSWAGEN_PQ35_SRV_REGEN_DUR
- `7E0.7E8.22118B` — VOLKSWAGEN_PQ35_CAMS_EDGE_POS_4
- `7E0.7E8.2211C1` — VOLKSWAGEN_PQ35_DPF_FIELD_REGEN_LOCK
- `7E0.7E8.2211F1` — VOLKSWAGEN_PQ35_TRANS_IN_SPD
- `7E0.7E8.2211F3` — VOLKSWAGEN_PQ35_POST_INJ_2_START
- `7E0.7E8.2211F6` — VOLKSWAGEN_PQ35_FIELD_LIM
- `7E0.7E8.22123C` — VOLKSWAGEN_PQ35_OIL_DYN_LAST
- `7E0.7E8.22123F` — VOLKSWAGEN_PQ35_OIL_DYN_AVG
- `7E0.7E8.2212CB` — VOLKSWAGEN_PQ35_SRV_LIM
- `7E0.7E8.221313` — VOLKSWAGEN_MQB_EGR_VALVE_2_B1_FLOW
- `7E0.7E8.221347` — VOLKSWAGEN_PQ35_REGEN_DUR
- `7E0.7E8.221356` — VOLKSWAGEN_PQ35_CHG_LIM_OVER
- `7E0.7E8.2214CC` — VOLKSWAGEN_PQ35_POST_INJ_1_DURATION
- `7E0.7E8.2214CD` — VOLKSWAGEN_PQ35_POST_INJ_2_DURATION
- `7E0.7E8.2214F7` — VOLKSWAGEN_PQ35_EXHAUST_GAS_T_SENSOR_2
- `7E0.7E8.221526` — VOLKSWAGEN_MQB_NOX_CONC_BEHIND_TURBO
- `7E0.7E8.22163B` — VOLKSWAGEN_PQ35_POST_INJ_2_QTY_SPEC
- `7E0.7E8.22167D` — VOLKSWAGEN_PQ35_POST_INJ_3_QTY_SPEC
- `7E0.7E8.22179C` — VOLKSWAGEN_PQ35_ENGINE_OIL_T_2

## Signals with no numeric formula possible (bitfields/enums)
- `7E0.7E8.0101` — CIM_SUP
- `7E0.7E8.0103` — FUELSYS1
- `7E0.7E8.0103` — FUELSYS2
- `7E0.7E8.011C` — OBDSUP
- `7E0.7E8.0141` — CIM_SUP_FLAG
- `7E0.7E8.0151` — FUEL_TYP

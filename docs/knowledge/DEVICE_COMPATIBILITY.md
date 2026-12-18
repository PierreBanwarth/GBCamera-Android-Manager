# Device Compatibility

**Rule: a successful USB detection never proves functional compatibility.**
Each reader below must be validated individually, per hardware revision and
per firmware version, before its status changes.

Confidence levels: `verified` (physically tested by the owner),
`documented` (reliable documentation only), `hypothesis`, `unknown`.

The "app support" column describes what the **code implements** (verified by
code reading); the "physical validation" column summarizes what has actually
been exercised on hardware, with evidence in the diagnostic archive
(`bug_report/INDEX.md`).

| Reader | Chipset / transport | App support implemented (code) | Physical validation | Confidence |
|---|---|---|---|---|
| GBxCart RW v1.3 (PCB 4) | CH340, USB-CDC serial | Protocol `gbxcart-rw` detected, but clock profile `UNSUPPORTED` (no CLK pin); cartridge + live camera require L16 firmware | none recorded | documented |
| GBxCart RW v1.4 / v1.4a-c / rev 101 | CH340, USB serial | Full support: 1.5 Mbaud fast baud, ACK-window transport (fw≥16 `'L'`), live camera `GBXCART_RW_L16` | Exercised 2026-12-08/09 (PCB 6, firmware 16L): live frames captured, capture ends in errors at `camera_clock_generation` / `frame_sram_read` — see `bug_report/INDEX.md` | verified (connection + capture attempts) |
| GBFlash v1.3a (CH340 mode) | CH340, USB serial | `gbflash-ch340`, legacy profile `GBFLASH_V13A_LEGACY`, in-app firmware update (CH34x bootloader flow) | Connected 2026-12-10 (firmware 14L, PCB 13, `GBFLASH_V13A_LEGACY`); capture fails at `camera_clock_generation` — see `bug_report/INDEX.md` | verified (connection + capture attempt) |
| GBFlash v1.3a (CDC mode) | CDC-ACM `16C0:27DD` | `gbflash-cdc`, session at 2 Mbaud, live camera `GBFLASH_L16`/legacy profile | Exercised 2026-12-08/09 (firmware 16L, PCB 13): 5 live frames captured, one session reached `frame_sram_read` without exceptions — see `bug_report/INDEX.md` | verified (connection + capture attempts) |
| Game Bub | CDC-ACM `1209:B010` | `game-bub`, 2 Mbaud, 1 KiB chunks, 64-byte write splitting, accepts firmware `'L'` or `'E'` | Connected 2026-12-06/07 (report v1/v3 — no firmware decode captured); identification only | verified (detection) |
| Joey Jr (LK firmware) | ST CDC `0483:5740` | `joey-jr`, LK-mode handshake, 2 Mbaud, `0x2000` chunks | Connected 2026-12-06 (report v1 — no firmware decode captured); detection only | verified (detection) |
| Generic LK readers (e.g. FTDI-based GBxCart clones) | FTDI `0403:6001`/`0403:6015` | `generic-lk` fallback, 1 Mbaud, live camera `GENERIC_LK_L16` | none recorded | documented |
| Epilogue GB Operator | CDC-ACM `16D0:123D`/`123E`/`134D` | `epilogue-operator`: SDK packet protocol (CRC-32 framing, 512-byte packets), identification PING+GET_INFO, live camera CAMERA_START/CAPTURE/STOP; firmware 10.1.0+ required. Source: official `operator-sdk-js` v0.3.0 — FlashGBX does not support this reader | none recorded; exposure/gain register mapping is a hypothesis, `.sav` dump not wired (98304 vs 131072 bytes open question) | documented (protocol) / hypothesis (hardware) |
| Pico GB Serial | CDC `CAFE:4001` | Probe-table entry and streaming protocol only; **not** a camera candidate | none recorded | documented |
| CH9102F (WCH) | CH34x driver, `1A86:55D4` | Explicit probe-table entry (library does not self-probe this PID); treated as CH34x reader | none recorded | documented |
| CH341A (WCH) | CH34x driver, `1A86:5523` | Candidate via `isCandidate` | none recorded | documented |

## Hardware constraints carried from FlashGBX (cross-checked, see `FLASHGBX_REFERENCE.md`)

- The live viewer requires firmware **L16 or newer** and a physically
  connected CLK pin (verified in `PocketCamera.py`). CLK is wired on GBxCart
  RW PCB 5/6 (and the unnamed revision 101) but **not** on v1.3 (PCB 4) or
  v1.1/v1.2 (PCB 2) — FlashGBX 5.2.1 also dropped v1.3 support entirely. A
  bodge-wire modification has not been verified.
- FlashGBX's GUI defaults to limiting GBFlash sessions to 1 Mbaud; our app
  runs them at 2 Mbaud (empirical choice, see `DECISIONS.md` #5).
- PCB revision naming differs: FlashGBX maps 5=v1.4, 6=v1.4a/b/c, 4=v1.3,
  100='Mini v1.0' and leaves 101 unnamed (DMG-only); our app calls 101
  "Mini v1.0d" (unverified against hardware).

## Missing information to build the compatibility matrix

See `docs/data/test_results.json` and `bug_report/INDEX.md`. To validate a
reader we need, per model and revision: PCB revision (from the firmware
response), firmware version/signature, VID/PID and interfaces observed,
live-frame CRC comparison against FlashGBX, and a physical test recorded in
`test_results.json`. Open capture-failure stages seen so far:
`camera_clock_generation` (GBxCart RW PCB 6, GBFlash CH340 fw 14L) and
`frame_sram_read` (both GBFlash CDC and GBxCart RW) — root causes not yet
diagnosed.

## Phone model observations (field telemetry from the collector)

Sources: diagnostic reports and `photo_captured` events on the collector
(admin photo/events pages). The `install_id` link (app 1.9.1+) is what ties
an event stream to a model; before that the report model is the only clue.

- **Fairphone FP4** (`android.model` "Fairphone"; report #1, 2026-12-17):
  - Live camera through a USB reader works: `reader_connected`,
    `live_camera_started`/`live_camera_stopped` sessions clean, no
    `live_camera_failed` events recorded.
  - 17 photos captured across app 1.8.1 and 1.9.0, all `source:
    phone_camera`, `mode: photo`; torch toggled successfully
    (`torch_toggled` events).
  - Pre-1.9.1 events carry no `phone_exposure_us`/`torch`/`lens` fields, so
    no sensitivity-ratio estimate yet: the "Sensor ratio estimates" panel
    needs app 1.9.1+ photos plus one diagnostic report from the same
    install to correlate the model.

- **Samsung Galaxy A17** (Maxime Genieux, first seen 2026-12-18):
  - New user, known by name; no diagnostic report or event stream
    correlated yet, so no functional observation to record.

Pending for every model: ratio estimate (needs 5 photos per lens on
1.9.1+), sensor exposure bounds (the `camera_capabilities` report section,
app 1.9.1+), and a crash-free signal from `crash_history`.

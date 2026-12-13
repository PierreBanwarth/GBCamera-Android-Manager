# FlashGBX Reference Cross-Check

The authoritative reference for reader behavior is the FlashGBX source shipped
in `context/FlashGBX-master/` (v5.2.1, Python). This document records how each
reader works **according to that reference**, and how our app's implementation
compares. Facts are labeled: `flashgbx-verified` (read in the FlashGBX source),
`app-verified` (read in our code), `match` (both agree), `discrepancy` (they
differ — do not silently "fix"; needs hardware verification or an explicit
decision).

File references: `LK` = `FlashGBX/LK_Device.py`, `GX` = `FlashGBX/hw_GBxCartRW.py`,
`GF` = `FlashGBX/hw_GBFlash.py`, `GB` = `FlashGBX/hw_GameBub.py`,
`JJ` = `FlashGBX/hw_JoeyJr.py`, `PC` = `FlashGBX/PocketCamera.py`.

## 1. Firmware identification (all LK readers)

- Query: single byte `0xA1`. Response: one length byte that must equal **8**,
  then 8 bytes `>cHBI`: `cfw_id` (signature char, 1), `fw_ver` (u16 BE),
  `pcb_ver` (u8), `fw_ts` (u32 BE build timestamp). `flashgbx-verified`
  (GX:186-196, GF:106-128, GB:75-95, JJ:130-145).
- Extended info only when `cfw_id == "L"` (Game Bub also `"E"`) and
  `fw_ver >= 12`: a separate length-prefixed device-name string, then a
  capability byte (bit0 cart power control, bit1 cart presence switch, bit2
  cart mode switch), then a second byte (bit0 bootloader reset, bit1 device
  serial present; GBFlash bit7 = `unregistered` clone flag).
  `flashgbx-verified` (GX:200-219, GF:141-162, GB:102-122, JJ:147-165).
- **App comparison (`match`):** our `FirmwareInfoResponse` reads the same
  stream — byte 0 = `0x08`, byte 1 = signature, bytes 2-3 = version, byte 4 =
  PCB, bytes 5-8 = build timestamp, byte 9 = name length, then name and
  capability bytes. Our app decodes fewer capability bits (power control,
  bootloader reset, serial-present flag) and ignores `fw_ts` and the
  `unregistered` flag. Equivalent, not identical.
- ** Joey Jr handshake (`match`):** `55 AA` → reply must contain `Joey`; if no
  `FW L`, stock firmware is switched with `LK` → ack `0xFF`. FlashGBX
  additionally writes `KL` on disconnect to leave LK mode (JJ:293-295) — our
  app does not (needs checking if we ever close while in LK mode).

## 2. GBxCart RW

- Always CH340 (`0x1A86:0x7523`); **no CDC mode exists for this reader** (the
  CH340/CDC mode switch at `0x3C`/`0x3E`-style commands belongs to GBFlash).
  `flashgbx-verified` (GX:16, GF:39-43).
- Baud: probe at 1 Mbaud, then 1.5 Mbaud for PCB 5/6/101 via command `0x3E`
  (`OFW_USART_1_5M_SPEED`); `0x3C` switches back to 1 Mbaud. The GUI can limit
  to 1 Mbps. **App `match`** (probe 1 M, fast 1.5 M + `0x3E`).
- PCB versions: `5='v1.4', 6='v1.4a/b/c', 2='v1.1/v1.2', 4='v1.3',
  90='XMAS v1.0', 100='Mini v1.0'`; **101 has no name in FlashGBX** (DMG-only,
  1.5 Mbaud, CLK connected, but not in `PCB_VERSIONS` — pre-release
  inconsistency in the reference itself). **`discrepancy`:** our app maps
  `101='Mini v1.0d'` — naming unverified against real hardware.
- ACK-window transport: enabled **only for PCB 5/6**, `cfw_id 'L'`,
  `fw_ver >= 16`, and it is an **optional flow-control setting** in FlashGBX
  (GUI toggle, "improves stability at the cost of a slower transfer rate"),
  with an optional RLE-compressed variant (`~\x07`) using 4-byte framed
  records + CRC32. Window 64 bytes, host ack `FF 06 <seq>`, `0xFF` escaped by
  doubling — identical to our implementation. **`discrepancy` (design):** our
  app auto-enables ACK mode whenever supported; FlashGBX leaves it off by
  default.
- Bootleg workaround after cart power-on: `_cart_write(0, 0xFF)` — **`match`**
  with our `resetRomRegisterBeforeCartTypeRead`.
- Bootloader bauds for firmware update: 57600 (PCB 5/6) / 38400 TSB
  (PCB 2/4/90/100) — not implemented in our app (we only update GBFlash).

## 3. GBFlash

- Two USB modes: CH340 `0x1A86:0x7523` and CDC `0x16C0:0x27DD`; switching is a
  firmware command (`SET_USB_MODE_CH340 0x3C` / `SET_USB_MODE_CDC 0x3E`,
  fw ≥ 16) followed by re-enumeration (up to 10 s). **App `match`** (we wait
  for re-enumeration; we do not switch modes).
- Baud: `Initialize(..., max_baud=2000000)` sets the session baud to
  `max_baud`; **the FlashGBX GUI defaults to `LimitBaudRate = enabled`, i.e.
  1 Mbaud in practice**; 2 Mbaud only when the user disables the limit. There
  is no session baud switch (`ChangeBaudRate` logs "not supported").
- **`discrepancy` (claim):** our code comments and docs say "cart reads at
  1 Mbaud return zeros on this hardware (FlashGBX hw_GBFlash.Initialize
  connects at max_baud=2000000)". The "zeros at 1 Mbaud" claim **does not
  exist anywhere in the FlashGBX source**; and FlashGBX's *default* is 1 Mbaud
  (limit enabled). Our 2 Mbaud choice is our own, based on the `max_baud`
  default parameter only. Status: our 2 Mbaud session works (capture reached
  `frame_sram_read`, see bug archive) but the 1 Mbaud failure claim is
  **unverified**.
- Bootloader/update protocol: **`match`** with our `GBFlashFirmwareUpdater` —
  `0xF1` reset → `0x01` ack, packet framing `>IBHHH` with intro `HHJJ`
  (`0x48484A4A`) / outro `JJHH` (`0x4A4A4848`), commands `0x21` (query:
  payload ≥ 9, `payload[1:3] == 00 03`, program size at 3-4, page size at
  7-8), `0x24` (page: index, length, data, CRC16; ack `payload[2] == 0x01`),
  `0x23` (finalize: CRC16 + complement; ack `payload[0] == 1`). CRC16 is the
  IBM/ARC nibble-table (init `0xFFFF`). FlashGBX sends the `0x21` query twice
  and discards the first response; our app retries the query until it answers
  (same intent). FlashGBX classifies malformed bootloader responses as clone
  indicators; our app tolerates clones at the CH34x init level instead.
- Extended info threshold fw ≥ 12; `unregistered` (clone) flag parsed by
  FlashGBX only.

## 4. Game Bub

- `0x1209:0xB010`; write rule: any write whose length is a nonzero multiple of
  64 is split (`data[:-1]` + `data[-1:]`) — **`match`** with our
  `splitWritesAt64ByteBoundary`.
- Firmware signature `'L'` **or `'E'`** accepted for the extended info
  (`flashgbx-verified` GB:102) — **`match`** with our `liveCameraIssue`.
- No bootloader, no firmware update, no baud switch; autoswitch voltage only;
  `IsClkConnected()` returns True unconditionally. **`discrepancy` (UI):**
  FlashGBX disables the 2 MHz overclock for Game Bub; our app always uses 1 MHz
  anyway.

## 5. Joey Jr

- `0x0483:0x5740` (STM32 CDC). Drag'n'Drop (MSC) firmware mode re-enumerates
  as `0xC251:0x2020` — **not handled by our app** (unknown there).
- Handshake: see §1. PCB versions `V2/V2C/V2CC/V2++` (1/2/3, bit 0x80 set).
- Serial firmware update uses 64-byte blocks acked `0xFF` (final block no ack),
  64 KiB image with a u32 BE checksum at `0xFFFC` — not implemented in our app.
- **`discrepancy` (gate):** FlashGBX has no `IsClkConnected()` for Joey Jr in
  this tree (live-view gate unverified in the reference), yet our app ships a
  `JOEY_JR_L16` live profile. Status: unverified on hardware.

## 6. Live view (PocketCamera.py) — the definitive sequence

- Gates: DMG mode, `fw_ver >= 16`, `IsClkConnected()`, cart type `0xFC`
  (MBC5+RAM+BAT = GB Camera), correct logo + header checksum. **App `match`**
  for fw/CLK; we do not check the ROM header on every frame (we check the
  cartridge once at connect).
- Setup: power on, disable CS-pulse variables, 0.2 s settle, write ROM
  register `0x4000 = 0x10` (MBC bank), write SRAM `0xA001..0xA005 =
  E4 00 00 03 A0` (edge 2D + gain 4, exposure hi/lo, reference voltage `0x03`,
  offset `0xA0`), dither matrix 48 bytes at `0xA006..0xA035` (16 ranks × 3
  interpolated thresholds). **App `match`** (registers and dither location).
- Per frame: rewrite `0x4000 = 0x10`, update `0xA001..0xA003` (`0xE4` or
  `0x24`, exposure u16 BE), trigger `0x03` at SRAM `0xA000`, single clock
  burst, poll busy bit 0 at `0xA000` (one 0.1 s retry), write ROM
  `0x4000 = 0x00`, read 4096 bytes from SRAM `0xA000`, auto-exposure from
  fixed bitplane samples. **App `match`** (we read 3,584 bytes from `0xA100`
  instead — equivalent view of the same 4096-byte buffer: 0xA100 skips the
  first 8 tile rows, matching FlashGBX's crop of "sensor rows 8 through 119").
- Clock count formula (`flashgbx-verified` PC:335):
  `clocks = 32446 + (0 if vertical_sharpening else 512) + 16 * EXPOSURE + 1024`
  where `EXPOSURE` is the raw 16-bit register value. Our app computes
  `32446 + 16 * (exposureUs >> 4) + 1024` — arithmetically identical
  (`exposureUs >> 4` = register value at 1 clock/µs), **but the `+512`
  condition differs**:
  - FlashGBX: `+512` unless vertical sharpening is active (`0xE4` = 2D → no
    `+512`; `0x24` = horizontal only → `+512`).
  - Our app: `+512` for edge operations `0x60` (2D) and `0x20` (Horizontal),
    none for `0x00` (None) and `0x40` (Vertical).
  **`discrepancy`**: the two rules disagree for the 2D case. Our register
  values (`0x60/0x20/0x40/0x00`) also differ from FlashGBX's combined
  value+gain bytes (`0xE4/0x24`), so the mapping is not directly comparable
  without hardware verification. Open question, documented in
  `docs/data/known_issues.json`.
  **Hardware verification (2026-12-12, GBFlash + GB Camera)**: the 2D case
  renders correctly with our `+512`, so the clock-count mismatch is harmless
  in practice. The register-1 bit layout is now confirmed by the M64282FP
  datasheet (`N | VH1 | VH0 | G4..G0`; VH: 00=no edge, 01=horizontal,
  10=vertical, 11=2-D): FlashGBX's two bytes are both VH=11 and only toggle N.
  On this hardware, VH=01 and VH=00 with N=1 return persistent all-white
  frames (560 µs–5.01 ms) while VH=10/11 render normally; the app's "None"
  option was therefore re-encoded as N=0 with VH=11 (FlashGBX-consistent) and
  Horizontal keeps its datasheet value but stays broken on tested hardware
  (`known_issues.json`, edge-modes entry; `DECISIONS.md` §10).
- Clock command `CLK_TOGGLE 0xA9`: fw ≥ 16 → 6 bytes (`0xA9` + u32 BE count +
  frequency byte in MHz, GUI sends 1 or 2); fw 12-15 → 5 bytes, frequency
  selection rejected; fw < 12 → legacy 2-byte `0xA9 0xAA` pairs (2 writes per
  cycle). No "max frequency" constant exists in the reference (our app logs
  frequency 0 as "max" — our own convention). **App `match`** on framing.
- `clockTogglesPerPoll` (polling mode): **does not exist in FlashGBX**. It is
  an app-side concept, currently unused (`clockTogglesPerPoll == 0` in every
  profile). Confirmed: single burst per frame is the reference behavior.
- Camera register semantics that the reference does **not** define (our app's
  mV/gain conventions are our own): voltage-in-mV mapping for `0xA004`, gain
  index tables.

## 7. Summary of open discrepancies

| # | Topic | FlashGBX | Our app | Action |
|---|---|---|---|---|
| 1 | `+512` clock count rule for 2D edge | no `+512` when 2D (`0xE4`) | `+512` for 2D (`0x60`) | verified harmless on hardware 2026-12-12 (2D renders correctly with `+512`); kept |
| 2 | GBFlash 1 Mbaud "zeros" claim | not present; GUI default is 1 Mbaud | session forced at 2 Mbaud citing FlashGBX | claim downgraded to unverified; keep 2 Mbaud (works in practice) |
| 3 | PCB 101 name | unnamed (DMG-only, pre-release) | "Mini v1.0d" | confirm against physical unit |
| 4 | ACK transport default | optional, off by default (GUI flow-control) | auto-enabled when supported | deliberate design choice, revisit if instability appears |
| 5 | Joey Jr live view | gate unverified in reference | `JOEY_JR_L16` profile shipped | verify on hardware |
| 6 | Joey Jr `KL` on disconnect | yes | not implemented | low priority, check close path |

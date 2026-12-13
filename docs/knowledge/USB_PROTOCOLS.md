# USB Protocols (reader communication)

Confidence: `verified` unless noted. All classes live in
`app/src/main/java/com/mraulio/gbcameramanager/gbxcart/`. The reader-side
behavior (firmware implementation, FlashGBX) is `documented` only where
FlashGBX is cited; everything else is what this app's code does.

## Protocol abstraction

`ReaderProtocol` (interface) lets each reader customize: USB matching
(`matchesUsb`), firmware-identity disambiguation
(`matchesFirmwareIdentity`), probe baud, fast baud + switch command, Joey Jr
handshake, ACK-window transport support, 64-byte write splitting, SRAM read
chunk size, ROM-header chunk size, bootleg-cartridge workaround, clock profile
selection and a `liveCameraIssue(...)` compatibility check.

`LkReaderProtocol` is the abstract base for Lesserkuma "L" custom firmware
readers; its `liveCameraIssue` requires firmware `L16`+ (signature `'L'`) or a
dedicated profile (`GBFLASH_V13A_LEGACY`), and reports missing CLK pins.

Registry: `ReaderProtocols` — order-sensitive list
`JoeyJrProtocol, GameBubProtocol, EpilogueOperatorProtocol,
GBFlashProtocol(cdc=false), GbxCartRwProtocol, GBFlashProtocol(cdc=true)`;
`forProbe()` matches USB IDs only (fallback `GenericLkProtocol.INSTANCE`),
`resolve()` lets the firmware device name win over USB IDs (so a GBFlash on
CH340 is not mistaken for a GBxCart RW).

## Implementations

| id | Class | USB match | Probe baud | Fast baud | SRAM read chunk | Distinct behavior |
|---|---|---|---|---|---|---|
| `gbxcart-rw` | `GbxCartRwProtocol` | CH34x `1A86:7523` | 1,000,000 | 1,500,000 (cmd `0x3E` `OFW_USART_1_5M_SPEED`) | 64 | ACK-window transport for fw≥16 + `'L'` + PCB 5/6; bootleg ROM-register workaround; clock profile only for PCB 5/6/101 |
| `gbflash-ch340` / `gbflash-cdc` | `GBFlashProtocol` | CH34x, or CDC `16C0:27DD` | 1,000,000 | 2,000,000 (no switch command) | 64 | Whole session at 2 Mbaud (our choice; see discrepancy note below) |
| `game-bub` | `GameBubProtocol` | `1209:B010` | 2,000,000 | — | 1024 | Writes must never be an exact multiple of 64 bytes; accepts firmware signature `'L'` or `'E'` |
| `joey-jr` | `JoeyJrProtocol` | `0483:5740` | 2,000,000 | — | `0x2000` | Requires the LK-mode handshake before the firmware query |
| `generic-lk` | `GenericLkProtocol` | none (manual fallback) | 1,000,000 | — | 64 | Fallback for LK readers without a dedicated variant (e.g. FTDI-based GBxCart clones) |

## Firmware query (`QUERY_FW_INFO = 0xA1`)

`GBxCartCommands.readFirmwareInfo`:

1. `port.setParameters(probeBaud, 8, STOPBITS_1, PARITY_NONE)`.
2. Joey handshake if required: write `0x55 0xAA`, expect a response containing
   `Joey` and `FW L`; if the first byte is 0, write `L K` and expect `0xFF`.
3. CH34x only: synchronize with `FF 18 FF 18 FF 18`, 200 ms pause, purge.
4. Send the single byte `0xA1`; read until the payload is complete (firmware
   < 12 short form, or `12 + nameLength` bytes). On failure, retry at the
   protocol fast baud, then at 2 Mbaud, then fall back to 1 Mbaud.
5. Payload scan: skip CH34x padding until the `0x08 'L'` marker pair.
6. Decode: byte 0 = type/length byte (`0x08`), byte 1 = signature char
   (`'L'`, `'E'`, ...), bytes 2–3 = big-endian firmware version, byte 4 = PCB
   version, byte 9 = device-name length, then the ASCII device name, then
   capability flag bytes (bit 0 power control; second byte: bit 0 bootloader
   reset, bit 1 device serial present). Firmware < 12 defaults to
   `GBxCart RW` semantics.
7. `ReaderProtocols.resolve(...)` picks the protocol, `clockProfile(...)`
   picks the `CameraClockProfile`, `liveCameraIssue(...)` computes the
   compatibility verdict; the session is stored per port.

## Camera clock profiles (`CameraClockProfile.java`)

All live-capable profiles share: trigger value `0x03` written to SRAM
`0xA000`, 1 MHz clock, `clockTogglesPerPoll = 0` (no shipped profile uses the
polling branch; the camera status byte is polled at SRAM 0 and the clock is
issued as one burst — this matches the FlashGBX reference, which only knows
single-burst capture). The per-reader differences are serial baud rate and SRAM
read chunk size:

| Profile | Baud | Chunk | Selected for |
|---|---|---|---|
| `GBFLASH_V13A_LEGACY` | 1,000,000 | 64 | GBFlash PCB 13 or "v1.3a" identity |
| `GBFLASH_L16` | 1,000,000 | 64 | GBFlash otherwise |
| `GBXCART_RW_L16` | 1,500,000 | 64 | GBxCart RW PCB 5/6/101 only |
| `GAME_BUB_L16` | 2,000,000 | 1024 | Game Bub |
| `JOEY_JR_L16` | 2,000,000 | `0x2000` | Joey Jr |
| `GENERIC_LK_L16` | 1,000,000 | 64 | Generic fallback |
| `UNSUPPORTED` | 1,000,000 | 64 | PCB without CLK support |

Clock count is exposure-derived (FlashGBX 1 MHz sequence):
`cameraCaptureClockCount()` = `32446 + 16 * (exposureUs >> 4) + 1024`
(+ 512 depending on edge operation — note the `+512` rule differs from
FlashGBX for the 2D case, see `FLASHGBX_REFERENCE.md` §6/§7). Clock generation
uses the firmware `CLK_TOGGLE (0xA9)` packet: 5 bytes for fw ≥ 12, 6 bytes
with an explicit frequency byte for fw ≥ 16 (frequency selection requires L16).
A frame is 3,584 bytes read from `0xA100` (`CAMERA_LIVE_FRAME_ADDRESS`), the
16×14-tile view of the same 4,096-byte SRAM buffer at `0xA000` that FlashGBX
reads in full and crops to sensor rows 8-119.

## GBxCart RW ACK-window transport (fw ≥ 16, `'L'`, PCB 5/6)

CH34x only. Negotiation writes raw `{'~', 0}` and expects `0x06`; enable/disable
writes `{'~', 1}` / `{'~', 0}`. While enabled, `0xFF` bytes are escaped by
doubling, reads are limited to a 64-byte window, and after each window the host
sends `FF 06 <sequence>` (sequence mod 256). Mirrors FlashGBX
`GBxCartSerial.ConfigureACK` (documented).

## GBFlash firmware update (`GBFlashFirmwareUpdater.java`)

- CH34x devices only; bootloader baud 2,000,000; timeouts 5 s; up to 5 retries
  per page.
- Packet framing: intro `HHJJ` (`0x48484A4A`), sender byte, big-endian
  sequence, command, payload length, payload, outro `JJHH` (`0x4A4A4848`),
  padded to even length; CRC16 (nibble-table, init `0xFFFF`) per page and over
  the whole image.
- Flow: send `BOOTLOADER_RESET (0xF1)`, wait 1-byte ACK (`0x01` → write `0x01`
  back, link drops; no ACK → assume already in bootloader), wait ≤ 10 s for
  CH34x re-enumeration, query the bootloader with `CMD_QUERY (0x21)`
  (payload ≥ 9 bytes, `payload[1] == 0x00 && payload[2] == 0x03` → program
  size, page size), write pages with `CMD_WRITE_PAGE (0x24)` (payload =
  packet index, length, page bytes, CRC16; success `payload[2] == 0x01`),
  finalize with `CMD_FINALIZE (0x23)` (payload = CRC16 + its complement;
  success `payload[0] == 0x01`).
- Firmware asset: `firmware/fw_GBFlash_L16.bin`.
- A debug-only `probeReader()` sweeps bauds 9600…2000000 per CH34x device
  sending `0xA1`, the `0x21` packet and `0xF1` for diagnostics.

## Software reader simulator (`SimulatedReader.java`)

- JVM-side model of a GBxCart RW (PCB 6, firmware L16, CH340 `1A86:7523`)
  implementing `SerialLink`, so protocol code runs without hardware
  (`verified` against our captures and FlashGBX; nothing invented).
- Modelled: `QUERY_FW_INFO` payload layout, `'~'` ACK-transport negotiation,
  `SET_VARIABLE`, `DMG_CART_READ/WRITE/WRITE_SRAM`, `CLK_TOGGLE` (acked no-op),
  power commands, 64-byte ACK windows (`FF 06 <seq>`) and host-to-device
  `0xFF` escaping. Ack bytes from commands count toward the 64-byte window,
  matching `GbxRwAckState.recordRead` on the host.
- Camera model (mirrors `captureLiveCameraFrame`): a trigger write at `0xA000`
  exposes the next queued captured frame in SRAM at `0xA100`
  (`CAMERA_LIVE_FRAME_ADDRESS`); the status register at `0xA000` reports busy
  for `busyPollsBeforeReady` status reads, then ready.
- Frame data is real: `docs/data/simulator_frames.json` holds 3584-byte frames
  captured from physical readers (GBFlash and GBxCart RW), deduplicated by
  CRC32, each with its source bug report.
- NOT simulated: USB enumeration/re-enumeration, `GBFlashFirmwareUpdater`
  (kept on `UsbSerialPort` deliberately), baud-rate effects, clock shifting.
- Tests: `app/src/test/java/.../gbxcart/SimulatedReaderTest.java` (10 JVM
  tests, no device needed).

## Epilogue GB Operator (`EpilogueOperatorProtocol` / `EpilogueOperatorCommands`)

Not an LK-firmware reader: the Operator speaks its own framed packet protocol
on a fixed 115200 8N1 CDC-ACM port. Sole reference: the official SDK
`epilogue-co/operator-sdk-js` v0.3.0 (protocol.ts, camera.ts, usb.ts), cloned
at `.vibe/epilogue-research/` (not committed). Confidence: `documented` for the
wire protocol (SDK source); `hypothesis` for behavior on physical hardware —
no Operator has been owned or tested. FlashGBX does **not** support the GB
Operator (no mention anywhere in `context/FlashGBX-master/`).

- USB: vendor `0x16D0`, PIDs `0x123D` / `0x123E` / `0x134D`
  (`EpilogueOperatorProtocol.VENDOR_ID` / `PRODUCT_IDS`, from the SDK's
  `USB_VENDOR_ID` / `USB_PRODUCT_IDS`); driver `CdcAcmSerialDriver`; no baud
  switch, no CH34x sync, no Joey handshake.
- Command framing: 64-byte packets, CRC-32/MPEG-2 sealed over the first 60
  bytes (CRC at offset `0x3C`), requestId at `0x3B`, payload data at `0x0A`.
- Responses: 512-byte READY packets (magic `C0 DE`, `[2]`=type 0 READY /
  1 DONE / 2 PROCEED, `[3]`=op, `[4]`=`~op`, `[5]`=status, `[6]`=requestId),
  512-byte data packets, 512-byte DONE packets (zeros after index 7) and
  64-byte error packets (magic `55 AA`, code at `[2]`). The 8-byte unstable
  magic (`55 DE C0 DE DB A1 1A D5`) is tolerated in READY packets. Abort is
  `EPIABORT` at 0..7 plus its complement at 8..15. The requestId cycles 1..255
  (never 0); only read-only operations are re-sent after an unexpected READY.
- Identification: `readFirmwareInfo` branches early to
  `identifyEpilogueOperator()` when the probe resolves an
  `EpilogueOperatorProtocol` (the reader never answers LK `QUERY_FW_INFO`).
  PING `0xA0` (challenge `0x5A` → `~0x5A`) then GET_INFO `0xA1` (signature
  `'OPSD'`, app version at 8..10 encoded `major*10000+minor*100+patch`,
  capabilities u32 at `0x0E`, one bit per op with the op code minus `0xA0`).
  Live camera requires SDK-firmware 10.1.0+ (`liveCameraIssue`).
- Live camera (`LiveCameraAsyncTask` operator branch): CART_STATUS `0xA2`
  (platform byte, header validity, `romShift`, `saveChip` — `0x24` =
  SRAM_96K), 512-byte ROM-header read via ROM_READ `0xA8` to check the
  cartridge type at `0x0147`, CAMERA_START `0xBA`, then one CAMERA_CAPTURE
  `0xBB` per frame, CAMERA_STOP `0xBC` in the finally block. The capture body
  is 60 bytes starting at offset 0 (`[0]`=op, exposure LE16 at `[1]`, gain at
  `[3]`, color matrix 48 bytes at `[11]`); the returned frame is 3584 bytes in
  the app's tile format (16 x 14 x 16). Exposure register mapping `us >> 4`
  (exact for the SDK maximum 1048560 us → `0xFFFF`) and gain register =
  `GAIN_REGISTER_VALUES[gainIndex]` are **mapping hypotheses**, logged as such
  at capture setup; the app's edge/dither settings are not sent (SDK defaults).
- Deliberately NOT wired (deferred until a physical reader is available):
  SAVE_READ `0xB1` / SAVE_WRITE `0xB2` dumps — the app's `.sav` format expects
  131072 bytes while the Operator reports SRAM_96K = 98304; and SAVE_WRITE is
  never wired without a destructive test.
- Tests: `EpilogueOperatorProtocolTest` — 14 JVM tests against a scripted fake
  firmware (READY/data/DONE/error packets, CRC validation, abort, requestId
  cycle, camera ops).

## Known limits / unknowns

- **Authoritative cross-check:** `docs/knowledge/FLASHGBX_REFERENCE.md` compares
  this whole section against the FlashGBX v5.2.1 source
  (`context/FlashGBX-master/`). Discrepancies found there (clock-count `+512`
  rule for 2D edge, GBFlash baud claims, PCB 101 naming, ACK-transport
  defaults, Joey Jr live view) are tracked in `docs/data/known_issues.json`.
- Joey handshake byte sequence (`55 AA` / `LK`→`0xFF`) is implemented in
  `prepareJoeyJr` (`GBxCartCommands.java`) and confirmed identical in FlashGBX
  (`hw_JoeyJr.py`), which additionally writes `KL` on disconnect — we do not.
- No shipped profile uses the clock-polling mode (`clockTogglesPerPoll > 0`);
  FlashGBX has no equivalent concept (single burst per frame only), and the
  mode's behavior on hardware is untested (unknown).
- The firmware payload's build-timestamp bytes (5-8) and the `unregistered`
  clone flag (GBFlash capability byte bit 7) are decoded by FlashGBX but
  ignored by our app.

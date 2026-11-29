# ELM327 Emulator

Turns an Android phone or an iPhone into an **OBD-II adapter with a virtual car behind it**. Another
phone runs your scanner app and connects to it exactly as to a real ELM327 dongle — over **Bluetooth
Classic (SPP)**, **Bluetooth LE** or **Wi‑Fi (TCP)** — so you can test an OBD app end to end without a
car, without an adapter and without a cable. Kotlin Multiplatform with a Compose Multiplatform UI: one
interpreter, one screen, the radio stacks per platform.

## Why

Testing an OBD-II app usually means sitting in a car with a laptop. Real adapters also differ a lot:
genuine chips, cheap v1.5 clones, fake "v2.1" clones that ignore half of the protocol, slow BLE
dongles that send 20 bytes at a time. This emulator reproduces those behaviours on demand and runs
the real radio stacks of the phone, so the transport code of the app is tested too, not only its
parser.

## Features

- **Three transports at once**
  - Bluetooth Classic (Android only): RFCOMM server with the Serial Port Profile UUID, as all classic
    dongles. iOS gives apps no serial port over Bluetooth Classic.
  - Bluetooth LE: GATT service `FFF0` with notify `FFF1` and write `FFF2` (Vgate, Veepeak and clones);
    replies are split by MTU and sent one notification at a time. On iOS the iPhone advertises the
    adapter's own name ("OBDII Emulator", "Viecar"…), since an app cannot rename the phone.
  - Wi‑Fi: TCP server on port `35000` (common code, Ktor sockets); works over the phone's own hotspot.
- **A faithful ELM327 command interpreter**
  - Echo, linefeeds, spaces and headers (`ATE`, `ATL`, `ATS`, `ATH`), `ATZ`/`ATWS`/`ATD`, `ATI`, `AT@1`,
    `ATRV`, `ATSP`/`ATTP`, `ATDP`/`ATDPN`, `ATSH`, `ATCRA`/`ATAR`, `ATFCSH`/`ATFCSM`, `ATCP`, `ATMA`, STN's `STI`.
  - Automatic protocol search (`SEARCHING...`), `UNABLE TO CONNECT` on a wrong manual protocol,
    `NO DATA`, `BUFFER FULL`, `?`.
  - ISO 15765-4 CAN with ISO-TP multi-frame replies (headers off: `014` / `0:` / `1:` lines; headers on:
    `7E8 10 14 …` frames with padding) and ISO 9141-2 K-Line (header `48 6B 10` and checksum).
- **A virtual car**
  - SAE J1979 services 01 (live data, readiness, warning lamp), 02 (freeze frame), 03/07/0A (stored,
    pending, permanent codes), 04 (clear), 06 (on-board monitor tests incl. misfire counters), 09 (VIN,
    calibration ids and CVN, in-use performance ratios, ECU name).
  - SAE J1979-2 (OBD on UDS): `22 F4xx`, `22 F802`, `19 42`, `19 55`, `14 FFFF33`.
  - Live values change over time: the engine warms up, idles and revs.
- **Electric cars with a battery management unit** that answers only on its own CAN ids, the way real
  ones do: the adapter must listen on the reply id (`ATCRA`), send flow control to the unit (`ATFCSH`,
  `ATFCSM1`) when the ids are not "request + 8", and use 29-bit ids (`ATSP7`, `ATCP`) for VW MEB.
  - Nissan Leaf 30 kWh (2016) and 40 kWh (2019): no OBD at all, LBC `79B`/`7BB`, groups `21 01/02/04/61`
    with 96 cells.
  - Hyundai Kona Electric 64 kWh and Ioniq 5 77 kWh (E-GMP, 192 cells): OBD with fuel type "electric",
    BMS `7E4`/`7EC`, `22 01 01/05` and cell pages; current and lifetime energy and hours in `22 01 01`;
    no fault codes (`19 02 FF`); readiness (`01 01`) shows only the comprehensive components monitor.
  - VW ID.4: no OBD; BMS on `17FC007B`/`17FE007B` (charge, voltage, current, 96 cells one by one,
    min/max cell and temperature, lifetime energy), odometer unit `17FC0076`, and the pack's energy now
    at the gateway (`710`/`77A`, 11-bit). Fault codes `19 02 FF`: the BMS holds P0A7F as pending, the
    gateway none.
  - MG5: OBD with fuel type "electric", BMS `7E5`/`7ED` (`22 B0xx`: charge, voltage, current, SOH, min/max
    cell, 21 modules with their min/max cell and temperature), odometer and VIN at the gateway `710`/`718`.
  - BYD Atto 3: OBD, BMS `7E7`/`7EF` (`22 00xx`, little-endian: charge, voltage, current, min/max temperature).
  - Geely Geometry C: OBD, and the battery broadcasts on the connector's CAN (`17A`, `250`, `3F1`, big-endian
    signals), heard in monitor mode.
  - XPeng G6: OBD, BMS `704`/`784` (`22 11xx`: charge, SOH, voltage, current, min/max cell and temperature,
    odometer), as in stevelea/xpcardata.
  - Renault Zoe ZE50: no OBD; LBC on 29-bit `18DADBF1`/`18DAF1DB` (`22 9xxx`: charge, SOH, voltage, current, 96
    cells, 12 module temperatures, lifetime energy), odometer at the EVC `18DADAF1`, VIN at the body unit
    `745`/`765` (flow control must be set: the reply is not "request + 8").
  - Tesla Model 3 Long Range: no OBD; the car broadcasts (`132`, `292`, `332`, `352`, `401`, `3D2`, `3B6`)
    and is heard in monitor mode (`ATMA` with `ATCRA`, stopped by any character), with the energy message
    in the 2020 or the newer multiplexed layout.
  - Byte layouts follow the open OVMS project (Leaf, Hyundai/Kia, MG, BYD), evDash (VW MEB) and
    geely-geometry-c-dbc (Geometry C), all MIT; each pack
    has one weaker cell.
- **Adapter profiles**: genuine ELM327 v2.2, clone v1.5, fake v2.1 (single PID, rejected AT commands),
  STN1110, slow BLE (20-byte chunks), tiny buffer, unstable link that drops after 18 commands.
- **A live log** of every command and reply on the screen.

## Architecture

```
core/        common Kotlin (jvm, iosArm64, iosSimulatorArm64), no platform code
  Elm327          command interpreter: settings, protocol search, OBD services, formatting
  Vehicle         the car: PIDs over time, codes, freeze frame, Mode 06 and Mode 09 data
  DemoVehicles    a ready-made petrol car (CAN, K-Line or OBD on UDS)
  AdapterProfile  how a given adapter behaves (delays, chunking, quirks)
  ElmSession      one client: bytes in → commands → delayed, chunked replies out
shared/      Kotlin Multiplatform + Compose Multiplatform
  commonMain      Emulator (state, sessions, log), MainScreen, TcpServer, the Platform interface
  androidMain     ClassicServer, BleServer (BluetoothGattServer), AndroidPlatform
  iosMain         BleServer (CBPeripheralManager), IosPlatform, MainViewController
androidApp/  the Android entry point (MainActivity)
iosApp/      the iOS entry point (SwiftUI host for the Compose screen), generated with XcodeGen
```

The interpreter knows nothing about transports and the transports know nothing about OBD: each
server only moves bytes between its socket and an `ElmSession`. What differs between the phones —
the Bluetooth stacks, network addresses, the share sheet — sits behind `Platform`. The core is
covered by unit tests (`./gradlew :core:jvmTest`).

## Usage

1. Install the app on a spare phone (Android 8+ or iOS 17+), open it and allow Bluetooth (and, on
   iOS, the local network).
2. Pick an adapter profile and a car, keep the transports you need switched on, tap **Start**.
3. On the phone with your scanner app:
   - **Bluetooth Classic** — pair the two phones in the system settings, then pick the emulator in
     the scanner's list of paired devices.
   - **Bluetooth LE** — just scan from the scanner app. Many scanners only list devices whose names
     contain "OBD" or "ELM": on Android tap **Rename Bluetooth to "OBDII Emulator"**; an iPhone
     advertises that name by itself. Keep the iOS app in the foreground: iOS stops advertising the
     name in the background.
   - **Wi‑Fi** — turn on the emulator phone's hotspot and join it, then enter one of the addresses
     the app shows, port 35000.

## Build

Android and the tests:

```
./gradlew :core:jvmTest :androidApp:assembleDebug
```

iOS (macOS with Xcode and [XcodeGen](https://github.com/yonaskolb/XcodeGen)):

```
cd iosApp
echo "DEVELOPMENT_TEAM = <your team id>" > Local.xcconfig   # for a real device
xcodegen generate
open ElmEmulator.xcodeproj
```

Xcode builds the shared Kotlin framework itself (`:shared:embedAndSignAppleFrameworkForXcode`).
Requires JDK 17+ and the Android SDK (compile SDK 37).

## License

MIT

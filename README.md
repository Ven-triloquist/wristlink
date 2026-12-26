# WristLink

An ad-free Android companion app for IDO-based smartwatches (tested with the Fitpolo AR-01),
as an alternative to the official VeryFit app.

**Status: early version (0.x).** Working so far:
- forwarding notifications from apps you choose to the watch, in the background, with auto-reconnect
- per-app watch icons (long-press an app in the picker), plus an "icon tour" to find which ID is which app
- quiet hours, and optional forwarding of incoming calls
- setting the watch clock on every connect, and reading the battery level
- a log of everything the watch sends (also while the official app uses it), savable to Downloads
- test tools: send known commands or raw hex
- music control from the watch (play/pause, next, previous, volume) with title and artist on the watch
- find phone from the watch
- health data synced from the watch and stored on the phone: steps, distance, calories, heart rate, SpO2, stress, HRV, breathing rate, noise,
  with advice, an energy level and cardio fitness worked out in the app, morning advice, a weekly review and a backup you keep yourself
- workouts: guided ones in the app, and walks, runs and rides with the phone's GPS
- weather, alarms, do-not-disturb, camera remote and quick replies

## Privacy
Your data stays on the phone: no account, no ads, no tracking. WristLink only goes online for:
- updates: GitHub, to see whether there is a new version
- weather, only if you switch it on: your approximate location goes to Open-Meteo
- streets under a route, only if you switch it on: OpenStreetMap then knows the area of the map

Not affiliated with Fitpolo, IDO or VeryFit.

## Install
1. On your phone, open the **latest release** on the Releases page and download `WristLink-<version>.apk`.
2. Install it (allow installing from your browser when Android asks). New versions install over the old one.
3. In WristLink: allow Bluetooth, open the **Watch** tab, allow notification access, and switch on notifications.
4. Turn off VeryFit's notification access, or notifications arrive twice.

The watch must already be paired with the phone (pairing it once through VeryFit is fine).
See `CHANGELOG.md` for what changed in each version.

## Protocol notes (so far)
Decoded from Bluetooth HCI snoop captures of the official app.

| Item | Value |
|---|---|
| Service | `0x0AF0` |
| Command channel (write) | `0x0AF6` |
| Replies / events (notify) | `0x0AF7` (also subscribed: `0x0AF2`, `0x0AF8`) |
| Security | Requires an existing BLE bond (encrypted link) |

Legacy frames are `[cmd][key][data…]`, the watch replies with the same `cmd key`, and there is no checksum.

| Frame | Meaning |
|---|---|
| `02 01` | Status (the official app polls it every 60 s) |
| `02 04` | MAC address |
| `02 f0` | Max packet size (244) |
| `03 01 yyyy(LE) MM dd hh mm ss wd 00 00 00 00 dc 05` | Set time (weekday 0 = Monday) |
| `07 40 xx …` | Watch event; acknowledge by echoing it, padded to 17 bytes. `07 40 00 00 04` = find phone |
| `07 01 xx` | Music button: `01` play/pause, `04` previous, `05` next, `0f vv` volume in % |
| `07 02 xx` | Camera button: `00` open, `01` close |
| `03 e3 max cur` | Tell the watch the phone's media volume (steps) |
| `33 da ad …` | "V3" framed messages (notifications, weather, music list, …), see below |

### V3 frames
Over the air: `0x33`, then `DA AD | DA AD 01 | len u16 | cmd u16 | seq u16 | payload | crc u16` (all little-endian).
`len` counts from the second `DA AD` through the CRC. The CRC is CRC-16/CCITT-FALSE (poly 0x1021, init 0xFFFF)
over everything after the `0x33` except the CRC. Frames longer than 243 bytes continue in packets that start with `0x33` only.

| V3 cmd | Meaning |
|---|---|
| `0x0060` | Phone notification: `01 01 00 01 notifyType(u16) msgId(u32) contactLen(u16) phoneLen(u16) msgLen(u16) 01 appNameLen 02` + app name + contact + message (UTF-8). `notifyType` picks the icon (WhatsApp = `0x038d`). The watch replies `01 00` |
| `0x003c` | Icon list: request `00 00 00 03 00 00`; reply has a count at byte 4, then per icon `notifyType(u16) flag flag` |
| `0x000a` | Now playing: `status(1=playing,2=paused) pos(u16 s) len(u16 s) titleLen(u16) title[64] artistLen(u16) artist[64]` |
| `0x0005` | Health sync start: 32 × (type, offset u32) the phone already has |
| `0x0004` | Health data per type: request `00 tt flag offset(u16)`, one reply per stored day (today first), then `01 tt flag 00 00`. Types: 01 SpO2, 02 stress, 03 heart rate (5 s), 07 sleep, 08 steps (15-min slots), 0e breathing, 10 HRV. Layouts in `health/HealthParser.kt` |
| `0x000e` / `0x000f` | Set / read alarms (10 × 34-byte records) |
| `0x0011` | Quick-reply texts |
| `0x003a` | Weather (today, hourly, 7-day) |
| `0x003b` | Weather / world clock for several cities |
| `0x4001` | Music file list (sub-command `10`) |

## Building
GitHub Actions builds a signed, optimised release APK on every push to `main` and publishes it as release `v<versionName>`
(see `.github/workflows/build.yml`). Bump `versionCode`/`versionName` in `app/build.gradle.kts` and add a `CHANGELOG.md` entry for a new release.
Locally: JDK 17 + Android SDK 35, then `gradle assembleRelease` (or `assembleDebug`).

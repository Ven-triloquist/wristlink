# WristLink

An ad-free Android companion app for IDO-based smartwatches (tested with the Fitpolo AR-01),
as an alternative to the official VeryFit app.

**Status: test build.** The current app is a single-screen test bench. It connects to the watch,
sends known commands and shows the raw replies. It is not a full companion app yet.

Not affiliated with Fitpolo, IDO or VeryFit.

## Test build
1. Download `wristlink-test.apk` from the **test-build** release (Releases page) on your phone and install it.
2. Force-stop VeryFit (Settings → Apps → VeryFit → Force stop) so it isn't using the watch.
3. Open WristLink, allow the Bluetooth permission, tap **Connect**.
4. Try **Get status**, **Get MAC**, **Set time**. Use **Copy log** to share the results.

The watch must already be paired with the phone (pairing it through VeryFit is fine).
The watch accepts only one paired device and refuses commands from devices that aren't paired.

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
| `07 40 xx` | Watch event; acknowledge by echoing `07 40 xx` + 14 zero bytes |
| `33 da ad …` | "V3" framed messages (weather, music list, …); checksum not yet identified |

## Building
GitHub Actions builds the debug APK on every push to `main` (see `.github/workflows/build.yml`).
Locally: JDK 17 + Android SDK 35, then `gradle assembleDebug`.

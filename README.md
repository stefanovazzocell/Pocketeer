# Pocketeer

A minimal Android app for controlling the Sony REON Pocket Pro over Bluetooth Low Energy (BLE), built with Jetpack Compose and Material Design 3.

Unofficial and unaffiliated with Sony. Requires Android 11+ (`minSdk = 30`).

## Highlights

- **Minimal permissions**: No `INTERNET`, no location permissions, no `BLUETOOTH_SCAN`, no analytics, and no persistent logs. Pairing uses `CompanionDeviceManager` (`BLUETOOTH_CONNECT` on Android 12+ / `BLUETOOTH` on Android 11), and `android:allowBackup="false"` keeps the owner key and paired device address on-device.
- **Battery friendly**: No background services, polling, or BLE scanning on reconnect. Pocketeer disconnects GATT ~15 seconds after you leave the app while the REON Pocket Pro keeps running on its own.
- **Safe BLE parsing**: Inbound GATT frames are length-bounded and range-checked, device strings are stripped of control and BiDi characters, GATT operations are serialized with timeouts, and notifications are rate-limited.
- **Material Design 3**: Dynamic Color on Android 12+, Light/Dark themes, and a °C / °F toggle defaulting to your system locale.

## Features

- **Manual**: Cool (levels 1-5) and Warm (levels 1-4) with optional Wave pulsing.
- **Smart**: Smart Cool (1-5) and Smart Warm (1-5).
- **Automations**: Auto Start / Stop (start when worn, pause when removed) and Quick Launch (start from the physical button).
- **Live status**: Contact surface temperature, active mode, battery level, and charging state.
- **REON Pocket Tag (optional, off by default)**: Enable in Settings to link a REON Pocket Tag and use Smart Auto (Cool / Warm) with configurable ambient thresholds.

## Pairing

1. Hold the power button on your REON Pocket Pro for ~2 seconds until the blue LED blinks.
2. Open Pocketeer and tap **Pair REON Pocket Pro**.
3. If the unit was previously linked to Sony's official app or another phone, hold the **SMART** button on the unit for ~5 seconds first to clear the old registration.

## Building & Testing

```sh
./gradlew testDebugUnitTest   # Unit, protocol, security, and manifest privacy tests
./gradlew assembleDebug       # Build debug APK
```

## Acknowledgments

Protocol details are based on the reverse-engineered Web Bluetooth implementation in [`rpp-web`](https://github.com/obviyus/rpp-web).

## License

MIT. See [LICENSE](LICENSE).

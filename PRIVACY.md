# Privacy Policy — Pocketeer

**Effective Date:** December 11, 2026

Pocketeer is an unofficial, open-source companion app for controlling the Sony REON Pocket Pro over Bluetooth Low Energy (BLE). Pocketeer is designed from the ground up to be private and completely offline.

## Data Collection & Sharing

**Pocketeer does not collect, transmit, or share any personal or usage data.**

- **No Internet Access:** Pocketeer does not request the Android `INTERNET` or `ACCESS_NETWORK_STATE` permissions and cannot send or receive data over any network.
- **No Location Access:** Pocketeer does not request location permissions (`ACCESS_FINE_LOCATION` or `ACCESS_COARSE_LOCATION`). Device pairing is handled by Android's system `CompanionDeviceManager`.
- **No Analytics or Telemetry:** Pocketeer includes no analytics SDKs, crash reporters, advertising libraries, or persistent diagnostic logs.
- **No Cloud Backup:** Android cloud backup and device-to-device data extraction are explicitly disabled (`android:allowBackup="false"`).

## Data Stored Locally on Your Device

Pocketeer stores only the minimal settings required to reconnect to your device, kept exclusively in private on-device app storage:

- A randomly generated 16-byte owner key used to authenticate with your REON Pocket Pro over BLE.
- The Bluetooth address and sanitized name of your paired REON Pocket Pro (so you can reconnect without re-pairing).
- Your app preferences (temperature unit °C/°F and optional REON Pocket Tag support toggle).

You can delete your paired device data at any time from **Settings → Forget**, or delete all app data by uninstalling Pocketeer or clearing its storage in Android Settings.

## Permissions Used

- **Bluetooth (`BLUETOOTH_CONNECT` on Android 12+; `BLUETOOTH` on Android 11):** Used strictly to connect to and control your paired REON Pocket Pro over BLE while the app is active.

## Contact

If you have questions about this privacy policy, please open an issue in the Pocketeer repository.

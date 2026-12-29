# BatteryWatch 1.1

BatteryWatch ranks the apps and system services using power on a Pixel Watch. The companion shows the watch’s readings on a paired Android phone. The watch continues to record when the phone app is closed.

## Download BatteryWatch 1.1

- [Android phone APK](https://github.com/pjacobs4/BatteryWatch/raw/refs/heads/main/releases/1.1/BatteryWatch-phone.apk)
- [Wear OS watch APK](https://github.com/pjacobs4/BatteryWatch/raw/refs/heads/main/releases/1.1/BatteryWatch-watch.apk)
- [SHA-256 checksums](releases/1.1/SHA256SUMS)

These personal builds use the same development signing certificate. Install the matching APK on each device. The watch needs an additional ADB permission setup described below.

## Find a drain spike

1. Open BatteryWatch on the phone. Tap **Sync** to request a recent watch reading. If the last one is under a minute old, the watch can reuse it.
2. Choose **6 hours**, **24 hours** or **7 days**. Tap or drag across a blue **Drain rate** bar and release. The selected bar turns white and the battery chart highlights the same time window.
3. Look below the plot. **Contributing apps** ranks the increases in estimated mAh between the two watch readings. Tap an app to see the interval’s breakdown. Use **System** for service UIDs or **Sensors** to investigate activity.
4. **Recorded activity** appears for older periods without comparable per-app readings. Tap a row to see recorded starts of jobs, wake locks, foreground activity and syncs. These counts cannot establish how much battery an app used. A long-running service can have very few starts.
5. Tap **Clear** to restore the full report. The time range controls the plots. The full list uses Android’s current reporting period unless you select a bar or choose **Compare**.

The battery level plot shows watch charge in percent. The drain plot averages percentage points lost per hour. A gap can reflect charging, sparse data or insufficient time between levels. A small battery change over a short interval can make the hourly rate volatile.

## Check an app or sensor

- Tap an app for a usage plot in estimated mAh per hour, energy by component, activity and app state. The usage plot starts with the first pair of comparable readings. The component and state lists describe the same energy from different perspectives.
- Watch estimates can include plugged-in work and rounding or model revisions. Use the estimates to compare apps. Their sum can exceed the measured change in battery charge. A shared Android UID combines packages. The Apps tab includes preinstalled apps, and the OS or System tab groups lower-level services.
- Wi-Fi, Bluetooth and mobile traffic combine sent and received bytes. GPS and identifiable heart-rate requests show elapsed time. Shared or offloaded work, paired-phone location and Health Services can hide the original requester. **No data** means the watch did not report that attribution. No heart rate values, routes or coordinates are collected.
- Tap the time under **Battery use** on the watch to open **Trends**. Scroll with the crown. **Refresh now** captures a reading. For a workout, refresh and mark the first reading, then refresh again after the workout and choose the saved time. A system stats reset starts a new comparison period.
- Automatic sampling is enabled by default. The watch requests a background job every 30 minutes. Wear OS can delay it. Tap the automatic tracking button under **Trends** to toggle it. The phone’s overflow menu provides a CSV export of per-UID cumulative snapshots and **Save watch APK**.

## Privacy and permissions

The watch uses the broad Android DUMP and PACKAGE_USAGE_STATS development permissions and usage access to read battery diagnostics. Package visibility resolves UID names and icons. Scheduled readings resume after reboot. BatteryWatch does not reset Android battery counters, request heart-rate or location access, or request the internet permission.

The paired apps exchange compressed reports through Google Play services’ Wear OS Data Layer, which can use Bluetooth, Wi-Fi or a Google-managed network relay. The app has no separate server. Reports include package names and app-level power and activity estimates. Local stores and synchronized readings have a rolling seven-day retention policy, with cleanup on new readings and periodic sync cleanup. CSV exports remain where you save them. The initial history import keeps battery levels, times and event counts, without raw diagnostic logs or wake-lock names.

Wireless debugging can be switched off after installation. USB debugging is also unnecessary for routine tracking. The development permissions remain until revoked or the watch app is uninstalled.

## Reinstall on a paired watch and phone

Use the signed APKs together. The phone APK contains the same watch file at `assets/BatteryWatch-watch.apk`. The embedded copy is available for export. Sideloading the phone app alone does not authorize watch installation or grant diagnostic access.

With Android platform tools installed, connect the devices and run `adb devices -l`. For wireless pairing see [Google’s Wear OS debugging guide](https://developer.android.com/training/wearables/get-started/debug-wifi). From the repository root, replace the two serial placeholders and run the following commands. The watch command installs the app and grants the diagnostics described above.

```sh
bash batterywatch.sh watch WATCH_SERIAL
bash batterywatch.sh phone PHONE_SERIAL
```

For a manual Mac-triggered refresh or to inspect the latest status, run either command below. The refresh uses the authorized ADB shell on the watch. It sends current counters into the app without clearing them.

```sh
bash batterywatch.sh refresh WATCH_SERIAL
bash batterywatch.sh status WATCH_SERIAL
```

To remove the development grants while keeping the app installed, turn off auto tracking and use `bash batterywatch.sh revoke WATCH_SERIAL`. On-watch diagnostic refresh will then require setup again.

## Build and verification

The repository root is an Android Gradle project. The watch module is `app`, the phone module is `phone`, and reusable chart and report code is in `shared`. Both use the same application ID, `dev.watttrail.watch`, retained for upgrade compatibility. Installed app names are BatteryWatch. Build with JDK 17, Android SDK 36 and the Gradle wrapper.

```sh
./gradlew :phone:assemblePersonal :app:testPersonalUnitTest :app:lintPersonal :phone:lintPersonal
```

The generated files are `app/build/outputs/apk/personal/app-personal.apk` and `phone/build/outputs/apk/personal/phone-personal.apk`. The install script uses the bundled builds under `releases/1.1`.

The personal build is non-debuggable and uses the local Android development signing key. The signing key is private and is excluded from Git. Updates on the same devices must use the same signing key. For a public release, configure a dedicated release key, review the distribution policy for diagnostic permissions, and test on each target OS. The report parser depends on Android system diagnostic formats that may change with OS updates.

Nine unit tests cover report formats, sensor durations, traffic counters, invalid reports, historical event counts, per-interval ranking, charge-period resets and chart boundaries. Android lint passed in both modules. The installed pair was checked for matching signatures and synced readings on a Pixel Watch 5 and Pixel 11 Pro. The manual refresh script was tested on a Wear OS 5 emulator. Long-term scheduling and BatteryWatch’s own battery overhead still need a full wear cycle to quantify.

For the underlying data model, see [Android battery diagnostics](https://developer.android.com/tools/dumpsys) and the [Wear OS Data Layer](https://developer.android.com/training/wearables/data/overview).

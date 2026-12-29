#!/bin/bash
# Reinstall or read a known, paired Android device. No automatic device selection.
set -eu
cd "$(dirname "$0")"
pkg=dev.watttrail.watch
provider=content://dev.watttrail.watch.ingest
if [ "$#" -ne 2 ]; then
  printf 'Usage: %s {phone|watch|refresh|status|revoke} ADB_SERIAL\n' "$0" >&2
  adb devices -l
  exit 2
fi
target="$2"
device() { adb -s "$target" "$@"; }
features="$(device shell pm list features)"
case "$features" in
  *feature:android.hardware.type.watch*) kind=watch ;;
  *feature:android.hardware.touchscreen*) kind=phone ;;
  *) echo "Unable to identify this device." >&2; exit 1 ;;
esac
if [ "$1" = phone ]; then
  if [ "$kind" != phone ]; then echo "Select the phone's ADB serial." >&2; exit 1; fi
  device install -r releases/1.1/BatteryWatch-phone.apk
  device shell am start -n "$pkg/.PhoneActivity"
  exit 0
fi
if [ "$kind" != watch ]; then echo "Select the watch's ADB serial." >&2; exit 1; fi
case "$1" in
  watch)
    device install -r releases/1.1/BatteryWatch-watch.apk
    device shell pm grant "$pkg" android.permission.DUMP
    device shell pm grant "$pkg" android.permission.PACKAGE_USAGE_STATS
    device shell appops set "$pkg" GET_USAGE_STATS allow
    device shell am start -n "$pkg/.MainActivity"
    ;;
  refresh)
    # Pipe reports directly to the shell-only provider on this watch.
    # No raw report is saved on the computer or in shared storage.
    device shell '(dumpsys -t 20 sensorservice | grep "type:"; echo WATT_STATS; dumpsys -t 40 batterystats --charged; echo WATT_END) | content write --uri content://dev.watttrail.watch.ingest/reading'
    sleep 2
    device shell content call --uri "$provider" --method status
    ;;
  status)
    device shell content call --uri "$provider" --method status
    ;;
  revoke)
    device shell appops set "$pkg" GET_USAGE_STATS default
    device shell pm revoke "$pkg" android.permission.PACKAGE_USAGE_STATS
    device shell pm revoke "$pkg" android.permission.DUMP
    ;;
  *) echo "Choose phone, watch, refresh, status or revoke." >&2; exit 2 ;;
esac

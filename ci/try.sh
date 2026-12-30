#!/bin/bash
# Installs the release build on an emulator and checks that it opens and stays open. There's no Homey here, so nothing more.
P=dev.garminhomey.companion
adb install -r out/HomeyWatch.apk || exit 1
adb shell settings put global hide_error_dialogs 1
adb logcat -c
adb shell input keyevent WAKEUP; adb shell wm dismiss-keyguard
adb shell am start -W -n $P/.MainActivity

seen=
for i in $(seq 1 20); do
  adb shell rm -f /sdcard/ui.xml # or a failed look would show the one before
  LOOK=$(adb shell uiautomator dump /sdcard/ui.xml 2>&1)
  UI=$(adb shell cat /sdcard/ui.xml 2>/dev/null)
  grep -q "Homey connection" <<< "$UI" && { seen=1; break; }
  sleep 3
done
sleep 5
if adb logcat -d -s AndroidRuntime | grep -A 25 "Process: $P"; then echo "The app crashed"; exit 1; fi
adb logcat -d -s HomeyWatch | grep "no glass" && { echo "The glass of the bar doesn't work"; exit 1; }
adb shell pidof $P >/dev/null || { echo "The app isn't running any more"; exit 1; }
[ -n "$seen" ] || {
  echo "Settings never showed. The last look said: $LOOK"
  echo "In front:"; adb shell dumpsys window | grep -E "mCurrentFocus|mFocusedApp"
  echo "On screen:"; grep -oE '(text|package)="[^"]+"' <<< "$UI" | sort | uniq -c | head -40
  adb logcat -d | grep -iE "garminhomey|ActivityManager" | tail -40; exit 1
}
echo "All good"

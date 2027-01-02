#!/usr/bin/env bash
# Smoke test on an Android emulator: open the main screens in English and Arabic,
# take screenshots and fail if the app crashes. Screenshots go to ./shots
set -u
NS=io.github.sgs2ofameer.ps4companion
APK=$(ls PS4DMCompanion-v*.apk | head -1)
# a test build (…-beta.apk) has its own package name
case "$APK" in *-beta.apk) PKG=$NS.beta ;; *) PKG=$NS ;; esac
mkdir -p shots
calm() {  # close "System UI isn't responding" and similar system dialogs from the slow emulator
  adb shell am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS >/dev/null 2>&1
  if adb shell dumpsys window 2>/dev/null | grep -qi "Application Not Responding"; then
    adb shell input keyevent KEYCODE_ENTER; sleep 1
  fi
}
shot() {  # shot <name> [wait]
  sleep "${2:-4}"
  calm
  sleep 1
  adb exec-out screencap -p > "shots/$1.png"
  echo "screenshot: $1"
}
log() { echo "::group::$1"; }
end() { echo "::endgroup::"; }

adb root >/dev/null 2>&1 || true
sleep 3
adb wait-for-device
# let the emulator finish starting its own apps before testing
sleep 45
calm 2>/dev/null || true
adb shell settings put global window_animation_scale 0
adb shell settings put global transition_animation_scale 0
adb shell settings put global animator_duration_scale 0

log "Install $APK"
adb install -r "$APK" || exit 1
end
adb logcat -c

start() { adb shell am start -W "$@" >/dev/null 2>&1; }
back() { adb shell input keyevent KEYCODE_BACK; }

tap_end() {  # tap <x-from-end> <y>: mirrors the x position for right-to-left layouts
  local x=$1 y=$2
  if [ "$RTL" = 1 ]; then adb shell input tap "$x" "$y"; else adb shell input tap $((1080 - x)) "$y"; fi
}

run_screens() {  # run_screens <lang>
  local L=$1
  adb shell am force-stop $PKG
  start -n $PKG/$NS.MainActivity; sleep 5
  back; sleep 2   # the PS4 setup window, shown on every opening until the console is linked
  start -n $PKG/$NS.MainActivity; sleep 3
  tap_end 1020 200;                               shot "$L-01-home" 3   # Home button
  start -a android.intent.action.VIEW -d "https://example.com/" -n $PKG/$NS.MainActivity; shot "$L-02-page" 8
  tap_end 50 200;                                 shot "$L-03-menu" 2; back
  tap_end 165 200;                                shot "$L-03b-tabs" 3; back
  start -n $PKG/$NS.SettingsActivity;                shot "$L-04-settings"
  adb shell input swipe 500 1800 500 400 300;     shot "$L-05-settings-bottom" 2
  start -n $PKG/$NS.SettingsActivity; sleep 3; adb shell input swipe 500 500 500 1900 200; sleep 2
  adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1
  local T; [ $L = ar ] && T="الاتصال بـ PS4" || T="PS4 connection"
  local XY; XY=$(adb exec-out cat /sdcard/ui.xml | tr '>' '\n' | grep -F "text=\"$T\"" | head -1 | sed -E 's/.*bounds="\[([0-9]+),([0-9]+)\]\[([0-9]+),([0-9]+)\]".*/\1 \2 \3 \4/')
  if [ -n "$XY" ]; then set -- $XY; adb shell input tap $(( ($1+$3)/2 )) $(( ($2+$4)/2 )); shot "$L-04b-ps4-dialog" 3; back; back; else echo "::warning::PS4 row not found"; fi
  start -n $PKG/$NS.AdblockActivity;                 shot "$L-06-adblock"
  start -n $PKG/$NS.HistoryActivity;                 shot "$L-07-history"
  start -n $PKG/$NS.PasswordsActivity;               shot "$L-08-passwords"
  start -n $PKG/$NS.AboutActivity;                   shot "$L-09-about"
  start -a android.intent.action.SEND -t text/plain --es android.intent.extra.TEXT "'Check https://example.com/a and https://example.org/b'" -n $PKG/$NS.MainActivity; shot "$L-13-share-multi" 4; back
  start -a android.intent.action.VIEW -d "https://no-such-host-for-test.invalid/" -n $PKG/$NS.MainActivity; shot "$L-11-error-page" 8
}

log "First launch"
start -n $PKG/$NS.MainActivity
shot "en-00-first-launch" 10   # the PS4 setup window, offered until linked
back
end

log "English"
RTL=0
run_screens en
end

log "Share sheet"
adb shell am start -a android.intent.action.SEND -t text/plain --es android.intent.extra.TEXT "https://example.com/" >/dev/null 2>&1
shot "en-14-share-sheet" 5; back
end

log "Arabic"
adb shell cmd locale set-app-locales $PKG --locales ar || true
sleep 5   # the app restarts after a language change
RTL=1
run_screens ar
end

adb logcat -d > shots/logcat.txt
if grep -E "FATAL EXCEPTION|AndroidRuntime: Process: $PKG" -A 25 shots/logcat.txt > shots/crash.txt; then
  echo "::error::App crashed during the smoke test"
  head -40 shots/crash.txt
  exit 1
fi
rm -f shots/crash.txt
echo "No crashes"

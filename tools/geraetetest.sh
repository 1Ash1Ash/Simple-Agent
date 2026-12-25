#!/usr/bin/env bash
# Startet einen Emulator, installiert die Debug-APK (x86_64) und lässt app/src/androidTest darin laufen. Braucht KVM.
set -euo pipefail
cd "$(dirname "$0")/.."
adb="$ANDROID_HOME/platform-tools/adb"
export ANDROID_AVD_HOME="${RUNNER_TEMP:-/tmp}/avd"; mkdir -p "$ANDROID_AVD_HOME"
sudo chmod 666 /dev/kvm
./gradlew --stop > /dev/null
echo no | "$ANDROID_HOME/cmdline-tools/latest/bin/avdmanager" create avd -n test -k "system-images;android-34;default;x86_64" --force
"$ANDROID_HOME/emulator/emulator" -avd test -no-window -no-audio -no-boot-anim -no-snapshot -gpu swiftshader_indirect -memory 4096 -cores 4 -partition-size 6000 > emulator.log 2>&1 &
timeout 300 "$adb" wait-for-device
timeout 300 bash -c "until [ \"\$('$adb' shell getprop sys.boot_completed | tr -d '\r')\" = 1 ]; do sleep 2; done"
"$adb" install -g -t app/build/outputs/apk/debug/app-debug.apk
"$adb" install -g -t app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
"$adb" logcat -c
schlecht=0
timeout 900 "$adb" shell am instrument -w -r -e notClass de.simpleagent.UpdateTest de.simpleagent.test/androidx.test.runner.AndroidJUnitRunner | tee test.log || true
"$adb" logcat -d > logcat.txt
grep -q "^OK (" test.log || { grep -E "SimpleAgent|AndroidRuntime|libc  |DEBUG   " logcat.txt | tail -150; schlecht=1; }

# Das Update ersetzt die laufende App und beendet den Test dabei. Gelungen ist es, wenn Android sie danach als neu installiert führt.
stand() { "$adb" shell dumpsys package de.simpleagent | tr -d '\r' | grep -m1 lastUpdateTime; }
vorher=$(stand); sleep 2
"$adb" shell appops set de.simpleagent REQUEST_INSTALL_PACKAGES allow
"$adb" logcat -c
timeout 400 "$adb" shell am instrument -w -r -e class de.simpleagent.UpdateTest de.simpleagent.test/androidx.test.runner.AndroidJUnitRunner | tee update.log || true
sleep 10; "$adb" logcat -d > logcat2.txt; nachher=$(stand)
echo "Update: vorher $vorher, nachher $nachher"; grep "Testserver: ab" logcat2.txt || true
fehler() { echo "UPDATE-TEST: $1"; grep -E "SimpleAgent|AndroidRuntime|PackageInstaller|PackageManager" logcat2.txt | tail -80; exit 1; }
[ "$vorher" != "$nachher" ] || fehler "Die App wurde nicht ersetzt"
grep -qE "Testserver: ab [1-9]" logcat2.txt || fehler "Der Download wurde nicht fortgesetzt"
! grep -q "FATAL EXCEPTION" logcat2.txt || fehler "Absturz"
"$adb" emu kill || true
[ "$schlecht" = 0 ]

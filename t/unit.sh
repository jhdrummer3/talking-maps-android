#!/usr/bin/env bash
# Run t/unit/CoreTest.java on a connected phone or the virtual phone, with
# the phone's own Java. Build the app first. Usage, inside nix-shell sdk.nix:
#   ANDROID_SERIAL=emulator-5554 t/unit.sh
set -euo pipefail
cd "$(dirname "$0")/.."
BT=$ANDROID_HOME/build-tools/35.0.0
JAR=$ANDROID_HOME/platforms/android-35/android.jar
rm -rf build/unit && mkdir -p build/unit/classes build/unit/dex
javac -nowarn --release 8 -encoding UTF-8 -classpath "$JAR:build/classes" -d build/unit/classes \
  $(find t/unit -name '*.java')
"$BT/d8" --min-api 26 --lib "$JAR" --output build/unit/dex \
  $(find build/classes build/unit/classes -name '*.class')
adb push build/unit/dex/classes.dex /data/local/tmp/tm-unit.dex >/dev/null
adb shell CLASSPATH=/data/local/tmp/tm-unit.dex app_process / io.github.jhdrummer3.talkingmaps.CoreTest

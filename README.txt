Talking Maps for Android
========================

TalkingMaps.apk, on this desktop, is Talking Maps for Android phones,
such as Google Pixel and Samsung Galaxy. It needs Android 8 or newer.
It is made for TalkBack: every button, box and switch is labeled,
screens are divided by headings, and results like the weather and
directions are one line each, so swiping right reads the next line.

Putting it on your phone
1. Copy TalkingMaps.apk to the phone: by USB cable or Google Drive.
   Don't email it: Gmail blocks APK files, and the phone then says
   there is a problem with the file. Or plug the phone in with USB
   debugging on and run: adb install -r TalkingMaps.apk
2. On the phone, open the file (for example from the Files app or the
   email attachment).
3. Android asks to allow installing apps from that app. Choose
   Settings, turn on "Allow from this source", then go back.
4. Choose Install. Google Play Protect may warn that it doesn't know
   this app. Choose "More details", then "Install anyway".
5. Open Talking Maps. The help reads first. Allow notifications and
   location when asked.

What it does (the same as Talking Maps on Sona)
- Places: save places by address, city and state, zip code, or the
  phone's own location (GPS).
- Weather: now, the rain outlook, the next 12 hours and 7 days.
- Alerts: severe weather, rain starting or coming soon, nice sunny
  days, and traffic on routes you watch. They come as notifications
  and are spoken aloud by the phone's voice. Checks run in the
  background, every 15 minutes or as you choose.
- Explore the map: move north, south, east and west, and hear what's
  there.
- Nearby: places nearest first, with distance and direction. Type a
  name such as Dunkin to find the nearest ones.
- Directions: driving, walking, bicycling, bus and train (with a
  Google key), and a flying estimate with nearby airports.

New on the phone
- Use where I am now: uses the phone's GPS.
- Start navigation in Google Maps: hands a trip to Google Maps for
  spoken turn-by-turn navigation while you travel.
- Call a place straight from the Nearby list.

A Google key is optional. Without one, it uses free services
(OpenStreetMap, Open-Meteo and the US National Weather Service).

Tested on a virtual Pixel 7 with Android 15: saving a place by GPS,
weather, alerts and a notification, nearby search, directions,
flying, exploring the map and settings. Not yet tried on a real
phone or with TalkBack speaking.

Building it (on Sona or any NixOS computer)
  nix-shell sdk.nix --run ./build.sh
This makes build/TalkingMaps.apk. It is signed with release.keystore,
which is not in this repository on purpose. Keep it safe: phones only
accept updates signed with the same key. Raise VERSION_CODE for each
new version, for example:
  VERSION_CODE=2 VERSION_NAME=1.1 nix-shell sdk.nix --run ./build.sh

Testing on a virtual phone: nix-shell emu.nix gives an Android 15
emulator. t/ui.py reads and taps the screen through adb.

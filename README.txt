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
- Alerts: severe weather, rain or snow starting or coming soon, nice
  sunny days, traffic on routes you watch, and when to leave for trips
  you plan. They come as notifications
  and are spoken aloud by the phone's voice. Checks run in the
  background, every 15 minutes or as you choose.
- Explore the map: move north, south, east and west, and hear what's
  there.
- Nearby: places nearest first, with distance and direction. Type a
  name such as Dunkin to find the nearest ones.
- Directions: driving, walking, bicycling, bus and train (with a
  Google key), and a flying estimate with nearby airports.

New in version 1.2 (December 2026): sound effects
- Short sounds tell you what happened before the voice does: a soft
  tick when a search starts, a rising chime when something is found,
  one low note when nothing is, a falling buzz for an error, three
  rising notes when a place is saved, two falling notes when something
  is removed, and a ding-ding when directions are ready.
- Explore the map: each move is a footstep, heard in your right ear
  for east and your left ear for west, higher for north and lower for
  south. Zooming sweeps up or down; a dull thud means you can't go
  further.
- Alerts have their own sounds: a pulsing siren for severe weather,
  water drops for rain or snow, a bright chime for a nice day, horn
  honks for traffic, and four rising notes when it's time to leave.
- The sounds play alongside TalkBack's speech, not instead of it.
- Settings, Sound effects: turn them off, choose Quiet, Medium or
  Loud, and "Hear every sound" plays each one with what it means.

New in version 1.1 (December 2026), the same as Talking Maps 1.1 on Sona
- Trips like the Waze app: Arrive by (type 5:30 PM, tomorrow 8 AM or
  Friday 9 AM, and hear when to leave), Remind me when to leave (a
  reminder 10 minutes before, and another when it's time), Route
  choice when there's more than one way, Avoid tolls, highways or
  ferries (Google key), and Share trip.
- What's ahead: sharp curves, railroad crossings, speed cameras, speed
  bumps and toll booths, each under the step where it is. With a
  Google key also traffic jams and what the tolls cost.
- Gas prices in the Nearby list of gas stations (Google key).
- Phone numbers and opening hours are read with each nearby place.
- Fixes from the Sona version: snow is no longer called rain; times
  for a place in another time zone are on that place's clock and say
  so; a failed check says it failed instead of "no alerts"; a weather
  outage can't hide a severe weather alert; an alert isn't told twice;
  saving a place never drops another one with the same name;
  roundabouts read properly; directions say where they start; the
  weather screen keeps your place when it updates.

New on the phone
- Use where I am now: uses the phone's GPS.
- Start navigation in Google Maps: hands a trip to Google Maps for
  spoken turn-by-turn navigation while you travel.
- Call a place straight from the Nearby list.

A Google key is optional. Without one, it uses free services
(OpenStreetMap, Open-Meteo and the US National Weather Service).

Version 1.0 was tested on a virtual Pixel 7 with Android 15: saving a
place by GPS, weather, alerts and a notification, nearby search,
directions, flying, exploring the map and settings. Version 1.1 test
notes are in the GitHub release.

Building it (on Sona or any NixOS computer)
  nix-shell sdk.nix --run ./build.sh
This makes build/TalkingMaps.apk. It is signed with release.keystore,
which is not in this repository on purpose. Keep it safe: phones only
accept updates signed with the same key. Raise VERSION_CODE for each
new version, for example:
  VERSION_CODE=3 VERSION_NAME=1.2 nix-shell sdk.nix --run ./build.sh

Testing on a virtual phone: nix-shell emu.nix gives an Android 15
emulator. t/ui.py reads and taps the screen through adb. t/unit.sh
checks the plain logic (reading typed times, rain or snow, roundabouts,
time zones, curves) on the phone's own Java.

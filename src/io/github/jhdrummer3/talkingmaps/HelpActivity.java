// Talking Maps for Android: the help, written for TalkBack.
//
// Copyright (C) 2026 Josh. GPL-3.0-or-later.

package io.github.jhdrummer3.talkingmaps;

import android.Manifest;
import android.content.pm.PackageManager;
import android.os.Build;

import java.util.Arrays;

public class HelpActivity extends Screen {
    static final String[] HELP = {
        "Getting around:",
        "Talking Maps is made for TalkBack. Swipe right and left to move through each screen, and double tap to choose. "
            + "Headings divide each screen, so you can jump between them with TalkBack's reading controls. "
            + "Results such as the weather or directions are one line each, so swipe right to hear the next one.",
        "The first screen has the Location choice box, to switch between your saved places, a short weather summary, "
            + "and a button for each section. Use TalkBack's back gesture, or the Navigate up button, to come back.",
        "Getting started:",
        "Open Places. Type your address, a city and state, or a zip code, and choose Find. Or choose Use where I am now. "
            + "Double tap the right address in the list, choose Save this place, and give it a name such as Home. "
            + "Then the weather fills in.",
        "Weather:",
        "The weather now, the rain outlook, the next 12 hours and 7 days.",
        "Alerts:",
        "Weather alerts for this place, and your recent notifications. Talking Maps checks every saved place in the "
            + "background, every 15 minutes or as you choose in Settings. It tells you about severe weather, rain "
            + "or snow starting or coming soon, nice sunny days, traffic on routes you watch, and when to leave "
            + "for trips you plan. It tells you with a notification, and by speaking aloud with the phone's voice. "
            + "Turn either off in Settings. If a check fails, Alerts says so, and Talking Maps tells you when "
            + "checks have been failing for half an hour.",
        "Explore the map:",
        "Move north, south, east and west, and Talking Maps says how far you went and what's there. Zoom in for smaller "
            + "moves, zoom out for bigger ones. Find places near here looks around the spot you've moved to.",
        "Nearby:",
        "Pick a kind of place, or type a name such as Dunkin or Krispy Kreme, then choose Find. The list is nearest first, "
            + "with the distance and direction, and the phone number and opening hours when they're known. "
            + "With a Google key, gas stations include their prices. Double tap a place for directions, "
            + "navigation in Google Maps, calling it, or saving it.",
        "Directions:",
        "Type where to go, pick how to travel, then choose Get directions. Directions to the nearest one with this name "
            + "finds the nearest place with that name, such as the nearest Dunkin. For a city far away, choose Flying "
            + "to hear the straight-line distance, the nearest airports and about how long the flight takes. "
            + "Start navigation in Google Maps hands the trip to Google Maps for spoken turn-by-turn navigation as you go. "
            + "Watch this route sends traffic alerts when the drive is slower than usual (needs a Google key).",
        "Trips, like the Waze app:",
        "Arrive by: type when you want to get there, such as 5:30 PM, tomorrow 8 AM or Friday 9 AM. The directions "
            + "then say when to leave, with 5 minutes to spare. Leave it empty to go now; the directions say when "
            + "you'll get there.",
        "Remind me when to leave: after directions with an Arrive by time, this plans the trip. You hear a reminder "
            + "10 minutes before it's time to leave, and again when it is. With a Google key, the leaving time is "
            + "checked against traffic ahead of time. Planned trips are listed at the bottom of Directions; double tap "
            + "one to cancel it.",
        "Route choice: when there's more than one way to go, pick one here. Each choice says how long it takes, how "
            + "far it is, the main roads, and any tolls.",
        "Avoid tolls, Avoid highways, Avoid ferries: for driving. These need a Google key; the free directions can't "
            + "avoid them.",
        "What's ahead: the directions list sharp curves, railroad crossings, speed cameras, speed bumps and toll "
            + "booths, each under the step where it is. With a Google key they also list traffic jams and slow "
            + "traffic, and what the tolls cost. Crossings, cameras and bumps come from OpenStreetMap, are looked up "
            + "a few seconds after the directions appear, and only for trips under 150 miles.",
        "Share trip: sends where you're going, when you'll get there and a map link, by text message, email or any "
            + "app you choose.",
        "Sound effects:",
        "Short sounds tell you what happened before the voice does: a soft tick when a search starts, a rising "
            + "chime when something is found, one low note when nothing is, and a falling buzz when something goes "
            + "wrong. Three rising notes mean a place is saved, two falling notes that something is removed, and a "
            + "ding-ding that directions are ready.",
        "On Explore the map, each move is a footstep: east is heard in your right ear and west in your left, north "
            + "is higher and south lower. A sweep up or down means you zoomed in or out, and a dull thud that you "
            + "can't go further.",
        "Alerts have their own sounds: a pulsing siren for severe weather, water drops for rain or snow, a bright "
            + "chime for a nice day, horn honks for traffic, and four rising notes when it's time to leave.",
        "In Settings, under Sound effects, turn them off or choose Quiet, Medium or Loud. Hear every sound plays "
            + "each one with what it means.",
        "Where the information comes from:",
        "Without a Google key: OpenStreetMap, Open-Meteo weather, and US National Weather Service alerts. "
            + "With a Google key, added in Settings: Google's maps, places, directions and weather. "
            + "Flight times are estimates from the distance, not real flight schedules. Always check signs and the road "
            + "around you; directions can be wrong.",
    };

    @Override
    String title() {
        return "Help";
    }

    @Override
    void build() {
        if (getIntent().getBooleanExtra("first", false)) {
            heading("Welcome to Talking Maps");
            text("Weather, maps, places nearby, directions and alerts, made to work with TalkBack.");
        }
        lines(group(), Arrays.asList(HELP));
        button("Done", this::finish);
        if (getIntent().getBooleanExtra("first", false) && Build.VERSION.SDK_INT >= 33
            && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 9);
        }
    }
}

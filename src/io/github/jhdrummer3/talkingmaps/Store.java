// Talking Maps for Android: your settings, saved places and watched
// routes, and what it has already told you about. Kept in the app's own
// private storage on the phone.
//
// Copyright (C) 2026 Josh. GPL-3.0-or-later.

package io.github.jhdrummer3.talkingmaps;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

final class Store {
    private Store() { }

    static JSONObject defaults() {
        return Core.o("google_key", "", "metric", false, "check_minutes", 15,
            "alert_severe", true, "alert_rain", true, "alert_sunny", true, "alert_traffic", true,
            "nice_min_f", 65, "nice_max_f", 85, "traffic_minutes", 10,
            "speak_alerts", true, "notify", true, "keep_watching", true, "help_at_start", false,
            "places", new JSONArray(), "current", 0, "routes", new JSONArray(),
            "avoid_tolls", false, "avoid_highways", false, "avoid_ferries", false,
            "sounds", true, "sound_volume", 1);
    }

    private static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences("talking-maps", Context.MODE_PRIVATE);
    }

    private static JSONObject read(Context c, String name) {
        try {
            return new JSONObject(prefs(c).getString(name, "{}"));
        } catch (JSONException e) {
            return new JSONObject();
        }
    }

    static synchronized JSONObject settings(Context c) {
        JSONObject s = defaults();
        JSONObject saved = read(c, "settings");
        for (Iterator<String> it = saved.keys(); it.hasNext(); ) {
            String k = it.next();
            Core.put(s, k, saved.opt(k));
        }
        return s;
    }

    static synchronized void save(Context c, JSONObject settings) {
        prefs(c).edit().putString("settings", settings.toString()).apply();
    }

    static synchronized JSONObject state(Context c) {
        JSONObject st = read(c, "state");
        for (String k : new String[]{"seen_alerts", "rain", "sunny", "traffic", "trips_told"})
            if (!st.has(k)) Core.put(st, k, new JSONObject());
        if (!st.has("history")) Core.put(st, "history", new JSONArray());
        return st;
    }

    static synchronized void saveState(Context c, JSONObject st) {
        JSONArray h = st.optJSONArray("history");
        if (h != null && h.length() > 200) {
            JSONArray keep = new JSONArray();
            for (int i = h.length() - 200; i < h.length(); i++) keep.put(h.opt(i));
            Core.put(st, "history", keep);
        }
        prefs(c).edit().putString("state", st.toString()).apply();
    }

    /** Planned trips, soonest first. They are kept apart from the settings,
     *  so that a screen saving its settings can't undo a change the trip
     *  reminders made in the meantime. */
    static synchronized JSONArray trips(Context c) {
        try {
            return new JSONArray(prefs(c).getString("trips", "[]"));
        } catch (JSONException e) {
            return new JSONArray();
        }
    }

    static synchronized void saveTrips(Context c, JSONArray trips) {
        prefs(c).edit().putString("trips", trips.toString()).apply();
    }

    /** Change one setting, without touching the others. */
    static synchronized void set(Context c, JSONObject s, String key, Object value) {
        Core.put(s, key, value);
        JSONObject fresh = settings(c);
        Core.put(fresh, key, value);
        save(c, fresh);
    }

    static List<JSONObject> places(JSONObject s) {
        return Core.list(s.optJSONArray("places"));
    }

    /** The place chosen at the top of the main screen, or null. */
    static JSONObject current(JSONObject s) {
        List<JSONObject> p = places(s);
        if (p.isEmpty()) return null;
        int i = s.optInt("current", 0);
        return p.get(i >= 0 && i < p.size() ? i : 0);
    }

    private static boolean named(List<JSONObject> places, String name) {
        for (JSONObject x : places) if (Core.str(x, "name").equalsIgnoreCase(name)) return true;
        return false;
    }

    /** Save a place and make it the chosen one. Returns the name it was
     *  saved under. A different place may already have the name asked for:
     *  then this one gets a number after it, such as "Springfield 2".
     *  Saving a place must never drop another one unasked. Saving the
     *  same spot again under its own name just saves it again. */
    static String addPlace(Context c, JSONObject s, String name, JSONObject f) {
        JSONObject p = Core.o("name", name, "address", Core.str(f, "address"),
            "lat", f.optDouble("lat"), "lon", f.optDouble("lon"), "city", Core.str(f, "city"),
            "state", Core.str(f, "state"), "zip", Core.str(f, "zip"), "country", Core.str(f, "country"));
        List<JSONObject> places = places(s);
        for (JSONObject x : places) {
            if (Core.str(x, "name").equalsIgnoreCase(name) && !Core.placeKey(x).equals(Core.placeKey(p))) {
                int n = 2;
                while (named(places, name + " " + n)) n++;
                Core.put(p, "name", name + " " + n);
                break;
            }
        }
        String used = Core.str(p, "name");
        JSONArray keep = new JSONArray();
        for (JSONObject o : places) if (!Core.str(o, "name").equalsIgnoreCase(used)) keep.put(o);
        keep.put(p);
        Core.put(s, "places", keep, "current", keep.length() - 1);
        save(c, s);
        return used;
    }

    /** Remove a place. The chosen place stays chosen, unless it is the one
     *  removed: then the first place takes over. */
    static void removePlace(Context c, JSONObject s, int index) {
        JSONArray old = s.optJSONArray("places");
        int cur = s.optInt("current", 0);
        JSONArray keep = new JSONArray();
        for (int i = 0; i < old.length(); i++) if (i != index) keep.put(old.opt(i));
        int now = cur == index ? 0 : cur > index ? cur - 1 : cur;
        Core.put(s, "places", keep, "current", Math.max(0, Math.min(now, keep.length() - 1)));
        save(c, s);
    }

    static void history(Context c, String title, String body) {
        JSONObject st = state(c);
        String when = java.time.LocalDateTime.now().format(
            java.time.format.DateTimeFormatter.ofPattern("EEEE h:mm a", java.util.Locale.US));
        try {
            st.getJSONArray("history").put(Core.o("when", when, "title", title, "body", body));
        } catch (JSONException ignored) { }
        saveState(c, st);
    }
}

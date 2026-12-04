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
            "places", new JSONArray(), "current", 0, "routes", new JSONArray());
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
        for (String k : new String[]{"seen_alerts", "rain", "sunny", "traffic"})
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

    static void addPlace(Context c, JSONObject s, String name, JSONObject f) {
        JSONObject p = Core.o("name", name, "address", Core.str(f, "address"),
            "lat", f.optDouble("lat"), "lon", f.optDouble("lon"), "city", Core.str(f, "city"),
            "state", Core.str(f, "state"), "zip", Core.str(f, "zip"), "country", Core.str(f, "country"));
        JSONArray old = s.optJSONArray("places");
        JSONArray keep = new JSONArray();
        if (old != null) for (int i = 0; i < old.length(); i++) {
            JSONObject o = old.optJSONObject(i);
            if (!Core.str(o, "name").equalsIgnoreCase(name)) keep.put(o);
        }
        keep.put(p);
        Core.put(s, "places", keep, "current", keep.length() - 1);
        save(c, s);
    }

    static void removePlace(Context c, JSONObject s, int index) {
        JSONArray old = s.optJSONArray("places");
        JSONArray keep = new JSONArray();
        for (int i = 0; i < old.length(); i++) if (i != index) keep.put(old.opt(i));
        Core.put(s, "places", keep, "current", 0);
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

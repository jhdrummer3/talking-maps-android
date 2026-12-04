// Talking Maps for Android: the first screen. The place you're looking
// at, a short weather summary, and a button for each section.
//
// Copyright (C) 2026 Josh. GPL-3.0-or-later.

package io.github.jhdrummer3.talkingmaps;

import android.Manifest;
import android.content.Intent;
import android.view.View;
import android.widget.AdapterView;
import android.widget.Spinner;
import android.widget.TextView;

import org.json.JSONObject;

import java.util.List;

public class MainActivity extends Screen {
    private Spinner loc;
    private TextView summary;
    private boolean filling;

    @Override
    String title() {
        return "Talking Maps";
    }

    @Override
    boolean isMain() {
        return true;
    }

    @Override
    void build() {
        loc = spinner("Location", new String[]{}, 0);
        loc.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int pos, long id) {
                if (filling || pos == s.optInt("current")) return;
                Core.put(s, "current", pos);
                Store.save(MainActivity.this, s);
                refresh(false);
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) { }
        });
        summary = text("");
        button("Refresh", () -> refresh(true));
        heading("Sections");
        go("Weather", WeatherActivity.class);
        go("Alerts", AlertsActivity.class);
        go("Explore the map", ExploreActivity.class);
        go("Nearby", NearbyActivity.class);
        go("Directions", DirectionsActivity.class);
        go("Places", PlacesActivity.class);
        go("Settings", SettingsActivity.class);
        go("Help", HelpActivity.class);

        Checker.channels(this);
        JSONObject st = Store.state(this);
        if (!st.optBoolean("seen_help") || s.optBoolean("help_at_start")) {
            Core.put(st, "seen_help", true);
            Store.saveState(this, st);
            startActivity(new Intent(this, HelpActivity.class).putExtra("first", true));
        } else if (android.os.Build.VERSION.SDK_INT >= 33
            && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED
            && !st.optBoolean("asked_notify")) {
            Core.put(st, "asked_notify", true);
            Store.saveState(this, st);
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 9);
        }
    }

    private void go(String label, Class<?> screen) {
        button(label, () -> startActivity(new Intent(this, screen)));
    }

    @Override
    protected void onResume() {
        super.onResume();
        s = Store.settings(this);
        filling = true;
        List<JSONObject> places = Store.places(s);
        String[] names = new String[places.size()];
        for (int i = 0; i < names.length; i++) names[i] = Core.str(places.get(i), "name");
        android.widget.ArrayAdapter<String> ad = new android.widget.ArrayAdapter<>(this, android.R.layout.simple_spinner_item, names);
        ad.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        loc.setAdapter(ad);
        if (names.length > 0) loc.setSelection(Math.min(s.optInt("current"), names.length - 1));
        loc.post(() -> filling = false);
        Checker.schedule(this);
        refresh(false);
    }

    @SuppressWarnings("unchecked")
    private void refresh(boolean always) {
        JSONObject p = place();
        if (p == null) {
            summary.setText("No place saved yet. Open Places to save your home or anywhere else, "
                + "by typing an address or using where you are now.");
            return;
        }
        Object[] c = cached(p);
        if (c != null) summary.setText(Core.weatherSummary(s, p, (JSONObject) c[0], (List<JSONObject>) c[1]));
        if (!always && c != null && System.currentTimeMillis() / 1000 - (Long) c[2] < 600) return;
        if (c == null) summary.setText("Getting the weather for " + Core.str(p, "name") + "...");
        if (always) say("Getting the weather...");
        loadWeather(p, (got, err) -> {
            if (err != null) {
                say("Couldn't get the weather. " + Core.why(err));
                return;
            }
            String text = Core.weatherSummary(s, p, (JSONObject) got[0], (List<JSONObject>) got[1]);
            summary.setText(text);
            if (always) say(text);
        });
    }
}

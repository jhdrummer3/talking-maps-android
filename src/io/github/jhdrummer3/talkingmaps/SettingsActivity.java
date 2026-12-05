// Talking Maps for Android: units, the kinds of alerts, how you're told,
// and the optional Google key.
//
// Copyright (C) 2026 Josh. GPL-3.0-or-later.

package io.github.jhdrummer3.talkingmaps;

import android.widget.AdapterView;
import android.widget.EditText;
import android.widget.Spinner;
import android.view.View;

public class SettingsActivity extends Screen {
    private EditText key;
    private static final int[] MINUTES = {15, 30, 60, 120};

    @Override
    String title() {
        return "Settings";
    }

    @Override
    void build() {
        heading("Units");
        toggle("Metric units: Celsius and kilometers", "metric");
        heading("Alerts");
        toggle("Severe weather alerts", "alert_severe");
        toggle("Rain or snow starting or coming soon", "alert_rain");
        toggle("Nice sunny days", "alert_sunny");
        toggle("Traffic on watched routes (needs a Google key)", "alert_traffic");
        toggle("Keep watching in the background", "keep_watching");
        int cur = 0;
        for (int i = 0; i < MINUTES.length; i++) if (MINUTES[i] == s.optInt("check_minutes", 15)) cur = i;
        String[] labels = {"Every 15 minutes", "Every 30 minutes", "Every hour", "Every 2 hours"};
        Spinner every = spinner("How often to check", labels, cur);
        every.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int pos, long id) {
                if (s.optInt("check_minutes", 15) == MINUTES[pos]) return;
                Core.put(s, "check_minutes", MINUTES[pos]);
                Store.save(SettingsActivity.this, s);
                Checker.schedule(SettingsActivity.this);
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) { }
        });
        EditText lo = field("A nice day is at least this warm, in Fahrenheit", "65", true, null);
        lo.setText(String.valueOf(s.optInt("nice_min_f", 65)));
        EditText hi = field("And at most this warm, in Fahrenheit", "85", true, null);
        hi.setText(String.valueOf(s.optInt("nice_max_f", 85)));
        EditText tm = field("Tell me about traffic this many minutes slower than usual", "10", true, null);
        tm.setText(String.valueOf(s.optInt("traffic_minutes", 10)));
        button("Save these numbers", () -> {
            try {
                Core.put(s, "nice_min_f", Integer.parseInt(lo.getText().toString().trim()),
                    "nice_max_f", Integer.parseInt(hi.getText().toString().trim()),
                    "traffic_minutes", Integer.parseInt(tm.getText().toString().trim()));
                Store.save(this, s);
                say("Saved.");
            } catch (NumberFormatException e) {
                say("Type whole numbers only.");
            }
        });
        heading("How you're told");
        toggle("Notifications", "notify");
        toggle("Speak alerts aloud with the phone's voice", "speak_alerts");
        toggle("Show the help every time Talking Maps opens", "help_at_start");
        button("Notification settings for Talking Maps", () -> startActivity(
            new android.content.Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, getPackageName())));
        heading("Google key (optional)");
        text("Without a key, Talking Maps uses free services: OpenStreetMap, Open-Meteo and the "
            + "US National Weather Service. A Google Maps Platform key adds bus and train directions, "
            + "traffic, tolls and their prices, avoiding tolls, highways or ferries, gas prices, "
            + "and Google's places and weather. Google charges past its free monthly amount.");
        key = field("Google API key", "Paste your key here", false, null);
        key.setText(Core.key(s));
        button("Save and test the key", this::saveKey);
    }

    private void saveKey() {
        // A key has no blanks or line breaks in it; a pasted one can.
        String k = key.getText().toString().replaceAll("\\s+", "");
        key.setText(k);
        Store.set(this, s, "google_key", k);
        if (k.isEmpty()) {
            say("Key removed. Talking Maps will use the free services.");
            return;
        }
        say("Saved. Testing the key...");
        run(() -> Core.googleGeocode(k, "1600 Pennsylvania Avenue, Washington DC", 0, 0), (res, err) -> {
            if (err != null) say("The key was saved, but Google said no: " + Core.why(err));
            else say("The key works.");
        });
    }
}

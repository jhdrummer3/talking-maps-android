// Talking Maps for Android: the weather now, the rain outlook, the next
// 12 hours and 7 days, one line each.
//
// Copyright (C) 2026 Josh. GPL-3.0-or-later.

package io.github.jhdrummer3.talkingmaps;

import android.widget.LinearLayout;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

public class WeatherActivity extends Screen {
    private LinearLayout out;

    @Override
    String title() {
        return "Weather";
    }

    @Override
    void build() {
        button("Refresh", () -> load(true));
        out = group();
        load(false);
    }

    @SuppressWarnings("unchecked")
    private void load(boolean always) {
        JSONObject p = place();
        if (p == null) {
            List<String> l = new ArrayList<>();
            l.add("No place saved yet. Go back and open Places to save one.");
            lines(out, l);
            return;
        }
        Object[] c = cached(p);
        if (c != null && !always) {
            lines(out, Core.weatherLines(s, p, (JSONObject) c[0], (List<JSONObject>) c[1]));
            focusFirst(out);
            if (System.currentTimeMillis() / 1000 - (Long) c[2] < 600) return;
        }
        say("Getting the weather for " + Core.str(p, "name") + "...");
        loadWeather(p, (got, err) -> {
            if (err != null) {
                say("Couldn't get the weather. " + Core.why(err));
                return;
            }
            lines(out, Core.weatherLines(s, p, (JSONObject) got[0], (List<JSONObject>) got[1]));
            say("Weather updated.");
            focusFirst(out);
        });
    }
}

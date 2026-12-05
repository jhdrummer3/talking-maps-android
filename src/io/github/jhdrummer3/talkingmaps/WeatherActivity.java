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

    private void load(boolean always) {
        JSONObject p = place();
        if (p == null) {
            List<String> l = new ArrayList<>();
            l.add("No place saved yet. Go back and open Places to save one.");
            lines(out, l);
            return;
        }
        Core.Weather c = cached(p);
        boolean shown = c != null && c.weather != null;
        if (shown) {
            lines(out, Core.weatherLines(s, p, c));
            if (!always) focusFirst(out);
            if (!always && fresh(c)) return;
        } else {
            List<String> l = new ArrayList<>();
            l.add("Getting the weather for " + Core.str(p, "name") + "...");
            lines(out, l);
        }
        say("Getting the weather for " + Core.str(p, "name") + "...", Sounds.WORKING);
        loadWeather(p, got -> {
            if (got.weather == null) {
                List<String> l = new ArrayList<>();
                l.add("Couldn't get the weather for " + Core.str(p, "name") + ". " + got.weatherError);
                lines(out, l);
                say(l.get(0));
                return;
            }
            // The lines are written over in place, so someone already
            // reading them keeps their spot.
            lines(out, Core.weatherLines(s, p, got));
            say(got.weatherError.isEmpty() ? "Weather updated." : "Couldn't update the weather. " + got.weatherError,
                got.weatherError.isEmpty() ? Sounds.DONE : Sounds.ERROR);
            if (!shown || always) focusFirst(out);
        });
    }
}

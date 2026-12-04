// Talking Maps for Android: weather alerts for this place, and the
// recent notifications Talking Maps has given you.
//
// Copyright (C) 2026 Josh. GPL-3.0-or-later.

package io.github.jhdrummer3.talkingmaps;

import android.widget.LinearLayout;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

public class AlertsActivity extends Screen {
    private LinearLayout alerts, history;

    @Override
    String title() {
        return "Alerts";
    }

    @Override
    void build() {
        heading("Weather alerts for this place");
        alerts = group();
        heading("Recent notifications, newest first");
        history = group();
        button("Check all places now", this::checkNow);
        button("Clear history", () -> {
            JSONObject st = Store.state(this);
            Core.put(st, "history", new JSONArray());
            Store.saveState(this, st);
            showHistory();
            say("History cleared.");
        });
        load();
        showHistory();
    }

    @SuppressWarnings("unchecked")
    private void load() {
        JSONObject p = place();
        List<String> l = new ArrayList<>();
        if (p == null) {
            l.add("No place saved yet.");
            lines(alerts, l);
            return;
        }
        l.add("Getting alerts for " + Core.str(p, "name") + "...");
        lines(alerts, l);
        run(() -> Core.getAlerts(s, p), (got, err) -> {
            if (err != null) {
                List<String> e = new ArrayList<>();
                e.add("Couldn't get weather alerts. " + Core.why(err));
                lines(alerts, e);
                return;
            }
            lines(alerts, Core.alertLines(s, p, got));
            focusFirst(alerts);
        });
    }

    private void showHistory() {
        JSONArray h = Store.state(this).optJSONArray("history");
        List<String> l = new ArrayList<>();
        if (h == null || h.length() == 0) {
            l.add("No notifications yet. Talking Maps tells you about severe weather, rain, "
                + "sunny days and traffic for your saved places.");
        } else {
            for (int i = h.length() - 1; i >= 0; i--) {
                JSONObject e = h.optJSONObject(i);
                l.add(Core.str(e, "when") + ": " + Core.str(e, "title") + ". " + Core.str(e, "body"));
            }
        }
        lines(history, l);
    }

    private void checkNow() {
        say("Checking every place...");
        run(() -> Checker.checkAll(getApplicationContext()), (told, err) -> {
            if (err != null) say("Checking failed: " + Core.why(err));
            else if (told < 0) say("A check is already running. Try again in a minute.");
            else say("Checked every place. " + told + " new alert" + (told == 1 ? "" : "s") + ".");
            load();
            showHistory();
        });
    }
}

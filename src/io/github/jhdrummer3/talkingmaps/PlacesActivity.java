// Talking Maps for Android: find places and save them. Each saved place
// gets weather, rain, sunny day and severe weather alerts.
//
// Copyright (C) 2026 Josh. GPL-3.0-or-later.

package io.github.jhdrummer3.talkingmaps;

import android.content.Intent;
import android.widget.EditText;
import android.widget.LinearLayout;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

public class PlacesActivity extends Screen {
    private EditText find;
    private LinearLayout found, saved;
    private List<JSONObject> results = new ArrayList<>();

    @Override
    String title() {
        return "Places";
    }

    @Override
    void build() {
        heading("Find a place");
        find = field("Address, city and state, or zip code", "For example 12 Main Street, Springfield IL", false, this::search);
        button("Find", this::search);
        button("Use where I am now", () -> whereAmI(p -> {
            results = new ArrayList<>();
            results.add(p);
            showFound();
            say("Found you: " + Core.str(p, "address") + ". " + Core.str(p, "how"), Sounds.DONE);
        }));
        found = group();
        heading("Saved places");
        saved = group();
        showSaved();
    }

    private void search() {
        String q = find.getText().toString().trim();
        if (q.isEmpty()) {
            say("Type an address, a city and state, or a zip code first.");
            return;
        }
        say("Looking for " + q + "...", Sounds.WORKING);
        run(() -> Core.geocode(s, q), (got, err) -> {
            if (err != null) {
                say(Core.why(err), Sounds.ERROR);
                return;
            }
            results = got;
            showFound();
            say(got.isEmpty() ? "Nothing found for " + q + ". Try adding the city and state."
                : got.size() + " found. Pick one to save it.", got.isEmpty() ? Sounds.NONE : Sounds.DONE);
        });
    }

    private String foundLine(JSONObject f) {
        List<String> bits = new ArrayList<>();
        bits.add(Core.str(f, "address"));
        String full = Core.str(f, "full");
        if (!full.isEmpty() && !full.startsWith(Core.str(f, "address"))) bits.add(full);
        return Core.join(". ", bits);
    }

    private void showFound() {
        List<String> l = new ArrayList<>();
        for (JSONObject f : results) l.add(foundLine(f));
        rows(found, l, "Nothing found yet.", i -> {
            JSONObject f = results.get(i);
            choose(Core.str(f, "address"), new String[]{"Save this place", "Directions to here", "Open in Google Maps"}, which -> {
                if (which == 0) savePlace(f);
                else if (which == 1) startActivity(new Intent(this, DirectionsActivity.class).putExtra("to", f.toString()));
                else openInMaps(f.optDouble("lat"), f.optDouble("lon"), Core.str(f, "address"), null);
            });
        });
        focusFirst(found);
    }

    private void savePlace(JSONObject f) {
        String start = Store.places(s).isEmpty() ? "Home" : "";
        ask("Name for this place", "A name, such as Home or Work", start, name -> {
            if (name.isEmpty()) name = Core.str(f, "address");
            String used = Store.addPlace(this, s, name, f);
            Checker.schedule(this);
            showSaved();
            say("Saved " + used + "."
                + (used.equals(name) ? "" : " " + name + " is already a saved place, so this one is called " + used + ".")
                + " It's now the place you're looking at, and it will get weather alerts.", Sounds.SAVED);
        });
    }

    private void showSaved() {
        List<JSONObject> places = Store.places(s);
        JSONObject cur = place();
        List<String> l = new ArrayList<>();
        for (JSONObject p : places)
            l.add(Core.str(p, "name") + ", " + Core.str(p, "address") + (p == cur ? ". Chosen now" : ""));
        rows(saved, l, "No saved places yet.", i -> {
            JSONObject p = places.get(i);
            choose(Core.str(p, "name"), new String[]{"Look at this place", "Rename", "Remove"}, which -> {
                if (which == 0) {
                    Core.put(s, "current", i);
                    Store.save(this, s);
                    showSaved();
                    say("Now looking at " + Core.str(p, "name") + ".");
                } else if (which == 1) {
                    ask("New name", "A name, such as Home or Work", Core.str(p, "name"), name -> {
                        if (name.isEmpty()) return;
                        Core.put(p, "name", name);
                        Store.save(this, s);
                        showSaved();
                        say("Renamed to " + name + ".");
                    });
                } else {
                    boolean wasChosen = p == place();
                    Store.removePlace(this, s, i);
                    Checker.schedule(this);
                    showSaved();
                    JSONObject now = place();
                    // When the chosen place is the one removed, say which
                    // place is chosen now.
                    say("Removed " + Core.str(p, "name") + "."
                        + (wasChosen && now != null ? " " + Core.str(now, "name") + " is the place you're looking at now." : ""), Sounds.REMOVED);
                }
            });
        });
    }
}

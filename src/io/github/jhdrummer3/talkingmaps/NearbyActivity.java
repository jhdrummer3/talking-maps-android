// Talking Maps for Android: places nearby, nearest first, with the
// distance and direction. Pick a kind of place, or type a name such as
// Dunkin or Krispy Kreme.
//
// Copyright (C) 2026 Josh. GPL-3.0-or-later.

package io.github.jhdrummer3.talkingmaps;

import android.content.Intent;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Spinner;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

public class NearbyActivity extends Screen {
    private Spinner from, kind, radius;
    private EditText name;
    private LinearLayout out;
    private List<JSONObject> near = new ArrayList<>();
    private JSONObject center;   // set when coming from Explore the map
    private int searches = 0;    // counts the searches; the newest one counts

    @Override
    String title() {
        return "Nearby";
    }

    @Override
    void build() {
        String c = getIntent().getStringExtra("center");
        if (c != null) {
            try {
                center = new JSONObject(c);
            } catch (Exception ignored) { }
        }
        List<String> fromItems = new ArrayList<>();
        if (center != null) fromItems.add("The middle of the map: " + Core.str(center, "address"));
        JSONObject p = place();
        if (p != null) fromItems.add(Core.str(p, "name"));
        fromItems.add("Where I am now");
        from = spinner("Look near", fromItems.toArray(new String[0]), 0);
        kind = spinner("Kind of place", Core.CATEGORY_NAMES, 0);
        String[] radii = new String[Core.RADII_MILES.length];
        boolean m = s.optBoolean("metric");
        for (int i = 0; i < radii.length; i++) radii[i] = "Within " + Core.fmtDistance(Core.RADII_MILES[i], m);
        radius = spinner("How far", radii, 2);
        name = field("Or a name to look for", "For example Dunkin or Krispy Kreme", false, this::search);
        button("Find", this::search);
        out = group();
        if (center != null) search();
    }

    private void search() {
        String pick = (String) from.getSelectedItem();
        if (pick == null) return;
        if (pick.equals("Where I am now")) {
            whereAmI(here -> search(here));
        } else if (center != null && pick.startsWith("The middle of the map")) {
            search(center);
        } else {
            search(place());
        }
    }

    private void search(JSONObject at) {
        if (at == null) {
            say("Save a place first, or choose Where I am now.");
            return;
        }
        String cat = (String) kind.getSelectedItem();
        String q = name.getText().toString().trim();
        double r = Core.RADII_MILES[Math.max(0, radius.getSelectedItemPosition())] * 1609.344;
        double lat = at.optDouble("lat"), lon = at.optDouble("lon");
        say("Looking for " + (q.isEmpty() ? cat.toLowerCase() : q) + "...", Sounds.WORKING);
        // Only the newest search counts: an older one that answers late
        // can't replace newer results.
        final int mine = ++searches;
        run(() -> Core.findPlaces(s, lat, lon, cat, r, q.isEmpty() ? null : q), (res, err) -> {
            if (mine != searches) return;
            if (err != null) {
                say("Couldn't look nearby. " + Core.why(err), Sounds.ERROR);
                return;
            }
            near = Core.places(res);
            boolean m = s.optBoolean("metric");
            List<String> l = new ArrayList<>();
            for (JSONObject n : near) l.add(Core.placeLine(n, m));
            rows(out, l, "Nothing found. Try a bigger distance.", i -> act(at, near.get(i)));
            String note = (String) res[2];
            say(near.size() + " found, nearest first, from " + res[1] + "." + (note.isEmpty() ? "" : " " + note),
                near.isEmpty() ? Sounds.NONE : Sounds.DONE);
            focusFirst(out);
        });
    }

    private void act(JSONObject at, JSONObject n) {
        List<String> items = new ArrayList<>();
        items.add("Directions in Talking Maps");
        items.add("Start navigation in Google Maps");
        if (!Core.str(n, "phone").isEmpty()) items.add("Call " + Core.str(n, "phone"));
        items.add("Save as a place");
        items.add("Details");
        choose(Core.str(n, "name"), items.toArray(new String[0]), which -> {
            String it = items.get(which);
            String text = Core.str(n, "name") + (Core.str(n, "address").isEmpty() ? "" : ", " + Core.str(n, "address"));
            if (it.startsWith("Directions")) {
                JSONObject to = Core.o("address", text, "lat", n.optDouble("lat"), "lon", n.optDouble("lon"));
                startActivity(new Intent(this, DirectionsActivity.class).putExtra("to", to.toString())
                    .putExtra("from", at.toString()).putExtra("walk", n.optDouble("miles") < 0.7));
            } else if (it.startsWith("Start")) {
                openInMaps(n.optDouble("lat"), n.optDouble("lon"), text, n.optDouble("miles") < 0.7 ? "WALK" : "DRIVE");
            } else if (it.startsWith("Call")) {
                call(Core.str(n, "phone"));
            } else if (it.startsWith("Save")) {
                save(n);
            } else {
                // The phone number, hours and gas prices are part of the line.
                message(Core.str(n, "name"), Core.placeLine(n, s.optBoolean("metric")) + ".");
            }
        });
    }

    private void save(JSONObject n) {
        run(() -> Core.reverse(s, n.optDouble("lat"), n.optDouble("lon")), (res, err) -> {
            JSONObject p = err == null ? res : Core.o("address", Core.str(n, "address").isEmpty() ? Core.str(n, "name") : Core.str(n, "address"),
                "city", "", "state", "", "zip", "", "country", "");
            Core.put(p, "lat", n.optDouble("lat"), "lon", n.optDouble("lon"));
            ask("Name for this place", "A name for this place", Core.str(n, "name"), nm -> {
                String name = nm.isEmpty() ? Core.str(n, "name") : nm;
                String used = Store.addPlace(this, s, name, p);
                Checker.schedule(this);
                say("Saved " + used + "."
                    + (used.equals(name) ? "" : " " + name + " is already a saved place, so this one is called " + used + "."), Sounds.SAVED);
            });
        });
    }
}

// Talking Maps for Android: turn-by-turn directions for driving, walking
// and bicycling; bus and train with a Google key; a flying estimate with
// nearby airports; and routes watched for traffic.
//
// Copyright (C) 2026 Josh. GPL-3.0-or-later.

package io.github.jhdrummer3.talkingmaps;

import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Spinner;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

public class DirectionsActivity extends Screen {
    private EditText fromBox, toBox, routeName;
    private Spinner mode;
    private LinearLayout out, routes;
    private JSONObject fromPick, toPick;     // places already found, for the text in the boxes
    private JSONObject lastA, lastB;
    private String lastMode;

    @Override
    String title() {
        return "Directions";
    }

    @Override
    void build() {
        fromBox = field("From", "Leave empty for the place you're looking at", false, null);
        button("Start from where I am now", () -> whereAmI(p -> {
            fromPick = p;
            fromBox.setText(Core.str(p, "address"));
            say("Starting from " + Core.str(p, "address") + ".");
        }));
        toBox = field("To", "An address, a city and state, or a name like Dunkin", false, () -> get(false));
        mode = spinner("Travel by", Core.MODE_NAMES, 0);
        button("Get directions", () -> get(false));
        button("Directions to the nearest one with this name", () -> {
            if (toBox.getText().toString().trim().isEmpty()) say("Type a name in the To box first, such as Dunkin.");
            else get(true);
        });
        button("Start navigation in Google Maps", this::navigate);
        out = group();
        heading("Watch a route for traffic");
        text("Needs a Google key. Get driving directions first, then watch the route. "
            + "Talking Maps tells you when the drive is slower than usual.");
        routeName = field("Route name", "For example To work", false, null);
        button("Watch this route", this::watch);
        routes = group();
        button("Check traffic now", () -> {
            say("Checking traffic...");
            run(() -> Checker.checkAll(getApplicationContext()), (n, e) -> {
                showRoutes();
                say(e != null ? Core.why(e) : "Traffic checked.");
            });
        });
        showRoutes();

        try {
            String to = getIntent().getStringExtra("to");
            if (to != null) {
                toPick = new JSONObject(to);
                toBox.setText(Core.str(toPick, "address"));
                String from = getIntent().getStringExtra("from");
                if (from != null) {
                    fromPick = new JSONObject(from);
                    JSONObject p = place();
                    if (p == null || Core.miles(p, fromPick) > 0.01) fromBox.setText(Core.str(fromPick, "address"));
                }
                if (getIntent().getBooleanExtra("walk", false)) mode.setSelection(1);
                get(false);
            }
        } catch (Exception ignored) { }
    }

    /** Turn typed text into a place with a position. */
    private JSONObject resolve(String text, JSONObject pick, JSONObject near) throws Core.NetError {
        if (pick != null && text.equals(Core.str(pick, "address"))) return pick;
        JSONObject p = place();
        if (p != null && (text.isEmpty() || text.equals(Core.str(p, "address")))) return p;
        for (JSONObject sp : Store.places(s))
            if (text.equalsIgnoreCase(Core.str(sp, "name")) || text.equalsIgnoreCase(Core.str(sp, "address"))) return sp;
        List<JSONObject> got = Core.geocode(s, text);
        if (got.isEmpty()) throw new Core.NetError("Couldn't find " + text + ".");
        if (near != null) got.sort((a, b) -> Double.compare(Core.miles(near, a), Core.miles(near, b)));
        return got.get(0);
    }

    private void get(boolean nearest) {
        String frm = fromBox.getText().toString().trim();
        String to = toBox.getText().toString().trim();
        if (frm.isEmpty() && place() == null) {
            say("Type where you're starting from, or save a place first.");
            return;
        }
        if (to.isEmpty()) {
            say("Type where you want to go.");
            return;
        }
        String m = Core.MODE_CODES[Math.max(0, mode.getSelectedItemPosition())];
        say("Getting directions to " + to + "...");
        JSONObject fp = fromPick, tp = toPick;
        java.io.File cache = getCacheDir();
        run(() -> {
            JSONObject a = resolve(frm, fp, null);
            JSONObject b;
            List<JSONObject> others = new ArrayList<>();
            if (nearest) {
                List<JSONObject> found = Core.places(Core.findPlaces(s, a.optDouble("lat"), a.optDouble("lon"), "Everything", 40000, to));
                if (found.isEmpty()) throw new Core.NetError("No " + to + " found within 25 miles.");
                JSONObject n = found.get(0);
                b = Core.o("address", Core.str(n, "name") + (Core.str(n, "address").isEmpty() ? "" : ", " + Core.str(n, "address")),
                    "lat", n.optDouble("lat"), "lon", n.optDouble("lon"));
                others = found.subList(1, Math.min(3, found.size()));
            } else {
                b = resolve(to, tp, a);
            }
            double straight = Core.miles(a, b);
            List<String> lines;
            if (m.equals("FLY")) {
                lines = Core.flightLines(s, a, b, straight,
                    Core.nearestAirports(s, cache, a.optDouble("lat"), a.optDouble("lon")),
                    Core.nearestAirports(s, cache, b.optDouble("lat"), b.optDouble("lon")));
            } else {
                lines = Core.routeLines(s, a, b, straight, Core.route(s, a, b, m), m, others);
            }
            return new Object[]{a, b, lines};
        }, (res, err) -> {
            if (err != null) {
                List<String> l = new ArrayList<>();
                l.add("Couldn't get directions. " + Core.why(err));
                lines(out, l);
                say(Core.why(err));
                return;
            }
            lastA = (JSONObject) res[0];
            lastB = (JSONObject) res[1];
            lastMode = m;
            routeName.setText("To " + Core.str(lastB, "address").split(",")[0]);
            @SuppressWarnings("unchecked") List<String> l = (List<String>) res[2];
            lines(out, l);
            say("Directions ready. Swipe right to read the steps.");
            focusFirst(out);
        });
    }

    private void navigate() {
        if (lastB != null) {
            openInMaps(lastB.optDouble("lat"), lastB.optDouble("lon"), Core.str(lastB, "address"), lastMode);
            return;
        }
        String to = toBox.getText().toString().trim();
        if (to.isEmpty()) {
            say("Type where you want to go first.");
            return;
        }
        String m = Core.MODE_CODES[Math.max(0, mode.getSelectedItemPosition())];
        JSONObject tp = toPick;
        run(() -> resolve(to, tp, place()), (b, err) -> {
            if (err != null) say(Core.why(err));
            else openInMaps(b.optDouble("lat"), b.optDouble("lon"), Core.str(b, "address"), m);
        });
    }

    private void watch() {
        if (lastA == null || !"DRIVE".equals(lastMode)) {
            say("Get driving directions first, then watch the route.");
            return;
        }
        String name = routeName.getText().toString().trim();
        if (name.isEmpty()) name = "To " + Core.str(lastB, "address");
        JSONArray old = s.optJSONArray("routes"), keep = new JSONArray();
        for (int i = 0; i < old.length(); i++)
            if (!Core.str(old.optJSONObject(i), "name").equals(name)) keep.put(old.opt(i));
        keep.put(Core.o("name", name, "from", keepOf(lastA), "to", keepOf(lastB)));
        Core.put(s, "routes", keep);
        Store.save(this, s);
        Checker.schedule(this);
        showRoutes();
        say(Core.key(s).isEmpty()
            ? "Watching " + name + ". Traffic alerts need a Google key; add one in Settings."
            : "Watching " + name + " for traffic.");
    }

    private static JSONObject keepOf(JSONObject p) {
        return Core.o("address", Core.str(p, "address"), "lat", p.optDouble("lat"), "lon", p.optDouble("lon"));
    }

    private void showRoutes() {
        List<JSONObject> rs = Core.list(s.optJSONArray("routes"));
        List<String> l = new ArrayList<>();
        for (JSONObject r : rs) {
            String now = Checker.TRAFFIC.get(Core.str(r, "name"));
            l.add(Core.str(r, "name") + ": " + Core.str(r.optJSONObject("to"), "address") + (now == null ? "" : ". " + now));
        }
        rows(routes, l, "No routes watched.", i -> {
            JSONObject r = rs.get(i);
            choose(Core.str(r, "name"), new String[]{"Stop watching this route"}, w -> {
                JSONArray keep = new JSONArray();
                for (JSONObject x : rs) if (x != r) keep.put(x);
                Core.put(s, "routes", keep);
                Store.save(this, s);
                Checker.schedule(this);
                showRoutes();
                say("Stopped watching " + Core.str(r, "name") + ".");
            });
        });
    }
}

// Talking Maps for Android: turn-by-turn directions for driving, walking
// and bicycling; bus and train with a Google key; a flying estimate with
// nearby airports; and routes watched for traffic. Trip features like the
// Waze app has: route choices, avoiding tolls, highways or ferries, what's
// ahead on the road, arriving by a set time with reminders to leave, and
// sharing the trip.
//
// Copyright (C) 2026 Josh. GPL-3.0-or-later.

package io.github.jhdrummer3.talkingmaps;

import android.app.NotificationManager;
import android.content.Intent;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Spinner;

import org.json.JSONArray;
import org.json.JSONObject;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

public class DirectionsActivity extends Screen {
    private EditText fromBox, toBox, arriveBox, routeName;
    private Spinner mode, choice;
    private LinearLayout out, routes, trips;
    private JSONObject fromPick, toPick;     // places already found, for the text in the boxes
    private JSONObject lastA, lastB;
    private String lastMode;
    private Core.Trip trip;                  // the directions on show, for sharing and planning
    private boolean filling;                 // the route choices are being filled in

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
        arriveBox = field("Arrive by, optional", "Leave empty to go now, or type 5:30 PM", false, () -> get(false));
        arriveBox.setContentDescription("Arrive by, optional. When you want to get there, like 5:30 PM, "
            + "tomorrow 8 AM, or Friday 9 AM. Talking Maps works out when to leave.");
        toggle("Avoid tolls (needs a Google key)", "avoid_tolls");
        toggle("Avoid highways (needs a Google key)", "avoid_highways");
        toggle("Avoid ferries (needs a Google key)", "avoid_ferries");
        button("Get directions", () -> get(false));
        button("Directions to the nearest one with this name", () -> {
            if (toBox.getText().toString().trim().isEmpty()) say("Type a name in the To box first, such as Dunkin.");
            else get(true);
        });
        button("Start navigation in Google Maps", this::navigate);
        choice = spinner("Route choice", new String[]{"Get directions first"}, 0);
        choice.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int pos, long id) {
                pick(pos);
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) { }
        });
        button("Share trip", this::share);
        button("Remind me when to leave", this::plan);
        out = group();
        heading("Watch a route for traffic");
        text("Needs a Google key. Get driving directions first, then watch the route. "
            + "Talking Maps tells you when the drive is slower than usual.");
        routeName = field("Route name", "For example To work", false, null);
        button("Watch this route", this::watch);
        routes = group();
        button("Check traffic now", () -> {
            say("Checking traffic...", Sounds.WORKING);
            run(() -> Checker.checkAll(getApplicationContext(), true), (said, e) -> {
                showRoutes();
                say(e != null ? Core.why(e) : said == null ? "A check is already running. Try again in a minute." : said,
                    e != null ? Sounds.ERROR : Sounds.DONE);
            });
        });
        showRoutes();
        heading("Planned trips");
        text("Type a time in Arrive by, get directions, then choose Remind me when to leave. "
            + "You hear a reminder 10 minutes before it's time to leave, and again when it is.");
        trips = group();
        showTrips();

        try {
            String to = getIntent().getStringExtra("to");
            if (to != null) {
                toPick = new JSONObject(to);
                toBox.setText(Core.str(toPick, "address"));
                String from = getIntent().getStringExtra("from");
                if (from != null) {
                    // Start where the search was made, at that exact spot.
                    fromPick = new JSONObject(from);
                    JSONObject p = place();
                    if (p == null || Core.miles(p, fromPick) > 0.01) fromBox.setText(Core.str(fromPick, "address"));
                }
                if (getIntent().getBooleanExtra("walk", false)) mode.setSelection(1);
                get(false);
            }
        } catch (Exception ignored) { }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (trips != null) showTrips();   // a trip may have ended meanwhile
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
        String when = arriveBox.getText().toString().trim();
        LocalDateTime arrive = null;
        if (!when.isEmpty() && !m.equals("FLY")) {
            arrive = Core.parseWhen(when, LocalDateTime.now());
            if (arrive == null) {
                say("Couldn't read the time " + when + ". Type it like 5:30 PM, tomorrow 8 AM, or Friday 9 AM. "
                    + "Or leave it empty to go now.");
                return;
            }
        }
        say("Getting directions to " + to + "...", Sounds.WORKING);
        JSONObject fp = fromPick, tp = toPick;
        LocalDateTime arriveAt = arrive;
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
                others = new ArrayList<>(found.subList(1, Math.min(3, found.size())));
            } else {
                b = resolve(to, tp, a);
            }
            double straight = Core.miles(a, b);
            if (m.equals("FLY")) {
                return new Object[]{a, b, Core.flightLines(s, a, b, straight,
                    Core.nearestAirports(s, cache, a.optDouble("lat"), a.optDouble("lon")),
                    Core.nearestAirports(s, cache, b.optDouble("lat"), b.optDouble("lon"))), null};
            }
            Core.Route r = Core.route(s, a, b, m, 0);
            if (arriveAt != null && !Core.key(s).isEmpty() && m.equals("DRIVE") && r.source.equals("Google Maps")) {
                // Ask again for the traffic at the time you'd leave.
                long leave = Core.epoch(arriveAt) - r.duration - Core.LEAVE_EARLY;
                if (leave > System.currentTimeMillis() / 1000 + 30 * 60) {
                    try {
                        r = Core.route(s, a, b, m, leave);
                    } catch (Core.NetError ignored) { }
                }
            }
            Core.Trip t = new Core.Trip();
            t.a = a;
            t.b = b;
            t.straight = straight;
            t.mode = m;
            t.others = others;
            t.arrive = arriveAt;
            t.routes.add(r);
            t.routes.addAll(r.alts);
            // Curves and traffic jams are known now. Railroad crossings and
            // the like are looked up after the directions are shown.
            for (Core.Route x : t.routes) Core.whatsAhead(x, m, false);
            return new Object[]{a, b, null, t};
        }, (res, err) -> {
            if (err != null) {
                List<String> l = new ArrayList<>();
                l.add("Couldn't get directions. " + Core.why(err));
                lines(out, l);
                say(Core.why(err), Sounds.ERROR);
                return;
            }
            lastA = (JSONObject) res[0];
            lastB = (JSONObject) res[1];
            lastMode = m;
            routeName.setText("To " + Core.str(lastB, "address").split(",")[0]);
            trip = (Core.Trip) res[3];
            fillChoices();
            if (trip == null) {
                @SuppressWarnings("unchecked") List<String> l = (List<String>) res[2];
                lines(out, l);
                say(l.get(0) + " Swipe right to read more.", Sounds.ROUTE);
                focusFirst(out);
                return;
            }
            List<String> l = Core.routeLines(s, trip);
            lines(out, l);
            int n = trip.routes.size();
            say(l.get(0) + (n > 1 ? " " + n + " route choices." : "") + " Swipe right to read the steps.", Sounds.ROUTE);
            focusFirst(out);
            lookAhead(trip, 0);
        });
    }

    /** Ask the map database about railroad crossings, speed cameras, speed
     *  bumps and toll booths on a route, then show them under their steps. */
    private void lookAhead(Core.Trip t, int n) {
        Core.Route r = t.routes.get(n);
        if (r.looked || r.asking || !(t.mode.equals("DRIVE") || t.mode.equals("BICYCLE"))) return;
        r.asking = true;
        run(() -> {
            List<Core.Hazard> hz = new ArrayList<>();
            String note = Core.roadHazards(r, hz);
            return new Object[]{hz, note};
        }, (res, err) -> {
            r.asking = false;
            r.looked = true;
            List<Core.Hazard> hz = new ArrayList<>();
            if (err != null) {
                r.aheadNote = "Couldn't check for speed cameras, railroad crossings and speed bumps. " + Core.why(err);
            } else {
                @SuppressWarnings("unchecked") List<Core.Hazard> got = (List<Core.Hazard>) res[0];
                hz = got;
                r.aheadNote = (String) res[1];
                r.ahead.addAll(hz);
                java.util.Collections.sort(r.ahead, (x, y) -> Double.compare(x.at, y.at));
            }
            if (trip != t || t.choice != n) return;
            // Written over in place, so someone reading keeps their spot.
            lines(out, Core.routeLines(s, t));
            if (!hz.isEmpty()) {
                List<String> l = Core.routeLines(s, t);
                for (String line : l) if (line.startsWith("What's ahead")) say(line.replace(" Each one is under its step below.", ""));
            }
        });
    }

    private void fillChoices() {
        filling = true;
        List<String> items = new ArrayList<>();
        if (trip == null) items.add("No route choices");
        else for (int i = 0; i < trip.routes.size(); i++) items.add(Core.choiceLine(s, i, trip.routes));
        ArrayAdapter<String> ad = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, items);
        ad.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        choice.setAdapter(ad);
        choice.setSelection(0);
        choice.post(() -> filling = false);
    }

    private void pick(int n) {
        Core.Trip t = trip;
        if (filling || t == null || n < 0 || n >= t.routes.size() || n == t.choice) return;
        t.choice = n;
        lines(out, Core.routeLines(s, t));
        Core.Route r = t.route();
        say("Showing route " + (n + 1) + ", " + Core.fmtDuration(r.duration) + ". The directions below are for this route.");
        lookAhead(t, n);
    }

    private void share() {
        Core.Trip t = trip;
        if (t == null) {
            say("Get directions first, then share the trip.");
            return;
        }
        Intent send = new Intent(Intent.ACTION_SEND).setType("text/plain")
            .putExtra(Intent.EXTRA_SUBJECT, "My trip to " + Core.str(t.b, "address"))
            .putExtra(Intent.EXTRA_TEXT, Core.shareText(s, t));
        try {
            startActivity(Intent.createChooser(send, "Share your trip"));
        } catch (Exception e) {
            say("No app on this phone can share it.");
        }
    }

    private void plan() {
        Core.Trip t = trip;
        if (t == null) {
            say("Get directions first, with a time in Arrive by.");
            return;
        }
        if (t.arrive == null) {
            say("Type when you want to get there in the Arrive by box, such as 5:30 PM, then choose Get directions again.");
            focus(arriveBox);
            return;
        }
        Core.Route r = t.route();
        long arrive = Core.epoch(t.arrive);
        long leave = arrive - r.duration - Core.LEAVE_EARLY;
        if (arrive <= System.currentTimeMillis() / 1000) {
            say("That time has already passed.");
            return;
        }
        String name = routeName.getText().toString().trim();
        if (name.isEmpty()) name = "To " + Core.str(t.b, "address");
        JSONObject plan = Core.o("id", String.valueOf(System.currentTimeMillis()), "name", name,
            "from", keepOf(t.a), "to", keepOf(t.b), "mode", t.mode, "arrive", arrive, "leave", leave, "secs", r.duration);
        synchronized (Store.class) {
            List<JSONObject> all = Core.list(Store.trips(this));
            all.add(plan);
            all.sort((x, y) -> Long.compare(x.optLong("arrive"), y.optLong("arrive")));
            JSONArray keep = new JSONArray();
            for (JSONObject x : all) keep.put(x);
            Store.saveTrips(this, keep);
        }
        Checker.schedule(this);
        showTrips();
        String told = "Planned. You'll hear a reminder 10 minutes before " + Core.fmtClock(leave)
            + ", and again when it's time to leave.";
        if (!Core.key(s).isEmpty() && t.mode.equals("DRIVE")) told += " The leaving time is checked against traffic first.";
        if (!getSystemService(NotificationManager.class).areNotificationsEnabled())
            told += s.optBoolean("speak_alerts")
                ? " Notifications are off for Talking Maps, so the reminders will only be spoken."
                : " Notifications are off for Talking Maps, so you won't see the reminders. Turn them on in Settings.";
        say(told, Sounds.SAVED);
    }

    private void showTrips() {
        List<JSONObject> ts = Core.list(Store.trips(this));
        long now = System.currentTimeMillis() / 1000;
        List<JSONObject> live = new ArrayList<>();
        for (JSONObject t : ts) if (t.optLong("arrive") >= now) live.add(t);
        List<String> l = new ArrayList<>();
        for (JSONObject t : live)
            l.add(Core.str(t, "name") + ": leave by " + Core.fmtClock(t.optLong("leave")) + ", get there by "
                + Core.fmtClock(t.optLong("arrive")) + ". " + Core.str(t.optJSONObject("to"), "address"));
        rows(trips, l, "No trips planned.", i -> {
            JSONObject t = live.get(i);
            choose(Core.str(t, "name"), new String[]{"Cancel this planned trip"}, w -> {
                synchronized (Store.class) {
                    JSONArray keep = new JSONArray();
                    for (JSONObject x : Core.list(Store.trips(this)))
                        if (!Core.str(x, "id").equals(Core.str(t, "id"))) keep.put(x);
                    Store.saveTrips(this, keep);
                }
                Checker.schedule(this);
                showTrips();
                say("Canceled " + Core.str(t, "name") + ".", Sounds.REMOVED);
            });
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
            if (err != null) say(Core.why(err), Sounds.ERROR);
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
        Store.set(this, s, "routes", keep);
        Checker.schedule(this);
        showRoutes();
        say(Core.key(s).isEmpty()
            ? "Watching " + name + ". Traffic alerts need a Google key; add one in Settings."
            : "Watching " + name + " for traffic.", Sounds.SAVED);
    }

    private static JSONObject keepOf(JSONObject p) {
        return Core.o("address", Core.str(p, "address"), "lat", p.optDouble("lat"), "lon", p.optDouble("lon"));
    }

    private void showRoutes() {
        List<JSONObject> rs = Core.list(s.optJSONArray("routes"));
        List<String> l = new ArrayList<>();
        for (JSONObject r : rs) {
            String now;
            synchronized (Checker.TRAFFIC) {
                now = Checker.TRAFFIC.get(Core.str(r, "name"));
            }
            l.add(Core.str(r, "name") + ": " + Core.str(r.optJSONObject("to"), "address") + (now == null ? "" : ". " + now));
        }
        rows(routes, l, "No routes watched.", i -> {
            JSONObject r = rs.get(i);
            choose(Core.str(r, "name"), new String[]{"Stop watching this route"}, w -> {
                JSONArray keep = new JSONArray();
                for (JSONObject x : rs) if (x != r) keep.put(x);
                Store.set(this, s, "routes", keep);
                Checker.schedule(this);
                showRoutes();
                say("Stopped watching " + Core.str(r, "name") + ".", Sounds.REMOVED);
            });
        });
    }
}

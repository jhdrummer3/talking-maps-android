// Talking Maps for Android: explore the map by moving north, south, east
// and west. Each move says how far it went and what's there. Zooming in
// makes the moves smaller; zooming out makes them bigger.
//
// Copyright (C) 2026 Josh. GPL-3.0-or-later.

package io.github.jhdrummer3.talkingmaps;

import android.content.Intent;
import android.widget.LinearLayout;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

public class ExploreActivity extends Screen {
    private double lat, lon;
    private int zoom = 15;
    private String where = "";
    private LinearLayout info;
    private int asked = 0;

    @Override
    String title() {
        return "Explore the map";
    }

    @Override
    void build() {
        info = group();
        heading("Move");
        button("North", () -> move(0, -1));
        button("East", () -> move(1, 0));
        button("South", () -> move(0, 1));
        button("West", () -> move(-1, 0));
        button("Zoom in, smaller moves", () -> zoomBy(1));
        button("Zoom out, bigger moves", () -> zoomBy(-1));
        heading("Here");
        button("What's here", () -> whatsHere(false));
        button("Find places near here", () -> startActivity(new Intent(this, NearbyActivity.class)
            .putExtra("center", Core.o("address", where.isEmpty() ? "the middle of the map" : where,
                "lat", lat, "lon", lon).toString())));
        button("Back to my place", this::home);
        button("Go to where I am now", () -> whereAmI(p -> {
            lat = p.optDouble("lat");
            lon = p.optDouble("lon");
            zoom = 17;
            where = Core.str(p, "address");
            describe();
            say("You are near " + where + ".", Sounds.DONE);
        }));
        button("Open here in Google Maps", () -> openInMaps(lat, lon, where, null));
        JSONObject p = place();
        if (p == null) {
            List<String> l = new ArrayList<>();
            l.add("No place saved yet. Use Go to where I am now, or save a place in Places.");
            lines(info, l);
        } else {
            home();
        }
    }

    private double stepMeters() {
        return Core.metersPerPixel(lat, zoom) * Core.MAP_H / 3;
    }

    private void home() {
        JSONObject p = place();
        if (p == null) {
            say("No place saved yet.", Sounds.NONE);
            return;
        }
        lat = p.optDouble("lat");
        lon = p.optDouble("lon");
        zoom = 15;
        where = Core.str(p, "address");
        describe();
        say("At " + Core.str(p, "name") + ", " + where + ".", Sounds.DONE);
    }

    private void move(int dx, int dy) {
        if (Double.isNaN(lat) || (lat == 0 && lon == 0)) {
            say("Go to a place first.", Sounds.EDGE);
            return;
        }
        double step = stepMeters();
        lat -= dy * step / 111320;
        lon += dx * step / (111320 * Math.cos(Math.toRadians(lat)));
        // East of 180 degrees comes -180 again, as on a globe. Without this
        // the map runs off the edge of the world at the date line.
        lon = ((lon + 180) % 360 + 360) % 360 - 180;
        where = "";   // the address known so far was for the old spot
        Sounds.move(this, s, dx, dy);
        String dir = dy < 0 ? "North" : dy > 0 ? "South" : dx > 0 ? "East" : "West";
        say(dir + ", " + Core.fmtMeters(step, s.optBoolean("metric")) + ". Finding what's here...");
        whatsHere(true);
    }

    private void zoomBy(int d) {
        int z = Math.max(3, Math.min(19, zoom + d));
        if (z == zoom) {
            say("Can't zoom further.", Sounds.EDGE);
            return;
        }
        zoom = z;
        describe();
        Sounds.play(this, s, d > 0 ? Sounds.ZOOM_IN : Sounds.ZOOM_OUT);
        say("Each move is now about " + Core.fmtMeters(stepMeters(), s.optBoolean("metric")) + ".");
    }

    private void whatsHere(boolean short_) {
        final int mine = ++asked;
        final double la = lat, lo = lon;
        run(() -> Core.reverse(s, la, lo), (res, err) -> {
            if (mine != asked) return;   // you've moved on since
            if (err != null) {
                where = "";
                describe();
                say(short_ ? "Nothing with an address here." : "Couldn't tell what's here. " + Core.why(err),
                    short_ ? Sounds.NONE : Sounds.ERROR);
                return;
            }
            where = Core.str(res, "address");
            describe();
            if (short_) {
                say("Near " + where + ".");
                return;
            }
            String extra = "";
            JSONObject p = place();
            if (p != null) {
                double d = Core.milesBetween(p.optDouble("lat"), p.optDouble("lon"), la, lo);
                if (d > 0.01) extra = " That's " + Core.fmtDistance(d, s.optBoolean("metric")) + " "
                    + Core.compass(Core.bearing(p.optDouble("lat"), p.optDouble("lon"), la, lo)) + " of " + Core.str(p, "name") + ".";
            }
            say("Here: " + where + "." + extra, Sounds.DONE);
        });
    }

    private void describe() {
        boolean m = s.optBoolean("metric");
        List<String> l = new ArrayList<>();
        l.add("Middle of the map: " + (where.isEmpty() ? "somewhere" : where) + ".");
        l.add("Each move goes about " + Core.fmtMeters(stepMeters(), m) + ".");
        JSONObject p = place();
        if (p != null) {
            double d = Core.milesBetween(lat, lon, p.optDouble("lat"), p.optDouble("lon"));
            l.add(d > 0.01 ? Core.str(p, "name") + " is " + Core.fmtDistance(d, m) + " "
                + Core.compass(Core.bearing(lat, lon, p.optDouble("lat"), p.optDouble("lon"))) + " of here."
                : "You're at " + Core.str(p, "name") + ".");
        }
        lines(info, l);
    }
}

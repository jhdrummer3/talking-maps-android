// Talking Maps for Android: the part that talks to the map and weather
// services and turns their answers into plain sentences. It follows the
// desktop Talking Maps (Sona's talking-maps folder) closely.
//
// Copyright (C) 2026 Josh. GPL-3.0-or-later.

package io.github.jhdrummer3.talkingmaps;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.json.JSONTokener;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.BufferedReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

final class Core {
    private Core() { }

    static final String UA = "TalkingMaps/1.1 (accessible maps and weather for Android)";

    /** A problem worth telling the user about, already in plain words. */
    static class NetError extends Exception {
        NetError(String msg) { super(msg); }
    }

    // Kinds of places to look for nearby: the name, Google's place types,
    // and the OpenStreetMap tags that mean the same thing.
    static final String[] CATEGORY_NAMES = {
        "Everything", "Restaurants", "Coffee and donuts", "Groceries", "Gas stations",
        "Pharmacies", "Hospitals and doctors", "Banks and ATMs", "Parks",
        "Bus and train stops", "Hotels", "Shopping", "Libraries and post offices", "Airports",
    };
    static final String[][] CATEGORY_GOOGLE = {
        {}, {"restaurant", "fast_food_restaurant"}, {"cafe", "coffee_shop", "donut_shop"},
        {"grocery_store", "supermarket", "convenience_store"}, {"gas_station"},
        {"pharmacy", "drugstore"}, {"hospital", "doctor"}, {"bank", "atm"}, {"park"},
        {"bus_stop", "bus_station", "train_station", "transit_station", "subway_station"},
        {"lodging"}, {"shopping_mall", "department_store", "clothing_store", "store"},
        {"library", "post_office"}, {"airport"},
    };
    static final String[][] CATEGORY_OSM = {
        {"[\"amenity\"]", "[\"shop\"]", "[\"leisure\"=\"park\"]", "[\"tourism\"]"},
        {"[\"amenity\"~\"^(restaurant|fast_food|food_court)$\"]"},
        {"[\"amenity\"=\"cafe\"]", "[\"shop\"~\"^(coffee|bakery)$\"]", "[\"cuisine\"~\"donut|coffee\"]"},
        {"[\"shop\"~\"^(supermarket|convenience|grocery|greengrocer)$\"]"},
        {"[\"amenity\"=\"fuel\"]"},
        {"[\"amenity\"=\"pharmacy\"]", "[\"shop\"=\"chemist\"]"},
        {"[\"amenity\"~\"^(hospital|clinic|doctors)$\"]"},
        {"[\"amenity\"~\"^(bank|atm)$\"]"},
        {"[\"leisure\"=\"park\"]"},
        {"[\"highway\"=\"bus_stop\"]", "[\"railway\"~\"^(station|halt|tram_stop)$\"]",
         "[\"public_transport\"=\"station\"]"},
        {"[\"tourism\"~\"^(hotel|motel|guest_house)$\"]"},
        {"[\"shop\"]"},
        {"[\"amenity\"~\"^(library|post_office)$\"]"},
        {"[\"aeroway\"=\"aerodrome\"][\"iata\"]"},
    };
    // Words OpenStreetMap's search understands, for each kind of place.
    static final String[][] CATEGORY_WORDS = {
        {"restaurant", "cafe", "supermarket", "pharmacy", "gas station", "park"},
        {"restaurant", "fast food"}, {"cafe", "donut", "bakery"},
        {"supermarket", "convenience store"}, {"gas station"}, {"pharmacy"},
        {"hospital", "clinic", "doctor"}, {"bank", "atm"}, {"park"},
        {"bus stop", "train station"}, {"hotel", "motel"}, {"mall", "department store", "shop"},
        {"library", "post office"}, {"airport"},
    };

    static final double[] RADII_MILES = {0.5, 1, 2, 5, 10, 25};

    static final String[] MODE_NAMES = {"Driving", "Walking", "Bicycling",
        "Bus and train (needs Google key)", "Flying (estimate)"};
    static final String[] MODE_CODES = {"DRIVE", "WALK", "BICYCLE", "TRANSIT", "FLY"};

    static final Map<String, String> US_STATES = new LinkedHashMap<>();
    static {
        String[] s = {"AL", "Alabama", "AK", "Alaska", "AZ", "Arizona", "AR", "Arkansas",
            "CA", "California", "CO", "Colorado", "CT", "Connecticut", "DE", "Delaware",
            "FL", "Florida", "GA", "Georgia", "HI", "Hawaii", "ID", "Idaho", "IL", "Illinois",
            "IN", "Indiana", "IA", "Iowa", "KS", "Kansas", "KY", "Kentucky", "LA", "Louisiana",
            "ME", "Maine", "MD", "Maryland", "MA", "Massachusetts", "MI", "Michigan",
            "MN", "Minnesota", "MS", "Mississippi", "MO", "Missouri", "MT", "Montana",
            "NE", "Nebraska", "NV", "Nevada", "NH", "New Hampshire", "NJ", "New Jersey",
            "NM", "New Mexico", "NY", "New York", "NC", "North Carolina", "ND", "North Dakota",
            "OH", "Ohio", "OK", "Oklahoma", "OR", "Oregon", "PA", "Pennsylvania",
            "RI", "Rhode Island", "SC", "South Carolina", "SD", "South Dakota",
            "TN", "Tennessee", "TX", "Texas", "UT", "Utah", "VT", "Vermont", "VA", "Virginia",
            "WA", "Washington", "WV", "West Virginia", "WI", "Wisconsin", "WY", "Wyoming",
            "DC", "District of Columbia", "PR", "Puerto Rico"};
        for (int i = 0; i < s.length; i += 2) US_STATES.put(s[i], s[i + 1]);
    }

    // ---------- small helpers ----------

    /** A text value, or "" when it is missing or null. */
    static String str(JSONObject o, String k) {
        if (o == null || !o.has(k) || o.isNull(k)) return "";
        Object v = o.opt(k);
        return v == null ? "" : String.valueOf(v);
    }

    static boolean has(JSONObject o, String k) {
        return o != null && o.has(k) && !o.isNull(k);
    }

    static JSONObject obj(JSONObject o, String k) {
        JSONObject r = o == null ? null : o.optJSONObject(k);
        return r == null ? new JSONObject() : r;
    }

    static JSONArray arr(JSONObject o, String k) {
        JSONArray r = o == null ? null : o.optJSONArray(k);
        return r == null ? new JSONArray() : r;
    }

    static JSONObject put(JSONObject o, Object... kv) {
        try {
            for (int i = 0; i < kv.length; i += 2) o.put((String) kv[i], kv[i + 1] == null ? JSONObject.NULL : kv[i + 1]);
        } catch (JSONException e) {
            throw new RuntimeException(e);
        }
        return o;
    }

    static JSONObject o(Object... kv) {
        return put(new JSONObject(), kv);
    }

    static String join(String sep, List<String> parts) {
        StringBuilder b = new StringBuilder();
        for (String p : parts) {
            if (p == null || p.isEmpty()) continue;
            if (b.length() > 0) b.append(sep);
            b.append(p);
        }
        return b.toString();
    }

    static String join(String sep, String... parts) {
        List<String> l = new ArrayList<>();
        Collections.addAll(l, parts);
        return join(sep, l);
    }

    static String enc(String s) {
        try {
            return URLEncoder.encode(s, "UTF-8");
        } catch (IOException e) {
            return s;
        }
    }

    static String query(Map<String, String> params) {
        StringBuilder b = new StringBuilder();
        for (Map.Entry<String, String> e : params.entrySet()) {
            if (b.length() > 0) b.append('&');
            b.append(enc(e.getKey())).append('=').append(enc(e.getValue()));
        }
        return b.toString();
    }

    static Map<String, String> params(Object... kv) {
        Map<String, String> m = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) m.put((String) kv[i], String.valueOf(kv[i + 1]));
        return m;
    }

    private static final Object NOMINATIM_LOCK = new Object();
    private static long nominatimLast = 0;

    /** Fetch a web address and return its bytes. */
    static byte[] fetch(String url, Map<String, String> params, String body, String type,
                        Map<String, String> headers, int timeoutSec) throws NetError {
        if (params != null && !params.isEmpty()) url += (url.contains("?") ? "&" : "?") + query(params);
        String host;
        try {
            host = new URL(url).getHost();
        } catch (IOException e) {
            host = url;
        }
        // OpenStreetMap's address search allows one request a second.
        if (host.contains("nominatim")) {
            synchronized (NOMINATIM_LOCK) {
                long wait = nominatimLast + 1100 - System.currentTimeMillis();
                if (wait > 0) {
                    try {
                        Thread.sleep(wait);
                    } catch (InterruptedException ignored) { }
                }
                nominatimLast = System.currentTimeMillis();
            }
        }
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(timeoutSec * 1000);
            c.setReadTimeout(timeoutSec * 1000);
            c.setRequestProperty("User-Agent", UA);
            if (headers != null) for (Map.Entry<String, String> e : headers.entrySet()) c.setRequestProperty(e.getKey(), e.getValue());
            if (body != null) {
                c.setDoOutput(true);
                c.setRequestMethod("POST");
                c.setRequestProperty("Content-Type", type);
                try (OutputStream os = c.getOutputStream()) {
                    os.write(body.getBytes(StandardCharsets.UTF_8));
                }
            }
            int code = c.getResponseCode();
            if (code >= 400) {
                String msg = "";
                try {
                    InputStream es = c.getErrorStream();
                    Object err = es == null ? null : new JSONTokener(new String(readAll(es), StandardCharsets.UTF_8)).nextValue();
                    if (err instanceof JSONArray && ((JSONArray) err).length() > 0) err = ((JSONArray) err).opt(0);
                    if (err instanceof JSONObject) {
                        JSONObject eo = (JSONObject) err;
                        // "error" can be the words themselves, a group that
                        // holds them, or just true with the words under
                        // "reason" (Open-Meteo), which must not be read as "true".
                        Object inner = eo.opt("error");
                        if (inner instanceof JSONObject) msg = str((JSONObject) inner, "message");
                        else if (inner instanceof String) msg = (String) inner;
                        if (msg.isEmpty()) msg = str(eo, "reason");
                        if (msg.isEmpty()) msg = str(eo, "message");
                        if (msg.isEmpty()) msg = str(eo, "detail");
                        if (msg.isEmpty()) msg = str(eo, "title");
                    }
                } catch (Exception ignored) { }
                String who = host.contains("google") ? "Google" : host;
                if (msg.isEmpty()) msg = c.getResponseMessage() == null ? "a problem" : c.getResponseMessage();
                throw new NetError(who + " said: " + msg + " (error " + code + ")");
            }
            return readAll(c.getInputStream());
        } catch (IOException e) {
            throw new NetError("Couldn't reach " + host + ". Check the internet connection.");
        } catch (RuntimeException e) {
            // A request that couldn't be sent. The error's own words are left
            // out: they can hold the web address, and with it the Google key.
            throw new NetError("Couldn't get an answer from " + host + " (" + e.getClass().getSimpleName() + ").");
        } finally {
            if (c != null) c.disconnect();
        }
    }

    static byte[] readAll(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[16384];
        int n;
        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        in.close();
        return out.toByteArray();
    }

    static Object json(String url, Map<String, String> params, Object data, Map<String, String> headers, int timeout) throws NetError {
        String body = null, type = null;
        if (data instanceof JSONObject || data instanceof JSONArray) {
            body = data.toString();
            type = "application/json";
        } else if (data instanceof String) {
            body = (String) data;
            type = "application/x-www-form-urlencoded";
        }
        byte[] b = fetch(url, params, body, type, headers, timeout);
        try {
            return new JSONTokener(new String(b, StandardCharsets.UTF_8)).nextValue();
        } catch (JSONException e) {
            String host = url.replaceAll("^https?://([^/]+).*$", "$1");
            throw new NetError(host + " sent something that isn't readable.");
        }
    }

    static JSONObject jobj(String url, Map<String, String> params) throws NetError {
        return jobj(url, params, null, null);
    }

    static JSONObject jobj(String url, Map<String, String> params, Object data, Map<String, String> headers) throws NetError {
        Object r = json(url, params, data, headers, 25);
        if (r instanceof JSONObject) return (JSONObject) r;
        throw new NetError("The map service sent an answer that isn't readable.");
    }

    static JSONArray jarr(String url, Map<String, String> params) throws NetError {
        Object r = json(url, params, null, null, 25);
        if (r instanceof JSONArray) return (JSONArray) r;
        if (r instanceof JSONObject && has((JSONObject) r, "error"))
            throw new NetError("OpenStreetMap said: " + str((JSONObject) r, "error"));
        return new JSONArray();
    }

    static String why(Throwable e) {
        if (e instanceof NetError) return e.getMessage();
        return "Something went wrong: " + e;
    }

    static double milesBetween(double aLat, double aLon, double bLat, double bLon) {
        double r = 3958.8;
        double p1 = Math.toRadians(aLat), p2 = Math.toRadians(bLat);
        double dp = p2 - p1, dl = Math.toRadians(bLon - aLon);
        double h = Math.pow(Math.sin(dp / 2), 2) + Math.cos(p1) * Math.cos(p2) * Math.pow(Math.sin(dl / 2), 2);
        return 2 * r * Math.asin(Math.min(1, Math.sqrt(h)));
    }

    static double bearing(double aLat, double aLon, double bLat, double bLon) {
        double p1 = Math.toRadians(aLat), p2 = Math.toRadians(bLat);
        double dl = Math.toRadians(bLon - aLon);
        double x = Math.sin(dl) * Math.cos(p2);
        double y = Math.cos(p1) * Math.sin(p2) - Math.sin(p1) * Math.cos(p2) * Math.cos(dl);
        return (Math.toDegrees(Math.atan2(x, y)) + 360) % 360;
    }

    static final String[] DIRS8 = {"north", "northeast", "east", "southeast", "south", "southwest", "west", "northwest"};
    static final String[] DIRS16 = {"north", "north northeast", "northeast", "east northeast", "east",
        "east southeast", "southeast", "south southeast", "south", "south southwest",
        "southwest", "west southwest", "west", "west northwest", "northwest", "north northwest"};

    static String compass(double deg, int points) {
        String[] names = points == 8 ? DIRS8 : DIRS16;
        return names[(int) ((((deg % 360) + 360) % 360) / (360.0 / points) + 0.5) % points];
    }

    static String compass(double deg) {
        return compass(deg, 8);
    }

    static String dirFrom(JSONObject a, JSONObject b) {
        return compass(bearing(a.optDouble("lat"), a.optDouble("lon"), b.optDouble("lat"), b.optDouble("lon")));
    }

    static double miles(JSONObject a, JSONObject b) {
        return milesBetween(a.optDouble("lat"), a.optDouble("lon"), b.optDouble("lat"), b.optDouble("lon"));
    }

    static String fmtDistance(double miles, boolean metric) {
        if (metric) {
            double km = miles * 1.609344;
            if (km < 1) return Math.round(km * 100) * 10 + " meters";
            return String.format(Locale.US, km < 100 ? "%,.1f kilometers" : "%,.0f kilometers", km);
        }
        if (miles < 0.1) return Math.round(miles * 528) * 10 + " feet";
        if (miles < 100) {
            String n = String.format(Locale.US, "%.1f", miles);
            return n.equals("1.0") ? n + " mile" : n + " miles";
        }
        return String.format(Locale.US, "%,.0f miles", miles);
    }

    static String fmtMeters(double m, boolean metric) {
        return fmtDistance(m / 1609.344, metric);
    }

    static String fmtDuration(double seconds) {
        long minutes = Math.round(seconds / 60);
        if (minutes < 1) return "less than a minute";
        long h = minutes / 60, m = minutes % 60;
        List<String> parts = new ArrayList<>();
        if (h > 0) parts.add(h + " hour" + (h != 1 ? "s" : ""));
        if (m > 0) parts.add(m + " minute" + (m != 1 ? "s" : ""));
        return join(" ", parts);
    }

    static String fmtHour(int h) {
        return ((h % 12) == 0 ? 12 : h % 12) + (h < 12 ? " AM" : " PM");
    }

    /** What to call the clock at a place when it doesn't show the same
     *  time as this phone's: "Chicago time" for the zone America/Chicago.
     *  "" when the two clocks agree, or when the zone isn't known. */
    static String clockName(String zone) {
        return clockName(zone, Instant.now());
    }

    static String clockName(String zone, Instant when) {
        ZoneId z;
        try {
            z = ZoneId.of(zone);
        } catch (Exception e) {
            return "";
        }
        if (z.getRules().getOffset(when).equals(ZoneId.systemDefault().getRules().getOffset(when))) return "";
        if (zone.contains("/") && !zone.startsWith("Etc/"))
            return zone.substring(zone.lastIndexOf('/') + 1).replace('_', ' ') + " time";
        return "local time there";
    }

    /** An ISO time from a server, on the clock of the place it is about.
     *  zone is that place's time zone, such as America/Chicago. Without one,
     *  the time stays on the clock the server sent it on, and plain UTC goes
     *  on this phone's clock. A clock that isn't this phone's is named, as
     *  in "Friday 6:15 PM Chicago time", so it can't be taken for a time
     *  here. named false leaves the name off. */
    static String fmtLocalTime(String iso, String zone, boolean named) {
        if (iso == null || iso.isEmpty()) return "unknown";
        DateTimeFormatter f = DateTimeFormatter.ofPattern("EEEE h:mm a", Locale.US);
        OffsetDateTime t;
        try {
            t = OffsetDateTime.parse(iso);
        } catch (Exception e) {
            try {
                return LocalDateTime.parse(iso).format(f);
            } catch (Exception e2) {
                return iso;
            }
        }
        ZonedDateTime here = t.atZoneSameInstant(ZoneId.systemDefault());
        ZonedDateTime there;
        try {
            there = t.atZoneSameInstant(ZoneId.of(zone));
        } catch (Exception e) {
            if (t.getOffset().getTotalSeconds() == 0)
                return here.format(f) + (named ? " by this phone's clock" : "");
            there = t.toZonedDateTime();
        }
        String text = there.format(f);
        if (named && !there.getOffset().equals(here.getOffset())) {
            String c = clockName(zone, t.toInstant());
            text += " " + (c.isEmpty() ? "local time there" : c);
        }
        return text;
    }

    static String humanize(String word) {
        return (word == null ? "" : word).replace("_", " ").replace(":", " ").trim().toLowerCase(Locale.US);
    }

    static String placeKey(JSONObject p) {
        return String.format(Locale.US, "%.4f,%.4f", p.optDouble("lat"), p.optDouble("lon"));
    }

    static String stateName(JSONObject p) {
        String s = str(p, "state");
        String c = str(p, "country").toUpperCase(Locale.US);
        if ((c.equals("US") || c.isEmpty()) && US_STATES.containsKey(s.toUpperCase(Locale.US)))
            return US_STATES.get(s.toUpperCase(Locale.US));
        return s;
    }

    static String key(JSONObject settings) {
        return str(settings, "google_key").trim();
    }

    // ---------- finding addresses ----------

    static List<JSONObject> googleGeocode(String key, String address, double lat, double lon) throws NetError {
        Map<String, String> p = params("key", key);
        if (address != null) p.put("address", address);
        else p.put("latlng", lat + "," + lon);
        JSONObject d = jobj("https://maps.googleapis.com/maps/api/geocode/json", p);
        String status = str(d, "status");
        List<JSONObject> out = new ArrayList<>();
        if (status.equals("ZERO_RESULTS")) return out;
        if (!status.equals("OK")) {
            String m = str(d, "error_message");
            throw new NetError("Google said: " + (m.isEmpty() ? status : m));
        }
        JSONArray rs = arr(d, "results");
        for (int i = 0; i < Math.min(8, rs.length()); i++) {
            JSONObject r = rs.optJSONObject(i);
            Map<String, JSONObject> comps = new LinkedHashMap<>();
            JSONArray ac = arr(r, "address_components");
            for (int j = 0; j < ac.length(); j++) {
                JSONObject c = ac.optJSONObject(j);
                JSONArray ts = arr(c, "types");
                for (int k = 0; k < ts.length(); k++) if (!comps.containsKey(ts.optString(k))) comps.put(ts.optString(k), c);
            }
            JSONObject loc = obj(obj(r, "geometry"), "location");
            out.add(o("address", str(r, "formatted_address"),
                "lat", loc.optDouble("lat"), "lon", loc.optDouble("lng"),
                "city", comp(comps, false, "locality", "postal_town", "sublocality",
                    "administrative_area_level_3", "administrative_area_level_2"),
                "state", comp(comps, true, "administrative_area_level_1"),
                "zip", comp(comps, false, "postal_code"),
                "country", comp(comps, true, "country")));
        }
        return out;
    }

    private static String comp(Map<String, JSONObject> comps, boolean shortName, String... types) {
        for (String t : types) if (comps.containsKey(t)) return str(comps.get(t), shortName ? "short_name" : "long_name");
        return "";
    }

    static JSONObject osmPlace(JSONObject r) {
        JSONObject a = obj(r, "address");
        String country = str(a, "country_code").toUpperCase(Locale.US);
        String iso = str(a, "ISO3166-2-lvl4");
        String state = country.equals("US") && iso.contains("-") ? iso.split("-", 2)[1] : str(a, "state");
        String city = "";
        for (String k : new String[]{"city", "town", "village", "hamlet", "suburb", "municipality", "county"}) {
            city = str(a, k);
            if (!city.isEmpty()) break;
        }
        String street = join(" ", str(a, "house_number"), str(a, "road"));
        String first = street.isEmpty() ? str(r, "name") : street;
        if (first.equals(city) || first.equals(str(a, "postcode"))) first = "";
        String address = join(", ", first, city, join(" ", state, str(a, "postcode")));
        if (address.isEmpty()) address = str(r, "display_name");
        return o("address", address, "lat", Double.parseDouble(str(r, "lat")), "lon", Double.parseDouble(str(r, "lon")),
            "city", city, "state", state, "zip", str(a, "postcode"), "country", country,
            "full", str(r, "display_name"));
    }

    static List<JSONObject> osmGeocode(String address) throws NetError {
        String q = address.trim();
        Map<String, String> p = params("format", "jsonv2", "addressdetails", 1, "limit", 8);
        if (q.matches("\\d{5}(-\\d{4})?")) {
            p.put("postalcode", q.substring(0, 5));
            p.put("countrycodes", "us");
        } else {
            p.put("q", q);
        }
        JSONArray d = jarr("https://nominatim.openstreetmap.org/search", p);
        List<JSONObject> out = new ArrayList<>();
        for (int i = 0; i < d.length(); i++) out.add(osmPlace(d.optJSONObject(i)));
        return out;
    }

    static JSONObject osmReverse(double lat, double lon) throws NetError {
        JSONObject d = jobj("https://nominatim.openstreetmap.org/reverse",
            params("lat", lat, "lon", lon, "format", "jsonv2", "addressdetails", 1, "zoom", 18));
        if (has(d, "error")) throw new NetError("No address is known for that spot.");
        return osmPlace(d);
    }

    static List<JSONObject> geocode(JSONObject s, String address) throws NetError {
        String key = key(s);
        if (!key.isEmpty()) {
            try {
                return googleGeocode(key, address, 0, 0);
            } catch (NetError ignored) { }
        }
        return osmGeocode(address);
    }

    static JSONObject reverse(JSONObject s, double lat, double lon) throws NetError {
        String key = key(s);
        if (!key.isEmpty()) {
            try {
                List<JSONObject> got = googleGeocode(key, null, lat, lon);
                if (!got.isEmpty()) return got.get(0);
            } catch (NetError ignored) { }
        }
        return osmReverse(lat, lon);
    }

    /** Where the phone is, roughly, from its internet address. Used only
     *  when the phone's own location can't be had. */
    static JSONObject locateByInternet(JSONObject s) throws NetError {
        String key = key(s);
        if (!key.isEmpty()) {
            try {
                JSONObject d = jobj("https://www.googleapis.com/geolocation/v1/geolocate",
                    params("key", key), o("considerIp", true), null);
                JSONObject loc = obj(d, "location");
                if (has(loc, "lat")) {
                    JSONObject p = reverse(s, loc.optDouble("lat"), loc.optDouble("lng"));
                    put(p, "how", "Google found you to within about "
                        + fmtMeters(d.optDouble("accuracy", 0), s.optBoolean("metric")) + ".");
                    return p;
                }
            } catch (NetError ignored) { }
        }
        for (String url : new String[]{"https://ipapi.co/json/", "https://ipwho.is/"}) {
            try {
                JSONObject d = jobj(url, null);
                if (has(d, "latitude")) {
                    JSONObject p = reverse(s, d.optDouble("latitude"), d.optDouble("longitude"));
                    put(p, "how", "This is worked out from your internet connection, so it may only be "
                        + "your city. Turn on Location in the phone's settings for better results.");
                    return p;
                }
            } catch (NetError ignored) { }
        }
        throw new NetError("Couldn't find your location. Type your address instead.");
    }

    // ---------- weather ----------

    /** The weather and alerts got for one place, and why either is
     *  missing. alerts null means they are not known, which is never the
     *  same as none. */
    static final class Weather {
        JSONObject weather;
        List<JSONObject> alerts;
        boolean alertsAsked;
        String weatherError = "", alertsError = "";
        long when;
    }

    /** Get the weather and the alerts for a place. They are asked for
     *  separately, so that one of them failing never hides the other: a
     *  tornado warning still gets through when the weather service is down. */
    static Weather fetchAll(JSONObject s, JSONObject p, boolean alerts) {
        Weather got = new Weather();
        try {
            got.weather = getWeather(s, p.optDouble("lat"), p.optDouble("lon"));
        } catch (Exception e) {
            got.weatherError = why(e);
        }
        if (alerts) {
            got.alertsAsked = true;
            try {
                got.alerts = getAlerts(s, p, got.weather == null ? null : str(got.weather, "zone"));
            } catch (Exception e) {
                got.alertsError = why(e);
            }
        }
        got.when = System.currentTimeMillis() / 1000;
        return got;
    }

    /** Sentences for things that failed. failed is a list of name and
     *  reason. Names with the same reason share a sentence, such as
     *  "Couldn't get the weather for Home and Work. reason." */
    static List<String> couldnt(String what, List<String[]> failed) {
        Map<String, List<String>> byReason = new LinkedHashMap<>();
        for (String[] f : failed) {
            if (!byReason.containsKey(f[1])) byReason.put(f[1], new ArrayList<>());
            byReason.get(f[1]).add(f[0]);
        }
        List<String> out = new ArrayList<>();
        for (Map.Entry<String, List<String>> e : byReason.entrySet()) {
            List<String> n = e.getValue();
            String names = n.size() == 1 ? n.get(0)
                : join(", ", n.subList(0, n.size() - 1)) + " and " + n.get(n.size() - 1);
            out.add("Couldn't " + what + " " + names + ". " + e.getKey().replaceAll("\\.+$", "") + ".");
        }
        return out;
    }

    static final Map<Integer, String> WMO = new LinkedHashMap<>();
    static {
        Object[] w = {0, "clear sky", 1, "mostly clear", 2, "partly cloudy", 3, "cloudy", 45, "fog",
            48, "freezing fog", 51, "light drizzle", 53, "drizzle", 55, "heavy drizzle",
            56, "light freezing drizzle", 57, "freezing drizzle", 61, "light rain", 63, "rain",
            65, "heavy rain", 66, "light freezing rain", 67, "freezing rain", 71, "light snow",
            73, "snow", 75, "heavy snow", 77, "snow grains", 80, "light rain showers",
            81, "rain showers", 82, "heavy rain showers", 85, "snow showers",
            86, "heavy snow showers", 95, "thunderstorms", 96, "thunderstorms with hail",
            99, "thunderstorms with heavy hail"};
        for (int i = 0; i < w.length; i += 2) WMO.put((Integer) w[i], (String) w[i + 1]);
    }

    static String wmoText(int code) {
        String t = WMO.get(code);
        return t == null ? "unknown" : t;
    }

    static String wmoKind(int code) {
        if (code == 0 || code == 1) return "clear";
        if (code == 2 || code == 3) return "cloudy";
        if (code == 45 || code == 48) return "fog";
        if (code == 71 || code == 73 || code == 75 || code == 77 || code == 85 || code == 86) return "snow";
        if (code == 95 || code == 96 || code == 99) return "storm";
        if (code >= 51) return "rain";
        return "other";
    }

    static String googleKind(String t) {
        t = t == null ? "" : t.toUpperCase(Locale.US);
        if (t.contains("THUNDER")) return "storm";
        if (t.contains("SNOW") || t.contains("FLURR") || t.contains("HAIL")) return "snow";
        if (t.contains("RAIN") || t.contains("SHOWER") || t.contains("DRIZZLE")) return "rain";
        if (t.equals("CLEAR") || t.equals("MOSTLY_CLEAR")) return "clear";
        if (t.contains("CLOUD")) return "cloudy";
        if (t.contains("FOG") || t.contains("HAZE")) return "fog";
        return "other";
    }

    /** The kinds of weather in which something falls. */
    static boolean wetKind(String kind) {
        return kind.equals("rain") || kind.equals("storm") || kind.equals("snow");
    }

    /** What to call what falls: "snow", "rain", or "rain or snow" when the
     *  service only gave a chance and it is cold enough for either. The
     *  services give one chance for all of them, so it can't be called
     *  rain every time. temp may be null. */
    static String wetWord(String kind, Object temp, String unit) {
        if ("snow".equals(kind)) return "snow";
        int cold = "°C".equals(unit) ? 3 : 37;
        if (!wetKind(kind == null ? "" : kind) && temp instanceof Number && ((Number) temp).doubleValue() <= cold)
            return "rain or snow";
        return "rain";
    }

    static String cap(String t) {
        return t.isEmpty() ? t : Character.toUpperCase(t.charAt(0)) + t.substring(1);
    }

    private static Object gDeg(JSONObject t) {
        if (t == null || !has(t, "degrees")) return null;
        return (int) Math.round(t.optDouble("degrees"));
    }

    private static Object gChance(JSONObject x) {
        JSONObject p = obj(x, "probability");
        return has(p, "percent") ? p.optInt("percent") : null;
    }

    private static String[] gCond(JSONObject c) {
        String text = str(obj(c, "description"), "text");
        if (text.isEmpty()) text = humanize(str(c, "type"));
        return new String[]{text.toLowerCase(Locale.US), googleKind(str(c, "type"))};
    }

    static JSONObject googleWeather(String key, double lat, double lon, boolean metric) throws NetError {
        String base = "https://weather.googleapis.com/v1/";
        Map<String, String> p = params("key", key, "location.latitude", lat, "location.longitude", lon,
            "unitsSystem", metric ? "METRIC" : "IMPERIAL");
        JSONObject cur = jobj(base + "currentConditions:lookup", p);
        Map<String, String> ph = new LinkedHashMap<>(p);
        ph.put("hours", "24");
        ph.put("pageSize", "24");
        JSONObject hrs = jobj(base + "forecast/hours:lookup", ph);
        Map<String, String> pd = new LinkedHashMap<>(p);
        pd.put("days", "7");
        pd.put("pageSize", "7");
        JSONObject days = jobj(base + "forecast/days:lookup", pd);

        String[] tk = gCond(obj(cur, "weatherCondition"));
        String zone = str(obj(cur, "timeZone"), "id");
        JSONObject wind = obj(cur, "wind");
        double speed = obj(wind, "speed").optDouble("value", 0);
        String card = humanize(str(obj(wind, "direction"), "cardinal"));
        String unit = metric ? "kilometers an hour" : "miles an hour";
        JSONObject now = o("text", tk[0], "kind", tk[1], "temp", gDeg(obj(cur, "temperature")),
            "feels", gDeg(obj(cur, "feelsLikeTemperature")),
            "humidity", has(cur, "relativeHumidity") ? cur.optInt("relativeHumidity") : null,
            "wind", speed == 0 || Double.isNaN(speed) ? "calm" : "from the " + card + " at " + Math.round(speed) + " " + unit,
            "rain_chance", gChance(obj(cur, "precipitation")),
            "uv", has(cur, "uvIndex") ? cur.optDouble("uvIndex") : null,
            "is_day", cur.optBoolean("isDaytime", true));
        JSONArray hours = new JSONArray();
        JSONArray fh = arr(hrs, "forecastHours");
        for (int i = 0; i < fh.length(); i++) {
            JSONObject h = fh.optJSONObject(i);
            String[] c = gCond(obj(h, "weatherCondition"));
            Object ch = gChance(obj(h, "precipitation"));
            hours.put(o("label", fmtHour(obj(h, "displayDateTime").optInt("hours", 0)),
                "text", c[0], "kind", c[1], "temp", gDeg(obj(h, "temperature")),
                "rain_chance", ch == null ? 0 : ch));
        }
        JSONArray outDays = new JSONArray();
        JSONArray fd = arr(days, "forecastDays");
        for (int i = 0; i < fd.length(); i++) {
            JSONObject d = fd.optJSONObject(i);
            JSONObject dd = obj(d, "displayDate");
            String label;
            try {
                label = LocalDate.of(dd.getInt("year"), dd.getInt("month"), dd.getInt("day"))
                    .format(DateTimeFormatter.ofPattern("EEEE, MMMM d", Locale.US));
            } catch (Exception e) {
                label = "Day " + (i + 1);
            }
            JSONObject day = obj(d, "daytimeForecast"), night = obj(d, "nighttimeForecast");
            String[] c = gCond(obj(day, "weatherCondition"));
            JSONObject sun = obj(d, "sunEvents");
            Object a = gChance(obj(day, "precipitation")), b = gChance(obj(night, "precipitation"));
            int rc = Math.max(a == null ? 0 : (Integer) a, b == null ? 0 : (Integer) b);
            outDays.put(o("label", label, "text", c[0], "kind", c[1],
                "hi", gDeg(obj(d, "maxTemperature")), "lo", gDeg(obj(d, "minTemperature")),
                "rain_chance", rc,
                "sunrise", has(sun, "sunriseTime") ? timeOnly(fmtLocalTime(str(sun, "sunriseTime"), zone, false)) : "",
                "sunset", has(sun, "sunsetTime") ? timeOnly(fmtLocalTime(str(sun, "sunsetTime"), zone, false)) : "",
                "uv", null));
        }
        // The unit goes with the numbers, so that a later change of the
        // Units setting can't put the wrong name on numbers fetched before it.
        return o("now", now, "hours", hours, "days", outDays, "source", "Google Weather",
            "unit", metric ? "°C" : "°F", "zone", zone);
    }

    private static String timeOnly(String s) {
        int i = s.indexOf(' ');
        return i < 0 ? s : s.substring(i + 1);
    }

    private static String hhmm(String iso) {
        // "2026-12-03T07:05" to "7:05 AM"
        try {
            int h = Integer.parseInt(iso.substring(11, 13));
            return fmtHour(h).replace(" ", ":" + iso.substring(14, 16) + " ");
        } catch (Exception e) {
            return "";
        }
    }

    /** A number that must be there. A missing one means the answer can't be used. */
    private static int need(JSONArray a, int i) {
        double v = a.optDouble(i);
        if (a.isNull(i) || Double.isNaN(v)) throw new IllegalStateException("missing");
        return (int) Math.round(v);
    }

    private static int need(JSONObject o, String k) {
        double v = o.optDouble(k);
        if (!has(o, k) || Double.isNaN(v)) throw new IllegalStateException("missing");
        return (int) Math.round(v);
    }

    /** A weather code's words and kind; a missing code is "unknown". */
    private static String[] wmo(JSONArray codes, int i) {
        if (codes.isNull(i) || i >= codes.length()) return new String[]{"unknown", "other"};
        int c = codes.optInt(i);
        return new String[]{wmoText(c), wmoKind(c)};
    }

    static JSONObject openMeteo(double lat, double lon, boolean metric) throws NetError {
        Map<String, String> p = params("latitude", lat, "longitude", lon, "timezone", "auto", "forecast_days", 7,
            "current", "temperature_2m,apparent_temperature,relative_humidity_2m,weather_code,"
                + "wind_speed_10m,wind_direction_10m,is_day,precipitation",
            "hourly", "temperature_2m,precipitation_probability,weather_code",
            "daily", "weather_code,temperature_2m_max,temperature_2m_min,"
                + "precipitation_probability_max,sunrise,sunset,uv_index_max");
        if (!metric) {
            p.put("temperature_unit", "fahrenheit");
            p.put("wind_speed_unit", "mph");
        }
        JSONObject d = jobj("https://api.open-meteo.com/v1/forecast", p);
        try {
            return readOpenMeteo(d, metric);
        } catch (RuntimeException e) {
            // An answer with pieces missing. Say that in plain words.
            throw new NetError("Open-Meteo sent a forecast with pieces missing.");
        }
    }

    private static JSONObject readOpenMeteo(JSONObject d, boolean metric) {
        JSONObject c = obj(d, "current");
        JSONObject hourly = obj(d, "hourly");
        JSONArray times = arr(hourly, "time");
        String ct = str(c, "time");
        String here = (ct.length() >= 13 ? ct.substring(0, 13) : ct) + ":00";
        int start = 0;
        for (int i = 0; i < times.length(); i++) {
            if (times.optString(i).compareTo(here) >= 0) {
                start = i;
                break;
            }
        }
        String unit = metric ? "kilometers an hour" : "miles an hour";
        long speed = Math.round(c.optDouble("wind_speed_10m", 0));
        JSONArray pc = arr(hourly, "precipitation_probability");
        JSONObject dd = obj(d, "daily");
        JSONArray nowCode = new JSONArray().put(has(c, "weather_code") ? c.opt("weather_code") : JSONObject.NULL);
        String[] nc = wmo(nowCode, 0);
        JSONObject now = o("text", nc[0], "kind", nc[1],
            "temp", need(c, "temperature_2m"),
            "feels", has(c, "apparent_temperature") ? (Object) need(c, "apparent_temperature") : null,
            "humidity", has(c, "relative_humidity_2m") ? c.optInt("relative_humidity_2m") : null,
            "wind", speed == 0 ? "calm" : "from the " + compass(c.optDouble("wind_direction_10m", 0), 16) + " at " + speed + " " + unit,
            "rain_chance", start < pc.length() && !pc.isNull(start) ? pc.optInt(start) : null,
            // Open-Meteo is asked for each day's highest UV index, not the
            // one right now, so it goes with the day and not here.
            "uv", null,
            "is_day", c.optInt("is_day", 1) != 0);
        JSONArray hours = new JSONArray();
        JSONArray codes = arr(hourly, "weather_code"), temps = arr(hourly, "temperature_2m");
        for (int i = start; i < Math.min(start + 24, times.length()); i++) {
            String[] hc = wmo(codes, i);
            int hour = Integer.parseInt(times.optString(i).substring(11, 13));
            hours.put(o("label", fmtHour(hour), "text", hc[0], "kind", hc[1], "temp", need(temps, i),
                "rain_chance", pc.isNull(i) ? 0 : pc.optInt(i)));
        }
        JSONArray days = new JSONArray();
        JSONArray dt = arr(dd, "time");
        JSONArray pmax = arr(dd, "precipitation_probability_max"), uv = arr(dd, "uv_index_max");
        for (int i = 0; i < dt.length(); i++) {
            String[] dc = wmo(arr(dd, "weather_code"), i);
            days.put(o("label", LocalDate.parse(dt.optString(i)).format(DateTimeFormatter.ofPattern("EEEE, MMMM d", Locale.US)),
                "text", dc[0], "kind", dc[1],
                "hi", need(arr(dd, "temperature_2m_max"), i),
                "lo", need(arr(dd, "temperature_2m_min"), i),
                "rain_chance", pmax.isNull(i) ? 0 : pmax.optInt(i),
                // "" when there is no sunrise or sunset that day, as near the poles.
                "sunrise", hhmm(arr(dd, "sunrise").optString(i, "")),
                "sunset", hhmm(arr(dd, "sunset").optString(i, "")),
                "uv", uv.isNull(i) ? null : uv.optDouble(i)));
        }
        return o("now", now, "hours", hours, "days", days, "source", "Open-Meteo",
            "unit", metric ? "°C" : "°F", "zone", str(d, "timezone"));
    }

    static JSONObject getWeather(JSONObject s, double lat, double lon) throws NetError {
        String key = key(s);
        boolean metric = s.optBoolean("metric");
        String note = "";
        if (!key.isEmpty()) {
            try {
                return put(googleWeather(key, lat, lon, metric), "at", System.currentTimeMillis() / 1000);
            } catch (Exception e) {
                note = "Google Weather didn't work (" + why(e) + "), so this is from Open-Meteo.";
            }
        }
        JSONObject w = openMeteo(lat, lon, metric);
        put(w, "note", note, "at", System.currentTimeMillis() / 1000);
        return w;
    }

    static List<JSONObject> googleAlerts(String key, double lat, double lon, String zone) throws NetError {
        JSONObject d = jobj("https://weather.googleapis.com/v1/publicAlerts:lookup",
            params("key", key, "location.latitude", lat, "location.longitude", lon, "languageCode", "en"));
        List<JSONObject> out = new ArrayList<>();
        JSONArray as = arr(d, "weatherAlerts");
        for (int i = 0; i < as.length(); i++) {
            JSONObject a = as.optJSONObject(i);
            String title = str(obj(a, "alertTitle"), "text");
            Object instr = a.opt("instruction");
            String instruction;
            if (instr instanceof JSONArray) {
                List<String> l = new ArrayList<>();
                for (int j = 0; j < ((JSONArray) instr).length(); j++) l.add(((JSONArray) instr).optString(j));
                instruction = join(" ", l);
            } else instruction = instr == null || instr == JSONObject.NULL ? "" : String.valueOf(instr);
            String id = str(a, "alertId");
            out.add(o("id", id.isEmpty() ? title : id,
                "title", title.isEmpty() ? humanize(str(a, "eventType")) : title,
                "severity", humanize(str(a, "severity")), "area", str(a, "areaName"),
                "desc", str(a, "description"), "instruction", instruction,
                "ends", has(a, "expirationTime") ? fmtLocalTime(str(a, "expirationTime"), zone, true) : ""));
        }
        return out;
    }

    static List<JSONObject> nwsAlerts(double lat, double lon, String zone) throws NetError {
        Map<String, String> h = new LinkedHashMap<>();
        h.put("Accept", "application/geo+json");
        JSONObject d = jobj("https://api.weather.gov/alerts/active",
            params("point", String.format(Locale.US, "%.4f,%.4f", lat, lon)), null, h);
        List<JSONObject> out = new ArrayList<>();
        JSONArray fs = arr(d, "features");
        for (int i = 0; i < fs.length(); i++) {
            JSONObject f = fs.optJSONObject(i);
            JSONObject p = obj(f, "properties");
            String id = str(p, "id");
            String title = str(p, "headline");
            if (title.isEmpty()) title = str(p, "event");
            if (title.isEmpty()) title = "Weather alert";
            String ends = str(p, "ends");
            if (ends.isEmpty()) ends = str(p, "expires");
            out.add(o("id", id.isEmpty() ? str(f, "id") : id, "title", title, "event", str(p, "event"),
                "severity", str(p, "severity").toLowerCase(Locale.US), "area", str(p, "areaDesc"),
                "desc", str(p, "description").replace("\n", " "),
                "instruction", str(p, "instruction").replace("\n", " "),
                "ends", ends.isEmpty() ? "" : fmtLocalTime(ends, zone, true)));
        }
        return out;
    }

    /** The weather alerts for a place: a list, empty when there are none.
     *  null when no service covers the place. That is not the same as none,
     *  and neither is a failure, which is passed on to the caller. zone is
     *  the place's time zone when it is known; the alerts' end times are
     *  given on that clock. */
    static List<JSONObject> getAlerts(JSONObject s, JSONObject place, String zone) throws NetError {
        String key = key(s);
        String c = str(place, "country");
        boolean us = c.isEmpty() || c.equalsIgnoreCase("US");
        if (!key.isEmpty()) {
            try {
                return googleAlerts(key, place.optDouble("lat"), place.optDouble("lon"), zone);
            } catch (NetError e) {
                // Inside the United States the Weather Service can still be
                // asked. Anywhere else Google was the only one to ask.
                if (!us) throw e;
            }
        }
        if (!us) return null;
        return nwsAlerts(place.optDouble("lat"), place.optDouble("lon"), zone);
    }

    /** What to say when the alerts for a place are not known. Not known is
     *  never said as "no alerts". */
    static String alertsUnknown(JSONObject s, JSONObject p, Weather got) {
        if (got != null && !got.alertsError.isEmpty())
            return "Weather alerts for " + str(p, "name") + " couldn't be checked. " + got.alertsError;
        if (got != null && got.alertsAsked)
            return "Weather alerts aren't available for " + str(p, "name") + ". Outside the United States they need a Google key.";
        return "Still checking the weather alerts for " + str(p, "name") + ".";
    }

    // ---------- places nearby ----------

    static int categoryIndex(String name) {
        for (int i = 0; i < CATEGORY_NAMES.length; i++) if (CATEGORY_NAMES[i].equals(name)) return i;
        return 0;
    }

    static final Map<String, String> FUEL_NAMES = new LinkedHashMap<>();
    static {
        String[] f = {"REGULAR_UNLEADED", "regular", "MIDGRADE", "mid-grade", "PREMIUM", "premium",
            "DIESEL", "diesel", "E85", "E85", "E80", "E80", "E100", "E100", "LPG", "propane",
            "SP91", "unleaded 91", "SP95", "unleaded 95", "SP98", "unleaded 98", "SP100", "unleaded 100",
            "TRUCK_DIESEL", "truck diesel", "METHANE", "methane", "BIO_DIESEL", "biodiesel"};
        for (int i = 0; i < f.length; i += 2) FUEL_NAMES.put(f[i], f[i + 1]);
    }

    /** Google's price, like {"currencyCode": "USD", "units": "4", "nanos": 500000000}. */
    static String money(JSONObject p) {
        double amount = p.optLong("units", 0) + p.optLong("nanos", 0) / 1e9;
        String code = str(p, "currencyCode");
        return code.equals("USD") ? String.format(Locale.US, "$%,.2f", amount)
            : String.format(Locale.US, "%,.2f %s", amount, code).trim();
    }

    /** Google's gas prices, like "regular $3.19, diesel $3.79". */
    static String gasPrices(JSONObject fuel) {
        List<String> out = new ArrayList<>();
        JSONArray fp = arr(fuel, "fuelPrices");
        for (int i = 0; i < fp.length(); i++) {
            JSONObject f = fp.optJSONObject(i);
            if (f == null || !has(f, "price")) continue;
            String type = str(f, "type");
            out.add((FUEL_NAMES.containsKey(type) ? FUEL_NAMES.get(type) : humanize(type)) + " " + money(obj(f, "price")));
        }
        return join(", ", out);
    }

    static final Pattern GAS_WORDS = Pattern.compile("\\bgas\\b|fuel", Pattern.CASE_INSENSITIVE);

    static List<JSONObject> googlePlaces(String key, double lat, double lon, String category, double radiusM, String query) throws NetError {
        String fields = "places.displayName,places.formattedAddress,places.shortFormattedAddress,"
            + "places.location,places.primaryTypeDisplayName,places.rating,"
            + "places.currentOpeningHours.openNow,places.nationalPhoneNumber";
        if ("Gas stations".equals(category) || (query != null && GAS_WORDS.matcher(query).find()))
            fields += ",places.fuelOptions";
        Map<String, String> head = new LinkedHashMap<>();
        head.put("X-Goog-Api-Key", key);
        head.put("X-Goog-FieldMask", fields);
        JSONObject circle = o("circle", o("center", o("latitude", lat, "longitude", lon),
            "radius", Math.min(radiusM, 50000.0)));
        JSONObject d;
        if (query != null) {
            d = jobj("https://places.googleapis.com/v1/places:searchText", null,
                o("textQuery", query, "pageSize", 20, "locationBias", circle), head);
        } else {
            JSONObject body = o("maxResultCount", 20, "locationRestriction", circle, "rankPreference", "DISTANCE");
            String[] types = CATEGORY_GOOGLE[categoryIndex(category)];
            if (types.length > 0) {
                JSONArray t = new JSONArray();
                for (String x : types) t.put(x);
                put(body, "includedTypes", t);
            }
            d = jobj("https://places.googleapis.com/v1/places:searchNearby", null, body, head);
        }
        List<JSONObject> out = new ArrayList<>();
        JSONArray ps = arr(d, "places");
        for (int i = 0; i < ps.length(); i++) {
            JSONObject p = ps.optJSONObject(i);
            JSONObject loc = obj(p, "location");
            if (!has(loc, "latitude")) continue;
            String name = str(obj(p, "displayName"), "text");
            String addr = str(p, "shortFormattedAddress");
            if (addr.isEmpty()) addr = str(p, "formattedAddress");
            JSONObject hours = obj(p, "currentOpeningHours");
            out.add(o("name", name.isEmpty() ? "Unnamed place" : name,
                "kind", str(obj(p, "primaryTypeDisplayName"), "text").toLowerCase(Locale.US),
                "address", addr, "lat", loc.optDouble("latitude"), "lon", loc.optDouble("longitude"),
                "open", has(hours, "openNow") ? hours.optBoolean("openNow") : null,
                "rating", has(p, "rating") ? p.optDouble("rating") : null,
                "phone", str(p, "nationalPhoneNumber"), "hours", "", "iata", "",
                "gas", gasPrices(obj(p, "fuelOptions"))));
        }
        return out;
    }

    static List<JSONObject> nominatimPlaces(double lat, double lon, String category, double radiusM, String query) throws NetError {
        double dlat = radiusM / 111320;
        double dlon = radiusM / (111320 * Math.max(0.1, Math.cos(Math.toRadians(lat))));
        String box = (lon - dlon) + "," + (lat + dlat) + "," + (lon + dlon) + "," + (lat - dlat);
        String[] words = query != null ? new String[]{query} : CATEGORY_WORDS[categoryIndex(category)];
        List<JSONObject> out = new ArrayList<>();
        for (String w : words) {
            JSONArray d = jarr("https://nominatim.openstreetmap.org/search",
                params("q", w, "format", "jsonv2", "addressdetails", 1, "extratags", 1,
                    "limit", 40, "bounded", 1, "viewbox", box));
            for (int i = 0; i < d.length(); i++) {
                JSONObject r = d.optJSONObject(i);
                if (str(r, "name").isEmpty()) continue;
                JSONObject a = obj(r, "address"), x = obj(r, "extratags");
                String street = join(" ", str(a, "house_number"), str(a, "road"));
                String city = str(a, "city");
                if (city.isEmpty()) city = str(a, "town");
                if (city.isEmpty()) city = str(a, "village");
                String name = str(r, "name");
                if (!str(x, "iata").isEmpty()) name += " (" + str(x, "iata") + ")";
                String kind = humanize(str(r, "type"));
                if (kind.equals("aerodrome") || kind.equals("yes"))
                    kind = str(r, "type").equals("aerodrome") ? "airport" : humanize(str(r, "category"));
                out.add(o("name", name, "kind", kind, "address", join(", ", street, city),
                    "lat", Double.parseDouble(str(r, "lat")), "lon", Double.parseDouble(str(r, "lon")),
                    "open", null, "rating", null, "phone", str(x, "phone"),
                    "hours", str(x, "opening_hours"), "iata", str(x, "iata")));
            }
        }
        return out;
    }

    // Public copies of the OpenStreetMap database. Any of them can be busy
    // or broken for a while, so they are asked in turn.
    static final String[] OVERPASS = {"https://overpass-api.de/api/interpreter",
        "https://overpass.private.coffee/api/interpreter",
        "https://maps.mail.ru/osm/tools/overpass/api/interpreter"};

    static List<JSONObject> overpassPlaces(double lat, double lon, String category, double radiusM, String query) throws NetError {
        int r = (int) Math.min(radiusM, 50000);
        StringBuilder parts = new StringBuilder();
        String around = "(around:" + r + "," + lat + "," + lon + ");";
        if (query != null) {
            String words = query.replaceAll("[^\\w\\s'&-]", " ").trim();
            String pattern = words.replace("'", "").replaceAll("\\s+", ".*");
            parts.append("nwr[\"name\"~\"").append(pattern).append("\",i]").append(around);
            parts.append("nwr[\"brand\"~\"").append(pattern).append("\",i]").append(around);
        } else {
            for (String f : CATEGORY_OSM[categoryIndex(category)]) parts.append("nwr").append(f).append("[\"name\"]").append(around);
        }
        String q = "[out:json][timeout:25];(" + parts + ");out center tags 200;";
        JSONObject d = null;
        NetError last = null;
        for (String url : OVERPASS) {
            try {
                Object got = json(url, null, "data=" + enc(q), null, 40);
                if (got instanceof JSONObject) {
                    d = (JSONObject) got;
                    break;
                }
            } catch (NetError e) {
                last = e;
            }
        }
        if (d == null) throw last != null ? last : new NetError("The map database didn't answer.");
        List<JSONObject> out = new ArrayList<>();
        JSONArray els = arr(d, "elements");
        for (int i = 0; i < els.length(); i++) {
            JSONObject el = els.optJSONObject(i);
            JSONObject t = obj(el, "tags");
            double la = has(el, "lat") ? el.optDouble("lat") : obj(el, "center").optDouble("lat");
            double lo = has(el, "lon") ? el.optDouble("lon") : obj(el, "center").optDouble("lon");
            if (Double.isNaN(la) || str(t, "name").isEmpty()) continue;
            String kind = "";
            for (String k : new String[]{"amenity", "shop", "cuisine", "leisure", "tourism", "railway", "highway",
                "public_transport", "aeroway"}) {
                String v = str(t, k);
                if (!v.isEmpty() && !v.equals("yes")) {
                    kind = humanize(v).replace(";", ", ");
                    break;
                }
            }
            if (kind.equals("aerodrome")) kind = "airport";
            String street = join(" ", str(t, "addr:housenumber"), str(t, "addr:street"));
            String name = str(t, "name");
            if (!str(t, "iata").isEmpty()) name += " (" + str(t, "iata") + ")";
            out.add(o("name", name, "kind", kind, "address", join(", ", street, str(t, "addr:city")),
                "lat", la, "lon", lo, "open", null, "rating", null, "phone", str(t, "phone"),
                "hours", str(t, "opening_hours"), "iata", str(t, "iata")));
        }
        return out;
    }

    static List<JSONObject> osmPlaces(double lat, double lon, String category, double radiusM, String query) throws NetError {
        try {
            return nominatimPlaces(lat, lon, category, radiusM, query);
        } catch (NetError e) {
            return overpassPlaces(lat, lon, category, radiusM, query);
        }
    }

    /** Places near a point, nearest first, each with its distance and
     *  direction. Returns {places, source, note}. */
    static Object[] findPlaces(JSONObject s, double lat, double lon, String category, double radiusM, String query) throws NetError {
        String key = key(s);
        List<JSONObject> found = null;
        String note = "", source = "OpenStreetMap";
        if (!key.isEmpty()) {
            try {
                found = googlePlaces(key, lat, lon, category, radiusM, query);
                source = "Google Places";
            } catch (NetError e) {
                note = "Google Places didn't work (" + e.getMessage() + "), so these are from OpenStreetMap.";
            }
        }
        if (found == null) found = osmPlaces(lat, lon, category, radiusM, query);
        Set<String> seen = new HashSet<>();
        List<JSONObject> out = new ArrayList<>();
        for (JSONObject p : found) {
            double m = milesBetween(lat, lon, p.optDouble("lat"), p.optDouble("lon"));
            put(p, "miles", m, "dir", compass(bearing(lat, lon, p.optDouble("lat"), p.optDouble("lon"))));
            String k = str(p, "name").toLowerCase(Locale.US) + String.format(Locale.US, "|%.3f|%.3f", p.optDouble("lat"), p.optDouble("lon"));
            if (seen.add(k)) out.add(p);
        }
        Collections.sort(out, (a, b) -> Double.compare(a.optDouble("miles"), b.optDouble("miles")));
        if (query != null) {
            // A text search may reach well past the circle; keep what's close.
            List<JSONObject> close = new ArrayList<>();
            for (JSONObject p : out) if (p.optDouble("miles") * 1609.344 <= radiusM * 1.5) close.add(p);
            if (!close.isEmpty()) out = close;
        }
        if (out.size() > 60) out = new ArrayList<>(out.subList(0, 60));
        return new Object[]{out, source, note};
    }

    @SuppressWarnings("unchecked")
    static List<JSONObject> places(Object[] found) {
        return (List<JSONObject>) found[0];
    }

    static final String AIRPORTS_URL = "https://davidmegginson.github.io/ourairports-data/airports.csv";
    private static final List<JSONObject> AIRPORTS = new ArrayList<>();

    /** Airports with passenger flights, from OurAirports (public domain).
     *  Downloaded once, kept for 90 days. */
    static synchronized List<JSONObject> airportList(File cacheDir) throws NetError, IOException {
        if (!AIRPORTS.isEmpty()) return AIRPORTS;
        File f = new File(cacheDir, "airports.csv");
        boolean fresh = f.exists() && System.currentTimeMillis() - f.lastModified() < 90L * 86400 * 1000;
        if (!fresh) {
            byte[] data = fetch(AIRPORTS_URL, null, null, null, null, 90);
            File tmp = new File(cacheDir, "airports.csv.new");
            try (FileOutputStream os = new FileOutputStream(tmp)) {
                os.write(data);
            }
            if (!tmp.renameTo(f)) throw new IOException("Couldn't save the airport list.");
        }
        try (BufferedReader r = new BufferedReader(new InputStreamReader(new FileInputStream(f), StandardCharsets.UTF_8))) {
            List<String> head = csv(r.readLine());
            int iType = head.indexOf("type"), iName = head.indexOf("name"), iLat = head.indexOf("latitude_deg"),
                iLon = head.indexOf("longitude_deg"), iCity = head.indexOf("municipality"),
                iSched = head.indexOf("scheduled_service"), iIata = head.indexOf("iata_code");
            String line;
            while ((line = r.readLine()) != null) {
                List<String> c = csv(line);
                if (c.size() <= Math.max(iIata, Math.max(iSched, iCity))) continue;
                String type = c.get(iType);
                if (!c.get(iSched).equals("yes") || c.get(iIata).isEmpty()) continue;
                if (!(type.equals("large_airport") || type.equals("medium_airport") || type.equals("small_airport"))) continue;
                try {
                    AIRPORTS.add(o("name", c.get(iName) + " (" + c.get(iIata) + ")", "iata", c.get(iIata),
                        "big", type.equals("large_airport"), "lat", Double.parseDouble(c.get(iLat)),
                        "lon", Double.parseDouble(c.get(iLon)), "city", c.get(iCity), "kind", "airport"));
                } catch (NumberFormatException ignored) { }
            }
        }
        return AIRPORTS;
    }

    /** One line of a CSV file, split into its fields. */
    static List<String> csv(String line) {
        List<String> out = new ArrayList<>();
        if (line == null) return out;
        StringBuilder b = new StringBuilder();
        boolean q = false;
        for (int i = 0; i < line.length(); i++) {
            char ch = line.charAt(i);
            if (q) {
                if (ch == '"') {
                    if (i + 1 < line.length() && line.charAt(i + 1) == '"') {
                        b.append('"');
                        i++;
                    } else q = false;
                } else b.append(ch);
            } else if (ch == '"') q = true;
            else if (ch == ',') {
                out.add(b.toString());
                b.setLength(0);
            } else b.append(ch);
        }
        out.add(b.toString());
        return out;
    }

    /** The three nearest airports with passenger flights, plus the nearest
     *  big one if it isn't among them. */
    static List<JSONObject> nearestAirports(JSONObject s, File cacheDir, double lat, double lon) {
        List<JSONObject> ports;
        try {
            ports = airportList(cacheDir);
        } catch (Exception e) {
            ports = new ArrayList<>();
        }
        if (!ports.isEmpty()) {
            List<JSONObject> near = new ArrayList<>(ports);
            Collections.sort(near, (a, b) -> Double.compare(
                milesBetween(lat, lon, a.optDouble("lat"), a.optDouble("lon")),
                milesBetween(lat, lon, b.optDouble("lat"), b.optDouble("lon"))));
            List<JSONObject> out = new ArrayList<>(near.subList(0, Math.min(3, near.size())));
            for (JSONObject p : near) {
                if (p.optBoolean("big")) {
                    if (!out.contains(p) && milesBetween(lat, lon, p.optDouble("lat"), p.optDouble("lon")) < 250) out.add(p);
                    break;
                }
            }
            return out;
        }
        Pattern code = Pattern.compile("\\([A-Z]{3}\\)");
        for (int miles : new int[]{60, 120, 250}) {
            List<JSONObject> got;
            try {
                got = places(findPlaces(s, lat, lon, "Airports", miles * 1609.344, null));
            } catch (NetError e) {
                got = new ArrayList<>();
            }
            List<JSONObject> big = new ArrayList<>(), coded = new ArrayList<>();
            for (JSONObject p : got) {
                if (!str(p, "iata").isEmpty() || (str(p, "kind") + str(p, "name")).toLowerCase(Locale.US).contains("airport")) big.add(p);
            }
            for (JSONObject p : big) if (!str(p, "iata").isEmpty() || code.matcher(str(p, "name")).find()) coded.add(p);
            if (!coded.isEmpty()) big = coded;
            if (!big.isEmpty()) return new ArrayList<>(big.subList(0, Math.min(3, big.size())));
        }
        return new ArrayList<>();
    }

    // ---------- directions ----------

    /** One step of the directions: what to do, how far, and how long. */
    static final class Step {
        final String text;
        final double meters, secs;

        Step(String text, double meters, double secs) {
            this.text = text;
            this.meters = meters;
            this.secs = secs;
        }
    }

    /** Something to watch for on the way, so far along the route in meters. */
    static final class Hazard {
        final double at, length;
        final String kind;

        Hazard(double at, double length, String kind) {
            this.at = at;
            this.length = length;
            this.kind = kind;
        }
    }

    /** One way to get there. */
    static final class Route {
        long duration;
        Long normal;                     // the time without traffic, when known
        double meters;
        String summary = "", source = "", note = "";
        String tolls;                    // null: not known; otherwise what they cost
        List<String> warnings = new ArrayList<>();
        List<Step> steps = new ArrayList<>();
        List<double[]> geo = new ArrayList<>();    // the road, as latitude and longitude
        List<Hazard> jams = new ArrayList<>();
        List<Hazard> ahead = new ArrayList<>();
        String aheadNote = "";
        boolean looked;                  // the map database has answered about it
        boolean asking;                  // the map database is being asked about it
        List<Route> alts = new ArrayList<>();
    }

    /** Directions on show: where from and to, and the ways to go. */
    static final class Trip {
        JSONObject a, b;
        double straight;
        List<Route> routes = new ArrayList<>();
        String mode;
        List<JSONObject> others = new ArrayList<>();
        LocalDateTime arrive;            // when you want to get there, or null
        int choice;

        Route route() {
            return routes.get(choice);
        }
    }

    private static long secs(String s) {
        try {
            return (long) Double.parseDouble((s == null || s.isEmpty() ? "0" : s).replace("s", ""));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /** Google's packed list of points, as latitude and longitude pairs. */
    static List<double[]> decodePolyline(String s) {
        List<double[]> pts = new ArrayList<>();
        int i = 0, lat = 0, lon = 0;
        try {
            while (i < s.length()) {
                int[] vals = new int[2];
                for (int n = 0; n < 2; n++) {
                    int shift = 0, res = 0, b;
                    do {
                        b = s.charAt(i++) - 63;
                        res |= (b & 0x1f) << shift;
                        shift += 5;
                    } while (b >= 0x20);
                    vals[n] = (res & 1) != 0 ? ~(res >> 1) : res >> 1;
                }
                lat += vals[0];
                lon += vals[1];
                pts.add(new double[]{lat / 1e5, lon / 1e5});
            }
        } catch (IndexOutOfBoundsException ignored) {
            // A list cut short: keep the points read so far.
        }
        return pts;
    }

    /** How far along the line each point is, in meters. */
    static double[] metersAlong(List<double[]> geo) {
        double[] out = new double[geo.size()];
        for (int i = 1; i < geo.size(); i++) {
            double[] a = geo.get(i - 1), b = geo.get(i);
            out[i] = out[i - 1] + milesBetween(a[0], a[1], b[0], b[1]) * 1609.344;
        }
        return out;
    }

    /** Directions from Google. avoid has tolls, highways and ferries, each
     *  true or false. leaveAt is when you'd leave, in seconds since 1970, or
     *  0 for now. extras asks for other routes, tolls and traffic along the
     *  way; leave it off for checks in the background, which need none. */
    static Route googleRoute(String key, JSONObject origin, JSONObject dest, String mode, boolean metric,
                             JSONObject avoid, long leaveAt, boolean extras) throws NetError {
        JSONObject body = o("origin", where(origin), "destination", where(dest), "travelMode", mode,
            "units", metric ? "METRIC" : "IMPERIAL", "languageCode", "en-US");
        if (extras && !mode.equals("TRANSIT")) put(body, "computeAlternativeRoutes", true);
        if (mode.equals("DRIVE")) {
            put(body, "routingPreference", "TRAFFIC_AWARE");
            if (extras) put(body, "extraComputations", new JSONArray().put("TOLLS").put("TRAFFIC_ON_POLYLINE"));
            JSONObject mods = new JSONObject();
            if (avoid != null) {
                if (avoid.optBoolean("tolls")) put(mods, "avoidTolls", true);
                if (avoid.optBoolean("highways")) put(mods, "avoidHighways", true);
                if (avoid.optBoolean("ferries")) put(mods, "avoidFerries", true);
            }
            if (mods.length() > 0) put(body, "routeModifiers", mods);
        }
        if (leaveAt > System.currentTimeMillis() / 1000 + 120)
            put(body, "departureTime", Instant.ofEpochSecond(leaveAt).toString());
        Map<String, String> head = new LinkedHashMap<>();
        head.put("X-Goog-Api-Key", key);
        head.put("X-Goog-FieldMask", "routes.duration,routes.staticDuration,routes.distanceMeters,routes.description,"
            + "routes.warnings,routes.polyline.encodedPolyline,routes.travelAdvisory,"
            + "routes.legs.steps.navigationInstruction,routes.legs.steps.staticDuration,"
            + "routes.legs.steps.distanceMeters,routes.legs.steps.transitDetails");
        String url = "https://routes.googleapis.com/directions/v2:computeRoutes";
        JSONObject d;
        try {
            d = jobj(url, null, body, head);
        } catch (NetError e) {
            if (!extras) throw e;
            // If Google won't do the extras (tolls, traffic along the way,
            // other routes), ask again for the plain directions.
            body.remove("extraComputations");
            body.remove("computeAlternativeRoutes");
            d = jobj(url, null, body, head);
        }
        JSONArray routes = arr(d, "routes");
        if (routes.length() == 0) throw new NetError("Google found no route between those places.");
        List<Route> out = new ArrayList<>();
        for (int ri = 0; ri < Math.min(3, routes.length()); ri++) {
            JSONObject r = routes.optJSONObject(ri);
            Route x = new Route();
            JSONArray legs = arr(r, "legs");
            for (int i = 0; i < legs.length(); i++) {
                JSONArray ss = arr(legs.optJSONObject(i), "steps");
                for (int j = 0; j < ss.length(); j++) {
                    JSONObject st = ss.optJSONObject(j);
                    String text = str(obj(st, "navigationInstruction"), "instructions");
                    if (has(st, "transitDetails")) {
                        JSONObject td = obj(st, "transitDetails");
                        JSONObject line = obj(td, "transitLine");
                        String name = str(line, "nameShort");
                        if (name.isEmpty()) name = str(line, "name");
                        if (name.isEmpty()) name = "the bus or train";
                        JSONObject stops = obj(td, "stopDetails");
                        text = ("Take " + name + " from " + str(obj(stops, "departureStop"), "name") + " to "
                            + str(obj(stops, "arrivalStop"), "name") + ", " + str(td, "stopCount") + " stops. " + text).trim();
                    }
                    if (!text.isEmpty())
                        x.steps.add(new Step(text.replace("\n", ". "), st.optDouble("distanceMeters", 0),
                            secs(str(st, "staticDuration"))));
                }
            }
            long normal = secs(str(r, "staticDuration"));
            x.duration = secs(str(r, "duration"));
            x.normal = normal == 0 ? null : normal;
            x.meters = r.optDouble("distanceMeters", 0);
            x.summary = str(r, "description");
            JSONArray warn = arr(r, "warnings");
            for (int i = 0; i < warn.length(); i++) x.warnings.add(warn.optString(i));
            x.geo = decodePolyline(str(obj(r, "polyline"), "encodedPolyline"));
            JSONObject adv = obj(r, "travelAdvisory");
            if (has(adv, "tollInfo")) {
                JSONArray prices = arr(obj(adv, "tollInfo"), "estimatedPrice");
                List<String> each = new ArrayList<>();
                for (int i = 0; i < prices.length(); i++) each.add(money(prices.optJSONObject(i)));
                x.tolls = each.isEmpty() ? "price unknown" : join(" or ", each);
            }
            if (!x.geo.isEmpty()) {
                double[] along = metersAlong(x.geo);
                JSONArray ivs = arr(adv, "speedReadingIntervals");
                for (int i = 0; i < ivs.length(); i++) {
                    JSONObject iv = ivs.optJSONObject(i);
                    String speed = str(iv, "speed");
                    if (!speed.equals("SLOW") && !speed.equals("TRAFFIC_JAM")) continue;
                    int a = Math.min(iv.optInt("startPolylinePointIndex", 0), along.length - 1);
                    int b = Math.min(iv.optInt("endPolylinePointIndex", a), along.length - 1);
                    x.jams.add(new Hazard(along[a], Math.max(0, along[b] - along[a]),
                        speed.equals("TRAFFIC_JAM") ? "traffic jam" : "slow traffic"));
                }
            }
            x.source = "Google Maps";
            out.add(x);
        }
        Route first = out.get(0);
        first.alts = new ArrayList<>(out.subList(1, out.size()));
        return first;
    }

    private static JSONObject where(JSONObject p) {
        if (has(p, "lat")) return o("location", o("latLng", o("latitude", p.optDouble("lat"), "longitude", p.optDouble("lon"))));
        return o("address", str(p, "address"));
    }

    static String osrmStepText(JSONObject step) {
        JSONObject m = obj(step, "maneuver");
        String kind = str(m, "type"), mod = str(m, "modifier");
        String name = str(step, "name");
        if (name.isEmpty()) name = str(step, "ref");
        String onto = name.isEmpty() ? "" : " onto " + name;
        switch (kind) {
            case "depart":
                return "Head " + compass(m.optDouble("bearing_after", 0)) + (name.isEmpty() ? "" : " on " + name);
            case "arrive":
                return "Arrive at your destination" + (mod.equals("left") || mod.equals("right") ? ". It's on the " + mod : "");
            case "exit roundabout": case "exit rotary":
                // The step before said which exit to take. This step is
                // leaving by that exit; it is not one more turn.
                return "Leave the roundabout" + onto;
            case "roundabout turn":
                if (!mod.isEmpty()) {
                    // A small roundabout that is taken like a plain turn.
                    String way = mod.equals("straight") ? "go straight" : mod.equals("uturn") ? "make a U-turn" : "turn " + mod;
                    return "At the small roundabout, " + way + onto;
                }
                // fall through
            case "roundabout": case "rotary": {
                String ex = str(m, "exit");
                return ex.isEmpty() ? "Go around the roundabout" + onto : "At the roundabout, take exit " + ex + onto;
            }
            case "merge":
                return ("Merge " + mod + onto).replace("  ", " ");
            case "on ramp":
                if (mod.equals("straight")) return "Take the ramp straight ahead" + onto;
                return mod.isEmpty() ? "Take the ramp" + onto : "Take the ramp on the " + mod + onto;
            case "off ramp":
                if (mod.equals("straight")) return "Take the exit straight ahead" + onto;
                return mod.isEmpty() ? "Take the exit" + onto : "Take the exit on the " + mod + onto;
            case "fork":
                return "Keep " + mod + " at the fork" + onto;
            case "end of road":
                return "At the end of the road, turn " + mod + onto;
            case "continue": case "new name":
                if (!mod.equals("uturn"))
                    return "Continue" + (!mod.isEmpty() && !mod.equals("straight") ? " " + mod : "") + onto;
                // fall through
            default:
                if (mod.equals("uturn")) return "Make a U-turn" + onto;
                if (mod.equals("straight")) return "Go straight" + onto;
                return mod.isEmpty() ? "Continue" + onto : "Turn " + mod + onto;
        }
    }

    static Route osrmRoute(JSONObject origin, JSONObject dest, String mode) throws NetError {
        String profile = mode.equals("WALK") ? "routed-foot" : mode.equals("BICYCLE") ? "routed-bike" : "routed-car";
        String url = "https://routing.openstreetmap.de/" + profile + "/route/v1/driving/"
            + origin.optDouble("lon") + "," + origin.optDouble("lat") + ";" + dest.optDouble("lon") + "," + dest.optDouble("lat");
        JSONObject d = jobj(url, params("overview", "full", "geometries", "geojson", "steps", "true",
            "alternatives", "true"));
        if (!str(d, "code").equals("Ok") || arr(d, "routes").length() == 0)
            throw new NetError("No route was found between those places.");
        List<Route> out = new ArrayList<>();
        JSONArray routes = arr(d, "routes");
        for (int ri = 0; ri < Math.min(3, routes.length()); ri++) {
            JSONObject r = routes.optJSONObject(ri);
            Route x = new Route();
            LinkedHashSet<String> names = new LinkedHashSet<>();
            JSONArray legs = arr(r, "legs");
            for (int i = 0; i < legs.length(); i++) {
                JSONArray ss = arr(legs.optJSONObject(i), "steps");
                for (int j = 0; j < ss.length(); j++) {
                    JSONObject st = ss.optJSONObject(j);
                    x.steps.add(new Step(osrmStepText(st), st.optDouble("distance", 0), st.optDouble("duration", 0)));
                    if (!str(st, "name").isEmpty() && st.optDouble("distance", 0) > 1000 && names.size() < 3)
                        names.add(str(st, "name"));
                }
            }
            JSONArray coords = arr(obj(r, "geometry"), "coordinates");
            for (int i = 0; i < coords.length(); i++) {
                JSONArray c = coords.optJSONArray(i);
                if (c != null && c.length() >= 2) x.geo.add(new double[]{c.optDouble(1), c.optDouble(0)});
            }
            x.duration = (long) r.optDouble("duration", 0);
            x.meters = r.optDouble("distance", 0);
            x.summary = join(", ", new ArrayList<>(names));
            x.source = "OpenStreetMap";
            out.add(x);
        }
        Route first = out.get(0);
        first.alts = new ArrayList<>(out.subList(1, out.size()));
        return first;
    }

    /** The avoid settings: tolls, highways and ferries. */
    static JSONObject avoid(JSONObject s) {
        return o("tolls", s.optBoolean("avoid_tolls"), "highways", s.optBoolean("avoid_highways"),
            "ferries", s.optBoolean("avoid_ferries"));
    }

    static Route route(JSONObject s, JSONObject origin, JSONObject dest, String mode, long leaveAt) throws NetError {
        String key = key(s);
        JSONObject avoid = avoid(s);
        if (!key.isEmpty()) {
            try {
                return googleRoute(key, origin, dest, mode, s.optBoolean("metric"), avoid, leaveAt, true);
            } catch (NetError e) {
                if (mode.equals("TRANSIT")) throw e;
                Route r = osrmRoute(origin, dest, mode);
                r.note = "Google directions didn't work (" + e.getMessage() + "), so these are from OpenStreetMap.";
                return r;
            }
        }
        if (mode.equals("TRANSIT"))
            throw new NetError("Bus and train directions need a Google key. Add one in Settings, or use Start navigation in Google Maps.");
        Route r = osrmRoute(origin, dest, mode);
        if (mode.equals("DRIVE") && (avoid.optBoolean("tolls") || avoid.optBoolean("highways") || avoid.optBoolean("ferries")))
            r.note = "Avoiding tolls, highways or ferries needs a Google key. These free directions may use them.";
        return r;
    }

    // ---------- what's ahead on the road ----------

    /** How far along the route each step begins, in meters. */
    static double[] stepStarts(Route r) {
        double[] out = new double[r.steps.size()];
        double total = 0;
        for (int i = 0; i < out.length; i++) {
            out[i] = total;
            total += r.steps.get(i).meters;
        }
        return out;
    }

    /** Which step (counted from 0) a point this far along the route is in. */
    static int stepAt(double[] starts, double meters) {
        int n = 0;
        for (int i = 0; i < starts.length; i++) if (starts[i] <= meters + 1) n = i;
        return n;
    }

    /** The first index whose value is more than x (Python's bisect_right). */
    private static int after(double[] a, double x) {
        int lo = 0, hi = a.length;
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (a[mid] <= x) lo = mid + 1;
            else hi = mid;
        }
        return lo;
    }

    /** The first index whose value is x or more (Python's bisect_left). */
    private static int from(double[] a, double x) {
        int lo = 0, hi = a.length;
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (a[mid] < x) lo = mid + 1;
            else hi = mid;
        }
        return lo;
    }

    /** Bends in the road sharp enough to slow down for: the road turns 55
     *  degrees or more within 160 meters. Turns the directions already tell
     *  you about are left out, and so are slow streets. */
    static List<Hazard> sharpCurves(Route r) {
        List<Hazard> out = new ArrayList<>();
        List<double[]> geo = r.geo;
        if (geo.size() < 3 || r.steps.isEmpty()) return out;
        double[] along = metersAlong(geo);
        double[] starts = stepStarts(r);
        double skipTo = -1;
        for (int i = 1; i < geo.size() - 1; i++) {
            double here = along[i];
            if (here < skipTo) continue;
            int n = stepAt(starts, here);
            Step st = r.steps.get(n);
            boolean fast = st.secs > 0 && st.meters / st.secs >= 13;   // about 30 miles an hour or more
            double nearEnd = Math.min(Math.abs(here - starts[n]), Math.abs(here - (starts[n] + st.meters)));
            if (!fast || nearEnd < 120) continue;
            int j = after(along, here - 80) - 1;
            int k = from(along, here + 80);
            if (j < 0 || k >= geo.size()) continue;
            double[] pj = geo.get(j), pi = geo.get(i), pk = geo.get(k);
            double turn = ((bearing(pi[0], pi[1], pk[0], pk[1]) - bearing(pj[0], pj[1], pi[0], pi[1]) + 540) % 360) - 180;
            if (Math.abs(turn) >= 55) {
                out.add(new Hazard(here, 0, "sharp curve to the " + (turn > 0 ? "right" : "left")));
                skipTo = here + 250;
            }
        }
        return out;
    }

    /** Fewer points that still follow the road closely, so the map
     *  database can be asked about the whole route at once. */
    static List<double[]> simplify(List<double[]> geo, double toleranceM) {
        if (geo.size() < 3) return new ArrayList<>(geo);
        double lat0 = Math.toRadians(geo.get(0)[0]);
        double[] xs = new double[geo.size()], ys = new double[geo.size()];
        for (int i = 0; i < geo.size(); i++) {
            xs[i] = geo.get(i)[1] * 111320 * Math.cos(lat0);
            ys[i] = geo.get(i)[0] * 110540;
        }
        boolean[] keep = new boolean[geo.size()];
        keep[0] = keep[geo.size() - 1] = true;
        List<int[]> todo = new ArrayList<>();
        todo.add(new int[]{0, geo.size() - 1});
        while (!todo.isEmpty()) {
            int[] ab = todo.remove(todo.size() - 1);
            int a = ab[0], b = ab[1];
            double dx = xs[b] - xs[a], dy = ys[b] - ys[a];
            double length = Math.max(1e-9, Math.hypot(dx, dy));
            double far = 0;
            int worst = -1;
            for (int i = a + 1; i < b; i++) {
                double dist = Math.abs(dy * (xs[i] - xs[a]) - dx * (ys[i] - ys[a])) / length;
                if (dist > far) {
                    far = dist;
                    worst = i;
                }
            }
            if (far > toleranceM && worst > 0) {
                keep[worst] = true;
                todo.add(new int[]{a, worst});
                todo.add(new int[]{worst, b});
            }
        }
        List<double[]> out = new ArrayList<>();
        for (int i = 0; i < geo.size(); i++) if (keep[i]) out.add(geo.get(i));
        return out;
    }

    // What OpenStreetMap calls the hazards drivers are warned about.
    static final String[][] HAZARD_TAGS = {
        {"[\"highway\"=\"speed_camera\"]", "speed camera"},
        {"[\"railway\"=\"level_crossing\"]", "railroad crossing"},
        {"[\"traffic_calming\"~\"^(bump|hump|table|cushion)$\"]", "speed bump"},
        {"[\"barrier\"=\"toll_booth\"]", "toll booth"},
    };

    static String hazardKind(JSONObject tags) {
        if (str(tags, "highway").equals("speed_camera")) return "speed camera";
        if (str(tags, "railway").equals("level_crossing")) return "railroad crossing";
        if (str(tags, "traffic_calming").matches("bump|hump|table|cushion")) return "speed bump";
        if (str(tags, "barrier").equals("toll_booth")) return "toll booth";
        return null;
    }

    /** Speed cameras, railroad crossings, speed bumps and toll booths on
     *  the route, from the OpenStreetMap database. Puts them in found and
     *  returns a note to read, or "". */
    static String roadHazards(Route r, List<Hazard> found) {
        List<double[]> geo = r.geo;
        if (geo.isEmpty()) return "";
        if (r.meters > 250000)
            return "Speed cameras, railroad crossings and speed bumps are only looked for on trips under 150 miles.";
        List<double[]> line = simplify(geo, 12);
        if (line.size() > 2500) line = simplify(geo, 40);
        StringBuilder coords = new StringBuilder();
        for (double[] p : line) {
            if (coords.length() > 0) coords.append(',');
            coords.append(String.format(Locale.US, "%.5f,%.5f", p[0], p[1]));
        }
        StringBuilder parts = new StringBuilder();
        for (String[] h : HAZARD_TAGS) parts.append("node").append(h[0]).append("(around:25,").append(coords).append(");");
        String q = "[out:json][timeout:12];(" + parts + ");out body;";
        JSONObject d = null;
        for (String url : OVERPASS) {
            try {
                Object got = json(url, null, "data=" + enc(q), null, 25);
                if (got instanceof JSONObject && ((JSONObject) got).has("elements")) {
                    d = (JSONObject) got;
                    break;
                }
            } catch (NetError ignored) { }
        }
        if (d == null)
            return "Couldn't check for speed cameras, railroad crossings and speed bumps: "
                + "the free map database is busy. Try again later.";
        double[] along = metersAlong(geo);
        List<Hazard> out = new ArrayList<>();
        JSONArray els = arr(d, "elements");
        for (int e = 0; e < els.length(); e++) {
            JSONObject el = els.optJSONObject(e);
            String kind = hazardKind(obj(el, "tags"));
            if (kind == null || !has(el, "lat")) continue;
            double la = el.optDouble("lat"), lo = el.optDouble("lon");
            double c = Math.cos(Math.toRadians(la));
            int best = 0;
            double bestD = Double.MAX_VALUE;
            for (int i = 0; i < geo.size(); i++) {
                double dl = geo.get(i)[0] - la, dn = (geo.get(i)[1] - lo) * c;
                double dd = dl * dl + dn * dn;
                if (dd < bestD) {
                    bestD = dd;
                    best = i;
                }
            }
            out.add(new Hazard(along[best], 0, kind));
        }
        // One railroad crossing can be drawn as two points; keep one.
        Collections.sort(out, (x, y) -> Double.compare(x.at, y.at));
        for (Hazard h : out) {
            Hazard last = found.isEmpty() ? null : found.get(found.size() - 1);
            if (last != null && last.kind.equals(h.kind) && h.at - last.at < 60) continue;
            found.add(h);
        }
        return "";
    }

    /** Everything worth a warning on this route, nearest first. lookUp asks
     *  the map database too, which takes a few seconds. */
    static void whatsAhead(Route r, String mode, boolean lookUp) {
        r.ahead = new ArrayList<>();
        r.aheadNote = "";
        if (!mode.equals("DRIVE") && !mode.equals("BICYCLE")) return;
        if (mode.equals("DRIVE")) r.ahead.addAll(sharpCurves(r));
        if (lookUp) {
            List<Hazard> hz = new ArrayList<>();
            r.aheadNote = roadHazards(r, hz);
            r.ahead.addAll(hz);
            r.looked = true;
        }
        r.ahead.addAll(r.jams);
        Collections.sort(r.ahead, (x, y) -> Double.compare(x.at, y.at));
    }

    // ---------- planning a drive ----------

    static final String[] WEEKDAYS = {"monday", "tuesday", "wednesday", "thursday", "friday", "saturday", "sunday"};
    static final Pattern CLOCK = Pattern.compile("(\\d{1,2})(?::?(\\d{2}))?\\s*(am|pm|a|p)?");

    /** Leave this much early, in seconds, to park and walk in. */
    static final long LEAVE_EARLY = 5 * 60;

    /** A time someone typed, like "5:30 pm", "17:30", "tomorrow 8 am" or
     *  "Friday 9". null if it can't be read. */
    static LocalDateTime parseWhen(String text, LocalDateTime now) {
        String t = text.trim().toLowerCase(Locale.US).replace(".", "");
        LocalDate day = now.toLocalDate();
        int given = 0;   // 0: no day given, 1: today or tomorrow, 2: a day of the week
        if (t.startsWith("today")) {
            t = t.substring(5);
            given = 1;
        } else if (t.startsWith("tomorrow")) {
            t = t.substring(8);
            day = day.plusDays(1);
            given = 1;
        } else {
            for (int i = 0; i < WEEKDAYS.length; i++) {
                String w = WEEKDAYS[i];
                boolean whole = t.startsWith(w);
                boolean shortName = t.length() > 3 && t.substring(0, 3).equals(w.substring(0, 3))
                    && !Character.isLetter(t.charAt(3));
                if (whole || shortName) {
                    int today = now.getDayOfWeek().getValue() - 1;
                    day = day.plusDays(((i - today) % 7 + 7) % 7);
                    given = 2;
                    t = whole ? t.substring(w.length()) : t.substring(3);
                    break;
                }
            }
        }
        t = t.trim();
        if (t.startsWith("at ")) t = t.substring(3).trim();
        if (t.equals("noon")) t = "12 pm";
        if (t.equals("midnight")) t = "12 am";
        java.util.regex.Matcher m = CLOCK.matcher(t);
        if (!m.matches()) return null;
        int h = Integer.parseInt(m.group(1));
        int mins = m.group(2) == null ? 0 : Integer.parseInt(m.group(2));
        String ap = m.group(3);
        if (mins > 59 || h > 23 || (ap != null && (h < 1 || h > 12))) return null;
        if (ap != null) h = h % 12 + (ap.startsWith("p") ? 12 : 0);
        else if (h >= 1 && h < 7) h += 12;   // "5" most likely means 5 in the afternoon
        LocalDateTime when = day.atTime(h, mins);
        if (!when.isAfter(now)) {
            if (ap == null && h < 12 && when.toLocalDate().equals(now.toLocalDate()) && when.plusHours(12).isAfter(now))
                when = when.plusHours(12);   // "9" at 2 in the afternoon: 9 tonight
            else if (given == 2) when = when.plusDays(7);
            else if (given == 0) when = when.plusDays(1);
        }
        return when;
    }

    static long epoch(LocalDateTime t) {
        return t.atZone(ZoneId.systemDefault()).toEpochSecond();
    }

    static LocalDateTime fromEpoch(long secs) {
        return LocalDateTime.ofInstant(Instant.ofEpochSecond(secs), ZoneId.systemDefault());
    }

    /** A time, with the day when it isn't today: "5:30 PM tomorrow". */
    static String fmtClock(long secs) {
        LocalDateTime when = fromEpoch(secs);
        LocalDate today = LocalDate.now();
        String t = when.format(DateTimeFormatter.ofPattern("h:mm a", Locale.US));
        if (when.toLocalDate().equals(today)) return t;
        if (when.toLocalDate().equals(today.plusDays(1))) return t + " tomorrow";
        return t + " " + when.format(DateTimeFormatter.ofPattern("EEEE", Locale.US));
    }

    /** Rough time in the air: about 500 miles an hour, plus half an hour
     *  for taking off, climbing and landing. */
    static double flightEstimate(double miles) {
        return (miles / 500 + 0.5) * 3600;
    }

    // ---------- the explore map ----------

    static final int MAP_W = 640, MAP_H = 420;

    static double metersPerPixel(double lat, int zoom) {
        return 156543.03392 * Math.cos(Math.toRadians(lat)) / Math.pow(2, zoom);
    }

    // ---------- turning answers into sentences ----------

    /** The unit the weather was fetched in. The Units setting may have
     *  changed since then. */
    static String unit(JSONObject s, JSONObject w) {
        String u = str(w, "unit");
        return !u.isEmpty() ? u : s.optBoolean("metric") ? "°C" : "°F";
    }

    static String t(JSONObject o, String k) {
        return has(o, k) ? String.valueOf(o.opt(k)) : "unknown";
    }

    static List<JSONObject> list(JSONArray a) {
        List<JSONObject> l = new ArrayList<>();
        if (a != null) for (int i = 0; i < a.length(); i++) l.add(a.optJSONObject(i));
        return l;
    }

    /** Rain, a storm or snow is falling, or forecast for this hour. */
    static boolean wet(JSONObject h) {
        return wetKind(str(h, "kind"));
    }

    /** An hour on the clock at the place, which is named when it isn't
     *  this phone's: "3 PM Chicago time". */
    private static String at(JSONObject h, String there) {
        return (str(h, "label") + " " + there).trim();
    }

    static String rainOutlook(JSONObject s, JSONObject w) {
        if (w == null) return "";
        JSONObject n = obj(w, "now");
        List<JSONObject> hours = list(arr(w, "hours"));
        String u = unit(s, w);
        String there = clockName(str(w, "zone"));
        if (wet(n)) {
            String ing = str(n, "kind").equals("snow") ? "snowing" : "raining";
            JSONObject dry = null;
            for (int i = 1; i < Math.min(13, hours.size()); i++) {
                JSONObject h = hours.get(i);
                if (!wet(h) && h.optInt("rain_chance") < 40) {
                    dry = h;
                    break;
                }
            }
            return "It's " + ing + " now, " + t(n, "temp") + u + "."
                + (dry != null ? " It should stop around " + at(dry, there) + "." : " It looks like it will keep " + ing + " for a while.");
        }
        for (int i = 1; i < Math.min(13, hours.size()); i++) {
            JSONObject h = hours.get(i);
            if (wet(h) || h.optInt("rain_chance") >= 50)
                return cap(wetWord(str(h, "kind"), h.opt("temp"), u)) + " is likely around " + at(h, there) + ", "
                    + h.optInt("rain_chance") + " percent chance, at about " + t(h, "temp") + u + ".";
        }
        // "No rain" when it is warm, "no rain or snow" when it is cold.
        List<JSONObject> days = list(arr(w, "days"));
        String none = wetWord("", days.isEmpty() ? null : days.get(0).opt("lo"), u);
        for (int i = 1; i < days.size(); i++) {
            JSONObject d = days.get(i);
            if (d.optInt("rain_chance") >= 50)
                return "No " + none + " expected in the next 12 hours. The next day with "
                    + wetWord(str(d, "kind"), d.opt("lo"), u) + " looks like "
                    + str(d, "label") + ", " + d.optInt("rain_chance") + " percent chance.";
        }
        return "No " + none + " expected in the next 12 hours or the coming days.";
    }

    /** The weather, as lines to read one at a time. alerts is null when
     *  they are not known; alertsError says why, when a check failed. */
    static List<String> weatherLines(JSONObject s, JSONObject p, Weather got) {
        JSONObject w = got.weather;
        List<JSONObject> alerts = got.alerts;
        String alertsError = got.alertsError;
        List<String> lines = new ArrayList<>();
        String u = unit(s, w);
        // The hours, sunrise and sunset are on the clock at the place. That
        // clock is named when it isn't this phone's.
        String there = clockName(str(w, "zone"));
        JSONObject n = obj(w, "now");
        lines.add("Weather for " + str(p, "name") + ", " + str(p, "address") + ".");
        String now = "Now: " + str(n, "text") + ", " + t(n, "temp") + u + ".";
        if (has(n, "feels") && n.optInt("feels") != n.optInt("temp")) now += " Feels like " + n.optInt("feels") + u + ".";
        if (has(n, "humidity")) now += " Humidity " + n.optInt("humidity") + " percent.";
        now += " Wind " + str(n, "wind") + ".";
        if (has(n, "rain_chance"))
            now += " Chance of " + wetWord(str(n, "kind"), n.opt("temp"), u) + " " + n.optInt("rain_chance") + " percent.";
        if (has(n, "uv")) now += " UV index " + Math.round(n.optDouble("uv")) + ".";
        lines.add(now);
        if (str(n, "kind").equals("clear") && n.optBoolean("is_day")) lines.add("It's sunny right now.");
        lines.add("Rain outlook: " + rainOutlook(s, w));
        if (alerts != null && !alerts.isEmpty()) lines.add("Weather alerts: " + alerts.size() + ". See Alerts.");
        if (alertsError != null && !alertsError.isEmpty()) lines.add("The last check for weather alerts failed. See Alerts.");
        lines.add(there.isEmpty() ? "Next 12 hours:" : "Next 12 hours, " + there + ":");
        List<JSONObject> hours = list(arr(w, "hours"));
        for (int i = 0; i < Math.min(12, hours.size()); i++) {
            JSONObject h = hours.get(i);
            lines.add(str(h, "label") + ": " + t(h, "temp") + u + ", " + str(h, "text") + ", "
                + h.optInt("rain_chance") + " percent chance of " + wetWord(str(h, "kind"), h.opt("temp"), u) + ".");
        }
        lines.add("Next 7 days:");
        List<JSONObject> days = list(arr(w, "days"));
        for (int i = 0; i < days.size(); i++) {
            JSONObject d = days.get(i);
            String label = i == 0 ? "Today" : i == 1 ? "Tomorrow" : str(d, "label");
            String line = label + ": " + str(d, "text") + ". High " + t(d, "hi") + u + ", low " + t(d, "lo") + u + ". "
                + d.optInt("rain_chance") + " percent chance of " + wetWord(str(d, "kind"), d.opt("lo"), u) + ".";
            if (i == 0 && has(d, "uv")) line += " Highest UV index " + Math.round(d.optDouble("uv")) + ".";
            if (i == 0 && !str(d, "sunrise").isEmpty() && !str(d, "sunset").isEmpty())
                line += " Sunrise " + str(d, "sunrise") + ", sunset " + str(d, "sunset") + (there.isEmpty() ? "" : " " + there) + ".";
            lines.add(line);
        }
        long fetched = w.optLong("at", got.when);
        lines.add("From " + str(w, "source") + ", at " + fmtClock(fetched).replace(" tomorrow", "") + ".");
        if (!got.weatherError.isEmpty())
            lines.add("The last update failed, so this may be out of date. " + got.weatherError);
        if (!str(w, "note").isEmpty()) lines.add(str(w, "note"));
        return lines;
    }

    /** The short weather on the first screen. Never another place's
     *  numbers: when the weather isn't there, it says why. */
    static String weatherSummary(JSONObject s, JSONObject p, Weather got) {
        if (p == null) return "No weather yet.";
        // The alerts are said even when the weather itself is missing.
        String tail = "";
        if (got != null && got.alerts != null && !got.alerts.isEmpty()) {
            List<String> titles = new ArrayList<>();
            for (int i = 0; i < Math.min(3, got.alerts.size()); i++) titles.add(str(got.alerts.get(i), "title"));
            tail = " " + got.alerts.size() + " weather alert" + (got.alerts.size() != 1 ? "s" : "") + ": " + join("; ", titles) + ".";
        }
        if (got != null && !got.alertsError.isEmpty()) tail += " The last check for weather alerts failed.";
        if (got == null || got.weather == null) {
            if (got != null && !got.weatherError.isEmpty())
                return "Couldn't get the weather for " + str(p, "name") + ". " + got.weatherError + tail;
            return "Still getting the weather for " + str(p, "name") + "." + tail;
        }
        JSONObject w = got.weather;
        JSONObject n = obj(w, "now");
        String text = str(p, "name") + ": " + str(n, "text") + ", " + t(n, "temp") + " degrees.";
        List<JSONObject> days = list(arr(w, "days"));
        if (!days.isEmpty()) text += " High " + t(days.get(0), "hi") + ", low " + t(days.get(0), "lo") + ".";
        text += " " + rainOutlook(s, w);
        return text + tail;
    }

    static List<String> alertLines(JSONObject s, JSONObject p, Weather got) {
        List<String> out = new ArrayList<>();
        List<JSONObject> alerts = got == null ? null : got.alerts;
        String err = got == null ? "" : got.alertsError;
        if (alerts == null) {
            out.add(alertsUnknown(s, p, got));
            return out;
        }
        if (alerts.isEmpty()) {
            out.add("No weather alerts for " + str(p, "name") + " right now.");
            return out;
        }
        if (err != null && !err.isEmpty())
            out.add("The last check for weather alerts failed, so this may be out of date. " + err);
        for (JSONObject a : alerts) {
            List<String> info = new ArrayList<>();
            if (!str(a, "severity").isEmpty()) info.add("Severity: " + str(a, "severity") + ".");
            if (!str(a, "ends").isEmpty()) info.add("Until " + str(a, "ends") + ".");
            if (!str(a, "area").isEmpty()) info.add("Area: " + str(a, "area") + ".");
            out.add(str(a, "title") + (info.isEmpty() ? "" : " " + join(" ", info)));
            if (!str(a, "desc").isEmpty()) out.add(str(a, "desc"));
            if (!str(a, "instruction").isEmpty()) out.add("What to do: " + str(a, "instruction"));
        }
        return out;
    }

    static String placeLine(JSONObject n, boolean metric) {
        String text = str(n, "name") + ", " + fmtDistance(n.optDouble("miles"), metric) + " " + str(n, "dir");
        if (!str(n, "kind").isEmpty()) text += ", " + str(n, "kind");
        if (!str(n, "address").isEmpty()) text += ", " + str(n, "address");
        if (has(n, "open")) text += n.optBoolean("open") ? ", open now" : ", closed now";
        if (has(n, "rating")) text += ", rated " + n.optDouble("rating");
        // The phone number, opening hours and gas prices are read with the
        // place itself, so nobody has to open its details to hear them.
        if (!str(n, "phone").isEmpty()) text += ", phone " + str(n, "phone");
        if (!str(n, "hours").isEmpty()) text += ", hours " + str(n, "hours");
        if (!str(n, "gas").isEmpty()) text += ", gas: " + str(n, "gas");
        return text;
    }

    static String whereText(JSONObject p) {
        return join(", ", str(p, "city"), stateName(p));
    }

    /** The start, by its saved name when it has one. */
    static String startName(JSONObject a) {
        return str(a, "name").isEmpty() ? str(a, "address") : str(a, "name");
    }

    /** One route choice, like "Route 2: 25 minutes (4 minutes longer), 12.1
     *  miles, via I-55, has tolls ($2.50)". */
    static String choiceLine(JSONObject s, int n, List<Route> routes) {
        boolean m = s.optBoolean("metric");
        Route r = routes.get(n), best = routes.get(0);
        String line = "Route " + (n + 1);
        if (n == 0 && routes.size() > 1) line += ", fastest";
        line += ": " + fmtDuration(r.duration);
        if (n > 0 && r.duration - best.duration >= 60) line += " (" + fmtDuration(r.duration - best.duration) + " longer)";
        line += ", " + fmtMeters(r.meters, m);
        if (!r.summary.isEmpty()) line += ", via " + r.summary;
        if (r.tolls != null) line += ", has tolls (" + r.tolls + ")";
        return line;
    }

    /** One warning, like "railroad crossing, 0.3 miles into this step". */
    static String aheadWords(Hazard h, double fromM, boolean metric) {
        String text = h.kind;
        if (h.length > 0) text += " for " + fmtMeters(h.length, metric);
        double gap = h.at - fromM;
        return text + (gap >= 30 ? ", " + fmtMeters(gap, metric) + " into this step" : ", right at the start of this step");
    }

    static List<String> routeLines(JSONObject s, Trip t) {
        boolean m = s.optBoolean("metric");
        Route r = t.route();
        JSONObject a = t.a, b = t.b;
        String mode = t.mode;
        String verb = mode.equals("WALK") ? "Walking" : mode.equals("BICYCLE") ? "Bicycling" : mode.equals("TRANSIT") ? "By bus and train" : "Driving";
        List<String> lines = new ArrayList<>();
        // The start is named first: it is the easiest thing to get wrong.
        String head = verb + " from " + startName(a) + " to " + str(b, "address") + ": " + fmtMeters(r.meters, m)
            + ", about " + fmtDuration(r.duration) + ".";
        if (t.routes.size() > 1) head = "Route " + (t.choice + 1) + ". " + head;
        lines.add(head);
        long now = System.currentTimeMillis() / 1000;
        if (t.arrive != null) {
            long arrive = epoch(t.arrive);
            long leave = arrive - r.duration - LEAVE_EARLY;
            if (leave >= now)
                lines.add("Leave by " + fmtClock(leave) + " to get there by " + fmtClock(arrive) + ", with "
                    + LEAVE_EARLY / 60 + " minutes to spare. Choose Remind me when to leave for a reminder.");
            else
                lines.add("To get there by " + fmtClock(arrive) + " you needed to leave at " + fmtClock(leave)
                    + ". Leaving now, you'll get there about " + fmtClock(now + r.duration) + ".");
        } else {
            lines.add("Leaving now, you'll get there about " + fmtClock(now + r.duration) + ".");
        }
        if (r.normal != null && mode.equals("DRIVE")) {
            long delay = r.duration - r.normal;
            lines.add(delay >= 120 ? "Traffic is adding " + fmtDuration(delay) + ". Without traffic it takes "
                + fmtDuration(r.normal) + "." : "Traffic is light.");
        }
        if (!r.summary.isEmpty()) lines.add("Main roads: " + r.summary + ".");
        if (r.tolls != null) lines.add("This route has tolls, about " + r.tolls + ".");
        else if (mode.equals("DRIVE") && r.source.equals("Google Maps")) lines.add("No tolls on this route.");
        if (!r.ahead.isEmpty()) {
            Map<String, Integer> counts = new LinkedHashMap<>();
            for (Hazard h : r.ahead) {
                String kind = h.kind.replaceAll(" to the (left|right)$", "");
                counts.put(kind, (counts.containsKey(kind) ? counts.get(kind) : 0) + 1);
            }
            List<String> said = new ArrayList<>();
            for (Map.Entry<String, Integer> e : counts.entrySet()) {
                String kind = e.getKey();
                int n = e.getValue();
                if (kind.equals("slow traffic")) said.add(n == 1 ? "1 stretch of slow traffic" : n + " stretches of slow traffic");
                else said.add(n == 1 ? "1 " + kind : n + " " + kind + "s");
            }
            lines.add("What's ahead: " + join(", ", said) + ". Each one is under its step below.");
        } else if ((mode.equals("DRIVE") || mode.equals("BICYCLE")) && r.aheadNote.isEmpty()) {
            lines.add(r.looked ? "What's ahead: no sharp curves, railroad crossings, speed cameras or speed bumps found."
                : "What's ahead: no sharp curves found. Still looking for railroad crossings, speed cameras and speed bumps.");
        }
        if (!r.aheadNote.isEmpty()) lines.add(r.aheadNote);
        lines.add("Straight-line distance: " + fmtDistance(t.straight, m) + " " + dirFrom(a, b) + ".");
        if (!str(a, "state").isEmpty() && !str(b, "state").isEmpty() && !str(a, "state").equals(str(b, "state")))
            lines.add(str(b, "address") + " is in " + stateName(b) + ".");
        if (t.straight > 250)
            lines.add("Flying would take about " + fmtDuration(flightEstimate(t.straight)) + " in the air. Choose Flying to hear about airports.");
        for (String w : r.warnings) lines.add("Note: " + w);
        if (t.routes.size() > 1) {
            lines.add("Route choices. Pick one in the Route choice box:");
            for (int i = 0; i < t.routes.size(); i++) lines.add(choiceLine(s, i, t.routes));
        }
        lines.add("From: " + str(a, "address"));
        lines.add("To: " + str(b, "address"));
        lines.add("Turn-by-turn directions:");
        double[] starts = stepStarts(r);
        for (int i = 0; i < r.steps.size(); i++) {
            Step st = r.steps.get(i);
            String line = (i + 1) + ". " + st.text.replaceAll("\\.+$", "") + ".";
            if (st.meters > 0 && i < r.steps.size() - 1) line += " Go " + fmtMeters(st.meters, m) + ".";
            lines.add(line);
            for (Hazard h : r.ahead)
                if (stepAt(starts, h.at) == i) lines.add("Watch for: " + aheadWords(h, starts[i], m) + ".");
        }
        if (!t.others.isEmpty()) {
            lines.add("Other ones nearby:");
            for (JSONObject n : t.others)
                lines.add(str(n, "name") + ", " + fmtDistance(n.optDouble("miles"), m) + " " + str(n, "dir")
                    + (str(n, "address").isEmpty() ? "" : ", " + str(n, "address")));
        }
        lines.add("Directions from " + r.source + ". Speed cameras, railroad crossings, speed bumps and toll booths "
            + "come from OpenStreetMap and may be missing some. Always check signs and the road around you; "
            + "directions can be wrong.");
        if (!r.note.isEmpty()) lines.add(r.note);
        return lines;
    }

    /** A message about the trip, for sharing: where to, when you'll get
     *  there, and a map link. */
    static String shareText(JSONObject s, Trip t) {
        Route r = t.route();
        long now = System.currentTimeMillis() / 1000;
        String when;
        if (t.arrive != null && epoch(t.arrive) - r.duration - LEAVE_EARLY > now) {
            long arrive = epoch(t.arrive);
            when = "I'm leaving about " + fmtClock(arrive - r.duration - LEAVE_EARLY) + " and should get there by "
                + fmtClock(arrive) + ".";
        } else {
            when = "I'm on my way and should get there about " + fmtClock(now + r.duration) + ".";
        }
        String link = String.format(Locale.US, "https://www.google.com/maps/dir/?api=1&origin=%.5f,%.5f&destination=%.5f,%.5f",
            t.a.optDouble("lat"), t.a.optDouble("lon"), t.b.optDouble("lat"), t.b.optDouble("lon"));
        return "Heading to " + str(t.b, "address") + ". " + when + " The trip is " + fmtMeters(r.meters, s.optBoolean("metric"))
            + ", about " + fmtDuration(r.duration) + ". Map: " + link;
    }

    static List<String> flightLines(JSONObject s, JSONObject a, JSONObject b, double straight, List<JSONObject> fromPorts, List<JSONObject> toPorts) {
        boolean m = s.optBoolean("metric");
        List<String> lines = new ArrayList<>();
        lines.add("Flying from " + startName(a) + " to " + str(b, "address") + ": " + fmtDistance(straight, m)
            + " in a straight line, about " + fmtDuration(flightEstimate(straight)) + " in the air.");
        String where = whereText(b);
        if (!where.isEmpty()) lines.add(str(b, "address") + " is in " + where + ", " + dirFrom(a, b) + " of you.");
        lines.add("This is an estimate from the distance, not a real flight schedule. "
            + "Add time for getting to the airport, security and any change of planes.");
        Object[][] groups = {{"Airports near you", a, fromPorts}, {"Airports near where you're going", b, toPorts}};
        for (Object[] g : groups) {
            lines.add(g[0] + ":");
            @SuppressWarnings("unchecked") List<JSONObject> ports = (List<JSONObject>) g[2];
            JSONObject here = (JSONObject) g[1];
            if (ports.isEmpty()) lines.add("None found within 250 miles.");
            for (JSONObject p : ports)
                lines.add(str(p, "name") + ", " + fmtDistance(miles(here, p), m) + " " + dirFrom(here, p) + ".");
        }
        if (straight < 300) lines.add("This trip is short; driving may be quicker than flying. Choose Driving to compare.");
        return lines;
    }
}

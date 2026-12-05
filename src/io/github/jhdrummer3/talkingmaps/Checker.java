// Talking Maps for Android: looks at every saved place and watched route,
// then decides what to tell you about: severe weather, rain or snow
// starting or coming soon, a nice sunny day, and traffic. It runs in the
// background every 15 minutes or more (Android's shortest), and when you
// ask. It also gives the reminders for planned trips, on time, by alarm.
//
// Copyright (C) 2026 Josh. GPL-3.0-or-later.

package io.github.jhdrummer3.talkingmaps;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;

import org.json.JSONArray;
import org.json.JSONObject;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

public class Checker extends JobService {
    static final int JOB_ID = 1;
    static final int TRIP_ALARM = 2;

    /** The last weather and alerts got for each place, by place key. */
    static final Map<String, Core.Weather> CACHE = new HashMap<>();
    /** What the traffic is like on each watched route, by name, from the
     *  last check. A route that wasn't checked isn't in it. */
    static final Map<String, String> TRAFFIC = new HashMap<>();
    private static boolean checking = false;

    // ----- the background job -----

    static void schedule(Context c) {
        JobScheduler js = (JobScheduler) c.getSystemService(Context.JOB_SCHEDULER_SERVICE);
        JSONObject s = Store.settings(c);
        scheduleTrips(c);
        boolean any = !Store.places(s).isEmpty() || s.optJSONArray("routes").length() > 0
            || Store.trips(c).length() > 0;
        if (!s.optBoolean("keep_watching", true) || !any) {
            js.cancel(JOB_ID);
            return;
        }
        long minutes = Math.max(15, s.optInt("check_minutes", 15));
        JobInfo job = new JobInfo.Builder(JOB_ID, new ComponentName(c, Checker.class))
            .setPeriodic(minutes * 60 * 1000)
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
            .setPersisted(true)
            .build();
        JobInfo old = js.getPendingJob(JOB_ID);
        if (old == null || old.getIntervalMillis() != job.getIntervalMillis()) js.schedule(job);
    }

    @Override
    public boolean onStartJob(JobParameters params) {
        Context c = getApplicationContext();
        new Thread(() -> {
            try {
                checkAll(c, false);
            } catch (Exception ignored) {
            }
            try {
                // The traffic for trips planned soon is checked here, where
                // there is time to ask Google. The reminders come by alarm.
                List<String[]> tell = checkTrips(c, true);
                scheduleTrips(c);
                speakAll(c, Store.settings(c), tell);
            } catch (Exception ignored) {
                scheduleTrips(c);
            } finally {
                jobFinished(params, false);
            }
        }).start();
        return true;
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        return true;
    }

    // ----- what is known about each place -----

    /** Keep what a check got for a place, and return what is now known.
     *  A failed check never wipes out weather already known, and never
     *  becomes "no alerts": alerts already known stay, with the error. */
    static Core.Weather keep(String k, Core.Weather got) {
        synchronized (CACHE) {
            Core.Weather old = CACHE.get(k);
            Core.Weather now = new Core.Weather();
            now.weather = got.weather;
            now.alerts = got.alerts;
            now.alertsAsked = got.alertsAsked;
            now.weatherError = got.weatherError;
            now.alertsError = got.alertsError;
            now.when = got.when;
            if (old != null) {
                if (now.weather == null) now.weather = old.weather;
                // Alerts already known stay. An old "none" does not: after a
                // failed check, none is no longer known.
                if (now.alerts == null && !now.alertsError.isEmpty() && old.alerts != null && !old.alerts.isEmpty())
                    now.alerts = old.alerts;
                if (!now.alertsAsked && old.alertsAsked) {
                    // This check didn't ask about alerts at all.
                    now.alerts = old.alerts;
                    now.alertsAsked = true;
                    now.alertsError = old.alertsError;
                }
            }
            CACHE.put(k, now);
            return now;
        }
    }

    static Core.Weather cached(JSONObject p) {
        if (p == null) return null;
        synchronized (CACHE) {
            return CACHE.get(Core.placeKey(p));
        }
    }

    // ----- checking -----

    /** Check everything now. Call it away from the screen's thread.
     *  Returns what to say about it, or null if a check was already going. */
    static String checkAll(Context c, boolean manual) {
        synchronized (Checker.class) {
            if (checking) return null;
            checking = true;
        }
        try {
            return check(c, manual);
        } finally {
            synchronized (Checker.class) {
                checking = false;
            }
        }
    }

    private static String check(Context c, boolean manual) {
        JSONObject s = Store.settings(c);
        List<JSONObject> places = Store.places(s);
        List<JSONObject> rs = Core.list(s.optJSONArray("routes"));
        if (places.isEmpty() && rs.isEmpty()) return "There is nothing to check yet. Save a place first, in Places.";
        Map<String, Object[]> got = new LinkedHashMap<>();
        for (JSONObject p : places)
            got.put(Core.placeKey(p), new Object[]{p, Core.fetchAll(s, p, s.optBoolean("alert_severe"))});
        Map<String, Object[]> routes = new LinkedHashMap<>();
        String key = Core.key(s);
        if (!key.isEmpty() && s.optBoolean("alert_traffic")) {
            for (JSONObject r : rs) {
                try {
                    // Google only. The free router knows nothing about
                    // traffic, so its answer must never be read as
                    // "traffic is normal".
                    routes.put(Core.str(r, "name"), new Object[]{r, Core.googleRoute(key, r.optJSONObject("from"),
                        r.optJSONObject("to"), "DRIVE", s.optBoolean("metric"), null, 0, false), null});
                } catch (Exception e) {
                    routes.put(Core.str(r, "name"), new Object[]{r, null, Core.why(e)});
                }
            }
        }
        List<String[]> tell = new ArrayList<>();   // title, body, urgent
        String said;
        // The saved state is read and written in one go, so that a trip
        // reminder given at the same moment can't be lost.
        synchronized (Store.class) {
            said = evaluate(c, s, got, routes, manual, tell);
        }
        speakAll(c, s, tell);
        return said;
    }

    private static String evaluate(Context c, JSONObject s, Map<String, Object[]> places, Map<String, Object[]> routes,
                                   boolean manual, List<String[]> tell) {
        JSONObject st = Store.state(c);
        long now = System.currentTimeMillis() / 1000;
        String today = LocalDate.now().toString();
        int told = 0;
        // What couldn't be checked, as name and reason, to be said later.
        List<String[]> noWeather = new ArrayList<>(), noAlerts = new ArrayList<>(), noTraffic = new ArrayList<>();
        boolean nothing = !places.isEmpty();
        for (Map.Entry<String, Object[]> e : places.entrySet()) {
            String k = e.getKey();
            JSONObject p = (JSONObject) e.getValue()[0];
            Core.Weather fresh = (Core.Weather) e.getValue()[1];
            String name = Core.str(p, "name");
            if (name.isEmpty()) name = Core.str(p, "city");
            if (name.isEmpty()) name = "your place";
            if (!fresh.weatherError.isEmpty()) noWeather.add(new String[]{name, fresh.weatherError});
            if (!fresh.alertsError.isEmpty()) noAlerts.add(new String[]{name, fresh.alertsError});
            if (fresh.weather != null || fresh.alerts != null) nothing = false;
            List<JSONObject> alerts = fresh.alerts;
            JSONObject w = fresh.weather;
            keep(k, fresh);
            // Severe weather: tell about each alert once. An alert is
            // remembered for two days after it was last there, not just
            // until the next check. So it isn't told again when one check
            // comes back empty by mistake, or another service answers.
            if (alerts != null) {
                JSONObject seenAll = st.optJSONObject("seen_alerts");
                Object old = seenAll.opt(k);
                JSONObject seen = new JSONObject();
                if (old instanceof JSONArray) {   // older versions kept a list
                    for (int i = 0; i < ((JSONArray) old).length(); i++) Core.put(seen, ((JSONArray) old).optString(i), now);
                } else if (old instanceof JSONObject) {
                    for (Iterator<String> it = ((JSONObject) old).keys(); it.hasNext(); ) {
                        String id = it.next();
                        long when = ((JSONObject) old).optLong(id);
                        if (now - when < 48 * 3600) Core.put(seen, id, when);
                    }
                }
                for (JSONObject a : alerts) {
                    String id = Core.str(a, "id");
                    if (!seen.has(id)) {
                        String body = Core.str(a, "title");
                        if (!Core.str(a, "ends").isEmpty()) body += " Until " + Core.str(a, "ends") + ".";
                        String instr = Core.str(a, "instruction");
                        if (!instr.isEmpty()) body += " " + (instr.length() > 300 ? instr.substring(0, 300) : instr);
                        String sev = Core.str(a, "severity");
                        tell.add(new String[]{"Weather alert for " + name, body,
                            sev.equals("severe") || sev.equals("extreme") ? "1" : ""});
                        told++;
                    }
                    Core.put(seen, id, now);
                }
                Core.put(seenAll, k, seen);
            }
            if (w == null) continue;
            JSONObject n = Core.obj(w, "now");
            List<JSONObject> hours = Core.list(w.optJSONArray("hours"));
            // The unit these numbers came in. The Units setting may have
            // changed while they were being fetched.
            String unit = Core.unit(s, w);
            // Rain or snow: tell when it starts, or is likely within 2 hours.
            if (s.optBoolean("alert_rain")) {
                JSONObject rainAll = st.optJSONObject("rain");
                JSONObject r = rainAll.optJSONObject(k);
                if (r == null) {
                    r = Core.o("active", false, "at", 0);
                    Core.put(rainAll, k, r);
                }
                boolean raining = Core.wet(n);
                JSONObject soon = null;
                for (int i = 1; i < Math.min(3, hours.size()); i++) {
                    JSONObject h = hours.get(i);
                    if (Core.wet(h) || h.optInt("rain_chance") >= 60) {
                        soon = h;
                        break;
                    }
                }
                if (raining || soon != null) {
                    if (!r.optBoolean("active") && now - r.optLong("at") > 3 * 3600) {
                        String what, body;
                        if (raining) {
                            what = Core.wetWord(Core.str(n, "kind"), n.opt("temp"), unit);
                            body = "It's " + (what.equals("snow") ? "snowing" : "raining") + " at " + name + " now: "
                                + Core.str(n, "text") + ", " + Core.t(n, "temp") + unit + ".";
                        } else {
                            what = Core.wetWord(Core.str(soon, "kind"), soon.opt("temp"), unit);
                            // The hour is on the clock at the place, which is
                            // named when it isn't this phone's.
                            String when = (Core.str(soon, "label") + " " + Core.clockName(Core.str(w, "zone"))).trim();
                            body = Core.cap(what) + " is likely at " + name + " around " + when + ", "
                                + soon.optInt("rain_chance") + " percent chance, about " + Core.t(soon, "temp") + unit
                                + ". Now it's " + Core.t(n, "temp") + unit + ".";
                        }
                        tell.add(new String[]{Core.cap(what) + " at " + name, body, ""});
                        told++;
                        Core.put(r, "active", true, "at", now);
                    }
                } else {
                    Core.put(r, "active", false);
                }
            }
            // Sunny: once a day, when it's nice out.
            JSONObject sunny = st.optJSONObject("sunny");
            if (s.optBoolean("alert_sunny") && !today.equals(Core.str(sunny, k))) {
                double lo = s.optDouble("nice_min_f", 65), hi = s.optDouble("nice_max_f", 85);
                if (unit.equals("°C")) {
                    lo = (lo - 32) * 5 / 9;
                    hi = (hi - 32) * 5 / 9;
                }
                boolean dry = true;
                for (int i = 0; i < Math.min(3, hours.size()); i++) if (hours.get(i).optInt("rain_chance") >= 20) dry = false;
                int hour = LocalTime.now().getHour();
                if (n.optBoolean("is_day") && Core.str(n, "kind").equals("clear") && Core.has(n, "temp")
                    && lo <= n.optInt("temp") && n.optInt("temp") <= hi && dry && hour >= 8 && hour <= 18) {
                    tell.add(new String[]{"Nice day at " + name, "It's nice outside at " + name + ": "
                        + Core.str(n, "text") + " and " + n.optInt("temp") + unit + ". No rain expected soon.", ""});
                    told++;
                    Core.put(sunny, k, today);
                }
            }
        }
        // Traffic on watched routes. Only what this check found is kept: a
        // route that wasn't checked says nothing about its traffic.
        List<String> roads = new ArrayList<>();
        synchronized (TRAFFIC) {
            TRAFFIC.clear();
        }
        for (Map.Entry<String, Object[]> e : routes.entrySet()) {
            String rname = e.getKey();
            Core.Route res = (Core.Route) e.getValue()[1];
            String err = (String) e.getValue()[2];
            if (res != null && err == null && res.normal == null) err = "Google sent no usual travel time to compare with";
            if (err != null || res == null) {
                synchronized (TRAFFIC) {
                    TRAFFIC.put(rname, "Couldn't check: " + err);
                }
                noTraffic.add(new String[]{rname, err == null ? "No answer" : err});
                continue;
            }
            long dur = res.duration;
            long delay = Math.max(0, dur - res.normal);
            String line = Core.fmtDuration(dur) + " now"
                + (delay >= 60 ? ", " + Core.fmtDuration(delay) + " slower than usual" : ", traffic is normal");
            synchronized (TRAFFIC) {
                TRAFFIC.put(rname, line);
            }
            roads.add(rname + ": " + line + ".");
            JSONObject traffic = st.optJSONObject("traffic");
            JSONObject t = traffic.optJSONObject(rname);
            if (t == null) {
                t = Core.o("at", 0, "delay", 0);
                Core.put(traffic, rname, t);
            }
            if (delay >= s.optInt("traffic_minutes", 10) * 60L) {
                if (now - t.optLong("at") > 45 * 60 || delay > t.optLong("delay") + 600) {
                    tell.add(new String[]{"Traffic on " + rname, "The drive is " + Core.fmtDuration(delay)
                        + " slower than usual. It takes " + Core.fmtDuration(dur) + " now"
                        + (res.summary.isEmpty() ? "" : ", via " + res.summary) + ".", delay >= 20 * 60 ? "1" : ""});
                    told++;
                    Core.put(t, "at", now, "delay", delay);
                }
            } else if (delay < 300) {
                Core.put(t, "at", 0, "delay", 0);
            }
        }
        // What couldn't be checked, in plain sentences. When nothing at all
        // worked, one sentence says so.
        List<String> bad = new ArrayList<>();
        if (nothing && !noWeather.isEmpty()) {
            String who = places.size() > 1 ? "any place" : noWeather.get(0)[0];
            bad.add("Couldn't check " + who + ". " + noWeather.get(0)[1].replaceAll("\\.+$", "") + ".");
        } else {
            bad.addAll(Core.couldnt("get the weather for", noWeather));
            bad.addAll(Core.couldnt("check the weather alerts for", noAlerts));
        }
        bad.addAll(Core.couldnt("check the traffic on", noTraffic));
        // The watcher says so itself, once, when checks have been failing
        // for half an hour, and once more when they work again. Its silence
        // must not be taken to mean there is nothing to tell.
        if (!bad.isEmpty()) {
            long since = st.optLong("trouble_since", 0);
            if (since == 0) {
                since = now;
                Core.put(st, "trouble_since", now);
            }
            if (!manual && !st.optBoolean("trouble_told") && now - since >= 30 * 60) {
                tell.add(new String[]{"Talking Maps: some checks are failing",
                    "Since " + Core.fmtClock(since) + ": " + Core.join(" ", bad), ""});
                Core.put(st, "trouble_told", true);
            }
        } else {
            if (st.optBoolean("trouble_told") && !manual)
                tell.add(new String[]{"Talking Maps can check again", "The checks that were failing work again.", ""});
            Core.put(st, "trouble_since", 0, "trouble_told", false);
        }
        tellAll(c, s, st, tell);
        if (!manual) return "";
        String count = told + " new alert" + (told == 1 ? "" : "s") + ".";
        // The traffic is said as well, or why it wasn't checked.
        if (!Core.list(s.optJSONArray("routes")).isEmpty()) {
            if (Core.key(s).isEmpty()) roads = java.util.Collections.singletonList("Traffic wasn't checked. It needs a Google key.");
            else if (!s.optBoolean("alert_traffic")) roads = java.util.Collections.singletonList("Traffic wasn't checked. Traffic alerts are turned off.");
        }
        List<String> say = new ArrayList<>();
        if (bad.isEmpty()) {
            say.add("Checked every place. " + count);
        } else {
            // Never "checked every place" when that isn't so.
            say.addAll(bad);
            if (!nothing) say.add("Otherwise, " + count);
        }
        say.addAll(roads);
        return Core.join(" ", say);
    }

    /** Keep things told in the history, then show and speak them. st is
     *  saved here. */
    private static void tellAll(Context c, JSONObject s, JSONObject st, List<String[]> tell) {
        String when = java.time.LocalDateTime.now().format(
            java.time.format.DateTimeFormatter.ofPattern("EEEE h:mm a", java.util.Locale.US));
        for (String[] m : tell) st.optJSONArray("history").put(Core.o("when", when, "title", m[0], "body", m[1]));
        Store.saveState(c, st);
        for (String[] m : tell) Sounds.play(c, s, alertSound(m[0], !m[2].isEmpty()));
        for (String[] m : tell) notify(c, s, m[0], m[1], !m[2].isEmpty());
    }

    /** The sound effect for an alert, from its title. */
    static int alertSound(String title, boolean urgent) {
        if (title.startsWith("Weather alert")) return Sounds.SEVERE;
        if (title.startsWith("Leave soon") || title.startsWith("Time to leave")) return Sounds.LEAVE;
        if (title.startsWith("Traffic on")) return Sounds.TRAFFIC;
        if (title.startsWith("Nice day")) return Sounds.SUNNY;
        if (title.startsWith("Talking Maps: some checks are failing")) return Sounds.ERROR;
        if (title.startsWith("Talking Maps can check again")) return Sounds.DONE;
        return urgent ? Sounds.SEVERE : Sounds.RAIN;
    }

    private static void speakAll(Context c, JSONObject s, List<String[]> tell) {
        if (!s.optBoolean("speak_alerts") || tell.isEmpty()) return;
        List<String> say = new ArrayList<>();
        for (String[] m : tell) say.add(m[0] + ". " + m[1]);
        speak(c, say);
    }

    // ----- planned trips -----

    private static boolean needsRefresh(JSONObject s, JSONObject t) {
        return !Core.key(s).isEmpty() && "DRIVE".equals(Core.str(t, "mode"));
    }

    /** Set the alarm for the next thing a planned trip needs: a reminder 10
     *  minutes before it's time to leave, one when it is, and tidying up
     *  once the trip is over. */
    static void scheduleTrips(Context c) {
        AlarmManager am = c.getSystemService(AlarmManager.class);
        PendingIntent pi = PendingIntent.getBroadcast(c, TRIP_ALARM, new Intent(c, TripAlarm.class),
            PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        JSONObject told = Store.state(c).optJSONObject("trips_told");
        long next = Long.MAX_VALUE, now = System.currentTimeMillis() / 1000;
        for (JSONObject t : Core.list(Store.trips(c))) {
            JSONObject k = told.optJSONObject(Core.str(t, "id"));
            long leave = t.optLong("leave");
            if (k == null || !k.optBoolean("soon")) next = Math.min(next, leave - 10 * 60);
            if (k == null || !k.optBoolean("now")) next = Math.min(next, leave);
            next = Math.min(next, t.optLong("arrive") + 1);
        }
        if (next == Long.MAX_VALUE) {
            am.cancel(pi);
            return;
        }
        long atMs = Math.max(next, now + 5) * 1000;
        try {
            if (Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms())
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMs, pi);
            else
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMs, pi);
        } catch (SecurityException e) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMs, pi);
        }
    }

    /** Planned trips: a reminder 10 minutes before it's time to leave, and
     *  another when it is. refresh: with a Google key, driving trips are
     *  checked against traffic 45 minutes ahead, and the time to leave is
     *  moved to fit. Returns the things told, to be spoken. */
    static List<String[]> checkTrips(Context c, boolean refresh) {
        JSONObject s = Store.settings(c);
        long now = System.currentTimeMillis() / 1000;
        // Google is asked first, away from the saved lists.
        Map<String, Long> fresh = new HashMap<>();
        Set<String> asked = new HashSet<>();
        JSONObject told0 = Store.state(c).optJSONObject("trips_told");
        for (JSONObject t : Core.list(Store.trips(c))) {
            String id = Core.str(t, "id");
            JSONObject k = told0.optJSONObject(id);
            long leave = t.optLong("leave");
            if (refresh && needsRefresh(s, t) && (k == null || !k.optBoolean("fresh"))
                && now >= leave - 45 * 60 && now < t.optLong("arrive")) {
                asked.add(id);
                try {
                    Core.Route r = Core.googleRoute(Core.key(s), t.optJSONObject("from"), t.optJSONObject("to"), "DRIVE",
                        s.optBoolean("metric"), Core.avoid(s), Math.max(now, leave), false);
                    fresh.put(id, r.duration);
                } catch (Exception ignored) {
                    // The plan stays as it was.
                }
            }
        }
        List<String[]> tell = new ArrayList<>();
        synchronized (Store.class) {
            JSONObject st = Store.state(c);
            JSONObject told = st.optJSONObject("trips_told");
            JSONArray keep = new JSONArray();
            Set<String> ids = new HashSet<>();
            boolean changed = false;
            for (JSONObject t : Core.list(Store.trips(c))) {
                String id = Core.str(t, "id");
                long arrive = t.optLong("arrive");
                if (now > arrive) {
                    changed = true;
                    continue;
                }
                JSONObject k = told.optJSONObject(id);
                if (k == null) {
                    k = Core.o("fresh", false, "soon", false, "now", false);
                    Core.put(told, id, k);
                }
                if (asked.contains(id)) {
                    Core.put(k, "fresh", true);
                    if (fresh.containsKey(id)) {
                        long secs = fresh.get(id);
                        Core.put(t, "secs", secs, "leave", arrive - secs - Core.LEAVE_EARLY);
                        changed = true;
                    }
                }
                long leave = t.optLong("leave"), secs = t.optLong("secs");
                String to = Core.str(t.optJSONObject("to"), "address");
                String name = Core.str(t, "name");
                if (!k.optBoolean("soon") && leave - 10 * 60 <= now && now < leave) {
                    Core.put(k, "soon", true);
                    tell.add(new String[]{"Leave soon: " + name, "Leave by " + Core.fmtClock(leave) + " to get to " + to
                        + " by " + Core.fmtClock(arrive) + ". The trip takes about " + Core.fmtDuration(secs) + ".", ""});
                } else if (!k.optBoolean("now") && now >= leave) {
                    Core.put(k, "now", true, "soon", true);
                    String body = now - leave < 5 * 60
                        ? "Time to leave for " + to + ", to get there by " + Core.fmtClock(arrive) + "."
                        : "You're running late for " + to + ". Leaving now, you'll get there about "
                            + Core.fmtClock(now + secs) + ", and you wanted to be there by " + Core.fmtClock(arrive) + ".";
                    tell.add(new String[]{"Time to leave: " + name, body, "1"});
                }
                keep.put(t);
                ids.add(id);
            }
            List<String> gone = new ArrayList<>();
            for (Iterator<String> it = told.keys(); it.hasNext(); ) {
                String id = it.next();
                if (!ids.contains(id)) gone.add(id);
            }
            for (String id : gone) told.remove(id);
            if (changed) Store.saveTrips(c, keep);
            tellAll(c, s, st, tell);
        }
        return tell;
    }

    /** The alarm for planned trips. */
    public static class TripAlarm extends BroadcastReceiver {
        @Override
        public void onReceive(Context ctx, Intent intent) {
            Context c = ctx.getApplicationContext();
            PendingResult done = goAsync();
            new Thread(() -> {
                List<String[]> tell = new ArrayList<>();
                try {
                    tell = checkTrips(c, false);
                } catch (Exception ignored) {
                } finally {
                    scheduleTrips(c);
                    done.finish();
                }
                // The notification is already up; the voice comes after.
                try {
                    speakAll(c, Store.settings(c), tell);
                } catch (Exception ignored) { }
            }).start();
        }
    }

    // ----- telling you -----

    static void channels(Context c) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        NotificationChannel a = new NotificationChannel("alerts", "Weather, rain and traffic", NotificationManager.IMPORTANCE_DEFAULT);
        a.setDescription("Rain or snow coming, nice days, traffic on routes you watch, reminders to leave, and weather alerts.");
        NotificationChannel u = new NotificationChannel("urgent", "Severe weather, bad traffic and time to leave", NotificationManager.IMPORTANCE_HIGH);
        u.setDescription("Severe or extreme weather alerts, traffic 20 minutes or more slower than usual, and time to leave for a planned trip.");
        nm.createNotificationChannel(a);
        nm.createNotificationChannel(u);
    }

    private static int nextId = (int) (System.currentTimeMillis() % 100000);

    static void notify(Context c, JSONObject s, String title, String body, boolean urgent) {
        if (!s.optBoolean("notify", true)) return;
        channels(c);
        Intent open = new Intent(c, AlertsActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        PendingIntent pi = PendingIntent.getActivity(c, 0, open, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Notification n = new Notification.Builder(c, urgent ? "urgent" : "alerts")
            .setSmallIcon(R.drawable.ic_notify)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(new Notification.BigTextStyle().bigText(body))
            .setContentIntent(pi)
            .setAutoCancel(true)
            .setCategory(Notification.CATEGORY_RECOMMENDATION)
            .build();
        try {
            c.getSystemService(NotificationManager.class).notify(nextId++, n);
        } catch (SecurityException ignored) {
            // Notifications aren't allowed; the alert is still in the history.
        }
    }

    /** Say things aloud with the phone's text-to-speech voice, and wait
     *  until it has finished (at most two minutes). */
    static void speak(Context c, List<String> texts) {
        CountDownLatch ready = new CountDownLatch(1), done = new CountDownLatch(1);
        final TextToSpeech[] tts = new TextToSpeech[1];
        final boolean[] ok = new boolean[1];
        android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());
        main.post(() -> tts[0] = new TextToSpeech(c.getApplicationContext(), status -> {
            ok[0] = status == TextToSpeech.SUCCESS;
            ready.countDown();
        }));
        try {
            if (!ready.await(20, TimeUnit.SECONDS) || !ok[0]) return;
            tts[0].setOnUtteranceProgressListener(new UtteranceProgressListener() {
                @Override public void onStart(String id) { }
                @Override public void onDone(String id) {
                    if (id.equals("last")) done.countDown();
                }
                @Override public void onError(String id) {
                    done.countDown();
                }
            });
            for (int i = 0; i < texts.size(); i++)
                tts[0].speak(texts.get(i), TextToSpeech.QUEUE_ADD, null, i == texts.size() - 1 ? "last" : "t" + i);
            done.await(120, TimeUnit.SECONDS);
        } catch (InterruptedException ignored) {
        } finally {
            if (tts[0] != null) main.post(() -> tts[0].shutdown());
        }
    }

    /** Starts the background checks and trip reminders again after the
     *  phone restarts, or Talking Maps is updated. */
    public static class Boot extends BroadcastReceiver {
        @Override
        public void onReceive(Context c, Intent i) {
            schedule(c);
        }
    }
}

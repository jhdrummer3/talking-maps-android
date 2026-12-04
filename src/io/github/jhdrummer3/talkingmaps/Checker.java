// Talking Maps for Android: looks at every saved place and watched route,
// then decides what to tell you about: severe weather, rain starting or
// coming soon, a nice sunny day, and traffic. It runs in the background
// every 15 minutes or more (Android's shortest), and when you ask.
//
// Copyright (C) 2026 Josh. GPL-3.0-or-later.

package io.github.jhdrummer3.talkingmaps;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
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
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

public class Checker extends JobService {
    static final int JOB_ID = 1;

    /** The last weather and alerts got for each place, by place key. */
    static final Map<String, Object[]> CACHE = new HashMap<>();
    /** What the traffic is like on each watched route, by name. */
    static final Map<String, String> TRAFFIC = new HashMap<>();
    private static boolean checking = false;

    // ----- the background job -----

    static void schedule(Context c) {
        JobScheduler js = (JobScheduler) c.getSystemService(Context.JOB_SCHEDULER_SERVICE);
        JSONObject s = Store.settings(c);
        if (!s.optBoolean("keep_watching", true) || Store.places(s).isEmpty() && s.optJSONArray("routes").length() == 0) {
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
        new Thread(() -> {
            try {
                checkAll(getApplicationContext());
            } catch (Exception ignored) {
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

    // ----- checking -----

    /** Check everything now. Call it away from the screen's thread.
     *  Returns how many new alerts there were, or -1 if a check was
     *  already going. */
    static int checkAll(Context c) {
        synchronized (Checker.class) {
            if (checking) return -1;
            checking = true;
        }
        try {
            return check(c);
        } finally {
            synchronized (Checker.class) {
                checking = false;
            }
        }
    }

    private static int check(Context c) {
        JSONObject s = Store.settings(c);
        Map<String, Object[]> places = new HashMap<>();
        for (JSONObject p : Store.places(s)) {
            JSONObject w = null;
            List<JSONObject> a = null;
            String err = null;
            try {
                w = Core.getWeather(s, p.optDouble("lat"), p.optDouble("lon"));
                if (s.optBoolean("alert_severe")) a = Core.getAlerts(s, p);
            } catch (Exception e) {
                err = Core.why(e);
            }
            places.put(Core.placeKey(p), new Object[]{p, w, a, err});
        }
        Map<String, Object[]> routes = new HashMap<>();
        if (!Core.key(s).isEmpty() && s.optBoolean("alert_traffic")) {
            for (JSONObject r : Core.list(s.optJSONArray("routes"))) {
                try {
                    routes.put(Core.str(r, "name"), new Object[]{r, Core.route(s, r.optJSONObject("from"), r.optJSONObject("to"), "DRIVE"), null});
                } catch (Exception e) {
                    routes.put(Core.str(r, "name"), new Object[]{r, null, Core.why(e)});
                }
            }
        }
        return evaluate(c, s, places, routes);
    }

    @SuppressWarnings("unchecked")
    private static int evaluate(Context c, JSONObject s, Map<String, Object[]> places, Map<String, Object[]> routes) {
        JSONObject st = Store.state(c);
        long now = System.currentTimeMillis() / 1000;
        String today = LocalDate.now().toString();
        String unit = Core.unit(s);
        List<String[]> tell = new ArrayList<>();   // title, body, urgent
        for (Map.Entry<String, Object[]> e : places.entrySet()) {
            String k = e.getKey();
            JSONObject p = (JSONObject) e.getValue()[0];
            JSONObject w = (JSONObject) e.getValue()[1];
            List<JSONObject> alerts = (List<JSONObject>) e.getValue()[2];
            if (e.getValue()[3] != null) continue;
            String name = Core.str(p, "name");
            if (name.isEmpty()) name = Core.str(p, "city");
            if (name.isEmpty()) name = "your place";
            synchronized (CACHE) {
                CACHE.put(k, new Object[]{w, alerts, now});
            }
            // Severe weather: tell about each alert once.
            if (alerts != null) {
                JSONObject seenAll = st.optJSONObject("seen_alerts");
                Set<String> seen = new HashSet<>();
                JSONArray sa = seenAll.optJSONArray(k);
                if (sa != null) for (int i = 0; i < sa.length(); i++) seen.add(sa.optString(i));
                JSONArray ids = new JSONArray();
                for (JSONObject a : alerts) {
                    ids.put(Core.str(a, "id"));
                    if (seen.contains(Core.str(a, "id"))) continue;
                    String body = Core.str(a, "title");
                    if (!Core.str(a, "ends").isEmpty()) body += " Until " + Core.str(a, "ends") + ".";
                    String instr = Core.str(a, "instruction");
                    if (!instr.isEmpty()) body += " " + (instr.length() > 300 ? instr.substring(0, 300) : instr);
                    String sev = Core.str(a, "severity");
                    tell.add(new String[]{"Weather alert for " + name, body,
                        sev.equals("severe") || sev.equals("extreme") ? "1" : ""});
                }
                Core.put(seenAll, k, ids);
            }
            if (w == null) continue;
            JSONObject n = Core.obj(w, "now");
            List<JSONObject> hours = Core.list(w.optJSONArray("hours"));
            // Rain: tell when it starts, or is likely within 2 hours.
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
                        String body = raining
                            ? "It's raining at " + name + " now: " + Core.str(n, "text") + ", " + Core.t(n, "temp") + unit + "."
                            : "Rain is likely at " + name + " around " + Core.str(soon, "label") + ", "
                                + soon.optInt("rain_chance") + " percent chance, about " + Core.t(soon, "temp") + unit
                                + ". Now it's " + Core.t(n, "temp") + unit + ".";
                        tell.add(new String[]{"Rain at " + name, body, ""});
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
                if (s.optBoolean("metric")) {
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
                    Core.put(sunny, k, today);
                }
            }
        }
        // Traffic on watched routes.
        for (Map.Entry<String, Object[]> e : routes.entrySet()) {
            String rname = e.getKey();
            JSONObject res = (JSONObject) e.getValue()[1];
            if (res == null) {
                TRAFFIC.put(rname, "Couldn't check: " + e.getValue()[2]);
                continue;
            }
            long dur = res.optLong("duration");
            long delay = Math.max(0, dur - (Core.has(res, "normal") ? res.optLong("normal") : dur));
            TRAFFIC.put(rname, Core.fmtDuration(dur) + " now"
                + (delay >= 60 ? ", " + Core.fmtDuration(delay) + " slower than usual" : ", traffic is normal"));
            JSONObject traffic = st.optJSONObject("traffic");
            JSONObject t = traffic.optJSONObject(rname);
            if (t == null) {
                t = Core.o("at", 0, "delay", 0);
                Core.put(traffic, rname, t);
            }
            if (delay >= s.optInt("traffic_minutes", 10) * 60L) {
                if (now - t.optLong("at") > 45 * 60 || delay > t.optLong("delay") + 600) {
                    String summary = Core.str(res, "summary");
                    tell.add(new String[]{"Traffic on " + rname, "The drive is " + Core.fmtDuration(delay)
                        + " slower than usual. It takes " + Core.fmtDuration(dur) + " now"
                        + (summary.isEmpty() ? "" : ", via " + summary) + ".", delay >= 20 * 60 ? "1" : ""});
                    Core.put(t, "at", now, "delay", delay);
                }
            } else if (delay < 300) {
                Core.put(t, "at", 0, "delay", 0);
            }
        }
        String when = java.time.LocalDateTime.now().format(
            java.time.format.DateTimeFormatter.ofPattern("EEEE h:mm a", java.util.Locale.US));
        for (String[] m : tell) st.optJSONArray("history").put(Core.o("when", when, "title", m[0], "body", m[1]));
        Store.saveState(c, st);
        for (String[] m : tell) notify(c, s, m[0], m[1], !m[2].isEmpty());
        if (s.optBoolean("speak_alerts") && !tell.isEmpty()) {
            List<String> say = new ArrayList<>();
            for (String[] m : tell) say.add(m[0] + ". " + m[1]);
            speak(c, say);
        }
        return tell.size();
    }

    // ----- telling you -----

    static void channels(Context c) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        NotificationChannel a = new NotificationChannel("alerts", "Weather, rain and traffic", NotificationManager.IMPORTANCE_DEFAULT);
        a.setDescription("Rain coming, nice days, traffic on routes you watch, and weather alerts.");
        NotificationChannel u = new NotificationChannel("urgent", "Severe weather and bad traffic", NotificationManager.IMPORTANCE_HIGH);
        u.setDescription("Severe or extreme weather alerts, and traffic 20 minutes or more slower than usual.");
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

    /** Starts the background checks again after the phone restarts. */
    public static class Boot extends android.content.BroadcastReceiver {
        @Override
        public void onReceive(Context c, Intent i) {
            schedule(c);
        }
    }
}

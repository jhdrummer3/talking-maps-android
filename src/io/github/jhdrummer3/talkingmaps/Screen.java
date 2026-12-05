// Talking Maps for Android: what every screen shares. Everything is a
// standard Android control (buttons, text boxes with labels, switches,
// headings), so TalkBack reads each one by itself and says what it is.
// Results are split into one line per item, so swiping right reads them
// one at a time.
//
// Copyright (C) 2026 Josh. GPL-3.0-or-later.

package io.github.jhdrummer3.talkingmaps;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Insets;
import android.graphics.Typeface;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.inputmethod.EditorInfo;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.Switch;
import android.widget.TextView;

import org.json.JSONObject;

import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.IntConsumer;

public abstract class Screen extends Activity {
    static final ExecutorService POOL = Executors.newCachedThreadPool();

    JSONObject s;
    LinearLayout body;
    TextView status;
    ScrollView scroll;
    private Consumer<JSONObject> pendingLocation;

    abstract String title();

    abstract void build();

    boolean isMain() {
        return false;
    }

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        s = Store.settings(this);
        setTitle(title());
        if (getActionBar() != null && !isMain()) getActionBar().setDisplayHomeAsUpEnabled(true);

        LinearLayout outer = new LinearLayout(this);
        outer.setOrientation(LinearLayout.VERTICAL);
        // The status line: whatever Talking Maps is doing or has just found.
        // TalkBack reads it out when it changes.
        status = new TextView(this);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        status.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        status.setPadding(dp(16), dp(8), dp(16), dp(8));
        outer.addView(status);
        scroll = new ScrollView(this);
        body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(16), dp(8), dp(16), dp(24));
        scroll.addView(body);
        outer.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        // Keep clear of the status bar and the gesture bar on newer phones.
        outer.setOnApplyWindowInsetsListener((v, insets) -> {
            if (Build.VERSION.SDK_INT >= 30) {
                Insets i = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.ime());
                v.setPadding(i.left, 0, i.right, i.bottom);
            }
            return insets;
        });
        setContentView(outer);
        build();
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == android.R.id.home) {
            finish();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    // ----- building screens -----

    TextView heading(String text) {
        return heading(body, text);
    }

    TextView heading(LinearLayout into, String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setPadding(0, dp(16), 0, dp(6));
        if (Build.VERSION.SDK_INT >= 28) t.setAccessibilityHeading(true);
        into.addView(t);
        return t;
    }

    TextView text(String text) {
        return text(body, text);
    }

    TextView text(LinearLayout into, String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        t.setPadding(0, dp(6), 0, dp(6));
        t.setFocusable(true);
        into.addView(t);
        return t;
    }

    Button button(String text, Runnable onClick) {
        return button(body, text, onClick);
    }

    Button button(LinearLayout into, String text, Runnable onClick) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        b.setMinHeight(dp(56));
        b.setOnClickListener(v -> onClick.run());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(4);
        into.addView(b, lp);
        return b;
    }

    /** A text box with a label TalkBack reads with it. */
    EditText field(String label, String hint, boolean numbers, Runnable onEnter) {
        TextView l = new TextView(this);
        l.setText(label);
        l.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        l.setPadding(0, dp(10), 0, 0);
        EditText e = new EditText(this);
        e.setId(View.generateViewId());
        l.setLabelFor(e.getId());
        e.setHint(hint);
        e.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        e.setSingleLine(true);
        e.setMinHeight(dp(56));
        e.setInputType(numbers ? InputType.TYPE_CLASS_NUMBER : InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        if (onEnter != null) {
            e.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
            e.setOnEditorActionListener((v, id, ev) -> {
                onEnter.run();
                return true;
            });
        }
        body.addView(l);
        body.addView(e);
        return e;
    }

    /** A choice box with a label TalkBack reads with it. */
    Spinner spinner(String label, String[] items, int selected) {
        TextView l = new TextView(this);
        l.setText(label);
        l.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        l.setPadding(0, dp(10), 0, 0);
        Spinner sp = new Spinner(this);
        sp.setId(View.generateViewId());
        l.setLabelFor(sp.getId());
        sp.setContentDescription(label);
        ArrayAdapter<String> ad = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, items);
        ad.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        sp.setAdapter(ad);
        sp.setMinimumHeight(dp(56));
        if (selected >= 0 && selected < items.length) sp.setSelection(selected);
        body.addView(l);
        body.addView(sp);
        return sp;
    }

    Switch toggle(String label, String key) {
        Switch sw = new Switch(this);
        sw.setText(label);
        sw.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        sw.setMinHeight(dp(56));
        sw.setChecked(s.optBoolean(key));
        sw.setOnCheckedChangeListener((v, on) -> {
            Store.set(this, s, key, on);
            Checker.schedule(this);
        });
        body.addView(sw);
        return sw;
    }

    LinearLayout group() {
        LinearLayout g = new LinearLayout(this);
        g.setOrientation(LinearLayout.VERTICAL);
        body.addView(g);
        return g;
    }

    /** Fill a group with lines of text, one per item for TalkBack. The
     *  lines already there are written over rather than taken away, so
     *  someone reading them with TalkBack stays on the line they were on
     *  when new weather comes in. */
    void lines(LinearLayout g, List<String> lines) {
        List<String> keep = new java.util.ArrayList<>();
        for (String line : lines) if (!line.isEmpty()) keep.add(line);
        for (int i = g.getChildCount() - 1; i >= 0; i--)
            if (!(g.getChildAt(i) instanceof TextView) || g.getChildAt(i) instanceof Button) g.removeViewAt(i);
        while (g.getChildCount() > keep.size()) g.removeViewAt(g.getChildCount() - 1);
        for (int i = 0; i < keep.size(); i++) {
            String line = keep.get(i);
            TextView t = i < g.getChildCount() ? (TextView) g.getChildAt(i) : text(g, line);
            if (!line.contentEquals(t.getText())) t.setText(line);
            boolean head = line.endsWith(":") && line.length() < 60;
            t.setTypeface(head ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            if (Build.VERSION.SDK_INT >= 28) t.setAccessibilityHeading(head);
        }
    }

    /** Fill a group with things to pick; picking one runs onPick. */
    void rows(LinearLayout g, List<String> items, String empty, IntConsumer onPick) {
        g.removeAllViews();
        if (items.isEmpty()) {
            text(g, empty);
            return;
        }
        for (int i = 0; i < items.size(); i++) {
            final int n = i;
            Button b = new Button(this, null, android.R.attr.borderlessButtonStyle);
            b.setText(items.get(i));
            b.setAllCaps(false);
            b.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
            b.setMinHeight(dp(56));
            b.setOnClickListener(v -> onPick.accept(n));
            g.addView(b, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
    }

    /** Put TalkBack's focus on a view, such as the first result. */
    void focus(View v) {
        v.post(() -> {
            v.requestFocus();
            v.sendAccessibilityEvent(android.view.accessibility.AccessibilityEvent.TYPE_VIEW_FOCUSED);
            v.performAccessibilityAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null);
        });
    }

    void focusFirst(LinearLayout g) {
        if (g.getChildCount() > 0) focus(g.getChildAt(0));
    }

    // ----- telling you things -----

    void say(String text) {
        if (text.equals(status.getText().toString())) text = text + " ";
        status.setText(text);
    }

    /** Say something, with a sound effect that tells what kind of news it is. */
    void say(String text, int sound) {
        Sounds.play(this, s, sound);
        say(text);
    }

    void choose(String title, String[] items, IntConsumer onPick) {
        new AlertDialog.Builder(this).setTitle(title)
            .setItems(items, (d, which) -> onPick.accept(which))
            .setNegativeButton("Cancel", null).show();
    }

    void ask(String title, String hint, String start, Consumer<String> onOk) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setContentDescription(hint);
        e.setText(start);
        e.setSingleLine(true);
        e.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        LinearLayout box = new LinearLayout(this);
        box.setPadding(dp(20), dp(8), dp(20), 0);
        box.addView(e, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        new AlertDialog.Builder(this).setTitle(title).setView(box)
            .setPositiveButton("OK", (d, w) -> onOk.accept(e.getText().toString().trim()))
            .setNegativeButton("Cancel", null).show();
    }

    void message(String title, String text) {
        new AlertDialog.Builder(this).setTitle(title).setMessage(text).setPositiveButton("OK", null).show();
    }

    // ----- doing things away from the screen -----

    <T> void run(Callable<T> work, BiConsumer<T, Throwable> done) {
        POOL.execute(() -> {
            T res = null;
            Throwable err = null;
            try {
                res = work.call();
            } catch (Throwable e) {
                err = e;
            }
            final T r = res;
            final Throwable e = err;
            runOnUiThread(() -> {
                if (!isFinishing() && !isDestroyed()) done.accept(r, e);
            });
        });
    }

    // ----- other apps -----

    void openInMaps(double lat, double lon, String label, String mode) {
        String travel = mode == null ? null : mode.equals("WALK") ? "walking" : mode.equals("BICYCLE") ? "bicycling"
            : mode.equals("TRANSIT") ? "transit" : "driving";
        String url = travel == null
            ? "https://www.google.com/maps/search/?api=1&query=" + lat + "," + lon
            : "https://www.google.com/maps/dir/?api=1&destination=" + lat + "," + lon + "&travelmode=" + travel;
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (Exception e) {
            say("No maps app or web browser could open it.");
        }
    }

    void call(String phone) {
        try {
            startActivity(new Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + Uri.encode(phone))));
        } catch (Exception e) {
            say("This phone can't make calls.");
        }
    }

    // ----- where am I -----

    /** Find where the phone is now, as an address. Asks for permission
     *  the first time. Falls back to the internet connection's location. */
    void whereAmI(Consumer<JSONObject> got) {
        boolean fine = checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
        boolean coarse = checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED;
        if (!fine && !coarse) {
            pendingLocation = got;
            say("Talking Maps needs permission to use your location.");
            requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION}, 7);
            return;
        }
        LocationManager lm = getSystemService(LocationManager.class);
        if (Build.VERSION.SDK_INT >= 28 && !lm.isLocationEnabled()) {
            say("Location is turned off in the phone's settings, so this uses your internet connection instead.");
            byInternet(got);
            return;
        }
        say("Finding where you are...");
        AtomicBoolean once = new AtomicBoolean(false);
        Handler h = new Handler(Looper.getMainLooper());
        Consumer<Location> fix = loc -> {
            if (!once.compareAndSet(false, true)) return;
            if (loc == null) {
                for (String p : lm.getProviders(true)) {
                    try {
                        Location l = lm.getLastKnownLocation(p);
                        if (l != null && (loc == null || l.getTime() > loc.getTime())) loc = l;
                    } catch (SecurityException ignored) { }
                }
            }
            if (loc == null) {
                byInternet(got);
                return;
            }
            final Location l = loc;
            run(() -> {
                JSONObject p = Core.reverse(s, l.getLatitude(), l.getLongitude());
                Core.put(p, "lat", l.getLatitude(), "lon", l.getLongitude());
                if (l.hasAccuracy())
                    Core.put(p, "how", "Your phone's location, to within about "
                        + Core.fmtMeters(l.getAccuracy(), s.optBoolean("metric")) + ".");
                return p;
            }, (p, err) -> {
                if (err != null) {
                    // No address known: still give the spot itself.
                    p = Core.o("address", String.format(java.util.Locale.US, "%.5f, %.5f", l.getLatitude(), l.getLongitude()),
                        "lat", l.getLatitude(), "lon", l.getLongitude(), "city", "", "state", "", "zip", "", "country", "");
                }
                got.accept(p);
            });
        };
        h.postDelayed(() -> fix.accept(null), 20000);
        // Ask every location source at once: Google's (fused), GPS and
        // Wi-Fi or mobile network. The first answer wins.
        List<String> providers = new java.util.ArrayList<>();
        if (Build.VERSION.SDK_INT >= 31 && lm.hasProvider(LocationManager.FUSED_PROVIDER)) providers.add(LocationManager.FUSED_PROVIDER);
        if (fine && lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) providers.add(LocationManager.GPS_PROVIDER);
        if (lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) providers.add(LocationManager.NETWORK_PROVIDER);
        int[] misses = {0};
        Consumer<Location> one = loc -> {
            if (loc != null) fix.accept(loc);
            else if (++misses[0] >= providers.size()) fix.accept(null);
        };
        if (providers.isEmpty()) {
            fix.accept(null);
            return;
        }
        for (String provider : providers) {
            try {
                if (Build.VERSION.SDK_INT >= 30) {
                    lm.getCurrentLocation(provider, new CancellationSignal(), getMainExecutor(), one);
                } else {
                    lm.requestSingleUpdate(provider, new LocationListener() {
                        @Override public void onLocationChanged(Location location) {
                            one.accept(location);
                        }
                        @Override public void onStatusChanged(String p, int st, Bundle b) { }
                        @Override public void onProviderEnabled(String p) { }
                        @Override public void onProviderDisabled(String p) { }
                    }, Looper.getMainLooper());
                }
            } catch (Exception e) {
                one.accept(null);
            }
        }
    }

    private void byInternet(Consumer<JSONObject> got) {
        run(() -> Core.locateByInternet(s), (p, err) -> {
            if (err != null) say(Core.why(err));
            else got.accept(p);
        });
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] results) {
        super.onRequestPermissionsResult(code, perms, results);
        if (code != 7 || pendingLocation == null) return;
        Consumer<JSONObject> got = pendingLocation;
        pendingLocation = null;
        boolean ok = false;
        for (int r : results) ok |= r == PackageManager.PERMISSION_GRANTED;
        if (ok) whereAmI(got);
        else {
            say("Without location permission, this uses your internet connection, which may only find your city.");
            byInternet(got);
        }
    }

    // ----- the place you're looking at -----

    JSONObject place() {
        return Store.current(s);
    }

    /** Get the weather and alerts for a place, and keep them. done gets
     *  what is now known about the place. The weather and the alerts are
     *  asked for separately, so that one failing never hides the other.
     *  An answer for a place that is no longer the chosen one is dropped:
     *  it must never be shown under the name of the place chosen now. */
    void loadWeather(JSONObject p, java.util.function.Consumer<Core.Weather> done) {
        JSONObject st = s;
        String k = Core.placeKey(p);
        run(() -> Checker.keep(k, Core.fetchAll(st, p, true)), (got, err) -> {
            JSONObject now = place();
            if (now == null || !Core.placeKey(now).equals(k)) return;
            if (got == null) {
                got = new Core.Weather();
                got.weatherError = Core.why(err);
            }
            done.accept(got);
        });
    }

    static Core.Weather cached(JSONObject p) {
        return Checker.cached(p);
    }

    /** Whether what is known about a place is less than ten minutes old. */
    static boolean fresh(Core.Weather got) {
        return got != null && System.currentTimeMillis() / 1000 - got.when < 600;
    }
}

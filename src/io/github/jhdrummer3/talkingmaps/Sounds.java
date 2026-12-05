// Talking Maps for Android: sound effects. Short sounds that say what
// happened before the voice does: a search starting, results found,
// nothing found, an error, a place saved or removed, each move on the
// map (east in the right ear, west in the left, north higher, south
// lower), and a different sound for each kind of alert.
//
// The sounds are made by the app itself, so there are no sound files.
// They play as "sonification", the same kind of sound TalkBack's own
// clicks are, so they mix with TalkBack's speech instead of stopping it.
//
// Copyright (C) 2026 Josh. GPL-3.0-or-later.

package io.github.jhdrummer3.talkingmaps;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;

import org.json.JSONObject;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

final class Sounds {
    private Sounds() { }

    static final int WORKING = 1, DONE = 2, NONE = 3, ERROR = 4, SAVED = 5, REMOVED = 6,
        ZOOM_IN = 7, ZOOM_OUT = 8, EDGE = 9, ROUTE = 10,
        SEVERE = 11, RAIN = 12, SUNNY = 13, TRAFFIC = 14, LEAVE = 15;

    /** What each sound means, in the order "Hear every sound" plays them. */
    static final int[] ALL = {WORKING, DONE, NONE, ERROR, SAVED, REMOVED, ROUTE,
        ZOOM_IN, ZOOM_OUT, EDGE, SEVERE, RAIN, SUNNY, TRAFFIC, LEAVE};

    static String meaning(int sound) {
        switch (sound) {
            case WORKING: return "Searching or checking has started";
            case DONE: return "Found it, or done";
            case NONE: return "Nothing found";
            case ERROR: return "Something went wrong";
            case SAVED: return "Place saved";
            case REMOVED: return "Removed or canceled";
            case ROUTE: return "Directions are ready";
            case ZOOM_IN: return "Zoomed in, smaller moves";
            case ZOOM_OUT: return "Zoomed out, bigger moves";
            case EDGE: return "Can't go further";
            case SEVERE: return "Severe weather alert";
            case RAIN: return "Rain or snow alert";
            case SUNNY: return "Nice sunny day";
            case TRAFFIC: return "Traffic alert";
            case LEAVE: return "Time to leave";
            default: return "";
        }
    }

    static final String[] VOLUMES = {"Quiet", "Medium", "Loud"};
    private static final float[] GAIN = {0.18f, 0.35f, 0.6f};

    private static final int RATE = 22050;
    private static final ExecutorService PLAYER = Executors.newSingleThreadExecutor();

    static boolean on(JSONObject s) {
        return s == null || s.optBoolean("sounds", true);
    }

    private static float gain(JSONObject s) {
        int v = s == null ? 1 : s.optInt("sound_volume", 1);
        return GAIN[Math.max(0, Math.min(GAIN.length - 1, v))];
    }

    /** Play one of the sounds above, if sound effects are on. */
    static void play(Context c, JSONObject s, int sound) {
        if (!on(s) || sound == 0) return;
        float g = gain(s);
        PLAYER.execute(() -> out(make(sound), g));
    }

    /** A footstep on the map: dx is -1 for west and 1 for east (heard in
     *  the left or right ear), dy is -1 for north (higher) and 1 for south
     *  (lower). */
    static void move(Context c, JSONObject s, int dx, int dy) {
        if (!on(s)) return;
        float g = gain(s);
        double f = dy < 0 ? 880 : dy > 0 ? 330 : 554;
        float pan = dx < 0 ? -0.9f : dx > 0 ? 0.9f : 0f;
        PLAYER.execute(() -> {
            float[] st = step(f);
            out(pan(st, pan), g);
        });
    }

    // ----- making the sounds -----

    private static float[] make(int sound) {
        switch (sound) {
            case WORKING: return mono(cat(tick(1400), rest(0.05), tick(1800)));
            case DONE: return mono(cat(note(784, 0.09, 0), note(1175, 0.18, 0)));
            case NONE: return mono(note(392, 0.22, 0));
            case ERROR: return mono(cat(note(330, 0.14, 0.35), note(220, 0.26, 0.35)));
            case SAVED: return mono(cat(note(659, 0.07, 0), note(880, 0.07, 0), note(1319, 0.2, 0)));
            case REMOVED: return mono(cat(note(784, 0.09, 0), note(523, 0.18, 0)));
            case ROUTE: return mono(cat(bell(1047, 0.16), rest(0.04), bell(1319, 0.3)));
            case ZOOM_IN: return mono(sweep(400, 1200, 0.18));
            case ZOOM_OUT: return mono(sweep(1200, 400, 0.18));
            case EDGE: return mono(thud());
            case SEVERE: return mono(cat(note(1047, 0.16, 0.2), note(784, 0.16, 0.2), note(1047, 0.16, 0.2),
                note(784, 0.16, 0.2), note(1047, 0.16, 0.2), note(784, 0.24, 0.2)));
            case RAIN: return mono(cat(drop(1600), rest(0.09), drop(1250), rest(0.13), drop(1450), rest(0.07), drop(1100)));
            case SUNNY: return mono(cat(bell(1047, 0.08), bell(1319, 0.08), bell(1568, 0.08), bell(2093, 0.35)));
            case TRAFFIC: return mono(cat(horn(0.16), rest(0.07), horn(0.28)));
            case LEAVE: return mono(cat(note(523, 0.1, 0), note(659, 0.1, 0), note(784, 0.1, 0), note(1047, 0.28, 0)));
            default: return new float[0];
        }
    }

    /** A plain note: a sine with a little of its octave, a soft start and
     *  a fading end. buzz adds odd harmonics for a harsher sound. */
    private static float[] note(double f, double secs, double buzz) {
        int n = (int) (secs * RATE);
        float[] a = new float[n];
        for (int i = 0; i < n; i++) {
            double t = (double) i / RATE;
            double w = Math.sin(2 * Math.PI * f * t) + 0.25 * Math.sin(4 * Math.PI * f * t);
            if (buzz > 0) w += buzz * (Math.sin(6 * Math.PI * f * t) / 3 + Math.sin(10 * Math.PI * f * t) / 5);
            a[i] = (float) (w * env(i, n, 0.01, 0.5) * 0.7);
        }
        return a;
    }

    /** A bell: a bright note that rings and fades. */
    private static float[] bell(double f, double secs) {
        int n = (int) (secs * RATE);
        float[] a = new float[n];
        for (int i = 0; i < n; i++) {
            double t = (double) i / RATE;
            double w = Math.sin(2 * Math.PI * f * t) + 0.4 * Math.sin(2 * Math.PI * f * 2.76 * t) * Math.exp(-t * 20);
            a[i] = (float) (w * Math.exp(-t * 6) * Math.min(1, i / (0.004 * RATE)) * 0.7);
        }
        return a;
    }

    private static float[] tick(double f) {
        int n = (int) (0.025 * RATE);
        float[] a = new float[n];
        for (int i = 0; i < n; i++) {
            double t = (double) i / RATE;
            a[i] = (float) (Math.sin(2 * Math.PI * f * t) * Math.exp(-t * 180) * 0.8);
        }
        return a;
    }

    /** A footstep: a short knock with a little noise, like a step. */
    private static float[] step(double f) {
        int n = (int) (0.09 * RATE);
        float[] a = new float[n];
        java.util.Random r = new java.util.Random(7);
        for (int i = 0; i < n; i++) {
            double t = (double) i / RATE;
            double w = Math.sin(2 * Math.PI * f * t) * Math.exp(-t * 40) + (r.nextDouble() * 2 - 1) * 0.35 * Math.exp(-t * 90);
            a[i] = (float) (w * Math.min(1, i / (0.002 * RATE)) * 0.8);
        }
        return a;
    }

    private static float[] sweep(double f0, double f1, double secs) {
        int n = (int) (secs * RATE);
        float[] a = new float[n];
        double ph = 0;
        for (int i = 0; i < n; i++) {
            double f = f0 + (f1 - f0) * i / n;
            ph += 2 * Math.PI * f / RATE;
            a[i] = (float) (Math.sin(ph) * env(i, n, 0.02, 0.3) * 0.6);
        }
        return a;
    }

    private static float[] thud() {
        int n = (int) (0.2 * RATE);
        float[] a = new float[n];
        double ph = 0;
        for (int i = 0; i < n; i++) {
            double t = (double) i / RATE;
            ph += 2 * Math.PI * (140 - 70 * t / 0.2) / RATE;
            a[i] = (float) (Math.sin(ph) * Math.exp(-t * 18) * Math.min(1, i / (0.002 * RATE)));
        }
        return a;
    }

    /** A water drop: a quick upward glide that fades. */
    private static float[] drop(double f) {
        int n = (int) (0.07 * RATE);
        float[] a = new float[n];
        double ph = 0;
        for (int i = 0; i < n; i++) {
            double t = (double) i / RATE;
            ph += 2 * Math.PI * f * (1 + t * 8) / RATE;
            a[i] = (float) (Math.sin(ph) * Math.exp(-t * 55) * Math.min(1, i / (0.002 * RATE)) * 0.8);
        }
        return a;
    }

    /** A car horn: two notes a little apart, with a reedy sound. */
    private static float[] horn(double secs) {
        int n = (int) (secs * RATE);
        float[] a = new float[n];
        for (int i = 0; i < n; i++) {
            double t = (double) i / RATE;
            double w = 0;
            for (double f : new double[]{415, 523}) {
                for (int h = 1; h <= 5; h += 2) w += Math.sin(2 * Math.PI * f * h * t) / h;
            }
            a[i] = (float) (w * 0.3 * env(i, n, 0.01, 0.1));
        }
        return a;
    }

    private static float[] rest(double secs) {
        return new float[(int) (secs * RATE)];
    }

    /** Fade in over the first part and out over the last part. */
    private static double env(int i, int n, double attack, double release) {
        double at = attack * RATE, rel = release * n;
        double e = 1;
        if (i < at) e = i / at;
        if (i > n - rel) e = Math.min(e, (n - i) / rel);
        return e;
    }

    private static float[] cat(float[]... parts) {
        int n = 0;
        for (float[] p : parts) n += p.length;
        float[] a = new float[n];
        int at = 0;
        for (float[] p : parts) {
            System.arraycopy(p, 0, a, at, p.length);
            at += p.length;
        }
        return a;
    }

    /** Mono to stereo, the same in both ears. */
    private static float[] mono(float[] m) {
        return pan(m, 0);
    }

    /** Mono to stereo: -1 is all left, 1 is all right. */
    static float[] pan(float[] m, float p) {
        double ang = (p + 1) * Math.PI / 4;
        float l = (float) Math.cos(ang) * 1.41f, r = (float) Math.sin(ang) * 1.41f;
        float[] st = new float[m.length * 2];
        for (int i = 0; i < m.length; i++) {
            st[2 * i] = Math.min(1, m[i] * l);
            st[2 * i + 1] = Math.min(1, m[i] * r);
        }
        return st;
    }

    /** Turn stereo samples into 16-bit sound, with the volume applied. */
    static short[] pcm(float[] st, float g) {
        short[] out = new short[st.length];
        for (int i = 0; i < st.length; i++) {
            float v = Math.max(-1, Math.min(1, st[i] * g));
            out[i] = (short) (v * 32767);
        }
        return out;
    }

    private static void out(float[] st, float g) {
        if (st.length == 0) return;
        short[] pcm = pcm(st, g);
        AudioTrack t = null;
        try {
            t = new AudioTrack.Builder()
                .setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                .setAudioFormat(new AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build())
                .setTransferMode(AudioTrack.MODE_STATIC)
                .setBufferSizeInBytes(pcm.length * 2)
                .build();
            t.write(pcm, 0, pcm.length);
            t.play();
            // Wait for it to finish, so sounds play one after another.
            Thread.sleep(pcm.length / 2 * 1000L / RATE + 30);
        } catch (Exception ignored) {
            // No sound is never a reason to stop the app.
        } finally {
            if (t != null) t.release();
        }
    }
}

package de.mein.equalizer;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Einstellungen und Songliste. */
final class Store {
    private static final String START = "{\"g\":[4.5,3.5,2,-0.5,-1.5,-0.5,1.5,3,4,4],\"pre\":0,\"auto\":true,\"bal\":0,\"on\":true,\"own\":[],\"shuf\":false,\"rep\":false,\"mode\":\"player\"}";
    static volatile int rev = 1;   // steigt, wenn das Widget etwas aendert, damit die Oberflaeche neu liest

    static SharedPreferences prefs(Context c) { return c.getSharedPreferences("eq", Context.MODE_PRIVATE); }
    static String state(Context c) { return prefs(c).getString("state", START); }
    static void save(Context c, String json) { prefs(c).edit().putString("state", json).apply(); }

    static JSONObject read(Context c) {
        try { return new JSONObject(state(c)); } catch (JSONException e) { save(c, START); }
        try { return new JSONObject(START); } catch (JSONException e) { throw new IllegalStateException(e); }
    }

    static double[] gains(JSONArray a) {
        double[] g = new double[10];
        for (int i = 0; i < 10; i++) g[i] = a == null ? 0 : Math.max(-12, Math.min(12, a.optDouble(i, 0)));
        return g;
    }

    private static final class Preset { final String name; final double[] g; Preset(String n, double[] g) { name = n; this.g = g; } }

    private static List<Preset> all(JSONObject s) {
        List<Preset> l = new ArrayList<>();
        JSONArray own = s.optJSONArray("own");
        for (int i = 0; own != null && i < own.length(); i++) {
            JSONObject o = own.optJSONObject(i);
            if (o != null) l.add(new Preset(o.optString("n"), gains(o.optJSONArray("g"))));
        }
        for (int i = 0; i < Eq.NAMES.length; i++) l.add(new Preset(Eq.NAMES[i], Eq.GAINS[i]));
        return l;
    }

    private static int find(List<Preset> l, double[] g) {
        for (int i = 0; i < l.size(); i++) if (Eq.same(l.get(i).g, g)) return i;
        return -1;
    }

    static String name(Context c) {
        JSONObject s = read(c);
        List<Preset> l = all(s);
        int i = find(l, gains(s.optJSONArray("g")));
        return i < 0 ? "Eigener Klang" : l.get(i).name;
    }

    static void step(Context c, int d) {
        JSONObject s = read(c);
        List<Preset> l = all(s);
        int i = find(l, gains(s.optJSONArray("g")));
        Preset p = l.get(i < 0 ? 0 : (i + d + l.size()) % l.size());
        JSONArray g = new JSONArray();
        try { for (double v : p.g) g.put(v); s.put("g", g); } catch (JSONException e) { return; }
        save(c, s.toString());
        rev++;
    }

    static void setOn(Context c, boolean on) {
        JSONObject s = read(c);
        try { s.put("on", on); } catch (JSONException e) { return; }
        save(c, s.toString());
        rev++;
    }

    static String presets() {
        try {
            JSONArray a = new JSONArray();
            for (int i = 0; i < Eq.NAMES.length; i++) {
                JSONArray g = new JSONArray();
                for (double v : Eq.GAINS[i]) g.put(v);
                a.put(new JSONArray().put(Eq.NAMES[i]).put(g));
            }
            return a.toString();
        } catch (JSONException e) { return "[]"; }
    }

    /** Songs als [{"u": Adresse, "n": Name}]. */
    static synchronized JSONArray songs(Context c) {
        try { return new JSONArray(prefs(c).getString("songs", "[]")); } catch (JSONException e) { return new JSONArray(); }
    }
    static synchronized void songs(Context c, JSONArray a) { prefs(c).edit().putString("songs", a.toString()).apply(); }
}

package de.mein.equalizer;

import android.Manifest;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceRequest;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Zeigt die Oberflaeche aus assets/index.html und verbindet sie mit dem Dienst. */
public class MainActivity extends Activity {
    static boolean visible;
    private WebView web;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        web = new WebView(this);
        web.setBackgroundColor(0xFF0F0E0C);
        web.getSettings().setJavaScriptEnabled(true);
        web.setWebViewClient(new WebViewClient() {   // die Oberflaeche verlaesst nie die eigenen Dateien
            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) { return true; }
        });
        web.addJavascriptInterface(new Bridge(), "App");
        setContentView(web);
        web.loadUrl("file:///android_asset/index.html");
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            requestPermissions(new String[] {Manifest.permission.POST_NOTIFICATIONS}, 2);
    }

    @Override protected void onResume() { super.onResume(); visible = true; web.onResume(); send(EqService.APPLY, null); }
    @Override protected void onPause() { visible = false; web.onPause(); super.onPause(); }
    @Override protected void onDestroy() {
        if (EqService.self != null && !EqService.self.needed()) stopService(new Intent(this, EqService.class));
        web.destroy();
        super.onDestroy();
    }

    private void send(String action, String value) {
        try { startService(new Intent(this, EqService.class).setAction(action).putExtra("v", value)); }
        catch (IllegalStateException e) { android.util.Log.w("Equalizer", e); }   // App war schon im Hintergrund
    }

    private void pick() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("audio/*").putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        try { startActivityForResult(i, 1); } catch (ActivityNotFoundException e) { android.util.Log.w("Equalizer", e); }
    }

    @Override protected void onActivityResult(int code, int result, Intent data) {
        super.onActivityResult(code, result, data);
        if (code != 1 || result != RESULT_OK || data == null) return;
        JSONArray songs = Store.songs(this);
        String first = null;
        ClipData many = data.getClipData();
        int n = many != null ? many.getItemCount() : 1;
        for (int i = 0; i < n; i++) {
            Uri u = many != null ? many.getItemAt(i).getUri() : data.getData();
            if (u == null) continue;
            try { getContentResolver().takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION); }
            catch (SecurityException e) { android.util.Log.w("Equalizer", e); }
            if (first == null) first = u.toString();
            boolean known = false;
            for (int k = 0; k < songs.length(); k++) known |= u.toString().equals(songs.optJSONObject(k).optString("u"));
            if (known) continue;
            try { songs.put(new JSONObject().put("u", u.toString()).put("n", title(u))); } catch (JSONException e) { android.util.Log.w("Equalizer", e); }
        }
        Store.songs(this, songs);
        Store.rev++;
        if (first != null) send(EqService.PLAY, first);
    }

    private String title(Uri u) {
        try (Cursor c = getContentResolver().query(u, new String[] {OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst() && c.getString(0) != null) return c.getString(0).replaceAll("\\.[^.]{1,5}$", "");
        } catch (RuntimeException e) { android.util.Log.w("Equalizer", e); }
        return "Song";
    }

    /** Diese Methoden ruft die Oberflaeche als App.name() auf. */
    private final class Bridge {
        @JavascriptInterface public String state() { return Store.state(MainActivity.this); }
        @JavascriptInterface public String presets() { return Store.presets(); }
        @JavascriptInterface public String songs() { return Store.songs(MainActivity.this).toString(); }
        @JavascriptInterface public String status() { return EqService.status; }
        @JavascriptInterface public void save(String json) {
            Store.save(MainActivity.this, json);
            runOnUiThread(() -> { if (EqService.self != null) EqService.self.refresh(); else if (visible) send(EqService.APPLY, null); });
        }
        @JavascriptInterface public void cmd(String action, String value) { runOnUiThread(() -> { if (visible) send(action, value); }); }
        @JavascriptInterface public void add() { runOnUiThread(MainActivity.this::pick); }
        @JavascriptInterface public void remove(String uri) {
            JSONArray old = Store.songs(MainActivity.this), left = new JSONArray();
            for (int i = 0; i < old.length(); i++) if (!uri.equals(old.optJSONObject(i).optString("u"))) left.put(old.optJSONObject(i));
            Store.songs(MainActivity.this, left);
            runOnUiThread(() -> { if (visible) send(EqService.REMOVED, uri); });
        }
    }
}

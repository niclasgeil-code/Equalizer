package de.mein.equalizer;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaMetadata;
import android.media.MediaPlayer;
import android.media.audiofx.AudioEffect;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.util.Log;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Haelt den Equalizer und den Player am Leben, auch bei gesperrtem Bildschirm. Laeuft ganz auf dem Haupt-Thread. */
public class EqService extends Service {
    static final String APPLY = "apply", PLAY = "play", TOGGLE = "toggle", NEXT = "next", PREV = "prev", SEEK = "seek", QUIT = "quit",
        REMOVED = "removed", PRESET_NEXT = "presetNext", PRESET_BACK = "presetBack", POWER = "power";
    static EqService self;
    static volatile String status = "{}";

    private final Handler main = new Handler(Looper.getMainLooper());
    private final Map<Integer, Fx> effects = new HashMap<>();
    private final Map<Integer, String> others = new HashMap<>();   // Sitzungen, die andere Apps melden
    private AudioManager audio;
    private MediaSession session;
    private MediaPlayer mp;
    private AudioFocusRequest focus;
    private int own;
    private boolean ready, resume, front;
    private String song = "", title = "", error = "";

    private final BroadcastReceiver sessions = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            int id = i.getIntExtra(AudioEffect.EXTRA_AUDIO_SESSION, -1);
            String app = i.getStringExtra(AudioEffect.EXTRA_PACKAGE_NAME);
            if (id <= 0 || getPackageName().equals(app)) return;
            if (AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION.equals(i.getAction())) others.put(id, app == null ? "App" : app);
            else others.remove(id);
            refresh();
        }
    };
    private final BroadcastReceiver unplugged = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { pause(false); }
    };
    private final Runnable tick = new Runnable() {
        @Override public void run() { report(); if (playing()) main.postDelayed(this, 500); }
    };

    @Override public void onCreate() {
        super.onCreate();
        self = this;
        audio = (AudioManager) getSystemService(AUDIO_SERVICE);
        own = audio.generateAudioSessionId();
        getSystemService(NotificationManager.class).createNotificationChannel(new NotificationChannel("eq", "Equalizer läuft", NotificationManager.IMPORTANCE_LOW));
        session = new MediaSession(this, "MeinEqualizer");
        session.setCallback(new MediaSession.Callback() {
            @Override public void onPlay() { play(); }
            @Override public void onPause() { pause(false); }
            @Override public void onSkipToNext() { step(1); }
            @Override public void onSkipToPrevious() { step(-1); }
            @Override public void onSeekTo(long ms) { seek(ms); }
            @Override public void onStop() { quit(); }
        });
        IntentFilter f = new IntentFilter(AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION);
        f.addAction(AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(sessions, f, Context.RECEIVER_EXPORTED);   // die Meldung kommt von anderen Apps
        else registerReceiver(sessions, f);
        registerReceiver(unplugged, new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY));
    }

    @Override public int onStartCommand(Intent i, int flags, int id) {
        String a = i == null || i.getAction() == null ? APPLY : i.getAction(), v = i == null ? null : i.getStringExtra("v");
        if (i != null && i.getBooleanExtra("fg", false)) { foreground(); shown = ""; }   // vom Widget: Android verlangt das innerhalb von Sekunden
        switch (a) {
            case PLAY: if (v != null) load(v); break;
            case TOGGLE: if (playing()) pause(false); else play(); break;
            case NEXT: step(1); break;
            case PREV: step(-1); break;
            case SEEK: try { seek(Long.parseLong(v)); } catch (NumberFormatException e) { Log.w("Equalizer", e); } break;
            case REMOVED: if (song.equals(v)) drop(); break;
            case PRESET_NEXT: Store.step(this, 1); break;
            case PRESET_BACK: Store.step(this, -1); break;
            case POWER: Store.setOn(this, !Store.read(this).optBoolean("on", true)); break;
            case QUIT: quit(); return START_NOT_STICKY;
            default: break;
        }
        refresh();
        if (!needed() && !MainActivity.visible) stopSelf();
        return needed() ? START_STICKY : START_NOT_STICKY;
    }

    /** Muss der Dienst ohne offene App weiterlaufen? */
    boolean needed() {
        JSONObject s = Store.read(this);
        return !song.isEmpty() || (s.optBoolean("on", true) && !"player".equals(s.optString("mode")));
    }

    /** Bringt Effekte, Benachrichtigung und Widget auf den Stand der Einstellungen. */
    void refresh() {
        JSONObject s = Store.read(this);
        double[] g = Store.gains(s.optJSONArray("g"));
        String mode = s.optString("mode", "player");
        boolean on = s.optBoolean("on", true), auto = s.optBoolean("auto", true);
        double pre = auto ? Eq.headroom(g) : Math.max(-18, Math.min(6, s.optDouble("pre", 0)));

        // Bei "alle" nur Sitzung 0, sonst wuerde der eigene Player zweimal bearbeitet.
        Set<Integer> want = new LinkedHashSet<>();
        if (mode.equals("all")) want.add(0); else want.add(own);
        if (mode.equals("apps")) want.addAll(others.keySet());
        if (!on) want.clear();
        for (Iterator<Map.Entry<Integer, Fx>> it = effects.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<Integer, Fx> e = it.next();
            if (!want.contains(e.getKey())) { e.getValue().release(); it.remove(); }
        }
        String fault = "";
        for (int id : want) {
            Fx fx = effects.get(id);
            if (fx == null) {
                try { fx = new Fx(id); effects.put(id, fx); }
                catch (RuntimeException e) {
                    Log.w("Equalizer", "Sitzung " + id, e);
                    if (id == 0) fault = "Dein Handy lässt „Alle Apps“ nicht zu. Probiere „Erkannte Apps“.";
                    else if (id == own) fault = "Dein Handy bietet keinen Equalizer für Apps an.";
                    continue;
                }
            }
            fx.apply(g, pre, s.optDouble("bal", 0), auto, true);
        }
        effectError = fault;
        // Beim Ziehen eines Reglers kommt das viele Male pro Sekunde: nach aussen nur melden, was sich sichtbar aendert.
        boolean need = needed();
        String now = Store.name(this) + "|" + on + "|" + need + "|" + song;
        if (!now.equals(shown)) {
            shown = now;
            if (need) foreground(); else if (front) { stopForeground(STOP_FOREGROUND_REMOVE); front = false; }
            EqWidget.update(this);
        }
        report();
    }
    private String effectError = "", shown = "", described = "";

    /* Player */
    private boolean playing() { try { return mp != null && ready && mp.isPlaying(); } catch (IllegalStateException e) { return false; } }

    private JSONObject entry(String uri) {
        JSONArray a = Store.songs(this);
        for (int i = 0; i < a.length(); i++) { JSONObject o = a.optJSONObject(i); if (o != null && uri.equals(o.optString("u"))) return o; }
        return null;
    }

    private void load(String uri) {
        JSONObject o = entry(uri);
        if (o == null) return;
        free();
        song = uri; title = o.optString("n"); error = "";
        refresh();
        MediaPlayer p = new MediaPlayer();
        mp = p;
        try {
            p.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build());
            p.setAudioSessionId(own);
            p.setWakeMode(this, PowerManager.PARTIAL_WAKE_LOCK);
            p.setOnPreparedListener(x -> { if (x == mp) { ready = true; play(); } });
            p.setOnCompletionListener(x -> { if (x == mp && ready) { if (Store.read(this).optBoolean("rep")) { seek(0); play(); } else step(1); } });
            p.setOnErrorListener((x, w, e) -> { if (x == mp) fail(); return true; });
            p.setDataSource(this, Uri.parse(uri));
            p.prepareAsync();
        } catch (Exception e) { Log.w("Equalizer", e); fail(); }
    }

    private void fail() {
        error = "„" + title + "“ lässt sich nicht abspielen. Vielleicht wurde die Datei verschoben oder gelöscht.";
        free();
        refresh();
    }

    private void free() { ready = false; if (mp != null) { mp.release(); mp = null; } }

    private void drop() {
        free(); song = ""; title = "";
        if (focus != null) audio.abandonAudioFocusRequest(focus);
        session.setActive(false);
    }

    private void play() {
        if (mp == null || !ready) {
            if (mp != null) return;   // wird gerade geladen
            JSONArray a = Store.songs(this);
            String uri = entry(song) != null ? song : a.length() > 0 ? a.optJSONObject(0).optString("u") : "";
            if (!uri.isEmpty()) load(uri);
            return;
        }
        if (focus == null) focus = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
            .setOnAudioFocusChangeListener(this::focusChanged, main).build();
        foreground();
        if (audio.requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) return;
        resume = false;
        mp.start();
        session.setActive(true);
        foreground();
        main.removeCallbacks(tick);
        main.post(tick);
    }

    private void pause(boolean again) {
        resume = again && playing();
        if (playing()) mp.pause();
        if (front) foreground();
        report();
    }

    private void focusChanged(int change) {
        if (change == AudioManager.AUDIOFOCUS_GAIN) { if (resume) play(); }
        else if (change == AudioManager.AUDIOFOCUS_LOSS) pause(false);
        else if (change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) pause(true);
    }

    private void seek(long ms) { if (mp != null && ready) { mp.seekTo(ms, MediaPlayer.SEEK_CLOSEST); report(); } }

    private void step(int d) {
        JSONArray a = Store.songs(this);
        int n = a.length();
        if (n == 0) return;
        if (d < 0 && ready && mp != null && mp.getCurrentPosition() > 3000) { seek(0); return; }
        int at = -1;
        for (int i = 0; i < n; i++) if (song.equals(a.optJSONObject(i).optString("u"))) at = i;
        int to = (Math.max(at, 0) + d + n) % n;
        if (n > 1 && Store.read(this).optBoolean("shuf")) do to = (int) (Math.random() * n); while (to == at);
        load(a.optJSONObject(to).optString("u"));
    }

    private void quit() {
        drop();
        if (needed()) Store.setOn(this, false);
        refresh();
        stopSelf();
    }

    /* Meldungen nach aussen */
    private void report() {
        boolean run = playing();
        int pos = 0, dur = 0;
        if (ready && mp != null) { pos = mp.getCurrentPosition(); dur = Math.max(0, mp.getDuration()); }
        try {
            JSONArray apps = new JSONArray();
            for (String p : new LinkedHashSet<>(others.values())) apps.put(label(p));
            status = new JSONObject().put("playing", run).put("pos", pos).put("dur", dur).put("song", song).put("title", title)
                .put("apps", apps).put("err", error.isEmpty() ? effectError : error).toString();
        } catch (JSONException e) { Log.w("Equalizer", e); }
        session.setPlaybackState(new PlaybackState.Builder()
            .setActions(PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE | PlaybackState.ACTION_PLAY_PAUSE | PlaybackState.ACTION_SKIP_TO_NEXT | PlaybackState.ACTION_SKIP_TO_PREVIOUS | PlaybackState.ACTION_SEEK_TO | PlaybackState.ACTION_STOP)
            .setState(run ? PlaybackState.STATE_PLAYING : PlaybackState.STATE_PAUSED, pos, 1f).build());
        if (described.equals(title + dur)) return;
        described = title + dur;
        session.setMetadata(new MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE, title).putLong(MediaMetadata.METADATA_KEY_DURATION, dur).build());
    }

    private String label(String pkg) {
        try { return getPackageManager().getApplicationLabel(getPackageManager().getApplicationInfo(pkg, 0)).toString(); }
        catch (PackageManager.NameNotFoundException e) { return pkg; }
    }

    private Notification.Action act(int icon, String text, String action, int code) {
        PendingIntent p = PendingIntent.getService(this, code, new Intent(this, EqService.class).setAction(action), PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Action.Builder(android.graphics.drawable.Icon.createWithResource(this, icon), text, p).build();
    }

    private void foreground() {
        boolean run = playing(), music = !song.isEmpty();
        Notification.Builder b = new Notification.Builder(this, "eq").setSmallIcon(R.drawable.ic_eq).setColor(0xFFD9B45B).setOngoing(true).setShowWhen(false)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setContentTitle(music ? title : "Equalizer an").setContentText(Store.name(this))
            .setContentIntent(PendingIntent.getActivity(this, 1, new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE));
        if (music) {
            b.addAction(act(R.drawable.ic_prev, "Zurück", PREV, 2)).addAction(act(run ? R.drawable.ic_pause : R.drawable.ic_play, run ? "Pause" : "Abspielen", TOGGLE, 3)).addAction(act(R.drawable.ic_next, "Weiter", NEXT, 4));
            b.setStyle(new Notification.MediaStyle().setMediaSession(session.getSessionToken()).setShowActionsInCompactView(0, 1, 2));
        }
        b.addAction(act(R.drawable.ic_stop, "Beenden", QUIT, 5));
        try {
            if (Build.VERSION.SDK_INT >= 34) startForeground(1, b.build(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK | ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
            else if (Build.VERSION.SDK_INT >= 29) startForeground(1, b.build(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
            else startForeground(1, b.build());
            front = true;
        } catch (RuntimeException e) { Log.w("Equalizer", "Vordergrund nicht erlaubt", e); }
    }

    @Override public void onDestroy() {
        self = null;
        main.removeCallbacksAndMessages(null);
        free();
        if (focus != null) audio.abandonAudioFocusRequest(focus);
        for (Fx f : effects.values()) f.release();
        effects.clear();
        unregisterReceiver(sessions);
        unregisterReceiver(unplugged);
        session.release();
        status = "{}";
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent i) { return null; }
}

package de.mein.equalizer;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.widget.RemoteViews;

/** Widget fuer den Startbildschirm: Preset wechseln, Equalizer an und aus. */
public class EqWidget extends AppWidgetProvider {
    @Override public void onUpdate(Context c, AppWidgetManager m, int[] ids) { update(c); }

    static void update(Context c) {
        AppWidgetManager.getInstance(c).updateAppWidget(new ComponentName(c, EqWidget.class), view(c));
    }

    static RemoteViews view(Context c) {
        boolean on = Store.read(c).optBoolean("on", true);
        RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.widget);
        v.setTextViewText(R.id.name, Store.name(c));
        v.setTextViewText(R.id.power, on ? "An" : "Aus");
        v.setOnClickPendingIntent(R.id.prev, tap(c, EqService.PRESET_BACK, 11));
        v.setOnClickPendingIntent(R.id.next, tap(c, EqService.PRESET_NEXT, 12));
        v.setOnClickPendingIntent(R.id.power, tap(c, EqService.POWER, 13));
        v.setOnClickPendingIntent(R.id.name, PendingIntent.getActivity(c, 14, new Intent(c, MainActivity.class), PendingIntent.FLAG_IMMUTABLE));
        return v;
    }

    private static PendingIntent tap(Context c, String action, int code) {
        Intent i = new Intent(c, EqService.class).setAction(action).putExtra("fg", true);
        return PendingIntent.getForegroundService(c, code, i, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }
}

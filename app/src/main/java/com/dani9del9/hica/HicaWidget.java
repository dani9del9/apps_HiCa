package com.dani9del9.hica;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.widget.RemoteViews;

/** Widget de 1 toque en la pantalla de inicio: inicia o detiene la grabación. */
public class HicaWidget extends AppWidgetProvider {

    @Override
    public void onUpdate(Context c, AppWidgetManager mgr, int[] ids) {
        boolean busy = RecorderService.busy;
        for (int id : ids) {
            RemoteViews rv = new RemoteViews(c.getPackageName(), R.layout.widget);
            rv.setTextViewText(R.id.widgetLabel, busy ? "Parar" : "HiCa");
            Intent i = new Intent(c, StartActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            PendingIntent pi = PendingIntent.getActivity(c, 0, i,
                    PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
            rv.setOnClickPendingIntent(R.id.widgetRoot, pi);
            mgr.updateAppWidget(id, rv);
        }
    }

    /** Lo llama el servicio al cambiar de estado para refrescar la etiqueta. */
    public static void refresh(Context c) {
        AppWidgetManager mgr = AppWidgetManager.getInstance(c);
        ComponentName cn = new ComponentName(c, HicaWidget.class);
        int[] ids = mgr.getAppWidgetIds(cn);
        if (ids != null && ids.length > 0) {
            new HicaWidget().onUpdate(c, mgr, ids);
        }
    }
}

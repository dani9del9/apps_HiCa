package com.dani9del9.hica;

import android.app.PendingIntent;
import android.content.Intent;
import android.os.Build;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

/** Mosaico de ajustes rápidos: Grabar / Detener. */
public class RecordTileService extends TileService {

    @Override
    public void onStartListening() {
        update();
    }

    @Override
    public void onClick() {
        if (RecorderService.busy) {
            try {
                startService(new Intent(this, RecorderService.class).setAction(RecorderService.ACTION_STOP));
                return;
            } catch (Exception ignored) {
                // si no se deja, lo hacemos a través de la actividad
            }
        }
        launch();
    }

    @SuppressWarnings("deprecation")
    private void launch() {
        Intent i = new Intent(this, StartActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        if (Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(PendingIntent.getActivity(this, 0, i,
                    PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));
        } else {
            startActivityAndCollapse(i);
        }
    }

    private void update() {
        Tile t = getQsTile();
        if (t == null) return;
        boolean busy = RecorderService.busy;
        t.setState(busy ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE);
        t.setLabel(busy ? "Detener grabación" : "HiCa");
        t.updateTile();
    }
}

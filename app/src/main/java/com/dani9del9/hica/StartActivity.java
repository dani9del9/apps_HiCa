package com.dani9del9.hica;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Bundle;

/**
 * Actividad invisible para empezar/detener la grabación desde el acceso directo del icono
 * o el mosaico de ajustes rápidos (Android 14 exige que la app esté visible para usar la cámara).
 */
public class StartActivity extends Activity {
    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (RecorderService.busy) {
            startService(new Intent(this, RecorderService.class).setAction(RecorderService.ACTION_STOP));
        } else if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            startForegroundService(new Intent(this, RecorderService.class).setAction(RecorderService.ACTION_START));
        } else {
            startActivity(new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        }
        finish();
    }
}

package com.dani9del9.hica;

import android.Manifest;
import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class MainActivity extends Activity {

    private TextView status;
    private Button btnRec, btnBattery;
    private RadioGroup rgCam, rgQuality, rgOrient, rgPresses;
    private CheckBox cbAudio, cbVibrate, cbVolume;
    private final Handler ui = new Handler(Looper.getMainLooper());

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            refresh();
            ui.postDelayed(this, 1000);
        }
    };

    private final BroadcastReceiver stateReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent i) { refresh(); }
    };

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        setContentView(R.layout.activity_main);

        status = findViewById(R.id.status);
        btnRec = findViewById(R.id.btnRec);
        btnBattery = findViewById(R.id.btnBattery);
        rgCam = findViewById(R.id.rgCam);
        rgQuality = findViewById(R.id.rgQuality);
        rgOrient = findViewById(R.id.rgOrient);
        rgPresses = findViewById(R.id.rgPresses);
        cbAudio = findViewById(R.id.cbAudio);
        cbVibrate = findViewById(R.id.cbVibrate);
        cbVolume = findViewById(R.id.cbVolume);

        loadSettings();

        rgCam.setOnCheckedChangeListener((g, id) -> Prefs.put(this, "front", id == R.id.rbFront));
        rgQuality.setOnCheckedChangeListener((g, id) -> Prefs.put(this, "quality",
                id == R.id.rb2160 ? 2160 : id == R.id.rb720 ? 720 : id == R.id.rb480 ? 480 : 1080));
        rgOrient.setOnCheckedChangeListener((g, id) -> Prefs.put(this, "landscape", id == R.id.rbLand));
        rgPresses.setOnCheckedChangeListener((g, id) -> Prefs.put(this, "presses",
                id == R.id.rbP3 ? 3 : id == R.id.rbP2 ? 2 : 1));
        cbAudio.setOnCheckedChangeListener((v, on) -> Prefs.put(this, "audio", on));
        cbVibrate.setOnCheckedChangeListener((v, on) -> Prefs.put(this, "vibrate", on));
        cbVolume.setOnCheckedChangeListener((v, on) -> {
            Prefs.put(this, "volumeStop", on);
            setGroupEnabled(rgPresses, on && !RecorderService.busy);
        });

        btnRec.setOnClickListener(v -> toggle());
        btnBattery.setOnClickListener(v -> askBattery());
    }

    private void loadSettings() {
        ((RadioButton) findViewById(Prefs.front(this) ? R.id.rbFront : R.id.rbBack)).setChecked(true);
        int q = Prefs.quality(this);
        ((RadioButton) findViewById(q == 2160 ? R.id.rb2160 : q == 720 ? R.id.rb720 : q == 480 ? R.id.rb480 : R.id.rb1080)).setChecked(true);
        ((RadioButton) findViewById(Prefs.landscape(this) ? R.id.rbLand : R.id.rbPort)).setChecked(true);
        int p = Prefs.presses(this);
        ((RadioButton) findViewById(p == 3 ? R.id.rbP3 : p == 2 ? R.id.rbP2 : R.id.rbP1)).setChecked(true);
        cbAudio.setChecked(Prefs.audio(this));
        cbVibrate.setChecked(Prefs.vibrate(this));
        cbVolume.setChecked(Prefs.volumeStop(this));
    }

    @Override
    protected void onResume() {
        super.onResume();
        IntentFilter f = new IntentFilter(RecorderService.ACTION_STATE);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(stateReceiver, f, Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(stateReceiver, f);
        ui.post(tick);
    }

    @Override
    protected void onPause() {
        super.onPause();
        try { unregisterReceiver(stateReceiver); } catch (Exception ignored) {}
        ui.removeCallbacks(tick);
    }

    private void toggle() {
        if (RecorderService.busy) {
            startService(new Intent(this, RecorderService.class).setAction(RecorderService.ACTION_STOP));
        } else if (ensurePermissions()) {
            startRec();
        }
    }

    private void startRec() {
        startForegroundService(new Intent(this, RecorderService.class).setAction(RecorderService.ACTION_START));
        status.setText("Preparando cámara…");
    }

    private boolean ensurePermissions() {
        List<String> need = new ArrayList<>();
        need.add(Manifest.permission.CAMERA);
        if (Prefs.audio(this)) need.add(Manifest.permission.RECORD_AUDIO);
        if (Build.VERSION.SDK_INT >= 33) need.add(Manifest.permission.POST_NOTIFICATIONS);
        if (Build.VERSION.SDK_INT < 29) need.add(Manifest.permission.WRITE_EXTERNAL_STORAGE);
        List<String> missing = new ArrayList<>();
        for (String p : need) {
            if (checkSelfPermission(p) != PackageManager.PERMISSION_GRANTED) missing.add(p);
        }
        if (missing.isEmpty()) return true;
        requestPermissions(missing.toArray(new String[0]), 1);
        return false;
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] results) {
        super.onRequestPermissionsResult(code, perms, results);
        if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            startRec();
        } else {
            Toast.makeText(this, "Sin permiso de cámara no se puede grabar", Toast.LENGTH_LONG).show();
        }
    }

    private void askBattery() {
        PowerManager pm = getSystemService(PowerManager.class);
        if (pm.isIgnoringBatteryOptimizations(getPackageName())) {
            Toast.makeText(this, "La optimización de batería ya está desactivada", Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            startActivity(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    Uri.parse("package:" + getPackageName())));
        } catch (Exception e) {
            startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
        }
    }

    private void refresh() {
        boolean busy = RecorderService.busy;
        boolean rec = RecorderService.recording;
        if (rec) {
            long s = (System.currentTimeMillis() - RecorderService.startedAt) / 1000;
            status.setText(String.format(Locale.US, "● GRABANDO  %02d:%02d:%02d", s / 3600, (s / 60) % 60, s % 60));
            status.setTextColor(0xFFFF5252);
        } else if (busy) {
            status.setText("Preparando cámara…");
            status.setTextColor(0xFFFFFFFF);
        } else {
            status.setText("Listo para grabar");
            status.setTextColor(0xFFB0B0B0);
        }
        btnRec.setText(busy ? "DETENER" : "GRABAR");
        btnRec.setBackgroundResource(busy ? R.drawable.btn_stop : R.drawable.btn_rec);

        setGroupEnabled(rgCam, !busy);
        setGroupEnabled(rgQuality, !busy);
        setGroupEnabled(rgOrient, !busy);
        setGroupEnabled(rgPresses, !busy && cbVolume.isChecked());
        cbAudio.setEnabled(!busy);
        cbVolume.setEnabled(!busy);

        PowerManager pm = getSystemService(PowerManager.class);
        btnBattery.setVisibility(pm.isIgnoringBatteryOptimizations(getPackageName()) ? View.GONE : View.VISIBLE);
    }

    private static void setGroupEnabled(RadioGroup g, boolean on) {
        for (int i = 0; i < g.getChildCount(); i++) g.getChildAt(i).setEnabled(on);
    }
}

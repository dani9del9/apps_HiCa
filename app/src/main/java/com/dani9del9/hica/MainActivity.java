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
import android.view.ViewGroup;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class MainActivity extends Activity {

    private TextView timer, chip, hint, btnBattery, lblPresses;
    private View btnRec;
    private RadioGroup rgCam, rgQuality, rgOrient, rgPresses;
    private Switch swAudio, swVibrate, swVolume;
    private final Handler ui = new Handler(Looper.getMainLooper());

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            refresh();
            ui.postDelayed(this, 500);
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

        timer = findViewById(R.id.timer);
        chip = findViewById(R.id.chip);
        hint = findViewById(R.id.hint);
        btnRec = findViewById(R.id.btnRec);
        btnBattery = findViewById(R.id.btnBattery);
        lblPresses = findViewById(R.id.lblPresses);
        rgCam = findViewById(R.id.rgCam);
        rgQuality = findViewById(R.id.rgQuality);
        rgOrient = findViewById(R.id.rgOrient);
        rgPresses = findViewById(R.id.rgPresses);
        swAudio = findViewById(R.id.swAudio);
        swVibrate = findViewById(R.id.swVibrate);
        swVolume = findViewById(R.id.swVolume);

        loadSettings();

        rgCam.setOnCheckedChangeListener((g, id) -> Prefs.put(this, "front", id == R.id.rbFront));
        rgQuality.setOnCheckedChangeListener((g, id) -> Prefs.put(this, "quality",
                id == R.id.rb2160 ? 2160 : id == R.id.rb1080 ? 1080 : id == R.id.rb720 ? 720
                        : id == R.id.rb480 ? 480 : Prefs.AUTO));
        rgOrient.setOnCheckedChangeListener((g, id) -> Prefs.put(this, "orient",
                id == R.id.rbPort ? Prefs.ORIENT_PORTRAIT : id == R.id.rbLand ? Prefs.ORIENT_LANDSCAPE : Prefs.AUTO));
        rgPresses.setOnCheckedChangeListener((g, id) -> Prefs.put(this, "presses",
                id == R.id.rbP3 ? 3 : id == R.id.rbP2 ? 2 : 1));
        swAudio.setOnCheckedChangeListener((v, on) -> Prefs.put(this, "audio", on));
        swVibrate.setOnCheckedChangeListener((v, on) -> Prefs.put(this, "vibrate", on));
        swVolume.setOnCheckedChangeListener((v, on) -> {
            Prefs.put(this, "volumeStop", on);
            refresh();
        });

        btnRec.setOnClickListener(v -> toggle());
        btnBattery.setOnClickListener(v -> askBattery());
    }

    private void loadSettings() {
        check(Prefs.front(this) ? R.id.rbFront : R.id.rbBack);
        int q = Prefs.quality(this);
        check(q == 2160 ? R.id.rb2160 : q == 1080 ? R.id.rb1080 : q == 720 ? R.id.rb720
                : q == 480 ? R.id.rb480 : R.id.rbQAuto);
        int o = Prefs.orient(this);
        check(o == Prefs.ORIENT_PORTRAIT ? R.id.rbPort : o == Prefs.ORIENT_LANDSCAPE ? R.id.rbLand : R.id.rbOAuto);
        int p = Prefs.presses(this);
        check(p == 3 ? R.id.rbP3 : p == 2 ? R.id.rbP2 : R.id.rbP1);
        swAudio.setChecked(Prefs.audio(this));
        swVibrate.setChecked(Prefs.vibrate(this));
        swVolume.setChecked(Prefs.volumeStop(this));
    }

    private void check(int id) {
        ((RadioButton) findViewById(id)).setChecked(true);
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
        chip.setText("Preparando…");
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
            long s = Math.max(0, (System.currentTimeMillis() - RecorderService.startedAt) / 1000);
            timer.setText(String.format(Locale.US, "%02d:%02d:%02d", s / 3600, (s / 60) % 60, s % 60));
            chip.setText("●  Grabando");
            chip.setTextColor(0xFFFF6B6B);
            chip.setBackgroundResource(R.drawable.chip_rec);
        } else {
            timer.setText("00:00:00");
            chip.setText(busy ? "Preparando…" : "Listo");
            chip.setTextColor(0xFF9FA6D9);
            chip.setBackgroundResource(R.drawable.chip_idle);
        }
        btnRec.setBackgroundResource(busy ? R.drawable.rec_active : R.drawable.rec_idle);
        btnRec.setContentDescription(busy ? "Detener" : "Grabar");

        if (busy && Prefs.volumeStop(this)) {
            int p = Prefs.presses(this);
            hint.setText(p == 1 ? "Pulsa un botón de volumen para parar"
                    : "Pulsa " + p + " veces un botón de volumen para parar");
        } else if (busy) {
            hint.setText("Toca el botón para parar");
        } else {
            hint.setText("Pulsa para grabar y apaga la pantalla");
        }

        setEnabled(rgCam, !busy);
        setEnabled(rgQuality, !busy);
        setEnabled(rgOrient, !busy);
        boolean presses = !busy && swVolume.isChecked();
        setEnabled(rgPresses, presses);
        lblPresses.setAlpha(swVolume.isChecked() ? 1f : 0.4f);
        swAudio.setEnabled(!busy);
        swVolume.setEnabled(!busy);
        swAudio.setAlpha(busy ? 0.45f : 1f);
        swVolume.setAlpha(busy ? 0.45f : 1f);

        PowerManager pm = getSystemService(PowerManager.class);
        btnBattery.setVisibility(pm.isIgnoringBatteryOptimizations(getPackageName()) ? View.GONE : View.VISIBLE);
    }

    private static void setEnabled(ViewGroup g, boolean on) {
        g.setAlpha(on ? 1f : 0.4f);
        for (int i = 0; i < g.getChildCount(); i++) g.getChildAt(i).setEnabled(on);
    }
}

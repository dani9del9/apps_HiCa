package com.dani9del9.hica;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.admin.DevicePolicyManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings;
import android.text.format.Formatter;
import android.util.Size;
import android.util.TypedValue;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {

    /** Temas de la pantalla de grabar: {fondo, tarjeta, acento, texto, apagado}. */
    private static final int[][] THEMES = {
            // Clásico (azul noche del icono)
            {0xFF0B1033, 0xFF151B4D, 0xFFE53935, 0xFFFFF8E1, 0xFF9FA6D9},
            // Neón
            {0xFF05060A, 0xFF0E1117, 0xFF00E5C0, 0xFFE6FFFA, 0xFF4DD0B5},
            // Aurora
            {0xFF1A0B3D, 0xFF2A1458, 0xFFFF4D9D, 0xFFFFE9F3, 0xFFC79BE0},
            // Retro
            {0xFF1C1408, 0xFF2E2212, 0xFFE8A33D, 0xFFFFF3D6, 0xFFC9A86B},
    };

    private View pageRec, pageVid, pageCfg, recRoot;
    private TextView tabRec, tabVid, tabCfg, chip, hint, recTitle, btnBattery, lblPresses, btnRec;
    private int currentPage = 0;
    private TextView vidEmpty, btnRefresh;
    private LinearLayout vidList;
    private RadioGroup rgCam, rgQuality, rgOrient, rgPresses, rgTheme;
    private Switch swAudio, swVibrate, swVolume, swScreenOff;
    private static final int REQ_ADMIN = 9;
    private final ExecutorService io = Executors.newFixedThreadPool(2);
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

        pageRec = findViewById(R.id.pageRec);
        pageVid = findViewById(R.id.pageVid);
        pageCfg = findViewById(R.id.pageCfg);
        recRoot = findViewById(R.id.recRoot);
        tabRec = findViewById(R.id.tabRec);
        tabVid = findViewById(R.id.tabVid);
        tabCfg = findViewById(R.id.tabCfg);
        vidList = findViewById(R.id.vidList);
        vidEmpty = findViewById(R.id.vidEmpty);
        btnRefresh = findViewById(R.id.btnRefresh);
        recTitle = findViewById(R.id.recTitle);
        chip = findViewById(R.id.chip);
        hint = findViewById(R.id.hint);
        btnRec = findViewById(R.id.btnRec);
        btnBattery = findViewById(R.id.btnBattery);
        lblPresses = findViewById(R.id.lblPresses);
        rgCam = findViewById(R.id.rgCam);
        rgQuality = findViewById(R.id.rgQuality);
        rgOrient = findViewById(R.id.rgOrient);
        rgPresses = findViewById(R.id.rgPresses);
        rgTheme = findViewById(R.id.rgTheme);
        swAudio = findViewById(R.id.swAudio);
        swVibrate = findViewById(R.id.swVibrate);
        swVolume = findViewById(R.id.swVolume);
        swScreenOff = findViewById(R.id.swScreenOff);

        loadSettings();

        tabRec.setOnClickListener(v -> showPage(0));
        tabVid.setOnClickListener(v -> showPage(1));
        tabCfg.setOnClickListener(v -> showPage(2));
        btnRefresh.setOnClickListener(v -> loadVideos());

        rgCam.setOnCheckedChangeListener((g, id) -> Prefs.put(this, "front", id == R.id.rbFront));
        rgQuality.setOnCheckedChangeListener((g, id) -> Prefs.put(this, "quality",
                id == R.id.rb2160 ? 2160 : id == R.id.rb1080 ? 1080 : id == R.id.rb720 ? 720
                        : id == R.id.rb480 ? 480 : Prefs.AUTO));
        rgOrient.setOnCheckedChangeListener((g, id) -> Prefs.put(this, "orient",
                id == R.id.rbPort ? Prefs.ORIENT_PORTRAIT : id == R.id.rbLand ? Prefs.ORIENT_LANDSCAPE : Prefs.AUTO));
        rgPresses.setOnCheckedChangeListener((g, id) -> Prefs.put(this, "presses",
                id == R.id.rbP3 ? 3 : id == R.id.rbP2 ? 2 : 1));
        rgTheme.setOnCheckedChangeListener((g, id) -> {
            Prefs.put(this, "theme", id == R.id.thNeon ? 1 : id == R.id.thAurora ? 2 : id == R.id.thRetro ? 3 : 0);
            applyTheme();
        });
        swAudio.setOnCheckedChangeListener((v, on) -> Prefs.put(this, "audio", on));
        swVibrate.setOnCheckedChangeListener((v, on) -> Prefs.put(this, "vibrate", on));
        swScreenOff.setOnCheckedChangeListener((v, on) -> {
            if (on && !adminActive()) {
                requestAdmin();
            } else {
                Prefs.put(this, "screenOff", on);
            }
        });
        swVolume.setOnCheckedChangeListener((v, on) -> {
            Prefs.put(this, "volumeStop", on);
            refresh();
        });

        btnRec.setOnClickListener(v -> toggle());
        btnBattery.setOnClickListener(v -> askBattery());

        setupSwipe();
        showPage(0);
        applyTheme();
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
        int t = Prefs.theme(this);
        check(t == 1 ? R.id.thNeon : t == 2 ? R.id.thAurora : t == 3 ? R.id.thRetro : R.id.thClasico);
        swAudio.setChecked(Prefs.audio(this));
        swVibrate.setChecked(Prefs.vibrate(this));
        swVolume.setChecked(Prefs.volumeStop(this));
        swScreenOff.setChecked(Prefs.screenOff(this) && adminActive());
    }

    private boolean adminActive() {
        DevicePolicyManager dpm = getSystemService(DevicePolicyManager.class);
        return dpm != null && dpm.isAdminActive(AdminReceiver.component(this));
    }

    private void requestAdmin() {
        try {
            Intent i = new Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN)
                    .putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, AdminReceiver.component(this))
                    .putExtra(DevicePolicyManager.EXTRA_ADD_EXPLANATION, getString(R.string.admin_desc));
            startActivityForResult(i, REQ_ADMIN);
        } catch (Exception e) {
            swScreenOff.setChecked(false);
            Toast.makeText(this, "No se pudo abrir el permiso de administrador", Toast.LENGTH_LONG).show();
        }
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == REQ_ADMIN) {
            boolean ok = adminActive();
            Prefs.put(this, "screenOff", ok);
            swScreenOff.setChecked(ok);
            if (!ok) Toast.makeText(this, "Sin el permiso, la pantalla no se apaga sola", Toast.LENGTH_LONG).show();
        }
    }

    private void check(int id) {
        ((RadioButton) findViewById(id)).setChecked(true);
    }

    /** Deslizar el dedo en horizontal cambia a la pestaña anterior o siguiente. */
    private void setupSwipe() {
        android.view.GestureDetector gd = new android.view.GestureDetector(this,
                new android.view.GestureDetector.SimpleOnGestureListener() {
                    @Override
                    public boolean onFling(android.view.MotionEvent e1, android.view.MotionEvent e2,
                                           float vx, float vy) {
                        if (e1 == null || e2 == null) return false;
                        float dx = e2.getX() - e1.getX(), dy = e2.getY() - e1.getY();
                        if (Math.abs(dx) > Math.abs(dy) * 1.5f && Math.abs(dx) > dp(70) && Math.abs(vx) > 200) {
                            if (dx < 0) showPage(Math.min(currentPage + 1, 2));
                            else showPage(Math.max(currentPage - 1, 0));
                            return true;
                        }
                        return false;
                    }
                });
        View.OnTouchListener tl = (v, e) -> {
            gd.onTouchEvent(e);
            return false; // no consumimos: el scroll vertical sigue funcionando
        };
        pageRec.setOnTouchListener(tl);
        pageVid.setOnTouchListener(tl);
        pageCfg.setOnTouchListener(tl);
    }

    /** 0 = HiCa (grabar), 1 = Vídeos, 2 = Ajustes */
    private void showPage(int page) {
        currentPage = page;
        pageRec.setVisibility(page == 0 ? View.VISIBLE : View.GONE);
        pageVid.setVisibility(page == 1 ? View.VISIBLE : View.GONE);
        pageCfg.setVisibility(page == 2 ? View.VISIBLE : View.GONE);
        int on = THEMES[themeIndex()][3], off = 0xFF9FA6D9;
        tabRec.setTextColor(page == 0 ? on : off);
        tabVid.setTextColor(page == 1 ? 0xFFFFF8E1 : off);
        tabCfg.setTextColor(page == 2 ? 0xFFFFF8E1 : off);
        if (page == 1) loadVideos();
    }

    // ---------------------------------------------------------------- vídeos

    private void loadVideos() {
        List<VideoStore.Item> items = VideoStore.list(this);
        vidList.removeAllViews();
        vidEmpty.setVisibility(items.isEmpty() ? View.VISIBLE : View.GONE);
        LayoutInflater inf = LayoutInflater.from(this);
        SimpleDateFormat fmt = new SimpleDateFormat("d MMM yyyy, HH:mm", new Locale("es", "ES"));
        for (VideoStore.Item it : items) {
            View row = inf.inflate(R.layout.item_video, vidList, false);
            ((TextView) row.findViewById(R.id.vName)).setText(it.name);
            String meta = fmt.format(new Date(it.dateMs)) + "  ·  " + Formatter.formatShortFileSize(this, it.size);
            ((TextView) row.findViewById(R.id.vMeta)).setText(meta);
            ImageView thumb = row.findViewById(R.id.thumb);
            loadThumb(it, thumb);
            row.findViewById(R.id.vPlay).setOnClickListener(v -> playVideo(it));
            row.setOnClickListener(v -> playVideo(it));
            row.findViewById(R.id.vDelete).setOnClickListener(v -> confirmDelete(it));
            vidList.addView(row);
        }
    }

    private void loadThumb(VideoStore.Item it, ImageView target) {
        io.execute(() -> {
            android.graphics.Bitmap bmp = null;
            try {
                if (Build.VERSION.SDK_INT >= 29) {
                    bmp = getContentResolver().loadThumbnail(it.uri, new Size(240, 180), null);
                } else if (it.data != null) {
                    bmp = android.media.ThumbnailUtils.createVideoThumbnail(
                            it.data, android.provider.MediaStore.Images.Thumbnails.MINI_KIND);
                }
            } catch (Exception ignored) {
            }
            final android.graphics.Bitmap b = bmp;
            if (b != null) target.post(() -> target.setImageBitmap(b));
        });
    }

    private void playVideo(VideoStore.Item it) {
        try {
            Intent i = new Intent(Intent.ACTION_VIEW)
                    .setDataAndType(it.uri, "video/mp4")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(i);
        } catch (Exception e) {
            Toast.makeText(this, "No hay ninguna app para reproducir el vídeo", Toast.LENGTH_LONG).show();
        }
    }

    private void confirmDelete(VideoStore.Item it) {
        new AlertDialog.Builder(this)
                .setTitle("Borrar vídeo")
                .setMessage("¿Borrar «" + it.name + "»? No se puede deshacer.")
                .setNegativeButton("Cancelar", null)
                .setPositiveButton("Borrar", (d, w) -> {
                    boolean ok = VideoStore.delete(this, it);
                    Toast.makeText(this, ok ? "Vídeo borrado" : "No se pudo borrar", Toast.LENGTH_SHORT).show();
                    loadVideos();
                })
                .show();
    }

    private int themeIndex() {
        int t = Prefs.theme(this);
        return t >= 0 && t < THEMES.length ? t : 0;
    }

    private void applyTheme() {
        int[] th = THEMES[themeIndex()];
        int bg = th[0], card = th[1], accent = th[2], text = th[3], muted = th[4];

        recRoot.setBackgroundColor(bg);
        recTitle.setTextColor(text);
        hint.setTextColor(muted);
        if (pageRec.getVisibility() == View.VISIBLE) tabRec.setTextColor(text);

        refresh();
        ((View) recRoot.getParent()).invalidate();

        // Fondo general de la ventana acorde al tema activo en la pestaña grabar
    }

    private GradientDrawable oval(int fill, int strokeColor, int strokePx) {
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(fill);
        if (strokePx > 0) g.setStroke(strokePx, strokeColor);
        return g;
    }

    private GradientDrawable roundRect(int fill, int strokeColor, int strokePx, float radiusPx) {
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.RECTANGLE);
        g.setColor(fill);
        g.setCornerRadius(radiusPx);
        if (strokePx > 0) g.setStroke(strokePx, strokeColor);
        return g;
    }

    private int dp(float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()));
    }

    @Override
    protected void onResume() {
        super.onResume();
        IntentFilter f = new IntentFilter(RecorderService.ACTION_STATE);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(stateReceiver, f, Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(stateReceiver, f);
        ui.post(tick);
        if (pageVid.getVisibility() == View.VISIBLE) loadVideos();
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
        showPage(0);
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
        int[] th = THEMES[themeIndex()];
        int bg = th[0], accent = th[2], text = th[3], muted = th[4];

        boolean busy = RecorderService.busy;
        boolean rec = RecorderService.recording;

        if (rec) {
            chip.setText("●  Grabando");
            chip.setTextColor(accent);
            chip.setBackground(roundRect(withAlpha(accent, 0x22), accent, dp(1), dp(20)));
        } else {
            chip.setText(busy ? "Preparando…" : "Listo");
            chip.setTextColor(muted);
            chip.setBackground(roundRect(withAlpha(muted, 0x1A), 0, 0, dp(20)));
        }

        // Botón rectangular redondeado: "HiCa" en reposo; "Parar" mientras graba
        if (busy) {
            btnRec.setBackground(roundRect(bg, accent, dp(2), dp(18)));
            btnRec.setText("Parar");
            btnRec.setTextColor(accent);
        } else {
            btnRec.setBackground(roundRect(accent, 0, 0, dp(18)));
            btnRec.setText("HiCa");
            btnRec.setTextColor(0xFFFFFFFF);
        }

        if (busy && Prefs.volumeStop(this)) {
            int p = Prefs.presses(this);
            hint.setText(p == 1 ? "Pulsa un botón de volumen para parar"
                    : "Pulsa " + p + " veces un botón de volumen para parar");
        } else if (busy) {
            hint.setText("Toca el botón para parar");
        } else {
            hint.setText("Pulsa para grabar y apaga la pantalla");
        }
        hint.setTextColor(muted);

        setEnabled(rgCam, !busy);
        setEnabled(rgQuality, !busy);
        setEnabled(rgOrient, !busy);
        setEnabled(rgTheme, !busy);
        boolean presses = !busy && swVolume.isChecked();
        setEnabled(rgPresses, presses);
        lblPresses.setAlpha(swVolume.isChecked() ? 1f : 0.4f);
        swAudio.setEnabled(!busy);
        swVolume.setEnabled(!busy);
        swScreenOff.setEnabled(!busy);
        swAudio.setAlpha(busy ? 0.45f : 1f);
        swVolume.setAlpha(busy ? 0.45f : 1f);
        swScreenOff.setAlpha(busy ? 0.45f : 1f);

        PowerManager pm = getSystemService(PowerManager.class);
        btnBattery.setVisibility(pm.isIgnoringBatteryOptimizations(getPackageName()) ? View.GONE : View.VISIBLE);
    }

    private static int withAlpha(int color, int alpha) {
        return (alpha << 24) | (color & 0x00FFFFFF);
    }

    private static void setEnabled(ViewGroup g, boolean on) {
        g.setAlpha(on ? 1f : 0.4f);
        for (int i = 0; i < g.getChildCount(); i++) g.getChildAt(i).setEnabled(on);
    }
}

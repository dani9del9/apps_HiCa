package com.dani9del9.hica;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.app.admin.DevicePolicyManager;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.graphics.drawable.Icon;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CameraMetadata;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.media.CamcorderProfile;
import android.media.MediaRecorder;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.os.PowerManager;
import android.os.SystemClock;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.provider.MediaStore;
import android.service.quicksettings.TileService;
import android.util.Size;
import android.view.Surface;
import android.widget.Toast;

import java.io.File;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.Collections;
import java.util.Date;
import java.util.Locale;
import java.util.function.IntConsumer;

/**
 * Servicio en primer plano que graba vídeo con Camera2 + MediaRecorder sin vista previa,
 * así que sigue grabando con la pantalla apagada.
 *
 * Botones de volumen: mientras graba reproduce silencio en bucle (así Android aplica las
 * teclas de volumen al volumen multimedia también con la pantalla apagada), pone el volumen
 * multimedia en un valor intermedio y vigila si cambia. Cada cambio = una pulsación; el
 * volumen se devuelve a su sitio al momento y al terminar se restaura el original.
 */
public class RecorderService extends Service {

    public static final String ACTION_START = "com.dani9del9.hica.START";
    public static final String ACTION_STOP = "com.dani9del9.hica.STOP";
    public static final String ACTION_STATE = "com.dani9del9.hica.STATE";

    private static final String CHANNEL = "grabacion";
    private static final int NOTIF_ID = 7;
    private static final int VIB_START = 0, VIB_STOP = 1, VIB_TICK = 2, VIB_PAUSE = 3, VIB_PAUSE_TICK = 4;
    private static final long DOUBLE_WINDOW = 450; // ms para distinguir 1 de 2 pulsaciones
    public static final String FOLDER = "HiCa";

    /** Grabando de verdad (incluye en pausa) */
    public static volatile boolean recording = false;
    /** Grabación en pausa */
    public static volatile boolean paused = false;
    /** Preparando o grabando */
    public static volatile boolean busy = false;
    /** Inicio de la grabación (System.currentTimeMillis) */
    public static volatile long startedAt = 0;

    private final Handler main = new Handler(Looper.getMainLooper());
    private HandlerThread camThread;
    private Handler camHandler;
    private CameraDevice camera;
    private CameraCaptureSession session;
    private MediaRecorder recorder;
    private PowerManager.WakeLock wakeLock;
    private Uri outUri;
    private ParcelFileDescriptor outPfd;
    private File outFile;
    private boolean withAudio;
    private boolean stabilization;
    private boolean stopping = false;

    // Volumen
    private AudioManager audio;
    private AudioTrack silence;
    private boolean volWatching = false;
    private int volMid, volOriginal;
    private int pressCount = 0;
    private long lastPressAt = 0;
    private BroadcastReceiver volReceiver;
    private final Runnable singlePress = this::onSinglePress;
    private final Runnable pausePulse = new Runnable() {
        @Override
        public void run() {
            if (paused) {
                vibrate(VIB_PAUSE_TICK);
                main.postDelayed(this, 500);
            }
        }
    };
    private final Runnable volPoll = new Runnable() {
        @Override
        public void run() {
            if (!volWatching) return;
            checkVolume();
            main.postDelayed(this, 80);
        }
    };

    @Override
    public IBinder onBind(Intent intent) { return null; }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent != null ? intent.getAction() : null;

        if (ACTION_STOP.equals(action)) {
            if (busy) main.post(this::stopRecording);
            else stopSelf();
            return START_NOT_STICKY;
        }

        if (ACTION_START.equals(action)) {
            if (!busy) {
                busy = true;
                stopping = false;
                withAudio = Prefs.audio(this)
                        && checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
                if (!goForeground()) {
                    busy = false;
                    stopSelf();
                    return START_NOT_STICKY;
                }
                broadcastState();
                startRecording();
            }
        } else if (!busy) {
            stopSelf();
        }
        return START_NOT_STICKY;
    }

    @Override
    public void onDestroy() {
        if (busy) stopRecording();
        super.onDestroy();
    }

    // ---------------------------------------------------------------- notificación

    private boolean goForeground() {
        NotificationManager nm = getSystemService(NotificationManager.class);
        NotificationChannel ch = new NotificationChannel(CHANNEL, "Grabación", NotificationManager.IMPORTANCE_LOW);
        ch.setShowBadge(false);
        nm.createNotificationChannel(ch);

        Notification n = buildNotification(false);
        try {
            if (Build.VERSION.SDK_INT >= 30) {
                int type = ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA;
                if (withAudio) type |= ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE;
                startForeground(NOTIF_ID, n, type);
            } else {
                startForeground(NOTIF_ID, n);
            }
            return true;
        } catch (Exception e) {
            toast("No se pudo iniciar la grabación: " + e.getMessage());
            return false;
        }
    }

    private Notification buildNotification(boolean rec) {
        Intent stop = new Intent(this, RecorderService.class).setAction(ACTION_STOP);
        PendingIntent piStop = PendingIntent.getService(this, 1, stop,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        PendingIntent piOpen = PendingIntent.getActivity(this, 0,
                new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);

        String text;
        if (Prefs.volumeStop(this)) {
            text = "Volumen: 1 pulsación pausa · 2 terminan";
        } else {
            text = "Toca Detener para terminar";
        }

        String title = !rec ? "Preparando cámara…" : paused ? "Grabación en pausa" : "Grabando vídeo";

        Notification.Builder b = new Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_rec)
                .setContentTitle(title)
                .setContentText(text)
                .setOngoing(true)
                .setColor(0xFF1A237E)
                .setContentIntent(piOpen)
                .setCategory(Notification.CATEGORY_SERVICE)
                .addAction(new Notification.Action.Builder(
                        Icon.createWithResource(this, R.drawable.ic_stop), "Detener", piStop).build());
        if (rec && !paused) {
            b.setUsesChronometer(true).setShowWhen(true).setWhen(startedAt);
        }
        if (Build.VERSION.SDK_INT >= 31) {
            b.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE);
        }
        return b.build();
    }

    // ---------------------------------------------------------------- grabación

    private void startRecording() {
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            fail("Falta el permiso de cámara");
            return;
        }

        camThread = new HandlerThread("camara");
        camThread.start();
        camHandler = new Handler(camThread.getLooper());

        PowerManager pm = getSystemService(PowerManager.class);
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "HiCa:grabacion");
        wakeLock.acquire();

        int orient = Prefs.orient(this);
        if (orient == Prefs.ORIENT_PORTRAIT) beginCamera(0);
        else if (orient == Prefs.ORIENT_LANDSCAPE) beginCamera(270);
        else detectOrientation(this::beginCamera);
    }

    /** Orientación automática: lee el acelerómetro una vez (0, 90, 180 o 270). */
    private void detectOrientation(IntConsumer next) {
        SensorManager sm = getSystemService(SensorManager.class);
        Sensor acc = sm == null ? null : sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
        if (acc == null) {
            next.accept(0);
            return;
        }
        final boolean[] done = {false};
        final SensorEventListener l = new SensorEventListener() {
            @Override
            public void onSensorChanged(SensorEvent ev) {
                if (done[0]) return;
                done[0] = true;
                sm.unregisterListener(this);
                next.accept(orientationFrom(ev.values));
            }

            @Override
            public void onAccuracyChanged(Sensor s, int a) {}
        };
        sm.registerListener(l, acc, SensorManager.SENSOR_DELAY_UI, main);
        main.postDelayed(() -> {
            if (done[0]) return;
            done[0] = true;
            sm.unregisterListener(l);
            next.accept(0);
        }, 600);
    }

    private static int orientationFrom(float[] v) {
        float x = -v[0], y = -v[1], z = v[2];
        if ((x * x + y * y) * 4 < z * z) return 0; // tumbado boca arriba/abajo
        int o = 90 - Math.round((float) Math.toDegrees(Math.atan2(-y, x)));
        o = ((o % 360) + 360) % 360;
        return ((o + 45) / 90 * 90) % 360;
    }

    @SuppressLint("MissingPermission")
    private void beginCamera(int deviceDeg) {
        if (stopping) return;
        try {
            CameraManager cm = getSystemService(CameraManager.class);
            String camId = pickCamera(cm, Prefs.front(this));
            if (camId == null) {
                fail("No se encontró ninguna cámara");
                return;
            }
            CameraCharacteristics chars = cm.getCameraCharacteristics(camId);
            Integer so = chars.get(CameraCharacteristics.SENSOR_ORIENTATION);
            int sensor = so == null ? 90 : so;
            Integer facing = chars.get(CameraCharacteristics.LENS_FACING);
            boolean isFront = facing != null && facing == CameraCharacteristics.LENS_FACING_FRONT;
            StreamConfigurationMap map = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
            if (map == null) {
                fail("La cámara no permite grabar vídeo");
                return;
            }
            int[] stab = chars.get(CameraCharacteristics.CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES);
            stabilization = false;
            if (stab != null) {
                for (int m : stab) {
                    if (m == CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_ON) stabilization = true;
                }
            }

            Size[] sizes = map.getOutputSizes(MediaRecorder.class);
            int q = Prefs.quality(this);
            Size size = null;
            int br = 0, fps = 30;
            if (q == Prefs.AUTO) {
                CamcorderProfile p = autoProfile(camId);
                if (p != null && contains(sizes, p.videoFrameWidth, p.videoFrameHeight)) {
                    size = new Size(p.videoFrameWidth, p.videoFrameHeight);
                    br = p.videoBitRate;
                    fps = Math.max(15, Math.min(p.videoFrameRate, 30));
                } else {
                    size = pickSize(sizes, 1080);
                }
            } else {
                size = pickSize(sizes, q);
            }
            if (br <= 0) br = bitrate(size);

            int hint = isFront ? (sensor - deviceDeg + 360) % 360 : (sensor + deviceDeg) % 360;

            setupRecorder(size, hint, br, fps);

            cm.openCamera(camId, new CameraDevice.StateCallback() {
                @Override
                public void onOpened(CameraDevice cd) {
                    camera = cd;
                    if (stopping) {
                        cd.close();
                        return;
                    }
                    startSession(cd);
                }

                @Override
                public void onDisconnected(CameraDevice cd) {
                    main.post(RecorderService.this::stopRecording);
                }

                @Override
                public void onError(CameraDevice cd, int error) {
                    main.post(() -> fail("Error de cámara (" + error + "). ¿La está usando otra app?"));
                }
            }, camHandler);
        } catch (Exception e) {
            fail("Error al preparar la cámara: " + e.getMessage());
        }
    }

    @SuppressWarnings("deprecation")
    private static CamcorderProfile autoProfile(String camId) {
        try {
            int id = Integer.parseInt(camId);
            int ql = CamcorderProfile.hasProfile(id, CamcorderProfile.QUALITY_1080P)
                    ? CamcorderProfile.QUALITY_1080P : CamcorderProfile.QUALITY_HIGH;
            if (!CamcorderProfile.hasProfile(id, ql)) return null;
            return CamcorderProfile.get(id, ql);
        } catch (Exception e) {
            return null;
        }
    }

    private void startSession(CameraDevice cd) {
        try {
            final Surface surface = recorder.getSurface();
            cd.createCaptureSession(Collections.singletonList(surface), new CameraCaptureSession.StateCallback() {
                @Override
                public void onConfigured(CameraCaptureSession s) {
                    session = s;
                    if (stopping) return;
                    try {
                        CaptureRequest.Builder b = cd.createCaptureRequest(CameraDevice.TEMPLATE_RECORD);
                        b.addTarget(surface);
                        b.set(CaptureRequest.CONTROL_MODE, CameraMetadata.CONTROL_MODE_AUTO);
                        if (stabilization) {
                            b.set(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE,
                                    CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_ON);
                        }
                        s.setRepeatingRequest(b.build(), null, camHandler);
                        recorder.start();
                        main.post(RecorderService.this::onStarted);
                    } catch (Exception e) {
                        main.post(() -> fail("No se pudo empezar a grabar: " + e.getMessage()));
                    }
                }

                @Override
                public void onConfigureFailed(CameraCaptureSession s) {
                    main.post(() -> fail("La cámara no aceptó la configuración. Prueba otra calidad."));
                }
            }, camHandler);
        } catch (Exception e) {
            main.post(() -> fail("No se pudo abrir la sesión de cámara: " + e.getMessage()));
        }
    }

    private void onStarted() {
        if (stopping) return;
        recording = true;
        paused = false;
        startedAt = System.currentTimeMillis();
        pressCount = 0;
        getSystemService(NotificationManager.class).notify(NOTIF_ID, buildNotification(true));
        vibrate(VIB_START);
        if (Prefs.volumeStop(this)) setupVolumeKeys();
        broadcastState();
        if (Prefs.screenOff(this)) main.postDelayed(this::lockScreen, 500);
    }

    /** Apaga/bloquea la pantalla si HiCa es administrador de dispositivo. */
    private void lockScreen() {
        if (!recording) return;
        try {
            DevicePolicyManager dpm = getSystemService(DevicePolicyManager.class);
            if (dpm != null && dpm.isAdminActive(AdminReceiver.component(this))) {
                dpm.lockNow();
            }
        } catch (Exception ignored) {
        }
    }

    private void setupRecorder(Size size, int hint, int bitrate, int fps) throws IOException {
        recorder = Build.VERSION.SDK_INT >= 31 ? new MediaRecorder(this) : new MediaRecorder();
        if (withAudio) recorder.setAudioSource(MediaRecorder.AudioSource.CAMCORDER);
        recorder.setVideoSource(MediaRecorder.VideoSource.SURFACE);
        recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
        openOutput();
        recorder.setVideoEncoder(MediaRecorder.VideoEncoder.H264);
        recorder.setVideoEncodingBitRate(bitrate);
        recorder.setVideoFrameRate(fps);
        recorder.setVideoSize(size.getWidth(), size.getHeight());
        if (withAudio) {
            recorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
            recorder.setAudioEncodingBitRate(128000);
            recorder.setAudioSamplingRate(44100);
        }
        recorder.setOrientationHint(hint);
        recorder.prepare();
    }

    private void openOutput() throws IOException {
        String name = "VID_" + new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date()) + ".mp4";
        if (Build.VERSION.SDK_INT >= 29) {
            ContentValues cv = new ContentValues();
            cv.put(MediaStore.Video.Media.DISPLAY_NAME, name);
            cv.put(MediaStore.Video.Media.MIME_TYPE, "video/mp4");
            cv.put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/" + FOLDER);
            cv.put(MediaStore.Video.Media.IS_PENDING, 1);
            outUri = getContentResolver().insert(
                    MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), cv);
            if (outUri == null) throw new IOException("no se pudo crear el archivo");
            outPfd = getContentResolver().openFileDescriptor(outUri, "rw");
            if (outPfd == null) throw new IOException("no se pudo abrir el archivo");
            recorder.setOutputFile(outPfd.getFileDescriptor());
        } else {
            File dir = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES), FOLDER);
            //noinspection ResultOfMethodCallIgnored
            dir.mkdirs();
            outFile = new File(dir, name);
            recorder.setOutputFile(outFile.getAbsolutePath());
        }
    }

    private void finishOutput(boolean saved) {
        try {
            if (outUri != null) {
                if (outPfd != null) {
                    try { outPfd.close(); } catch (IOException ignored) {}
                }
                ContentResolver r = getContentResolver();
                if (saved) {
                    ContentValues cv = new ContentValues();
                    cv.put(MediaStore.Video.Media.IS_PENDING, 0);
                    r.update(outUri, cv, null, null);
                } else {
                    r.delete(outUri, null, null);
                }
            }
            if (outFile != null) {
                if (saved) {
                    MediaScannerConnection.scanFile(this, new String[]{outFile.getAbsolutePath()},
                            new String[]{"video/mp4"}, null);
                } else {
                    //noinspection ResultOfMethodCallIgnored
                    outFile.delete();
                }
            }
        } catch (Exception ignored) {
        }
        outUri = null;
        outPfd = null;
        outFile = null;
    }

    private void fail(String msg) {
        toast(msg);
        stopRecording();
    }

    /** Detiene todo y guarda el vídeo. Siempre en el hilo principal. */
    private void stopRecording() {
        if (stopping) return;
        stopping = true;
        boolean saved = false;

        releaseVolumeKeys();

        if (recorder != null) {
            if (recording) {
                try {
                    recorder.stop();
                    saved = true;
                } catch (RuntimeException e) {
                    saved = false; // grabación demasiado corta o vacía
                }
            }
            try { recorder.reset(); } catch (Exception ignored) {}
            try { recorder.release(); } catch (Exception ignored) {}
            recorder = null;
        }
        try { if (session != null) session.close(); } catch (Exception ignored) {}
        session = null;
        try { if (camera != null) camera.close(); } catch (Exception ignored) {}
        camera = null;
        if (camThread != null) {
            camThread.quitSafely();
            camThread = null;
        }

        finishOutput(saved);

        if (wakeLock != null && wakeLock.isHeld()) wakeLock.release();
        wakeLock = null;

        recording = false;
        paused = false;
        busy = false;

        if (saved) {
            vibrate(VIB_STOP);
            toast("Vídeo guardado en Movies/" + FOLDER);
        }
        broadcastState();
        stopForeground(STOP_FOREGROUND_REMOVE);
        stopSelf();
    }

    // ---------------------------------------------------------------- botones de volumen

    private void setupVolumeKeys() {
        try {
            audio = getSystemService(AudioManager.class);
            startSilence();
            int max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
            volOriginal = audio.getStreamVolume(AudioManager.STREAM_MUSIC);
            volMid = Math.max(1, max / 2);
            audio.setStreamVolume(AudioManager.STREAM_MUSIC, volMid, 0);
            volWatching = true;

            // Aviso inmediato del sistema cuando cambia el volumen (además del sondeo)
            volReceiver = new BroadcastReceiver() {
                @Override
                public void onReceive(Context c, Intent i) { checkVolume(); }
            };
            IntentFilter f = new IntentFilter("android.media.VOLUME_CHANGED_ACTION");
            if (Build.VERSION.SDK_INT >= 33) registerReceiver(volReceiver, f, Context.RECEIVER_EXPORTED);
            else registerReceiver(volReceiver, f);

            main.postDelayed(volPoll, 300);
        } catch (Exception e) {
            toast("No se pudieron activar los botones de volumen");
        }
    }

    private void checkVolume() {
        if (!volWatching || audio == null) return;
        int v = audio.getStreamVolume(AudioManager.STREAM_MUSIC);
        if (v != volMid) {
            try { audio.setStreamVolume(AudioManager.STREAM_MUSIC, volMid, 0); } catch (Exception ignored) {}
            onVolumePress();
        }
    }

    /**
     * Con la pantalla apagada Android solo aplica las teclas de volumen al volumen multimedia
     * si hay audio "sonando", así que reproducimos silencio en bucle.
     */
    private void startSilence() {
        int rate = 44100;
        int frames = rate; // 1 segundo
        AudioTrack t = new AudioTrack.Builder()
                .setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build())
                .setAudioFormat(new AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(rate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build())
                .setTransferMode(AudioTrack.MODE_STATIC)
                .setBufferSizeInBytes(frames * 2)
                .build();
        t.write(new short[frames], 0, frames);
        t.setLoopPoints(0, frames, -1);
        t.play();
        silence = t;
    }

    private void releaseVolumeKeys() {
        boolean was = volWatching;
        volWatching = false;
        pressCount = 0;
        main.removeCallbacks(volPoll);
        main.removeCallbacks(singlePress);
        main.removeCallbacks(pausePulse);
        if (volReceiver != null) {
            try { unregisterReceiver(volReceiver); } catch (Exception ignored) {}
            volReceiver = null;
        }
        if (was && audio != null) {
            try { audio.setStreamVolume(AudioManager.STREAM_MUSIC, volOriginal, 0); } catch (Exception ignored) {}
        }
        if (silence != null) {
            try { silence.stop(); } catch (Exception ignored) {}
            try { silence.release(); } catch (Exception ignored) {}
            silence = null;
        }
    }

    /**
     * 1 pulsación = pausar/reanudar; 2 pulsaciones seguidas = terminar y guardar.
     * Esperamos una ventana corta tras la primera para ver si llega una segunda.
     */
    private void onVolumePress() {
        if (!recording || stopping) return;
        long now = SystemClock.elapsedRealtime();
        // Mantener pulsado genera repeticiones: cuentan como una sola pulsación
        if (now - lastPressAt < 180) {
            lastPressAt = now;
            return;
        }
        lastPressAt = now;
        pressCount++;
        if (pressCount >= 2) {
            // Segunda pulsación dentro de la ventana: terminar
            main.removeCallbacks(singlePress);
            pressCount = 0;
            stopRecording();
        } else {
            // Primera: esperar por si viene una segunda; si no, pausar/reanudar
            main.removeCallbacks(singlePress);
            main.postDelayed(singlePress, DOUBLE_WINDOW);
        }
    }

    private void onSinglePress() {
        pressCount = 0;
        togglePause();
    }

    private void togglePause() {
        if (!recording || stopping || recorder == null) return;
        try {
            if (paused) {
                recorder.resume();
                paused = false;
                main.removeCallbacks(pausePulse);
            } else {
                recorder.pause();
                paused = true;
                main.postDelayed(pausePulse, 500);
            }
            vibrate(VIB_PAUSE);
            getSystemService(NotificationManager.class).notify(NOTIF_ID, buildNotification(true));
            broadcastState();
        } catch (Exception ignored) {
        }
    }

    // ---------------------------------------------------------------- utilidades

    private static String pickCamera(CameraManager cm, boolean front) throws Exception {
        String[] ids = cm.getCameraIdList();
        int wanted = front ? CameraCharacteristics.LENS_FACING_FRONT : CameraCharacteristics.LENS_FACING_BACK;
        for (String id : ids) {
            Integer f = cm.getCameraCharacteristics(id).get(CameraCharacteristics.LENS_FACING);
            if (f != null && f == wanted) return id;
        }
        return ids.length > 0 ? ids[0] : null;
    }

    private static boolean contains(Size[] sizes, int w, int h) {
        for (Size s : sizes) if (s.getWidth() == w && s.getHeight() == h) return true;
        return false;
    }

    private static Size pickSize(Size[] sizes, int quality) {
        int maxW = quality >= 2160 ? 3840 : quality >= 1080 ? 1920 : quality >= 720 ? 1280 : 864;
        Size best169 = null, best = null, smallest = null;
        for (Size s : sizes) {
            int w = Math.max(s.getWidth(), s.getHeight());
            long area = (long) s.getWidth() * s.getHeight();
            if (smallest == null || area < (long) smallest.getWidth() * smallest.getHeight()) smallest = s;
            if (w > maxW) continue;
            if (best == null || area > (long) best.getWidth() * best.getHeight()) best = s;
            boolean is169 = Math.abs((double) s.getWidth() / s.getHeight() - 16.0 / 9.0) < 0.02;
            if (is169 && (best169 == null || area > (long) best169.getWidth() * best169.getHeight())) best169 = s;
        }
        if (best169 != null) return best169;
        if (best != null) return best;
        return smallest != null ? smallest : new Size(1280, 720);
    }

    private static int bitrate(Size s) {
        long px = (long) s.getWidth() * s.getHeight();
        if (px >= 3840L * 2160) return 45_000_000;
        if (px >= 1920L * 1080) return 17_000_000;
        if (px >= 1280L * 720) return 9_000_000;
        return 3_500_000;
    }

    @SuppressWarnings("deprecation")
    private void vibrate(int kind) {
        if (!Prefs.vibrate(this)) return;
        try {
            Vibrator v = (Vibrator) getSystemService(VIBRATOR_SERVICE);
            if (v == null || !v.hasVibrator()) return;
            long[] pattern = kind == VIB_START ? new long[]{0, 150}
                    : kind == VIB_STOP ? new long[]{0, 90, 120, 90, 120, 90}
                    : kind == VIB_PAUSE ? new long[]{0, 60}
                    : kind == VIB_PAUSE_TICK ? new long[]{0, 20}
                    : new long[]{0, 35};
            AudioAttributes aa = new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build();
            v.vibrate(VibrationEffect.createWaveform(pattern, -1), aa);
        } catch (Exception ignored) {
        }
    }

    private void broadcastState() {
        try {
            sendBroadcast(new Intent(ACTION_STATE).setPackage(getPackageName()));
            TileService.requestListeningState(this, new ComponentName(this, RecordTileService.class));
            HicaWidget.refresh(this);
        } catch (Exception ignored) {
        }
    }

    private void toast(String msg) {
        main.post(() -> Toast.makeText(getApplicationContext(), msg, Toast.LENGTH_LONG).show());
    }
}

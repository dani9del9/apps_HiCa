package com.dani9del9.hica;

import android.content.Context;
import android.content.SharedPreferences;

/** Ajustes guardados de la app. */
public final class Prefs {
    private Prefs() {}

    public static final int AUTO = 0;
    public static final int ORIENT_PORTRAIT = 1;
    public static final int ORIENT_LANDSCAPE = 2;

    public static SharedPreferences sp(Context c) {
        return c.getSharedPreferences("cfg", Context.MODE_PRIVATE);
    }

    /** true = cámara delantera */
    public static boolean front(Context c) { return sp(c).getBoolean("front", false); }
    /** 0 = automática, o 2160, 1080, 720, 480 */
    public static int quality(Context c) { return sp(c).getInt("quality", AUTO); }
    /** 0 = automática, 1 = vertical, 2 = horizontal */
    public static int orient(Context c) { return sp(c).getInt("orient", AUTO); }
    public static boolean audio(Context c) { return sp(c).getBoolean("audio", true); }
    public static boolean vibrate(Context c) { return sp(c).getBoolean("vibrate", true); }
    /** Detener con los botones de volumen */
    public static boolean volumeStop(Context c) { return sp(c).getBoolean("volumeStop", true); }
    /** Pulsaciones de volumen necesarias para detener (1, 2 o 3) */
    public static int presses(Context c) { return sp(c).getInt("presses", 1); }
    /** Tema visual de la pantalla de grabar: 0 Clásico, 1 Neón, 2 Aurora, 3 Retro */
    public static int theme(Context c) { return sp(c).getInt("theme", 0); }
    /** Apagar la pantalla al empezar a grabar (requiere administrador de dispositivo) */
    public static boolean screenOff(Context c) { return sp(c).getBoolean("screenOff", false); }
    /** Camuflaje de la pantalla de grabar: 0 ninguno, 1 mapas, 2 chat, 3 música, 4 reloj */
    public static int skin(Context c) { return sp(c).getInt("skin", 0); }

    public static void put(Context c, String key, boolean v) { sp(c).edit().putBoolean(key, v).apply(); }
    public static void put(Context c, String key, int v) { sp(c).edit().putInt(key, v).apply(); }
}

package com.dani9del9.hica;

import android.content.Context;
import android.content.SharedPreferences;

/** Ajustes guardados de la app. */
public final class Prefs {
    private Prefs() {}

    public static SharedPreferences sp(Context c) {
        return c.getSharedPreferences("cfg", Context.MODE_PRIVATE);
    }

    /** true = cámara delantera */
    public static boolean front(Context c) { return sp(c).getBoolean("front", false); }
    /** 2160, 1080, 720 o 480 */
    public static int quality(Context c) { return sp(c).getInt("quality", 1080); }
    public static boolean landscape(Context c) { return sp(c).getBoolean("landscape", false); }
    public static boolean audio(Context c) { return sp(c).getBoolean("audio", true); }
    public static boolean vibrate(Context c) { return sp(c).getBoolean("vibrate", true); }
    /** Detener con los botones de volumen */
    public static boolean volumeStop(Context c) { return sp(c).getBoolean("volumeStop", true); }
    /** Pulsaciones de volumen necesarias para detener (1, 2 o 3) */
    public static int presses(Context c) { return sp(c).getInt("presses", 1); }

    public static void put(Context c, String key, boolean v) { sp(c).edit().putBoolean(key, v).apply(); }
    public static void put(Context c, String key, int v) { sp(c).edit().putInt(key, v).apply(); }
}

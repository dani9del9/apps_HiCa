package com.dani9del9.hica;

import android.app.admin.DeviceAdminReceiver;
import android.content.ComponentName;
import android.content.Context;

/** Administrador de dispositivo: solo se usa para apagar/bloquear la pantalla (force-lock). */
public class AdminReceiver extends DeviceAdminReceiver {
    public static ComponentName component(Context c) {
        return new ComponentName(c, AdminReceiver.class);
    }
}

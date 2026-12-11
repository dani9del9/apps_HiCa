package com.dani9del9.hica;

import android.content.ContentUris;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/** Lista y borra los vídeos de HiCa en Movies/HiCa. */
public final class VideoStore {
    private VideoStore() {}

    public static class Item {
        public final Uri uri;
        public final String name;
        public final long dateMs;
        public final long size;
        public final long durationMs;
        public final String data; // ruta de fichero (solo en Android < 29)

        Item(Uri uri, String name, long dateMs, long size, long durationMs, String data) {
            this.uri = uri;
            this.name = name;
            this.dateMs = dateMs;
            this.size = size;
            this.durationMs = durationMs;
            this.data = data;
        }
    }

    public static List<Item> list(Context c) {
        List<Item> out = new ArrayList<>();
        boolean modern = Build.VERSION.SDK_INT >= 29;
        Uri coll = modern
                ? MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
                : MediaStore.Video.Media.EXTERNAL_CONTENT_URI;

        List<String> proj = new ArrayList<>();
        proj.add(MediaStore.Video.Media._ID);
        proj.add(MediaStore.Video.Media.DISPLAY_NAME);
        proj.add(MediaStore.Video.Media.DATE_ADDED);
        proj.add(MediaStore.Video.Media.SIZE);
        proj.add(MediaStore.Video.Media.DURATION);
        if (!modern) proj.add(MediaStore.Video.Media.DATA);

        String sel;
        String[] args;
        if (modern) {
            sel = MediaStore.Video.Media.RELATIVE_PATH + " LIKE ?";
            args = new String[]{"%Movies/" + RecorderService.FOLDER + "%"};
        } else {
            sel = MediaStore.Video.Media.DATA + " LIKE ?";
            args = new String[]{"%/Movies/" + RecorderService.FOLDER + "/%"};
        }

        try (Cursor cur = c.getContentResolver().query(coll, proj.toArray(new String[0]), sel, args,
                MediaStore.Video.Media.DATE_ADDED + " DESC")) {
            if (cur == null) return out;
            int iId = cur.getColumnIndexOrThrow(MediaStore.Video.Media._ID);
            int iName = cur.getColumnIndexOrThrow(MediaStore.Video.Media.DISPLAY_NAME);
            int iDate = cur.getColumnIndexOrThrow(MediaStore.Video.Media.DATE_ADDED);
            int iSize = cur.getColumnIndexOrThrow(MediaStore.Video.Media.SIZE);
            int iDur = cur.getColumnIndexOrThrow(MediaStore.Video.Media.DURATION);
            int iData = modern ? -1 : cur.getColumnIndexOrThrow(MediaStore.Video.Media.DATA);
            while (cur.moveToNext()) {
                long id = cur.getLong(iId);
                String name = cur.getString(iName);
                long date = cur.getLong(iDate) * 1000L;
                long size = cur.getLong(iSize);
                long dur = cur.getLong(iDur);
                String data = iData >= 0 ? cur.getString(iData) : null;
                Uri uri = ContentUris.withAppendedId(coll, id);
                out.add(new Item(uri, name == null ? "vídeo" : name, date, size, dur, data));
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    public static boolean delete(Context c, Item it) {
        try {
            if (c.getContentResolver().delete(it.uri, null, null) > 0) return true;
        } catch (Exception ignored) {
        }
        if (it.data != null) {
            try {
                File f = new File(it.data);
                if (f.delete()) return true;
            } catch (Exception ignored) {
            }
        }
        // comprobación final
        File dir = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES),
                RecorderService.FOLDER);
        File f = it.data != null ? new File(it.data) : new File(dir, it.name);
        return !f.exists();
    }
}

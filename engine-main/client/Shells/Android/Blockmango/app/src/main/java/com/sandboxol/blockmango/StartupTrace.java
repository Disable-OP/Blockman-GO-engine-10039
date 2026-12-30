package com.sandboxol.blockmango;

import android.content.Context;
import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;

/**
 * Minimal synchronous startup breadcrumbs for diagnosing native crashes.
 * Writes to app-private storage and app-specific external storage when available.
 */
public final class StartupTrace {
    private static final String TAG = "StartupTrace";
    private static Context appContext;

    private StartupTrace() {}

    public static synchronized void attach(Context context) {
        appContext = context.getApplicationContext();
        mark("trace-attached");
    }

    public static synchronized void mark(String stage) {
        String line = System.currentTimeMillis() + " " + stage + "\n";
        Log.e(TAG, stage);
        if (appContext == null) return;
        append(new File(appContext.getFilesDir(), "startup-trace.txt"), line);
        try {
            File external = appContext.getExternalFilesDir(null);
            if (external != null) append(new File(external, "startup-trace.txt"), line);
        } catch (Throwable error) {
            Log.e(TAG, "Could not resolve app-specific external storage", error);
        }
    }

    private static void append(File file, String line) {
        FileOutputStream out = null;
        try {
            out = new FileOutputStream(file, true);
            out.write(line.getBytes("UTF-8"));
            out.flush();
            out.getFD().sync();
        } catch (Throwable error) {
            Log.e(TAG, "Could not write startup marker to " + file, error);
        } finally {
            if (out != null) {
                try { out.close(); } catch (Throwable ignored) {}
            }
        }
    }
}
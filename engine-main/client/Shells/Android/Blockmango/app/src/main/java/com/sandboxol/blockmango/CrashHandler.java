package com.sandboxol.blockmango;

import android.content.Context;
import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Persists uncaught Java exceptions to the app's private files directory.
 * Native crashes still require Android tombstones/logcat and are not caught here.
 */
public class CrashHandler implements Thread.UncaughtExceptionHandler {
    public static final String TAG = "CrashHandler";

    private static CrashHandler INSTANCE;
    private final Thread.UncaughtExceptionHandler defaultHandler;
    private final Context appContext;

    private CrashHandler(Context context) {
        appContext = context.getApplicationContext();
        defaultHandler = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler(this);
    }

    public static synchronized CrashHandler netInstance(Context context) {
        if (INSTANCE == null) {
            INSTANCE = new CrashHandler(context);
        }
        return INSTANCE;
    }

    @Override
    public void uncaughtException(Thread thread, Throwable ex) {
        saveException(thread, ex);

        // Preserve Android's normal crash handling after attempting to persist the report.
        if (defaultHandler != null) {
            defaultHandler.uncaughtException(thread, ex);
        } else {
            Log.e(TAG, "Uncaught exception on thread " + thread.getName(), ex);
            android.os.Process.killProcess(android.os.Process.myPid());
            System.exit(10);
        }
    }

    private void saveException(Thread thread, Throwable ex) {
        File crashDir = new File(appContext.getFilesDir(), "crashes");
        if (!crashDir.exists() && !crashDir.mkdirs()) {
            Log.e(TAG, "Could not create crash directory: " + crashDir.getAbsolutePath());
            return;
        }

        String timestamp = new SimpleDateFormat("yyyy-MM-dd_HH-mm-ss-SSS", Locale.US)
                .format(new Date());
        File report = new File(crashDir, "java-crash-" + timestamp + ".txt");
        StringWriter stackTrace = new StringWriter();
        PrintWriter writer = new PrintWriter(stackTrace);
        writer.println("timestamp=" + timestamp);
        writer.println("thread=" + thread.getName());
        ex.printStackTrace(writer);
        writer.flush();
        writer.close();

        FileOutputStream output = null;
        try {
            output = new FileOutputStream(report);
            output.write(stackTrace.toString().getBytes("UTF-8"));
            output.flush();
            Log.e(TAG, "Saved Java crash report: " + report.getAbsolutePath());
        } catch (IOException | RuntimeException error) {
            Log.e(TAG, "Failed to save Java crash report", error);
        } finally {
            if (output != null) {
                try {
                    output.close();
                } catch (IOException ignored) {
                    // Nothing else can be done while handling an uncaught exception.
                }
            }
        }
    }
}

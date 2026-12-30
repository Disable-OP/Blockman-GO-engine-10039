package com.sandboxol.blockmango;

import android.app.Service;
import android.content.Intent;
import android.os.IBinder;
import android.util.Log;

import java.io.File;

/**
 * ServerService — runs the in-process game server on Android.
 *
 * The server is compiled into libGameServer.so (built from
 * engine-main/server/ when LORD_PLATFORM_ANDROID is set). It listens on
 * UDP port 19130 (default) on 127.0.0.1, runs the actual world
 * generation pipeline (logic/Src/WorldGenerator/ — Perlin noise + biome
 * layers + structure pieces), and is the single source of truth for
 * every chunk the client renders.
 *
 * Lifecycle:
 *   startService(ServerService)  →  nativeServerStart(port, filesDir, seed)
 *   stopService(ServerService)   →  nativeServerStop()
 *
 * The client (in libBlockMan.so, started by EchoesActivity) connects to
 * 127.0.0.1:19130 — no external matchmaking, no HTTP services, no PC.
 *
 * See docs/WORLDGEN.md for the design contract and docs/ARCHITECTURE.md
 * for the topology.
 */
public class ServerService extends Service {

    private static final String TAG = "BlockmanServerService";
    private static final Object START_LOCK = new Object();
    private static volatile String activeGameType = "";
    private static volatile boolean stopRequested = false;

    /** Default UDP port the server binds on 0.0.0.0 (client connects to 127.0.0.1). */
    public static final int DEFAULT_PORT = 19130;

    /** Default world seed (0 → use the server's built-in test seed). */
    public static final long DEFAULT_SEED = 0L;

    // ---------------------------------------------------------------------
    // JNI declarations — implemented in engine-main/server/src/ServerJni.cpp
    // ---------------------------------------------------------------------

    /**
     * Start the server in a background thread. Returns immediately; the
     * server boots asynchronously. Use {@link #nativeServerIsRunning()}
     * to poll for readiness.
     *
     * @param port    UDP port to bind (0 → default 19130)
     * @param workDir Android filesDir; world data lives under &lt;workDir&gt;/world
     * @param seed    world seed (0 → use built-in test seed)
     */
    public static native void nativeServerStart(int port, String workDir, long seed, String gameType);

    /** Stop the server. Shutdown completes within one server tick (~50ms). */
    public static native void nativeServerStop();

    /** @return true if the server is currently running. */
    public static native boolean nativeServerIsRunning();

    /** @return true only after the previous server thread has fully stopped. */
    public static native boolean nativeServerIsIdle();

    // ---------------------------------------------------------------------
    // Service lifecycle
    // ---------------------------------------------------------------------

    /** Backward-compatible entrypoint for the generic local world. */
    public static boolean startInProcess(int port, String workDir, long seed) {
        return startInProcess(port, workDir, seed, "g_local");
    }

    /**
     * Starts the in-process authoritative server for a particular game route.
     * A stale server is stopped and awaited before its map directory can be changed.
     */
    public static boolean startInProcess(int port, String workDir, long seed, String requestedGameType) {
        final String gameType = requestedGameType != null
                && (requestedGameType.matches("g[0-9]{3,5}") || "g_local".equals(requestedGameType))
                ? requestedGameType : "g_local";
        synchronized (START_LOCK) {
            try {
                try {
                    System.loadLibrary("GameServer");
                } catch (UnsatisfiedLinkError alreadyLoaded) {
                    Log.i(TAG, "libGameServer.so already loaded: " + alreadyLoaded.getMessage());
                }

                if (!nativeServerIsIdle()) {
                    if (nativeServerIsRunning() && gameType.equals(activeGameType) && !stopRequested) {
                        Log.i(TAG, "Reusing running native server for " + gameType);
                        return true;
                    }

                    if (nativeServerIsRunning()) {
                        nativeServerStop();
                    }

                    long stopDeadline = System.currentTimeMillis() + 15000L;
                    while (!nativeServerIsIdle() && System.currentTimeMillis() < stopDeadline) {
                        if (nativeServerIsRunning()) {
                            nativeServerStop();
                        }
                        try {
                            Thread.sleep(50L);
                        } catch (InterruptedException interrupted) {
                            Thread.currentThread().interrupt();
                            return false;
                        }
                    }
                    if (!nativeServerIsIdle()) {
                        Log.e(TAG, "Previous native server did not become idle; refusing to start a second instance.");
                        return false;
                    }
                }

                File workingDirectory = new File(workDir);
                if (!workingDirectory.exists() && !workingDirectory.mkdirs() && !workingDirectory.isDirectory()) {
                    Log.e(TAG, "Could not create native server work directory: " + workingDirectory.getAbsolutePath());
                    return false;
                }

                File worldDir = new File(workDir, "world");
                if (!worldDir.exists()) worldDir.mkdirs();
                File gameDir = new File(workDir, gameType.equals("g_local") ? "blockman-go-local" : gameType);
                if (!gameDir.exists()) gameDir.mkdirs();

                nativeServerStart(port, workDir, seed, gameType);
                activeGameType = gameType;
                stopRequested = false;
                Log.i(TAG, "Server start requested on port " + port + ", workDir=" + workDir
                        + ", gameType=" + gameType);
                return true;
            } catch (Throwable error) {
                Log.e(TAG, "Failed to start server", error);
                return false;
            }
        }
    }

    public static void stopInProcess() {
        stopRequested = true;
        try {
            nativeServerStop();
            Log.i(TAG, "Server stop requested");
        } catch (Throwable t) {
            Log.e(TAG, "Failed to stop server", t);
        }
    }

    public static boolean isRunning() {
        try {
            return nativeServerIsRunning();
        } catch (UnsatisfiedLinkError e) {
            return false;
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        int port = intent != null ? intent.getIntExtra("port", DEFAULT_PORT) : DEFAULT_PORT;
        long seed = intent != null ? intent.getLongExtra("seed", DEFAULT_SEED) : DEFAULT_SEED;
        String workDir = getFilesDir().getAbsolutePath();
        startInProcess(port, workDir, seed, "g_local");
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        stopInProcess();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;  // not bindable, started only
    }
}

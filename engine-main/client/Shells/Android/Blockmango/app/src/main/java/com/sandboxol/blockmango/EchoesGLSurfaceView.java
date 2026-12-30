package com.sandboxol.blockmango;

import android.app.Activity;
import android.content.Context;
import android.opengl.GLSurfaceView;
import android.os.AsyncTask;
import android.os.Message;
import android.util.AttributeSet;
import android.util.Log;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.SurfaceHolder;

import com.sandboxol.web.Dispatch;
import com.sandboxol.web.EnterMiniGameTask;
import com.sandboxol.web.ResetMiniGameTask;

import java.util.Timer;
import java.util.TimerTask;

import javax.microedition.khronos.opengles.GL10;

public class EchoesGLSurfaceView extends GLSurfaceView implements EnterMiniGameTask.OnEnterMiniGameListener, ResetMiniGameTask.OnResetMiniGameListener {
    // singleton
    private static EchoesGLSurfaceView mEchoesGLSurfaceView;
    public EchoesRenderer mEchoesRenderer;
    private EchoesHandler mMainHandler;

    private Timer mTimer;
    private String rootPath;
    private String configPath;
    private String mapPath;
    private int width;
    private int height;

    // -------------------------------------------------------------------------
    // Standalone local mode — "no PC, no other server, no external tools".
    //
    // When LOCAL_MODE is true, the app starts an in-process game server
    // (libGameServer.so) on 127.0.0.1:LOCAL_SERVER_PORT and the client
    // connects to it directly. No matchmaking HTTP services are called.
    // The server runs the actual world generation pipeline
    // (logic/Src/WorldGenerator/) and is the authoritative source of every
    // chunk the client renders.
    //
    // Set to false to restore the original matchmaking-based flow (which
    // requires the external sandboxol dispatch + auth services).
    // -------------------------------------------------------------------------
    // This project is intentionally standalone: the phone runs the client AND server.
    // Keep local mode enabled so startup never falls back to external matchmaking.
    private static final boolean LOCAL_MODE = true;

    // Selected catalog route. The client receives the selected game type, but
    // the current standalone server still runs its generic local world until
    // game-specific server rules/maps are implemented and verified.
    private static volatile String selectedLocalGameType = "g_local";
    private static volatile String selectedLocalMapId = "local";
    private static volatile String selectedLocalMapUrl = "";
    private static volatile String selectedLocalPlayerName = "Player";
    private static volatile boolean selectedRemoteMode = false;
    private static volatile String selectedRemoteAddress = "";
    private static volatile String selectedRemoteToken = "";
    private static volatile long selectedRemoteUserId = 1L;

    public static void setSelectedLocalGame(String gameType, String mapId) {
        setSelectedLocalGame(gameType, mapId, "", "Player");
    }

    public static void setSelectedLocalGame(String gameType, String mapId, String mapUrl, String playerName) {
        selectedRemoteMode = false;
        selectedRemoteAddress = "";
        selectedRemoteToken = "";
        selectedRemoteUserId = 1L;
        if (gameType == null || !gameType.matches("g[0-9]{3,5}")) {
            selectedLocalGameType = "g_local";
            selectedLocalMapId = "local";
            selectedLocalMapUrl = "";
            selectedLocalPlayerName = normalizePlayerName(playerName);
            return;
        }

        selectedLocalGameType = gameType;
        selectedLocalMapId = (mapId != null && mapId.matches("g[0-9]{3,5}")) ? mapId : gameType;
        String candidate = mapUrl == null ? "" : mapUrl.trim();
        selectedLocalMapUrl = candidate.length() > 0 && MapUrlStore.validate(candidate) == null ? candidate : "";
        selectedLocalPlayerName = normalizePlayerName(playerName);
        Log.i("EchoesGLSurfaceView", "Selected local route game=" + selectedLocalGameType
                + " map=" + selectedLocalMapId + " mapUrlConfigured=" + (selectedLocalMapUrl.length() > 0));
    }

    /**
     * Configures a remote native RakNet route returned by the authenticated
     * multiplayer lobby. The room API does not proxy gameplay packets; host:port
     * must point directly to a deployed native server that speaks this protocol.
     */
    public static boolean setSelectedRemoteGame(String gameType, String mapId, String mapUrl,
                                                String playerName, String host, int port,
                                                String bearerToken, long numericUserId) {
        if (host == null || !host.trim().matches("[A-Za-z0-9.-]{1,253}")
                || port < 1 || port > 65535
                || bearerToken == null || bearerToken.length() == 0) {
            Log.e("EchoesGLSurfaceView", "Rejected invalid remote server route.");
            return false;
        }
        setSelectedLocalGame(gameType, mapId, mapUrl, playerName);
        selectedRemoteAddress = host.trim() + ":" + port;
        selectedRemoteToken = bearerToken;
        selectedRemoteUserId = numericUserId > 0L ? numericUserId : 1L;
        selectedRemoteMode = true;
        Log.i("EchoesGLSurfaceView", "Selected remote native route " + selectedRemoteAddress
                + " for " + selectedLocalGameType);
        return true;
    }

    private static String normalizePlayerName(String value) {
        if (value == null) return "Player";
        String trimmed = value.trim();
        if (trimmed.length() == 0) return "Player";
        return trimmed.length() > 24 ? trimmed.substring(0, 24) : trimmed;
    }
    private static final int LOCAL_SERVER_PORT = 19130;
    // Fail-fast placeholder for native InnerAPI calls in standalone mode.
    // The local game server is UDP/RakNet; it does not implement this HTTP API.
    // Keep requests off the legacy production backend until a compatible local API exists.
    private static final String LOCAL_API_STUB_URL = "http://127.0.0.1:1";

    // How long to wait for the in-process server to finish booting (engine
    // init + block registry + spawn chunk worldgen) before connecting anyway
    // and letting the client's RakNet retry logic take over. Generous on
    // purpose — low-end phones can take several seconds for first-run
    // resource extraction + world generation.
    private static final long LOCAL_SERVER_TIMEOUT_MS = 30000L;

    // Whether the FIRST world creation should use a random seed. The world
    // now PERSISTS on disk (server writes Anvil region files + seed.txt), so
    // on every later launch the server continues the saved world with its
    // stamped seed — this flag only affects brand-new worlds.
    private static final boolean LOCAL_WORLD_RANDOM_SEED = true;
    private static final long LOCAL_WORLD_SEED_FIXED = 0L;  // 0 → server's built-in default

    // ===========================================================
    // Constructors
    // ===========================================================
    public EchoesGLSurfaceView(final Context context) {
        super(context);

        this.initView();
    }

    public EchoesGLSurfaceView(final Context context, final AttributeSet attrs) {
        super(context, attrs);

        this.initView();
    }

    public static EchoesGLSurfaceView getInstance() {
        return mEchoesGLSurfaceView;
    }

    public void SetMainHandler(EchoesHandler handler) {
        mMainHandler = handler;
    }

    protected void initView() {
        this.setDebugFlags(DEBUG_CHECK_GL_ERROR | DEBUG_LOG_GL_CALLS);
        this.setEGLContextClientVersion(2);
        this.setFocusableInTouchMode(true);
        EchoesGLSurfaceView.mEchoesGLSurfaceView = this;
    }

    public EchoesRenderer getRenderer() {
        return mEchoesRenderer;
    }

    public void setEchoesRenderer(final EchoesRenderer renderer) {
        this.mEchoesRenderer = renderer;
        this.setRenderer(this.mEchoesRenderer);
    }

    // ===========================================================
    // Methods for/from SuperClass/Interfaces
    // ===========================================================
    @Override
    public void onResume() {
        if (EchoesHelper.sEchoesSound != null ) {
            EchoesHelper.sEchoesSound.setPause(false);
        }
        super.onResume();
        this.queueEvent(new Runnable() {
            @Override
            public void run() {
                EchoesGLSurfaceView.this.mEchoesRenderer.handleOnResume();
            }
        });

        cancelTimer();
    }

    @Override
    public void onPause() {
        if (EchoesHelper.sEchoesSound != null ) {
            EchoesHelper.sEchoesSound.setPause(true);
        }
        this.queueEvent(new Runnable() {
            @Override
            public void run() {
                EchoesGLSurfaceView.this.mEchoesRenderer.handleOnPause();
            }
        });
        startTimer();
        //super.onPause();
    }

    public void onDestroy() {
        if (mEchoesRenderer != null) {
            mEchoesRenderer.setInitOK(false);
        }
        cancelTimer();
    }

    private void startTimer() {
        if (mTimer == null) {
            mTimer = new Timer();
            mTimer.schedule(new TimerTask() {
                @Override
                public void run() {
                    queueEvent(new Runnable() {
                        @Override
                        public void run() {
                            if (mEchoesRenderer != null) {
                                EchoesGLSurfaceView.this.mEchoesRenderer.onDrawFrame(EchoesGLSurfaceView.this.mEchoesRenderer.getGL10());
                            }
                        }
                    });
                }
            }, 0, 100);
        }
    }

    private void cancelTimer() {
        if (mTimer != null) {
            mTimer.cancel();
            mTimer = null;
        }
    }

    @Override
    public boolean onTouchEvent(final MotionEvent pMotionEvent) {
        // these data are used in ACTION_MOVE and ACTION_CANCEL
        final int pointerNumber = pMotionEvent.getPointerCount();
        final int[] ids = new int[pointerNumber];
        final float[] xs = new float[pointerNumber];
        final float[] ys = new float[pointerNumber];

        for (int i = 0; i < pointerNumber; i++) {
            ids[i] = pMotionEvent.getPointerId(i);
            xs[i] = pMotionEvent.getX(i);
            ys[i] = pMotionEvent.getY(i);
        }

        switch (pMotionEvent.getAction() & MotionEvent.ACTION_MASK) {
            case MotionEvent.ACTION_POINTER_DOWN:
                final int indexPointerDown = pMotionEvent.getAction() >> MotionEvent.ACTION_POINTER_INDEX_SHIFT;
                final int idPointerDown = pMotionEvent.getPointerId(indexPointerDown);
                final float xPointerDown = pMotionEvent.getX(indexPointerDown);
                final float yPointerDown = pMotionEvent.getY(indexPointerDown);
                this.queueEvent(new Runnable() {
                    @Override
                    public void run() {
                        EchoesGLSurfaceView.this.mEchoesRenderer.handleActionDown(idPointerDown, xPointerDown, yPointerDown);
                    }
                });
                break;

            case MotionEvent.ACTION_DOWN:
                // there are only one finger on the screen
                final int idDown = pMotionEvent.getPointerId(0);
                final float xDown = xs[0];
                final float yDown = ys[0];

                this.queueEvent(new Runnable() {
                    @Override
                    public void run() {
                        EchoesGLSurfaceView.this.mEchoesRenderer.handleActionDown(idDown, xDown, yDown);
                    }
                });
                break;

            case MotionEvent.ACTION_MOVE:
                this.queueEvent(new Runnable() {
                    @Override
                    public void run() {
                        EchoesGLSurfaceView.this.mEchoesRenderer.handleActionMove(ids, xs, ys);
                    }
                });
                break;
            case MotionEvent.ACTION_POINTER_UP:
                final int indexPointUp = pMotionEvent.getAction() >> MotionEvent.ACTION_POINTER_INDEX_SHIFT;
                final int idPointerUp = pMotionEvent.getPointerId(indexPointUp);
                final float xPointerUp = pMotionEvent.getX(indexPointUp);
                final float yPointerUp = pMotionEvent.getY(indexPointUp);

                this.queueEvent(new Runnable() {
                    @Override
                    public void run() {
                        EchoesGLSurfaceView.this.mEchoesRenderer.handleActionUp(idPointerUp, xPointerUp, yPointerUp);
                    }
                });
                break;

            case MotionEvent.ACTION_UP:
                // there are only one finger on the screen
                final int idUp = pMotionEvent.getPointerId(0);
                final float xUp = xs[0];
                final float yUp = ys[0];

                this.queueEvent(new Runnable() {
                    @Override
                    public void run() {
                        EchoesGLSurfaceView.this.mEchoesRenderer.handleActionUp(idUp, xUp, yUp);
                    }
                });
                break;

            case MotionEvent.ACTION_CANCEL:
                this.queueEvent(new Runnable() {
                    @Override
                    public void run() {
                        EchoesGLSurfaceView.this.mEchoesRenderer.handleActionCancel(ids, xs, ys);
                    }
                });
                break;
        }

        return true;
    }

    /*
     * This function is called before Cocos2dxRenderer.nativeInit(), so the
     * width and height is correct.
     */
    @Override
    protected void onSizeChanged(final int pNewSurfaceWidth, final int pNewSurfaceHeight, final int pOldSurfaceWidth, final int pOldSurfaceHeight) {
        if (!this.isInEditMode()) {
            this.mEchoesRenderer.setScreenWidthAndHeight(pNewSurfaceWidth, pNewSurfaceHeight);
        }
    }

    @Override
    public boolean onKeyDown(final int pKeyCode, final KeyEvent pKeyEvent) {
        switch (pKeyCode) {
            case KeyEvent.KEYCODE_BACK:
                this.queueEvent(new Runnable() {
                    @Override
                    public void run() {
                        EchoesGLSurfaceView.this.mEchoesRenderer
                                .handleKeyDown(pKeyCode);
                    }
                });
                return true;

            case KeyEvent.KEYCODE_MENU:
                this.queueEvent(new Runnable() {
                    @Override
                    public void run() {
                        EchoesGLSurfaceView.this.mEchoesRenderer
                                .handleKeyDown(pKeyCode);
                    }
                });
                return true;

            default:
                return super.onKeyDown(pKeyCode, pKeyEvent);
        }
    }

    @Override
    public boolean onKeyUp(final int keyCode, KeyEvent event) {
        switch (keyCode) {
            case KeyEvent.KEYCODE_BACK:
                this.queueEvent(new Runnable() {
                    @Override
                    public void run() {
                        EchoesGLSurfaceView.this.mEchoesRenderer
                                .handleKeyUp(keyCode);
                    }
                });
                return true;

            case KeyEvent.KEYCODE_MENU:
                this.queueEvent(new Runnable() {
                    @Override
                    public void run() {
                        EchoesGLSurfaceView.this.mEchoesRenderer
                                .handleKeyUp(keyCode);
                    }
                });
                return true;

            default:
                return super.onKeyDown(keyCode, event);
        }
    }

    @Override
    public void surfaceChanged(SurfaceHolder holder, int format, final int w, final int h) {
        super.surfaceChanged(holder, format, w, h);
        this.queueEvent(new Runnable() {
            @Override
            public void run() {
                EchoesGLSurfaceView.this.mEchoesRenderer.handleSurfaceChanged(w, h);
            }
        });
    }

    @Override
    public void surfaceDestroyed(final SurfaceHolder holder) {
        super.surfaceDestroyed(holder);
    }

    @Override
    public void surfaceCreated(SurfaceHolder holder) {
        super.surfaceCreated(holder);
    }

    // 放到渲染线程里去初始化
    public void initGame(final String strRootPath, final String strConfigPath, final String mapPath, final int nWidth, final int nHeight) {
        this.rootPath = strRootPath;
        this.configPath = strConfigPath;
        this.mapPath = mapPath;
        this.width = nWidth;
        this.height = nHeight;

        if (selectedRemoteMode && selectedRemoteAddress.length() > 0) {
            // Authenticated lobby metadata supplies the native UDP endpoint.
            // Gameplay packets go directly from this device to the VPS; Vercel
            // only hosts account/room HTTP endpoints and is not the UDP transport.
            Dispatch remoteDispatch = new Dispatch();
            remoteDispatch.gAddr = selectedRemoteAddress;
            remoteDispatch.name = selectedLocalPlayerName;
            remoteDispatch.userId = selectedRemoteUserId;
            remoteDispatch.signature = selectedRemoteToken;
            remoteDispatch.timestamp = System.currentTimeMillis() / 1000L;
            remoteDispatch.gameType = selectedLocalGameType;
            remoteDispatch.mapName = selectedLocalMapId;
            remoteDispatch.mapId = selectedLocalMapId;
            remoteDispatch.mapUrl = selectedLocalMapUrl;
            Log.i("EchoesGLSurfaceView", "Connecting to configured remote native server: "
                    + selectedRemoteAddress + " game=" + selectedLocalGameType);
            onEnterMiniGame(1, remoteDispatch);
            return;
        }

        if (LOCAL_MODE) {
            // ---- Standalone local mode (no PC, no external tools) ----
            // Instead of calling the matchmaking HTTP services, we:
            //   1. Start the in-process game server (libGameServer.so) on
            //      127.0.0.1:LOCAL_SERVER_PORT. The server runs the actual
            //      world generation pipeline and is the authoritative source
            //      of every chunk the client renders.
            //   2. WAIT until the server reports it is running (its RakNet
            //      socket is bound) — on a phone the server init (engine +
            //      block registry + spawn chunk generation) can take several
            //      seconds. The old blind `Thread.sleep(500)` raced this and
            //      caused intermittent connect failures/crashes.
            //   3. Synthesize a Dispatch that points the client at
            //      127.0.0.1:LOCAL_SERVER_PORT with a stub user/token.
            //   4. Invoke onEnterMiniGame directly with code=1.
            //
            // When LOCAL_WORLD_RANDOM_SEED is true, a new random seed is
            // generated on every launch — so each session is a NEW world
            // with different terrain (mountains, caves, trees, oceans in
            // different shapes).
            //
            // See docs/WORLDGEN.md and docs/ARCHITECTURE.md.
            final long worldSeed = LOCAL_WORLD_RANDOM_SEED
                    ? new java.util.Random().nextLong()
                    : LOCAL_WORLD_SEED_FIXED;

            android.util.Log.i("EchoesGLSurfaceView",
                "LOCAL_MODE: starting in-process server on 127.0.0.1:" + LOCAL_SERVER_PORT
                + " seed=" + worldSeed);

            final String workDir = strRootPath;
            final String nativeMapRoot = mapPath;
            final int serverPort = LOCAL_SERVER_PORT;
            final String selectedMapUrl = selectedLocalMapUrl;
            final String selectedGameTypeForServer = selectedMapUrl.length() > 0
                    ? selectedLocalGameType : "g_local";

            // Map files have to be ready before Server::init chooses its mapDir.
            // Downloading only after the client connects would leave the server
            // generating a generic world while the client displays map resources.
            new Thread(new Runnable() {
                @Override
                public void run() {
                    if (selectedMapUrl.length() > 0) {
                        try {
                            NativeMapPreloader.Result prepared = NativeMapPreloader.prepareAndStage(
                                    nativeMapRoot, workDir, selectedLocalGameType, selectedMapUrl);
                            android.util.Log.i("EchoesGLSurfaceView", prepared.describeChunkSource());
                            if (!prepared.hasAnvilRegionData()) {
                                throw new java.io.IOException(prepared.describeChunkSource()
                                        + " The local server uses Anvil region storage, so this archive cannot be used as its static world without conversion.");
                            }
                        } catch (Exception error) {
                            android.util.Log.e("EchoesGLSurfaceView", "Native map preparation failed", error);
                            final String message = error.getMessage() == null
                                    ? "Could not prepare the selected map archive." : error.getMessage();
                            final android.content.Context context = getContext();
                            if (context instanceof EchoesActivity) {
                                ((EchoesActivity) context).onLocalMapStartupFailed(message);
                            } else {
                                post(new Runnable() {
                                    @Override public void run() {
                                        android.widget.Toast.makeText(getContext(), message,
                                                android.widget.Toast.LENGTH_LONG).show();
                                    }
                                });
                            }
                            return;
                        }
                    }

                    if (!ServerService.startInProcess(serverPort, workDir, worldSeed, selectedGameTypeForServer)) {
                        final android.content.Context context = getContext();
                        if (context instanceof EchoesActivity) {
                            ((EchoesActivity) context).onLocalMapStartupFailed("The native server could not be started.");
                        }
                        return;
                    }

                    // Poll readiness on a dedicated background thread. We only
                    // connect if the authoritative server is actually RUNNING.
                    long deadline = System.currentTimeMillis() + LOCAL_SERVER_TIMEOUT_MS;
                    boolean ready = false;
                    while (System.currentTimeMillis() < deadline) {
                        if (ServerService.isRunning()) {
                            ready = true;
                            break;
                        }
                        if (ServerService.nativeServerIsIdle()) {
                            break;
                        }
                        try {
                            Thread.sleep(100);
                        } catch (InterruptedException interrupted) {
                            Thread.currentThread().interrupt();
                            return;
                        }
                    }
                    if (!ready) {
                        android.util.Log.e("EchoesGLSurfaceView",
                                "LOCAL_MODE: native server did not reach RUNNING; not connecting to an absent server");
                        final android.content.Context context = getContext();
                        if (context instanceof EchoesActivity) {
                            ((EchoesActivity) context).onLocalMapStartupFailed(
                                    "The native server failed to initialize within " + LOCAL_SERVER_TIMEOUT_MS + " ms.");
                        }
                        return;
                    }

                    android.util.Log.i("EchoesGLSurfaceView",
                            "LOCAL_MODE: authoritative server ready, entering " + selectedLocalGameType);
                    Dispatch localDispatch = new Dispatch();
                    localDispatch.gAddr = "127.0.0.1:" + serverPort;
                    localDispatch.name = selectedLocalPlayerName;
                    localDispatch.userId = 1L;
                    localDispatch.signature = "local-token";
                    localDispatch.timestamp = System.currentTimeMillis() / 1000L;
                    localDispatch.gameType = selectedLocalGameType;
                    localDispatch.mapName = selectedLocalMapId;
                    localDispatch.mapId = selectedLocalMapId;
                    // Native MapManager reuses the prevalidated cache and verifies
                    // checksums before resource loading.
                    localDispatch.mapUrl = selectedMapUrl;
                    onEnterMiniGame(1, localDispatch);
                }
            }, "LocalMapAndServerBootstrap").start();
        } else {
            // Original path: matchmaking via external HTTP services.
            new EnterMiniGameTask(this).executeOnExecutor(AsyncTask.SERIAL_EXECUTOR);
        }
    }

    public void resetGame() {
        if (LOCAL_MODE) {
            // Reset must destroy the existing native client before initGame().
            // CGame::InitGame() is intentionally idempotent while m_bInited is
            // true, so calling initGame() directly leaves the old world/HUD alive.
            // Run teardown on the GL thread, then reuse the normal local startup
            // path (the in-process server remains alive and keeps its world).
            queueEvent(new Runnable() {
                @Override
                public void run() {
                    Log.i("EchoesGLSurfaceView", "LOCAL_MODE: resetting native client");
                    if (mEchoesRenderer != null) {
                        mEchoesRenderer.setInitOK(false);
                        mEchoesRenderer.handleOnDestroy();
                    }
                    initGame(rootPath, configPath, mapPath, width, height);
                }
            });
        } else {
            new ResetMiniGameTask(this).executeOnExecutor(AsyncTask.SERIAL_EXECUTOR);
        }
    }

    @Override
    public void onEnterMiniGame(final int code, final Dispatch dispatch) {

        this.queueEvent(new Runnable() {
            @Override
            public void run() {
                if (code == 1) {
                    String str = EchoesGLSurfaceView.this.mEchoesRenderer.getGL10().glGetString(GL10.GL_VERSION);
                    Log.e("initGame", "start init game ===========================");
                    Log.e("OpenGL", "start init game ===========================" + str);
                    if (!checkOpenGL()){
                        return;
                    }
                    EchoesGLSurfaceView.this.mEchoesRenderer.handleNativeSetUserInfo(
                            LOCAL_MODE ? LOCAL_API_STUB_URL : BuildConfig.MINI_GAME_SERVER_URL,
                            LOCAL_MODE ? "local-token" : UserInfo.newInstance().token,
                            0);
                    EchoesGLSurfaceView.this.mEchoesRenderer.handleInitGame(
                            getResources().getDisplayMetrics().density,
                            dispatch.name,
                            dispatch.userId,
                            dispatch.signature,
                            dispatch.gAddr,
                            dispatch.timestamp,
                            "en_US",
                            dispatch.gameType,
                            dispatch.mapName == null ? "hunger_game_1" : dispatch.mapId,
                            dispatch.mapUrl == null ? "" : dispatch.mapUrl,
                            rootPath,
                            configPath,
                            mapPath,
                            width,
                            height
                    );

                } else if (code == 2) {
                    initGame(rootPath, configPath, mapPath, width, height);
                } else {
                    EchoesGLSurfaceView.this.mEchoesRenderer.handleInitGame(getResources().getDisplayMetrics().density, rootPath, configPath, mapPath, width, height);
                }
                Log.e("initGame", "end init game ===========================");
                if (code != 2) {
                    EchoesGLSurfaceView.this.mEchoesRenderer.setInitOK(true);
                    Message msg = new Message();
                    msg.what = EchoesHandler.HANDLER_INIT_OK;
                    mMainHandler.sendMessage(msg);
                }
            }
        });
    }

    @Override
    public void onResetMiniGame(final int code, final Dispatch dispatch) {
        this.queueEvent(new Runnable() {
            @Override
            public void run() {
                if (code == 1) {
                    Log.e("initGame", "start init game ===========================");
                    if (!checkOpenGL()){
                        return;
                    }
                    Message msg = new Message();
                    msg.what = EchoesHandler.HANDLER_RESET_START;
                    mMainHandler.sendMessage(msg);
                    EchoesGLSurfaceView.this.mEchoesRenderer.handleOnDestroy();
                    EchoesGLSurfaceView.this.mEchoesRenderer.handleNativeSetUserInfo(
                            LOCAL_MODE ? LOCAL_API_STUB_URL : BuildConfig.MINI_GAME_SERVER_URL,
                            LOCAL_MODE ? "local-token" : UserInfo.newInstance().token,
                            0);
                    EchoesGLSurfaceView.this.mEchoesRenderer.handleInitGame(
                            getResources().getDisplayMetrics().density,
                            dispatch.name,
                            dispatch.userId,
                            dispatch.signature,
                            dispatch.gAddr,
                            dispatch.timestamp,
                            "en_US",
                            dispatch.gameType,
                            dispatch.mapName == null ? "hunger_game_1" : dispatch.mapId,
                            dispatch.mapUrl == null ? "" : dispatch.mapUrl,
                            rootPath,
                            configPath,
                            mapPath,
                            width,
                            height
                    );

                    EchoesGLSurfaceView.this.mEchoesRenderer.setInitOK(true);
                    Message msgs = new Message();
                    msgs.what = EchoesHandler.HANDLER_INIT_OK;
                    mMainHandler.sendMessage(msgs);

                } else if (code == 2) {
                    resetGame();
                }
                Log.e("initGame", "end init game ===========================");
            }
        });
    }

    private boolean checkOpenGL() {
        boolean isCanInit = mEchoesRenderer != null && mEchoesRenderer.getGL10() != null && mEchoesRenderer.getGL10().glGetString(GL10.GL_VERSION) != null;
        if (!isCanInit) {
            ((Activity) getContext()).runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    Log.e("OpenGL","checkOpenGL can not init");
                    ((Activity) getContext()).finish();
                }
            });
        }
        return isCanInit;
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
    }

    private boolean mNativeExitQueued = false;
    private boolean mNativeExitFinished = false;
    private Runnable mPendingExitCompletion;

    public void exitGame() {
        exitGame(null);
    }

    /**
     * Teardown the native client on the GL thread and run an optional completion
     * only after the renderer has been told to destroy the current CGame.
     * Multiple exit requests share one teardown rather than destroying it twice.
     */
    public void exitGame(final Runnable completion) {
        synchronized (this) {
            if (completion != null) {
                if (mNativeExitFinished) {
                    dispatchExitCompletion(completion);
                    return;
                }
                mPendingExitCompletion = completion;
            }
            if (mNativeExitQueued) {
                return;
            }
            mNativeExitQueued = true;
        }

        this.queueEvent(new Runnable() {
            @Override
            public void run() {
                try {
                    EchoesRenderer renderer = EchoesGLSurfaceView.this.mEchoesRenderer;
                    if (renderer != null) {
                        renderer.handleOnDestroy();
                        renderer.setInitOK(false);
                    }
                } finally {
                    Runnable callback;
                    synchronized (EchoesGLSurfaceView.this) {
                        mNativeExitFinished = true;
                        callback = mPendingExitCompletion;
                        mPendingExitCompletion = null;
                    }
                    if (callback != null) {
                        dispatchExitCompletion(callback);
                    }
                }
            }
        });
    }

    private void dispatchExitCompletion(final Runnable completion) {
        final Context context = getContext();
        if (context instanceof Activity) {
            ((Activity) context).runOnUiThread(completion);
        } else {
            post(completion);
        }
    }

    /**
     * Release Java-side rendering references after the native exit callback has
     * completed. Native teardown is performed by exitGame() before this method.
     */
    public void releaseToMainMenu() {
        cancelTimer();
        if (mEchoesRenderer != null) mEchoesRenderer.setInitOK(false);
        if (mEchoesGLSurfaceView == this) mEchoesGLSurfaceView = null;
    }

    public void useProp(final String propId) {
        this.queueEvent(new Runnable() {
            @Override
            public void run() {
                EchoesGLSurfaceView.this.mEchoesRenderer.handleUseProp(propId);
            }
        });
    }

    public void onFriendOperationForAppHttpResult(final int operationType, final long userId) {
        this.queueEvent(new Runnable() {
            @Override
            public void run() {
                EchoesGLSurfaceView.this.mEchoesRenderer.handleOnFriendOperationForAppHttpResult(operationType, userId);
            }
        });
    }

    public void onResetGameResult(final int result) {
        this.queueEvent(new Runnable() {
            @Override
            public void run() {
                EchoesGLSurfaceView.this.mEchoesRenderer.handleNativeOnResetGameResult(result);
            }
        });
    }

    public void onRechargeResult(final int type, final int result) {
        this.queueEvent(new Runnable() {
            @Override
            public void run() {
                EchoesGLSurfaceView.this.mEchoesRenderer.handleRechargeResult(type, result);
            }
        });
    }

    public void hideRechargeBtn() {
        this.queueEvent(new Runnable() {
            @Override
            public void run() {
                EchoesGLSurfaceView.this.mEchoesRenderer.handleHideRechargeBtn();
            }
        });
    }

}

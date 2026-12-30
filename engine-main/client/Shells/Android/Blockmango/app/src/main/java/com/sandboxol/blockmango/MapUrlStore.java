package com.sandboxol.blockmango;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import java.util.Locale;

/**
 * Durable per-game URL configuration for the native Blockman map downloader.
 * The native loader expects a Blockman map archive, not a minigame script bundle.
 */
public final class MapUrlStore {
    private static final String PREFERENCES = "standalone_native_map_urls_v1";
    private static final int MAX_URL_LENGTH = 2048;

    private MapUrlStore() {}

    public static String get(Context context, String gameType) {
        if (context == null || !validGameType(gameType)) return "";
        return preferences(context).getString(gameType, "");
    }

    /**
     * @return null on success, otherwise a human-readable validation error.
     * Blank input clears the saved URL.
     */
    public static String save(Context context, String gameType, String rawUrl) {
        if (context == null || !validGameType(gameType)) return "Invalid game package ID.";
        String value = rawUrl == null ? "" : rawUrl.trim();
        if (value.length() == 0) {
            preferences(context).edit().remove(gameType).apply();
            return null;
        }
        String error = validate(value);
        if (error != null) return error;
        preferences(context).edit().putString(gameType, value).apply();
        return null;
    }

    public static String validate(String rawUrl) {
        if (rawUrl == null || rawUrl.trim().length() == 0) return "Enter an HTTP(S) map ZIP URL.";
        String value = rawUrl.trim();
        if (value.length() > MAX_URL_LENGTH) return "The URL is too long (maximum 2048 characters).";
        final Uri uri;
        try {
            uri = Uri.parse(value);
        } catch (RuntimeException error) {
            return "The URL could not be parsed.";
        }
        String scheme = uri.getScheme();
        String host = uri.getHost();
        String path = uri.getPath();
        if (scheme == null || host == null || host.length() == 0) return "The URL must include a scheme and host.";
        scheme = scheme.toLowerCase(Locale.US);
        if (!"https".equals(scheme) && !"http".equals(scheme)) return "Use an HTTPS or HTTP URL.";
        String authority = uri.getAuthority();
        if (authority == null || authority.indexOf('@') >= 0) return "URLs containing embedded credentials are not allowed.";
        if (uri.getPort() < -1 || uri.getPort() > 65535) return "The URL port is invalid.";
        if (path == null || !path.toLowerCase(Locale.US).endsWith(".zip")) {
            return "The URL path must end with .zip; signed query parameters are allowed.";
        }
        return null;
    }

    private static boolean validGameType(String gameType) {
        return gameType != null && (gameType.matches("g[0-9]{3,5}") || "g_local".equals(gameType));
    }

    private static SharedPreferences preferences(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE);
    }
}

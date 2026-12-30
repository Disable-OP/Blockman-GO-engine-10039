package com.sandboxol.blockmango;

import android.content.Context;
import android.content.SharedPreferences;
import org.json.JSONObject;

/** Stores only the public session fields required by the client; never stores a password. */
public final class OnlineSessionStore {
    private static final String PREFERENCES = "standalone_online_session_v1";
    private OnlineSessionStore() {}

    public static void save(Context context, OnlineAccountClient.AuthResult result) {
        if (context == null || result == null || !result.success || result.token == null || result.token.length() == 0) return;
        SharedPreferences.Editor edit = prefs(context).edit();
        edit.putString("token", result.token);
        edit.putString("userId", result.userId);
        edit.putString("username", result.username);
        edit.putLong("expiresAt", result.expiresAt);
        edit.putInt("gcubes", result.gcubes);
        edit.putBoolean("online", true);
        edit.apply();
    }

    public static boolean isOnline(Context context) {
        return context != null && prefs(context).getBoolean("online", false)
                && getToken(context).length() > 0;
    }
    public static String getToken(Context context) {
        return context == null ? "" : prefs(context).getString("token", "");
    }
    public static String getUsername(Context context) {
        return context == null ? "" : prefs(context).getString("username", "");
    }
    public static String getUserId(Context context) {
        return context == null ? "" : prefs(context).getString("userId", "");
    }
    public static long getExpiresAt(Context context) {
        return context == null ? 0L : prefs(context).getLong("expiresAt", 0L);
    }
    public static int getGcubes(Context context) {
        return context == null ? -1 : prefs(context).getInt("gcubes", -1);
    }
    public static void updateGcubes(Context context, int amount) {
        if (context != null && amount >= 0) prefs(context).edit().putInt("gcubes", amount).apply();
    }
    public static void clear(Context context) {
        if (context != null) prefs(context).edit().clear().apply();
    }
    public static void refreshFromProfile(Context context, JSONObject data) {
        if (context == null || data == null) return;
        String username = data.optString("username", "");
        int balance = data.optInt("gcubes", -1);
        SharedPreferences.Editor edit = prefs(context).edit();
        if (username.length() > 0) edit.putString("username", username);
        if (balance >= 0) edit.putInt("gcubes", balance);
        edit.apply();
    }
    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE);
    }
}

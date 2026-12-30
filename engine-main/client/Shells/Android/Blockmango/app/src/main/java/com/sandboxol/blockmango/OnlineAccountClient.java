package com.sandboxol.blockmango;

import org.json.JSONException;
import org.json.JSONObject;
import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.Charset;

/**
 * HTTPS client for the standalone Vercel API. Configure with
 * -PstandaloneApiBaseUrl=https://your-project.vercel.app during Gradle build.
 * Empty configuration intentionally leaves LocalAccountStore as the fallback.
 */
public final class OnlineAccountClient {
    private static final int CONNECT_TIMEOUT_MS = 10000;
    private static final int READ_TIMEOUT_MS = 12000;
    private OnlineAccountClient() {}

    public static boolean isConfigured() {
        String base = BuildConfig.STANDALONE_API_BASE_URL;
        return base != null && base.trim().toLowerCase(java.util.Locale.US).startsWith("https://")
                && base.trim().length() > "https://".length();
    }

    public static AuthResult authenticate(boolean register, String username, String password) {
        if (!isConfigured()) return AuthResult.failure("Online account API is not configured in this build.");
        String endpoint = register ? "/api/v1/accounts/register" : "/api/v1/accounts/login";
        JSONObject request = new JSONObject();
        try {
            request.put("username", username == null ? "" : username.trim());
            request.put("password", password == null ? "" : password);
        } catch (JSONException error) {
            return AuthResult.failure("Could not prepare the account request.");
        }
        try {
            JSONObject response = requestJson(endpoint, request, null);
            if (response == null || response.optInt("code", 0) != 1) {
                String message = response == null ? "" : response.optString("message", "");
                return AuthResult.failure(humanMessage(message, register));
            }
            JSONObject data = response.optJSONObject("data");
            if (data == null || data.optString("token", "").length() == 0
                    || data.optString("userId", "").length() == 0) {
                return AuthResult.failure("The account service returned an incomplete session.");
            }
            return AuthResult.success(data);
        } catch (Exception error) {
            return AuthResult.failure("Could not reach the online account service. Check the connection and Vercel deployment.");
        }
    }

    public static JSONObject fetchProfile(String token) {
        if (!isConfigured() || token == null || token.length() == 0) return null;
        try {
            JSONObject response = requestJson("/api/v1/accounts/profile", null, token);
            return response != null && response.optInt("code", 0) == 1 ? response.optJSONObject("data") : null;
        } catch (Exception error) {
            return null;
        }
    }

    public static JSONObject fetchBalance(String token) {
        if (!isConfigured() || token == null || token.length() == 0) return null;
        try {
            JSONObject response = requestJson("/api/v1/economy/balance", null, token);
            if (response == null || response.optInt("code", 0) != 1) return null;
            JSONObject data = response.optJSONObject("data");
            if (data != null && data.optLong("amount", -1L) >= 0L) return data;
        } catch (Exception ignored) {
            // Profile rendering must continue when the wallet endpoint is temporarily unavailable.
        }
        return null;
    }

    public static JSONObject fetchRooms(String token) {
        if (!isConfigured() || token == null || token.length() == 0) return null;
        try {
            JSONObject response = requestJson("/api/v1/multiplayer/rooms", null, token);
            return response != null && response.optInt("code", 0) == 1
                    ? response.optJSONObject("data") : null;
        } catch (Exception ignored) {
            return null;
        }
    }

    public static JSONObject changeRoom(String token, String action, String gameType,
                                        String roomId, int maxPlayers) {
        if (!isConfigured() || token == null || token.length() == 0) return null;
        JSONObject request = new JSONObject();
        try {
            request.put("action", action == null ? "" : action);
            if (gameType != null && gameType.length() > 0) request.put("gameType", gameType);
            if (roomId != null && roomId.length() > 0) request.put("roomId", roomId);
            request.put("maxPlayers", maxPlayers);
            JSONObject response = requestJson("/api/v1/multiplayer/rooms", request, token);
            return response != null && response.optInt("code", 0) == 1
                    ? response.optJSONObject("data") : null;
        } catch (Exception ignored) {
            return null;
        }
    }

    private static JSONObject requestJson(String path, JSONObject body, String bearer) throws Exception {
        String base = BuildConfig.STANDALONE_API_BASE_URL.trim().replaceAll("/+$", "");
        URL url = new URL(base + path);
        HttpURLConnection connection = (HttpURLConnection) url.openConnection();
        connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
        connection.setReadTimeout(READ_TIMEOUT_MS);
        connection.setRequestProperty("Accept", "application/json");
        connection.setRequestProperty("Cache-Control", "no-store");
        if (bearer != null && bearer.length() > 0) connection.setRequestProperty("Authorization", "Bearer " + bearer);
        if (body != null) {
            connection.setRequestMethod("POST");
            connection.setDoOutput(true);
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            byte[] bytes = body.toString().getBytes(Charset.forName("UTF-8"));
            connection.setFixedLengthStreamingMode(bytes.length);
            OutputStream output = connection.getOutputStream();
            try { output.write(bytes); } finally { output.close(); }
        } else {
            connection.setRequestMethod("GET");
        }
        try {
            int status = connection.getResponseCode();
            InputStream stream = status >= 200 && status < 400 ? connection.getInputStream() : connection.getErrorStream();
            if (stream == null) return null;
            BufferedReader reader = new BufferedReader(new InputStreamReader(stream, Charset.forName("UTF-8")));
            StringBuilder buffer = new StringBuilder();
            try {
                String line;
                while ((line = reader.readLine()) != null) buffer.append(line);
            } finally { reader.close(); }
            if (buffer.length() == 0) return null;
            return new JSONObject(buffer.toString());
        } finally {
            connection.disconnect();
        }
    }

    private static String humanMessage(String message, boolean register) {
        if ("username_already_registered".equals(message)) return "That username is already registered.";
        if ("invalid_username_or_password".equals(message)) return "Username or password is incorrect.";
        if (message != null && message.startsWith("username_must_be")) return "Username must be 3–24 letters, numbers, or underscores.";
        if (message != null && message.startsWith("password_must_be")) return "Password must be 8–128 characters.";
        if ("auth_secret_unconfigured".equals(message) || "storage_unavailable".equals(message)
                || "storage_command_failed".equals(message) || "persistent_storage_temporarily_unavailable".equals(message)) {
            return "Online service is not configured or storage is unavailable.";
        }
        if ("rate_limit_exceeded".equals(message)) return "Too many attempts. Try again later.";
        return register ? "Registration failed. Check the account service settings." : "Login failed. Check the account service settings.";
    }

    public static final class AuthResult {
        public final boolean success;
        public final String message;
        public final String username;
        public final String userId;
        public final String token;
        public final long expiresAt;
        public final int gcubes;

        private AuthResult(boolean success, String message, String username, String userId,
                           String token, long expiresAt, int gcubes) {
            this.success = success; this.message = message; this.username = username;
            this.userId = userId; this.token = token; this.expiresAt = expiresAt; this.gcubes = gcubes;
        }
        static AuthResult failure(String message) { return new AuthResult(false, message, "", "", "", 0L, -1); }
        static AuthResult success(JSONObject data) {
            return new AuthResult(true, "", data.optString("username", "Player"),
                    data.optString("userId", ""), data.optString("token", ""),
                    data.optLong("expiresAt", 0L), data.optInt("gcubes", 0));
        }
    }
}

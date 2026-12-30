package com.sandboxol.blockmango;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import android.util.Base64;

import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Locale;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

/**
 * Device-local SQLite accounts for standalone development builds.
 * Passwords are stored only as salted PBKDF2 hashes, never as plaintext.
 * These accounts do not sync across devices and are not online accounts.
 */
public final class LocalAccountStore {
    private static final String DB_NAME = "standalone_accounts.db";
    private static final int DB_VERSION = 1;
    private static final int SALT_BYTES = 16;
    private static final int HASH_BITS = 256;
    private static final int ITERATIONS = 120000;

    private LocalAccountStore() {}

    public static final class Result {
        public final boolean success;
        public final String message;
        public final String username;

        private Result(boolean success, String message, String username) {
            this.success = success;
            this.message = message;
            this.username = username;
        }

        static Result ok(String username) { return new Result(true, "OK", username); }
        static Result error(String message) { return new Result(false, message, null); }
    }

    private static final class Db extends SQLiteOpenHelper {
        Db(Context context) { super(context.getApplicationContext(), DB_NAME, null, DB_VERSION); }

        @Override public void onCreate(SQLiteDatabase db) {
            db.execSQL("CREATE TABLE accounts (" +
                    "id INTEGER PRIMARY KEY AUTOINCREMENT," +
                    "username TEXT NOT NULL," +
                    "username_key TEXT NOT NULL UNIQUE," +
                    "salt TEXT NOT NULL," +
                    "password_hash TEXT NOT NULL," +
                    "created_at INTEGER NOT NULL)");
        }

        @Override public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
            // Version 1 is the initial schema. Future migrations must preserve accounts.
        }
    }

    public static synchronized Result register(Context context, String username, char[] password) {
        if (context == null || password == null) return Result.error("Invalid input.");
        String name = username == null ? "" : username.trim();
        if (name.length() < 3 || name.length() > 24) {
            clear(password);
            return Result.error("Username must be 3–24 characters.");
        }
        if (!name.matches("[A-Za-z0-9_]+")) {
            clear(password);
            return Result.error("Use only letters, numbers, and underscore.");
        }
        if (password.length < 8 || password.length > 128) {
            clear(password);
            return Result.error("Password must be 8–128 characters.");
        }

        byte[] salt = new byte[SALT_BYTES];
        new SecureRandom().nextBytes(salt);
        final byte[] hash;
        try {
            hash = derive(password, salt);
        } catch (Exception error) {
            clear(password);
            return Result.error("Secure password hashing is unavailable.");
        } finally {
            clear(password);
        }

        Db helper = new Db(context);
        SQLiteDatabase db = null;
        try {
            db = helper.getWritableDatabase();
            ContentValues values = new ContentValues();
            values.put("username", name);
            values.put("username_key", name.toLowerCase(Locale.ROOT));
            values.put("salt", Base64.encodeToString(salt, Base64.NO_WRAP));
            values.put("password_hash", Base64.encodeToString(hash, Base64.NO_WRAP));
            values.put("created_at", System.currentTimeMillis());
            long id = db.insertWithOnConflict("accounts", null, values, SQLiteDatabase.CONFLICT_IGNORE);
            if (id == -1L) return Result.error("That username is already registered on this device.");
            return Result.ok(name);
        } catch (Exception error) {
            return Result.error("Could not save the local account: " + error.getClass().getSimpleName());
        } finally {
            if (db != null) db.close();
            helper.close();
        }
    }

    public static synchronized Result login(Context context, String username, char[] password) {
        if (context == null || password == null) return Result.error("Invalid input.");
        String name = username == null ? "" : username.trim();
        String key = name.toLowerCase(Locale.ROOT);
        Db helper = new Db(context);
        SQLiteDatabase db = null;
        Cursor cursor = null;
        try {
            db = helper.getReadableDatabase();
            cursor = db.query("accounts", new String[]{"username", "salt", "password_hash"},
                    "username_key = ?", new String[]{key}, null, null, null, "1");
            if (!cursor.moveToFirst()) {
                clear(password);
                return Result.error("Account not found. Register first.");
            }
            String savedName = cursor.getString(0);
            byte[] salt = Base64.decode(cursor.getString(1), Base64.NO_WRAP);
            byte[] expected = Base64.decode(cursor.getString(2), Base64.NO_WRAP);
            byte[] actual = derive(password, salt);
            boolean matches = MessageDigest.isEqual(expected, actual);
            clear(password);
            return matches ? Result.ok(savedName) : Result.error("Incorrect username or password.");
        } catch (Exception error) {
            clear(password);
            return Result.error("Could not verify the local account.");
        } finally {
            if (cursor != null) cursor.close();
            if (db != null) db.close();
            helper.close();
        }
    }

    public static String getRegisteredUsername(Context context) {
        if (context == null) return null;
        Db helper = new Db(context);
        SQLiteDatabase db = null;
        Cursor cursor = null;
        try {
            db = helper.getReadableDatabase();
            cursor = db.query("accounts", new String[]{"username"}, null, null, null, null, "id ASC", "1");
            return cursor.moveToFirst() ? cursor.getString(0) : null;
        } catch (Exception ignored) {
            return null;
        } finally {
            if (cursor != null) cursor.close();
            if (db != null) db.close();
            helper.close();
        }
    }

    public static boolean hasAccount(Context context) {
        return getRegisteredUsername(context) != null;
    }

    private static byte[] derive(char[] password, byte[] salt) throws Exception {
        PBEKeySpec spec = new PBEKeySpec(password, salt, ITERATIONS, HASH_BITS);
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
                    .generateSecret(spec).getEncoded();
        } finally {
            spec.clearPassword();
        }
    }

    private static void clear(char[] password) {
        if (password == null) return;
        for (int i = 0; i < password.length; i++) password[i] = '\0';
    }
}

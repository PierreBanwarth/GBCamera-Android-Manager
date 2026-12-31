package com.mraulio.gbcameramanager.backup;

import android.content.Context;
import android.content.SharedPreferences;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

public final class SettingsBackup {
    // "LiveCameraProfiles" holds the custom photo profiles (GBCP1 lines);
    // it joined the backup late (2026-12-31), so restore tolerates its
    // absence in backups made by older versions.
    private static final String[] FILES = {"Preferences", "LiveCamera", "LiveCameraProfiles",
            "capture_sessions", "samba_sync", "automatic_database_backup"};

    public static String export(Context context) throws IOException {
        JsonObject files = new JsonObject();
        for (String name : FILES) {
            JsonObject values = new JsonObject();
            for (Map.Entry<String, ?> entry : context.getSharedPreferences(name, Context.MODE_PRIVATE).getAll().entrySet()) {
                String key = entry.getKey();
                if ("password_encrypted".equals(key) || "export_tree_uri".equals(key)
                        || "db_backup_tree_uri".equals(key) || MediaBackup.DOWNLOAD_TREE.equals(key)) continue;
                Object value = entry.getValue();
                JsonObject item = new JsonObject();
                if (value instanceof String) {
                    item.addProperty("type", "string");
                    item.addProperty("value", (String) value);
                } else if (value instanceof Boolean) {
                    item.addProperty("type", "boolean");
                    item.addProperty("value", (Boolean) value);
                } else if (value instanceof Integer) {
                    item.addProperty("type", "int");
                    item.addProperty("value", (Integer) value);
                } else if (value instanceof Long) {
                    item.addProperty("type", "long");
                    item.addProperty("value", (Long) value);
                } else if (value instanceof Float) {
                    item.addProperty("type", "float");
                    item.addProperty("value", (Float) value);
                } else if (value instanceof Set<?>) {
                    item.addProperty("type", "set");
                    JsonArray array = new JsonArray();
                    for (Object element : (Set<?>) value) {
                        if (!(element instanceof String)) throw new IOException("Invalid preference set: " + key);
                        array.add((String) element);
                    }
                    item.add("value", array);
                } else {
                    throw new IOException("Unsupported preference value: " + key);
                }
                values.add(key, item);
            }
            files.add(name, values);
        }
        return new Gson().toJson(files);
    }

    public static void restore(Context context, String json) throws IOException {
        try {
            JsonObject files = JsonParser.parseString(json).getAsJsonObject();
            for (String name : FILES) {
                if (!files.has(name)) {
                    // Backups made before the profiles group existed.
                    if ("LiveCameraProfiles".equals(name)) continue;
                    throw new IOException("Missing settings group: " + name);
                }
                JsonObject values = files.getAsJsonObject(name);
                SharedPreferences preferences = context.getSharedPreferences(name, Context.MODE_PRIVATE);
                String password = preferences.getString("password_encrypted", null);
                String exportUri = preferences.getString("export_tree_uri", null);
                String backupUri = preferences.getString("db_backup_tree_uri", null);
                String downloadUri = preferences.getString(MediaBackup.DOWNLOAD_TREE, null);
                SharedPreferences.Editor editor = preferences.edit().clear();
                for (Map.Entry<String, JsonElement> entry : values.entrySet()) {
                    String key = entry.getKey();
                    if ("password_encrypted".equals(key) || "export_tree_uri".equals(key)
                            || "db_backup_tree_uri".equals(key) || MediaBackup.DOWNLOAD_TREE.equals(key)) continue;
                    JsonObject item = entry.getValue().getAsJsonObject();
                    JsonElement value = item.get("value");
                    switch (item.get("type").getAsString()) {
                        case "string": editor.putString(key, value.getAsString()); break;
                        case "boolean": editor.putBoolean(key, value.getAsBoolean()); break;
                        case "int": editor.putInt(key, value.getAsInt()); break;
                        case "long": editor.putLong(key, value.getAsLong()); break;
                        case "float": editor.putFloat(key, value.getAsFloat()); break;
                        case "set":
                            Set<String> set = new HashSet<>();
                            for (JsonElement element : value.getAsJsonArray()) set.add(element.getAsString());
                            editor.putStringSet(key, set);
                            break;
                        default: throw new IOException("Unsupported preference type: " + key);
                    }
                }
                if (password != null) editor.putString("password_encrypted", password);
                if (exportUri != null) editor.putString("export_tree_uri", exportUri);
                if (backupUri != null) editor.putString("db_backup_tree_uri", backupUri);
                if (downloadUri != null) editor.putString(MediaBackup.DOWNLOAD_TREE, downloadUri);
                if ("samba_sync".equals(name) && password == null) editor.putBoolean("enabled", false);
                if (!editor.commit()) throw new IOException("Unable to restore settings: " + name);
            }
        } catch (IllegalStateException | IllegalArgumentException | NullPointerException error) {
            throw new IOException("Invalid settings backup", error);
        }
    }

    private SettingsBackup() { }
}

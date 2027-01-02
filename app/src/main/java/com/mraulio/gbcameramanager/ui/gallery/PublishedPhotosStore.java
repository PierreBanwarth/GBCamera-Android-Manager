package com.mraulio.gbcameramanager.ui.gallery;

import android.content.Context;
import android.content.SharedPreferences;

import com.google.gson.Gson;
import com.google.gson.JsonSyntaxException;
import com.google.gson.annotations.SerializedName;
import com.google.gson.reflect.TypeToken;

import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.List;

/**
 * Local record of the photos this install published to the community
 * gallery: a JSON array in SharedPreferences
 * ("community_published_photos"), one entry per photo with the photo id,
 * title, voluntary display name, one-time delete token returned by the
 * collector, and the publish time. The delete token never leaves this
 * store (never logged, never sent anywhere except the DELETE endpoint).
 *
 * <p>The JSON (de)serialization is separated into pure static methods
 * (Gson — already an app dependency) so it is exercised by JVM unit
 * tests without Android.</p>
 */
public final class PublishedPhotosStore {

    private static final String PREFERENCES = "community";
    private static final String KEY_PUBLISHED_PHOTOS = "community_published_photos";
    private static final String KEY_DISPLAY_NAME = "community_display_name";

    private static final Gson gson = new Gson();
    private static final Type entryListType = new TypeToken<List<Entry>>() {
    }.getType();

    /** One published entry of this install: a multi-media post or a legacy photo. */
    public static final class Entry {
        /** The id is a multi-media post id (posts endpoint). */
        public static final String KIND_POST = "post";
        /** The id is a legacy photo id (original single-photo endpoint). */
        public static final String KIND_PHOTO = "photo";

        public String id;
        public String title;
        @SerializedName("display_name")
        public String displayName;
        @SerializedName("delete_token")
        public String deleteToken;
        /** "post" or "photo"; null on records written before posts existed. */
        public String kind;
        @SerializedName("published_at")
        public long publishedAt;

        public Entry(String id, String title, String displayName, String deleteToken, long publishedAt) {
            this(id, title, displayName, deleteToken, KIND_PHOTO, publishedAt);
        }

        public Entry(String id, String title, String displayName, String deleteToken,
                     String kind, long publishedAt) {
            this.id = id == null ? "" : id;
            this.title = title == null ? "" : title;
            this.displayName = displayName == null ? "" : displayName;
            this.deleteToken = deleteToken == null ? "" : deleteToken;
            this.kind = kind == null ? KIND_PHOTO : kind;
            this.publishedAt = publishedAt;
        }

        /** True when the id targets the posts endpoint (share/delete URLs). */
        public boolean isPost() {
            return KIND_POST.equals(kind);
        }
    }

    private PublishedPhotosStore() {
    }

    /** All photos published by this install, oldest first. */
    public static List<Entry> load(Context context) {
        return deserialize(preferences(context).getString(KEY_PUBLISHED_PHOTOS, null));
    }

    /** Adds (or replaces, same photo id) one published-photo record. */
    public static void add(Context context, Entry entry) {
        synchronized (PublishedPhotosStore.class) {
            List<Entry> entries = load(context);
            for (int i = 0; i < entries.size(); i++) {
                if (entries.get(i).id.equals(entry.id)) {
                    entries.set(i, entry);
                    save(context, entries);
                    return;
                }
            }
            entries.add(entry);
            save(context, entries);
        }
    }

    /** Forgets the record of one published photo (after a remote delete). */
    public static void remove(Context context, String photoId) {
        synchronized (PublishedPhotosStore.class) {
            List<Entry> entries = load(context);
            for (int i = 0; i < entries.size(); i++) {
                if (entries.get(i).id.equals(photoId)) {
                    entries.remove(i);
                    break;
                }
            }
            save(context, entries);
        }
    }

    /** Voluntary pseudo remembered between publishes (empty = anonymous). */
    public static String loadDisplayName(Context context) {
        return preferences(context).getString(KEY_DISPLAY_NAME, "");
    }

    /** Persists the voluntary pseudo when the user publishes, not per keystroke. */
    public static void saveDisplayName(Context context, String displayName) {
        preferences(context).edit()
                .putString(KEY_DISPLAY_NAME, displayName == null ? "" : displayName)
                .apply();
    }

    private static void save(Context context, List<Entry> entries) {
        preferences(context).edit()
                .putString(KEY_PUBLISHED_PHOTOS, serialize(entries))
                .apply();
    }

    private static SharedPreferences preferences(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE);
    }

    /** Pure: entries → JSON array string (JVM-testable). */
    public static String serialize(List<Entry> entries) {
        return gson.toJson(entries == null ? new ArrayList<Entry>() : entries, entryListType);
    }

    /** Pure: JSON array string → entries; null/empty/corrupt input → empty list (JVM-testable). */
    public static List<Entry> deserialize(String json) {
        if (json == null || json.trim().isEmpty()) {
            return new ArrayList<>();
        }
        try {
            List<Entry> entries = gson.fromJson(json, entryListType);
            return entries == null ? new ArrayList<>() : entries;
        } catch (JsonSyntaxException e) {
            return new ArrayList<>();
        }
    }
}

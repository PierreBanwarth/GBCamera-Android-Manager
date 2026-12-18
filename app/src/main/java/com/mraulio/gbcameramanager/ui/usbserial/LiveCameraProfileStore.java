package com.mraulio.gbcameramanager.ui.usbserial;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Persistent store for reusable live-camera photo profiles, kept in the
 * SharedPreferences file "LiveCameraProfiles".
 *
 * Contents:
 * - <b>Built-ins</b>: computed, not stored. This wave ships a single preset,
 *   {@link #BUILTIN_NEUTRAL_ID} ("Neutral"), which is
 *   {@link LiveCameraProfile#defaultProfile(String, String)} over the current
 *   palette. Artistic presets will come later from a calibration and are NOT
 *   invented here.
 * - <b>Customs</b>: user-saved profiles under "custom_&lt;id&gt;" keys,
 *   serialized with {@link LiveCameraProfile#encode()} and read back with
 *   {@link LiveCameraProfile#decode()} (strict: undecodable entries are
 *   skipped, never silently repaired).
 * - <b>Selection</b>: the "selected" key stores the id of the applied profile
 *   (builtin id or "custom_&lt;id&gt;"); null means "the user never picked one",
 *   which keeps the first launch on the existing, profile-less behaviour.
 *
 * The persistence seam is the {@link Backend} interface: SharedPreferences on
 * the device, a plain in-memory map in the pure JVM unit tests.
 */
public final class LiveCameraProfileStore {

    /** Id of the single built-in preset of this wave: the neutral factory defaults. */
    public static final String BUILTIN_NEUTRAL_ID = "builtin_neutral";
    /** Display name of the built-in Neutral preset. */
    public static final String BUILTIN_NEUTRAL_NAME = "Neutral";

    /** SharedPreferences file name holding the profiles and the selection. */
    public static final String PREFERENCES_NAME = "LiveCameraProfiles";

    static final String CUSTOM_KEY_PREFIX = "custom_";
    private static final String KEY_SELECTED = "selected";

    /**
     * Persistence seam: one string per key. Implemented over SharedPreferences
     * in the app; tests plug in a simple map.
     */
    public interface Backend {
        String read(String key);

        void write(String key, String value);

        void remove(String key);

        /** All stored values whose key starts with the prefix, in storage order. */
        Map<String, String> readAll(String prefix);
    }

    /** {@link Backend} over the "LiveCameraProfiles" SharedPreferences file. */
    public static final class SharedPreferencesBackend implements Backend {
        private final SharedPreferences preferences;

        public SharedPreferencesBackend(SharedPreferences preferences) {
            this.preferences = preferences;
        }

        @Override
        public String read(String key) {
            return preferences.getString(key, null);
        }

        @Override
        public void write(String key, String value) {
            preferences.edit().putString(key, value).apply();
        }

        @Override
        public void remove(String key) {
            preferences.edit().remove(key).apply();
        }

        @Override
        public Map<String, String> readAll(String prefix) {
            Map<String, String> out = new LinkedHashMap<>();
            for (Map.Entry<String, ?> entry : preferences.getAll().entrySet()) {
                if (entry.getKey().startsWith(prefix) && entry.getValue() instanceof String) {
                    out.put(entry.getKey(), (String) entry.getValue());
                }
            }
            return out;
        }
    }

    /** A saved custom profile together with the store id ("custom_&lt;id&gt;") that persists it. */
    public static final class CustomEntry {
        public final String id;
        public final LiveCameraProfile profile;

        CustomEntry(String id, LiveCameraProfile profile) {
            this.id = id;
            this.profile = profile;
        }
    }

    private final Backend backend;

    public LiveCameraProfileStore(Backend backend) {
        if (backend == null) {
            throw new IllegalArgumentException("Backend must not be null");
        }
        this.backend = backend;
    }

    /** Store over the app's "LiveCameraProfiles" SharedPreferences file. */
    public static LiveCameraProfileStore create(Context context) {
        return new LiveCameraProfileStore(new SharedPreferencesBackend(
                context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)));
    }

    /** Built-in preset ids in display order; only "Neutral" this wave. */
    public static List<String> builtinIds() {
        return Collections.singletonList(BUILTIN_NEUTRAL_ID);
    }

    /**
     * The built-in profile for the id: "Neutral" is the factory sensor defaults
     * over the given (current) palette. Unknown ids return null.
     */
    public LiveCameraProfile getBuiltin(String id, String currentPaletteId) {
        if (!BUILTIN_NEUTRAL_ID.equals(id)) {
            return null;
        }
        return LiveCameraProfile.defaultProfile(BUILTIN_NEUTRAL_NAME, currentPaletteId);
    }

    /** Saved custom profiles in creation order (id suffix order). Corrupt entries are skipped. */
    public List<CustomEntry> getCustoms() {
        Map<String, String> raw = backend.readAll(CUSTOM_KEY_PREFIX);
        List<String> ids = new ArrayList<>(raw.keySet());
        Collections.sort(ids);
        List<CustomEntry> out = new ArrayList<>(ids.size());
        for (String id : ids) {
            try {
                out.add(new CustomEntry(id, LiveCameraProfile.decode(raw.get(id))));
            } catch (IllegalArgumentException ignored) {
                // Undecodable entry (old format, partial write): the picker must
                // keep working; dropping the entry is the safe option.
            }
        }
        return out;
    }

    /** The custom profile for a "custom_&lt;id&gt;" id, or null when absent or undecodable. */
    public LiveCameraProfile getCustom(String id) {
        if (id == null || !id.startsWith(CUSTOM_KEY_PREFIX)) {
            return null;
        }
        String encoded = backend.read(id);
        if (encoded == null) {
            return null;
        }
        try {
            return LiveCameraProfile.decode(encoded);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /**
     * Persists the profile under a fresh "custom_&lt;id&gt;" key (round trip through
     * encode/decode) and returns the new id.
     */
    public String saveCustom(LiveCameraProfile profile) {
        String id = CUSTOM_KEY_PREFIX + nextCustomNumber();
        backend.write(id, profile.encode());
        return id;
    }

    /** Removes the custom profile for the id; other ids are ignored. */
    public void deleteCustom(String id) {
        if (id != null && id.startsWith(CUSTOM_KEY_PREFIX)) {
            backend.remove(id);
        }
    }

    /** Selected profile id (builtin or "custom_&lt;id&gt;"), or null when nothing was ever selected. */
    public String getSelectedId() {
        return backend.read(KEY_SELECTED);
    }

    public void setSelectedId(String id) {
        backend.write(KEY_SELECTED, id);
    }

    public void clearSelectedId() {
        backend.remove(KEY_SELECTED);
    }

    /**
     * Resolves the selected id to a profile: a custom first, then a builtin.
     * Null when nothing is selected or the selected profile no longer exists
     * (deleted custom, unknown id).
     */
    public LiveCameraProfile findSelectedProfile(String currentPaletteId) {
        String id = getSelectedId();
        if (id == null) {
            return null;
        }
        LiveCameraProfile custom = getCustom(id);
        return custom != null ? custom : getBuiltin(id, currentPaletteId);
    }

    /** Next free custom number: one above the highest stored suffix. */
    private long nextCustomNumber() {
        long max = 0;
        for (String key : backend.readAll(CUSTOM_KEY_PREFIX).keySet()) {
            try {
                max = Math.max(max, Long.parseLong(key.substring(CUSTOM_KEY_PREFIX.length())));
            } catch (NumberFormatException ignored) {
                // Non-numeric custom key (foreign data): skip it.
            }
        }
        return max + 1;
    }
}

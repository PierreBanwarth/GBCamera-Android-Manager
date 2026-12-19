package com.mraulio.gbcameramanager.ui.usbserial;

import android.content.Context;
import android.content.SharedPreferences;

import com.mraulio.gbcameramanager.R;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Persistent store for reusable live-camera photo profiles, kept in the
 * SharedPreferences file "LiveCameraProfiles".
 *
 * Contents:
 * - <b>Built-ins</b>: computed, not stored. Four scene presets:
 *   {@link #BUILTIN_NEUTRAL_ID} (factory sensor defaults, auto exposure on)
 *   and three presets calibrated on real photos by an internal harness
 *   ({@link #BUILTIN_INDOOR_ID}, {@link #BUILTIN_BRIGHT_ID},
 *   {@link #BUILTIN_DARK_ID}). The calibrated values are held as GBCP1
 *   encoded lines and decoded with {@link LiveCameraProfile#decode()}, which
 *   is the source of truth for the sensor field mapping. They keep the
 *   calibration's manual exposure (autoEnabled=false); the user can re-enable
 *   auto after applying. Like Neutral, every built-in is built over the
 *   current palette id, so applying one never changes the palette.
 * - <b>Customs</b>: user-saved profiles under "custom_&lt;id&gt;" keys,
 *   serialized with {@link LiveCameraProfile#encode()} and read back with
 *   {@link LiveCameraProfile#decode()} (strict: undecodable entries are
 *   skipped, never silently repaired).
 * - <b>Selection</b>: the "selected" key stores the id of the applied profile
 *   (builtin id or "custom_&lt;id&gt;"); null means "the user never picked one",
 *   which keeps the first launch on the existing, profile-less behaviour.
 *   Built-in ids are stable constants, so a persisted selection survives a
 *   language change (only the display name is localized).
 *
 * The persistence seam is the {@link Backend} interface: SharedPreferences on
 * the device, a plain in-memory map in the pure JVM unit tests. The display
 * names of the built-ins go through the {@link BuiltinNameResolver} seam:
 * localized strings from the Context in the app, plain strings in the tests.
 */
public final class LiveCameraProfileStore {

    /** Id of the built-in factory-defaults preset (auto exposure on). */
    public static final String BUILTIN_NEUTRAL_ID = "builtin_neutral";
    /** Id of the built-in preset calibrated for indoor scenes (manual exposure). */
    public static final String BUILTIN_INDOOR_ID = "builtin_indoor";
    /** Id of the built-in preset calibrated for bright scenes (manual exposure). */
    public static final String BUILTIN_BRIGHT_ID = "builtin_bright";
    /** Id of the built-in preset calibrated for dark scenes (manual exposure). */
    public static final String BUILTIN_DARK_ID = "builtin_dark";

    /**
     * English fallback display names, used when no resolver is provided
     * (pure JVM tests). In the app the names come from the localized
     * string resources through {@link #create(Context)}.
     */
    public static final String BUILTIN_NEUTRAL_NAME = "Neutral";
    public static final String BUILTIN_INDOOR_NAME = "Indoor";
    public static final String BUILTIN_BRIGHT_NAME = "Bright";
    public static final String BUILTIN_DARK_NAME = "Dark";

    /**
     * Calibrated preset values in the GBCP1 wire format: decoded with
     * {@link LiveCameraProfile#decode()} so the field mapping is guaranteed
     * by the same code path as the persisted customs. The palette id inside
     * the lines is a placeholder: built-ins follow the current palette.
     */
    private static final String CALIBRATED_INDOOR_GBCP1 =
            "GBCP1|interieur|60000|4|192|0|1|0|3|1|0|1|2|0|default|0|0|0|0";
    private static final String CALIBRATED_BRIGHT_GBCP1 =
            "GBCP1|lumineux|45008|4|192|0|1|0|3|1|0|1|5|0|default|0|0|0|0";
    private static final String CALIBRATED_DARK_GBCP1 =
            "GBCP1|sombre|180000|4|192|0|1|0|3|1|0|1|2|0|default|0|0|0|0";

    /** SharedPreferences file name holding the profiles and the selection. */
    public static final String PREFERENCES_NAME = "LiveCameraProfiles";

    static final String CUSTOM_KEY_PREFIX = "custom_";
    private static final String KEY_SELECTED = "selected";

    /**
     * Maps a built-in id to its localized display name. Returns null for
     * unknown ids. Lets the pure JVM tests check the id/name split without
     * an Android Context.
     */
    public interface BuiltinNameResolver {
        String displayName(String builtinId);
    }

    /** English fallback resolver, used when no resolver is provided. */
    private static final BuiltinNameResolver FALLBACK_NAME_RESOLVER = new BuiltinNameResolver() {
        @Override
        public String displayName(String builtinId) {
            if (BUILTIN_NEUTRAL_ID.equals(builtinId)) {
                return BUILTIN_NEUTRAL_NAME;
            }
            if (BUILTIN_INDOOR_ID.equals(builtinId)) {
                return BUILTIN_INDOOR_NAME;
            }
            if (BUILTIN_BRIGHT_ID.equals(builtinId)) {
                return BUILTIN_BRIGHT_NAME;
            }
            if (BUILTIN_DARK_ID.equals(builtinId)) {
                return BUILTIN_DARK_NAME;
            }
            return null;
        }
    };

    /** Resolver over the localized string resources of the given Context. */
    private static BuiltinNameResolver localizedNameResolver(final Context context) {
        return new BuiltinNameResolver() {
            @Override
            public String displayName(String builtinId) {
                if (BUILTIN_NEUTRAL_ID.equals(builtinId)) {
                    return context.getString(R.string.live_camera_profile_neutral);
                }
                if (BUILTIN_INDOOR_ID.equals(builtinId)) {
                    return context.getString(R.string.live_camera_profile_indoor);
                }
                if (BUILTIN_BRIGHT_ID.equals(builtinId)) {
                    return context.getString(R.string.live_camera_profile_bright);
                }
                if (BUILTIN_DARK_ID.equals(builtinId)) {
                    return context.getString(R.string.live_camera_profile_dark);
                }
                return null;
            }
        };
    }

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
    private final BuiltinNameResolver builtinNameResolver;

    /** Store with the English fallback built-in names (pure JVM tests). */
    public LiveCameraProfileStore(Backend backend) {
        this(backend, FALLBACK_NAME_RESOLVER);
    }

    /** Store with a custom built-in name resolver (localized names in the app). */
    public LiveCameraProfileStore(Backend backend, BuiltinNameResolver builtinNameResolver) {
        if (backend == null) {
            throw new IllegalArgumentException("Backend must not be null");
        }
        if (builtinNameResolver == null) {
            throw new IllegalArgumentException("BuiltinNameResolver must not be null");
        }
        this.backend = backend;
        this.builtinNameResolver = builtinNameResolver;
    }

    /** Store over the app's "LiveCameraProfiles" SharedPreferences file,
     * with the built-in names localized through the Context's resources. */
    public static LiveCameraProfileStore create(Context context) {
        return new LiveCameraProfileStore(new SharedPreferencesBackend(
                context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)),
                localizedNameResolver(context));
    }

    /** Built-in preset ids in display order: Neutral first, then the calibrated presets. */
    public static List<String> builtinIds() {
        return Collections.unmodifiableList(Arrays.asList(
                BUILTIN_NEUTRAL_ID, BUILTIN_INDOOR_ID, BUILTIN_BRIGHT_ID, BUILTIN_DARK_ID));
    }

    /** True when the id is one of the stable built-in ids (telemetry, selection). */
    public static boolean isBuiltinId(String id) {
        return BUILTIN_NEUTRAL_ID.equals(id) || BUILTIN_INDOOR_ID.equals(id)
                || BUILTIN_BRIGHT_ID.equals(id) || BUILTIN_DARK_ID.equals(id);
    }

    /** Localized display name of a built-in id, or null for unknown ids. */
    public String getBuiltinName(String id) {
        return builtinNameResolver.displayName(id);
    }

    /**
     * The built-in profile for the id: "Neutral" is the factory sensor defaults
     * over the given (current) palette; the calibrated presets decode their
     * GBCP1 source line and keep its sensor values, manual exposure and flags,
     * over the current palette. Unknown ids return null.
     */
    public LiveCameraProfile getBuiltin(String id, String currentPaletteId) {
        String name = builtinNameResolver.displayName(id);
        if (name == null) {
            return null;
        }
        if (BUILTIN_NEUTRAL_ID.equals(id)) {
            return LiveCameraProfile.defaultProfile(name, currentPaletteId);
        }
        String encoded = calibratedGbcp1(id);
        if (encoded == null) {
            return null;
        }
        return withNameAndPalette(LiveCameraProfile.decode(encoded), name, currentPaletteId);
    }

    /** The calibrated GBCP1 source line for the id, or null when unknown. */
    private static String calibratedGbcp1(String id) {
        if (BUILTIN_INDOOR_ID.equals(id)) {
            return CALIBRATED_INDOOR_GBCP1;
        }
        if (BUILTIN_BRIGHT_ID.equals(id)) {
            return CALIBRATED_BRIGHT_GBCP1;
        }
        if (BUILTIN_DARK_ID.equals(id)) {
            return CALIBRATED_DARK_GBCP1;
        }
        return null;
    }

    /** Same profile with a new display name and palette id (built-ins follow the current palette). */
    private static LiveCameraProfile withNameAndPalette(LiveCameraProfile source,
                                                        String name, String paletteId) {
        return new LiveCameraProfile(name,
                source.exposureMicroseconds, source.gainIndex, source.voltageOutMillivolts,
                source.edgeOperation, source.edgeExclusive, source.edgeRatioIndex,
                source.voltageReferenceIndex, source.zeroPointIndex, source.invertOutput,
                source.contrastLevel, source.ditherPattern, source.ditherHighLight,
                paletteId, source.effectModeOrdinal, source.effectStrength,
                source.autoEnabled, source.snap);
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

    /**
     * Updates an existing custom profile in place (same "custom_&lt;id&gt;" key,
     * same position in the creation order) — the profile manager's "Edit"
     * and "Rename" paths. Non-custom or absent ids are ignored.
     */
    public void updateCustom(String id, LiveCameraProfile profile) {
        if (id == null || !id.startsWith(CUSTOM_KEY_PREFIX) || backend.read(id) == null) {
            return;
        }
        backend.write(id, profile.encode());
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

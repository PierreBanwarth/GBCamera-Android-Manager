package com.mraulio.gbcameramanager.ui.usbserial;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Pure JVM tests for {@link LiveCameraProfileStore} through the in-memory
 * {@link LiveCameraProfileStore.Backend} seam: selection semantics (nothing
 * selected on a fresh store), the four built-in presets (stable ids, exact
 * calibrated values decoded from their GBCP1 source lines, localized names
 * through the resolver seam), custom round trips via encode()/decode(), id
 * allocation, deletion and corrupt-entry resilience.
 */
public class LiveCameraProfileStoreTest {

    /**
     * GBCP1 source lines of the calibrated presets (delivered by the internal
     * calibration harness): decoded by the test exactly like the store does,
     * they are the source of truth for the sensor field mapping.
     */
    private static final String CALIBRATED_INDOOR_GBCP1 =
            "GBCP1|interieur|60000|4|192|0|1|0|3|1|0|1|2|0|default|0|0|0|0";
    private static final String CALIBRATED_BRIGHT_GBCP1 =
            "GBCP1|lumineux|45008|4|192|0|1|0|3|1|0|1|5|0|default|0|0|0|0";
    private static final String CALIBRATED_DARK_GBCP1 =
            "GBCP1|sombre|180000|4|192|0|1|0|3|1|0|1|2|0|default|0|0|0|0";

    /** In-memory Backend: the JVM stand-in for SharedPreferences. */
    private static final class MemoryBackend implements LiveCameraProfileStore.Backend {
        final Map<String, String> values = new LinkedHashMap<>();

        @Override
        public String read(String key) {
            return values.get(key);
        }

        @Override
        public void write(String key, String value) {
            values.put(key, value);
        }

        @Override
        public void remove(String key) {
            values.remove(key);
        }

        @Override
        public Map<String, String> readAll(String prefix) {
            Map<String, String> out = new LinkedHashMap<>();
            for (Map.Entry<String, String> entry : values.entrySet()) {
                if (entry.getKey().startsWith(prefix)) {
                    out.put(entry.getKey(), entry.getValue());
                }
            }
            return out;
        }
    }

    private static LiveCameraProfile profile(String name) {
        return new LiveCameraProfile(name,
                512, 2, 320, 1, false, 3, 5, 2, true, 12, 4, false,
                "bw", 2, 60, true, true);
    }

    @Test
    public void freshStoreSelectsNothing() {
        LiveCameraProfileStore store = new LiveCameraProfileStore(new MemoryBackend());
        assertNull(store.getSelectedId());
        assertNull(store.findSelectedProfile("bw"));
        assertTrue(store.getCustoms().isEmpty());
    }

    @Test
    public void builtinsAreFourPresetsWithNeutralFirstAndStableIds() {
        assertEquals(Arrays.asList(
                LiveCameraProfileStore.BUILTIN_NEUTRAL_ID,
                LiveCameraProfileStore.BUILTIN_INDOOR_ID,
                LiveCameraProfileStore.BUILTIN_BRIGHT_ID,
                LiveCameraProfileStore.BUILTIN_DARK_ID), LiveCameraProfileStore.builtinIds());
        // Stable ids: telemetry and the persisted selection must never see
        // these strings change.
        assertEquals("builtin_neutral", LiveCameraProfileStore.BUILTIN_NEUTRAL_ID);
        assertEquals("builtin_indoor", LiveCameraProfileStore.BUILTIN_INDOOR_ID);
        assertEquals("builtin_bright", LiveCameraProfileStore.BUILTIN_BRIGHT_ID);
        assertEquals("builtin_dark", LiveCameraProfileStore.BUILTIN_DARK_ID);
        for (String id : LiveCameraProfileStore.builtinIds()) {
            assertTrue(LiveCameraProfileStore.isBuiltinId(id));
        }
        assertFalse(LiveCameraProfileStore.isBuiltinId("builtin_unknown"));
        assertFalse(LiveCameraProfileStore.isBuiltinId("custom_1"));
        assertFalse(LiveCameraProfileStore.isBuiltinId(null));
    }

    @Test
    public void neutralBuiltinIsFactoryAutoDefaultsOverCurrentPalette() {
        LiveCameraProfileStore store = new LiveCameraProfileStore(new MemoryBackend());
        assertEquals(LiveCameraProfile.defaultProfile("Neutral", "bw"),
                store.getBuiltin(LiveCameraProfileStore.BUILTIN_NEUTRAL_ID, "bw"));
        assertTrue(store.getBuiltin(LiveCameraProfileStore.BUILTIN_NEUTRAL_ID, "bw").autoEnabled);
        // The built-in follows the current palette id.
        assertEquals("custom-7",
                store.getBuiltin(LiveCameraProfileStore.BUILTIN_NEUTRAL_ID, "custom-7").paletteId);
        assertNull(store.getBuiltin("builtin_unknown", "bw"));
    }

    @Test
    public void calibratedBuiltinsDecodeTheirGbcp1SourceExactly() {
        LiveCameraProfileStore store = new LiveCameraProfileStore(new MemoryBackend());
        assertSameSource(store.getBuiltin(LiveCameraProfileStore.BUILTIN_INDOOR_ID, "bw"),
                LiveCameraProfile.decode(CALIBRATED_INDOOR_GBCP1), "bw");
        assertSameSource(store.getBuiltin(LiveCameraProfileStore.BUILTIN_BRIGHT_ID, "bw"),
                LiveCameraProfile.decode(CALIBRATED_BRIGHT_GBCP1), "bw");
        assertSameSource(store.getBuiltin(LiveCameraProfileStore.BUILTIN_DARK_ID, "bw"),
                LiveCameraProfile.decode(CALIBRATED_DARK_GBCP1), "bw");
    }

    /** Every field except the display name and the palette id matches the decoded source. */
    private static void assertSameSource(LiveCameraProfile builtin, LiveCameraProfile source,
                                         String paletteId) {
        assertEquals(source.exposureMicroseconds, builtin.exposureMicroseconds);
        assertEquals(source.gainIndex, builtin.gainIndex);
        assertEquals(source.voltageOutMillivolts, builtin.voltageOutMillivolts);
        assertEquals(source.edgeOperation, builtin.edgeOperation);
        assertEquals(source.edgeExclusive, builtin.edgeExclusive);
        assertEquals(source.edgeRatioIndex, builtin.edgeRatioIndex);
        assertEquals(source.voltageReferenceIndex, builtin.voltageReferenceIndex);
        assertEquals(source.zeroPointIndex, builtin.zeroPointIndex);
        assertEquals(source.invertOutput, builtin.invertOutput);
        assertEquals(source.contrastLevel, builtin.contrastLevel);
        assertEquals(source.ditherPattern, builtin.ditherPattern);
        assertEquals(source.ditherHighLight, builtin.ditherHighLight);
        assertEquals(source.effectModeOrdinal, builtin.effectModeOrdinal);
        assertEquals(source.effectStrength, builtin.effectStrength);
        assertEquals(source.snap, builtin.snap);
        assertEquals(source.autoEnabled, builtin.autoEnabled);
        // The calibration presets are manual exposure; the user can re-enable auto.
        assertFalse(source.autoEnabled);
        assertFalse(builtin.autoEnabled);
        // Like Neutral, built-ins follow the current palette (the "default"
        // palette inside the GBCP1 line is a placeholder).
        assertEquals(paletteId, builtin.paletteId);
    }

    @Test
    public void calibratedBuiltinsHoldTheCalibratedHeadlineValues() {
        LiveCameraProfileStore store = new LiveCameraProfileStore(new MemoryBackend());
        LiveCameraProfile indoor = store.getBuiltin(LiveCameraProfileStore.BUILTIN_INDOOR_ID, "bw");
        LiveCameraProfile bright = store.getBuiltin(LiveCameraProfileStore.BUILTIN_BRIGHT_ID, "bw");
        LiveCameraProfile dark = store.getBuiltin(LiveCameraProfileStore.BUILTIN_DARK_ID, "bw");
        assertEquals(60000, indoor.exposureMicroseconds);
        assertEquals(45008, bright.exposureMicroseconds);
        assertEquals(180000, dark.exposureMicroseconds);
        assertEquals(4, indoor.gainIndex);
        assertEquals(4, bright.gainIndex);
        assertEquals(4, dark.gainIndex);
        assertEquals(1, indoor.contrastLevel);
        assertEquals(1, bright.contrastLevel);
        assertEquals(1, dark.contrastLevel);
        assertEquals(2, indoor.ditherPattern);
        assertEquals(5, bright.ditherPattern);
        assertEquals(2, dark.ditherPattern);
        assertFalse(indoor.ditherHighLight);
        assertFalse(bright.ditherHighLight);
        assertFalse(dark.ditherHighLight);
    }

    /** Resolver standing in for a localized Context: the French strings. */
    private static final LiveCameraProfileStore.BuiltinNameResolver FRENCH_NAMES =
            id -> {
                if (LiveCameraProfileStore.BUILTIN_NEUTRAL_ID.equals(id)) {
                    return "Neutre";
                }
                if (LiveCameraProfileStore.BUILTIN_INDOOR_ID.equals(id)) {
                    return "Intérieur";
                }
                if (LiveCameraProfileStore.BUILTIN_BRIGHT_ID.equals(id)) {
                    return "Lumineux";
                }
                if (LiveCameraProfileStore.BUILTIN_DARK_ID.equals(id)) {
                    return "Sombre";
                }
                return null;
            };

    @Test
    public void builtinNamesComeFromTheResolverAndSelectionStaysById() {
        LiveCameraProfileStore french = new LiveCameraProfileStore(new MemoryBackend(), FRENCH_NAMES);
        assertEquals("Neutre", french.getBuiltinName(LiveCameraProfileStore.BUILTIN_NEUTRAL_ID));
        assertEquals("Intérieur",
                french.getBuiltin(LiveCameraProfileStore.BUILTIN_INDOOR_ID, "bw").name);
        assertEquals("Lumineux",
                french.getBuiltin(LiveCameraProfileStore.BUILTIN_BRIGHT_ID, "bw").name);
        assertEquals("Sombre",
                french.getBuiltin(LiveCameraProfileStore.BUILTIN_DARK_ID, "bw").name);
        assertNull(french.getBuiltinName("builtin_unknown"));

        // The selection persists by id, independent of the displayed language:
        // the same storage read through the English fallback resolver resolves
        // the same preset under the English name.
        MemoryBackend backend = new MemoryBackend();
        LiveCameraProfileStore frenchShared = new LiveCameraProfileStore(backend, FRENCH_NAMES);
        LiveCameraProfileStore english = new LiveCameraProfileStore(backend);
        frenchShared.setSelectedId(LiveCameraProfileStore.BUILTIN_DARK_ID);
        assertEquals(LiveCameraProfileStore.BUILTIN_DARK_ID, english.getSelectedId());
        LiveCameraProfile selectedFrench = frenchShared.findSelectedProfile("bw");
        assertNotNull(selectedFrench);
        assertEquals("Sombre", selectedFrench.name);
        LiveCameraProfile selectedEnglish = english.findSelectedProfile("bw");
        assertNotNull(selectedEnglish);
        assertEquals("Dark", selectedEnglish.name);
        assertEquals(selectedFrench.exposureMicroseconds, selectedEnglish.exposureMicroseconds);
    }

    @Test
    public void defaultBuiltinNamesAndProfilesAreNonNull() {
        LiveCameraProfileStore store = new LiveCameraProfileStore(new MemoryBackend());
        for (String id : LiveCameraProfileStore.builtinIds()) {
            assertNotNull(store.getBuiltinName(id));
            LiveCameraProfile profile = store.getBuiltin(id, "bw");
            assertNotNull(profile);
            assertNotNull(profile.name);
        }
        assertNull(store.getBuiltin(null, "bw"));
    }

    @Test
    public void saveCustomRoundTripsThroughEncodeDecode() {
        LiveCameraProfileStore store = new LiveCameraProfileStore(new MemoryBackend());
        LiveCameraProfile original = profile("Concert");
        String id = store.saveCustom(original);
        assertTrue(id.startsWith("custom_"));
        assertEquals("custom_1", id);
        List<LiveCameraProfileStore.CustomEntry> customs = store.getCustoms();
        assertEquals(1, customs.size());
        assertEquals(id, customs.get(0).id);
        assertEquals(original, customs.get(0).profile);
        assertEquals(original, store.getCustom(id));
    }

    @Test
    public void customIdsIncreaseInSaveOrder() {
        LiveCameraProfileStore store = new LiveCameraProfileStore(new MemoryBackend());
        store.saveCustom(profile("One"));
        store.saveCustom(profile("Two"));
        String third = store.saveCustom(profile("Three"));
        assertEquals("custom_3", third);
        List<LiveCameraProfileStore.CustomEntry> customs = store.getCustoms();
        assertEquals(3, customs.size());
        assertEquals("custom_1", customs.get(0).id);
        assertEquals("custom_2", customs.get(1).id);
        assertEquals("custom_3", customs.get(2).id);
        assertEquals("One", customs.get(0).profile.name);
        assertEquals("Two", customs.get(1).profile.name);
        assertEquals("Three", customs.get(2).profile.name);
    }

    @Test
    public void selectedIdPersistsAndResolvesToCustomThenBuiltin() {
        LiveCameraProfileStore store = new LiveCameraProfileStore(new MemoryBackend());
        LiveCameraProfile custom = profile("Night");
        String id = store.saveCustom(custom);
        store.setSelectedId(id);
        assertEquals(id, store.getSelectedId());
        assertEquals(custom, store.findSelectedProfile("bw"));

        store.setSelectedId(LiveCameraProfileStore.BUILTIN_NEUTRAL_ID);
        LiveCameraProfile neutral = store.findSelectedProfile("my-palette");
        assertEquals(LiveCameraProfileStore.BUILTIN_NEUTRAL_NAME, neutral.name);
        assertEquals("my-palette", neutral.paletteId);

        store.clearSelectedId();
        assertNull(store.getSelectedId());
        assertNull(store.findSelectedProfile("bw"));
    }

    @Test
    public void deleteCustomRemovesEntryAndDeselectsOnResolve() {
        LiveCameraProfileStore store = new LiveCameraProfileStore(new MemoryBackend());
        String id = store.saveCustom(profile("Temporary"));
        store.setSelectedId(id);
        store.deleteCustom(id);
        assertTrue(store.getCustoms().isEmpty());
        assertNull(store.getCustom(id));
        // The stale selection resolves to nothing, not to a builtin.
        assertNull(store.findSelectedProfile("bw"));
        // Deleting again, or with a non-custom id, is a harmless no-op.
        store.deleteCustom(id);
        store.deleteCustom(LiveCameraProfileStore.BUILTIN_NEUTRAL_ID);
        store.deleteCustom(null);
        assertTrue(store.getCustoms().isEmpty());
    }

    @Test
    public void undecodableEntriesAreSkippedNotFatal() {
        MemoryBackend backend = new MemoryBackend();
        LiveCameraProfileStore store = new LiveCameraProfileStore(backend);
        backend.values.put("custom_9", "not a profile");
        backend.values.put("custom_10", "GBCP1|broken|fields");
        assertTrue(store.getCustoms().isEmpty());
        assertNull(store.getCustom("custom_9"));
        store.setSelectedId("custom_9");
        assertNull(store.findSelectedProfile("bw"));
        // A new save reuses the numbering above the corrupt suffix.
        assertEquals("custom_11", store.saveCustom(profile("Fresh")));
        List<LiveCameraProfileStore.CustomEntry> customs = store.getCustoms();
        assertEquals(1, customs.size());
        assertEquals("Fresh", customs.get(0).profile.name);
    }

    @Test
    public void saveCustomKeepsEscapedNamesAndPaletteIds() {
        LiveCameraProfileStore store = new LiveCameraProfileStore(new MemoryBackend());
        LiveCameraProfile tricky = new LiveCameraProfile("Name|with\\pipes",
                512, 2, 320, 1, false, 3, 5, 2, true, 12, 4, false,
                "palette|id\\x", 2, 60, true, true);
        String id = store.saveCustom(tricky);
        assertEquals(tricky, store.getCustom(id));
        List<String> names = new ArrayList<>();
        for (LiveCameraProfileStore.CustomEntry entry : store.getCustoms()) {
            names.add(entry.profile.name);
        }
        assertEquals("Name|with\\pipes", names.get(0));
    }

    @Test
    public void updateCustomReplacesTheEntryInPlace() {
        LiveCameraProfileStore store = new LiveCameraProfileStore(new MemoryBackend());
        String first = store.saveCustom(profile("Old"));
        String second = store.saveCustom(profile("Keeper"));
        // Edit: same id, new values and name; the entry keeps its position.
        LiveCameraProfile edited = new LiveCameraProfile("Renamed",
                4096, 6, -992, 2, true, 7, 0, 0, true, 16, 9, true,
                "custom-1", 1, 25, false, true);
        store.updateCustom(first, edited);
        assertEquals(edited, store.getCustom(first));
        List<LiveCameraProfileStore.CustomEntry> customs = store.getCustoms();
        assertEquals(2, customs.size());
        assertEquals(first, customs.get(0).id);
        assertEquals("Renamed", customs.get(0).profile.name);
        assertEquals(second, customs.get(1).id);
        assertEquals("Keeper", customs.get(1).profile.name);
        // No fresh id was allocated: the numbering stays put.
        assertEquals("custom_3", store.saveCustom(profile("Third")));
    }

    @Test
    public void updateCustomIgnoresUnknownOrForeignIds() {
        LiveCameraProfileStore store = new LiveCameraProfileStore(new MemoryBackend());
        String id = store.saveCustom(profile("Only"));
        store.updateCustom("custom_99", profile("Ghost"));
        store.updateCustom(LiveCameraProfileStore.BUILTIN_NEUTRAL_ID, profile("Built-in"));
        store.updateCustom(null, profile("Null"));
        assertEquals(1, store.getCustoms().size());
        assertEquals("Only", store.getCustom(id).name);
    }
}

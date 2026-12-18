package com.mraulio.gbcameramanager.ui.usbserial;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Pure JVM tests for {@link LiveCameraProfileStore} through the in-memory
 * {@link LiveCameraProfileStore.Backend} seam: selection semantics (nothing
 * selected on a fresh store), the Neutral built-in, custom round trips via
 * encode()/decode(), id allocation, deletion and corrupt-entry resilience.
 */
public class LiveCameraProfileStoreTest {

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
    public void neutralBuiltinIsFactoryDefaultsOverCurrentPalette() {
        LiveCameraProfileStore store = new LiveCameraProfileStore(new MemoryBackend());
        List<String> builtins = LiveCameraProfileStore.builtinIds();
        assertEquals(1, builtins.size());
        assertEquals(LiveCameraProfileStore.BUILTIN_NEUTRAL_ID, builtins.get(0));
        assertEquals(LiveCameraProfile.defaultProfile("Neutral", "bw"),
                store.getBuiltin(builtins.get(0), "bw"));
        // The built-in follows the current palette id.
        assertEquals("custom-7",
                store.getBuiltin(LiveCameraProfileStore.BUILTIN_NEUTRAL_ID, "custom-7").paletteId);
        assertNull(store.getBuiltin("builtin_unknown", "bw"));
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
}

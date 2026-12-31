package com.mraulio.gbcameramanager.ui.profiles;

import static org.junit.Assert.assertEquals;

import com.mraulio.gbcameramanager.ui.usbserial.LiveCameraProfile;

import org.junit.Test;

import java.util.Map;

public class ProfileSettingsTelemetryTest {
    private static LiveCameraProfile profile(
            String name, int exposureUs, int gain, int voltageMv, boolean auto, boolean snap) {
        return new LiveCameraProfile(name,
                exposureUs, gain, voltageMv,
                /* edgeOperation */ 2, /* edgeExclusive */ true, /* edgeRatioIndex */ 3,
                /* voltageReferenceIndex */ 4, /* zeroPointIndex */ 1, /* invertOutput */ true,
                /* contrastLevel */ 7, /* ditherPattern */ 5, /* ditherHighLight */ false,
                /* paletteId */ "custom-pal", /* effectModeOrdinal */ 2,
                /* effectStrength */ 40, auto, snap);
    }

    @Test
    public void settingsFieldsCarryEverySensorField() {
        Map<String, Object> fields = ProfileManagerFragment.profileSettingsFields(
                profile("Test profile", 45000, 9, 320, true, false));
        assertEquals(17, fields.size());
        assertEquals(45000, fields.get("exposure_us"));
        assertEquals(9, fields.get("gain_index"));
        assertEquals(320, fields.get("voltage_out_mv"));
        assertEquals(2, fields.get("edge_op"));
        assertEquals(Boolean.TRUE, fields.get("edge_exclusive"));
        assertEquals(3, fields.get("edge_ratio"));
        assertEquals(4, fields.get("voltage_ref"));
        assertEquals(1, fields.get("zero_point"));
        assertEquals(Boolean.TRUE, fields.get("invert_output"));
        assertEquals(7, fields.get("contrast"));
        assertEquals(5, fields.get("dither"));
        assertEquals(Boolean.FALSE, fields.get("dither_highlight"));
        assertEquals("custom-pal", fields.get("palette_id"));
        assertEquals(2, fields.get("effect_mode"));
        assertEquals(40, fields.get("effect_strength"));
        assertEquals(Boolean.TRUE, fields.get("auto"));
        assertEquals(Boolean.FALSE, fields.get("snap"));
    }

    @Test
    public void settingsFieldsCarryBoundValues() {
        Map<String, Object> fields = ProfileManagerFragment.profileSettingsFields(
                profile("Edge values", 256, 0, -992, false, true));
        assertEquals(256, fields.get("exposure_us"));
        assertEquals("custom-pal", fields.get("palette_id"));
        assertEquals(0, fields.get("gain_index"));
        assertEquals(-992, fields.get("voltage_out_mv"));
        assertEquals(Boolean.FALSE, fields.get("auto"));
        assertEquals(Boolean.TRUE, fields.get("snap"));
    }
}

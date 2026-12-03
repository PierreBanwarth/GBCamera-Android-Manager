package com.mraulio.gbcameramanager.gbxcart;

import static org.junit.Assert.*;

import org.junit.Test;

public class LivePaletteTest {
    @Test
    public void paletteOwnsItsColorSnapshot() {
        int[] source = {1, 2, 3, 4};
        GBxCartCommands.LivePalette palette = new GBxCartCommands.LivePalette("test", source);
        source[0] = 9;
        int[] returned = palette.getColors();
        returned[1] = 9;
        assertArrayEquals(new int[]{1, 2, 3, 4}, palette.getColors());
        assertEquals("test", palette.id);
    }

    @Test(expected = IllegalArgumentException.class)
    public void paletteMustHaveFourColors() {
        new GBxCartCommands.LivePalette("test", new int[]{1, 2, 3});
    }
}

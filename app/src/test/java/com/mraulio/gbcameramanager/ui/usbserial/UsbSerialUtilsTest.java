package com.mraulio.gbcameramanager.ui.usbserial;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.mraulio.gbcameramanager.utils.StaticValues;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.Arrays;

public class UsbSerialUtilsTest {
    private static final int[] MAGIC_POSITIONS = {0x10D2, 0x11AB, 0x11D0, 0x11F5, 0x2FB1};
    private boolean previousMagicCheck;

    @Before
    public void rememberMagicSetting() {
        previousMagicCheck = StaticValues.magicCheck;
        StaticValues.magicCheck = true;
    }

    @After
    public void restoreMagicSetting() {
        StaticValues.magicCheck = previousMagicCheck;
    }

    @Test
    public void acceptsPhotoSignaturesWithTransportD7Set() {
        byte[] save = validSave();
        for (int position : MAGIC_POSITIONS) {
            for (int index = 0; index < 5; index++) {
                save[position + index] |= (byte) 0x80;
            }
        }
        assertTrue(UsbSerialUtils.magicIsReal(save));
        assertTrue(UsbSerialUtils.magicHasTransportD7Set(save));
    }

    @Test
    public void rejectsInvalidMagicSignature() {
        byte[] save = validSave();
        save[MAGIC_POSITIONS[2]] = 'B';
        assertFalse(UsbSerialUtils.magicIsReal(save));
        assertFalse(UsbSerialUtils.hasPhotoRollMagic(save));
    }

    @Test
    public void photoRollUsesImageSlotMarker() {
        byte[] save = new byte[128 * 1024];
        byte[] magic = {'M', 'a', 'g', 'i', 'c'};
        System.arraycopy(magic, 0, save, MAGIC_POSITIONS[0], magic.length);
        assertFalse(UsbSerialUtils.hasPhotoRollMagic(save));
        System.arraycopy(magic, 0, save, MAGIC_POSITIONS[2], magic.length);
        assertTrue(UsbSerialUtils.hasPhotoRollMagic(save));
        for (int i = 0; i < magic.length; i++) {
            save[MAGIC_POSITIONS[2] + i] |= (byte) 0x80;
        }
        assertTrue(UsbSerialUtils.hasPhotoRollMagic(save));
        assertFalse(UsbSerialUtils.hasPhotoRollMagic(new byte[0x11D0]));
    }

    @Test
    public void detectsEachOfSevenFlashSlotsAtPhotoOffsets() {
        int rollSize = 128 * 1024;
        byte[] rom = new byte[8 * rollSize];
        byte[] magic = {'M', 'a', 'g', 'i', 'c'};
        for (int slot = 1; slot <= 7; slot++) {
            System.arraycopy(magic, 0, rom, slot * rollSize + 0x11D0, magic.length);
        }
        for (int slot = 1; slot <= 7; slot++) {
            assertTrue(UsbSerialUtils.hasPhotoRollMagic(
                    Arrays.copyOfRange(rom, slot * rollSize, (slot + 1) * rollSize)));
        }
    }

    @Test
    public void plainMagicDoesNotEnableD7ImageRepair() {
        assertFalse(UsbSerialUtils.magicHasTransportD7Set(validSave()));
    }

    private static byte[] validSave() {
        byte[] save = new byte[128 * 1024];
        byte[] magic = {'M', 'a', 'g', 'i', 'c'};
        for (int position : MAGIC_POSITIONS) {
            System.arraycopy(magic, 0, save, position, magic.length);
        }
        return save;
    }
}

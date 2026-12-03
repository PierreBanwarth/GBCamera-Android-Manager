package com.mraulio.gbcameramanager.ui.usbserial;

import static com.mraulio.gbcameramanager.utils.StaticValues.magicCheck;

import java.io.File;

public class UsbSerialUtils {
    private static final int[] MAGIC_START_POSITIONS = {0x10D2, 0x11AB, 0x11D0, 0x11F5, 0x2FB1};
    private static final byte[] MAGIC_PATTERN = {(byte) 0x4D, (byte) 0x61, (byte) 0x67, (byte) 0x69, (byte) 0x63};

    /**
     * Method to check for Magic bytes, or no FF bytes if magicCheck is false
     *
     * @param bytes the bytes of the save file
     * @return true if Magic or not FF bytes
     */
    public static boolean magicIsReal(byte[] bytes) {
        //Could add more places to check for magic. First 4 occurrences: 0x10D2, 0x11AB, 0x11D0,0x11F5,
        if (bytes == null || bytes.length < MAGIC_START_POSITIONS[MAGIC_START_POSITIONS.length - 1]
                + MAGIC_PATTERN.length) {
            return false;
        }

        if (magicCheck) {
            for (int position : MAGIC_START_POSITIONS) {
                for (int i = 0; i < MAGIC_PATTERN.length; i++) {
                    if ((bytes[position + i] & 0x7F) != MAGIC_PATTERN[i]) {
                        return false;
                    }
                }
            }
            return true;//The Magic bytes exist
        }

        //I do a FF check just in case magic is not checked and the save part is empty
        for (int i = MAGIC_START_POSITIONS[0]; i < MAGIC_START_POSITIONS[0] + MAGIC_PATTERN.length; i++) {
            if (bytes[i] == (byte) 0xFF) {
                return false;
            }
        }
        return true;//Save has data (Maybe no Magic)
    }

    public static boolean hasPhotoRollMagic(byte[] bytes) {
        // Photo! identifies a flash slot using the marker following its image-slot table.
        int position = 0x11D0;
        if (bytes == null || bytes.length < position + MAGIC_PATTERN.length) {
            return false;
        }
        for (int i = 0; i < MAGIC_PATTERN.length; i++) {
            if ((bytes[position + i] & 0x7F) != MAGIC_PATTERN[i]) {
                return false;
            }
        }
        return true;
    }

    public static boolean magicHasTransportD7Set(byte[] bytes) {
        if (bytes == null) {
            return false;
        }
        for (int position : MAGIC_START_POSITIONS) {
            if (position + MAGIC_PATTERN.length > bytes.length) {
                return false;
            }
            for (int index = 0; index < MAGIC_PATTERN.length; index++) {
                if ((bytes[position + index] & 0x80) == 0) {
                    return false;
                }
            }
        }
        return true;
    }

    public static boolean deleteFolderRecursive(File folder) {
        if (folder.isDirectory()) {
            File[] files = folder.listFiles();
            if (files != null) {
                for (File file : files) {
                    if (file.isDirectory()) {
                        deleteFolderRecursive(file);
                    } else {
                        file.delete();
                    }
                }
            }
        }
        return folder.delete();
    }

}

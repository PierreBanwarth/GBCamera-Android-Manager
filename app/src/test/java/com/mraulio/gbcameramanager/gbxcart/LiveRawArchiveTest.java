package com.mraulio.gbcameramanager.gbxcart;

import static org.junit.Assert.*;

import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Arrays;

public class LiveRawArchiveTest {
    @Test
    public void preservesFramesTimestampsDurationAndEffect() throws Exception {
        byte[] first = new byte[3584];
        byte[] second = new byte[3584];
        Arrays.fill(second, (byte) 0xa5);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (LiveRawArchive.Writer writer = new LiveRawArchive.Writer(out, new LiveEffect(LiveEffect.Mode.TRAIL, 73))) {
            writer.addFrame(0, first);
            writer.addFrame(200_123, second);
            writer.finish(350_000);
        }
        try (LiveRawArchive.Reader reader = new LiveRawArchive.Reader(new ByteArrayInputStream(out.toByteArray()))) {
            byte[] frame = new byte[3584];
            assertEquals(LiveEffect.Mode.TRAIL, reader.effect.mode);
            assertEquals(73, reader.effect.strength);
            assertEquals(0, reader.readFrame(frame));
            assertArrayEquals(first, frame);
            assertEquals(200_123, reader.readFrame(frame));
            assertArrayEquals(second, frame);
            assertEquals(-1, reader.readFrame(frame));
            assertEquals(350_000, reader.getDurationUs());
        }
    }

    @Test
    public void rejectsTruncatedAndOutOfOrderArchives() throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (LiveRawArchive.Writer writer = new LiveRawArchive.Writer(out, new LiveEffect(LiveEffect.Mode.NONE, 50))) {
            assertThrows(IllegalArgumentException.class, () -> writer.addFrame(10, new byte[3584]));
            writer.addFrame(0, new byte[3584]);
            writer.addFrame(10, new byte[3584]);
            assertThrows(IllegalArgumentException.class, () -> writer.addFrame(9, new byte[3584]));
        }
        try (LiveRawArchive.Reader reader = new LiveRawArchive.Reader(new ByteArrayInputStream(out.toByteArray()))) {
            assertEquals(0, reader.readFrame(new byte[3584]));
            assertEquals(10, reader.readFrame(new byte[3584]));
            assertThrows(IOException.class, () -> reader.readFrame(new byte[3584]));
        }
    }
}

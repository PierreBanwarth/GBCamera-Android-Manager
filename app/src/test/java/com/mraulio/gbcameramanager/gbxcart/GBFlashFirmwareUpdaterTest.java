package com.mraulio.gbcameramanager.gbxcart;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

public class GBFlashFirmwareUpdaterTest {

    @Test
    public void crc16MatchesBootloaderReferenceVector() {
        // Reference: FlashGBX hw_GBFlash.FirmwareUpdater.CRC16(b"123456789") == 0x4B37
        assertEquals(0x4B37, GBFlashFirmwareUpdater.crc16("123456789".getBytes()));
    }

    @Test
    public void crc16OfEmptyInputIsInitialValue() {
        assertEquals(0xFFFF, GBFlashFirmwareUpdater.crc16(new byte[0]));
    }

    @Test
    public void packPacketLaysOutBootloaderFraming() {
        byte[] packet = GBFlashFirmwareUpdater.packPacket(1, 0x21, new byte[0]);
        // 11-byte header + 4-byte outro = 15, padded to even with 0x00
        assertEquals(16, packet.length);
        ByteBuffer bb = ByteBuffer.wrap(packet).order(ByteOrder.BIG_ENDIAN);
        assertEquals(0x48484A4A, bb.getInt()); // intro "HHJJ"
        assertEquals(0, bb.get());              // sender
        assertEquals(1, bb.getShort() & 0xFFFF); // seq
        assertEquals(0x21, bb.getShort() & 0xFFFF); // command
        assertEquals(0, bb.getShort() & 0xFFFF); // payload_len
        assertEquals(0x4A4A4848, bb.getInt()); // outro "JJHH"
        assertEquals(0, bb.get());              // even padding
    }

    @Test
    public void packPacketKeepsPayloadAndSkipsPaddingWhenEven() {
        byte[] payload = {0x01, 0x02, 0x03};
        byte[] packet = GBFlashFirmwareUpdater.packPacket(0x1234, 0x24, payload);
        assertEquals(11 + 3 + 4, packet.length); // already even, no pad
        ByteBuffer bb = ByteBuffer.wrap(packet).order(ByteOrder.BIG_ENDIAN);
        bb.getInt();
        bb.get();
        assertEquals(0x1234, bb.getShort() & 0xFFFF);
        assertEquals(0x24, bb.getShort() & 0xFFFF);
        assertEquals(3, bb.getShort() & 0xFFFF);
        byte[] readPayload = new byte[3];
        bb.get(readPayload);
        assertArrayEquals(payload, readPayload);
        assertEquals(0x4A4A4848, bb.getInt());
    }

    @Test
    public void pagePayloadIsIndexLengthDataCrc() {
        // Bootloader page payload layout (hw_GBFlash): >H index + >H len + data + >H crc16(data)
        byte[] chunk = {0x10, 0x20, 0x30, 0x40};
        ByteBuffer payload = ByteBuffer.allocate(4 + chunk.length + 2).order(ByteOrder.BIG_ENDIAN);
        payload.putShort((short) 7);           // packet index
        payload.putShort((short) chunk.length);
        payload.put(chunk);
        payload.putShort((short) GBFlashFirmwareUpdater.crc16(chunk));
        ByteBuffer bb = ByteBuffer.wrap(payload.array()).order(ByteOrder.BIG_ENDIAN);
        assertEquals(7, bb.getShort() & 0xFFFF);
        assertEquals(chunk.length, bb.getShort() & 0xFFFF);
        byte[] readChunk = new byte[chunk.length];
        bb.get(readChunk);
        assertArrayEquals(chunk, readChunk);
        assertEquals(GBFlashFirmwareUpdater.crc16(chunk), bb.getShort() & 0xFFFF);
    }
}

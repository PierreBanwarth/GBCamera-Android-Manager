package com.mraulio.gbcameramanager.gbxcart;

import java.io.IOException;

/**
 * Host side of the GBxCart RW L16 UART ACK-window transport (FlashGBX GBxCartSerial):
 * the reader streams at most {@link #WINDOW_SIZE} bytes, then waits for the raw
 * {@code FF 06 <sequence>} acknowledgement before sending the next window.
 */
final class GbxRwAckState {
    static final int WINDOW_SIZE = 64;
    private boolean supported;
    private boolean enabled;
    private int received;
    private int sequence;

    synchronized boolean isEnabled() {
        return enabled;
    }

    synchronized int readLimit(int requested) {
        return Math.min(requested, WINDOW_SIZE - received);
    }

    synchronized int recordRead(int length) throws IOException {
        received += length;
        if (received > WINDOW_SIZE) {
            throw new IOException("GBxCart RW ACK read window exceeded");
        }
        if (received != WINDOW_SIZE) return -1;
        int current = sequence;
        received = 0;
        sequence = (sequence + 1) & 0xFF;
        return current;
    }

    synchronized void reset() {
        received = 0;
        sequence = 0;
    }

    synchronized void setSupported(boolean value) {
        supported = value;
    }

    synchronized boolean isSupported() {
        return supported;
    }

    synchronized void setEnabled(boolean value) {
        enabled = value;
        reset();
    }
}

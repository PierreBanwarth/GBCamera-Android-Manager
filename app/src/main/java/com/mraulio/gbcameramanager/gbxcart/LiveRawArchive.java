package com.mraulio.gbcameramanager.gbxcart;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.Closeable;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/**
 * Streaming archive of sensor captures, with times relative to the first video frame.
 * The explicit footer prevents a truncated recording from looking complete.
 */
final class LiveRawArchive {
    private static final int MAGIC = 0x47424352;
    private static final int VERSION = 1;
    private static final int FRAME_SIZE = 16 * 14 * 16;
    private static final int FRAME = 1;
    private static final int END = 2;

    private LiveRawArchive() {}

    static final class Writer implements Closeable {
        private final DataOutputStream output;
        private long lastTimeUs = -1;
        private boolean finished;

        Writer(OutputStream stream, LiveEffect effect) throws IOException {
            if (effect == null) throw new IllegalArgumentException("Effect is required");
            output = new DataOutputStream(new BufferedOutputStream(stream));
            output.writeInt(MAGIC);
            output.writeInt(VERSION);
            output.writeUTF(effect.mode.name());
            output.writeInt(effect.strength);
            output.writeInt(FRAME_SIZE);
        }

        void addFrame(long timeUs, byte[] frame) throws IOException {
            if (finished) throw new IllegalStateException("Archive already finished");
            if (timeUs < 0 || timeUs < lastTimeUs || (lastTimeUs < 0 && timeUs != 0)
                    || frame == null || frame.length != FRAME_SIZE) {
                throw new IllegalArgumentException("Invalid raw frame or timestamp");
            }
            output.writeByte(FRAME);
            output.writeLong(timeUs);
            output.write(frame);
            lastTimeUs = timeUs;
        }

        void finish(long durationUs) throws IOException {
            if (finished) throw new IllegalStateException("Archive already finished");
            if (lastTimeUs < 0 || durationUs <= lastTimeUs) {
                throw new IllegalArgumentException("Invalid archive duration");
            }
            output.writeByte(END);
            output.writeLong(durationUs);
            output.flush();
            finished = true;
        }

        @Override public void close() throws IOException {
            output.close();
        }
    }

    static final class Reader implements Closeable {
        private final DataInputStream input;
        final LiveEffect effect;
        private long lastTimeUs = -1;
        private long durationUs = -1;

        Reader(InputStream stream) throws IOException {
            input = new DataInputStream(new BufferedInputStream(stream));
            if (input.readInt() != MAGIC || input.readInt() != VERSION) {
                throw new IOException("Unsupported raw video archive");
            }
            String mode = input.readUTF();
            int strength = input.readInt();
            if (input.readInt() != FRAME_SIZE || strength < 0 || strength > 100) {
                throw new IOException("Invalid raw video archive header");
            }
            LiveEffect.Mode parsedMode;
            try {
                parsedMode = LiveEffect.Mode.valueOf(mode);
            } catch (IllegalArgumentException e) {
                throw new IOException("Unknown raw video effect", e);
            }
            effect = new LiveEffect(parsedMode, strength);
        }

        long readFrame(byte[] frame) throws IOException {
            if (frame == null || frame.length != FRAME_SIZE) throw new IllegalArgumentException("Invalid frame buffer");
            if (durationUs >= 0) return -1;
            int marker = input.read();
            if (marker == -1) throw new EOFException("Raw video archive is incomplete");
            if (marker == END) {
                durationUs = input.readLong();
                if (lastTimeUs < 0 || durationUs <= lastTimeUs || input.read() != -1) {
                    throw new IOException("Invalid raw video archive footer");
                }
                return -1;
            }
            if (marker != FRAME) throw new IOException("Invalid raw video archive record");
            long timeUs = input.readLong();
            if (timeUs < 0 || timeUs < lastTimeUs || (lastTimeUs < 0 && timeUs != 0)) {
                throw new IOException("Invalid raw frame timestamp");
            }
            input.readFully(frame);
            lastTimeUs = timeUs;
            return timeUs;
        }

        long getDurationUs() {
            if (durationUs < 0) throw new IllegalStateException("Archive has not been fully read");
            return durationUs;
        }

        @Override public void close() throws IOException {
            input.close();
        }
    }
}

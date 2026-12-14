package com.mraulio.gbcameramanager.gbxcart;

import android.graphics.Bitmap;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaCodecList;
import android.media.MediaFormat;
import android.media.MediaMuxer;
import android.os.SystemClock;
import android.util.Log;

import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;

/** Encodes every supplied live frame with its capture timestamp. */
public final class LiveVideoEncoder implements AutoCloseable {
    private static final String MIME_TYPE = "video/avc";
    private static final long TIMEOUT_US = 10_000;
    private static final long TIMEOUT_MS = 10_000;
    // Even integer scales keep each source pixel on whole 2x2 chroma blocks, so edges stay hard.
    private static final int[] SCALES = {4, 2, 1};
    private final int width;
    private final int height;
    private final int scale;
    private final int outWidth;
    private final int outHeight;
    private final int colorFormat;
    private final MediaCodec codec;
    private final MediaMuxer muxer;
    private final MediaCodec.BufferInfo bufferInfo = new MediaCodec.BufferInfo();
    private final int[] pixels;
    private final int declaredFrameRate;
    private int track = -1;
    private boolean muxerStarted;
    private boolean codecStarted;
    private boolean finished;
    private long firstTimestampUs = -1;
    private long lastPresentationUs = -1;
    private long lastSyncPresentationUs = -1;
    private int frameCount;

    public LiveVideoEncoder(File output, int width, int height) throws IOException {
        this(output, width, height, 0);
    }

    /**
     * @param measuredFpsHint capture frame rate measured by the live loop; hardware encoders
     *                        schedule their keyframes every declaredFps x I_FRAME_INTERVAL frames,
     *                        so a declared rate far above the real one stretches the GOP (a
     *                        declared 15 fps with a real 4 fps gave one keyframe every ~4 s and
     *                        made flat palette colors boil between keyframes).
     */
    public LiveVideoEncoder(File output, int width, int height, double measuredFpsHint) throws IOException {
        if (width <= 0 || height <= 0 || (width & 1) != 0 || (height & 1) != 0) {
            throw new IllegalArgumentException("Video dimensions must be positive and even");
        }
        this.width = width;
        this.height = height;
        this.declaredFrameRate = Math.max(1, (int) Math.round(
                measuredFpsHint > 0 ? Math.min(measuredFpsHint, 30) : 4));
        pixels = new int[width * height];
        MediaCodecInfo selected = null;
        int selectedColor = 0;
        int selectedScale = 1;
        MediaCodecInfo[] codecs = new MediaCodecList(MediaCodecList.REGULAR_CODECS).getCodecInfos();
        search:
        for (int candidate : SCALES) {
            for (MediaCodecInfo info : codecs) {
                if (!info.isEncoder()) continue;
                for (String type : info.getSupportedTypes()) {
                    if (!MIME_TYPE.equalsIgnoreCase(type)) continue;
                    MediaCodecInfo.CodecCapabilities capabilities = info.getCapabilitiesForType(type);
                    if (!capabilities.getVideoCapabilities().isSizeSupported(width * candidate, height * candidate)) {
                        continue;
                    }
                    for (int color : capabilities.colorFormats) {
                        if (color == MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Planar
                                || color == MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar) {
                            selected = info;
                            selectedColor = color;
                            selectedScale = candidate;
                            break search;
                        }
                    }
                }
            }
        }
        if (selected == null) throw new IOException("No compatible H.264 encoder for " + width + "x" + height);
        colorFormat = selectedColor;
        scale = selectedScale;
        outWidth = width * scale;
        outHeight = height * scale;
        MediaCodec createdCodec = MediaCodec.createByCodecName(selected.getName());
        MediaMuxer createdMuxer = null;
        try {
            MediaFormat format = MediaFormat.createVideoFormat(MIME_TYPE, outWidth, outHeight);
            format.setInteger(MediaFormat.KEY_COLOR_FORMAT, colorFormat);
            // High rate: sharp pixel-art edges are costly for H.264 and every frame must stay clean.
            format.setInteger(MediaFormat.KEY_BIT_RATE, Math.max(500_000, Math.min(20_000_000, outWidth * outHeight * 30)));
            format.setInteger(MediaFormat.KEY_COLOR_STANDARD, MediaFormat.COLOR_STANDARD_BT601_PAL);
            // Full range keeps Game Boy gray values exact: Y maps 0->0 and 255->255
            // with no studio-swing squeeze (writeYuv420 coefficients match this).
            format.setInteger(MediaFormat.KEY_COLOR_RANGE, MediaFormat.COLOR_RANGE_FULL);
            format.setInteger(MediaFormat.KEY_FRAME_RATE, declaredFrameRate);
            format.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1);
            createdCodec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
            createdMuxer = new MediaMuxer(output.getAbsolutePath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            createdCodec.start();
            codecStarted = true;
        } catch (IOException | RuntimeException e) {
            if (createdMuxer != null) createdMuxer.release();
            createdCodec.release();
            throw e;
        }
        codec = createdCodec;
        muxer = createdMuxer;
        Log.i("LiveVideoEncoder", "H.264 encoder: " + selected.getName() + ", output " + outWidth + "x"
                + outHeight + " (scale " + scale + "), colorFormat 0x"
                + Integer.toHexString(colorFormat) + ", full-range luma, declared fps " + declaredFrameRate);
    }

    public void addFrame(Bitmap bitmap, long timestampUs) throws IOException {
        if (finished) throw new IllegalStateException("Recording already finished");
        if (bitmap.getWidth() != width || bitmap.getHeight() != height) {
            throw new IllegalArgumentException("Unexpected frame size");
        }
        if (firstTimestampUs < 0) firstTimestampUs = timestampUs;
        long presentationUs = Math.max(lastPresentationUs + 1, timestampUs - firstTimestampUs);
        int input = acquireInput();
        ByteBuffer buffer = codec.getInputBuffer(input);
        if (buffer == null || buffer.capacity() < outWidth * outHeight * 3 / 2) {
            throw new IOException("H.264 encoder input buffer is too small");
        }
        buffer.clear();
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height);
        writeYuv420(buffer);
        // Capture FPS varies (roughly 2-8 fps) while KEY_FRAME_RATE only declares 15 fps,
        // so some encoders schedule their keyframes every 15 frames (~4 s at 4 fps). Between
        // those keyframes the P frames drift off the four palette colors and the flat pixel-art
        // colors boil. Force a sync frame at least once per second of presentation time.
        int flags = 0;
        if (lastPresentationUs < 0 || presentationUs - lastSyncPresentationUs >= 1_000_000) {
            flags |= MediaCodec.BUFFER_FLAG_SYNC_FRAME;
            lastSyncPresentationUs = presentationUs;
        }
        codec.queueInputBuffer(input, 0, outWidth * outHeight * 3 / 2, presentationUs, flags);
        lastPresentationUs = presentationUs;
        frameCount++;
        drain(false);
    }

    public int getFrameCount() {
        return frameCount;
    }

    public void finish() throws IOException {
        if (finished) throw new IllegalStateException("Recording already finished");
        if (frameCount == 0) throw new IOException("No frames were captured");
        int input = acquireInput();
        codec.queueInputBuffer(input, 0, 0, lastPresentationUs + 1, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
        drain(true);
        if (!muxerStarted) throw new IOException("H.264 encoder produced no video track");
        finished = true;
    }

    private int acquireInput() throws IOException {
        long deadline = SystemClock.elapsedRealtime() + TIMEOUT_MS;
        while (SystemClock.elapsedRealtime() < deadline) {
            int index = codec.dequeueInputBuffer(TIMEOUT_US);
            if (index >= 0) return index;
            drain(false);
        }
        throw new IOException("Timed out waiting for H.264 encoder input");
    }

    private void drain(boolean endOfStream) throws IOException {
        long deadline = SystemClock.elapsedRealtime() + TIMEOUT_MS;
        while (true) {
            int index = codec.dequeueOutputBuffer(bufferInfo, TIMEOUT_US);
            if (index == MediaCodec.INFO_TRY_AGAIN_LATER) {
                if (!endOfStream) return;
                if (SystemClock.elapsedRealtime() >= deadline) {
                    throw new IOException("Timed out finishing H.264 encoding");
                }
            } else if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                if (muxerStarted) throw new IOException("H.264 output format changed twice");
                track = muxer.addTrack(codec.getOutputFormat());
                muxer.start();
                muxerStarted = true;
            } else if (index >= 0) {
                ByteBuffer output = codec.getOutputBuffer(index);
                if (output == null) throw new IOException("H.264 output buffer unavailable");
                if ((bufferInfo.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && bufferInfo.size > 0) {
                    if (!muxerStarted) throw new IOException("H.264 data arrived before video format");
                    output.position(bufferInfo.offset);
                    output.limit(bufferInfo.offset + bufferInfo.size);
                    muxer.writeSampleData(track, output, bufferInfo);
                }
                boolean ended = (bufferInfo.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0;
                codec.releaseOutputBuffer(index, false);
                if (ended) return;
            }
        }
    }

    private void writeYuv420(ByteBuffer buffer) {
        int frameSize = outWidth * outHeight;
        int chromaSize = frameSize / 4;
        for (int y = 0; y < outHeight; y++) {
            for (int x = 0; x < outWidth; x++) {
                int pixel = pixels[(y / scale) * width + x / scale];
                int r = (pixel >> 16) & 0xff;
                int g = (pixel >> 8) & 0xff;
                int b = pixel & 0xff;
                // Full-range BT.601: for r=g=b the luma is exactly the input value
                // (77+150+29 = 256), so Game Boy grays survive the encode untouched.
                buffer.put(y * outWidth + x, (byte) clamp((77 * r + 150 * g + 29 * b + 128) >> 8));
                if ((x & 1) == 0 && (y & 1) == 0) {
                    int u = clamp(((-43 * r - 85 * g + 128 * b + 128) >> 8) + 128);
                    int v = clamp(((128 * r - 107 * g - 21 * b + 128) >> 8) + 128);
                    int chromaIndex = (y / 2) * (outWidth / 2) + x / 2;
                    if (colorFormat == MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Planar) {
                        buffer.put(frameSize + chromaIndex, (byte) u);
                        buffer.put(frameSize + chromaSize + chromaIndex, (byte) v);
                    } else {
                        buffer.put(frameSize + 2 * chromaIndex, (byte) u);
                        buffer.put(frameSize + 2 * chromaIndex + 1, (byte) v);
                    }
                }
            }
        }
    }

    private static int clamp(int value) {
        return Math.max(0, Math.min(255, value));
    }

    @Override
    public void close() {
        try {
            if (codecStarted) codec.stop();
        } finally {
            try {
                codec.release();
            } finally {
                try {
                    if (muxerStarted) muxer.stop();
                } finally {
                    muxer.release();
                }
            }
        }
    }
}

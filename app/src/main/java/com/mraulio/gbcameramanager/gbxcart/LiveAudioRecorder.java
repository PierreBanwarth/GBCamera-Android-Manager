package com.mraulio.gbcameramanager.gbxcart;

import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.AudioTimestamp;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaFormat;
import android.media.MediaMuxer;
import android.media.MediaRecorder;
import android.os.Build;
import android.os.SystemClock;

import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;

/** Records mono PCM and encodes AAC on its own thread. */
final class LiveAudioRecorder {
    interface StopTime {
        long getStopUs();
    }

    private static final int SAMPLE_RATE = 44100;
    private static final int BYTES_PER_SAMPLE = 2;
    private static final long TIMEOUT_US = 10_000;
    private static final long TIMEOUT_MS = 10_000;
    private final File file;
    private final StopTime stopTime;
    private final AudioGainController gainController = new AudioGainController();
    private volatile long firstSampleUs = -1;

    LiveAudioRecorder(File file, StopTime stopTime) {
        this.file = file;
        this.stopTime = stopTime;
    }

    long getFirstSampleUs() {
        return firstSampleUs;
    }

    void record() throws IOException, InterruptedException {
        int minBuffer = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT);
        if (minBuffer <= 0) throw new IOException("Microphone configuration is unsupported");
        AudioRecord audio;
        try {
            audio = new AudioRecord(MediaRecorder.AudioSource.MIC, SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, Math.max(minBuffer * 2, 8192));
        } catch (SecurityException e) {
            throw new IOException("RECORD_AUDIO permission not granted", e);
        }
        MediaCodec codec = null;
        MediaMuxer muxer = null;
        boolean codecStarted = false;
        boolean muxerStarted = false;
        try {
            if (audio.getState() != AudioRecord.STATE_INITIALIZED) throw new IOException("Microphone initialization failed");
            codec = MediaCodec.createEncoderByType("audio/mp4a-latm");
            MediaFormat format = MediaFormat.createAudioFormat("audio/mp4a-latm", SAMPLE_RATE, 1);
            format.setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC);
            format.setInteger(MediaFormat.KEY_BIT_RATE, 96_000);
            format.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 4096);
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
            codec.start();
            codecStarted = true;
            muxer = new MediaMuxer(file.getAbsolutePath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            audio.startRecording();
            if (audio.getRecordingState() != AudioRecord.RECORDSTATE_RECORDING) {
                throw new IOException("Microphone did not start");
            }
            byte[] pcm = new byte[2048];
            long samples = 0;
            int track = -1;
            boolean inputEnded = false;
            boolean outputEnded = false;
            boolean endRequested = false;
            int pendingBytes = 0;
            long inputDeadline = Long.MAX_VALUE;
            long endDeadline = Long.MAX_VALUE;
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            while (!outputEnded) {
                if (!inputEnded) {
                    if (pendingBytes == 0 && !endRequested) {
                        if (SystemClock.elapsedRealtimeNanos() / 1000 < stopTime.getStopUs()) {
                            pendingBytes = audio.read(pcm, 0, pcm.length, AudioRecord.READ_NON_BLOCKING);
                            if (pendingBytes < 0) throw new IOException("Microphone read failed: " + pendingBytes);
                            if (pendingBytes > 0) gainController.process(pcm, pendingBytes);
                            if (pendingBytes > 0 && firstSampleUs < 0) {
                                firstSampleUs = firstSampleTime(audio, pendingBytes / BYTES_PER_SAMPLE);
                            }
                        }
                        if (pendingBytes > 0 || SystemClock.elapsedRealtimeNanos() / 1000 >= stopTime.getStopUs()) {
                            inputDeadline = SystemClock.elapsedRealtime() + TIMEOUT_MS;
                        }
                        if (pendingBytes == 0 && SystemClock.elapsedRealtimeNanos() / 1000 >= stopTime.getStopUs()) {
                            if (samples == 0) throw new IOException("No microphone samples were captured");
                            endRequested = true;
                            audio.stop();
                        }
                    }
                    if (pendingBytes > 0 || endRequested) {
                        long stopUs = stopTime.getStopUs();
                        if (pendingBytes > 0 && stopUs != Long.MAX_VALUE) {
                            long remainingSamples = Math.max(0,
                                    (stopUs - firstSampleUs) * SAMPLE_RATE / 1_000_000L - samples);
                            pendingBytes = (int) Math.min(pendingBytes / BYTES_PER_SAMPLE, remainingSamples)
                                    * BYTES_PER_SAMPLE;
                            if (pendingBytes == 0) {
                                if (samples == 0) throw new IOException("No microphone samples were captured");
                                endRequested = true;
                                audio.stop();
                            }
                        }
                        int input = codec.dequeueInputBuffer(0);
                        if (input >= 0) {
                            if (endRequested) {
                                codec.queueInputBuffer(input, 0, 0, samples * 1_000_000L / SAMPLE_RATE,
                                        MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                                inputEnded = true;
                                endDeadline = SystemClock.elapsedRealtime() + TIMEOUT_MS;
                            } else {
                                ByteBuffer buffer = codec.getInputBuffer(input);
                                if (buffer == null || buffer.capacity() < pendingBytes) {
                                    throw new IOException("AAC input buffer too small");
                                }
                                buffer.clear();
                                buffer.put(pcm, 0, pendingBytes);
                                codec.queueInputBuffer(input, 0, pendingBytes, samples * 1_000_000L / SAMPLE_RATE, 0);
                                samples += pendingBytes / BYTES_PER_SAMPLE;
                                pendingBytes = 0;
                            }
                        } else if (SystemClock.elapsedRealtime() >= inputDeadline) {
                            throw new IOException("Timed out waiting for AAC input");
                        }
                    }
                }
                int index = codec.dequeueOutputBuffer(info, TIMEOUT_US);
                if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    if (muxerStarted) throw new IOException("AAC output format changed twice");
                    track = muxer.addTrack(codec.getOutputFormat());
                    muxer.start();
                    muxerStarted = true;
                } else if (index >= 0) {
                    ByteBuffer output = codec.getOutputBuffer(index);
                    if (output == null) throw new IOException("AAC output buffer unavailable");
                    if ((info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && info.size > 0) {
                        if (!muxerStarted) throw new IOException("AAC data arrived before format");
                        output.position(info.offset);
                        output.limit(info.offset + info.size);
                        muxer.writeSampleData(track, output, info);
                    }
                    outputEnded = (info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0;
                    codec.releaseOutputBuffer(index, false);
                } else if (inputEnded && SystemClock.elapsedRealtime() >= endDeadline) {
                    throw new IOException("Timed out finishing microphone encoding");
                }
            }
            if (!muxerStarted) throw new IOException("AAC encoder produced no audio track");
        } finally {
            try {
                if (audio.getRecordingState() == AudioRecord.RECORDSTATE_RECORDING) audio.stop();
            } finally {
                audio.release();
            }
            if (codec != null) {
                try {
                    if (codecStarted) codec.stop();
                } finally {
                    codec.release();
                }
            }
            if (muxer != null) {
                try {
                    if (muxerStarted) muxer.stop();
                } finally {
                    muxer.release();
                }
            }
        }
    }

    private static long firstSampleTime(AudioRecord audio, int readSamples) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            AudioTimestamp timestamp = new AudioTimestamp();
            if (audio.getTimestamp(timestamp, AudioTimestamp.TIMEBASE_BOOTTIME) == AudioRecord.SUCCESS) {
                return timestamp.nanoTime / 1000 - timestamp.framePosition * 1_000_000L / SAMPLE_RATE;
            }
        }
        return SystemClock.elapsedRealtimeNanos() / 1000 - readSamples * 1_000_000L / SAMPLE_RATE;
    }

}

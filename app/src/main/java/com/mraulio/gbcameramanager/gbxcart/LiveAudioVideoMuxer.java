package com.mraulio.gbcameramanager.gbxcart;

import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMuxer;

import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;

final class LiveAudioVideoMuxer {
    static void merge(File videoFile, File audioFile, File outputFile, long offsetUs, long durationUs) throws IOException {
        MediaExtractor video = new MediaExtractor();
        MediaExtractor audio = new MediaExtractor();
        MediaMuxer muxer = null;
        boolean started = false;
        try {
            video.setDataSource(videoFile.getAbsolutePath());
            audio.setDataSource(audioFile.getAbsolutePath());
            int videoTrack = findTrack(video, "video/");
            int audioTrack = findTrack(audio, "audio/");
            muxer = new MediaMuxer(outputFile.getAbsolutePath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            int outVideo = muxer.addTrack(video.getTrackFormat(videoTrack));
            int outAudio = muxer.addTrack(audio.getTrackFormat(audioTrack));
            muxer.start();
            started = true;
            copyTrack(video, videoTrack, muxer, outVideo, 0, durationUs);
            if (copyTrack(audio, audioTrack, muxer, outAudio, offsetUs, durationUs) == 0) {
                throw new IOException("No microphone samples overlap the video");
            }
        } finally {
            try {
                video.release();
            } finally {
                try {
                    audio.release();
                } finally {
                    if (muxer != null) {
                        try {
                            if (started) muxer.stop();
                        } finally {
                            muxer.release();
                        }
                    }
                }
            }
        }
    }

    private static int findTrack(MediaExtractor extractor, String prefix) throws IOException {
        for (int i = 0; i < extractor.getTrackCount(); i++) {
            String mime = extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME);
            if (mime != null && mime.startsWith(prefix)) return i;
        }
        throw new IOException("Missing " + prefix + " track");
    }

    private static int copyTrack(MediaExtractor extractor, int inputTrack, MediaMuxer muxer,
                                 int outputTrack, long offsetUs, long durationUs) throws IOException {
        extractor.selectTrack(inputTrack);
        ByteBuffer data = ByteBuffer.allocateDirect(2 * 1024 * 1024);
        MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
        int samples = 0;
        while (true) {
            data.clear();
            int size = extractor.readSampleData(data, 0);
            if (size < 0) break;
            long timeUs = extractor.getSampleTime() + offsetUs;
            if (timeUs >= durationUs) break;
            if (timeUs >= 0) {
                int bufferFlags = 0;
                if ((extractor.getSampleFlags() & MediaExtractor.SAMPLE_FLAG_SYNC) != 0) {
                    bufferFlags |= MediaCodec.BUFFER_FLAG_SYNC_FRAME;
                }
                info.set(0, size, timeUs, bufferFlags);
                muxer.writeSampleData(outputTrack, data, info);
                samples++;
            }
            if (!extractor.advance()) break;
        }
        return samples;
    }
}

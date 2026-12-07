package com.mraulio.gbcameramanager.model;

import androidx.annotation.NonNull;
import androidx.room.ColumnInfo;
import androidx.room.Entity;
import androidx.room.ForeignKey;
import androidx.room.Index;
import androidx.room.PrimaryKey;

@Entity(tableName = "panorama_frames",
        foreignKeys = {
                @ForeignKey(entity = PanoramaSession.class, parentColumns = "session_id",
                        childColumns = "session_id", onDelete = ForeignKey.CASCADE),
                @ForeignKey(entity = GbcImage.class, parentColumns = "hashCode",
                        childColumns = "media_id", onDelete = ForeignKey.SET_NULL)
        },
        indices = {
                @Index(value = {"session_id", "sequence_index"}, unique = true),
                @Index("media_id")
        })
public class PanoramaFrame {
    public static final String STATUS_REQUESTED = "REQUESTED";
    public static final String STATUS_CAPTURED = "CAPTURED";
    public static final String STATUS_SAVED = "SAVED";
    public static final String STATUS_FAILED = "FAILED";
    public static final String STATUS_INTERRUPTED = "INTERRUPTED";

    @PrimaryKey
    @NonNull
    @ColumnInfo(name = "frame_id")
    private String frameId = "";

    @NonNull
    @ColumnInfo(name = "session_id")
    private String sessionId = "";

    @ColumnInfo(name = "sequence_index")
    private int sequenceIndex;

    @ColumnInfo(name = "media_id")
    private String mediaId;

    @ColumnInfo(name = "relative_yaw")
    private double relativeYaw;

    @ColumnInfo(name = "relative_pitch")
    private double relativePitch;

    @ColumnInfo(name = "relative_roll")
    private double relativeRoll;

    @ColumnInfo(name = "orientation_timestamp_nanos")
    private long orientationTimestampNanos;

    @ColumnInfo(name = "capture_requested_at_nanos")
    private long captureRequestedAtNanos;

    @ColumnInfo(name = "capture_timestamp_nanos")
    private long captureTimestampNanos;

    @NonNull
    @ColumnInfo(name = "capture_status", defaultValue = "'REQUESTED'")
    private String captureStatus = STATUS_REQUESTED;

    public PanoramaFrame() {
    }

    @NonNull
    public String getFrameId() {
        return frameId;
    }

    public void setFrameId(@NonNull String frameId) {
        this.frameId = frameId;
    }

    @NonNull
    public String getSessionId() {
        return sessionId;
    }

    public void setSessionId(@NonNull String sessionId) {
        this.sessionId = sessionId;
    }

    public int getSequenceIndex() {
        return sequenceIndex;
    }

    public void setSequenceIndex(int sequenceIndex) {
        this.sequenceIndex = sequenceIndex;
    }

    public String getMediaId() {
        return mediaId;
    }

    public void setMediaId(String mediaId) {
        this.mediaId = mediaId;
    }

    public double getRelativeYaw() {
        return relativeYaw;
    }

    public void setRelativeYaw(double relativeYaw) {
        this.relativeYaw = relativeYaw;
    }

    public double getRelativePitch() {
        return relativePitch;
    }

    public void setRelativePitch(double relativePitch) {
        this.relativePitch = relativePitch;
    }

    public double getRelativeRoll() {
        return relativeRoll;
    }

    public void setRelativeRoll(double relativeRoll) {
        this.relativeRoll = relativeRoll;
    }

    public long getOrientationTimestampNanos() {
        return orientationTimestampNanos;
    }

    public void setOrientationTimestampNanos(long orientationTimestampNanos) {
        this.orientationTimestampNanos = orientationTimestampNanos;
    }

    public long getCaptureRequestedAtNanos() {
        return captureRequestedAtNanos;
    }

    public void setCaptureRequestedAtNanos(long captureRequestedAtNanos) {
        this.captureRequestedAtNanos = captureRequestedAtNanos;
    }

    public long getCaptureTimestampNanos() {
        return captureTimestampNanos;
    }

    public void setCaptureTimestampNanos(long captureTimestampNanos) {
        this.captureTimestampNanos = captureTimestampNanos;
    }

    @NonNull
    public String getCaptureStatus() {
        return captureStatus;
    }

    public void setCaptureStatus(@NonNull String captureStatus) {
        this.captureStatus = captureStatus;
    }
}
package com.mraulio.gbcameramanager.model;

import androidx.annotation.NonNull;
import androidx.room.ColumnInfo;
import androidx.room.Entity;
import androidx.room.PrimaryKey;

@Entity(tableName = "panorama_sessions")
public class PanoramaSession {
    public static final String STATE_CREATED = "CREATED";
    public static final String STATE_CALIBRATING = "CALIBRATING";
    public static final String STATE_READY = "READY";
    public static final String STATE_CAPTURING = "CAPTURING";
    public static final String STATE_PAUSED = "PAUSED";
    public static final String STATE_COMPLETED = "COMPLETED";
    public static final String STATE_FAILED = "FAILED";
    public static final String STATE_CANCELLED = "CANCELLED";

    @PrimaryKey
    @NonNull
    @ColumnInfo(name = "session_id")
    private String sessionId = "";

    @ColumnInfo(name = "title")
    private String title;

    @NonNull
    @ColumnInfo(name = "state", defaultValue = "'CREATED'")
    private String state = STATE_CREATED;

    @ColumnInfo(name = "orientation_source")
    private String orientationSource;

    @ColumnInfo(name = "orientation_offset_yaw", defaultValue = "0")
    private double orientationOffsetYaw;

    @ColumnInfo(name = "orientation_offset_pitch", defaultValue = "0")
    private double orientationOffsetPitch;

    @ColumnInfo(name = "orientation_offset_roll", defaultValue = "0")
    private double orientationOffsetRoll;

    @ColumnInfo(name = "created_at_ms")
    private long createdAtMs;

    @ColumnInfo(name = "updated_at_ms")
    private long updatedAtMs;

    @ColumnInfo(name = "output_uri")
    private String outputUri;

    public PanoramaSession() {
    }

    @NonNull
    public String getSessionId() {
        return sessionId;
    }

    public void setSessionId(@NonNull String sessionId) {
        this.sessionId = sessionId;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    @NonNull
    public String getState() {
        return state;
    }

    public void setState(@NonNull String state) {
        this.state = state;
    }

    public String getOrientationSource() {
        return orientationSource;
    }

    public void setOrientationSource(String orientationSource) {
        this.orientationSource = orientationSource;
    }

    public double getOrientationOffsetYaw() {
        return orientationOffsetYaw;
    }

    public void setOrientationOffsetYaw(double orientationOffsetYaw) {
        this.orientationOffsetYaw = orientationOffsetYaw;
    }

    public double getOrientationOffsetPitch() {
        return orientationOffsetPitch;
    }

    public void setOrientationOffsetPitch(double orientationOffsetPitch) {
        this.orientationOffsetPitch = orientationOffsetPitch;
    }

    public double getOrientationOffsetRoll() {
        return orientationOffsetRoll;
    }

    public void setOrientationOffsetRoll(double orientationOffsetRoll) {
        this.orientationOffsetRoll = orientationOffsetRoll;
    }

    public long getCreatedAtMs() {
        return createdAtMs;
    }

    public void setCreatedAtMs(long createdAtMs) {
        this.createdAtMs = createdAtMs;
    }

    public long getUpdatedAtMs() {
        return updatedAtMs;
    }

    public void setUpdatedAtMs(long updatedAtMs) {
        this.updatedAtMs = updatedAtMs;
    }

    public String getOutputUri() {
        return outputUri;
    }

    public void setOutputUri(String outputUri) {
        this.outputUri = outputUri;
    }
}
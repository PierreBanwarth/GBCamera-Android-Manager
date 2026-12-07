package com.mraulio.gbcameramanager.db;

import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;
import androidx.room.Update;

import com.mraulio.gbcameramanager.model.PanoramaFrame;
import com.mraulio.gbcameramanager.model.PanoramaSession;

import java.util.List;

@Dao
public interface PanoramaSessionDao {
    @Insert(onConflict = OnConflictStrategy.ABORT)
    void insertSession(PanoramaSession session);

    @Update
    void updateSession(PanoramaSession session);

    @Query("SELECT * FROM panorama_sessions ORDER BY updated_at_ms DESC")
    List<PanoramaSession> getAllSessions();

    @Query("SELECT * FROM panorama_sessions WHERE state NOT IN ('COMPLETED', 'FAILED', 'CANCELLED') ORDER BY updated_at_ms DESC")
    List<PanoramaSession> getRecoverableSessions();

    @Query("SELECT * FROM panorama_sessions WHERE session_id = :sessionId LIMIT 1")
    PanoramaSession getSession(String sessionId);

    @Query("UPDATE panorama_sessions SET output_uri = :outputUri, updated_at_ms = :updatedAtMs WHERE session_id = :sessionId")
    int setOutputUri(String sessionId, String outputUri, long updatedAtMs);

    @Insert(onConflict = OnConflictStrategy.ABORT)
    void insertFrame(PanoramaFrame frame);

    @Update
    void updateFrame(PanoramaFrame frame);

    @Query("SELECT * FROM panorama_frames WHERE session_id = :sessionId ORDER BY sequence_index ASC")
    List<PanoramaFrame> getFrames(String sessionId);

    @Query("SELECT * FROM panorama_frames WHERE capture_status = 'SAVED' AND media_id IS NOT NULL")
    List<PanoramaFrame> getSavedMediaFrames();

    @Query("SELECT * FROM panorama_frames WHERE frame_id = :frameId LIMIT 1")
    PanoramaFrame getFrame(String frameId);

    @Query("SELECT COALESCE(MAX(sequence_index), -1) + 1 FROM panorama_frames WHERE session_id = :sessionId")
    int getNextSequenceIndex(String sessionId);

    @Query("UPDATE panorama_frames SET media_id = :mediaId, capture_status = 'SAVED', capture_timestamp_nanos = :captureTimestampNanos WHERE frame_id = :frameId")
    int markFrameSaved(String frameId, String mediaId, long captureTimestampNanos);

    @Query("UPDATE panorama_frames SET capture_status = :status WHERE frame_id = :frameId")
    int updateFrameStatus(String frameId, String status);

    @Query("UPDATE panorama_frames SET capture_status = 'INTERRUPTED' WHERE session_id = :sessionId AND capture_status IN ('REQUESTED', 'CAPTURED')")
    int interruptInFlightFrames(String sessionId);
}
package com.mraulio.gbcameramanager.sessions;

import android.os.SystemClock;

import androidx.room.RoomDatabase;

import com.mraulio.gbcameramanager.db.AppDatabase;
import com.mraulio.gbcameramanager.db.PanoramaSessionDao;
import com.mraulio.gbcameramanager.model.PanoramaFrame;
import com.mraulio.gbcameramanager.model.PanoramaSession;
import com.mraulio.gbcameramanager.sensor.OrientationTracker;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

public final class PanoramaSessionRepository {
    private static final long MAX_ORIENTATION_AGE_NANOS = 1_000_000_000L;

    private final AppDatabase database;
    private final PanoramaSessionDao dao;

    public PanoramaSessionRepository(AppDatabase database) {
        if (database == null) throw new IllegalArgumentException("Database is required");
        this.database = database;
        this.dao = database.panoramaSessionDao();
    }

    public PanoramaSession createSession(String title) {
        long now = System.currentTimeMillis();
        String cleanTitle = title == null ? "" : title.trim();
        if (cleanTitle.isEmpty()) {
            cleanTitle = "Panorama " + new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
                    .format(new Date(now));
        }
        if (cleanTitle.length() > 80) throw new IllegalArgumentException("Session title is too long");

        PanoramaSession session = new PanoramaSession();
        session.setSessionId(UUID.randomUUID().toString());
        session.setTitle(cleanTitle);
        session.setState(PanoramaSession.STATE_CREATED);
        session.setCreatedAtMs(now);
        session.setUpdatedAtMs(now);
        database.runInTransaction(() -> dao.insertSession(session));
        return session;
    }

    public PanoramaSession getSession(String sessionId) {
        return dao.getSession(sessionId);
    }

    public void setOutputUri(String sessionId, String outputUri) {
        database.runInTransaction(() -> {
            if (dao.setOutputUri(sessionId, outputUri, System.currentTimeMillis()) != 1) {
                throw new IllegalArgumentException("Panorama session not found");
            }
        });
    }

    public List<PanoramaSession> getAllSessions() {
        return dao.getAllSessions();
    }

    public List<PanoramaFrame> getFrames(String sessionId) {
        return dao.getFrames(sessionId);
    }

    public List<PanoramaSession> recoverInterruptedSessions() {
        List<PanoramaSession> recoverable = dao.getRecoverableSessions();
        database.runInTransaction(() -> {
            long now = System.currentTimeMillis();
            for (PanoramaSession session : recoverable) {
                if (PanoramaSession.STATE_PAUSED.equals(session.getState())) continue;
                if (PanoramaSession.STATE_CAPTURING.equals(session.getState())) {
                    dao.interruptInFlightFrames(session.getSessionId());
                }
                session.setState(PanoramaSession.STATE_PAUSED);
                session.setUpdatedAtMs(now);
                dao.updateSession(session);
            }
        });
        return dao.getRecoverableSessions();
    }

    public void recoverPausedSessionFrames(String sessionId) {
        database.runInTransaction(() -> {
            PanoramaSession session = requireSession(sessionId);
            requireState(session, PanoramaSession.STATE_PAUSED);
            dao.interruptInFlightFrames(sessionId);
        });
    }

    public void beginCalibration(String sessionId, String orientationSource) {
        database.runInTransaction(() -> {
            PanoramaSession session = requireSession(sessionId);
            requireState(session, PanoramaSession.STATE_CREATED, PanoramaSession.STATE_PAUSED);
            session.setState(PanoramaSession.STATE_CALIBRATING);
            session.setOrientationSource(orientationSource);
            session.setUpdatedAtMs(System.currentTimeMillis());
            dao.updateSession(session);
        });
    }

    public void completeCalibration(String sessionId, String orientationSource,
                                    double offsetYaw, double offsetPitch, double offsetRoll) {
        database.runInTransaction(() -> {
            PanoramaSession session = requireSession(sessionId);
            requireState(session, PanoramaSession.STATE_CALIBRATING);
            session.setState(PanoramaSession.STATE_READY);
            session.setOrientationSource(orientationSource);
            session.setOrientationOffsetYaw(offsetYaw);
            session.setOrientationOffsetPitch(offsetPitch);
            session.setOrientationOffsetRoll(offsetRoll);
            session.setUpdatedAtMs(System.currentTimeMillis());
            dao.updateSession(session);
        });
    }

    public PanoramaFrame requestFrame(String sessionId, OrientationTracker.Reading reading,
                                      long requestedAtNanos) {
        validateOrientation(reading, requestedAtNanos);
        PanoramaFrame[] requestedFrame = new PanoramaFrame[1];
        database.runInTransaction(() -> {
            PanoramaSession session = requireSession(sessionId);
            requireState(session, PanoramaSession.STATE_READY);

            PanoramaFrame frame = new PanoramaFrame();
            frame.setFrameId(UUID.randomUUID().toString());
            frame.setSessionId(sessionId);
            frame.setSequenceIndex(dao.getNextSequenceIndex(sessionId));
            double relativeYaw = reading.yawDegrees + session.getOrientationOffsetYaw();
            List<PanoramaFrame> existingFrames = dao.getFrames(sessionId);
            for (int index = existingFrames.size() - 1; index >= 0; index--) {
                PanoramaFrame previousFrame = existingFrames.get(index);
                if (!PanoramaFrame.STATUS_SAVED.equals(previousFrame.getCaptureStatus())) continue;
                double previousYaw = previousFrame.getRelativeYaw();
                relativeYaw = previousYaw + wrapDegrees(relativeYaw - wrapDegrees(previousYaw));
                break;
            }
            frame.setRelativeYaw(relativeYaw);
            frame.setRelativePitch(reading.pitchDegrees + session.getOrientationOffsetPitch());
            frame.setRelativeRoll(reading.rollDegrees + session.getOrientationOffsetRoll());
            frame.setOrientationTimestampNanos(reading.timestampNanos);
            frame.setCaptureRequestedAtNanos(requestedAtNanos);
            frame.setCaptureStatus(PanoramaFrame.STATUS_REQUESTED);
            dao.insertFrame(frame);

            session.setState(PanoramaSession.STATE_CAPTURING);
            session.setUpdatedAtMs(System.currentTimeMillis());
            dao.updateSession(session);
            requestedFrame[0] = frame;
        });
        return requestedFrame[0];
    }

    public void markFrameCaptured(String frameId, long captureTimestampNanos) {
        database.runInTransaction(() -> {
            PanoramaFrame frame = requireFrame(frameId);
            if (!PanoramaFrame.STATUS_REQUESTED.equals(frame.getCaptureStatus())) {
                throw new IllegalStateException("Frame is not awaiting capture");
            }
            frame.setCaptureStatus(PanoramaFrame.STATUS_CAPTURED);
            frame.setCaptureTimestampNanos(captureTimestampNanos);
            dao.updateFrame(frame);
        });
    }

    public void markFrameFailed(String frameId) {
        database.runInTransaction(() -> {
            PanoramaFrame frame = requireFrame(frameId);
            frame.setCaptureStatus(PanoramaFrame.STATUS_FAILED);
            dao.updateFrame(frame);
            PanoramaSession session = requireSession(frame.getSessionId());
            if (PanoramaSession.STATE_CAPTURING.equals(session.getState())) {
                session.setState(PanoramaSession.STATE_READY);
                session.setUpdatedAtMs(System.currentTimeMillis());
                dao.updateSession(session);
            }
        });
    }

    public void transitionState(String sessionId, String nextState) {
        database.runInTransaction(() -> {
            PanoramaSession session = requireSession(sessionId);
            if (!isTransitionAllowed(session.getState(), nextState)) {
                throw new IllegalStateException("Invalid panorama session transition: "
                        + session.getState() + " -> " + nextState);
            }
            session.setState(nextState);
            session.setUpdatedAtMs(System.currentTimeMillis());
            dao.updateSession(session);
        });
    }

    private PanoramaSession requireSession(String sessionId) {
        PanoramaSession session = dao.getSession(sessionId);
        if (session == null) throw new IllegalArgumentException("Panorama session not found");
        return session;
    }

    private PanoramaFrame requireFrame(String frameId) {
        PanoramaFrame frame = dao.getFrame(frameId);
        if (frame == null) throw new IllegalArgumentException("Panorama frame not found");
        return frame;
    }

    private static void requireState(PanoramaSession session, String... allowedStates) {
        for (String allowedState : allowedStates) {
            if (allowedState.equals(session.getState())) return;
        }
        throw new IllegalStateException("Panorama session is " + session.getState());
    }

    private static void validateOrientation(OrientationTracker.Reading reading, long requestedAtNanos) {
        if (reading == null || !reading.calibrated) {
            throw new IllegalStateException("A calibrated orientation is required");
        }
        long ageNanos = requestedAtNanos - reading.timestampNanos;
        if (ageNanos < 0L || ageNanos > MAX_ORIENTATION_AGE_NANOS) {
            throw new IllegalStateException("Orientation reading is stale");
        }
    }

    private static double wrapDegrees(double degrees) {
        double wrapped = degrees % 360d;
        if (wrapped > 180d) return wrapped - 360d;
        if (wrapped < -180d) return wrapped + 360d;
        return wrapped;
    }

    private static boolean isTransitionAllowed(String currentState, String nextState) {
        if (nextState == null || currentState.equals(nextState)) return false;
        switch (currentState) {
            case PanoramaSession.STATE_CREATED:
                return PanoramaSession.STATE_CALIBRATING.equals(nextState)
                        || PanoramaSession.STATE_PAUSED.equals(nextState)
                        || PanoramaSession.STATE_FAILED.equals(nextState)
                        || PanoramaSession.STATE_CANCELLED.equals(nextState);
            case PanoramaSession.STATE_CALIBRATING:
                return PanoramaSession.STATE_READY.equals(nextState)
                        || PanoramaSession.STATE_PAUSED.equals(nextState)
                        || PanoramaSession.STATE_FAILED.equals(nextState)
                        || PanoramaSession.STATE_CANCELLED.equals(nextState);
            case PanoramaSession.STATE_READY:
                return PanoramaSession.STATE_CAPTURING.equals(nextState)
                        || PanoramaSession.STATE_PAUSED.equals(nextState)
                        || PanoramaSession.STATE_COMPLETED.equals(nextState)
                        || PanoramaSession.STATE_FAILED.equals(nextState)
                        || PanoramaSession.STATE_CANCELLED.equals(nextState);
            case PanoramaSession.STATE_CAPTURING:
                return PanoramaSession.STATE_READY.equals(nextState)
                        || PanoramaSession.STATE_PAUSED.equals(nextState)
                        || PanoramaSession.STATE_FAILED.equals(nextState)
                        || PanoramaSession.STATE_CANCELLED.equals(nextState);
            case PanoramaSession.STATE_PAUSED:
                return PanoramaSession.STATE_CALIBRATING.equals(nextState)
                        || PanoramaSession.STATE_COMPLETED.equals(nextState)
                        || PanoramaSession.STATE_FAILED.equals(nextState)
                        || PanoramaSession.STATE_CANCELLED.equals(nextState);
            default:
                return false;
        }
    }
}
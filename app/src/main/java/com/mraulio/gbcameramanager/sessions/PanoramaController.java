package com.mraulio.gbcameramanager.sessions;

import androidx.media3.common.util.UnstableApi;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import com.mraulio.gbcameramanager.db.AppDatabase;
import com.mraulio.gbcameramanager.gbxcart.GBxCartCommands;
import com.mraulio.gbcameramanager.model.PanoramaFrame;
import com.mraulio.gbcameramanager.model.PanoramaSession;
import com.mraulio.gbcameramanager.sensor.OrientationTracker;
import com.mraulio.gbcameramanager.telemetry.Telemetry;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

@UnstableApi
public final class PanoramaController implements AutoCloseable, OrientationTracker.Listener {
    /** java.util.function.Consumer requires API 24; minSdk is 23, so use our own. */
    interface Consumer<T> {
        void accept(T value);
    }
    public interface Listener {
        void onSessionChanged(PanoramaSession session, int savedFrameCount);

        void onOrientationChanged(OrientationTracker.Source source, OrientationTracker.Reading reading,
                                  double yawOffset, double pitchOffset, double rollOffset);

        void onCaptureReady(PanoramaFrame frame, byte[] imageBytes,
                            GBxCartCommands.LivePalette palette, long captureTimestampNanos);

        void onPanoramaExported(String location, int frameCount);

        void onError(String message);
    }

    private static final class SessionUpdate {
        final PanoramaSession session;
        final int savedFrameCount;

        SessionUpdate(PanoramaSession session, int savedFrameCount) {
            this.session = session;
            this.savedFrameCount = savedFrameCount;
        }
    }

    private static final class FinishResult {
        final SessionUpdate update;
        final String outputLocation;
        final String exportError;

        FinishResult(SessionUpdate update, String outputLocation, String exportError) {
            this.update = update;
            this.outputLocation = outputLocation;
            this.exportError = exportError;
        }
    }

    private final Context appContext;
    private final AppDatabase database;
    private final PanoramaSessionRepository repository;
    private final OrientationTracker orientationTracker = new OrientationTracker();
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private Listener listener;
    private PanoramaSession session;
    private OrientationTracker.Source source = OrientationTracker.Source.UNAVAILABLE;
    private OrientationTracker.Reading latestReading;
    private PanoramaFrame pendingFrame;
    private GBxCartCommands.LiveCameraAsyncTask pendingCameraTask;
    private boolean captureRequesting;
    private boolean calibrationPending;
    private boolean calibrationPersisting;
    private double calibrationOffsetYaw;
    private double calibrationOffsetPitch;
    private double calibrationOffsetRoll;
    private boolean closed;
    private boolean recoveryLoaded;

    public PanoramaController(Context context, AppDatabase database, Listener listener) {
        if (context == null || database == null || listener == null) {
            throw new IllegalArgumentException("Context, database and listener are required");
        }
        this.appContext = context.getApplicationContext();
        this.database = database;
        this.repository = new PanoramaSessionRepository(database);
        this.listener = listener;
    }

    public void loadRecoverableSession() {
        if (closed || recoveryLoaded) return;
        recoveryLoaded = true;
        execute(() -> {
            List<PanoramaSession> sessions = repository.recoverInterruptedSessions();
            return sessions.isEmpty() ? null : loadUpdate(sessions.get(0));
        }, update -> {
            session = update == null ? null : update.session;
            notifySession(update);
            if (update != null) {
                JSONObject telemetryPayload = new JSONObject();
                try {
                    telemetryPayload.put("frame_count", update.savedFrameCount);
                } catch (JSONException ignored) {
                }
                Telemetry.record("panorama_session_recovered", telemetryPayload);
            }
        });
    }

    public void createSession() {
        if (session != null && !isTerminal(session.getState())) {
            reportError("Finish or cancel the current panorama session first");
            return;
        }
        execute(() -> {
            PanoramaSession created = repository.createSession(null);
            repository.beginCalibration(created.getSessionId(), OrientationTracker.Source.UNAVAILABLE.name());
            return repository.getSession(created.getSessionId());
        }, created -> {
            session = created;
            calibrationOffsetYaw = 0d;
            calibrationOffsetPitch = 0d;
            calibrationOffsetRoll = 0d;
            beginTracking();
            refreshSession();
        });
    }

    public void resumeSession() {
        if (session == null || !PanoramaSession.STATE_PAUSED.equals(session.getState())) return;
        if (pendingFrame != null || captureRequesting) {
            reportError("Wait for the pending panorama photo to finish saving");
            return;
        }
        String sessionId = session.getSessionId();
        execute(() -> {
            repository.recoverPausedSessionFrames(sessionId);
            List<PanoramaFrame> frames = repository.getFrames(sessionId);
            for (int index = frames.size() - 1; index >= 0; index--) {
                PanoramaFrame frame = frames.get(index);
                if (PanoramaFrame.STATUS_SAVED.equals(frame.getCaptureStatus())) {
                    calibrationOffsetYaw = frame.getRelativeYaw();
                    calibrationOffsetPitch = frame.getRelativePitch();
                    calibrationOffsetRoll = frame.getRelativeRoll();
                    break;
                }
            }
            repository.beginCalibration(sessionId, OrientationTracker.Source.UNAVAILABLE.name());
            return loadUpdate(repository.getSession(sessionId));
        }, update -> {
            session = update.session;
            calibrationPending = false;
            calibrationPersisting = false;
            beginTracking();
            notifySession(update);
        });
    }

    public boolean calibrate() {
        if (!orientationTracker.beginCalibration()) return false;
        calibrationPending = true;
        calibrationPersisting = false;
        return true;
    }

    public void requestCapture(GBxCartCommands.LiveCameraAsyncTask cameraTask) {
        OrientationTracker.Reading reading = orientationTracker.getCurrentReading();
        if (session == null || !PanoramaSession.STATE_READY.equals(session.getState())
                || captureRequesting || pendingFrame != null || cameraTask == null
                || reading == null || !reading.calibrated) {
            reportError("A calibrated orientation and active camera are required");
            return;
        }
        captureRequesting = true;
        String sessionId = session.getSessionId();
        long requestedAtNanos = SystemClock.elapsedRealtimeNanos();
        execute(() -> repository.requestFrame(sessionId, reading, requestedAtNanos), frame -> {
            // The session can be cancelled, paused or finished on the main
            // thread while the request runs on the worker; arming the
            // camera into a dead session would save a frame the user
            // meant to discard.
            if (session == null || !PanoramaSession.STATE_READY.equals(session.getState())) {
                captureRequesting = false;
                String failedFrameId = frame.getFrameId();
                execute(() -> {
                    repository.markFrameFailed(failedFrameId);
                    return (Void) null;
                }, ignored -> {
                });
                return;
            }
            pendingFrame = frame;
            pendingCameraTask = cameraTask;
            if (!cameraTask.requestNextCapture(frame.getFrameId())) {
                failPendingCapture("The live camera could not accept a capture request");
                return;
            }
            refreshSession();
        }, error -> {
            captureRequesting = false;
            reportError(error.getMessage() == null ? error.getClass().getSimpleName() : error.getMessage());
        });
    }

    public boolean onCameraProgress(GBxCartCommands.LiveCameraProgress progress) {
        if (progress == null || progress.captureRequestId == null) return false;
        if (pendingFrame == null || !pendingFrame.getFrameId().equals(progress.captureRequestId)) return true;
        if (progress.captureError != null) {
            failPendingCapture(progress.captureError);
            return true;
        }
        Listener currentListener = listener;
        if (currentListener != null) {
            currentListener.onCaptureReady(pendingFrame, progress.frame, progress.palette,
                    progress.captureTimestampNanos);
        }
        return true;
    }

    public void onFrameSaveFailed(String frameId, String message) {
        if (!isPendingFrame(frameId)) return;
        acknowledgePendingCapture();
        JSONObject telemetryPayload = new JSONObject();
        try {
            if (message != null) {
                telemetryPayload.put("error", message.length() > 200
                        ? message.substring(0, 200) : message);
            }
        } catch (JSONException ignored) {
        }
        Telemetry.record("panorama_frame_failed", telemetryPayload);
        // The main thread can null the session while the worker runs; the
        // id must be captured here like pause()/finish()/cancel() do.
        String sessionId = session != null ? session.getSessionId() : null;
        if (sessionId == null) {
            // Without this the shutter would stay disabled forever: the
            // flag is only cleared in the completion that never runs.
            captureRequesting = false;
            return;
        }
        execute(() -> {
            repository.markFrameFailed(frameId);
            return loadUpdate(repository.getSession(sessionId));
        }, update -> {
            session = update.session;
            captureRequesting = false;
            notifySession(update);
            reportError(message);
        });
    }

    public void onFrameSaved(String frameId) {
        if (!isPendingFrame(frameId)) return;
        acknowledgePendingCapture();
        String sessionId = session != null ? session.getSessionId() : null;
        if (sessionId == null) {
            captureRequesting = false;
            return;
        }
        execute(() -> loadUpdate(repository.getSession(sessionId)), update -> {
            session = update.session;
            captureRequesting = false;
            notifySession(update);
            JSONObject telemetryPayload = new JSONObject();
            try {
                telemetryPayload.put("frame_count", update.savedFrameCount);
            } catch (JSONException ignored) {
            }
            Telemetry.record("panorama_frame_saved", telemetryPayload);
        });
    }

    public void pause() {
        orientationTracker.stop();
        calibrationPending = false;
        calibrationPersisting = false;
        // Pausing mid-capture would leave a frame armed against a session
        // that no longer accepts it; the capture resolves on its own and
        // the next pause (or finish) takes over.
        if (session == null || pendingFrame != null || captureRequesting
                || isTerminal(session.getState())
                || PanoramaSession.STATE_PAUSED.equals(session.getState())) return;
        String sessionId = session.getSessionId();
        execute(() -> {
            repository.transitionState(sessionId, PanoramaSession.STATE_PAUSED);
            return loadUpdate(repository.getSession(sessionId));
        }, update -> {
            session = update.session;
            notifySession(update);
        });
    }

    public void finish() {
        if (session == null || pendingFrame != null || captureRequesting) return;
        orientationTracker.stop();
        calibrationPending = false;
        calibrationPersisting = false;
        String sessionId = session.getSessionId();
        execute(() -> {
            repository.transitionState(sessionId, PanoramaSession.STATE_COMPLETED);
            PanoramaSession completedSession = repository.getSession(sessionId);
            try {
                PanoramaCanvasComposer.ExportResult export = PanoramaCanvasComposer.composeAndExport(appContext, database,
                        completedSession, repository.getFrames(sessionId));
                repository.setOutputUri(sessionId, export.uri);
                return new FinishResult(loadUpdate(repository.getSession(sessionId)), export.location, null);
            } catch (Exception error) {
                return new FinishResult(loadUpdate(repository.getSession(sessionId)), null, error.getMessage() == null
                        ? error.getClass().getSimpleName() : error.getMessage());
            }
        }, result -> {
            session = result.update.session;
            notifySession(result.update);
            JSONObject telemetryPayload = new JSONObject();
            try {
                telemetryPayload.put("frame_count", result.update.savedFrameCount);
                telemetryPayload.put("exported", result.exportError == null);
                if (result.exportError != null) {
                    telemetryPayload.put("error", result.exportError.length() > 200
                            ? result.exportError.substring(0, 200) : result.exportError);
                }
            } catch (JSONException ignored) {
            }
            Telemetry.record("panorama_session_completed", telemetryPayload);
            Listener currentListener = listener;
            if (currentListener == null) return;
            if (result.exportError != null) {
                currentListener.onError("Session completed, but its panorama PNG could not be created: "
                        + result.exportError);
            } else {
                currentListener.onPanoramaExported(result.outputLocation, result.update.savedFrameCount);
            }
        });
    }

    public void cancel() {
        if (session == null) return;
        // A capture in flight must not survive the cancellation: without
        // this, a late onCameraProgress/onFrameSaved could still mark and
        // save its frame into the cancelled session (pause/finish already
        // guard against a pending frame)
        if (pendingFrame != null) {
            String frameId = pendingFrame.getFrameId();
            acknowledgePendingCapture();
            execute(() -> {
                repository.markFrameFailed(frameId);
                return (Void) null;
            }, update -> {
            });
        }
        captureRequesting = false;
        finishWithState(PanoramaSession.STATE_CANCELLED);
    }

    public PanoramaSession getSession() {
        return session;
    }

    public boolean hasPendingCapture() {
        return captureRequesting || pendingFrame != null;
    }

    @Override
    public void onSourceChanged(OrientationTracker.Source updatedSource) {
        mainHandler.post(() -> {
            if (closed) return;
            source = updatedSource;
            notifyOrientation(latestReading);
        });
    }

    @Override
    public void onReading(OrientationTracker.Reading reading) {
        mainHandler.post(() -> {
            if (closed) return;
            latestReading = reading;
            notifyOrientation(reading);
            if (calibrationPending && !calibrationPersisting && reading.calibrated && !reading.calibrating) {
                completeCalibration();
            }
        });
    }

    @Override
    public void close() {
        if (closed) return;
        closed = true;
        orientationTracker.stop();
        worker.shutdown();
        listener = null;
    }

    private void beginTracking() {
        source = OrientationTracker.Source.UNAVAILABLE;
        latestReading = null;
        orientationTracker.start(appContext, this);
    }

    private void completeCalibration() {
        if (session == null) return;
        calibrationPersisting = true;
        String sessionId = session.getSessionId();
        String sourceName = source.name();
        execute(() -> {
            repository.completeCalibration(sessionId, sourceName, calibrationOffsetYaw,
                    calibrationOffsetPitch, calibrationOffsetRoll);
            return loadUpdate(repository.getSession(sessionId));
        }, update -> {
            session = update.session;
            calibrationPending = false;
            calibrationPersisting = false;
            notifySession(update);
            JSONObject telemetryPayload = new JSONObject();
            try {
                telemetryPayload.put("orientation_source", sourceName);
            } catch (JSONException ignored) {
            }
            Telemetry.record("panorama_calibration_completed", telemetryPayload);
        }, error -> {
            calibrationPersisting = false;
            reportError(error.getMessage() == null ? error.getClass().getSimpleName() : error.getMessage());
        });
    }

    private void failPendingCapture(String message) {
        if (pendingFrame == null) return;
        String frameId = pendingFrame.getFrameId();
        JSONObject telemetryPayload = new JSONObject();
        try {
            if (message != null) {
                telemetryPayload.put("error", message.length() > 200
                        ? message.substring(0, 200) : message);
            }
        } catch (JSONException ignored) {
        }
        Telemetry.record("panorama_frame_failed", telemetryPayload);
        acknowledgePendingCapture();
        String sessionId = session != null ? session.getSessionId() : null;
        if (sessionId == null) {
            captureRequesting = false;
            return;
        }
        execute(() -> {
            repository.markFrameFailed(frameId);
            return loadUpdate(repository.getSession(sessionId));
        }, update -> {
            session = update.session;
            captureRequesting = false;
            notifySession(update);
            reportError(message);
        });
    }

    private void acknowledgePendingCapture() {
        if (pendingCameraTask != null && pendingFrame != null) {
            pendingCameraTask.acknowledgeCaptureRequest(pendingFrame.getFrameId());
        }
        pendingFrame = null;
        pendingCameraTask = null;
    }

    private boolean isPendingFrame(String frameId) {
        return pendingFrame != null && pendingFrame.getFrameId().equals(frameId);
    }

    private void finishWithState(String nextState) {
        orientationTracker.stop();
        calibrationPending = false;
        calibrationPersisting = false;
        String sessionId = session.getSessionId();
        execute(() -> {
            repository.transitionState(sessionId, nextState);
            return loadUpdate(repository.getSession(sessionId));
        }, update -> {
            session = update.session;
            notifySession(update);
        });
    }

    private void refreshSession() {
        if (session == null) return;
        String sessionId = session.getSessionId();
        execute(() -> loadUpdate(repository.getSession(sessionId)), update -> {
            session = update.session;
            notifySession(update);
        });
    }

    private SessionUpdate loadUpdate(PanoramaSession updatedSession) {
        if (updatedSession == null) return null;
        int savedFrameCount = 0;
        for (PanoramaFrame frame : repository.getFrames(updatedSession.getSessionId())) {
            if (PanoramaFrame.STATUS_SAVED.equals(frame.getCaptureStatus())) savedFrameCount++;
        }
        return new SessionUpdate(updatedSession, savedFrameCount);
    }

    private void notifySession(SessionUpdate update) {
        Listener currentListener = listener;
        if (currentListener != null) {
            currentListener.onSessionChanged(update == null ? null : update.session,
                    update == null ? 0 : update.savedFrameCount);
        }
    }

    private void notifyOrientation(OrientationTracker.Reading reading) {
        Listener currentListener = listener;
        if (currentListener != null) {
            currentListener.onOrientationChanged(source, reading, calibrationOffsetYaw,
                    calibrationOffsetPitch, calibrationOffsetRoll);
        }
    }

    private void reportError(String message) {
        Listener currentListener = listener;
        if (currentListener != null) currentListener.onError(message);
    }

    private <T> void execute(Callable<T> operation, Consumer<T> completion) {
        execute(operation, completion, error -> reportError(error.getMessage() == null
            ? error.getClass().getSimpleName() : error.getMessage()));
        }

        private <T> void execute(Callable<T> operation, Consumer<T> completion,
                     Consumer<Exception> failure) {
        if (closed) return;
        worker.execute(() -> {
            try {
                T result = operation.call();
                mainHandler.post(() -> {
                    if (!closed) completion.accept(result);
                });
            } catch (Exception error) {
                mainHandler.post(() -> {
                    if (!closed) failure.accept(error);
                });
            }
        });
    }

    private static boolean isTerminal(String state) {
        return PanoramaSession.STATE_COMPLETED.equals(state)
                || PanoramaSession.STATE_FAILED.equals(state)
                || PanoramaSession.STATE_CANCELLED.equals(state);
    }
}
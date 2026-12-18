package com.mraulio.gbcameramanager.ui.usbserial;

/**
 * Pure JVM state machine for the live camera self-timer (3 s / 10 s).
 *
 * The caller drives time: no Android Handler, no callbacks. The owner of this
 * class measures {@code elapsedMs} since {@link #arm(int)} and feeds it to
 * {@link #tick(long)} (e.g. from a postDelayed countdown, following the
 * mainHandler/removeCallbacks conventions of UsbSerialFragment).
 *
 * Design decisions:
 * - {@link #arm(int)} from EXPIRED re-arms directly: once the countdown has
 *   fired, starting a new one is an explicit, safe operation (no cancel
 *   needed). Arming while RUNNING throws IllegalStateException: the running
 *   countdown must be cancelled first.
 * - The timer expires exactly when {@code elapsedMs >= duration * 1000}.
 */
public class SelfTimerState {

    /** Supported countdown durations in seconds, ascending order. */
    public static final int[] DURATIONS = {3, 10};

    /** Sentinel duration meaning "self-timer disabled". */
    public static final int OFF = 0;

    /** Timer states, driven by the caller through tick(elapsedMs). */
    public enum State {IDLE, RUNNING, EXPIRED}

    private State state = State.IDLE;
    private int durationSeconds = OFF;

    /** Returns true when {@code seconds} is one of {@link #DURATIONS}. */
    public static boolean isSupportedDuration(int seconds) {
        for (int supported : DURATIONS) {
            if (supported == seconds) {
                return true;
            }
        }
        return false;
    }

    /**
     * Starts a countdown of {@code seconds} (must be a supported duration).
     * Allowed from IDLE and from EXPIRED (explicit re-arm); throws
     * IllegalStateException while RUNNING and IllegalArgumentException for an
     * unsupported duration (including {@link #OFF}).
     */
    public void arm(int seconds) {
        if (!isSupportedDuration(seconds)) {
            throw new IllegalArgumentException("Unsupported self-timer duration: " + seconds + " s");
        }
        if (state == State.RUNNING) {
            throw new IllegalStateException("Cancel the running self-timer before arming a new one");
        }
        state = State.RUNNING;
        durationSeconds = seconds;
    }

    /**
     * Applies elapsed time (ms since arm) and returns the resulting state.
     * A RUNNING timer transitions to EXPIRED once
     * {@code elapsedMs >= durationSeconds * 1000}; EXPIRED is sticky until
     * cancel() or a new arm(). IDLE and EXPIRED never change on tick().
     */
    public State tick(long elapsedMs) {
        if (elapsedMs < 0L) {
            throw new IllegalArgumentException("elapsedMs must not be negative: " + elapsedMs);
        }
        if (state == State.RUNNING && elapsedMs >= durationSeconds * 1000L) {
            state = State.EXPIRED;
        }
        return state;
    }

    /** Returns to IDLE from any state; a no-op when already IDLE. */
    public void cancel() {
        state = State.IDLE;
        durationSeconds = OFF;
    }

    /**
     * Remaining milliseconds for a RUNNING timer at {@code elapsedMs},
     * clamped to 0 once the duration is reached. Returns 0 in IDLE and
     * EXPIRED.
     */
    public long getRemainingMs(long elapsedMs) {
        if (state != State.RUNNING) {
            return 0L;
        }
        return Math.max(0L, durationSeconds * 1000L - elapsedMs);
    }

    public State getState() {
        return state;
    }

    /** Armed duration in seconds, or {@link #OFF} when not armed. */
    public int getDurationSeconds() {
        return durationSeconds;
    }
}

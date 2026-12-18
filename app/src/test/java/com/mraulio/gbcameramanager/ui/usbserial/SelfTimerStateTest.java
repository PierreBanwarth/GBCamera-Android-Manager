package com.mraulio.gbcameramanager.ui.usbserial;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * Unit tests for the pure-JVM self-timer state machine of the live camera.
 */
public class SelfTimerStateTest {

    // --- Static duration support -------------------------------------------------

    @Test
    public void supportsExactlyThreeAndTenSeconds() {
        assertTrue(SelfTimerState.isSupportedDuration(3));
        assertTrue(SelfTimerState.isSupportedDuration(10));
    }

    @Test
    public void rejectsUnsupportedDurations() {
        assertFalse(SelfTimerState.isSupportedDuration(SelfTimerState.OFF));
        assertFalse(SelfTimerState.isSupportedDuration(1));
        assertFalse(SelfTimerState.isSupportedDuration(5));
        assertFalse(SelfTimerState.isSupportedDuration(-3));
    }

    @Test
    public void durationsConstantHoldsThreeAndTenSeconds() {
        assertEquals(2, SelfTimerState.DURATIONS.length);
        assertEquals(3, SelfTimerState.DURATIONS[0]);
        assertEquals(10, SelfTimerState.DURATIONS[1]);
        assertEquals(0, SelfTimerState.OFF);
    }

    // --- arm / tick / expire cycle ------------------------------------------------

    @Test
    public void startsIdleAndStaysIdleWithoutArm() {
        SelfTimerState timer = new SelfTimerState();
        assertEquals(SelfTimerState.State.IDLE, timer.getState());
        assertEquals(SelfTimerState.State.IDLE, timer.tick(60_000L));
        assertEquals(0L, timer.getRemainingMs(60_000L));
        assertEquals(SelfTimerState.OFF, timer.getDurationSeconds());
    }

    @Test
    public void armTickExpiredCycleForThreeSeconds() {
        SelfTimerState timer = new SelfTimerState();
        timer.arm(3);
        assertEquals(SelfTimerState.State.RUNNING, timer.getState());
        assertEquals(3, timer.getDurationSeconds());
        assertEquals(SelfTimerState.State.RUNNING, timer.tick(0L));
        assertEquals(SelfTimerState.State.RUNNING, timer.tick(2_999L));
        assertEquals(SelfTimerState.State.EXPIRED, timer.tick(3_000L));
        // EXPIRED is sticky until cancel() or a new arm().
        assertEquals(SelfTimerState.State.EXPIRED, timer.tick(10_000L));
        assertEquals(0L, timer.getRemainingMs(10_000L));
    }

    @Test
    public void armTickExpiredCycleForTenSeconds() {
        SelfTimerState timer = new SelfTimerState();
        timer.arm(10);
        assertEquals(SelfTimerState.State.RUNNING, timer.tick(9_999L));
        assertEquals(SelfTimerState.State.EXPIRED, timer.tick(10_000L));
    }

    @Test
    public void exactExpirationBoundaryForThreeSeconds() {
        SelfTimerState timer = new SelfTimerState();
        timer.arm(3);
        assertEquals(SelfTimerState.State.RUNNING, timer.tick(2_999L));
        assertEquals(SelfTimerState.State.EXPIRED, timer.tick(3_000L));
    }

    @Test
    public void exactExpirationBoundaryForTenSeconds() {
        SelfTimerState timer = new SelfTimerState();
        timer.arm(10);
        assertEquals(SelfTimerState.State.RUNNING, timer.tick(9_999L));
        assertEquals(SelfTimerState.State.EXPIRED, timer.tick(10_000L));
    }

    @Test
    public void armRejectsUnsupportedDuration() {
        SelfTimerState timer = new SelfTimerState();
        int[] invalid = {SelfTimerState.OFF, 1, 5, 30, -3};
        for (int seconds : invalid) {
            try {
                timer.arm(seconds);
                throw new AssertionError("arm(" + seconds + ") should have thrown");
            } catch (IllegalArgumentException expected) {
                // Still IDLE: the failed arm left no state behind.
                assertEquals(SelfTimerState.State.IDLE, timer.getState());
            }
        }
    }

    @Test
    public void armWhileRunningThrowsIllegalState() {
        SelfTimerState timer = new SelfTimerState();
        timer.arm(3);
        try {
            timer.arm(10);
            throw new AssertionError("arm while RUNNING should have thrown");
        } catch (IllegalStateException expected) {
            // The running countdown is untouched.
            assertEquals(SelfTimerState.State.RUNNING, timer.getState());
            assertEquals(3, timer.getDurationSeconds());
        }
    }

    @Test
    public void tickRejectsNegativeElapsed() {
        SelfTimerState timer = new SelfTimerState();
        timer.arm(3);
        try {
            timer.tick(-1L);
            throw new AssertionError("tick(-1) should have thrown");
        } catch (IllegalArgumentException expected) {
            assertEquals(SelfTimerState.State.RUNNING, timer.getState());
        }
    }

    // --- Remaining time -----------------------------------------------------------

    @Test
    public void remainingMsCountsDownAndClampsAtZero() {
        SelfTimerState timer = new SelfTimerState();
        timer.arm(10);
        assertEquals(10_000L, timer.getRemainingMs(0L));
        assertEquals(7_500L, timer.getRemainingMs(2_500L));
        assertEquals(1L, timer.getRemainingMs(9_999L));
        assertEquals(0L, timer.getRemainingMs(10_000L));
        assertEquals(0L, timer.getRemainingMs(60_000L));
        // Clamping does not expire the timer by itself; only tick() does.
        assertEquals(SelfTimerState.State.RUNNING, timer.getState());
    }

    // --- Cancel from every state ---------------------------------------------------

    @Test
    public void cancelFromIdleIsANoOp() {
        SelfTimerState timer = new SelfTimerState();
        timer.cancel();
        assertEquals(SelfTimerState.State.IDLE, timer.getState());
        assertEquals(SelfTimerState.OFF, timer.getDurationSeconds());
    }

    @Test
    public void cancelFromRunningReturnsToIdle() {
        SelfTimerState timer = new SelfTimerState();
        timer.arm(3);
        timer.tick(1_000L);
        timer.cancel();
        assertEquals(SelfTimerState.State.IDLE, timer.getState());
        assertEquals(SelfTimerState.OFF, timer.getDurationSeconds());
        assertEquals(0L, timer.getRemainingMs(1_000L));
        // Ticks after cancel keep the timer idle, whatever the elapsed value.
        assertEquals(SelfTimerState.State.IDLE, timer.tick(60_000L));
    }

    @Test
    public void cancelFromExpiredReturnsToIdle() {
        SelfTimerState timer = new SelfTimerState();
        timer.arm(3);
        timer.tick(3_000L);
        assertEquals(SelfTimerState.State.EXPIRED, timer.getState());
        timer.cancel();
        assertEquals(SelfTimerState.State.IDLE, timer.getState());
        assertEquals(SelfTimerState.OFF, timer.getDurationSeconds());
    }

    // --- Re-arm after expiration ----------------------------------------------------

    @Test
    public void rearmAfterExpirationRestartsTheCountdown() {
        SelfTimerState timer = new SelfTimerState();
        timer.arm(3);
        timer.tick(3_000L);
        assertEquals(SelfTimerState.State.EXPIRED, timer.getState());
        // Re-arm directly from EXPIRED (documented design decision).
        timer.arm(10);
        assertEquals(SelfTimerState.State.RUNNING, timer.getState());
        assertEquals(10, timer.getDurationSeconds());
        assertEquals(SelfTimerState.State.RUNNING, timer.tick(9_999L));
        assertEquals(SelfTimerState.State.EXPIRED, timer.tick(10_000L));
    }

    @Test
    public void armAfterCancelWorksFromIdle() {
        SelfTimerState timer = new SelfTimerState();
        timer.arm(3);
        timer.cancel();
        timer.arm(10);
        assertEquals(SelfTimerState.State.RUNNING, timer.getState());
        assertEquals(10, timer.getDurationSeconds());
    }
}

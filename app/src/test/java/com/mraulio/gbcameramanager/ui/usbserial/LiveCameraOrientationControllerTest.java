package com.mraulio.gbcameramanager.ui.usbserial;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class LiveCameraOrientationControllerTest {
    private static final float G = 9.81f;

    @Test
    public void accelerometerDirectionsMapToQuadrants() {
        // The accelerometer reports the proper acceleration, pointing from the
        // ground toward the sky. Portrait upright: the device Y axis points up.
        assertEquals(0, LiveCameraOrientationController.deviceQuadrant(0, G, 0, -1));
        // Top edge to the left (90 degrees counterclockwise): X points up.
        assertEquals(1, LiveCameraOrientationController.deviceQuadrant(G, 0, 0, -1));
        // Upside down: Y points toward the ground.
        assertEquals(2, LiveCameraOrientationController.deviceQuadrant(0, -G, 0, -1));
        // Top edge to the right.
        assertEquals(3, LiveCameraOrientationController.deviceQuadrant(-G, 0, 0, -1));
    }

    @Test
    public void hysteresisHoldsUntilNearTheNewCentre() {
        // 50 degrees from portrait: 40 from the quadrant-1 centre, outside the
        // switch tolerance, so quadrant 0 holds.
        assertEquals(0, LiveCameraOrientationController.deviceQuadrant(
                G * (float) Math.sin(Math.toRadians(50)),
                G * (float) Math.cos(Math.toRadians(50)), 0, 0));
        // 60 degrees from portrait: 30 from the quadrant-1 centre, close
        // enough to switch.
        assertEquals(1, LiveCameraOrientationController.deviceQuadrant(
                G * (float) Math.sin(Math.toRadians(60)),
                G * (float) Math.cos(Math.toRadians(60)), 0, 0));
    }

    @Test
    public void flatPhoneHoldsTheCurrentQuadrant() {
        assertEquals(2, LiveCameraOrientationController.deviceQuadrant(0.2f, 0.2f, G, 2));
    }

    @Test
    public void freeFallHoldsTheCurrentQuadrant() {
        assertEquals(1, LiveCameraOrientationController.deviceQuadrant(0.1f, 0.1f, 0.1f, 1));
    }

    @Test
    public void firstReadingAdoptsTheNearestQuadrant() {
        // 40 degrees off portrait: no previous quadrant, adopt the nearest.
        assertEquals(0, LiveCameraOrientationController.deviceQuadrant(
                G * (float) Math.sin(Math.toRadians(40)),
                G * (float) Math.cos(Math.toRadians(40)), 0, -1));
    }
}

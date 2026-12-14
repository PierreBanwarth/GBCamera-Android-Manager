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
        // In-plane share under the residual threshold: no usable direction.
        assertEquals(2, LiveCameraOrientationController.deviceQuadrant(0.2f, 0.2f, G, 2));
    }

    @Test
    public void flatOnATiltedDeskAdoptsTheResidualQuadrant() {
        // The phone rests on a desk (large z) but the surface tilt gives a
        // decisive in-plane direction near the quadrant-1 centre: the
        // viewfinder must follow the chosen grip instead of freezing.
        assertEquals(1, LiveCameraOrientationController.deviceQuadrant(0.6f, 0.1f, G, 2));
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

    @Test
    public void rotationLockAppliesTheWholeTilt() {
        // Display rotation 0: the content turns by the physical tilt alone,
        // counterclockwise tilts need clockwise content rotations.
        assertEquals(0, LiveCameraOrientationController.previewRotation(0, 0));
        assertEquals(90, LiveCameraOrientationController.previewRotation(1, 0));
        assertEquals(180, LiveCameraOrientationController.previewRotation(2, 0));
        assertEquals(270, LiveCameraOrientationController.previewRotation(3, 0));
    }

    @Test
    public void followedLandscapeNeedsNoExtraRotation() {
        // Auto-rotate on: the display rotation (counterclockwise, like the
        // quadrant) already followed the tilt, so the content stays put in
        // its view in both landscape directions.
        assertEquals(0, LiveCameraOrientationController.previewRotation(1, 1));
        assertEquals(0, LiveCameraOrientationController.previewRotation(3, 3));
        assertEquals(0, LiveCameraOrientationController.previewRotation(2, 2));
    }

    @Test
    public void laggingDisplayRotationCompensatesTheMismatch() {
        // The tilt reached landscape (top edge left, quadrant 1) while the
        // display is still portrait: rotate the content by the tilt. When the
        // system then rotates the display (rotation 1), the content comes
        // back upright.
        assertEquals(90, LiveCameraOrientationController.previewRotation(1, 0));
        assertEquals(0, LiveCameraOrientationController.previewRotation(1, 1));
        // Same for the other landscape direction (top edge right, quadrant 3).
        assertEquals(270, LiveCameraOrientationController.previewRotation(3, 0));
        assertEquals(0, LiveCameraOrientationController.previewRotation(3, 3));
    }
}

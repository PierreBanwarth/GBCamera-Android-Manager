package com.mraulio.gbcameramanager.gbxcart;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class PhoneCameraSimulatorTest {

    @Test
    public void backCameraFramesAreUprightInEveryScreenOrientation() {
        // A 90-degree mounting needs a clockwise 90 rotation to display
        // upright in portrait, and nothing at all in landscape: the display
        // itself carries the rotation, the frame goes through untouched.
        assertEquals(90, PhoneCameraSimulator.frameRotationFor(90, false, 0));
        assertEquals(0, PhoneCameraSimulator.frameRotationFor(90, false, 1));
        assertEquals(270, PhoneCameraSimulator.frameRotationFor(90, false, 2));
        assertEquals(180, PhoneCameraSimulator.frameRotationFor(90, false, 3));
    }

    @Test
    public void frontCameraMirrorsTheDisplayRotationTerm() {
        // A 270-degree mounting (common on front modules): portrait matches
        // the back camera, but the mirrored lens ADDS the display rotation —
        // with the back formula the landscape preview comes out upside down.
        assertEquals(270, PhoneCameraSimulator.frameRotationFor(270, true, 0));
        assertEquals(0, PhoneCameraSimulator.frameRotationFor(270, true, 1));
        assertEquals(90, PhoneCameraSimulator.frameRotationFor(270, true, 2));
        assertEquals(180, PhoneCameraSimulator.frameRotationFor(270, true, 3));
    }

    @Test
    public void rotationsNormalizeIntoZeroThroughThreeHundredFiftyNine() {
        assertEquals(90, PhoneCameraSimulator.frameRotationFor(450, false, 0));
        assertEquals(0, PhoneCameraSimulator.frameRotationFor(90, false, 5));
    }

    @Test
    public void displayRotationUpdatesTheBakedFrameRotation() {
        PhoneCameraSimulator simulator = new PhoneCameraSimulator();
        // Before start() no sensor orientation is known; start() sets the
        // 90-degree default and the rotation follows the display from there.
        simulator.setDisplayRotation(1);
        assertEquals(0, simulator.getFrameRotation());
        simulator.setDisplayRotation(3);
        assertEquals(180, simulator.getFrameRotation());
        simulator.setDisplayRotation(0);
        assertEquals(90, simulator.getFrameRotation());
    }
}

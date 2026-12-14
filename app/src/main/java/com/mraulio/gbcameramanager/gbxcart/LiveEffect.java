package com.mraulio.gbcameramanager.gbxcart;

/** Immutable effect selection, shared between capture, preview and recording. */
public final class LiveEffect {
    public enum Mode { NONE, FADE, TRAIL, LUMA }

    public final Mode mode;
    public final int strength;

    public LiveEffect(Mode mode, int strength) {
        if (mode == null || strength < 0 || strength > 100) {
            throw new IllegalArgumentException("Invalid live effect");
        }
        this.mode = mode;
        this.strength = strength;
    }
}

package com.mraulio.gbcameramanager.gbxcart;

import static org.junit.Assert.*;

import org.junit.Test;

public class AudioGainControllerTest {
    private static byte[] tone(int amplitude, int samples) {
        byte[] pcm = new byte[samples * 2];
        for (int i = 0; i < samples; i++) {
            int value = (int) Math.round(amplitude * Math.sin(i * 0.2));
            pcm[2 * i] = (byte) value;
            pcm[2 * i + 1] = (byte) (value >> 8);
        }
        return pcm;
    }

    private static int peak(byte[] pcm) {
        int peak = 0;
        for (int i = 0; i < pcm.length / 2; i++) {
            peak = Math.max(peak, Math.abs((short) ((pcm[2 * i] & 0xff) | (pcm[2 * i + 1] << 8))));
        }
        return peak;
    }

    @Test
    public void loudInputIsAttenuatedImmediately() {
        AudioGainController controller = new AudioGainController();
        byte[] pcm = tone(32767, 1024);
        controller.process(pcm, pcm.length);
        assertTrue(controller.getGain() < 0.6f);
        assertTrue(peak(pcm) <= 32767);
    }

    @Test
    public void quietInputGainRisesButStaysBounded() {
        AudioGainController controller = new AudioGainController();
        for (int i = 0; i < 2000; i++) {
            byte[] pcm = tone(2000, 1024);
            controller.process(pcm, pcm.length);
        }
        assertTrue(controller.getGain() > 1.5f);
        assertTrue(controller.getGain() <= 4f);
    }

    @Test
    public void silenceKeepsGainUnchanged() {
        AudioGainController controller = new AudioGainController();
        byte[] pcm = new byte[2048];
        controller.process(pcm, pcm.length);
        assertEquals(1f, controller.getGain(), 0f);
    }

    @Test
    public void suddenBurstAfterQuietDoesNotClip() {
        AudioGainController controller = new AudioGainController();
        for (int i = 0; i < 300; i++) {
            byte[] quiet = tone(1500, 1024);
            controller.process(quiet, quiet.length);
        }
        byte[] burst = tone(32767, 1024);
        controller.process(burst, burst.length);
        assertTrue(peak(burst) < 32767 * 0.6);
    }
}

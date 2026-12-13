package com.lanchess.client.ui;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SoundsTest {

    @Test
    void everyEffectRendersAShortNormalizedClip() {
        for (Sounds.Effect e : Sounds.Effect.values()) {
            double[] s = Sounds.render(e);
            double seconds = s.length / Sounds.RATE;
            assertTrue(seconds > 0.03 && seconds < 1.5, e + " length " + seconds);
            double peak = 0;
            for (double v : s) {
                assertTrue(Double.isFinite(v), e + " has a non-finite sample");
                peak = Math.max(peak, Math.abs(v));
            }
            assertEquals(0.85, peak, 1e-9, e + " peak");
            assertEquals(s.length * 2, Sounds.toBytes(s).length);
        }
    }

    @Test
    void playingWithoutInitOrDeviceIsSilent() {
        assertDoesNotThrow(() -> {
            for (Sounds.Effect e : Sounds.Effect.values()) Sounds.play(e);
        });
    }
}

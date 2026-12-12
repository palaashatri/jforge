package atri.palaash.jforge.engine.random;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

class LatentNoiseTest {

    @Test
    void sameSeedGivesTheSameNoise() {
        assertArrayEquals(LatentNoise.gaussian(42, 256), LatentNoise.gaussian(42, 256));
    }

    @Test
    void differentSeedsDiffer() {
        assertFalse(java.util.Arrays.equals(LatentNoise.gaussian(1, 256), LatentNoise.gaussian(2, 256)));
    }

    @Test
    void followsJavaRandomSoSavedSeedsStillReproduce() {
        java.util.Random random = new java.util.Random(7);
        float[] noise = LatentNoise.gaussian(7, 2);
        assertEquals((float) random.nextGaussian(), noise[0]);
        assertEquals((float) random.nextGaussian(), noise[1]);
    }
}

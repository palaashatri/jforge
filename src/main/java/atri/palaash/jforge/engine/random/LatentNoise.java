package atri.palaash.jforge.engine.random;

import java.util.Random;

/**
 * Deterministic latent-noise generation. Given the same seed, channel
 * count, and latent size, this always produces the identical noise tensor
 * on the same JVM/Zing implementation — the reproducibility foundation for
 * seeded generation.
 */
public final class LatentNoise {

    private LatentNoise() {
    }

    /**
     * Unit Gaussian noise for a flat NCHW latent tensor.
     *
     * @param seed  the seed (must be explicit; use {@link #freshSeed()} for random)
     * @param count channels * height * width
     * @return noise values
     */
    public static float[] gaussian(long seed, int count) {
        Random random = new Random(seed);
        float[] values = new float[count];
        for (int i = 0; i < count; i++) {
            values[i] = (float) random.nextGaussian();
        }
        return values;
    }

    /**
     * Create a fresh unpredictable seed.
     *
     * @return a random long seed
     */
    public static long freshSeed() {
        return java.util.concurrent.ThreadLocalRandom.current().nextLong();
    }
}
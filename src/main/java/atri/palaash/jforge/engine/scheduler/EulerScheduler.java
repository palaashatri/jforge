package atri.palaash.jforge.engine.scheduler;

/** Euler discrete sampling in sigma space, as in Diffusers' {@code EulerDiscreteScheduler}. */
public final class EulerScheduler implements Scheduler {

    private final double[] timesteps;
    private final float[] sigmas;
    private final float initNoiseSigma;

    public EulerScheduler(SchedulerConfig config, int steps) {
        float[] alphas = config.alphaCumprod();
        this.timesteps = config.timesteps(steps);
        this.sigmas = new float[steps + 1];
        for (int i = 0; i < steps; i++) {
            int low = (int) Math.floor(timesteps[i]);
            int high = Math.min(low + 1, alphas.length - 1);
            double fraction = timesteps[i] - low;
            sigmas[i] = (float) (sigma(alphas[low]) * (1 - fraction) + sigma(alphas[high]) * fraction);
        }
        float max = sigmas[0];
        this.initNoiseSigma = "leading".equals(config.timestepSpacing())
                ? (float) Math.sqrt(max * max + 1)
                : max;
    }

    private static double sigma(double alpha) {
        return Math.sqrt((1 - alpha) / alpha);
    }

    @Override
    public int steps() {
        return timesteps.length;
    }

    @Override
    public float timestep(int i) {
        return (float) timesteps[i];
    }

    @Override
    public float initNoiseSigma() {
        return initNoiseSigma;
    }

    @Override
    public float inputScale(int i) {
        return (float) (1.0 / Math.sqrt(sigmas[i] * sigmas[i] + 1.0));
    }

    @Override
    public void step(int i, float[] latents, float[] noise) {
        float dt = sigmas[i + 1] - sigmas[i];
        for (int k = 0; k < latents.length; k++) {
            latents[k] += dt * noise[k];
        }
    }
}

package atri.palaash.jforge.engine.scheduler;

/** Deterministic DDIM (eta 0), as in Diffusers' {@code DDIMScheduler} without sample clipping. */
public final class DdimScheduler implements Scheduler {

    private final float[] alphas;
    private final double[] timesteps;
    private final int stride;
    private final boolean setAlphaToOne;

    public DdimScheduler(SchedulerConfig config, int steps) {
        this.alphas = config.alphaCumprod();
        this.timesteps = config.timesteps(steps);
        this.stride = config.trainTimesteps() / steps;
        this.setAlphaToOne = config.setAlphaToOne();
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
    public void step(int i, float[] latents, float[] noise) {
        int t = (int) Math.rint(timesteps[i]);
        int previous = t - stride;
        double alpha = alphas[t];
        double alphaPrevious = previous >= 0 ? alphas[previous] : setAlphaToOne ? 1.0 : alphas[0];
        float sqrtAlpha = (float) Math.sqrt(alpha);
        float sqrtBeta = (float) Math.sqrt(1 - alpha);
        float sqrtAlphaPrevious = (float) Math.sqrt(alphaPrevious);
        float sqrtBetaPrevious = (float) Math.sqrt(1 - alphaPrevious);
        for (int k = 0; k < latents.length; k++) {
            float original = (latents[k] - sqrtBeta * noise[k]) / sqrtAlpha;
            latents[k] = sqrtAlphaPrevious * original + sqrtBetaPrevious * noise[k];
        }
    }
}

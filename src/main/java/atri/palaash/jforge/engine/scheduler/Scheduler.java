package atri.palaash.jforge.engine.scheduler;

/**
 * A denoising schedule for one run. Latents are a flat NCHW float array that
 * {@link #step} updates in place.
 */
public interface Scheduler {

    /** @return number of denoising steps */
    int steps();

    /** @return the timestep value fed to the model at step {@code i} */
    float timestep(int i);

    /** @return factor applied to unit Gaussian noise to make the initial latents */
    default float initNoiseSigma() {
        return 1f;
    }

    /** @return factor applied to the latents before they enter the model at step {@code i} */
    default float inputScale(int i) {
        return 1f;
    }

    /**
     * Advance the latents by one step.
     *
     * @param i           step index
     * @param latents     current latents, replaced with the next ones
     * @param modelOutput the model's (guided) prediction, same length as {@code latents}
     */
    void step(int i, float[] latents, float[] modelOutput);
}

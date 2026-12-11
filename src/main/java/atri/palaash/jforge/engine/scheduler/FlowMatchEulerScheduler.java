package atri.palaash.jforge.engine.scheduler;

/** Flow-matching Euler with a shifted sigma schedule (SD 3.x). */
public final class FlowMatchEulerScheduler implements Scheduler {

    private final float[] sigmas;

    public FlowMatchEulerScheduler(float shift, int steps) {
        this.sigmas = new float[steps + 1];
        for (int i = 0; i <= steps; i++) {
            float t = 1f - (float) i / steps;
            sigmas[i] = shift * t / (1f + (shift - 1f) * t);
        }
    }

    @Override
    public int steps() {
        return sigmas.length - 1;
    }

    @Override
    public float timestep(int i) {
        return sigmas[i] * 1000f;
    }

    @Override
    public void step(int i, float[] latents, float[] velocity) {
        float dt = sigmas[i + 1] - sigmas[i];
        for (int k = 0; k < latents.length; k++) {
            latents[k] += dt * velocity[k];
        }
    }
}

package atri.palaash.jforge.engine.scheduler;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Expected values come from diffusers 0.43.0 (DDIMScheduler and
 * EulerDiscreteScheduler with SD's scaled_linear betas), run on the same
 * three-element sample with a constant noise prediction. Do not regenerate
 * them from the Java code.
 */
class SchedulerReferenceTest {

    private static final float[] SAMPLE = {0.5f, -1.0f, 2.0f};
    private static final float[] NOISE = {0.1f, 0.2f, -0.3f};

    @Test
    void alphaCumprodUsesScaledLinearBetas() {
        float[] a = SchedulerConfig.STABLE_DIFFUSION.alphaCumprod();
        assertEquals(0.99915f, a[0], 1e-5f);
        assertEquals(0.276332f, a[500], 1e-5f);
        assertEquals(0.0046601f, a[999], 1e-6f);
    }

    @Test
    void ddimMatchesDiffusers() {
        Scheduler s = new DdimScheduler(SchedulerConfig.STABLE_DIFFUSION, 5);
        assertTimesteps(s, 801, 601, 401, 201, 1);
        assertEquals(1f, s.initNoiseSigma());
        assertArrayEquals(new float[]{2.104033f, -6.249303f, 11.988297f}, runLoop(s), 1e-3f);
    }

    @Test
    void turboEulerUsesTrailingStepsAndScalesNoiseAndInput() {
        Scheduler s = new EulerScheduler(spacing("trailing", 1), 4);
        assertTimesteps(s, 999, 749, 499, 249);
        assertEquals(14.61465f, s.initNoiseSigma(), 1e-4f);
        assertArrayEquals(new float[]{5.845859f, -17.537575f, 33.613689f}, runLoop(s), 2e-3f);
        assertEquals(1f / (float) Math.sqrt(14.61465 * 14.61465 + 1), s.inputScale(0), 1e-6f);
        assertEquals(1f / (float) Math.sqrt(0.69321 * 0.69321 + 1), s.inputScale(3), 1e-5f);
    }

    @Test
    void singleStepTurboStartsAtTheLastTrainingStep() {
        Scheduler s = new EulerScheduler(spacing("trailing", 1), 1);
        assertTimesteps(s, 999);
        assertArrayEquals(new float[]{5.845859f, -17.537577f, 33.613689f}, runLoop(s), 2e-3f);
    }

    @Test
    void leadingEulerMatchesDiffusers() {
        Scheduler s = new EulerScheduler(spacing("leading", 1), 5);
        assertTimesteps(s, 801, 601, 401, 201, 1);
        assertEquals(5.230909f, s.initNoiseSigma(), 1e-4f);
        assertArrayEquals(new float[]{2.102011f, -6.257795f, 12.002148f}, runLoop(s), 1e-3f);
    }

    @Test
    void linspaceEulerKeepsFractionalTimesteps() {
        Scheduler s = new EulerScheduler(spacing("linspace", 0), 3);
        assertTimesteps(s, 999f, 499.5f, 0f);
        assertArrayEquals(new float[]{5.845859f, -17.537577f, 33.613689f}, runLoop(s), 2e-3f);
    }

    @Test
    void readsScheduleSettingsFromTheModelsConfig(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("scheduler_config.json");
        Files.writeString(file, "{\"beta_schedule\":\"linear\",\"timestep_spacing\":\"trailing\",\"steps_offset\":0}");
        SchedulerConfig config = SchedulerConfig.load(file, SchedulerConfig.STABLE_DIFFUSION);
        assertEquals("trailing", config.timestepSpacing());
        assertEquals("linear", config.betaSchedule());
        assertEquals(0.00085, config.betaStart());
    }

    @Test
    void refusesPredictionTypesItCannotSample(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("scheduler_config.json");
        Files.writeString(file, "{\"prediction_type\":\"v_prediction\"}");
        assertThrows(java.io.IOException.class,
                () -> SchedulerConfig.load(file, SchedulerConfig.STABLE_DIFFUSION));
    }

    @Test
    void flowMatchKeepsTheShiftedSd3Schedule() {
        Scheduler s = new FlowMatchEulerScheduler(3.0f, 4);
        assertTimesteps(s, 1000f, 900f, 750f, 500f);
    }

    private static SchedulerConfig spacing(String spacing, int offset) {
        SchedulerConfig d = SchedulerConfig.STABLE_DIFFUSION;
        return new SchedulerConfig(d.trainTimesteps(), d.betaStart(), d.betaEnd(), d.betaSchedule(),
                spacing, offset, d.setAlphaToOne());
    }

    private static void assertTimesteps(Scheduler s, float... expected) {
        float[] actual = new float[s.steps()];
        for (int i = 0; i < actual.length; i++) {
            actual[i] = s.timestep(i);
        }
        assertArrayEquals(expected, actual, 1e-3f);
    }

    private static float[] runLoop(Scheduler s) {
        float[] x = SAMPLE.clone();
        for (int i = 0; i < x.length; i++) {
            x[i] *= s.initNoiseSigma();
        }
        for (int i = 0; i < s.steps(); i++) {
            s.step(i, x, NOISE);
        }
        return x;
    }
}

package atri.palaash.jforge.engine.scheduler;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * The parts of a Diffusers {@code scheduler_config.json} that decide the noise
 * schedule. Timestep spacing follows Diffusers.
 */
public record SchedulerConfig(
        int trainTimesteps,
        double betaStart,
        double betaEnd,
        String betaSchedule,
        String timestepSpacing,
        int stepsOffset,
        boolean setAlphaToOne) {

    /** Stable Diffusion 1.x / SDXL defaults. */
    public static final SchedulerConfig STABLE_DIFFUSION =
            new SchedulerConfig(1000, 0.00085, 0.012, "scaled_linear", "leading", 1, false);

    /** Distilled (Turbo) models: same betas, trailing spacing. */
    public static final SchedulerConfig TURBO =
            new SchedulerConfig(1000, 0.00085, 0.012, "scaled_linear", "trailing", 1, false);

    /**
     * Read a config file, taking anything it does not state from {@code defaults}.
     *
     * @param file     {@code scheduler_config.json}; may not exist
     * @param defaults values for missing keys
     * @return the effective config
     * @throws IOException if the file is unreadable or asks for something unsupported
     */
    public static SchedulerConfig load(Path file, SchedulerConfig defaults) throws IOException {
        if (!Files.isRegularFile(file)) {
            return defaults;
        }
        JsonNode json = new ObjectMapper().readTree(file.toFile());
        String prediction = json.path("prediction_type").asText("epsilon");
        if (!"epsilon".equals(prediction)) {
            throw new IOException("Unsupported prediction_type '" + prediction
                    + "': only epsilon-prediction models can be run.");
        }
        String betaSchedule = json.path("beta_schedule").asText(defaults.betaSchedule);
        if (!betaSchedule.equals("linear") && !betaSchedule.equals("scaled_linear")) {
            throw new IOException("Unsupported beta_schedule '" + betaSchedule + "'.");
        }
        return new SchedulerConfig(
                json.path("num_train_timesteps").asInt(defaults.trainTimesteps),
                json.path("beta_start").asDouble(defaults.betaStart),
                json.path("beta_end").asDouble(defaults.betaEnd),
                betaSchedule,
                json.path("timestep_spacing").asText(defaults.timestepSpacing),
                json.path("steps_offset").asInt(defaults.stepsOffset),
                json.path("set_alpha_to_one").asBoolean(defaults.setAlphaToOne));
    }

    /** @return cumulative product of (1 - beta) for every training timestep */
    public float[] alphaCumprod() {
        boolean scaled = "scaled_linear".equals(betaSchedule);
        double from = scaled ? Math.sqrt(betaStart) : betaStart;
        double to = scaled ? Math.sqrt(betaEnd) : betaEnd;
        float[] out = new float[trainTimesteps];
        double product = 1.0;
        for (int i = 0; i < trainTimesteps; i++) {
            double value = from + (to - from) * i / Math.max(1, trainTimesteps - 1);
            product *= 1.0 - (scaled ? value * value : value);
            out[i] = (float) product;
        }
        return out;
    }

    /**
     * @param steps number of inference steps
     * @return descending timesteps (fractional only for linspace spacing)
     */
    public double[] timesteps(int steps) {
        double[] out = new double[steps];
        for (int i = 0; i < steps; i++) {
            out[i] = switch (timestepSpacing) {
                case "trailing" -> Math.rint(trainTimesteps - i * ((double) trainTimesteps / steps)) - 1;
                case "linspace" -> steps == 1 ? 0 : (trainTimesteps - 1) * (double) (steps - 1 - i) / (steps - 1);
                default -> (steps - 1 - i) * (trainTimesteps / steps) + stepsOffset;
            };
            out[i] = Math.max(0, Math.min(trainTimesteps - 1, out[i]));
        }
        return out;
    }
}

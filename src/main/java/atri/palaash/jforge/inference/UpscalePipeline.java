package atri.palaash.jforge.inference;

import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OrtSession;
import ai.onnxruntime.TensorInfo;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.CancellationException;

/** Real-ESRGAN style upscaling, always tiled. */
final class UpscalePipeline {

    /** Tile used when the model accepts any size. */
    private static final int DYNAMIC_TILE = 256;
    private static final int MAX_PASSES = 3;

    private final OnnxSessions sessions;

    UpscalePipeline(OnnxSessions sessions) {
        this.sessions = sessions;
    }

    BufferedImage upscale(Path model, InferenceRequest request) throws Exception {
        String path = request.inputImagePath();
        if (path == null || path.isBlank()) {
            throw new IllegalArgumentException("Choose an image to upscale.");
        }
        BufferedImage current = ImageIO.read(new File(path));
        if (current == null) {
            throw new IllegalArgumentException("Unable to read input image: " + path);
        }
        String method = request.style() == null || request.style().isBlank() ? "Bicubic" : request.style();
        boolean multiPass = "ESRGAN Multi-Pass".equals(method);

        try (var lease = sessions.open(model)) {
            OrtSession session = lease.get();
            String input = session.getInputNames().iterator().next();
            long[] shape = ((TensorInfo) session.getInputInfo().get(input).getInfo()).getShape();
            int tileH = shape.length == 4 && shape[2] > 0 ? (int) shape[2] : DYNAMIC_TILE;
            int tileW = shape.length == 4 && shape[3] > 0 ? (int) shape[3] : DYNAMIC_TILE;
            String output = session.getOutputNames().iterator().next();

            TiledUpscaler.TileModel run = (pixels, w, h) -> {
                if (request.isCancelled()) {
                    throw new CancellationException();
                }
                try (OnnxTensor tensor = Tensors.floats(sessions.environment(), session, input, pixels, 1, 3, h, w)) {
                    return Tensors.run(session, Map.of(input, tensor), output).data();
                }
            };
            int passes = 0;
            do {
                request.reportProgress("Upscaling pass " + (passes + 1) + " from "
                        + current.getWidth() + "×" + current.getHeight() + "…");
                current = TiledUpscaler.upscale(current, run, tileW, tileH);
                passes++;
            } while (multiPass && passes < MAX_PASSES
                    && (current.getWidth() < request.width() || current.getHeight() < request.height()));
        }
        if (request.width() > 0 && request.height() > 0) {
            current = ImageOps.resizeImage(current, request.width(), request.height(),
                    multiPass ? "Bicubic" : method);
        }
        return current;
    }
}

package atri.palaash.jforge.inference;

import org.junit.jupiter.api.Test;

import java.awt.image.BufferedImage;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TiledUpscalerTest {

    /** A 2x nearest-neighbour "model" that records the largest tile it was given. */
    private static final class Nearest implements TiledUpscaler.TileModel {
        int largest;

        @Override
        public float[] run(float[] in, int width, int height) {
            largest = Math.max(largest, Math.max(width, height));
            float[] out = new float[in.length * 4];
            for (int c = 0; c < 3; c++) {
                for (int y = 0; y < height * 2; y++) {
                    for (int x = 0; x < width * 2; x++) {
                        out[c * width * height * 4 + y * width * 2 + x] = in[c * width * height + y / 2 * width + x / 2];
                    }
                }
            }
            return out;
        }
    }

    @Test
    void tilesAreBoundedAndStitchWithoutSeams() throws Exception {
        BufferedImage input = noise(613, 301);
        Nearest model = new Nearest();
        BufferedImage output = TiledUpscaler.upscale(input, model, 128, 128);

        assertTrue(model.largest <= 128, "tile was " + model.largest);
        assertEquals(1226, output.getWidth());
        assertEquals(602, output.getHeight());
        for (int y = 0; y < output.getHeight(); y++) {
            for (int x = 0; x < output.getWidth(); x++) {
                assertEquals(input.getRGB(x / 2, y / 2), output.getRGB(x, y), x + "," + y);
            }
        }
    }

    @Test
    void padsImagesSmallerThanAFixedTile() throws Exception {
        Nearest model = new Nearest();
        BufferedImage output = TiledUpscaler.upscale(noise(20, 10), model, 64, 64);
        assertEquals(64, model.largest);
        assertEquals(40, output.getWidth());
        assertEquals(20, output.getHeight());
    }

    private static BufferedImage noise(int w, int h) {
        BufferedImage image = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Random random = new Random(1);
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                image.setRGB(x, y, random.nextInt(0xFFFFFF));
            }
        }
        return image;
    }
}

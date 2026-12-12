package atri.palaash.jforge.inference;

import java.awt.image.BufferedImage;

/**
 * Runs an upscaling model over overlapping tiles and cross-fades the seams, so
 * memory use does not grow with the input image.
 */
final class TiledUpscaler {

    @FunctionalInterface
    interface TileModel {
        /**
         * @param nchw planar RGB in [0, 1], {@code 3 * width * height}
         * @return planar RGB at an integer multiple of the input size
         */
        float[] run(float[] nchw, int width, int height) throws Exception;
    }

    private TiledUpscaler() {
    }

    static BufferedImage upscale(BufferedImage input, TileModel model, int tileW, int tileH) throws Exception {
        int width = input.getWidth();
        int height = input.getHeight();
        int overlapX = Math.max(1, tileW / 8);
        int overlapY = Math.max(1, tileH / 8);

        float[] sum = null;
        float[] weights = null;
        int scale = 0;
        for (int top : origins(height, tileH, overlapY)) {
            for (int left : origins(width, tileW, overlapX)) {
                float[] out = model.run(tile(input, left, top, tileW, tileH), tileW, tileH);
                if (scale == 0) {
                    scale = (int) Math.round(Math.sqrt(out.length / (3.0 * tileW * tileH)));
                    sum = new float[3 * width * scale * height * scale];
                    weights = new float[width * scale * height * scale];
                }
                int outW = width * scale;
                int copyW = Math.min(tileW, width - left) * scale;
                int copyH = Math.min(tileH, height - top) * scale;
                int plane = tileW * scale * tileH * scale;
                for (int y = 0; y < copyH; y++) {
                    float wy = ramp(y, copyH, overlapY * scale);
                    for (int x = 0; x < copyW; x++) {
                        float weight = wy * ramp(x, copyW, overlapX * scale);
                        int target = (top * scale + y) * outW + left * scale + x;
                        int source = y * tileW * scale + x;
                        weights[target] += weight;
                        for (int c = 0; c < 3; c++) {
                            sum[c * weights.length + target] += weight * out[c * plane + source];
                        }
                    }
                }
            }
        }
        for (int i = 0; i < sum.length; i++) {
            sum[i] /= weights[i % weights.length];
        }
        return ImageOps.fromUnitNchw(sum, width * scale, height * scale);
    }

    /** Tile start positions covering {@code length}; the last one ends at the edge. */
    private static int[] origins(int length, int tile, int overlap) {
        if (length <= tile) {
            return new int[]{0};
        }
        int step = tile - overlap;
        int count = (length - tile + step - 1) / step + 1;
        int[] out = new int[count];
        for (int i = 0; i < count; i++) {
            out[i] = Math.min(i * step, length - tile);
        }
        return out;
    }

    private static float ramp(int position, int length, int overlap) {
        return Math.min(1f, Math.min(position + 1, length - position) / (float) (overlap + 1));
    }

    /** Edge pixels are repeated where the tile reaches past the image. */
    private static float[] tile(BufferedImage image, int left, int top, int w, int h) {
        float[] out = new float[3 * w * h];
        for (int y = 0; y < h; y++) {
            int sy = Math.min(top + y, image.getHeight() - 1);
            for (int x = 0; x < w; x++) {
                int rgb = image.getRGB(Math.min(left + x, image.getWidth() - 1), sy);
                int i = y * w + x;
                out[i] = ((rgb >> 16) & 0xFF) / 255f;
                out[w * h + i] = ((rgb >> 8) & 0xFF) / 255f;
                out[2 * w * h + i] = (rgb & 0xFF) / 255f;
            }
        }
        return out;
    }
}

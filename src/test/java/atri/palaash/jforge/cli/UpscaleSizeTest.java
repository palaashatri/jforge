package atri.palaash.jforge.cli;

import atri.palaash.jforge.api.GenerationRequest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;

class UpscaleSizeTest {

    @Test
    void defaultsToFourTimesTheInputAndKeepsItsShape(@TempDir Path dir) throws Exception {
        Path image = dir.resolve("in.png");
        ImageIO.write(new BufferedImage(88, 64, BufferedImage.TYPE_INT_RGB), "png", image.toFile());
        GenerationRequest auto = JForgeCli.upscaleRequest("realesrgan", image, 0, 0);
        assertEquals(352, auto.width());
        assertEquals(256, auto.height());
        assertEquals(128, JForgeCli.upscaleRequest("realesrgan", image, 176, 0).height());
    }
}

package co.ehealth.scanneragent.driver;

import javax.imageio.ImageIO;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;

public final class ImageUtil {

    private ImageUtil() {
    }

    // Copies an SDK frame into a tightly packed, top-down 8-bit buffer. The SDK's
    // pitch can be wider than the image (row padding) and negative (rows stored
    // bottom-up); everything downstream (PNG, NFIQ2) wants neither.
    public static byte[] topDownGray(byte[] buffer, int width, int height, int pitch) {
        int stride = Math.abs(pitch == 0 ? width : pitch);
        byte[] out = new byte[width * height];
        for (int row = 0; row < height; row++) {
            int source = (pitch < 0 ? height - 1 - row : row) * stride;
            System.arraycopy(buffer, source, out, row * width, width);
        }
        return out;
    }

    public static BufferedImage grayImage(byte[] topDown, int width, int height) {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_BYTE_GRAY);
        image.getRaster().setDataElements(0, 0, width, height, topDown);
        return image;
    }

    public static byte[] toPng(BufferedImage image) {
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            ImageIO.write(image, "png", out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    // Preview frames and the whole-slap review image only — never the stored
    // per-finger images, which keep their full 500 ppi resolution.
    public static BufferedImage fitWithin(BufferedImage image, int maxWidth) {
        if (image.getWidth() <= maxWidth) {
            return image;
        }
        int height = Math.max(1, Math.round(image.getHeight() * (maxWidth / (float) image.getWidth())));
        BufferedImage scaled = new BufferedImage(maxWidth, height, BufferedImage.TYPE_BYTE_GRAY);
        Graphics2D g = scaled.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.drawImage(image, 0, 0, maxWidth, height, null);
        g.dispose();
        return scaled;
    }
}

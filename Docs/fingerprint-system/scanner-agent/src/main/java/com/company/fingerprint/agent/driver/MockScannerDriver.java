package com.company.fingerprint.agent.driver;

import com.company.fingerprint.agent.config.AgentProperties;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.time.Duration;
import java.util.Random;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Pretend scanner for development and testing without hardware.
 *
 * Simulates the real sequence (waiting -> finger detected -> one low-quality
 * attempt -> good capture) and returns either the image at agent.mock-image-path
 * or a generated fingerprint-like pattern (with a little random noise each time,
 * like a real finger).
 */
public class MockScannerDriver extends BaseScannerDriver {

    private static final int WIDTH = 300;
    private static final int HEIGHT = 400;
    private static final int DPI = 500;

    private final AgentProperties props;
    private final Random random = new Random();

    public MockScannerDriver(AgentProperties props) {
        this.props = props;
    }

    @Override
    public String model() {
        return "Mock scanner (testing)";
    }

    @Override
    public boolean isConnected() {
        return true;
    }

    @Override
    protected CaptureResult doCapture(Duration timeout, ScanListener listener, AtomicBoolean cancelled)
            throws ScanException {
        listener.onStatus(ScanState.WAITING_FOR_FINGER);
        pause(1200, cancelled);
        listener.onStatus(ScanState.FINGER_DETECTED);
        pause(400, cancelled);
        listener.onQuality(35, false, "Press a bit firmer");
        pause(800, cancelled);
        listener.onStatus(ScanState.PROCESSING);

        BufferedImage img = loadOrGenerate();
        int quality = 80 + random.nextInt(15);
        listener.onQuality(quality, true, "Good quality");
        return new CaptureResult(ImageUtil.toPng(img), img.getWidth(), img.getHeight(), DPI, quality);
    }

    private BufferedImage loadOrGenerate() throws ScanException {
        String path = props.mockImagePath();
        if (path != null && !path.isBlank()) {
            try {
                BufferedImage file = ImageIO.read(new File(path));
                if (file == null) throw new IOException("Unsupported image format");
                return file;
            } catch (IOException e) {
                throw new ScanException(ScanError.SDK_ERROR, "Could not read mock image " + path, e);
            }
        }
        return generate(42L);
    }

    /**
     * Generates a fingerprint-like ridge pattern. Ridge endings/bifurcations are created
     * by phase singularities, which is how synthetic fingerprints are usually modelled.
     */
    BufferedImage generate(long seed) {
        Random r = new Random(seed);
        int n = 30;
        double[] mx = new double[n], my = new double[n], sign = new double[n];
        for (int i = 0; i < n; i++) {
            mx[i] = 40 + r.nextDouble() * (WIDTH - 80);
            my[i] = 50 + r.nextDouble() * (HEIGHT - 100);
            sign[i] = r.nextBoolean() ? 1 : -1;
        }
        double cx = WIDTH * (0.45 + r.nextDouble() * 0.1);
        double cy = HEIGHT * (0.4 + r.nextDouble() * 0.1);
        double period = 9.0;
        double jitterX = random.nextGaussian() * 1.5;
        double jitterY = random.nextGaussian() * 1.5;

        BufferedImage img = new BufferedImage(WIDTH, HEIGHT, BufferedImage.TYPE_BYTE_GRAY);
        for (int y = 0; y < HEIGHT; y++) {
            for (int x = 0; x < WIDTH; x++) {
                double px = x + jitterX, py = y + jitterY;
                double ex = (px - WIDTH / 2.0) / (WIDTH * 0.46);
                double ey = (py - HEIGHT / 2.0) / (HEIGHT * 0.47);
                int value;
                if (ex * ex + ey * ey > 1) {
                    value = 255;
                } else {
                    double dx = px - cx, dy = (py - cy) * 1.25;
                    double radius = Math.sqrt(dx * dx + dy * dy)
                            + 6 * Math.sin(px / 47.0 + seed) * Math.cos(py / 53.0);
                    double phase = 2 * Math.PI * radius / period;
                    for (int i = 0; i < n; i++) {
                        phase += sign[i] * Math.atan2(py - my[i], px - mx[i]);
                    }
                    double v = 128 + 105 * Math.cos(phase) + random.nextGaussian() * 6;
                    value = (int) Math.max(0, Math.min(255, v));
                }
                img.getRaster().setSample(x, y, 0, value);
            }
        }
        return img;
    }

    private static void pause(long ms, AtomicBoolean cancelled) throws ScanException {
        long end = System.currentTimeMillis() + ms;
        while (System.currentTimeMillis() < end) {
            if (cancelled.get()) throw new ScanException(ScanError.CANCELLED, "Scan cancelled");
            try {
                Thread.sleep(50);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new ScanException(ScanError.CANCELLED, "Interrupted");
            }
        }
    }
}

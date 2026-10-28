package co.ehealth.scanneragent.driver;

import co.ehealth.scanneragent.capture.CaptureRequest;
import co.ehealth.scanneragent.capture.CaptureResult;
import co.ehealth.scanneragent.capture.CaptureResult.CapturedFinger;
import co.ehealth.scanneragent.capture.CaptureResult.Liveness;
import co.ehealth.scanneragent.capture.FingerPosition;
import co.ehealth.scanneragent.capture.ScanError;
import co.ehealth.scanneragent.capture.ScanException;
import co.ehealth.scanneragent.capture.ScanListener;
import co.ehealth.scanneragent.capture.ScanState;
import co.ehealth.scanneragent.config.AgentProperties;

import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.concurrent.atomic.AtomicBoolean;

// Stands in for a real scanner on a PC without one: same timings, messages and
// result shape as IbScanDriver, with synthetic ridge patterns that differ per
// finger. agent.mock.poor-finger-chance makes some fingers come back poor so the
// review screen's recapture path gets exercised too.
public class MockScannerDriver extends BaseScannerDriver {

    private static final int FINGER_WIDTH = 320;
    private static final int FINGER_HEIGHT = 440;
    private static final int DPI = 500;
    private static final int GAP = 24;

    private final double poorFingerChance;
    private final Random random = new Random();

    public MockScannerDriver(AgentProperties props) {
        this.poorFingerChance = props.mock() != null ? props.mock().poorFingerChance() : 0;
    }

    @Override
    public String model() {
        return "Mock scanner (testing only)";
    }

    @Override
    public boolean isConnected() {
        return true;
    }

    @Override
    public String problem() {
        return null;
    }

    @Override
    protected CaptureResult doCapture(CaptureRequest request, ScanListener listener, AtomicBoolean cancelled)
            throws ScanException {
        List<FingerPosition> fingers = request.fingers();
        List<BufferedImage> images = new ArrayList<>();
        for (FingerPosition finger : fingers) {
            images.add(generate(finger));
        }

        listener.onStatus(ScanState.WAITING_FOR_FINGERS);
        pause(900, cancelled);
        listener.onStatus(ScanState.FINGERS_DETECTED);
        listener.onFingerCount("FINGER_COUNT_OK");
        // A few live frames as the fingers settle: quality climbs from POOR to GOOD.
        for (String quality : List.of("POOR", "FAIR", "GOOD")) {
            listener.onPreview(ImageUtil.toPng(ImageUtil.fitWithin(compose(images), 480)),
                    Collections.nCopies(fingers.size(), quality));
            pause(350, cancelled);
        }
        listener.onStatus(ScanState.PROCESSING);
        pause(300, cancelled);

        List<CapturedFinger> captured = new ArrayList<>();
        for (int i = 0; i < fingers.size(); i++) {
            int nfiq2 = random.nextDouble() < poorFingerChance ? 12 + random.nextInt(14) : 52 + random.nextInt(34);
            BufferedImage image = images.get(i);
            captured.add(new CapturedFinger(fingers.get(i), ImageUtil.toPng(image), image.getWidth(),
                    image.getHeight(), DPI, nfiq2, Liveness.LIVE));
        }
        byte[] slap = ImageUtil.toPng(ImageUtil.fitWithin(compose(images), 800));
        return new CaptureResult(slap, captured, model());
    }

    // The placement as one picture, fingers side by side in platen order.
    private static BufferedImage compose(List<BufferedImage> fingers) {
        int width = fingers.size() * FINGER_WIDTH + (fingers.size() - 1) * GAP;
        BufferedImage slap = new BufferedImage(width, FINGER_HEIGHT, BufferedImage.TYPE_BYTE_GRAY);
        Graphics2D g = slap.createGraphics();
        g.setColor(java.awt.Color.WHITE);
        g.fillRect(0, 0, width, FINGER_HEIGHT);
        for (int i = 0; i < fingers.size(); i++) {
            g.drawImage(fingers.get(i), i * (FINGER_WIDTH + GAP), 0, null);
        }
        g.dispose();
        return slap;
    }

    // Spiral ridges bent around randomly placed singularities inside an oval
    // finger outline: crude, but it reads as a fingerprint on screen. Seeded by
    // finger so each of the ten looks different, with slight jitter per capture.
    private BufferedImage generate(FingerPosition finger) {
        long seed = 7919L * (finger.ordinal() + 1);
        Random r = new Random(seed);
        int singularities = 24;
        double[] mx = new double[singularities];
        double[] my = new double[singularities];
        double[] sign = new double[singularities];
        for (int i = 0; i < singularities; i++) {
            mx[i] = 40 + r.nextDouble() * (FINGER_WIDTH - 80);
            my[i] = 50 + r.nextDouble() * (FINGER_HEIGHT - 100);
            sign[i] = r.nextBoolean() ? 1 : -1;
        }
        double cx = FINGER_WIDTH * (0.42 + r.nextDouble() * 0.16);
        double cy = FINGER_HEIGHT * (0.38 + r.nextDouble() * 0.14);
        double jitterX = random.nextGaussian() * 1.5;
        double jitterY = random.nextGaussian() * 1.5;

        BufferedImage image = new BufferedImage(FINGER_WIDTH, FINGER_HEIGHT, BufferedImage.TYPE_BYTE_GRAY);
        for (int y = 0; y < FINGER_HEIGHT; y++) {
            for (int x = 0; x < FINGER_WIDTH; x++) {
                double px = x + jitterX;
                double py = y + jitterY;
                double ex = (px - FINGER_WIDTH / 2.0) / (FINGER_WIDTH * 0.46);
                double ey = (py - FINGER_HEIGHT / 2.0) / (FINGER_HEIGHT * 0.47);
                int value = 255;
                if (ex * ex + ey * ey <= 1) {
                    double dx = px - cx;
                    double dy = (py - cy) * 1.25;
                    double radius = Math.sqrt(dx * dx + dy * dy) + 6 * Math.sin(px / 47.0 + seed) * Math.cos(py / 53.0);
                    double phase = 2 * Math.PI * radius / 9.0;
                    for (int i = 0; i < singularities; i++) {
                        phase += sign[i] * Math.atan2(py - my[i], px - mx[i]);
                    }
                    double v = 128 + 105 * Math.cos(phase) + random.nextGaussian() * 6;
                    value = (int) Math.max(0, Math.min(255, v));
                }
                image.getRaster().setSample(x, y, 0, value);
            }
        }
        return image;
    }

    private static void pause(long ms, AtomicBoolean cancelled) throws ScanException {
        long end = System.currentTimeMillis() + ms;
        while (System.currentTimeMillis() < end) {
            if (cancelled.get()) {
                throw new ScanException(ScanError.CANCELLED, "Capture cancelled.");
            }
            try {
                Thread.sleep(50);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new ScanException(ScanError.CANCELLED, "Capture cancelled.");
            }
        }
    }
}

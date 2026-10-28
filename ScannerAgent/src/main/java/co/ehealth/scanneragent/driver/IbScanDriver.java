package co.ehealth.scanneragent.driver;

import co.ehealth.scanneragent.capture.CaptureMode;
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
import com.integratedbiometrics.ibscannfiq2.NFIQ2Interface;
import com.integratedbiometrics.ibscannfiq2.NFIQ2InterfaceImpl;
import com.integratedbiometrics.ibscanultimate.IBScan;
import com.integratedbiometrics.ibscanultimate.IBScanDevice;
import com.integratedbiometrics.ibscanultimate.IBScanDevice.FingerCountState;
import com.integratedbiometrics.ibscanultimate.IBScanDevice.FingerQualityState;
import com.integratedbiometrics.ibscanultimate.IBScanDevice.ImageData;
import com.integratedbiometrics.ibscanultimate.IBScanDevice.ImageResolution;
import com.integratedbiometrics.ibscanultimate.IBScanDevice.ImageType;
import com.integratedbiometrics.ibscanultimate.IBScanDevice.PlatenState;
import com.integratedbiometrics.ibscanultimate.IBScanDevice.PropertyId;
import com.integratedbiometrics.ibscanultimate.IBScanDevice.SegmentPosition;
import com.integratedbiometrics.ibscanultimate.IBScanDeviceListener;
import com.integratedbiometrics.ibscanultimate.IBScanException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;

// Integrated Biometrics Kojak (and any other IBScanUltimate device) through IB's
// Java SDK. Mirrors how IB's own Java sample drives a 4-4-2 capture: FLAT_FOUR_FINGERS
// for each hand and FLAT_TWO_FINGERS for the thumbs, auto-capture once the fingers
// are placed well, then the segmented per-finger images from
// deviceImageResultExtendedAvailable, each scored with the NFIQ2 plugin and checked
// for a fake finger.
//
// Every SDK callback arrives on an SDK thread; the capture waiting in doCapture()
// only ever sees them through the one ActiveCapture it registered.
public class IbScanDriver extends BaseScannerDriver implements IBScanDeviceListener {

    private static final Logger log = LoggerFactory.getLogger(IbScanDriver.class);
    private static final long PREVIEW_INTERVAL_MS = 200;
    private static final int PREVIEW_MAX_WIDTH = 480;
    private static final int SLAP_MAX_WIDTH = 800;

    private final AgentProperties props;
    private final IBScan sdk;
    private final String sdkProblem;

    private IBScanDevice device;
    private String deviceModel = "Integrated Biometrics scanner";
    private boolean fingerLeds;
    private NFIQ2Interface nfiq2;
    private volatile ActiveCapture active;

    public IbScanDriver(AgentProperties props) {
        this.props = props;
        IBScan loaded = null;
        String problem = null;
        try {
            loaded = IBScan.getInstance();
            log.info("IBScanUltimate SDK {} loaded", loaded.getSdkVersion().product);
        } catch (UnsatisfiedLinkError | NoClassDefFoundError | IBScanException e) {
            problem = "The Integrated Biometrics SDK couldn't be loaded on this PC. Check that the scanner driver "
                    + "is installed and the IBScan DLLs are in the agent's folder.";
            log.error("IBScanUltimate SDK failed to load", e);
        }
        this.sdk = loaded;
        this.sdkProblem = problem;
    }

    @Override
    public String model() {
        return deviceModel;
    }

    // Asks the SDK how many scanners are attached right now, even when one is
    // already open: a Kojak pulled out between captures should read as gone
    // straight away, not only once the next capture fails.
    @Override
    public synchronized boolean isConnected() {
        if (sdk == null) {
            return false;
        }
        int count;
        try {
            count = sdk.getDeviceCount();
        } catch (IBScanException e) {
            count = 0;
        }
        if (count > props.ibscan().deviceIndex()) {
            return true;
        }
        if (device != null) {
            log.info("Scanner no longer attached");
            closeDeviceQuietly();
        }
        return false;
    }

    @Override
    public void warmUp() throws ScanException {
        openDevice();
    }

    @Override
    public String problem() {
        if (sdkProblem != null) {
            return sdkProblem;
        }
        return isConnected() ? null
                : "No Integrated Biometrics scanner is plugged into this PC, or its USB driver isn't installed.";
    }

    @Override
    protected CaptureResult doCapture(CaptureRequest request, ScanListener listener, AtomicBoolean cancelled)
            throws ScanException {
        IBScanDevice dev = openDevice();
        ImageType imageType = imageType(request.mode());
        int options = IBScanDevice.OPTION_AUTO_CONTRAST | IBScanDevice.OPTION_AUTO_CAPTURE;
        if (request.isPartialSlap()) {
            // Fewer fingers than the slap normally holds, because the operator
            // marked some missing: the SDK would otherwise wait for all of them.
            options |= IBScanDevice.OPTION_IGNORE_FINGER_COUNT;
        }

        ActiveCapture capture = new ActiveCapture(listener);
        active = capture;
        try {
            if (!dev.isCaptureAvailable(imageType, ImageResolution.RESOLUTION_500)) {
                throw new ScanException(ScanError.SDK_ERROR, "This scanner can't take that kind of capture.");
            }
            setLeds(dev, request.mode(), request.fingers(), Led.WAITING);
            dev.beginCaptureImage(imageType, ImageResolution.RESOLUTION_500, options);
            listener.onStatus(ScanState.WAITING_FOR_FINGERS);
            SdkResult result = await(dev, capture, request, cancelled);
            return toResult(dev, request, result);
        } catch (IBScanException e) {
            log.error("Capture failed in the SDK", e);
            throw new ScanException(ScanError.SDK_ERROR, "The scanner reported an error (" + e.getType()
                    + "). Try again; if it keeps happening, unplug and replug the scanner.", e);
        } finally {
            active = null;
            cancelQuietly(dev);
        }
    }

    private SdkResult await(IBScanDevice dev, ActiveCapture capture, CaptureRequest request, AtomicBoolean cancelled)
            throws ScanException {
        long deadline = System.currentTimeMillis() + request.timeout().toMillis();
        while (true) {
            if (cancelled.get()) {
                cancelQuietly(dev);
                throw new ScanException(ScanError.CANCELLED, "Capture cancelled.");
            }
            if (System.currentTimeMillis() > deadline) {
                cancelQuietly(dev);
                throw new ScanException(ScanError.TIMEOUT, "No fingers were placed in time. Start the capture again.");
            }
            try {
                return capture.result.get(100, TimeUnit.MILLISECONDS);
            } catch (TimeoutException stillWaiting) {
                // keep polling so cancel and the deadline are noticed promptly
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                cancelQuietly(dev);
                throw new ScanException(ScanError.CANCELLED, "Capture cancelled.");
            } catch (ExecutionException e) {
                if (e.getCause() instanceof ScanException scan) {
                    throw scan;
                }
                throw new ScanException(ScanError.SDK_ERROR, "The scanner stopped unexpectedly.", e.getCause());
            }
        }
    }

    private CaptureResult toResult(IBScanDevice dev, CaptureRequest request, SdkResult result)
            throws ScanException, IBScanException {
        // Same success test as IB's sample: no status, or one that is only a warning.
        if (result.status() != null
                && result.status().getType().compareTo(IBScanException.Type.INVALID_PARAM_VALUE) <= 0) {
            throw new ScanException(ScanError.SDK_ERROR,
                    "The capture didn't complete (" + result.status().getType() + "). Place the fingers again.");
        }

        List<FingerPosition> expected = request.fingers();
        ImageData[] segments = result.segments() != null ? result.segments() : new ImageData[0];
        if (segments.length == 0 && expected.size() == 1) {
            // A single flat finger can come back unsegmented: the image is the finger.
            segments = new ImageData[] {result.image()};
        }
        int found = Math.max(result.detectedFingerCount(), segments.length);
        if (found != expected.size() || segments.length < expected.size()) {
            setLeds(dev, request.mode(), expected, Led.RED);
            throw new ScanException(ScanError.WRONG_FINGER_COUNT, "The scanner found " + found + " finger(s) but "
                    + expected.size() + " were expected. Place the fingers again.");
        }

        boolean checkSpoof = props.ibscan().spoofDetection();
        List<CapturedFinger> fingers = new ArrayList<>();
        List<Led> outcome = new ArrayList<>();
        for (int i = 0; i < expected.size(); i++) {
            ImageData segment = segments[i];
            byte[] gray = ImageUtil.topDownGray(segment.buffer, segment.width, segment.height, segment.pitch);
            int nfiq2 = score(gray, segment.width, segment.height);
            Liveness liveness = checkSpoof
                    ? (dev.IsSpoofFingerDetected(segment) ? Liveness.FAKE : Liveness.LIVE)
                    : Liveness.NOT_CHECKED;
            int dpi = (int) Math.round(segment.resolutionX > 0 ? segment.resolutionX : 500);
            byte[] png = ImageUtil.toPng(ImageUtil.grayImage(gray, segment.width, segment.height));
            fingers.add(new CapturedFinger(expected.get(i), png, segment.width, segment.height, dpi, nfiq2, liveness));
            outcome.add(liveness != Liveness.FAKE && nfiq2 >= props.minNfiq2() ? Led.GREEN : Led.RED);
        }
        setLeds(dev, request.mode(), expected, outcome);

        ImageData whole = result.image();
        byte[] wholeGray = ImageUtil.topDownGray(whole.buffer, whole.width, whole.height, whole.pitch);
        byte[] slap = ImageUtil.toPng(
                ImageUtil.fitWithin(ImageUtil.grayImage(wholeGray, whole.width, whole.height), SLAP_MAX_WIDTH));
        return new CaptureResult(slap, fingers, deviceModel);
    }

    private int score(byte[] gray, int width, int height) throws ScanException {
        if (nfiq2 == null) {
            throw new ScanException(ScanError.SDK_ERROR, "Fingerprint quality scoring (NFIQ2) isn't available. "
                    + "Check IBScanNFIQ2.dll and IBScanNFIQ2JNI.dll are in the agent's folder.");
        }
        try {
            return nfiq2.computeScore(gray, width, height, 8);
        } catch (Exception e) {
            throw new ScanException(ScanError.SDK_ERROR, "The fingerprint quality couldn't be scored.", e);
        }
    }

    private synchronized IBScanDevice openDevice() throws ScanException {
        if (sdk == null) {
            throw new ScanException(ScanError.NO_DEVICE, sdkProblem);
        }
        if (device != null && device.isOpened()) {
            return device;
        }
        int index = props.ibscan().deviceIndex();
        try {
            IBScan.DeviceDesc description = sdk.getDeviceDescription(index);
            deviceModel = "Integrated Biometrics " + description.productName + " (" + description.serialNumber + ")";
            IBScanDevice opened = sdk.openDevice(index);
            opened.setScanDeviceListener(this);
            // FSCAN = one red/green light per finger, the Kojak's layout.
            fingerLeds = opened.getOperableLEDs().ledType == IBScanDevice.LedType.FSCAN;
            if (props.ibscan().spoofDetection()) {
                opened.setProperty(PropertyId.ENABLE_SPOOF, "TRUE");
                // IB's sample: segment rotation off gives better fake-finger detection.
                opened.setProperty(PropertyId.DISABLE_SEGMENT_ROTATION, "TRUE");
                opened.setProperty(PropertyId.SPOOF_LEVEL, String.valueOf(props.ibscan().spoofLevel()));
            }
            device = opened;
            log.info("Opened {}", deviceModel);
        } catch (IBScanException e) {
            throw new ScanException(ScanError.NO_DEVICE,
                    "The scanner is plugged in but couldn't be opened (" + e.getType() + "). Unplug it and try again.", e);
        }
        if (nfiq2 == null) {
            try {
                NFIQ2Interface scorer = new NFIQ2InterfaceImpl();
                scorer.initialize();
                nfiq2 = scorer;
            } catch (Throwable t) {
                log.error("NFIQ2 plugin failed to initialise", t);
            }
        }
        return device;
    }

    private void cancelQuietly(IBScanDevice dev) {
        try {
            if (dev.isOpened() && dev.isCaptureActive()) {
                dev.cancelCaptureImage();
            }
        } catch (IBScanException e) {
            log.debug("Cancel after capture failed", e);
        }
    }

    private synchronized void closeDeviceQuietly() {
        if (device == null) {
            return;
        }
        try {
            device.close();
        } catch (IBScanException e) {
            log.debug("Closing the scanner failed", e);
        }
        device = null;
    }

    @Override
    public void close() {
        if (device != null && fingerLeds) {
            try {
                device.setLEDs(IBScanDevice.LED_NONE);
            } catch (IBScanException ignored) {
                // closing anyway
            }
        }
        closeDeviceQuietly();
    }

    private static ImageType imageType(CaptureMode mode) {
        return switch (mode) {
            case RIGHT_FOUR, LEFT_FOUR -> ImageType.FLAT_FOUR_FINGERS;
            case TWO_THUMBS -> ImageType.FLAT_TWO_FINGERS;
            case SINGLE -> ImageType.FLAT_SINGLE_FINGER;
        };
    }

    // ---- Kojak finger lights -------------------------------------------------

    private enum Led { WAITING, GREEN, RED }

    private void setLeds(IBScanDevice dev, CaptureMode mode, List<FingerPosition> fingers, Led led) {
        setLeds(dev, mode, fingers, fingers.stream().map(f -> led).toList());
    }

    private void setLeds(IBScanDevice dev, CaptureMode mode, List<FingerPosition> fingers, List<Led> leds) {
        if (!fingerLeds) {
            return;
        }
        long mask = progressLed(mode, fingers);
        for (int i = 0; i < fingers.size(); i++) {
            FingerPosition finger = fingers.get(i);
            mask |= switch (leds.get(i)) {
                case GREEN -> fingerLed(finger, true);
                case RED -> fingerLed(finger, false);
                // Both colours together read as amber: "put this finger down".
                case WAITING -> fingerLed(finger, true) | fingerLed(finger, false);
            };
        }
        try {
            dev.setLEDs(mask);
        } catch (IBScanException e) {
            log.debug("Setting finger LEDs failed", e);
        }
    }

    private static long progressLed(CaptureMode mode, List<FingerPosition> fingers) {
        FingerPosition first = fingers.get(0);
        if (mode == CaptureMode.TWO_THUMBS || first == FingerPosition.LEFT_THUMB || first == FingerPosition.RIGHT_THUMB) {
            return IBScanDevice.IBSU_LED_F_PROGRESS_TWO_THUMB;
        }
        return first.name().startsWith("RIGHT")
                ? IBScanDevice.IBSU_LED_F_PROGRESS_RIGHT_HAND
                : IBScanDevice.IBSU_LED_F_PROGRESS_LEFT_HAND;
    }

    private static long fingerLed(FingerPosition finger, boolean green) {
        return switch (finger) {
            case RIGHT_THUMB -> green ? IBScanDevice.IBSU_LED_F_RIGHT_THUMB_GREEN : IBScanDevice.IBSU_LED_F_RIGHT_THUMB_RED;
            case RIGHT_INDEX -> green ? IBScanDevice.IBSU_LED_F_RIGHT_INDEX_GREEN : IBScanDevice.IBSU_LED_F_RIGHT_INDEX_RED;
            case RIGHT_MIDDLE -> green ? IBScanDevice.IBSU_LED_F_RIGHT_MIDDLE_GREEN : IBScanDevice.IBSU_LED_F_RIGHT_MIDDLE_RED;
            case RIGHT_RING -> green ? IBScanDevice.IBSU_LED_F_RIGHT_RING_GREEN : IBScanDevice.IBSU_LED_F_RIGHT_RING_RED;
            case RIGHT_LITTLE -> green ? IBScanDevice.IBSU_LED_F_RIGHT_LITTLE_GREEN : IBScanDevice.IBSU_LED_F_RIGHT_LITTLE_RED;
            case LEFT_THUMB -> green ? IBScanDevice.IBSU_LED_F_LEFT_THUMB_GREEN : IBScanDevice.IBSU_LED_F_LEFT_THUMB_RED;
            case LEFT_INDEX -> green ? IBScanDevice.IBSU_LED_F_LEFT_INDEX_GREEN : IBScanDevice.IBSU_LED_F_LEFT_INDEX_RED;
            case LEFT_MIDDLE -> green ? IBScanDevice.IBSU_LED_F_LEFT_MIDDLE_GREEN : IBScanDevice.IBSU_LED_F_LEFT_MIDDLE_RED;
            case LEFT_RING -> green ? IBScanDevice.IBSU_LED_F_LEFT_RING_GREEN : IBScanDevice.IBSU_LED_F_LEFT_RING_RED;
            case LEFT_LITTLE -> green ? IBScanDevice.IBSU_LED_F_LEFT_LITTLE_GREEN : IBScanDevice.IBSU_LED_F_LEFT_LITTLE_RED;
        };
    }

    // ---- SDK callbacks ---------------------------------------------------------

    private record SdkResult(IBScanException status, ImageData image, int detectedFingerCount, ImageData[] segments) {
    }

    private static final class ActiveCapture {
        final ScanListener listener;
        final CompletableFuture<SdkResult> result = new CompletableFuture<>();
        volatile List<String> qualities = List.of();
        volatile long lastPreviewAt;

        ActiveCapture(ScanListener listener) {
            this.listener = listener;
        }
    }

    @Override
    public void deviceImagePreviewAvailable(IBScanDevice dev, ImageData image) {
        ActiveCapture capture = active;
        long now = System.currentTimeMillis();
        if (capture == null || now - capture.lastPreviewAt < PREVIEW_INTERVAL_MS) {
            return;
        }
        capture.lastPreviewAt = now;
        byte[] gray = ImageUtil.topDownGray(image.buffer, image.width, image.height, image.pitch);
        BufferedImage frame = ImageUtil.fitWithin(ImageUtil.grayImage(gray, image.width, image.height), PREVIEW_MAX_WIDTH);
        capture.listener.onPreview(ImageUtil.toPng(frame), capture.qualities);
    }

    @Override
    public void deviceFingerCountChanged(IBScanDevice dev, FingerCountState state) {
        ActiveCapture capture = active;
        if (capture == null) {
            return;
        }
        capture.listener.onFingerCount(state.name());
        if (state == FingerCountState.FINGER_COUNT_OK) {
            capture.listener.onStatus(ScanState.FINGERS_DETECTED);
        }
    }

    @Override
    public void deviceFingerQualityChanged(IBScanDevice dev, FingerQualityState[] qualities) {
        ActiveCapture capture = active;
        if (capture != null && qualities != null) {
            capture.qualities = Arrays.stream(qualities).map(Enum::name).toList();
        }
    }

    @Override
    public void deviceAcquisitionCompleted(IBScanDevice dev, ImageType imageType) {
        ActiveCapture capture = active;
        if (capture != null) {
            capture.listener.onStatus(ScanState.PROCESSING);
        }
    }

    @Override
    public void deviceImageResultExtendedAvailable(IBScanDevice dev, IBScanException imageStatus, ImageData image,
                                                    ImageType imageType, int detectedFingerCount,
                                                    ImageData[] segmentImageArray,
                                                    SegmentPosition[] segmentPositionArray) {
        ActiveCapture capture = active;
        if (capture != null) {
            capture.result.complete(new SdkResult(imageStatus, image, detectedFingerCount, segmentImageArray));
        }
    }

    @Override
    public void deviceCommunicationBroken(IBScanDevice dev) {
        log.warn("Scanner communication broken (unplugged?)");
        ActiveCapture capture = active;
        if (capture != null) {
            capture.result.completeExceptionally(new ScanException(ScanError.NO_DEVICE,
                    "The scanner was disconnected. Plug it back in and start the capture again."));
        }
        closeDeviceQuietly();
    }

    @Override
    public void deviceWarningReceived(IBScanDevice dev, IBScanException warning) {
        log.info("Scanner warning: {}", warning.getType());
    }

    // The extended callback above carries the same images plus the status and
    // finger count, so this simpler one is deliberately left unused.
    @Override
    public void deviceImageResultAvailable(IBScanDevice dev, ImageData image, ImageType imageType,
                                           ImageData[] splitImageArray) {
    }

    @Override
    public void deviceAcquisitionBegun(IBScanDevice dev, ImageType imageType) {
    }

    @Override
    public void devicePlatenStateChanged(IBScanDevice dev, PlatenState platenState) {
    }

    @Override
    public void devicePressedKeyButtons(IBScanDevice dev, int pressedKeyButtons) {
    }
}

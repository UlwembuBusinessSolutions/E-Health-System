package co.ehealth.platform.biometrics;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.util.UUID;

// One captured finger in one session. The image itself lives encrypted in S3
// under s3Key; it is only ever read back through FingerprintService, never
// handed out as a link.
@Entity
@Table(name = "fingerprint_images")
public class FingerprintImage {

    @Id
    @GeneratedValue
    private UUID id;

    @Column(name = "session_id", nullable = false, updatable = false)
    private UUID sessionId;

    @Enumerated(EnumType.STRING)
    @Column(name = "finger_position", nullable = false, length = 15, updatable = false)
    private FingerPosition fingerPosition;

    @Enumerated(EnumType.STRING)
    @Column(name = "capture_mode", nullable = false, length = 12, updatable = false)
    private CaptureMode captureMode;

    @Column(name = "nfiq2_score", nullable = false, updatable = false)
    private short nfiq2Score;

    @Enumerated(EnumType.STRING)
    @Column(name = "liveness", nullable = false, length = 12, updatable = false)
    private Liveness liveness;

    @Column(name = "width_px", nullable = false, updatable = false)
    private int widthPx;

    @Column(name = "height_px", nullable = false, updatable = false)
    private int heightPx;

    @Column(name = "resolution_dpi", nullable = false, updatable = false)
    private short resolutionDpi;

    @Column(name = "s3_key", nullable = false, length = 300, updatable = false)
    private String s3Key;

    protected FingerprintImage() {
    }

    public FingerprintImage(UUID sessionId, FingerPosition fingerPosition, CaptureMode captureMode, int nfiq2Score,
                            Liveness liveness, int widthPx, int heightPx, int resolutionDpi, String s3Key) {
        this.sessionId = sessionId;
        this.fingerPosition = fingerPosition;
        this.captureMode = captureMode;
        this.nfiq2Score = (short) nfiq2Score;
        this.liveness = liveness;
        this.widthPx = widthPx;
        this.heightPx = heightPx;
        this.resolutionDpi = (short) resolutionDpi;
        this.s3Key = s3Key;
    }

    public UUID getId() {
        return id;
    }

    public UUID getSessionId() {
        return sessionId;
    }

    public FingerPosition getFingerPosition() {
        return fingerPosition;
    }

    public CaptureMode getCaptureMode() {
        return captureMode;
    }

    public int getNfiq2Score() {
        return nfiq2Score;
    }

    public Liveness getLiveness() {
        return liveness;
    }

    public int getWidthPx() {
        return widthPx;
    }

    public int getHeightPx() {
        return heightPx;
    }

    public int getResolutionDpi() {
        return resolutionDpi;
    }

    public String getS3Key() {
        return s3Key;
    }
}

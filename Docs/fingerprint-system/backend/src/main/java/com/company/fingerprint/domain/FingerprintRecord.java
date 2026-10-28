package com.company.fingerprint.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

import java.time.Instant;

/**
 * One enrolled finger. The database holds only metadata and the S3 key;
 * the encrypted template itself lives in S3 (and the local cache).
 */
@Entity
@Table(name = "fingerprints",
        uniqueConstraints = @UniqueConstraint(name = "uk_user_finger", columnNames = {"user_id", "finger"}))
public class FingerprintRecord {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false, length = 64)
    private String userId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private Finger finger;

    /** S3 key of the encrypted template, e.g. fingerprints/7f3c...e1.tpl (no personal data in the key). */
    @Column(name = "template_key", nullable = false, length = 255)
    private String templateKey;

    /** S3 key of the encrypted original image, only if fingerprint.store-raw-image is on. */
    @Column(name = "image_key", length = 255)
    private String imageKey;

    @Column(nullable = false)
    private int quality;

    @Column(name = "station_id", length = 64)
    private String stationId;

    @Column(name = "enrolled_by", length = 128)
    private String enrolledBy;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected FingerprintRecord() {}

    public FingerprintRecord(String userId, Finger finger, String templateKey, String imageKey,
                             int quality, String stationId, String enrolledBy) {
        this.userId = userId;
        this.finger = finger;
        this.templateKey = templateKey;
        this.imageKey = imageKey;
        this.quality = quality;
        this.stationId = stationId;
        this.enrolledBy = enrolledBy;
        this.createdAt = Instant.now();
    }

    public Long getId() { return id; }
    public String getUserId() { return userId; }
    public Finger getFinger() { return finger; }
    public String getTemplateKey() { return templateKey; }
    public String getImageKey() { return imageKey; }
    public int getQuality() { return quality; }
    public String getStationId() { return stationId; }
    public String getEnrolledBy() { return enrolledBy; }
    public Instant getCreatedAt() { return createdAt; }
}

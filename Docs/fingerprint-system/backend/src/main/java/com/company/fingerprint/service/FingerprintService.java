package com.company.fingerprint.service;

import com.company.fingerprint.config.FingerprintProperties;
import com.company.fingerprint.crypto.TemplateEncryptor;
import com.company.fingerprint.domain.AuditEvent;
import com.company.fingerprint.domain.AuditEvent.Action;
import com.company.fingerprint.domain.AuditRepository;
import com.company.fingerprint.domain.Finger;
import com.company.fingerprint.domain.FingerprintRecord;
import com.company.fingerprint.domain.FingerprintRepository;
import com.company.fingerprint.matching.MatchingEngine;
import com.company.fingerprint.matching.TemplateCache;
import com.company.fingerprint.storage.TemplateStorage;
import com.machinezoo.sourceafis.FingerprintMatcher;
import com.machinezoo.sourceafis.FingerprintTemplate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Service
public class FingerprintService {

    private static final Logger log = LoggerFactory.getLogger(FingerprintService.class);

    private final FingerprintRepository repository;
    private final AuditRepository audit;
    private final TemplateStorage storage;
    private final TemplateEncryptor encryptor;
    private final MatchingEngine engine;
    private final TemplateCache cache;
    private final FingerprintProperties props;

    public FingerprintService(FingerprintRepository repository, AuditRepository audit, TemplateStorage storage,
                              TemplateEncryptor encryptor, MatchingEngine engine, TemplateCache cache,
                              FingerprintProperties props) {
        this.repository = repository;
        this.audit = audit;
        this.storage = storage;
        this.encryptor = encryptor;
        this.engine = engine;
        this.cache = cache;
        this.props = props;
    }

    // ---------------------------------------------------------------- results

    public record EnrollResult(long fingerprintId, String userId, Finger finger) {}
    public record VerifyResult(boolean match, double score, Finger matchedFinger) {}
    public record IdentifyResult(boolean match, String userId, Finger finger, double score) {}

    /** A candidate's best score against a probe. */
    private record Scored(TemplateCache.Entry entry, double score) {}

    // ---------------------------------------------------------------- enroll

    /**
     * Enroll flow:  extract template -> duplicate check -> encrypt -> upload to S3 (+cache)
     *               -> save DB row -> add to in-memory cache -> audit
     */
    public EnrollResult enroll(String userId, Finger finger, byte[] image, int dpi, int quality,
                               String stationId, String operator) {
        if (quality < props.minQuality()) {
            throw new FingerprintException(HttpStatus.UNPROCESSABLE_ENTITY, "LOW_QUALITY",
                    "Fingerprint quality " + quality + " is below the minimum of " + props.minQuality());
        }
        if (repository.existsByUserIdAndFinger(userId, finger)) {
            throw new FingerprintException(HttpStatus.CONFLICT, "ALREADY_ENROLLED",
                    finger + " is already enrolled for this user. Delete it first to re-enroll.");
        }

        FingerprintTemplate template = engine.extract(image, dpi);

        if (props.duplicateCheck()) {
            Optional<Scored> existing = bestMatch(template, cache.all());
            if (existing.isPresent() && !existing.get().entry().userId().equals(userId)) {
                audit.save(new AuditEvent(Action.ENROLL, userId, "DUPLICATE", existing.get().score(), stationId, operator));
                throw new FingerprintException(HttpStatus.CONFLICT, "DUPLICATE_FINGERPRINT",
                        "This fingerprint is already enrolled for another person.");
            }
        }

        // Random object names: nothing in S3 reveals who a fingerprint belongs to.
        String id = UUID.randomUUID().toString();
        String templateKey = props.s3().prefix() + "/" + id + ".tpl";
        String imageKey = props.storeRawImage() ? props.s3().prefix() + "/images/" + id + ".img" : null;

        storage.put(templateKey, encryptor.encrypt(engine.serialize(template)));
        if (imageKey != null) storage.put(imageKey, encryptor.encrypt(image));

        FingerprintRecord record;
        try {
            record = repository.save(new FingerprintRecord(userId, finger, templateKey, imageKey,
                    quality, stationId, operator));
        } catch (RuntimeException e) {
            // Don't leave orphaned biometric data in S3 if the database write fails.
            safeDelete(templateKey);
            if (imageKey != null) safeDelete(imageKey);
            throw e;
        }

        cache.put(new TemplateCache.Entry(record.getId(), userId, finger, template));
        audit.save(new AuditEvent(Action.ENROLL, userId, "OK", null, stationId, operator));
        log.info("Enrolled {} for user {} at {}", finger, userId, stationId);
        return new EnrollResult(record.getId(), userId, finger);
    }

    // ---------------------------------------------------------------- verify (1:1)

    /** "Is this really user X?" Compares only against that user's enrolled fingers. */
    public VerifyResult verify(String userId, byte[] image, int dpi, String stationId, String operator) {
        List<TemplateCache.Entry> candidates = cache.forUser(userId);
        if (candidates.isEmpty()) {
            throw new FingerprintException(HttpStatus.NOT_FOUND, "NOT_ENROLLED",
                    "No fingerprints enrolled for this user");
        }
        FingerprintTemplate probe = engine.extract(image, dpi);
        Scored best = score(probe, candidates).max(Comparator.comparingDouble(Scored::score)).orElseThrow();

        boolean match = best.score() >= props.matchThreshold();
        audit.save(new AuditEvent(Action.VERIFY, userId, match ? "MATCH" : "NO_MATCH", best.score(), stationId, operator));
        return new VerifyResult(match, round(best.score()), match ? best.entry().finger() : null);
    }

    // ---------------------------------------------------------------- identify (1:N)

    /** "Who is this?" Compares against everyone enrolled (e.g. attendance / check-in). */
    public IdentifyResult identify(byte[] image, int dpi, String stationId, String operator) {
        FingerprintTemplate probe = engine.extract(image, dpi);
        Optional<Scored> best = bestMatch(probe, cache.all());

        if (best.isEmpty()) {
            audit.save(new AuditEvent(Action.IDENTIFY, null, "NO_MATCH", null, stationId, operator));
            return new IdentifyResult(false, null, null, 0);
        }
        Scored s = best.get();
        audit.save(new AuditEvent(Action.IDENTIFY, s.entry().userId(), "MATCH", s.score(), stationId, operator));
        return new IdentifyResult(true, s.entry().userId(), s.entry().finger(), round(s.score()));
    }

    // ---------------------------------------------------------------- list / delete

    public List<FingerprintRecord> list(String userId) {
        return repository.findByUserIdOrderByCreatedAtAsc(userId);
    }

    /** Removes the template from S3 (all versions), the local cache, memory and the database. */
    public void delete(long fingerprintId, String operator) {
        FingerprintRecord record = repository.findById(fingerprintId).orElseThrow(() ->
                new FingerprintException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Fingerprint not found"));

        storage.delete(record.getTemplateKey());
        if (record.getImageKey() != null) storage.delete(record.getImageKey());
        repository.delete(record);
        cache.remove(fingerprintId);
        audit.save(new AuditEvent(Action.DELETE, record.getUserId(), "OK", null, null, operator));
        log.info("Deleted fingerprint {} of user {}", fingerprintId, record.getUserId());
    }

    // ---------------------------------------------------------------- startup

    /**
     * Loads every template into memory when the server starts. Reads from the local
     * disk cache first, so a restart while the internet is down still works.
     */
    @EventListener(ApplicationReadyEvent.class)
    public void loadTemplates() {
        int loaded = 0, failed = 0;
        for (FingerprintRecord r : repository.findAll()) {
            try {
                FingerprintTemplate t = engine.deserialize(encryptor.decrypt(storage.get(r.getTemplateKey())));
                cache.put(new TemplateCache.Entry(r.getId(), r.getUserId(), r.getFinger(), t));
                loaded++;
            } catch (RuntimeException e) {
                failed++;
                log.error("Could not load fingerprint {} ({}): {}", r.getId(), r.getTemplateKey(), e.getMessage());
            }
        }
        log.info("Fingerprint templates loaded: {} ok, {} failed", loaded, failed);
    }

    // ---------------------------------------------------------------- helpers

    private Optional<Scored> bestMatch(FingerprintTemplate probe, Collection<TemplateCache.Entry> candidates) {
        return score(probe, candidates)
                .filter(s -> s.score() >= props.matchThreshold())
                .max(Comparator.comparingDouble(Scored::score));
    }

    private java.util.stream.Stream<Scored> score(FingerprintTemplate probe, Collection<TemplateCache.Entry> candidates) {
        FingerprintMatcher matcher = engine.matcherFor(probe);
        // Sequential is fast enough for thousands of people (SourceAFIS does thousands of
        // comparisons per second). For very large galleries, split the work across threads,
        // each with its own FingerprintMatcher.
        return candidates.stream().map(c -> new Scored(c, matcher.match(c.template())));
    }

    private void safeDelete(String key) {
        try {
            storage.delete(key);
        } catch (RuntimeException e) {
            log.error("Cleanup failed for {}: {}", key, e.getMessage());
        }
    }

    private static double round(double score) {
        return Math.round(score * 10) / 10.0;
    }
}

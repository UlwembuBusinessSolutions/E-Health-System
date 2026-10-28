package co.ehealth.platform.biometrics;

import co.ehealth.platform.core.audit.AuditDetails;
import co.ehealth.platform.core.audit.AuditLogService;
import co.ehealth.platform.core.tenant.ModuleCode;
import co.ehealth.platform.identity.PermissionLevel;
import co.ehealth.platform.identity.PermissionService;
import co.ehealth.platform.identity.User;
import co.ehealth.platform.identity.UserRepository;
import co.ehealth.platform.patient.Patient;
import co.ehealth.platform.patient.PatientArchivedException;
import co.ehealth.platform.patient.PatientNotFoundException;
import co.ehealth.platform.patient.PatientRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

// Saving a sitting's fingerprints for a patient or staff member, and reading
// back their current set. Patients are checked against PREG permissions here
// (same levels PatientDocumentService uses); staff endpoints live under
// /api/v1/admin/** and so are ORG_ADMIN-only before reaching this class, the
// same arrangement StaffDocumentService relies on.
@Service
public class FingerprintService {

    private static final byte[] PNG_SIGNATURE = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1a, '\n'};
    private static final int MAX_IMAGE_BYTES = 2 * 1024 * 1024;
    private static final int MIN_DIMENSION = 100;
    private static final int MAX_DIMENSION = 2000;
    private static final Set<Integer> ALLOWED_DPI = Set.of(500, 1000);
    private static final int MAX_NOTE = 300;

    private final FingerprintCaptureSessionRepository sessionRepository;
    private final FingerprintImageRepository imageRepository;
    private final FingerAnnotationRepository annotationRepository;
    private final FingerprintStorage storage;
    private final PatientRepository patientRepository;
    private final UserRepository userRepository;
    private final PermissionService permissionService;
    private final AuditLogService auditLogService;
    private final Clock clock;
    private final int minNfiq2;

    public FingerprintService(FingerprintCaptureSessionRepository sessionRepository,
                              FingerprintImageRepository imageRepository,
                              FingerAnnotationRepository annotationRepository, FingerprintStorage storage,
                              PatientRepository patientRepository, UserRepository userRepository,
                              PermissionService permissionService, AuditLogService auditLogService, Clock clock,
                              @Value("${app.biometrics.min-nfiq2}") int minNfiq2) {
        this.sessionRepository = sessionRepository;
        this.imageRepository = imageRepository;
        this.annotationRepository = annotationRepository;
        this.storage = storage;
        this.patientRepository = patientRepository;
        this.userRepository = userRepository;
        this.permissionService = permissionService;
        this.auditLogService = auditLogService;
        this.clock = clock;
        this.minNfiq2 = minNfiq2;
    }

    // ---- Commands and views ----------------------------------------------------

    public record CaptureCommand(ConsentGivenBy consentGivenBy, String stationId, String deviceModel,
                                 List<CapturedFinger> fingers, List<MissingFinger> missing) {
    }

    public record CapturedFinger(FingerPosition position, CaptureMode captureMode, String imageBase64, int nfiq2,
                                 Liveness liveness, int dpi, String lowQualityReason) {
    }

    public record MissingFinger(FingerPosition position, FingerAnnotationType type, String note) {
    }

    // One entry per finger, all ten, in FingerPosition order. A finger nobody
    // has captured or annotated yet has neither image nor missing set.
    public record CurrentFinger(FingerPosition position, FingerprintImage image, FingerAnnotation lowQuality,
                                FingerAnnotation missing, FingerprintCaptureSession session, String capturedByName) {
    }

    public record CurrentFingerprints(List<CurrentFinger> fingers, int sessionCount) {
    }

    // ---- Patients --------------------------------------------------------------

    // MANAGE, the level registering a patient needs: taking their fingerprints
    // is part of the same act.
    @Transactional
    public CurrentFingerprints captureForPatient(UUID patientId, CaptureCommand command, UUID capturedByUserId) {
        permissionService.requireAccess(ModuleCode.PREG, PermissionLevel.MANAGE);
        Patient patient = patientRepository.findById(patientId).orElseThrow(PatientNotFoundException::new);
        if (patient.isArchived()) {
            throw new PatientArchivedException();
        }
        return capture(FingerprintSubjectType.PATIENT, patientId, command, capturedByUserId);
    }

    public CurrentFingerprints patientFingerprints(UUID patientId) {
        permissionService.requireAccess(ModuleCode.PREG, PermissionLevel.VIEW);
        if (!patientRepository.existsById(patientId)) {
            throw new PatientNotFoundException();
        }
        return current(FingerprintSubjectType.PATIENT, patientId);
    }

    // The images themselves need MANAGE, not VIEW: anyone who can open a
    // patient's record can see which fingers are on file and how good they
    // are, but only people who capture fingerprints can see the prints.
    public byte[] patientImage(UUID patientId, UUID imageId) {
        permissionService.requireAccess(ModuleCode.PREG, PermissionLevel.MANAGE);
        return image(FingerprintSubjectType.PATIENT, patientId, imageId);
    }

    // ---- Staff -----------------------------------------------------------------

    @Transactional
    public CurrentFingerprints captureForStaff(UUID userId, CaptureCommand command, UUID capturedByUserId) {
        if (!userRepository.existsById(userId)) {
            throw new StaffMemberNotFoundException();
        }
        if (command.consentGivenBy() != ConsentGivenBy.SUBJECT) {
            throw new FingerprintValidationException("Staff members give consent for their own fingerprints.");
        }
        return capture(FingerprintSubjectType.STAFF, userId, command, capturedByUserId);
    }

    public CurrentFingerprints staffFingerprints(UUID userId) {
        if (!userRepository.existsById(userId)) {
            throw new StaffMemberNotFoundException();
        }
        return current(FingerprintSubjectType.STAFF, userId);
    }

    public byte[] staffImage(UUID userId, UUID imageId) {
        return image(FingerprintSubjectType.STAFF, userId, imageId);
    }

    // ---- Shared ----------------------------------------------------------------

    private CurrentFingerprints capture(FingerprintSubjectType subjectType, UUID subjectId, CaptureCommand command,
                                        UUID capturedByUserId) {
        List<ValidFinger> fingers = validate(command);

        // Every image goes to S3 before anything is written here, so a failed
        // upload leaves no session pointing at a missing file. (A failure part
        // way through can leave earlier uploads orphaned in the bucket: they are
        // encrypted and unreferenced, and the service account has no delete
        // permission to tidy them up.)
        Map<FingerPosition, String> keys = new EnumMap<>(FingerPosition.class);
        for (ValidFinger finger : fingers) {
            keys.put(finger.input().position(), storage.put(finger.png()));
        }

        FingerprintCaptureSession session = sessionRepository.save(new FingerprintCaptureSession(
                subjectType, subjectId, command.consentGivenBy(), orUnknown(command.stationId(), 100),
                orUnknown(command.deviceModel(), 200), capturedByUserId, clock.instant()));

        for (ValidFinger finger : fingers) {
            CapturedFinger input = finger.input();
            imageRepository.save(new FingerprintImage(session.getId(), input.position(), input.captureMode(),
                    input.nfiq2(), input.liveness(), finger.width(), finger.height(), input.dpi(),
                    keys.get(input.position())));
            if (input.nfiq2() < minNfiq2) {
                annotationRepository.save(new FingerAnnotation(session.getId(), input.position(),
                        FingerAnnotationType.LOW_QUALITY_ACCEPTED, input.lowQualityReason().trim()));
            }
        }
        for (MissingFinger missing : nullSafe(command.missing())) {
            annotationRepository.save(new FingerAnnotation(session.getId(), missing.position(), missing.type(),
                    blankToNull(missing.note())));
        }

        auditLogService.append(capturedByUserId, null, "FINGERPRINTS_CAPTURED",
                subjectType == FingerprintSubjectType.PATIENT ? "Patient" : "User", subjectId.toString(), null,
                AuditDetails.of(
                        "sessionId", session.getId().toString(),
                        "captured", fingers.stream().map(f -> f.input().position().name()).toList(),
                        "missing", nullSafe(command.missing()).stream()
                                .map(m -> m.position().name() + ":" + m.type().name()).toList(),
                        "consentGivenBy", command.consentGivenBy().name(),
                        "stationId", session.getStationId()));
        return current(subjectType, subjectId);
    }

    private record ValidFinger(CapturedFinger input, byte[] png, int width, int height) {
    }

    private List<ValidFinger> validate(CaptureCommand command) {
        if (command.consentGivenBy() == null) {
            throw new FingerprintValidationException("Record who gave consent before saving fingerprints.");
        }
        List<CapturedFinger> captured = nullSafe(command.fingers());
        List<MissingFinger> missing = nullSafe(command.missing());
        if (captured.isEmpty() && missing.isEmpty()) {
            throw new FingerprintValidationException("There are no fingerprints to save.");
        }

        Set<FingerPosition> seen = EnumSet.noneOf(FingerPosition.class);
        for (FingerPosition position : concat(captured.stream().map(CapturedFinger::position).toList(),
                missing.stream().map(MissingFinger::position).toList())) {
            if (position == null) {
                throw new FingerprintValidationException("Every finger needs a position.");
            }
            if (!seen.add(position)) {
                throw new FingerprintValidationException(label(position) + " appears more than once.");
            }
        }

        for (MissingFinger m : missing) {
            if (m.type() == null || !m.type().isMissing()) {
                throw new FingerprintValidationException("Say why " + label(m.position()) + " wasn't captured.");
            }
            if (m.type() == FingerAnnotationType.UNABLE_TO_CAPTURE && blankToNull(m.note()) == null) {
                throw new FingerprintValidationException("Add a note on why " + label(m.position())
                        + " couldn't be captured.");
            }
            requireNoteLength(m.note());
        }

        List<ValidFinger> valid = new ArrayList<>();
        for (CapturedFinger f : captured) {
            String finger = label(f.position());
            if (f.captureMode() == null) {
                throw new FingerprintValidationException(finger + " is missing its capture mode.");
            }
            if (f.liveness() == Liveness.FAKE) {
                throw new FingerprintValidationException("The scanner flagged " + finger
                        + " as a fake finger. Capture it again with the person's real finger.");
            }
            if (f.liveness() == null) {
                throw new FingerprintValidationException(finger + " is missing its liveness result.");
            }
            if (f.nfiq2() < 0 || f.nfiq2() > 100) {
                throw new FingerprintValidationException(finger + " has an invalid quality score.");
            }
            if (!ALLOWED_DPI.contains(f.dpi())) {
                throw new FingerprintValidationException(finger + " must be captured at 500 or 1000 dpi.");
            }
            if (f.nfiq2() < minNfiq2 && blankToNull(f.lowQualityReason()) == null) {
                throw new FingerprintValidationException(finger + " is poor quality (" + f.nfiq2()
                        + "). Recapture it, or give a reason for keeping it.");
            }
            requireNoteLength(f.lowQualityReason());
            valid.add(decode(f));
        }
        return valid;
    }

    // The image is decoded here rather than trusted: it must really be a PNG,
    // and width/height are read from it, not from the request.
    private static ValidFinger decode(CapturedFinger f) {
        String finger = label(f.position());
        byte[] png;
        try {
            png = Base64.getDecoder().decode(f.imageBase64() == null ? "" : f.imageBase64());
        } catch (IllegalArgumentException e) {
            throw new FingerprintValidationException("The image for " + finger + " is corrupted. Capture it again.");
        }
        if (png.length == 0 || png.length > MAX_IMAGE_BYTES
                || !Arrays.equals(Arrays.copyOf(png, PNG_SIGNATURE.length), PNG_SIGNATURE)) {
            throw new FingerprintValidationException("The image for " + finger + " isn't a valid fingerprint image.");
        }
        BufferedImage image;
        try {
            image = ImageIO.read(new ByteArrayInputStream(png));
        } catch (IOException e) {
            image = null;
        }
        if (image == null || image.getWidth() < MIN_DIMENSION || image.getHeight() < MIN_DIMENSION
                || image.getWidth() > MAX_DIMENSION || image.getHeight() > MAX_DIMENSION) {
            throw new FingerprintValidationException("The image for " + finger + " isn't a valid fingerprint image.");
        }
        return new ValidFinger(f, png, image.getWidth(), image.getHeight());
    }

    // Newest session first; the first session that dealt with a finger, either
    // by capturing it or by recording it as missing, decides its current state.
    private CurrentFingerprints current(FingerprintSubjectType subjectType, UUID subjectId) {
        List<FingerprintCaptureSession> sessions =
                sessionRepository.findBySubjectTypeAndSubjectIdOrderByCapturedAtDesc(subjectType, subjectId);
        Map<FingerPosition, CurrentFinger> current = new EnumMap<>(FingerPosition.class);
        if (!sessions.isEmpty()) {
            List<UUID> sessionIds = sessions.stream().map(FingerprintCaptureSession::getId).toList();
            Map<UUID, List<FingerprintImage>> imagesBySession = imageRepository.findBySessionIdIn(sessionIds).stream()
                    .collect(Collectors.groupingBy(FingerprintImage::getSessionId));
            Map<UUID, List<FingerAnnotation>> annotationsBySession = annotationRepository.findBySessionIdIn(sessionIds)
                    .stream().collect(Collectors.groupingBy(FingerAnnotation::getSessionId));
            Map<UUID, String> names = capturerNames(sessions);

            for (FingerprintCaptureSession session : sessions) {
                String capturedBy = names.get(session.getCapturedByUserId());
                Map<FingerPosition, FingerAnnotation> annotations = annotationsBySession
                        .getOrDefault(session.getId(), List.of()).stream()
                        .collect(Collectors.toMap(FingerAnnotation::getFingerPosition, Function.identity()));
                for (FingerprintImage image : imagesBySession.getOrDefault(session.getId(), List.of())) {
                    current.putIfAbsent(image.getFingerPosition(), new CurrentFinger(image.getFingerPosition(), image,
                            annotations.get(image.getFingerPosition()), null, session, capturedBy));
                }
                for (FingerAnnotation annotation : annotations.values()) {
                    if (annotation.getAnnotationType().isMissing()) {
                        current.putIfAbsent(annotation.getFingerPosition(), new CurrentFinger(
                                annotation.getFingerPosition(), null, null, annotation, session, capturedBy));
                    }
                }
            }
        }
        List<CurrentFinger> all = Arrays.stream(FingerPosition.values())
                .map(p -> current.getOrDefault(p, new CurrentFinger(p, null, null, null, null, null)))
                .toList();
        return new CurrentFingerprints(all, sessions.size());
    }

    private Map<UUID, String> capturerNames(List<FingerprintCaptureSession> sessions) {
        Set<UUID> ids = sessions.stream().map(FingerprintCaptureSession::getCapturedByUserId).collect(Collectors.toSet());
        Map<UUID, String> names = new HashMap<>();
        for (User user : userRepository.findAllById(ids)) {
            names.put(user.getId(), (user.getFirstName() + " " + user.getLastName()).trim());
        }
        return names;
    }

    private byte[] image(FingerprintSubjectType subjectType, UUID subjectId, UUID imageId) {
        FingerprintImage image = imageRepository.findById(imageId).orElseThrow(FingerprintImageNotFoundException::new);
        FingerprintCaptureSession session = sessionRepository.findById(image.getSessionId())
                .orElseThrow(FingerprintImageNotFoundException::new);
        // An image id belonging to someone else (a stale link, a guessed id)
        // must not resolve under this person's URL.
        if (session.getSubjectType() != subjectType || !session.getSubjectId().equals(subjectId)) {
            throw new FingerprintImageNotFoundException();
        }
        return storage.get(image.getS3Key());
    }

    private static void requireNoteLength(String note) {
        if (note != null && note.trim().length() > MAX_NOTE) {
            throw new FingerprintValidationException("Notes can be at most " + MAX_NOTE + " characters.");
        }
    }

    private static String label(FingerPosition position) {
        String[] words = position.name().toLowerCase().split("_");
        return Character.toUpperCase(words[0].charAt(0)) + words[0].substring(1) + " " + words[1];
    }

    private static String orUnknown(String value, int maxLength) {
        String trimmed = blankToNull(value);
        if (trimmed == null) {
            return "unknown";
        }
        return trimmed.length() > maxLength ? trimmed.substring(0, maxLength) : trimmed;
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static <T> List<T> nullSafe(List<T> list) {
        return list == null ? List.of() : list;
    }

    private static <T> List<T> concat(List<T> a, List<T> b) {
        List<T> all = new ArrayList<>(a);
        all.addAll(b);
        return all;
    }
}

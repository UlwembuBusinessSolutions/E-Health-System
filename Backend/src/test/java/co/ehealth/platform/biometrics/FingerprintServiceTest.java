package co.ehealth.platform.biometrics;

import co.ehealth.platform.biometrics.FingerprintService.CaptureCommand;
import co.ehealth.platform.biometrics.FingerprintService.CapturedFinger;
import co.ehealth.platform.biometrics.FingerprintService.CurrentFinger;
import co.ehealth.platform.biometrics.FingerprintService.CurrentFingerprints;
import co.ehealth.platform.biometrics.FingerprintService.MissingFinger;
import co.ehealth.platform.core.audit.AuditLogService;
import co.ehealth.platform.identity.PermissionService;
import co.ehealth.platform.identity.UserRepository;
import co.ehealth.platform.patient.Patient;
import co.ehealth.platform.patient.PatientRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class FingerprintServiceTest {

    private static final Instant NOW = Instant.parse("2026-10-28T10:00:00Z");

    private final FingerprintCaptureSessionRepository sessions = mock(FingerprintCaptureSessionRepository.class);
    private final FingerprintImageRepository images = mock(FingerprintImageRepository.class);
    private final FingerAnnotationRepository annotations = mock(FingerAnnotationRepository.class);
    private final FingerprintStorage storage = mock(FingerprintStorage.class);
    private final PatientRepository patients = mock(PatientRepository.class);
    private final UserRepository users = mock(UserRepository.class);
    private final AuditLogService audit = mock(AuditLogService.class);
    private final FingerprintService service = new FingerprintService(sessions, images, annotations, storage,
            patients, users, mock(PermissionService.class), audit, Clock.fixed(NOW, ZoneOffset.UTC), 30);

    private final UUID patientId = UUID.randomUUID();
    private final UUID operatorId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        Patient patient = mock(Patient.class);
        when(patients.findById(patientId)).thenReturn(Optional.of(patient));
        when(patients.existsById(patientId)).thenReturn(true);
        when(storage.put(any())).thenAnswer(inv -> "fingerprints/demo_clinic/" + UUID.randomUUID());
        when(sessions.save(any())).thenAnswer(inv -> withId(inv.getArgument(0)));
        when(images.save(any())).thenAnswer(inv -> withId(inv.getArgument(0)));
        when(annotations.save(any())).thenAnswer(inv -> withId(inv.getArgument(0)));
    }

    @Test
    void poorFingerWithoutAReasonIsRefusedBeforeAnythingIsUploaded() {
        CaptureCommand command = command(List.of(finger(FingerPosition.RIGHT_INDEX, 18, Liveness.LIVE, null)),
                List.of());

        FingerprintValidationException e = assertThrows(FingerprintValidationException.class,
                () -> service.captureForPatient(patientId, command, operatorId));

        assertTrue(e.getMessage().contains("Right index is poor quality"));
        verify(storage, never()).put(any());
        verify(sessions, never()).save(any());
    }

    @Test
    void fakeFingerIsRefused() {
        CaptureCommand command = command(List.of(finger(FingerPosition.LEFT_THUMB, 70, Liveness.FAKE, null)),
                List.of());

        FingerprintValidationException e = assertThrows(FingerprintValidationException.class,
                () -> service.captureForPatient(patientId, command, operatorId));

        assertTrue(e.getMessage().contains("fake finger"));
        verify(storage, never()).put(any());
    }

    @Test
    void aFingerCannotBeBothCapturedAndMissing() {
        CaptureCommand command = command(List.of(finger(FingerPosition.RIGHT_RING, 70, Liveness.LIVE, null)),
                List.of(new MissingFinger(FingerPosition.RIGHT_RING, FingerAnnotationType.AMPUTATED, null)));

        assertThrows(FingerprintValidationException.class,
                () -> service.captureForPatient(patientId, command, operatorId));
    }

    @Test
    void unableToCaptureNeedsANote() {
        CaptureCommand command = command(List.of(),
                List.of(new MissingFinger(FingerPosition.LEFT_LITTLE, FingerAnnotationType.UNABLE_TO_CAPTURE, " ")));

        assertThrows(FingerprintValidationException.class,
                () -> service.captureForPatient(patientId, command, operatorId));
    }

    @Test
    void notAPngIsRefused() {
        CapturedFinger bogus = new CapturedFinger(FingerPosition.RIGHT_INDEX, CaptureMode.RIGHT_FOUR,
                Base64.getEncoder().encodeToString("hello".getBytes()), 70, Liveness.LIVE, 500, null);

        assertThrows(FingerprintValidationException.class,
                () -> service.captureForPatient(patientId, command(List.of(bogus), List.of()), operatorId));
        verify(storage, never()).put(any());
    }

    @Test
    void staffAlwaysConsentForThemselves() {
        UUID staffId = UUID.randomUUID();
        when(users.existsById(staffId)).thenReturn(true);
        CaptureCommand command = new CaptureCommand(ConsentGivenBy.GUARDIAN, "RECEPTION-01", "Kojak",
                List.of(finger(FingerPosition.RIGHT_THUMB, 70, Liveness.LIVE, null)), List.of());

        assertThrows(FingerprintValidationException.class, () -> service.captureForStaff(staffId, command, operatorId));
    }

    @Test
    void savesImagesAnnotationsAndAnAuditEntry() {
        CaptureCommand command = command(
                List.of(finger(FingerPosition.RIGHT_INDEX, 72, Liveness.LIVE, null),
                        finger(FingerPosition.RIGHT_MIDDLE, 22, Liveness.LIVE, "Scarred finger, three attempts")),
                List.of(new MissingFinger(FingerPosition.RIGHT_RING, FingerAnnotationType.AMPUTATED, null)));

        service.captureForPatient(patientId, command, operatorId);

        verify(storage, times(2)).put(any());
        ArgumentCaptor<FingerprintImage> saved = ArgumentCaptor.forClass(FingerprintImage.class);
        verify(images, times(2)).save(saved.capture());
        FingerprintImage index = saved.getAllValues().get(0);
        assertEquals(FingerPosition.RIGHT_INDEX, index.getFingerPosition());
        // Read from the PNG itself, not from the request.
        assertEquals(240, index.getWidthPx());
        assertEquals(320, index.getHeightPx());

        ArgumentCaptor<FingerAnnotation> notes = ArgumentCaptor.forClass(FingerAnnotation.class);
        verify(annotations, times(2)).save(notes.capture());
        assertEquals(FingerAnnotationType.LOW_QUALITY_ACCEPTED, notes.getAllValues().get(0).getAnnotationType());
        assertEquals("Scarred finger, three attempts", notes.getAllValues().get(0).getNote());
        assertEquals(FingerAnnotationType.AMPUTATED, notes.getAllValues().get(1).getAnnotationType());

        verify(audit).append(eq(operatorId), any(), eq("FINGERPRINTS_CAPTURED"), eq("Patient"),
                eq(patientId.toString()), any(), anyString());
    }

    @Test
    void currentSetTakesEachFingerFromTheNewestSessionThatDealtWithIt() {
        FingerprintCaptureSession older = session(NOW.minusSeconds(3600));
        FingerprintCaptureSession newer = session(NOW);
        FingerprintImage oldIndex = image(older, FingerPosition.RIGHT_INDEX);
        FingerprintImage oldMiddle = image(older, FingerPosition.RIGHT_MIDDLE);
        FingerprintImage oldRing = image(older, FingerPosition.RIGHT_RING);
        // The newer sitting recaptured only the index and recorded the ring as injured.
        FingerprintImage newIndex = image(newer, FingerPosition.RIGHT_INDEX);
        FingerAnnotation ringInjured = withId(new FingerAnnotation(newer.getId(), FingerPosition.RIGHT_RING,
                FingerAnnotationType.INJURED, "Bandaged"));

        when(sessions.findBySubjectTypeAndSubjectIdOrderByCapturedAtDesc(FingerprintSubjectType.PATIENT, patientId))
                .thenReturn(List.of(newer, older));
        when(images.findBySessionIdIn(anyCollection())).thenReturn(List.of(oldIndex, oldMiddle, oldRing, newIndex));
        when(annotations.findBySessionIdIn(anyCollection())).thenReturn(List.of(ringInjured));
        when(users.findAllById(any())).thenReturn(List.of());

        CurrentFingerprints current = service.patientFingerprints(patientId);

        assertEquals(10, current.fingers().size());
        assertEquals(2, current.sessionCount());
        assertSame(newIndex, finger(current, FingerPosition.RIGHT_INDEX).image());
        assertSame(oldMiddle, finger(current, FingerPosition.RIGHT_MIDDLE).image());
        CurrentFinger ring = finger(current, FingerPosition.RIGHT_RING);
        assertNull(ring.image());
        assertSame(ringInjured, ring.missing());
        CurrentFinger thumb = finger(current, FingerPosition.LEFT_THUMB);
        assertNull(thumb.image());
        assertNull(thumb.missing());
    }

    @Test
    void anImageIsOnlyServedUnderItsOwnersRecord() {
        FingerprintCaptureSession someoneElses = withId(new FingerprintCaptureSession(FingerprintSubjectType.PATIENT,
                UUID.randomUUID(), ConsentGivenBy.SUBJECT, "RECEPTION-01", "Kojak", operatorId, NOW));
        FingerprintImage image = image(someoneElses, FingerPosition.RIGHT_INDEX);
        when(images.findById(image.getId())).thenReturn(Optional.of(image));
        when(sessions.findById(someoneElses.getId())).thenReturn(Optional.of(someoneElses));

        assertThrows(FingerprintImageNotFoundException.class, () -> service.patientImage(patientId, image.getId()));
        verify(storage, never()).get(anyString());
    }

    @Test
    void anImageIsReturnedDecryptedForItsOwner() {
        FingerprintCaptureSession own = session(NOW);
        FingerprintImage image = image(own, FingerPosition.LEFT_INDEX);
        byte[] png = {1, 2, 3};
        when(images.findById(image.getId())).thenReturn(Optional.of(image));
        when(sessions.findById(own.getId())).thenReturn(Optional.of(own));
        when(storage.get(image.getS3Key())).thenReturn(png);

        assertArrayEquals(png, service.patientImage(patientId, image.getId()));
    }

    // ---- helpers ---------------------------------------------------------------

    private static CaptureCommand command(List<CapturedFinger> fingers, List<MissingFinger> missing) {
        return new CaptureCommand(ConsentGivenBy.SUBJECT, "RECEPTION-01", "Integrated Biometrics KOJAK", fingers,
                missing);
    }

    private static CapturedFinger finger(FingerPosition position, int nfiq2, Liveness liveness, String reason) {
        return new CapturedFinger(position, CaptureMode.RIGHT_FOUR, pngBase64(), nfiq2, liveness, 500, reason);
    }

    private static String pngBase64() {
        BufferedImage image = new BufferedImage(240, 320, BufferedImage.TYPE_BYTE_GRAY);
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            ImageIO.write(image, "png", out);
            return Base64.getEncoder().encodeToString(out.toByteArray());
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private FingerprintCaptureSession session(Instant capturedAt) {
        return withId(new FingerprintCaptureSession(FingerprintSubjectType.PATIENT, patientId, ConsentGivenBy.SUBJECT,
                "RECEPTION-01", "Kojak", operatorId, capturedAt));
    }

    private static FingerprintImage image(FingerprintCaptureSession session, FingerPosition position) {
        return withId(new FingerprintImage(session.getId(), position, CaptureMode.RIGHT_FOUR, 70, Liveness.LIVE, 240,
                320, 500, "fingerprints/demo_clinic/" + UUID.randomUUID()));
    }

    private static CurrentFinger finger(CurrentFingerprints current, FingerPosition position) {
        return current.fingers().stream().filter(f -> f.position() == position).findFirst().orElseThrow();
    }

    private static <T> T withId(T entity) {
        ReflectionTestUtils.setField(entity, "id", UUID.randomUUID());
        return entity;
    }
}

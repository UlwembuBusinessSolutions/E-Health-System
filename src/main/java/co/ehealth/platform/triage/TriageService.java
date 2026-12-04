package co.ehealth.platform.triage;

import co.ehealth.platform.consultation.AllergyStatus;
import co.ehealth.platform.core.audit.AuditDetails;
import co.ehealth.platform.core.audit.AuditLogService;
import co.ehealth.platform.core.tenant.ModuleCode;
import co.ehealth.platform.facility.Facility;
import co.ehealth.platform.facility.FacilityService;
import co.ehealth.platform.identity.ClinicalRoles;
import co.ehealth.platform.identity.Gender;
import co.ehealth.platform.identity.PermissionLevel;
import co.ehealth.platform.identity.PermissionService;
import co.ehealth.platform.identity.User;
import co.ehealth.platform.identity.UserRepository;
import co.ehealth.platform.patient.Patient;
import co.ehealth.platform.patient.PatientArchivedException;
import co.ehealth.platform.patient.PatientService;
import co.ehealth.platform.visit.ConsultationRoom;
import co.ehealth.platform.visit.ConsultationRoomService;
import co.ehealth.platform.visit.Visit;
import co.ehealth.platform.visit.VisitNotFoundException;
import co.ehealth.platform.visit.VisitRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

// Clinical Services -> Vitals: the PHC vitals a clinic takes for a visit, as
// in the City of Tshwane's system (V74). The earlier SATS triage (TEWS score,
// colour, emergency signs, AVPU, mobility, oxygen, pain) is no longer taken;
// readings already taken that way stay on record and readable.
@Service
public class TriageService {

    // Recording or correcting vitals needs a clinical role (ClinicalRoles), a
    // deliberately narrower gate than RECQ:MANAGE alone.

    private final TriageAssessmentRepository triageAssessmentRepository;
    private final VisitRepository visitRepository;
    private final PatientService patientService;
    private final UserRepository userRepository;
    private final AuditLogService auditLogService;
    private final PermissionService permissionService;
    private final Clock clock;
    private final FacilityService facilityService;
    private final ConsultationRoomService roomService;

    public TriageService(TriageAssessmentRepository triageAssessmentRepository, VisitRepository visitRepository,
                          PatientService patientService, UserRepository userRepository,
                          AuditLogService auditLogService, PermissionService permissionService, Clock clock,
                          FacilityService facilityService, ConsultationRoomService roomService) {
        this.triageAssessmentRepository = triageAssessmentRepository;
        this.visitRepository = visitRepository;
        this.patientService = patientService;
        this.userRepository = userRepository;
        this.auditLogService = auditLogService;
        this.permissionService = permissionService;
        this.clock = clock;
        this.facilityService = facilityService;
        this.roomService = roomService;
    }

    public record VitalsCommand(UUID visitId, Double temperatureCelsius, Integer respiratoryRate, Integer pulseRate,
                                Integer systolicBp, Integer diastolicBp, AdditionalObservations observations,
                                String notes, AllergyStatus allergyStatus, String allergies,
                                UUID consultationRoomId, UUID supersedesAssessmentId, Instant observedAt,
                                String idempotencyKey, boolean confirmOutOfRange,
                                RecaptureReason recaptureReason) {
    }

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");

    // Records one set of vitals for a visit. Idempotent: a request carrying a
    // key already used for this visit returns the existing reading instead of
    // a duplicate (a double-click or a retry after a dropped response).
    // Unusual values (outside what a person can plausibly have, or a likely
    // typing slip) must be confirmed. With a consultation room, the patient
    // is sent on to that room (Tshwane's "Refer patient to consultation room").
    // Vitals can be taken again later in the visit (a long wait, a change in
    // condition, the doctor asks): the earlier reading stays and the new one
    // must say why it was retaken. Correcting a wrong entry is different — it
    // supersedes that reading and needs no recapture reason.
    @Transactional
    public TriageAssessment recordVitals(VitalsCommand cmd, UUID staffUserId) {
        permissionService.requireAccess(ModuleCode.RECQ, PermissionLevel.MANAGE);
        permissionService.requireAnyRole(ClinicalRoles.NAMES, ClinicalRoles.DENIED_MESSAGE);

        if (!StringUtils.hasText(cmd.idempotencyKey())) {
            throw new InvalidTriageCaptureException("An idempotency key is required for vitals capture.");
        }
        if (cmd.observedAt() != null && cmd.observedAt().isAfter(clock.instant().plusSeconds(300))) {
            throw new InvalidTriageCaptureException("Observation time cannot be in the future.");
        }
        Optional<TriageAssessment> existing =
                triageAssessmentRepository.findByVisitIdAndIdempotencyKey(cmd.visitId(), cmd.idempotencyKey());
        if (existing.isPresent()) {
            return existing.get();
        }

        Visit visit = visitRepository.findById(cmd.visitId()).orElseThrow(VisitNotFoundException::new);
        Patient patient = patientService.get(visit.getPatientId());
        if (patient.isArchived()) {
            throw new PatientArchivedException();
        }

        AdditionalObservations observations = cmd.observations() == null ? new AdditionalObservations()
                : cmd.observations();
        // The finding is server-derived and immutable after capture. Never
        // accept a client-supplied result as the clinical record.
        observations.headCircumferenceFinding = null;
        LocalDate observationDate = (cmd.observedAt() == null ? clock.instant() : cmd.observedAt())
                .atZone(ZoneOffset.UTC).toLocalDate();
        if (observations.headCircumferenceCm != null) {
            boolean underTwentyFourMonths = patient.getDateOfBirth().plusMonths(24).isAfter(observationDate);
            if (!underTwentyFourMonths && !observations.headCircumferenceClinicallyIndicated) {
                throw new InvalidTriageCaptureException("Head circumference is routinely captured for children under "
                        + "24 months. For an older child, mark it as clinically indicated.");
            }
        }
        observations.traumaPresent = null;
        observations.urinalysisNote = trimToNull(observations.urinalysisNote);
        observations.validate();
        observations.headCircumferenceFinding = headCircumferenceFinding(
                patient.getDateOfBirth(), observationDate, observations.headCircumferenceCm);
        // Only a female patient has a pregnancy test (the form doesn't ask anyone else).
        if ((observations.pregnancyTest != null || observations.pregnancyWeeks != null)
                && patient.getGender() != Gender.FEMALE) {
            throw new InvalidTriageCaptureException("A pregnancy test is only recorded for female patients.");
        }
        boolean anyMeasurement = cmd.temperatureCelsius() != null || cmd.respiratoryRate() != null
                || cmd.pulseRate() != null || cmd.systolicBp() != null || cmd.diastolicBp() != null
                || !observations.isEmpty();
        if (!anyMeasurement) {
            throw new InvalidTriageCaptureException("Enter at least one vital sign.");
        }
        if ((cmd.systolicBp() == null) != (cmd.diastolicBp() == null)) {
            throw new InvalidTriageCaptureException("Enter the blood pressure as systolic/diastolic, e.g. 120/80.");
        }
        if (cmd.systolicBp() != null && cmd.systolicBp() <= cmd.diastolicBp()) {
            throw new InvalidTriageCaptureException("The systolic pressure (first number) must be higher than the "
                    + "diastolic (second).");
        }
        String notes = trimToNull(cmd.notes());
        if (notes != null && notes.length() > 2000) {
            throw new InvalidTriageCaptureException("Vital notes can be at most 2000 characters.");
        }
        String allergies = trimToNull(cmd.allergies());
        if (cmd.allergyStatus() == AllergyStatus.KNOWN && allergies == null) {
            throw new InvalidTriageCaptureException("List the patient's allergies.");
        }
        if (cmd.allergyStatus() != AllergyStatus.KNOWN) {
            allergies = null;
        }

        List<String> warnings = unusualValues(cmd, observations);
        if (!warnings.isEmpty() && !cmd.confirmOutOfRange()) {
            throw new InvalidTriageCaptureException("Confirm these unusual measurements before saving: "
                    + String.join("; ", warnings));
        }

        TriageAssessment superseded = null;
        if (cmd.supersedesAssessmentId() != null) {
            superseded = findAssessment(cmd.supersedesAssessmentId());
            if (!superseded.getVisitId().equals(cmd.visitId())) {
                throw new InvalidTriageCaptureException("That reading doesn't belong to this visit.");
            }
            if (superseded.getStatus() != TriageAssessmentStatus.ACTIVE) {
                throw new InvalidTriageCaptureException("Only the current reading can be corrected.");
            }
        }

        RecaptureReason recapture = null;
        if (superseded == null) {
            List<TriageAssessment> earlier = triageAssessmentRepository.findActiveOrderByObservedAtDesc(cmd.visitId());
            if (!earlier.isEmpty()) {
                if (cmd.recaptureReason() == null) {
                    ZoneId zone = ZoneId.of(facilityService.get(visit.getFacilityId()).getTimezone());
                    throw new InvalidTriageCaptureException("Vitals were already taken for this visit at "
                            + TIME.format(earlier.get(0).getObservedAt().atZone(zone))
                            + ". Choose why you're taking them again.");
                }
                recapture = cmd.recaptureReason();
            }
        }

        ConsultationRoom room = null;
        if (cmd.consultationRoomId() != null) {
            Facility facility = facilityService.get(visit.getFacilityId());
            room = roomService.requireForVisit(cmd.consultationRoomId(), facility);
        }

        Instant now = clock.instant();
        TriageAssessment reading = TriageAssessment.phcVitals(cmd.visitId(), cmd.respiratoryRate(), cmd.pulseRate(),
                cmd.systolicBp(), cmd.diastolicBp(), cmd.temperatureCelsius(), observations, notes,
                cmd.allergyStatus(), allergies, !warnings.isEmpty(), warnings.isEmpty() ? null
                        : String.join("; ", warnings), staffUserId,
                cmd.observedAt() != null ? cmd.observedAt() : now, now, cmd.idempotencyKey());
        if (superseded != null) {
            reading.linkSupersedes(superseded.getId());
        }
        reading.markRecapture(recapture);
        triageAssessmentRepository.save(reading);
        if (superseded != null) {
            superseded.markSuperseded();
            triageAssessmentRepository.save(superseded);
        }
        if (room != null) {
            visit.assignConsultationRoom(room.getId());
            visitRepository.save(visit);
        }

        auditLogService.append(staffUserId, visit.getFacilityId(), "VITALS_RECORDED", "TriageAssessment",
                reading.getId().toString(), null, AuditDetails.of("visitNumber", visit.getVisitNumber(),
                        "corrects", superseded == null ? null : superseded.getId().toString(),
                        "recapture", recapture == null ? null : recapture.name(),
                        "consultationRoom", room == null ? null : room.getName()));
        return reading;
    }

    // Values a person is very unlikely to have — most often a typing slip
    // (a misplaced decimal, a pulse typed into the BP box). Not the clinical
    // normal ranges: those are shown on the form as Fever, Hypertension, ...
    private static List<String> unusualValues(VitalsCommand cmd, AdditionalObservations o) {
        List<String> warnings = new ArrayList<>();
        outside(warnings, cmd.temperatureCelsius(), 30, 43, "Temperature", "°C");
        outside(warnings, cmd.respiratoryRate(), 5, 90, "Respiration rate", "breaths/min");
        outside(warnings, cmd.pulseRate(), 30, 230, "Pulse rate", "bpm");
        outside(warnings, cmd.systolicBp(), 60, 260, "Systolic blood pressure", "mmHg");
        outside(warnings, cmd.diastolicBp(), 30, 160, "Diastolic blood pressure", "mmHg");
        outside(warnings, o.glucoseMmolL, 1, 33, "Blood glucose", "mmol/L");
        outside(warnings, o.weightKg, 0.5, 300, "Weight", "kg");
        outside(warnings, o.heightCm, 30, 230, "Height", "cm");
        outside(warnings, o.headCircumferenceCm, 25, 65, "Head circumference", "cm");
        outside(warnings, o.muacCm, 6, 45, "MUAC", "cm");
        outside(warnings, o.peakFlowLpm, 50, 900, "Peak flow", "L/min");
        outside(warnings, o.haemoglobinGdl, 3, 22, "HB", "g/dL");
        for (Integer v : new Integer[] {cmd.respiratoryRate(), cmd.pulseRate(), cmd.systolicBp(), cmd.diastolicBp()}) {
            if (v != null && v <= 0) {
                throw new InvalidTriageCaptureException("Vital signs must be greater than zero.");
            }
        }
        if (cmd.temperatureCelsius() != null && cmd.temperatureCelsius() <= 0) {
            throw new InvalidTriageCaptureException("Temperature must be greater than zero.");
        }
        return warnings;
    }

    // Keep the finding rules aligned with clinical/vitalsRules.ts. A reading
    // outside the configured assessment ages has no finding; otherwise store
    // the result now so history and printouts never recalculate it at a later age.
    private static HeadCircumferenceFinding headCircumferenceFinding(LocalDate dateOfBirth,
                                                                      LocalDate observedOn,
                                                                      Double circumferenceCm) {
        if (circumferenceCm == null) {
            return null;
        }
        long days = ChronoUnit.DAYS.between(dateOfBirth, observedOn);
        long weeks = days / 7;
        long months = ChronoUnit.MONTHS.between(dateOfBirth, observedOn);
        double lower;
        double upper;
        if (weeks >= 13 && weeks <= 15) {
            lower = 38;
            upper = 43;
        } else if (months == 12) {
            lower = 43.5;
            upper = 48.5;
        } else {
            return null;
        }
        return circumferenceCm >= lower && circumferenceCm <= upper
                ? HeadCircumferenceFinding.NORMAL_SIZE : HeadCircumferenceFinding.ABNORMAL_SIZE;
    }

    private static void outside(List<String> warnings, Number value, double min, double max, String label,
                                String unit) {
        if (value != null && (value.doubleValue() < min || value.doubleValue() > max)) {
            warnings.add(label + " " + value + " " + unit);
        }
    }

    private static String trimToNull(String value) {
        return StringUtils.hasText(value) ? value.trim() : null;
    }

    // A pure mistake — wrong patient, fat-fingered entry — with nothing to
    // replace it, unlike recordVitals(..., supersedesAssessmentId) which
    // corrects by replacing. Still never deletes the row.
    @Transactional
    public TriageAssessment markEnteredInError(UUID assessmentId, String reason, UUID staffUserId) {
        permissionService.requireAccess(ModuleCode.RECQ, PermissionLevel.MANAGE);
        permissionService.requireAnyRole(ClinicalRoles.NAMES, ClinicalRoles.DENIED_MESSAGE);
        if (!StringUtils.hasText(reason)) {
            throw new InvalidTriageCaptureException("A reason is required.");
        }
        TriageAssessment assessment = findAssessment(assessmentId);
        if (assessment.getStatus() != TriageAssessmentStatus.ACTIVE) {
            throw new InvalidTriageCaptureException("Only an active assessment can be marked entered-in-error.");
        }
        assessment.markEnteredInError(reason);
        triageAssessmentRepository.save(assessment);
        Visit visit = visitRepository.findById(assessment.getVisitId()).orElseThrow(VisitNotFoundException::new);
        auditLogService.append(staffUserId, visit.getFacilityId(), "TRIAGE_ASSESSMENT_ENTERED_IN_ERROR",
                "TriageAssessment", assessment.getId().toString(), null, null);
        return assessment;
    }

    // Full history, oldest first — read access only needs RECQ:VIEW
    // (Pharmacist, Social Worker, Compliance Officer, and other read-only
    // roles can see triage results without being able to capture them).
    public List<TriageAssessment> getHistory(UUID visitId) {
        permissionService.requireAccess(ModuleCode.RECQ, PermissionLevel.VIEW);
        return triageAssessmentRepository.findByVisitIdOrderByObservedAtAsc(visitId);
    }

    // Clinical Services -> Vitals: a visit's readings with who took each, so a
    // recapture can show the earlier reading ("at 10:05 by Sr Dlamini").
    public VisitVitalsHistory getVisitHistory(UUID visitId) {
        List<TriageAssessment> items = getHistory(visitId);
        return new VisitVitalsHistory(items, resolveCapturedByNames(items));
    }

    public record VisitVitalsHistory(List<TriageAssessment> items, Map<UUID, String> capturedByNames) {
    }

    public Optional<TriageAssessment> getLatestActive(UUID visitId) {
        permissionService.requireAccess(ModuleCode.RECQ, PermissionLevel.VIEW);
        List<TriageAssessment> active = triageAssessmentRepository.findActiveOrderByObservedAtDesc(visitId);
        return active.isEmpty() ? Optional.empty() : Optional.of(active.get(0));
    }

    // The patient-level Vitals tab (PatientDetailPage) — every capture
    // across every visit this patient has ever had, not just one visit's
    // own timeline, so a clinician can see the trend across a
    // long-standing patient's whole relationship with this facility.
    // from/to filter by observed date (inclusive); either or both may be
    // null for "no bound on that side." Resolves capturedByUserId to a
    // display name here, in the service layer, same as QueueService.toView()
    // already resolves a token's patientId to a name — a raw UUID isn't
    // something a "who captured this" column can show. Paginated the same
    // shape QueueService.listQueueView() already established (page/pageSize
    // clamped, totalElements/totalPages computed, sublist taken after
    // filtering) — an in-memory page over an already-fetched, already-
    // filtered list, the same accepted trade-off that method documents:
    // one patient's vitals history is nowhere near queue-scale data.
    // ascending flips the default newest-first order to oldest-first,
    // reusing the single DESC-ordered fetch rather than adding a second,
    // near-duplicate repository query for the reverse order.
    public PatientVitalsHistoryPage getPatientVitalsHistory(UUID patientId, LocalDate from, LocalDate to,
                                                             boolean ascending, int page, int pageSize) {
        permissionService.requireAccess(ModuleCode.RECQ, PermissionLevel.VIEW);
        List<UUID> visitIds = visitRepository.findByPatientId(patientId).stream().map(Visit::getId).toList();
        List<TriageAssessment> assessments = visitIds.isEmpty() ? List.of()
                : triageAssessmentRepository.findByVisitIdInOrderByObservedAtDesc(visitIds);
        List<TriageAssessment> filtered = (from == null && to == null) ? assessments
                : assessments.stream().filter(a -> withinDateRange(a.getObservedAt(), from, to)).toList();
        List<TriageAssessment> ordered = ascending
                ? filtered.stream().sorted(Comparator.comparing(TriageAssessment::getObservedAt)).toList()
                : filtered;

        int safePage = Math.max(page, 0);
        int safeSize = Math.min(Math.max(pageSize, 1), 100);
        int totalElements = ordered.size();
        int totalPages = totalElements == 0 ? 0 : (int) Math.ceil((double) totalElements / safeSize);
        int fromIndex = Math.min(safePage * safeSize, totalElements);
        int toIndex = Math.min(fromIndex + safeSize, totalElements);
        List<TriageAssessment> pageSlice = ordered.subList(fromIndex, toIndex);

        Map<UUID, String> capturedByNames = resolveCapturedByNames(pageSlice);
        List<PatientVitalsView> items = pageSlice.stream()
                .map(a -> new PatientVitalsView(a, capturedByNames.get(a.getCapturedByUserId())))
                .toList();
        return new PatientVitalsHistoryPage(items, safePage, safeSize, totalElements, totalPages);
    }

    // VitalsPrintPage's fetch-by-id — the print button opens a fresh tab
    // (window.open(), not an in-memory prop), and unlike the on-screen
    // modal that fresh tab has no surrounding page that already shows whose
    // record this is, so the patient's own name/MPI has to travel with the
    // assessment itself here — a printed vitals reading with no patient
    // identifier on it is useless (worse: mixable with someone else's) the
    // moment it leaves the screen. A separate return shape from
    // getPatientVitalsHistory()'s PatientVitalsView rather than adding these
    // fields there too: that list is already scoped to one patient the
    // caller already knows, so resolving it again per row would just be a
    // repeated lookup of the same patient for no reason.
    public VitalsAssessmentDetail getAssessment(UUID assessmentId) {
        permissionService.requireAccess(ModuleCode.RECQ, PermissionLevel.VIEW);
        TriageAssessment assessment = findAssessment(assessmentId);
        Visit visit = visitRepository.findById(assessment.getVisitId()).orElseThrow(VisitNotFoundException::new);
        Patient patient = patientService.get(visit.getPatientId());
        String capturedByName = resolveCapturedByNames(List.of(assessment)).get(assessment.getCapturedByUserId());
        return new VitalsAssessmentDetail(assessment, capturedByName,
                patient.getFirstName() + " " + patient.getLastName(), patient.getMpiNumber());
    }

    // observedAt is a point in time; from/to are calendar dates a clinician
    // picked in a date-range filter — UTC is the same pragmatic choice
    // the visit list makes elsewhere rather than resolving a
    // specific facility's timezone, since a patient's vitals here can span
    // several facilities with no single timezone to prefer.
    private boolean withinDateRange(Instant observedAt, LocalDate from, LocalDate to) {
        LocalDate date = observedAt.atZone(ZoneOffset.UTC).toLocalDate();
        if (from != null && date.isBefore(from)) {
            return false;
        }
        return to == null || !date.isAfter(to);
    }

    private Map<UUID, String> resolveCapturedByNames(List<TriageAssessment> assessments) {
        Set<UUID> userIds = assessments.stream().map(TriageAssessment::getCapturedByUserId)
                .collect(Collectors.toSet());
        return userRepository.findAllById(userIds).stream()
                .collect(Collectors.toMap(User::getId, u -> u.getFirstName() + " " + u.getLastName()));
    }

    public record PatientVitalsView(TriageAssessment assessment, String capturedByName) {
    }

    public record PatientVitalsHistoryPage(List<PatientVitalsView> items, int page, int pageSize,
                                            int totalElements, int totalPages) {
    }

    public record VitalsAssessmentDetail(TriageAssessment assessment, String capturedByName, String patientName,
                                          String patientMpi) {
    }

    private TriageAssessment findAssessment(UUID id) {
        return triageAssessmentRepository.findById(id).orElseThrow(TriageAssessmentNotFoundException::new);
    }

}

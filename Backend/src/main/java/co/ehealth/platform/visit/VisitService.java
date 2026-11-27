package co.ehealth.platform.visit;

import co.ehealth.platform.core.audit.AuditDetails;
import co.ehealth.platform.core.audit.AuditLogService;
import co.ehealth.platform.core.tenant.ModuleCode;
import co.ehealth.platform.facility.Facility;
import co.ehealth.platform.facility.FacilityRepository;
import co.ehealth.platform.facility.FacilityService;
import co.ehealth.platform.facility.FacilityType;
import co.ehealth.platform.identity.PermissionLevel;
import co.ehealth.platform.identity.PermissionService;
import co.ehealth.platform.patient.Patient;
import co.ehealth.platform.patient.PatientClinicService;
import co.ehealth.platform.patient.PatientService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
public class VisitService {

    private static final List<TokenStatus> HOLDING_TOKEN = List.of(TokenStatus.ISSUED, TokenStatus.CALLED,
            TokenStatus.MISSED);

    private final VisitRepository visitRepository;
    private final PatientService patientService;
    private final FacilityService facilityService;
    private final FacilityRepository facilityRepository;
    private final QueueService queueService;
    private final AuditLogService auditLogService;
    private final Clock clock;
    private final PermissionService permissionService;
    private final PatientClinicService patientClinicService;
    private final ServiceStreamService streamService;
    private final QueueTokenRepository queueTokenRepository;
    private final ConsultationRoomService roomService;
    private final VisitSmsService visitSms;

    public VisitService(VisitRepository visitRepository, PatientService patientService,
                         FacilityService facilityService, FacilityRepository facilityRepository,
                         QueueService queueService, AuditLogService auditLogService, Clock clock,
                         PermissionService permissionService, PatientClinicService patientClinicService,
                         ServiceStreamService streamService, QueueTokenRepository queueTokenRepository,
                         ConsultationRoomService roomService, VisitSmsService visitSms) {
        this.visitSms = visitSms;
        this.roomService = roomService;
        this.patientClinicService = patientClinicService;
        this.visitRepository = visitRepository;
        this.patientService = patientService;
        this.facilityService = facilityService;
        this.facilityRepository = facilityRepository;
        this.queueService = queueService;
        this.auditLogService = auditLogService;
        this.clock = clock;
        this.permissionService = permissionService;
        this.streamService = streamService;
        this.queueTokenRepository = queueTokenRepository;
    }

    // PREG-US-019 + RECQ-US-001 in one atomic call — "Visit w/ valid MPI ->
    // token issued" reads as a single hand-off, not create-visit-then-
    // separately-remember-to-issue-a-token. patientService.get()/
    // facilityService.get() are the "no valid MPI -> blocked" and facility-
    // existence guards; both throw their own NotFoundException before any
    // row is written if either id is wrong, per the module-boundary rule
    // (StaffService/OrganizationProvisioningService's own precedent) —
    // visit never touches PatientRepository or FacilityRepository directly.
    @Transactional
    public VisitWithToken createVisit(CreateVisitCommand cmd, UUID staffUserId) {
        permissionService.requireAccess(ModuleCode.RECQ, PermissionLevel.MANAGE);
        Patient patient = patientService.get(cmd.patientId());
        Facility facility = facilityService.get(cmd.facilityId());
        ServiceStream stream = streamService.requireActive(cmd.serviceStream());

        Visit visit = new Visit(cmd.patientId(), cmd.facilityId(), cmd.visitType(), stream.getCode(),
                clock.instant(), staffUserId, null,
                Visit.Details.category(queueService.categoryToday(patient, cmd.facilityId())));
        visit.assignNumber(queueService.nextVisitNumber(cmd.facilityId()));
        visitRepository.save(visit);
        patientClinicService.recordVisit(cmd.patientId(), cmd.facilityId(), staffUserId);

        QueueToken token = queueService.issueAutomaticToken(visit, staffUserId);

        auditLogService.append(staffUserId, cmd.facilityId(), "VISIT_CREATED", "Visit", visit.getId().toString(),
                null, null);

        visitSms.schedule(visit, patient, facility, token);
        return new VisitWithToken(visit, token);
    }

    // ---- Patient Registration -> Add New Visit ------------------------------

    // What reception sees once the patient is found, before opening the
    // visit: how many visits they have had and the last one, the ticket they
    // still hold here (including overnight) and the visit it belongs
    // to, and the headcount category today's visit will be counted in. Visits
    // count once per journey (a transfer's second leg isn't another visit) and
    // only at clinics and hospitals (a pharmacy collection isn't a clinic
    // visit). A patient can visit as often as they need.
    public NewVisitContext newVisitContext(UUID patientId, UUID facilityId) {
        permissionService.requireAccess(ModuleCode.RECQ, PermissionLevel.VIEW);
        Patient patient = patientService.get(patientId);
        Facility facility = facilityService.get(facilityId);
        LocalDate today = LocalDate.ofInstant(clock.instant(), ZoneId.of(facility.getTimezone()));

        List<Visit> visits = clinicVisits(patientId);
        Visit last = visits.isEmpty() ? null : visits.get(0);
        String lastFacilityName = last == null ? null
                : facilityRepository.findById(last.getFacilityId()).map(Facility::getName).orElse(null);
        QueueToken held = openTokenHeld(patientId, facility, today).orElse(null);
        Visit heldVisit = held == null ? null : visitRepository.findById(held.getVisitId()).orElse(null);
        return new NewVisitContext(patient, visits.size(), last, lastFacilityName, held, heldVisit,
                PatientCategory.of(patient.getDateOfBirth(), today));
    }

    public record NewVisitContext(Patient patient, int totalVisits, Visit lastVisit, String lastVisitFacilityName,
                                  QueueToken tokenHeldToday, Visit visitHeldToday, PatientCategory patientCategory) {
    }

    public record AddVisitCommand(UUID patientId, UUID facilityId, String serviceStream, UUID subStreamId,
                                  VisitType visitType, ReferralSource referredBy, FirstStop firstStop,
                                  UUID consultationRoomId, UUID walkInTokenId) {
    }

    // Records the visit and gives the patient their ticket, one of three ways:
    //  - they already hold an unfinished ticket here from the manual token desk:
    //    the desk opened their visit, so the allocation is recorded on it
    //    (same ticket, same visit number);
    //  - they hold a walk-in ticket (walkInTokenId): a new visit takes it over,
    //    so they keep their number and place;
    //  (either way, if reception chose another stream than the ticket's, the
    //  patient is given a ticket in that stream instead and the old one is
    //  cancelled: QueueService.changeStream());
    //  - neither: a new visit with a new ticket in the stream (an emergency at
    //    the front of it).
    // Every new visit gets the next visit number (VST261117-03). Refused only
    // when the visit on the open ticket was already recorded here: that would
    // be the same visit twice.
    @Transactional
    public AddedVisit addVisit(AddVisitCommand cmd, UUID staffUserId) {
        permissionService.requireAccess(ModuleCode.RECQ, PermissionLevel.MANAGE);
        Patient patient = patientService.get(cmd.patientId());
        if (patient.isArchived()) {
            throw new InvalidVisitException(patient.getFirstName() + " " + patient.getLastName()
                    + "'s record is archived.");
        }
        Facility facility = facilityService.get(cmd.facilityId());
        if (!facility.isActive()) {
            throw new InvalidVisitException(facility.getName() + " is not active.");
        }
        if (facility.getType() != FacilityType.CLINIC && facility.getType() != FacilityType.HOSPITAL) {
            throw new InvalidVisitException("Visits are opened at a clinic or hospital, not at "
                    + facility.getName() + ".");
        }
        if (cmd.visitType() == null) {
            throw new InvalidVisitException("Choose the visit type.");
        }
        if (cmd.firstStop() == null) {
            throw new InvalidVisitException("Choose where the patient goes first: the vitals room or consultation.");
        }
        ServiceStream stream = streamService.requireActive(cmd.serviceStream());
        ServiceSubStream subStream = streamService.requireSubStreamFor(stream, cmd.subStreamId());
        // Straight to consultation: the patient is given one of this clinic's rooms.
        ConsultationRoom room = cmd.firstStop() == FirstStop.CONSULTATION
                ? roomService.requireForVisit(cmd.consultationRoomId(), facility) : null;
        LocalDate today = LocalDate.ofInstant(clock.instant(), ZoneId.of(facility.getTimezone()));
        Visit.Details details = new Visit.Details(subStream == null ? null : subStream.getId(), cmd.referredBy(),
                cmd.firstStop(), PatientCategory.of(patient.getDateOfBirth(), today), room == null ? null : room.getId());

        QueueToken held = openTokenHeld(patient.getId(), facility, today).orElse(null);
        QueueToken walkIn = cmd.walkInTokenId() == null ? null
                : queueTokenRepository.findById(cmd.walkInTokenId()).orElse(null);
        Visit visit;
        QueueToken token;
        boolean onDeskTicket = held != null;
        if (held != null) {
            visit = visitRepository.findById(held.getVisitId()).orElseThrow(VisitNotFoundException::new);
            if (visit.hasAllocation()) {
                throw new InvalidVisitException("Visit " + visit.getVisitNumber() + " is already open for "
                        + patient.getFirstName() + " " + patient.getLastName() + " on ticket " + held.getTokenCode()
                        + " at " + facility.getName() + ". Finish or cancel it before adding another visit.");
            }
            if (cmd.walkInTokenId() != null) {
                throw new InvalidVisitException(patient.getFirstName() + " already holds ticket "
                        + held.getTokenCode() + " from the desk: the visit is recorded on that ticket.");
            }
            visit.recordAllocation(cmd.visitType(), stream.getCode(), details);
            visitRepository.save(visit);
            token = held.getServiceStream().equals(stream.getCode()) ? held
                    : queueService.changeStream(held, visit, staffUserId).token();
            if (cmd.visitType() == VisitType.EMERGENCY && token.getPriority() != TokenPriority.EMERGENCY) {
                token = queueService.updatePriority(token.getId(), TokenPriority.EMERGENCY,
                        QueueActionReason.CLINICAL_CONCERN, "Emergency treatment visit", staffUserId).token();
            }
        } else {
            visit = new Visit(patient.getId(), facility.getId(), cmd.visitType(), stream.getCode(), clock.instant(),
                    staffUserId, null, details);
            visit.assignNumber(queueService.nextVisitNumber(facility.getId()));
            visitRepository.save(visit);
            patientClinicService.recordVisit(patient.getId(), facility.getId(), staffUserId);
            if (cmd.walkInTokenId() != null) {
                token = queueService.attachWalkInToken(cmd.walkInTokenId(), patient, visit, staffUserId).token();
            } else {
                token = queueService.issueVisitToken(visit,
                        cmd.visitType() == VisitType.EMERGENCY ? TokenPriority.EMERGENCY : TokenPriority.NORMAL,
                        staffUserId);
            }
        }
        auditLogService.append(staffUserId, facility.getId(), onDeskTicket ? "VISIT_ALLOCATION_RECORDED" : "VISIT_CREATED",
                "Visit", visit.getId().toString(), null,
                AuditDetails.of("visitNumber", visit.getVisitNumber(), "stream", stream.getCode(),
                        "subStream", subStream == null ? null : subStream.getName(), "visitType", cmd.visitType().name(),
                        "referredBy", cmd.referredBy() == null ? null : cmd.referredBy().name(),
                        "firstStop", cmd.firstStop().name(), "room", room == null ? null : room.getName(),
                        "token", token.getTokenCode(),
                        "walkInToken", cmd.walkInTokenId() != null, "deskTicket", onDeskTicket,
                        "replacedToken", replacedTokenCode(held != null ? held : walkIn, token)));
        visitSms.schedule(visit, patient, facility, token);
        return new AddedVisit(visit, token, stream, subStream, room, onDeskTicket,
                replacedTokenCode(held != null ? held : walkIn, token));
    }

    // The ticket the patient was holding, when they were given another one
    // (a new stream, or the pharmacy); null when they keep it.
    private static String replacedTokenCode(QueueToken holding, QueueToken token) {
        return holding == null || holding.getId().equals(token.getId()) ? null : holding.getTokenCode();
    }

    // replacedTokenCode: the ticket the patient handed back, when they were
    // given a new one (another stream than their ticket's, or the pharmacy).
    public record AddedVisit(Visit visit, QueueToken token, ServiceStream stream, ServiceSubStream subStream,
                             ConsultationRoom room, boolean onDeskTicket, String replacedTokenCode) {
    }

    // The patient's visits that count as visits, newest first (see
    // newVisitContext()).
    private List<Visit> clinicVisits(UUID patientId) {
        List<Visit> visits = visitRepository.findByPatientIdOrderByVisitDateTimeDesc(patientId).stream()
                .filter(v -> v.getTransferredFromVisitId() == null).toList();
        Set<UUID> clinicIds = facilityRepository.findAllById(visits.stream().map(Visit::getFacilityId)
                        .collect(Collectors.toSet())).stream()
                .filter(f -> f.getType() == FacilityType.CLINIC || f.getType() == FacilityType.HOSPITAL)
                .map(Facility::getId).collect(Collectors.toSet());
        return visits.stream().filter(v -> clinicIds.contains(v.getFacilityId())).toList();
    }

    private java.util.Optional<QueueToken> openTokenHeld(UUID patientId, Facility facility, LocalDate today) {
        ZoneId zone = ZoneId.of(facility.getTimezone());
        return queueTokenRepository.findPatientOpenTokens(patientId, facility.getId(),
                today.plusDays(1).atStartOfDay(zone).toInstant(),
                HOLDING_TOKEN).stream().findFirst();
    }

    // Clinical Services -> Vitals: the visit a number belongs to, with its
    // patient, clinic and current ticket, so the nurse sees who it is.
    public VisitLookup findByNumber(String visitNumber) {
        permissionService.requireAccess(ModuleCode.RECQ, PermissionLevel.VIEW);
        String number = visitNumber == null ? "" : visitNumber.trim();
        Visit visit = visitRepository.findFirstByVisitNumberIgnoreCaseAndTransferredFromVisitIdIsNull(number)
                .orElseThrow(() -> new InvalidVisitException("No visit has number " + number + "."));
        Patient patient = patientService.get(visit.getPatientId());
        Facility facility = facilityRepository.findById(visit.getFacilityId()).orElseThrow();
        QueueToken token = queueTokenRepository.findFirstByVisitIdOrderByIssuedAtDesc(visit.getId()).orElse(null);
        return new VisitLookup(visit, patient, facility, token);
    }

    public record VisitLookup(Visit visit, Patient patient, Facility facility, QueueToken token) {
    }

    public Visit get(UUID id) {
        permissionService.requireAccess(ModuleCode.RECQ, PermissionLevel.VIEW);
        return visitRepository.findById(id).orElseThrow(VisitNotFoundException::new);
    }

    // The patient record's own Visits tab — every visit this patient has
    // ever had, across every facility, newest first. Resolves each one's
    // facility name via a single batch lookup rather than facilityService.get()
    // per row — same "batch-resolve, don't N+1" shape TriageService.
    // resolveCapturedByNames() already uses for captured-by names, and the
    // same reasoning: a module boundary crossed via a directly-injected
    // repository (not a second service call) for a read-only enrichment,
    // already precedented by this exact service's facilityZone()-equivalent
    // callers elsewhere in this codebase.
    public List<PatientVisitView> getPatientVisitHistory(UUID patientId) {
        permissionService.requireAccess(ModuleCode.RECQ, PermissionLevel.VIEW);
        List<Visit> visits = visitRepository.findByPatientIdOrderByVisitDateTimeDesc(patientId);
        Set<UUID> facilityIds = visits.stream().map(Visit::getFacilityId).collect(Collectors.toSet());
        Map<UUID, String> facilityNames = facilityRepository.findAllById(facilityIds).stream()
                .collect(Collectors.toMap(Facility::getId, Facility::getName));
        return visits.stream()
                .map(v -> new PatientVisitView(v, facilityNames.get(v.getFacilityId())))
                .toList();
    }

    public record CreateVisitCommand(UUID patientId, UUID facilityId, VisitType visitType,
                                      String serviceStream) {
    }

    public record VisitWithToken(Visit visit, QueueToken token) {
    }

    public record PatientVisitView(Visit visit, String facilityName) {
    }
}

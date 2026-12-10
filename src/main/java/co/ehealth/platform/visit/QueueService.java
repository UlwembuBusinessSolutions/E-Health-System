package co.ehealth.platform.visit;

import co.ehealth.platform.core.audit.AuditLogService;
import co.ehealth.platform.core.notification.SmsGateway;
import co.ehealth.platform.core.notification.SmsMessageTemplates;
import co.ehealth.platform.core.tenant.ModuleCode;
import co.ehealth.platform.facility.Facility;
import co.ehealth.platform.facility.FacilityService;
import co.ehealth.platform.facility.FacilityType;
import co.ehealth.platform.identity.Gender;
import co.ehealth.platform.identity.PermissionLevel;
import co.ehealth.platform.identity.PermissionService;
import co.ehealth.platform.identity.NotAuthorizedException;
import co.ehealth.platform.facility.FacilityNotFoundException;
import co.ehealth.platform.facility.FacilityRepository;
import co.ehealth.platform.patient.InvalidIdNumberException;
import co.ehealth.platform.patient.Patient;
import co.ehealth.platform.patient.PatientClinicService;
import co.ehealth.platform.patient.PatientService;
import co.ehealth.platform.patient.SouthAfricanIdNumber;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.http.HttpStatus;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.server.ResponseStatusException;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class QueueService {

    private final QueueTokenRepository queueTokenRepository;
    private QueueCounterRepository queueCounterRepository;
    private final QueueTokenEventRepository queueTokenEventRepository;
    private final QueueTokenIntakeRepository queueTokenIntakeRepository;
    private final VisitRepository visitRepository;
    private final PatientService patientService;
    private final AuditLogService auditLogService;
    private final Clock clock;
    private final PermissionService permissionService;
    private final FacilityRepository facilityRepository;
    private final FacilityService facilityService;
    private final SmsGateway smsGateway;
    private final PatientClinicService patientClinicService;
    private final ServiceStreamService streamService;
    private final VisitSmsService visitSms;

    public QueueService(QueueTokenRepository queueTokenRepository,
                         QueueTokenEventRepository queueTokenEventRepository,
                         QueueTokenIntakeRepository queueTokenIntakeRepository, VisitRepository visitRepository,
                         PatientService patientService, AuditLogService auditLogService, Clock clock,
                         PermissionService permissionService, FacilityRepository facilityRepository,
                         FacilityService facilityService, SmsGateway smsGateway,
                         PatientClinicService patientClinicService, ServiceStreamService streamService,
                         VisitSmsService visitSms) {
        this.visitSms = visitSms;
        this.streamService = streamService;
        this.queueTokenRepository = queueTokenRepository;
        this.queueTokenEventRepository = queueTokenEventRepository;
        this.queueTokenIntakeRepository = queueTokenIntakeRepository;
        this.visitRepository = visitRepository;
        this.patientService = patientService;
        this.auditLogService = auditLogService;
        this.clock = clock;
        this.permissionService = permissionService;
        this.facilityRepository = facilityRepository;
        this.facilityService = facilityService;
        this.smsGateway = smsGateway;
        this.patientClinicService = patientClinicService;
    }

    @Autowired
    public void setQueueCounterRepository(QueueCounterRepository queueCounterRepository) {
        this.queueCounterRepository = queueCounterRepository;
    }

    // RECQ-US-001's automatic path — VisitService.createVisit() calls this
    // in the same transaction as the Visit it just created, "Visit w/ valid
    // MPI -> token issued" being one atomic hand-off rather than two
    // separate client calls. Not manual, always NORMAL priority: nothing
    // about a fresh visit implies urgency yet, unlike a receptionist
    // deliberately issuing an EMERGENCY token at the manual token desk
    // (createManualToken() below).
    QueueToken issueAutomaticToken(Visit visit, UUID issuedByUserId) {
        return issueVisitToken(visit, TokenPriority.NORMAL, issuedByUserId);
    }

    // A new ticket for a visit just opened (Start visit, Add New Visit), in the
    // visit's stream with that stream's letter.
    QueueToken issueVisitToken(Visit visit, TokenPriority priority, UUID issuedByUserId) {
        return issue(visit.getId(), visit.getFacilityId(), streamService.get(visit.getServiceStream()),
                tokenTypeFor(visit.getFacilityId()), priority, false, issuedByUserId,
                QueueTokenEventType.ISSUED, null);
    }

    // A new visit's number (V71): the organisation's next one for today at this facility.
    String nextVisitNumber(UUID facilityId) {
        LocalDate today = LocalDate.ofInstant(clock.instant(), facilityZone(facilityId));
        return Visit.number(today, visitRepository.nextVisitSequence(today));
    }

    // The PHC headcount category of a visit opened today at this facility.
    PatientCategory categoryToday(Patient patient, UUID facilityId) {
        Facility facility = facilityRepository.findById(facilityId).orElseThrow(FacilityNotFoundException::new);
        return PatientCategory.of(patient.getDateOfBirth(),
                LocalDate.ofInstant(clock.instant(), ZoneId.of(facility.getTimezone())));
    }

    // A token issued at a pharmacy facility is a pharmacy token (letter P),
    // whichever way it got there.
    private TokenType tokenTypeFor(UUID facilityId) {
        Facility facility = facilityRepository.findById(facilityId).orElseThrow(FacilityNotFoundException::new);
        return facility.getType() == FacilityType.PHARMACY ? TokenType.PHARMACY : TokenType.STANDARD;
    }

    // The one place a token row is created. transferToken()'s destination
    // side passes TRANSFERRED_IN with a reasonNote pointing back at the
    // origin token — same "distinct event type for the same transition"
    // pattern as CALLED_OUT_OF_ORDER vs CALLED. visitId is null only for a
    // walk-in waiting to be registered.
    private QueueToken issue(UUID visitId, UUID facilityId, ServiceStream stream, TokenType tokenType,
                              TokenPriority priority, boolean manual, UUID issuedByUserId,
                              QueueTokenEventType eventType, String reasonNote) {
        Instant now = clock.instant();
        int tokenNumber = nextTokenNumber(facilityId, tokenType.prefixFor(stream), now);
        QueueToken token = new QueueToken(visitId, facilityId, stream, tokenType, tokenNumber, priority, manual,
                now, issuedByUserId);
        queueTokenRepository.save(token);
        auditLogService.append(issuedByUserId, facilityId,
                manual ? "QUEUE_TOKEN_ISSUED_MANUAL" : "QUEUE_TOKEN_ISSUED", "QueueToken", token.getId().toString(),
                null, null);
        recordEvent(token.getId(), eventType, null, TokenStatus.ISSUED, null, null, null, reasonNote,
                issuedByUserId, now);
        return token;
    }

    // ---- Reception's manual token desk -------------------------------------

    // Who the token is for: a registered patient (patientId), or a walk-in
    // who will register while they wait (names, and an SA ID number unless
    // they have none).
    public record ManualTokenCommand(UUID facilityId, ManualTokenKind kind, UUID patientId, String firstName,
                                     String lastName, String idNumber, LocalDate dateOfBirth,
                                     String serviceStream, VisitReason visitReason, String smsMobileNumber) {
    }

    // STANDARD and EMERGENCY wait in their stream's line at the clinic
    // (EMERGENCY at the very front of it); PHARMACY goes straight to the
    // organization's pharmacy for medicine collection.
    public enum ManualTokenKind {
        STANDARD,
        EMERGENCY,
        PHARMACY
    }

    // Reception management -> Manual token. A registered patient gets a visit
    // and joins their stream's line straight away (or the pharmacy's line for
    // a pharmacy token). A walk-in who isn't registered gets a token with no
    // visit: they wait in the REGISTRATION line, and completeRegistration()
    // moves the same token into their stream once reception has registered
    // them. Either way the ticket carries the stream letter (A004).
    //
    // An SMS with the token code goes out when a mobile number is given. SMS
    // can't stop the token being issued: whatever the SMS service says
    // (including "not configured") is just recorded on the intake.
    @Transactional
    public QueueEntryView createManualToken(ManualTokenCommand command, UUID staffUserId) {
        permissionService.requireAccess(ModuleCode.RECQ, PermissionLevel.MANAGE);
        if (command.kind() == null || command.serviceStream() == null || command.visitReason() == null) {
            throw new InvalidManualTokenException("Choose the token type, stream and reason for the visit.");
        }
        ServiceStream stream = streamService.requireActive(command.serviceStream());
        Facility clinic = facilityRepository.findById(command.facilityId()).orElseThrow(FacilityNotFoundException::new);
        if (!clinic.isActive()) {
            throw new InvalidManualTokenException(clinic.getName() + " is not active.");
        }
        String smsNumber = normalizeMobileNumber(command.smsMobileNumber());
        TokenPriority priority = command.kind() == ManualTokenKind.EMERGENCY ? TokenPriority.EMERGENCY
                : TokenPriority.NORMAL;

        QueueToken token;
        QueueTokenIntake intake;
        if (command.patientId() != null) {
            Patient patient = getPatientForQueueAccess(command.patientId());
            if (patient.isArchived()) {
                throw new InvalidManualTokenException(
                        patient.getFirstName() + " " + patient.getLastName() + "'s record is archived.");
            }
            boolean pharmacy = command.kind() == ManualTokenKind.PHARMACY;
            VisitReason reason = pharmacy ? VisitReason.MEDICATION_COLLECTION : command.visitReason();
            UUID facilityId = pharmacy ? facilityService.dispensingFacilityFor(clinic.getId()).getId() : clinic.getId();
            Visit visit = new Visit(patient.getId(), facilityId, reason.visitType(), stream.getCode(),
                    clock.instant(), staffUserId, null, Visit.Details.category(categoryToday(patient, clinic.getId())));
            visit.assignNumber(nextVisitNumber(facilityId));
            visitRepository.save(visit);
            patientClinicService.recordVisit(patient.getId(), facilityId, staffUserId);
            token = issue(visit.getId(), facilityId, stream,
                    pharmacy ? TokenType.PHARMACY : TokenType.STANDARD, priority, true, staffUserId,
                    QueueTokenEventType.ISSUED, "Manual token");
            intake = QueueTokenIntake.forRegisteredPatient(token.getId(), reason);
        } else {
            // A walk-in who only came to collect medicine still registers first:
            // the token waits in the registration line at the clinic and moves to
            // the pharmacy once they are registered (completeRegistration()).
            boolean toPharmacy = command.kind() == ManualTokenKind.PHARMACY;
            VisitReason reason = toPharmacy ? VisitReason.MEDICATION_COLLECTION : command.visitReason();
            if (toPharmacy) {
                facilityService.dispensingFacilityFor(clinic.getId());
            }
            WalkIn walkIn = validateWalkIn(command);
            token = issue(null, clinic.getId(), stream, TokenType.STANDARD, priority, true,
                    staffUserId, QueueTokenEventType.ISSUED, toPharmacy
                            ? "Manual token - walk-in collecting medicine, registers first"
                            : "Manual token - walk-in, not registered yet");
            intake = QueueTokenIntake.forWalkIn(token.getId(), reason, walkIn.firstName(), walkIn.lastName(),
                    walkIn.idNumber(), walkIn.dateOfBirth(), walkIn.gender(), toPharmacy);
        }

        if (smsNumber != null) {
            Facility tokenFacility = token.getFacilityId().equals(clinic.getId()) ? clinic
                    : facilityRepository.findById(token.getFacilityId()).orElseThrow(FacilityNotFoundException::new);
            intake.recordSms(smsNumber, sendTokenSms(smsNumber, token, tokenFacility), clock.instant());
        }
        queueTokenIntakeRepository.save(intake);
        return toView(token, intake);
    }

    private record WalkIn(String firstName, String lastName, String idNumber, LocalDate dateOfBirth, Gender gender) {
    }

    // Names are required. With an SA ID number, the date of birth and sex come
    // from it (the same parsing patient registration uses), and the number
    // must not belong to someone already registered — they should get a
    // registered token instead. Without one, a date of birth is optional.
    private WalkIn validateWalkIn(ManualTokenCommand command) {
        String firstName = trimToNull(command.firstName());
        String lastName = trimToNull(command.lastName());
        if (firstName == null || lastName == null) {
            throw new InvalidManualTokenException("Enter the patient's first name and surname.");
        }
        if (firstName.length() > 100 || lastName.length() > 100) {
            throw new InvalidManualTokenException("Names can be at most 100 characters.");
        }
        String idNumber = trimToNull(command.idNumber());
        if (idNumber == null) {
            LocalDate dateOfBirth = command.dateOfBirth();
            if (dateOfBirth != null && dateOfBirth.isAfter(LocalDate.now(clock))) {
                throw new InvalidManualTokenException("The date of birth can't be in the future.");
            }
            return new WalkIn(firstName, lastName, null, dateOfBirth, null);
        }
        SouthAfricanIdNumber parsed;
        try {
            parsed = SouthAfricanIdNumber.parse(idNumber);
        } catch (InvalidIdNumberException e) {
            throw new InvalidManualTokenException("That is not a valid South African ID number.");
        }
        findPatientByIdNumberForQueue(idNumber).ifPresent(existing -> {
            throw new InvalidManualTokenException("ID number " + idNumber + " is already registered to "
                    + existing.getFirstName() + " " + existing.getLastName() + " (MPI " + existing.getMpiNumber()
                    + "). Issue the token as a registered patient instead.");
        });
        return new WalkIn(firstName, lastName, idNumber, parsed.dateOfBirth(), parsed.gender());
    }

    // South African mobile numbers as reception types them (0821234567, with
    // or without spaces) or already international (+27821234567). Returns
    // the international form the SMS service needs, or null when none given.
    static String normalizeMobileNumber(String raw) {
        String trimmed = trimToNull(raw);
        if (trimmed == null) {
            return null;
        }
        String digits = trimmed.replaceAll("[\\s()-]", "");
        if (digits.matches("0[6-8]\\d{8}")) {
            return "+27" + digits.substring(1);
        }
        if (digits.matches("\\+27[6-8]\\d{8}")) {
            return digits;
        }
        if (digits.matches("27[6-8]\\d{8}")) {
            return "+" + digits;
        }
        throw new InvalidManualTokenException(
                "Enter a South African mobile number of 10 digits, for example 0821234567.");
    }

    private SmsStatus sendTokenSms(String mobileNumber, QueueToken token, Facility facility) {
        String message = SmsMessageTemplates.manualToken(facility.getName(), token.getTokenCode(),
                token.getIssuedAt(), facility.getTimezone());
        try {
            return switch (smsGateway.send(mobileNumber, message)) {
                case SENT -> SmsStatus.SENT;
                case NOT_CONFIGURED -> SmsStatus.NOT_CONFIGURED;
                case FAILED -> SmsStatus.FAILED;
            };
        } catch (RuntimeException e) {
            return SmsStatus.FAILED;
        }
    }

    // A walk-in in the REGISTRATION line has just been registered (the normal
    // patient registration form, opened from their token). Creates their visit
    // in the stream they asked for and attaches it to the SAME token, so they
    // keep their ticket, number and place and now wait in that stream's line.
    // When the walk-in gave an ID number, it must be the registered patient's:
    // that stops a token being linked to the wrong person.
    @Transactional
    public QueueEntryView completeRegistration(UUID tokenId, UUID patientId, UUID staffUserId) {
        permissionService.requireAccess(ModuleCode.RECQ, PermissionLevel.MANAGE);
        QueueToken token = findToken(tokenId);
        QueueTokenIntake intake = requireWalkIn(token);
        Patient patient = getPatientForQueueAccess(patientId);
        requireSamePerson(token, intake, patient);
        Visit visit = new Visit(patient.getId(), token.getFacilityId(), intake.getVisitReason().visitType(),
                token.getServiceStream(), clock.instant(), staffUserId, null,
                Visit.Details.category(categoryToday(patient, token.getFacilityId())));
        visit.assignNumber(nextVisitNumber(token.getFacilityId()));
        visitRepository.save(visit);
        patientClinicService.recordVisit(patient.getId(), token.getFacilityId(), staffUserId);
        QueueEntryView attached = attachVisit(token, intake, visit, patient, staffUserId);
        Facility facility = facilityRepository.findById(visit.getFacilityId()).orElseThrow(FacilityNotFoundException::new);
        visitSms.schedule(visit, patient, facility, attached.token());
        return attached;
    }

    // Add New Visit for a walk-in who is waiting with a token: the visit
    // reception just opened (VisitService.addVisit()) takes over the walk-in's
    // ticket, so they keep their number and place. The ticket must be at the
    // same clinic. If reception chose another stream than the ticket's, the
    // walk-in is registered on their ticket and then moved to that stream
    // (changeStream()), unless they only came for medicine: they go to the
    // pharmacy either way.
    QueueEntryView attachWalkInToken(UUID tokenId, Patient patient, Visit visit, UUID staffUserId) {
        QueueToken token = findToken(tokenId);
        QueueTokenIntake intake = requireWalkIn(token);
        requireSamePerson(token, intake, patient);
        if (!token.getFacilityId().equals(visit.getFacilityId())) {
            throw new InvalidVisitException("Token " + token.getTokenCode() + " was issued at another clinic.");
        }
        QueueEntryView attached = attachVisit(token, intake, visit, patient, staffUserId);
        if (!intake.isToPharmacy() && !token.getServiceStream().equals(visit.getServiceStream())) {
            return changeStream(token, visit, staffUserId);
        }
        return attached;
    }

    // Add New Visit put the visit in another stream than its ticket's. The
    // ticket's letter is printed and every line is called by its letter, so
    // the patient gets a new ticket in the visit's stream (that stream's
    // letter and next number) and the old ticket is cancelled, like a
    // transfer within the clinic. The priority carries over; the new ticket
    // joins the end of that stream's line.
    QueueEntryView changeStream(QueueToken token, Visit visit, UUID staffUserId) {
        if (!token.getFacilityId().equals(visit.getFacilityId()) || !visit.getId().equals(token.getVisitId())) {
            throw new IllegalArgumentException("Token " + token.getTokenCode() + " is not this visit's ticket");
        }
        ServiceStream from = streamService.get(token.getServiceStream());
        ServiceStream to = streamService.get(visit.getServiceStream());
        QueueToken newToken = issue(visit.getId(), visit.getFacilityId(), to, tokenTypeFor(visit.getFacilityId()),
                token.getPriority(), false, staffUserId, QueueTokenEventType.STREAM_CHANGED,
                "Moved from " + from.getName() + " (ticket " + token.getTokenCode() + ")");
        TokenStatus previousStatus = token.getStatus();
        Instant now = clock.instant();
        String reason = "Moved to " + to.getName() + ": new ticket " + newToken.getTokenCode();
        token.cancel(now, reason, staffUserId);
        queueTokenRepository.save(token);
        auditLogService.append(staffUserId, token.getFacilityId(), "QUEUE_TOKEN_STREAM_CHANGED", "QueueToken",
                token.getId().toString(), null, null);
        recordEvent(token.getId(), QueueTokenEventType.STREAM_CHANGED, previousStatus, TokenStatus.CANCELLED, null,
                null, null, reason, staffUserId, now);
        return toView(newToken);
    }

    private QueueTokenIntake requireWalkIn(QueueToken token) {
        if (!token.isAwaitingRegistration()) {
            throw new InvalidManualTokenException("Token " + token.getTokenCode() + " is already registered.");
        }
        return queueTokenIntakeRepository.findById(token.getId())
                .orElseThrow(() -> new InvalidManualTokenException("Token " + token.getTokenCode()
                        + " has no walk-in details."));
    }

    // When the walk-in gave an ID number, it must be the patient's: that stops
    // a token being linked to the wrong person.
    private static void requireSamePerson(QueueToken token, QueueTokenIntake intake, Patient patient) {
        if (intake.getWalkInIdNumber() != null && !intake.getWalkInIdNumber().equals(patient.getIdNumber())) {
            throw new InvalidManualTokenException("This patient's ID number doesn't match the ID number on token "
                    + token.getTokenCode() + ".");
        }
    }

    // The walk-in's ticket now belongs to this visit: they wait in its stream.
    private QueueEntryView attachVisit(QueueToken token, QueueTokenIntake intake, Visit visit, Patient patient,
                                       UUID staffUserId) {
        Instant now = clock.instant();
        token.linkVisit(visit.getId());
        queueTokenRepository.save(token);
        auditLogService.append(staffUserId, token.getFacilityId(), "QUEUE_TOKEN_REGISTERED", "QueueToken",
                token.getId().toString(), null, null);
        recordEvent(token.getId(), QueueTokenEventType.REGISTERED, token.getStatus(), token.getStatus(), null, null,
                null, "Registered as MPI " + patient.getMpiNumber(), staffUserId, now);
        if (intake.isToPharmacy()) {
            // Came only to collect medicine: now registered, they go to the
            // pharmacy, the same transfer "Send to pharmacy" makes (a new P ticket).
            return sendTokenToPharmacy(token, "Medication collection after registration", staffUserId);
        }
        return toView(token, intake);
    }

    private static String trimToNull(String value) {
        return StringUtils.hasText(value) ? value.trim() : null;
    }

    // RECQ-US-001's "numbering resets daily per station" — this codebase
    // has no Station entity yet (RECQ-US-012, Sprint 4), so "per facility"
    // stands in for it. A plain count-then-increment, not a Postgres
    // sequence: a real sequence can't reset at midnight without extra
    // scheduled maintenance, which is more machinery than a reception
    // desk's daily token count needs at this scale — the small race window
    // under truly simultaneous issuance at the same facility is an accepted
    // trade-off here, unlike PatientService's MPI generation which
    // genuinely needs sequence-level concurrency safety (an MPI collision
    // would corrupt patient identity; a skipped/duplicate queue number
    // just means someone re-prints a ticket). Numbered per ticket letter:
    // the acute line runs A001, A002 ... independently of C001, P001 ...
    private int nextTokenNumber(UUID facilityId, String prefix, Instant now) {
        DayBounds bounds = dayBounds(facilityId, now.atZone(facilityZone(facilityId)).toLocalDate());
        long issuedToday = queueTokenRepository.countByFacilityIdAndTokenPrefixAndIssuedAtBetween(facilityId, prefix,
                bounds.startOfDay(), bounds.startOfNextDay());
        return (int) issuedToday + 1;
    }

    // Day boundaries follow the facility's timezone. Numbering resets daily;
    // unfinished tickets keep their original issue time and remain active.
    private DayBounds dayBounds(UUID facilityId, LocalDate date) {
        ZoneId zone = facilityZone(facilityId);
        Instant startOfDay = date.atStartOfDay(zone).toInstant();
        Instant startOfNextDay = date.plusDays(1).atStartOfDay(zone).toInstant();
        return new DayBounds(startOfDay, startOfNextDay);
    }

    private ZoneId facilityZone(UUID facilityId) {
        String timezone = facilityRepository.findById(facilityId).orElseThrow(FacilityNotFoundException::new)
                .getTimezone();
        return ZoneId.of(timezone);
    }

    private record DayBounds(Instant startOfDay, Instant startOfNextDay) {
    }

    // RECQ-US-011's "live queue" read, minus the push-refresh (Sprint 4,
    // out of scope) — a plain GET is enough to prove the ordering
    // (currently-served, then priority, then earliest issued) is right.
    // Today's queue includes unfinished tickets from earlier days; with `search`,
    // filtered by token number / patient name / MPI (RECQ-US-007) — applied
    // in memory after enrichment rather than in SQL, matching this method's
    // existing "accepted N+1" trade-off below: a single facility's daily
    // queue is realistically a handful of people, not a scale where either
    // the N+1 lookup or an in-memory filter matters yet.
    // lane (optional) narrows the list: a stream shows every ticket with its
    // letter, walk-ins included; REGISTRATION shows walk-ins of every stream;
    // PHARMACY the pharmacy tokens (QueueLane.shows()).
    public QueuePageView listQueueView(UUID facilityId, String search, Set<TokenStatus> statuses,
                                        TokenPriority priority, QueueLane lane, LocalDate date, int page,
                                        int pageSize) {
        return listQueueView(facilityId, search, statuses, priority, lane, date, page, pageSize, false);
    }

    public QueuePageView listQueueView(UUID facilityId, String search, Set<TokenStatus> statuses,
                                        TokenPriority priority, QueueLane lane, LocalDate date, int page,
                                        int pageSize, boolean unassignedOnly) {
        permissionService.requireAccess(ModuleCode.RECQ, PermissionLevel.VIEW);
        ZoneId zone = facilityZone(facilityId);
        LocalDate today = clock.instant().atZone(zone).toLocalDate();
        LocalDate selectedDate = date != null ? date : today;
        DayBounds bounds = dayBounds(facilityId, selectedDate);
        List<QueueToken> tokens = queueTokenRepository
                .findFacilityQueue(facilityId, bounds.startOfDay(), bounds.startOfNextDay(), selectedDate.equals(today));
        if (lane != null) {
            tokens = tokens.stream().filter(lane::shows).toList();
        }
        // One query for every token's desk details rather than one per row.
        Map<UUID, QueueTokenIntake> intakes = queueTokenIntakeRepository
                .findAllById(tokens.stream().map(QueueToken::getId).toList()).stream()
                .collect(Collectors.toMap(QueueTokenIntake::getTokenId, Function.identity()));
        List<QueueEntryView> views = tokens.stream().map(t -> toView(t, intakes.get(t.getId()))).toList();
        if (statuses != null && !statuses.isEmpty()) {
            views = views.stream().filter(v -> statuses.contains(v.token().getStatus())).toList();
        }
        if (unassignedOnly) {
            views = views.stream().filter(v -> v.token().getStatus() == TokenStatus.ISSUED
                    && v.token().getCounterId() == null).toList();
        }
        if (priority != null) {
            views = views.stream().filter(v -> v.token().getPriority() == priority).toList();
        }
        if (StringUtils.hasText(search)) {
            String needle = search.trim().toLowerCase();
            views = views.stream().filter(v -> matchesSearch(v, needle)).toList();
        }
        int safePage = Math.max(page, 0);
        int safeSize = Math.min(Math.max(pageSize, 1), 100);
        int totalElements = views.size();
        int totalPages = totalElements == 0 ? 0 : (int) Math.ceil((double) totalElements / safeSize);
        int from = Math.min(safePage * safeSize, totalElements);
        int to = Math.min(from + safeSize, totalElements);
        return new QueuePageView(views.subList(from, to), safePage, safeSize, totalElements, totalPages, selectedDate,
                today, zone.getId());
    }

    // Token code (A004, or just 4), name, MPI, or a walk-in's ID number.
    private boolean matchesSearch(QueueEntryView view, String needle) {
        QueueTokenIntake intake = view.intake();
        return view.token().getTokenCode().toLowerCase().contains(needle)
                || String.valueOf(view.token().getTokenNumber()).contains(needle)
                || view.patientName().toLowerCase().contains(needle)
                || (view.patientMpi() != null && view.patientMpi().toLowerCase().contains(needle))
                || (intake != null && intake.getWalkInIdNumber() != null && intake.getWalkInIdNumber().contains(needle));
    }

    private QueueEntryView toView(QueueToken token) {
        return toView(token, queueTokenIntakeRepository.findById(token.getId()).orElse(null));
    }

    // A walk-in still waiting to register has no visit or patient yet: their
    // name comes from what reception typed at the desk, and there is no MPI.
    private QueueEntryView toView(QueueToken token, QueueTokenIntake intake) {
        if (token.isAwaitingRegistration()) {
            String name = intake == null ? "Walk-in" : intake.getWalkInFirstName() + " " + intake.getWalkInLastName();
            return new QueueEntryView(token, null, name, null, null, intake);
        }
        Visit visit = visitRepository.findById(token.getVisitId()).orElseThrow(VisitNotFoundException::new);
        Patient patient = getPatientForQueueAccess(visit.getPatientId());
        return new QueueEntryView(token, patient.getId(), patient.getFirstName() + " " + patient.getLastName(),
                patient.getMpiNumber(), visit.getVisitNumber(), intake);
    }

    private Patient getPatientForQueueAccess(UUID patientId) {
        try {
            return patientService.get(patientId);
        } catch (NotAuthorizedException deniedEprAccess) {
            return patientService.getForQueue(patientId);
        }
    }

    private Optional<Patient> findPatientByIdNumberForQueue(String idNumber) {
        try {
            return patientService.findByIdNumber(idNumber);
        } catch (NotAuthorizedException deniedEprAccess) {
            return patientService.findByIdNumberForQueue(idNumber);
        }
    }

    // patientId — not previously exposed here — is what lets the queue
    // page's "Vitals" action link straight to a patient's page (and that
    // patient's specific visit) without the caller having to search for
    // them by name mid-workflow. patientId and patientMpi are null for a
    // walk-in still waiting to register. intake is what the manual token desk
    // captured, or null for a token issued when a visit was started.
    public record QueueEntryView(QueueToken token, UUID patientId, String patientName, String patientMpi,
                                 String visitNumber, QueueTokenIntake intake) {
    }

    public record QueuePageView(List<QueueEntryView> items, int page, int pageSize, int totalElements,
                                int totalPages, LocalDate date, LocalDate today, String timezone) {
    }

    public record QueueCounterView(UUID id, UUID facilityId, String name, long waitingCount,
                                   long calledTodayCount, String calledTokenCode) { }

    public List<QueueCounterView> listCounters(UUID facilityId) {
        permissionService.requireAccess(ModuleCode.RECQ, PermissionLevel.VIEW);
        facilityRepository.findById(facilityId).orElseThrow(FacilityNotFoundException::new);
        DayBounds today = dayBounds(facilityId, clock.instant().atZone(facilityZone(facilityId)).toLocalDate());
        return queueCounterRepository.findByFacilityIdAndActiveTrueOrderByNameAsc(facilityId).stream()
                .map(counter -> new QueueCounterView(counter.getId(), facilityId, counter.getName(),
                        queueTokenRepository.countByCounterIdAndStatus(counter.getId(), TokenStatus.ISSUED),
                        queueTokenRepository.countByFacilityIdAndCounterIdAndCalledAtBetween(
                                facilityId, counter.getId(), today.startOfDay(), today.startOfNextDay()),
                        queueTokenRepository.findFirstByFacilityIdAndCounterIdAndStatusOrderByCalledAtDesc(
                                facilityId, counter.getId(), TokenStatus.CALLED)
                                .map(QueueToken::getTokenCode).orElse(null)))
                .toList();
    }

    public long countUnassignedWaiting(UUID facilityId) {
        permissionService.requireAccess(ModuleCode.RECQ, PermissionLevel.VIEW);
        facilityRepository.findById(facilityId).orElseThrow(FacilityNotFoundException::new);
        return queueTokenRepository.countByFacilityIdAndCounterIdIsNullAndStatus(facilityId, TokenStatus.ISSUED);
    }

    @Transactional
    public QueueCounterView createCounter(UUID facilityId, String name) {
        permissionService.requireAccess(ModuleCode.RECQ, PermissionLevel.MANAGE);
        facilityRepository.findById(facilityId).orElseThrow(FacilityNotFoundException::new);
        String cleanName = StringUtils.hasText(name) ? name.trim() : null;
        if (cleanName == null || cleanName.length() > 80) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Enter a counter name of at most 80 characters.");
        }
        if (queueCounterRepository.existsByFacilityIdAndNameIgnoreCase(facilityId, cleanName)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "A counter with that name already exists here.");
        }
        QueueCounter counter = queueCounterRepository.save(new QueueCounter(facilityId, cleanName, clock.instant()));
        return new QueueCounterView(counter.getId(), facilityId, counter.getName(), 0, 0, null);
    }

    @Transactional
    public QueueEntryView assignCounter(UUID tokenId, UUID counterId, UUID staffUserId) {
        permissionService.requireAccess(ModuleCode.RECQ, PermissionLevel.MANAGE);
        QueueToken token = findToken(tokenId);
        if (counterId != null) requireCounter(token.getFacilityId(), counterId);
        token.assignCounter(counterId);
        queueTokenRepository.save(token);
        auditLogService.append(staffUserId, token.getFacilityId(), "QUEUE_TOKEN_COUNTER_ASSIGNED", "QueueToken",
                token.getId().toString(), null, counterId == null ? null : counterId.toString());
        return toView(token);
    }

    private QueueCounter requireCounter(UUID facilityId, UUID counterId) {
        return queueCounterRepository.findByIdAndFacilityIdAndActiveTrue(counterId, facilityId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                        "That counter is not active at this facility."));
    }

    public List<PatientService.QueuePatientMatch> searchPatientsForQueue(String query) {
        return patientService.searchForQueue(query);
    }

    public PatientService.QueuePatientMatch getQueuePatientSummary(UUID patientId) {
        return patientService.getForQueueSummary(patientId);
    }

    // RECQ-US-003's ticket print/reprint and a future "what happened to
    // this ticket" view — the normalized event history (V21) for one
    // token, oldest first.
    public List<QueueTokenEvent> getTokenHistory(UUID tokenId) {
        permissionService.requireAccess(ModuleCode.RECQ, PermissionLevel.VIEW);
        findToken(tokenId);
        return queueTokenEventRepository.findByTokenIdOrderByOccurredAtAsc(tokenId);
    }

    // RECQ-US-004 — "the highest-priority/longest-waiting token for the
    // station is called." findCallableQueue() already returns the queue in
    // exactly that order (including overnight tickets); calling next is just taking
    // its head. With a lane, the head of that one line (a stream, the
    // pharmacy, or walk-ins waiting to register); without, of all of them.
    @Transactional
    public QueueEntryView callNext(UUID facilityId, QueueLane lane, UUID calledByUserId) {
        return callNext(facilityId, lane, null, calledByUserId);
    }

    @Transactional
    public QueueEntryView callNext(UUID facilityId, QueueLane lane, UUID counterId, UUID calledByUserId) {
        permissionService.requireAccess(ModuleCode.RECQ, PermissionLevel.MANAGE);
        QueueCounter counter = counterId == null ? null : requireCounter(facilityId, counterId);
        Instant now = clock.instant();
        DayBounds bounds = dayBounds(facilityId, now.atZone(facilityZone(facilityId)).toLocalDate());
        QueueToken next = (counter == null
                ? queueTokenRepository.claimNextCallable(facilityId, bounds.startOfNextDay(), lane == null ? null : lane.name())
                : queueTokenRepository.claimNextCallableForCounter(facilityId, bounds.startOfNextDay(),
                        lane == null ? null : lane.name(), counterId))
                .orElseThrow(EmptyQueueException::new);
        next.call(now, counterId);
        queueTokenRepository.save(next);
        auditLogService.append(calledByUserId, facilityId, "QUEUE_TOKEN_CALLED", "QueueToken",
                next.getId().toString(), null, null);
        recordEvent(next.getId(), QueueTokenEventType.CALLED, TokenStatus.ISSUED, TokenStatus.CALLED, null, null,
                null, counter == null ? null : "Called to " + counter.getName(), calledByUserId, now);
        return toView(next);
    }

    // Boosting (or demoting) priority in place — the fix for a real bug:
    // this used to be done by issuing a second manual token against the
    // same visit, which issues a genuinely new token/token-number rather
    // than changing the existing one. That left the original token sitting
    // in today's list untouched, so boosting a waiting patient produced two
    // visible rows for them instead of moving the one row up the queue.
    // This mutates the existing token's priority only — no new token, no
    // change to issuedAt or status.
    @Transactional
    public QueueEntryView updatePriority(UUID tokenId, TokenPriority priority, QueueActionReason reasonCode,
                                         String reasonNote, UUID staffUserId) {
        permissionService.requireAccess(ModuleCode.RECQ, PermissionLevel.MANAGE);
        validateReason(reasonCode, reasonNote);
        QueueToken token = findToken(tokenId);
        TokenPriority previous = token.getPriority();
        token.updatePriority(priority);
        queueTokenRepository.save(token);
        Instant now = clock.instant();
        auditLogService.append(staffUserId, token.getFacilityId(), "QUEUE_TOKEN_PRIORITY_UPDATED", "QueueToken",
                token.getId().toString(), null, null);
        recordEvent(token.getId(), QueueTokenEventType.PRIORITY_CHANGED, token.getStatus(), token.getStatus(),
                previous, priority, reasonCode, reasonNote, staffUserId, now);
        return toView(token);
    }

    @Transactional
    public QueueEntryView callToken(UUID tokenId, QueueActionReason reasonCode, String reasonNote, UUID staffUserId) {
        return callToken(tokenId, reasonCode, reasonNote, null, staffUserId);
    }

    @Transactional
    public QueueEntryView callToken(UUID tokenId, QueueActionReason reasonCode, String reasonNote,
                                    UUID counterId, UUID staffUserId) {
        permissionService.requireAccess(ModuleCode.RECQ, PermissionLevel.MANAGE);
        QueueToken token = findToken(tokenId);
        QueueCounter counter = counterId == null ? null : requireCounter(token.getFacilityId(), counterId);
        Instant now = clock.instant();
        DayBounds bounds = dayBounds(token.getFacilityId(), now.atZone(facilityZone(token.getFacilityId())).toLocalDate());
        // Each line has its own order (an A ticket isn't "skipping" a C ticket),
        // so out-of-order means: not the head of this token's own line.
        QueueLane lane = QueueLane.of(token);
        List<QueueToken> callable = queueTokenRepository.findCallableQueue(token.getFacilityId(),
                bounds.startOfNextDay()).stream().filter(candidate -> QueueLane.of(candidate).equals(lane)).toList();
        if (callable.isEmpty() || callable.stream().noneMatch(candidate -> candidate.getId().equals(tokenId))) {
            throw new InvalidTokenTransitionException(token.getStatus(), TokenStatus.CALLED);
        }
        boolean bypassedOrder = !callable.get(0).getId().equals(tokenId);
        if (bypassedOrder) {
            validateReason(reasonCode, reasonNote);
        }
        token.call(now, counterId);
        queueTokenRepository.save(token);
        auditLogService.append(staffUserId, token.getFacilityId(),
                bypassedOrder ? "QUEUE_TOKEN_CALLED_OUT_OF_ORDER" : "QUEUE_TOKEN_CALLED", "QueueToken",
                token.getId().toString(), null, null);
        recordEvent(token.getId(),
                bypassedOrder ? QueueTokenEventType.CALLED_OUT_OF_ORDER : QueueTokenEventType.CALLED,
                TokenStatus.ISSUED, TokenStatus.CALLED, null, null, bypassedOrder ? reasonCode : null,
                bypassedOrder ? reasonNote : counter == null ? null : "Called to " + counter.getName(), staffUserId, now);
        return toView(token);
    }

    @Transactional
    public QueueEntryView reactivate(UUID tokenId, QueueActionReason reasonCode, String reasonNote, UUID staffUserId) {
        permissionService.requireAccess(ModuleCode.RECQ, PermissionLevel.MANAGE);
        validateReason(reasonCode, reasonNote);
        QueueToken token = findToken(tokenId);
        LocalDate today = clock.instant().atZone(facilityZone(token.getFacilityId())).toLocalDate();
        LocalDate issuedDate = token.getIssuedAt().atZone(facilityZone(token.getFacilityId())).toLocalDate();
        // A missed patient may still be present after midnight. Reopening an
        // already-cancelled historical ticket remains restricted to its day.
        if (issuedDate.isAfter(today) || (token.getStatus() == TokenStatus.CANCELLED && !issuedDate.equals(today))) {
            throw new InvalidTokenTransitionException(token.getStatus(), TokenStatus.ISSUED);
        }
        TokenStatus previousStatus = token.getStatus();
        token.reactivate();
        queueTokenRepository.save(token);
        Instant now = clock.instant();
        auditLogService.append(staffUserId, token.getFacilityId(), "QUEUE_TOKEN_REACTIVATED", "QueueToken",
                token.getId().toString(), null, null);
        recordEvent(token.getId(), QueueTokenEventType.REACTIVATED, previousStatus, TokenStatus.ISSUED, null, null,
                reasonCode, reasonNote, staffUserId, now);
        return toView(token);
    }

    // The out-and-back scenario, step one: a nurse/marshall flags a called
    // token as MISSED when the patient doesn't respond, instead of it
    // silently sitting as CALLED forever (queue-appointments-plan.md
    // §3.8). No automated timeout yet — a deliberate scope cut, see
    // queue-system-improvements.md §3.
    @Transactional
    public QueueEntryView markMissed(UUID tokenId, UUID staffUserId) {
        permissionService.requireAccess(ModuleCode.RECQ, PermissionLevel.MANAGE);
        QueueToken token = findToken(tokenId);
        Instant now = clock.instant();
        token.markMissed(now);
        queueTokenRepository.save(token);
        auditLogService.append(staffUserId, token.getFacilityId(), "QUEUE_TOKEN_MISSED", "QueueToken",
                token.getId().toString(), null, null);
        recordEvent(token.getId(), QueueTokenEventType.MISSED, TokenStatus.CALLED, TokenStatus.MISSED, null, null,
                null, null, staffUserId, now);
        return toView(token);
    }

    // RECQ-US-005 — service finished; the token leaves the active/daily
    // list for good.
    @Transactional
    public QueueEntryView complete(UUID tokenId, UUID staffUserId) {
        permissionService.requireAccess(ModuleCode.RECQ, PermissionLevel.MANAGE);
        QueueToken token = findToken(tokenId);
        Instant now = clock.instant();
        token.complete(now);
        queueTokenRepository.save(token);
        auditLogService.append(staffUserId, token.getFacilityId(), "QUEUE_TOKEN_COMPLETED", "QueueToken",
                token.getId().toString(), null, null);
        recordEvent(token.getId(), QueueTokenEventType.COMPLETED, TokenStatus.CALLED, TokenStatus.COMPLETED, null,
                null, null, null, staffUserId, now);
        return toView(token);
    }

    // RECQ-US-005 — cancellable from ISSUED, CALLED, or MISSED; the reason
    // is mandatory (validated at the controller) and stored on the token
    // itself (current-episode snapshot, cancel_reason) as well as this
    // token's own event history — never as a JSON blob shoved into the
    // generic audit_log the way this used to work (a real bug: audit_log's
    // before/after_value are jsonb, and a raw string there failed the
    // insert outright). The properly normalized event row replaces that
    // workaround entirely.
    @Transactional
    public QueueEntryView cancel(UUID tokenId, String reason, UUID staffUserId) {
        permissionService.requireAccess(ModuleCode.RECQ, PermissionLevel.MANAGE);
        QueueToken token = findToken(tokenId);
        TokenStatus previousStatus = token.getStatus();
        Instant now = clock.instant();
        token.cancel(now, reason, staffUserId);
        queueTokenRepository.save(token);
        auditLogService.append(staffUserId, token.getFacilityId(), "QUEUE_TOKEN_CANCELLED", "QueueToken",
                token.getId().toString(), null, null);
        recordEvent(token.getId(), QueueTokenEventType.CANCELLED, previousStatus, TokenStatus.CANCELLED, null, null,
                null, reason, staffUserId, now);
        return toView(token);
    }

    // A cross-facility transfer, not a new status: reuses cancel()'s exact
    // guard (ISSUED, CALLED, or MISSED — terminal tokens can't be
    // transferred any more than they can be cancelled) rather than teaching
    // QueueToken a new transition, since "this token is done, a new one
    // exists elsewhere" is exactly what cancel-and-reissue already means.
    // The destination gets a genuinely new Visit (Visit.facilityId is
    // immutable, and QueueToken.facilityId is denormalized from it — see
    // both entities' own why-notes) linked back via
    // Visit.transferredFromVisitId, and a fresh token/token-number in the
    // destination facility's own daily sequence.
    @Transactional
    public QueueEntryView transferToken(UUID tokenId, UUID destinationFacilityId, String reason, UUID staffUserId) {
        return transferToken(tokenId, destinationFacilityId, reason, staffUserId, null);
    }

    // tokenType: the ticket the patient gets at the destination; null means a
    // pharmacy ticket at a pharmacy and a standard one anywhere else.
    private QueueEntryView transferToken(UUID tokenId, UUID destinationFacilityId, String reason, UUID staffUserId,
                                         TokenType tokenType) {
        permissionService.requireAccess(ModuleCode.RECQ, PermissionLevel.MANAGE);
        return transferTokenAs(tokenId, destinationFacilityId, reason, staffUserId, tokenType);
    }

    // The transfer itself; callers check who may do it.
    private QueueEntryView transferTokenAs(UUID tokenId, UUID destinationFacilityId, String reason, UUID staffUserId,
                                           TokenType tokenType) {
        QueueToken token = findToken(tokenId);
        if (destinationFacilityId.equals(token.getFacilityId())) {
            throw new InvalidTransferException();
        }
        if (token.isAwaitingRegistration()) {
            throw new InvalidManualTokenException("Register " + token.getTokenCode()
                    + " before transferring it: a walk-in has no visit to transfer yet.");
        }
        var destinationFacility = facilityRepository.findById(destinationFacilityId)
                .orElseThrow(FacilityNotFoundException::new);
        Visit originVisit = visitRepository.findById(token.getVisitId()).orElseThrow(VisitNotFoundException::new);

        TokenStatus previousStatus = token.getStatus();
        Instant now = clock.instant();
        String cancelReason = "Transferred to " + destinationFacility.getName()
                + (StringUtils.hasText(reason) ? ": " + reason : "");
        token.cancel(now, cancelReason, staffUserId);
        queueTokenRepository.save(token);
        auditLogService.append(staffUserId, token.getFacilityId(), "QUEUE_TOKEN_TRANSFERRED_OUT", "QueueToken",
                token.getId().toString(), null, null);
        recordEvent(token.getId(), QueueTokenEventType.TRANSFERRED_OUT, previousStatus, TokenStatus.CANCELLED, null,
                null, null, cancelReason, staffUserId, now);

        Visit destinationVisit = new Visit(originVisit.getPatientId(), destinationFacilityId,
                originVisit.getVisitType(), originVisit.getServiceStream(), now, staffUserId, originVisit.getId(),
                originVisit.details());
        destinationVisit.assignNumber(originVisit.getVisitNumber());
        visitRepository.save(destinationVisit);
        patientClinicService.recordVisit(originVisit.getPatientId(), destinationFacilityId, staffUserId);
        TokenType destinationType = tokenType != null ? tokenType
                : destinationFacility.getType() == FacilityType.PHARMACY ? TokenType.PHARMACY : TokenType.STANDARD;
        QueueToken newToken = issue(destinationVisit.getId(), destinationFacilityId,
                streamService.get(destinationVisit.getServiceStream()), destinationType, token.getPriority(), true, staffUserId,
                QueueTokenEventType.TRANSFERRED_IN, "Transferred from token " + token.getTokenCode());
        auditLogService.append(staffUserId, destinationFacilityId, "QUEUE_TOKEN_TRANSFERRED_IN", "QueueToken",
                newToken.getId().toString(), null, null);

        return toView(newToken);
    }

    // ConsultationService.sign()'s "Send to pharmacy" outcome — resolves
    // whichever token belongs to this visit (there's no visitId index on
    // the everyday facility/day-scoped queue queries, see
    // QueueTokenRepository's own why-note) and delegates to transferToken()
    // above, the same cross-facility transfer staff already use manually
    // from a visible queue row. An already-terminal token (already
    // completed/cancelled/transferred) fails here exactly the way a
    // staff-initiated transfer of a terminal token already would —
    // QueueToken.cancel()'s own transition guard, not a separate check.
    @Transactional
    public QueueEntryView sendVisitToPharmacy(UUID visitId, String reason, UUID staffUserId) {
        QueueToken token = queueTokenRepository.findFirstByVisitIdOrderByIssuedAtDesc(visitId)
                .orElseThrow(QueueTokenNotFoundException::new);
        return sendTokenToPharmacy(token, reason, staffUserId);
    }

    // To the pharmacy that dispenses for the patient's clinic: its own
    // pharmacy line when the clinic dispenses itself (same visit, a new
    // pharmacy ticket), otherwise a transfer to the dispensing facility.
    private QueueEntryView sendTokenToPharmacy(QueueToken token, String reason, UUID staffUserId) {
        Facility dispensing = facilityService.dispensingFacilityFor(token.getFacilityId());
        if (!dispensing.getId().equals(token.getFacilityId())) {
            return transferToken(token.getId(), dispensing.getId(), reason, staffUserId, TokenType.PHARMACY);
        }
        permissionService.requireAccess(ModuleCode.RECQ, PermissionLevel.MANAGE);
        TokenStatus previousStatus = token.getStatus();
        Instant now = clock.instant();
        String note = "Sent to the pharmacy" + (StringUtils.hasText(reason) ? ": " + reason : "");
        token.cancel(now, note, staffUserId);
        queueTokenRepository.save(token);
        recordEvent(token.getId(), QueueTokenEventType.TRANSFERRED_OUT, previousStatus, TokenStatus.CANCELLED, null,
                null, null, note, staffUserId, now);
        Visit visit = visitRepository.findById(token.getVisitId()).orElseThrow(VisitNotFoundException::new);
        QueueToken pharmacyToken = issue(visit.getId(), token.getFacilityId(), streamService.get(visit.getServiceStream()),
                TokenType.PHARMACY, token.getPriority(), true, staffUserId, QueueTokenEventType.TRANSFERRED_IN,
                "Sent to the pharmacy from token " + token.getTokenCode());
        auditLogService.append(staffUserId, token.getFacilityId(), "QUEUE_TOKEN_SENT_TO_PHARMACY", "QueueToken",
                pharmacyToken.getId().toString(), null, null);
        return toView(pharmacyToken);
    }

    @Transactional
    public QueueEntryView transferVisitToFacility(UUID visitId, UUID destinationFacilityId, String reason,
                                                   UUID staffUserId) {
        QueueToken token = queueTokenRepository.findFirstByVisitIdOrderByIssuedAtDesc(visitId)
                .orElseThrow(QueueTokenNotFoundException::new);
        return transferToken(token.getId(), destinationFacilityId, reason, staffUserId);
    }

    // ------------------------------------------------ the pharmacy's ticket
    // Dispensing (Tshwane Dispensing list/order) moves the patient's pharmacy
    // ticket itself. The pharmacist is checked by the dispensing service
    // (PHRM:MANAGE and an SAPC registration), not by RECQ:MANAGE, which
    // pharmacists do not hold.

    // The open pharmacy ticket of the visit the prescription sits on, if any.
    public Optional<QueueToken> openPharmacyToken(UUID visitId) {
        return queueTokenRepository.findFirstByVisitIdOrderByIssuedAtDesc(visitId)
                .filter(t -> t.getTokenType() == TokenType.PHARMACY)
                .filter(t -> t.getStatus() == TokenStatus.ISSUED || t.getStatus() == TokenStatus.CALLED
                        || t.getStatus() == TokenStatus.MISSED);
    }

    // "Call name": the pharmacist calls the patient to the counter. Calling
    // again (the patient didn't come) is allowed; a missed ticket is put back
    // first so the call is recorded against it.
    @Transactional
    public Optional<QueueToken> callAtPharmacy(UUID visitId, UUID staffUserId) {
        Optional<QueueToken> open = openPharmacyToken(visitId);
        open.ifPresent(token -> {
            Instant now = clock.instant();
            TokenStatus before = token.getStatus();
            if (before == TokenStatus.MISSED) {
                token.reactivate();
                recordEvent(token.getId(), QueueTokenEventType.REACTIVATED, before, TokenStatus.ISSUED, null, null,
                        null, "Called again at the pharmacy", staffUserId, now);
                before = TokenStatus.ISSUED;
            }
            boolean recalled = before == TokenStatus.CALLED;
            if (!recalled) {
                token.call(now);
                queueTokenRepository.save(token);
            }
            // A recall is another call event, not a new state transition. Keep
            // the original calledAt so repeat calls don't reset service timing.
            recordEvent(token.getId(), QueueTokenEventType.CALLED, before, TokenStatus.CALLED, null, null, null,
                    recalled ? "Recalled to the pharmacy counter" : "Called to the pharmacy counter", staffUserId, now);
            auditLogService.append(staffUserId, token.getFacilityId(),
                    recalled ? "QUEUE_TOKEN_RECALLED" : "QUEUE_TOKEN_CALLED", "QueueToken",
                    token.getId().toString(), null, null);
        });
        return open;
    }

    // Dispensed and handed over: the patient leaves the pharmacy, so the
    // ticket is completed (called first if the pharmacist never called it).
    @Transactional
    public Optional<QueueToken> completeAtPharmacy(UUID visitId, UUID staffUserId) {
        Optional<QueueToken> open = openPharmacyToken(visitId);
        open.ifPresent(token -> {
            Instant now = clock.instant();
            if (token.getStatus() == TokenStatus.MISSED) {
                token.reactivate();
                recordEvent(token.getId(), QueueTokenEventType.REACTIVATED, TokenStatus.MISSED, TokenStatus.ISSUED, null,
                        null, null, "Served at the pharmacy", staffUserId, now);
            }
            if (token.getStatus() == TokenStatus.ISSUED) {
                token.call(now);
                recordEvent(token.getId(), QueueTokenEventType.CALLED, TokenStatus.ISSUED, TokenStatus.CALLED, null, null,
                        null, "Served at the pharmacy", staffUserId, now);
            }
            token.complete(now);
            queueTokenRepository.save(token);
            recordEvent(token.getId(), QueueTokenEventType.COMPLETED, TokenStatus.CALLED, TokenStatus.COMPLETED, null,
                    null, null, "Medicine dispensed", staffUserId, now);
            auditLogService.append(staffUserId, token.getFacilityId(), "QUEUE_TOKEN_COMPLETED", "QueueToken",
                    token.getId().toString(), null, null);
        });
        return open;
    }

    // Return Prescription: the patient goes back to the clinic that
    // prescribed. A clinic that dispenses itself gets a new ordinary ticket
    // on the same visit; otherwise the visit is transferred back, the same
    // way it came to the pharmacy. Null when the patient has no open
    // pharmacy ticket (nothing to move).
    @Transactional
    public QueueEntryView returnFromPharmacy(UUID visitId, UUID clinicFacilityId, String note, UUID staffUserId) {
        QueueToken token = openPharmacyToken(visitId).orElse(null);
        if (token == null) {
            return null;
        }
        String reason = "Prescription returned by the pharmacy" + (StringUtils.hasText(note) ? ": " + note : "");
        if (clinicFacilityId != null && !clinicFacilityId.equals(token.getFacilityId())) {
            return transferTokenAs(token.getId(), clinicFacilityId, reason, staffUserId, TokenType.STANDARD);
        }
        TokenStatus previousStatus = token.getStatus();
        Instant now = clock.instant();
        token.cancel(now, reason, staffUserId);
        queueTokenRepository.save(token);
        recordEvent(token.getId(), QueueTokenEventType.TRANSFERRED_OUT, previousStatus, TokenStatus.CANCELLED, null,
                null, null, reason, staffUserId, now);
        Visit visit = visitRepository.findById(token.getVisitId()).orElseThrow(VisitNotFoundException::new);
        QueueToken back = issue(visit.getId(), token.getFacilityId(), streamService.get(visit.getServiceStream()),
                TokenType.STANDARD, token.getPriority(), true, staffUserId, QueueTokenEventType.TRANSFERRED_IN,
                "Returned from the pharmacy (token " + token.getTokenCode() + ")");
        auditLogService.append(staffUserId, token.getFacilityId(), "QUEUE_TOKEN_RETURNED_FROM_PHARMACY", "QueueToken",
                back.getId().toString(), null, null);
        return toView(back);
    }

    private QueueToken findToken(UUID tokenId) {
        return queueTokenRepository.findById(tokenId).orElseThrow(QueueTokenNotFoundException::new);
    }

    // RECQ-US-003's ticket print/reprint — the queue page's "Print" button
    // and the "Visit started" success screen both need to fetch one
    // specific token's full details (patient name/MPI included) by id, not
    // a facility-wide list.
    public QueueEntryView getToken(UUID tokenId) {
        permissionService.requireAccess(ModuleCode.RECQ, PermissionLevel.VIEW);
        return toView(findToken(tokenId));
    }

    private void validateReason(QueueActionReason reasonCode, String reasonNote) {
        if (reasonCode == null || (reasonCode == QueueActionReason.OTHER && !StringUtils.hasText(reasonNote))) {
            throw new InvalidQueueReasonException();
        }
    }

    // The single write path for queue_token_events — every transition
    // method above calls this rather than constructing QueueTokenEvent
    // directly, same discipline AuditLogService.append() already
    // establishes for the generic audit trail.
    private void recordEvent(UUID tokenId, QueueTokenEventType eventType, TokenStatus fromStatus,
                              TokenStatus toStatus, TokenPriority fromPriority, TokenPriority toPriority,
                              QueueActionReason reasonCode, String reasonNote, UUID performedByUserId,
                              Instant occurredAt) {
        queueTokenEventRepository.save(new QueueTokenEvent(tokenId, eventType, fromStatus, toStatus, fromPriority,
                toPriority, reasonCode, reasonNote, performedByUserId, occurredAt));
    }
}

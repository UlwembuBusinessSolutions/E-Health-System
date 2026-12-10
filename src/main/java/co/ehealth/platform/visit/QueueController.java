package co.ehealth.platform.visit;

import co.ehealth.platform.core.security.AuthenticatedPrincipal;
import co.ehealth.platform.identity.Gender;
import co.ehealth.platform.patient.PatientService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

// Same gating as VisitController/PatientController — any authenticated
// staff member, not ORG_ADMIN-only. facilityId is always an explicit query
// param rather than inferred from the caller's own User.facilityId: an
// ORG_ADMIN (or any staff assigned to more than one facility) has no
// single "current" facility to default to, same reasoning
// AddStaffScreen's facility dropdown is explicit rather than assumed.
@RestController
public class QueueController {

    private final QueueService queueService;

    public QueueController(QueueService queueService) {
        this.queueService = queueService;
    }

    // RECQ-US-007 — `search` is optional and matches token code/number,
    // patient name, MPI, or a walk-in's ID number (QueueService.matchesSearch()).
    // `lane` keeps one line. Today includes unfinished tickets from prior days;
    // another date searches tickets issued on that day.
    @GetMapping("/api/v1/queue")
    public ResponseEntity<Map<String, Object>> list(@RequestParam UUID facilityId,
                                                       @RequestParam(required = false) String search,
                                                       @RequestParam(required = false) Set<TokenStatus> status,
                                                       @RequestParam(required = false) TokenPriority priority,
                                                       @RequestParam(required = false) QueueLane lane,
                                                       @RequestParam(required = false) LocalDate date,
                                                       @RequestParam(defaultValue = "false") boolean unassignedOnly,
                                                       @RequestParam(defaultValue = "0") int page,
                                                       @RequestParam(defaultValue = "25") int pageSize) {
        QueueService.QueuePageView result =
                queueService.listQueueView(facilityId, search, status, priority, lane, date, page, pageSize,
                        unassignedOnly);
        return ResponseEntity.ok(Map.of(
                "items", result.items().stream().map(QueueEntryResponse::from).toList(),
                "page", result.page(),
                "pageSize", result.pageSize(),
                "totalElements", result.totalElements(),
                "totalPages", result.totalPages(),
                "date", result.date(),
                "today", result.today(),
                "timezone", result.timezone()));
    }

    @GetMapping("/api/v1/queue/counters")
    public ResponseEntity<Map<String, Object>> counters(@RequestParam UUID facilityId) {
        return ResponseEntity.ok(Map.of(
                "items", queueService.listCounters(facilityId).stream().map(QueueCounterResponse::from).toList(),
                "unassignedWaitingCount", queueService.countUnassignedWaiting(facilityId)));
    }

    @GetMapping("/api/v1/queue/patients/search")
    public ResponseEntity<Map<String, Object>> searchPatientsForToken(@RequestParam(required = false) String q) {
        return ResponseEntity.ok(Map.of("items", queueService.searchPatientsForQueue(q)));
    }

    @GetMapping("/api/v1/queue/patients/{id}")
    public ResponseEntity<PatientService.QueuePatientMatch> getPatientForToken(@PathVariable UUID id) {
        return ResponseEntity.ok(queueService.getQueuePatientSummary(id));
    }

    @PostMapping("/api/v1/queue/counters")
    public ResponseEntity<QueueCounterResponse> createCounter(@Valid @RequestBody CreateCounterRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(
                QueueCounterResponse.from(queueService.createCounter(request.facilityId(), request.name())));
    }

    @PatchMapping("/api/v1/queue/tokens/{id}/counter")
    public ResponseEntity<QueueEntryResponse> assignCounter(@PathVariable UUID id,
            @RequestBody CounterAssignmentRequest request,
            @AuthenticationPrincipal AuthenticatedPrincipal staff) {
        return ResponseEntity.ok(QueueEntryResponse.from(queueService.assignCounter(id, request.counterId(), staff.userId())));
    }

    // RECQ-US-003 — one token's full details (patient name/MPI included),
    // for the print/reprint ticket screen. Not date-restricted like the
    // row actions are: reprinting an old ticket for the record is harmless
    // even outside "today."
    @GetMapping("/api/v1/queue/tokens/{id}")
    public ResponseEntity<QueueEntryResponse> get(@PathVariable UUID id) {
        return ResponseEntity.ok(QueueEntryResponse.from(queueService.getToken(id)));
    }

    // The normalized event history (V21) for one token — every issue/call/
    // miss/reactivate/complete/cancel/priority-change, oldest first, each
    // with whoever performed it and any reason captured at the time.
    @GetMapping("/api/v1/queue/tokens/{id}/history")
    public ResponseEntity<Map<String, Object>> history(@PathVariable UUID id) {
        List<QueueTokenEventResponse> events =
                queueService.getTokenHistory(id).stream().map(QueueTokenEventResponse::from).toList();
        return ResponseEntity.ok(Map.of("items", events));
    }

    // RECQ-US-002 — Reception management -> Manual token. Either a registered
    // patient (patientId) or a walk-in (names + optional SA ID number) who
    // waits in the registration line; see QueueService.createManualToken().
    @PostMapping("/api/v1/queue/manual-tokens")
    public ResponseEntity<QueueEntryResponse> createManualToken(@Valid @RequestBody ManualTokenRequest request,
                                                                   @AuthenticationPrincipal AuthenticatedPrincipal staff) {
        QueueService.QueueEntryView created = queueService.createManualToken(new QueueService.ManualTokenCommand(
                request.facilityId(), request.kind(), request.patientId(), request.firstName(), request.lastName(),
                request.idNumber(), request.dateOfBirth(), request.serviceStream(), request.visitReason(),
                request.smsMobileNumber()), staff.userId());
        return ResponseEntity.status(HttpStatus.CREATED).body(QueueEntryResponse.from(created));
    }

    // A walk-in from the registration line has just been registered: attach
    // their new patient record to the same token (same number and place).
    @PostMapping("/api/v1/queue/tokens/{id}/registration")
    public ResponseEntity<QueueEntryResponse> completeRegistration(@PathVariable UUID id,
                                                                      @Valid @RequestBody CompleteRegistrationRequest request,
                                                                      @AuthenticationPrincipal AuthenticatedPrincipal staff) {
        return ResponseEntity.ok(QueueEntryResponse.from(
                queueService.completeRegistration(id, request.patientId(), staff.userId())));
    }

    // The queue page's "Boost to priority" action — changes the existing
    // token's priority in place rather than issuing a new token, which is
    // exactly the bug this fixes (boosting used to spawn a second row for
    // the same visit instead of moving the existing one up the queue).
    @PatchMapping("/api/v1/queue/tokens/{id}/priority")
    public ResponseEntity<QueueEntryResponse> updatePriority(@PathVariable UUID id,
                                                                @Valid @RequestBody UpdatePriorityRequest request,
                                                                @AuthenticationPrincipal AuthenticatedPrincipal staff) {
        return ResponseEntity
                .ok(QueueEntryResponse.from(queueService.updatePriority(id, request.priority(), request.reasonCode(),
                        request.reasonNote(), staff.userId())));
    }

    @PostMapping("/api/v1/queue/tokens/{id}/call")
    public ResponseEntity<QueueEntryResponse> callToken(@PathVariable UUID id,
                                                          @RequestBody(required = false) QueueReasonRequest request,
                                                          @AuthenticationPrincipal AuthenticatedPrincipal staff) {
        QueueReasonRequest reason = request != null ? request : new QueueReasonRequest(null, null, null);
        return ResponseEntity.ok(QueueEntryResponse.from(queueService.callToken(id, reason.reasonCode(),
                reason.reasonNote(), reason.counterId(), staff.userId())));
    }

    @PostMapping("/api/v1/queue/tokens/{id}/reactivate")
    public ResponseEntity<QueueEntryResponse> reactivate(@PathVariable UUID id,
                                                           @Valid @RequestBody QueueReasonRequest request,
                                                           @AuthenticationPrincipal AuthenticatedPrincipal staff) {
        return ResponseEntity.ok(QueueEntryResponse.from(queueService.reactivate(id, request.reasonCode(),
                request.reasonNote(), staff.userId())));
    }

    // RECQ-US-004 — calls whichever token findCallableQueue() already
    // ranks first (highest priority, then longest-waiting) among active
    // ISSUED tokens; the caller doesn't pick which one. With `lane`, only
    // from that line.
    @PostMapping("/api/v1/queue/call-next")
    public ResponseEntity<QueueEntryResponse> callNext(@RequestParam UUID facilityId,
                                                         @RequestParam(required = false) QueueLane lane,
                                                         @RequestParam(required = false) UUID counterId,
                                                         @AuthenticationPrincipal AuthenticatedPrincipal staff) {
        QueueService.QueueEntryView called = queueService.callNext(facilityId, lane, counterId, staff.userId());
        return ResponseEntity.ok(QueueEntryResponse.from(called));
    }

    // The out-and-back scenario, step one — the patient didn't respond to
    // the call.
    @PostMapping("/api/v1/queue/tokens/{id}/missed")
    public ResponseEntity<QueueEntryResponse> markMissed(@PathVariable UUID id,
                                                           @AuthenticationPrincipal AuthenticatedPrincipal staff) {
        return ResponseEntity.ok(QueueEntryResponse.from(queueService.markMissed(id, staff.userId())));
    }

    @PostMapping("/api/v1/queue/tokens/{id}/complete")
    public ResponseEntity<QueueEntryResponse> complete(@PathVariable UUID id,
                                                          @AuthenticationPrincipal AuthenticatedPrincipal staff) {
        return ResponseEntity.ok(QueueEntryResponse.from(queueService.complete(id, staff.userId())));
    }

    @PostMapping("/api/v1/queue/tokens/{id}/cancel")
    public ResponseEntity<QueueEntryResponse> cancel(@PathVariable UUID id,
                                                        @Valid @RequestBody CancelTokenRequest request,
                                                        @AuthenticationPrincipal AuthenticatedPrincipal staff) {
        return ResponseEntity.ok(QueueEntryResponse.from(queueService.cancel(id, request.reason(), staff.userId())));
    }

    // Cancels this ticket (with a note pointing at the destination facility)
    // and issues a brand-new one there against a brand-new Visit — see
    // QueueService.transferToken()'s own why-note for why a transfer isn't
    // modeled as moving the existing token/visit in place. The response is
    // the new token, at the destination facility, not the one that was
    // cancelled.
    @PostMapping("/api/v1/queue/tokens/{id}/transfer")
    public ResponseEntity<QueueEntryResponse> transfer(@PathVariable UUID id,
                                                          @Valid @RequestBody TransferTokenRequest request,
                                                          @AuthenticationPrincipal AuthenticatedPrincipal staff) {
        return ResponseEntity.ok(QueueEntryResponse.from(
                queueService.transferToken(id, request.destinationFacilityId(), request.reason(), staff.userId())));
    }

    // patientId for a registered patient; otherwise firstName/lastName and
    // idNumber (or dateOfBirth when they have no SA ID number) for a walk-in.
    public record ManualTokenRequest(@NotNull UUID facilityId, @NotNull QueueService.ManualTokenKind kind,
                                     UUID patientId, @Size(max = 100) String firstName,
                                     @Size(max = 100) String lastName, @Size(max = 13) String idNumber,
                                     LocalDate dateOfBirth, @NotNull @Size(max = 30) String serviceStream,
                                     @NotNull VisitReason visitReason, @Size(max = 20) String smsMobileNumber) {
    }

    public record CompleteRegistrationRequest(@NotNull UUID patientId) {
    }

    public record UpdatePriorityRequest(@NotNull TokenPriority priority, @NotNull QueueActionReason reasonCode,
                                        String reasonNote) {
    }

    public record QueueReasonRequest(QueueActionReason reasonCode, String reasonNote, UUID counterId) { }

    public record CancelTokenRequest(@NotBlank String reason) {
    }

    public record TransferTokenRequest(@NotNull UUID destinationFacilityId, String reason) {
    }

    public record CreateCounterRequest(@NotNull UUID facilityId, @NotBlank @Size(max = 80) String name) { }
    public record CounterAssignmentRequest(UUID counterId) { }
    public record QueueCounterResponse(UUID id, UUID facilityId, String name, long waitingCount,
                                       long calledTodayCount, String calledTokenCode) {
        static QueueCounterResponse from(QueueService.QueueCounterView counter) {
            return new QueueCounterResponse(counter.id(), counter.facilityId(), counter.name(),
                    counter.waitingCount(), counter.calledTodayCount(), counter.calledTokenCode());
        }
    }

    // patientId/patientMpi are null for a walk-in awaiting registration;
    // intake is what the manual token desk captured (null for tokens issued
    // when a visit was started from the patient record).
    public record QueueEntryResponse(QueueTokenResponse token, UUID patientId, String patientName,
                                      String patientMpi, String visitNumber, IntakeResponse intake) {
        static QueueEntryResponse from(QueueService.QueueEntryView view) {
            return new QueueEntryResponse(QueueTokenResponse.from(view.token()), view.patientId(),
                    view.patientName(), view.patientMpi(), view.visitNumber(), IntakeResponse.from(view.intake()));
        }
    }

    public record IntakeResponse(VisitReason visitReason, boolean walkIn, String firstName, String lastName,
                                 String idNumber, LocalDate dateOfBirth, Gender gender, String smsMobileNumber,
                                 SmsStatus smsStatus, boolean toPharmacy) {
        static IntakeResponse from(QueueTokenIntake intake) {
            if (intake == null) {
                return null;
            }
            return new IntakeResponse(intake.getVisitReason(), intake.isWalkIn(), intake.getWalkInFirstName(),
                    intake.getWalkInLastName(), intake.getWalkInIdNumber(), intake.getWalkInDateOfBirth(),
                    intake.getWalkInGender(), intake.getSmsMobileNumber(), intake.getSmsStatus(),
                    intake.isToPharmacy());
        }
    }

    public record QueueTokenEventResponse(UUID id, QueueTokenEventType eventType, TokenStatus fromStatus,
                                           TokenStatus toStatus, TokenPriority fromPriority, TokenPriority toPriority,
                                           QueueActionReason reasonCode, String reasonNote, UUID performedByUserId,
                                           Instant occurredAt) {
        static QueueTokenEventResponse from(QueueTokenEvent e) {
            return new QueueTokenEventResponse(e.getId(), e.getEventType(), e.getFromStatus(), e.getToStatus(),
                    e.getFromPriority(), e.getToPriority(), e.getReasonCode(), e.getReasonNote(),
                    e.getPerformedByUserId(), e.getOccurredAt());
        }
    }
}

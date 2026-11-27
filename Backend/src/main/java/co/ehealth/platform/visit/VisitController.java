package co.ehealth.platform.visit;

import co.ehealth.platform.core.security.AuthenticatedPrincipal;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

// No @RequestMapping("/api/v1/admin/...") — starting a patient's visit is
// front-line reception/clinical work, same reasoning as PatientController's
// own why-note. Falls through to .anyRequest().authenticated().
@RestController
public class VisitController {

    private final VisitService visitService;
    private final VisitListService visitListService;

    public VisitController(VisitService visitService, VisitListService visitListService) {
        this.visitService = visitService;
        this.visitListService = visitListService;
    }

    // Patient Registration -> Patients' Visits: a clinic's visits between two
    // dates (inclusive), newest first, one row per visit number.
    @GetMapping("/api/v1/visits/list")
    public ResponseEntity<VisitListResponse> list(@RequestParam UUID facilityId, @RequestParam LocalDate from,
                                                  @RequestParam LocalDate to,
                                                  @RequestParam(required = false) String q,
                                                  @RequestParam(required = false) UUID staffId,
                                                  @RequestParam(required = false) String status,
                                                  @RequestParam(defaultValue = "0") int page,
                                                  @RequestParam(defaultValue = "20") int size) {
        return ResponseEntity.ok(VisitListResponse.from(visitListService.list(
                new VisitListService.VisitListQuery(facilityId, from, to, q, staffId, status, page, size))));
    }

    // The same list as a CSV: every visit the filters match, not one page
    // (VisitListService.export(); written to the audit trail).
    @GetMapping("/api/v1/visits/list/export")
    public ResponseEntity<byte[]> export(@RequestParam UUID facilityId, @RequestParam LocalDate from,
                                         @RequestParam LocalDate to, @RequestParam(required = false) String q,
                                         @RequestParam(required = false) UUID staffId,
                                         @RequestParam(required = false) String status,
                                         @AuthenticationPrincipal AuthenticatedPrincipal staff) {
        VisitListService.VisitListExport export = visitListService.export(
                new VisitListService.VisitListQuery(facilityId, from, to, q, staffId, status, 0, 0), staff.userId());
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(export.filename()).build().toString())
                .contentType(MediaType.parseMediaType("text/csv;charset=UTF-8"))
                .body(export.csv().getBytes(StandardCharsets.UTF_8));
    }

    public record VisitListItem(UUID visitId, String visitNumber, Instant visitDateTime, String serviceStream,
                                String tokenCode, UUID patientId, String mpiNumber, String firstName, String lastName,
                                String status, Instant consultationDate, String consultationBy) {
        static VisitListItem from(VisitListRepository.VisitRow r) {
            return new VisitListItem(r.getVisitId(), r.getVisitNumber(), Instant.ofEpochSecond(r.getVisitEpoch()),
                    r.getServiceStream(), r.getTokenCode(), r.getPatientId(), r.getMpiNumber(), r.getFirstName(),
                    r.getLastName(), r.getStatus(),
                    r.getConsultedEpoch() == null ? null : Instant.ofEpochSecond(r.getConsultedEpoch()),
                    r.getConsultedByName());
        }
    }

    public record StaffOptionResponse(UUID id, String name) {
    }

    public record VisitListResponse(UUID facilityId, String facilityName, List<VisitListItem> items, int page, int size,
                                    long totalItems, int totalPages, List<StaffOptionResponse> staff) {
        static VisitListResponse from(VisitListService.VisitListPage p) {
            return new VisitListResponse(p.facility().getId(), p.facility().getName(),
                    p.items().stream().map(VisitListItem::from).toList(), p.page(), p.size(), p.totalItems(),
                    p.totalPages(), p.staff().stream().map(s -> new StaffOptionResponse(s.getId(), s.getName())).toList());
        }
    }

    // PREG-US-019 + RECQ-US-001 — creates the visit and, in the same
    // transaction, issues its queue token (VisitService.createVisit()'s
    // own why-note). The response carries both so the reception UI can
    // show the token number immediately, without a second round trip.
    @PostMapping("/api/v1/visits")
    public ResponseEntity<VisitWithTokenResponse> create(@Valid @RequestBody CreateVisitRequest request,
                                                           @AuthenticationPrincipal AuthenticatedPrincipal staff) {
        var command = new VisitService.CreateVisitCommand(request.patientId(), request.facilityId(),
                request.visitType(), request.serviceStream());
        VisitService.VisitWithToken result = visitService.createVisit(command, staff.userId());
        return ResponseEntity.status(HttpStatus.CREATED).body(VisitWithTokenResponse.from(result));
    }

    // Patient Registration -> Add New Visit: what reception confirms once the
    // patient is found (total visits, the last one, a ticket still held here
    // today, the headcount category).
    @GetMapping("/api/v1/visits/new-visit/context")
    public ResponseEntity<NewVisitContextResponse> newVisitContext(@RequestParam UUID patientId,
                                                                   @RequestParam UUID facilityId) {
        return ResponseEntity.ok(NewVisitContextResponse.from(visitService.newVisitContext(patientId, facilityId)));
    }

    // Add New Visit: opens the visit and gives the patient their ticket (the
    // walk-in ticket they already hold, or a new one in the stream).
    @PostMapping("/api/v1/visits/new-visit")
    public ResponseEntity<AddedVisitResponse> addVisit(@Valid @RequestBody AddVisitRequest request,
                                                       @AuthenticationPrincipal AuthenticatedPrincipal staff) {
        return ResponseEntity.status(HttpStatus.CREATED).body(AddedVisitResponse.from(
                visitService.addVisit(request.toCommand(), staff.userId())));
    }

    // Clinical Services -> Vitals: enter the visit number, see whose visit it is.
    @GetMapping("/api/v1/visits/number/{visitNumber}")
    public ResponseEntity<VisitLookupResponse> byNumber(@PathVariable String visitNumber) {
        return ResponseEntity.ok(VisitLookupResponse.from(visitService.findByNumber(visitNumber)));
    }

    public record VisitLookupPatient(UUID id, String mpiNumber, String firstName, String lastName,
                                     LocalDate dateOfBirth, co.ehealth.platform.identity.Gender gender) {
    }

    public record VisitLookupResponse(UUID visitId, String visitNumber, Instant visitDateTime, UUID facilityId,
                                      String facilityName, String serviceStream, FirstStop firstStop,
                                      UUID consultationRoomId, VisitLookupPatient patient, String tokenCode,
                                      TokenStatus tokenStatus) {
        static VisitLookupResponse from(VisitService.VisitLookup l) {
            var v = l.visit();
            var p = l.patient();
            return new VisitLookupResponse(v.getId(), v.getVisitNumber(), v.getVisitDateTime(), l.facility().getId(),
                    l.facility().getName(), v.getServiceStream(), v.getFirstStop(), v.getConsultationRoomId(),
                    new VisitLookupPatient(p.getId(), p.getMpiNumber(), p.getFirstName(), p.getLastName(),
                            p.getDateOfBirth(), p.getGender()),
                    l.token() == null ? null : l.token().getTokenCode(), l.token() == null ? null : l.token().getStatus());
        }
    }

    @GetMapping("/api/v1/visits/{id}")
    public ResponseEntity<VisitResponse> get(@PathVariable UUID id) {
        return ResponseEntity.ok(VisitResponse.from(visitService.get(id)));
    }

    // The patient record's Visits tab — every visit this patient has ever
    // had, newest first, each one carrying the facility's name so the UI
    // never has to resolve facilityId itself.
    @GetMapping("/api/v1/patients/{patientId}/visits")
    public ResponseEntity<Map<String, Object>> patientVisitHistory(@PathVariable UUID patientId) {
        var items = visitService.getPatientVisitHistory(patientId).stream()
                .map(PatientVisitResponse::from).toList();
        return ResponseEntity.ok(Map.of("items", items));
    }

    public record CreateVisitRequest(@NotNull UUID patientId, @NotNull UUID facilityId,
                                      @NotNull VisitType visitType, @NotBlank @Size(max = 30) String serviceStream) {
    }

    public record AddVisitRequest(@NotNull UUID patientId, @NotNull UUID facilityId,
                                  @NotBlank @Size(max = 30) String serviceStream, UUID subStreamId,
                                  @NotNull VisitType visitType, ReferralSource referredBy,
                                  @NotNull FirstStop firstStop, UUID consultationRoomId, UUID walkInTokenId) {
        VisitService.AddVisitCommand toCommand() {
            return new VisitService.AddVisitCommand(patientId, facilityId, serviceStream, subStreamId, visitType,
                    referredBy, firstStop, consultationRoomId, walkInTokenId);
        }
    }

    public record VisitResponse(UUID id, String visitNumber, UUID patientId, UUID facilityId, VisitType visitType,
                                 String serviceStream, UUID subStreamId, ReferralSource referredBy,
                                 FirstStop firstStop, UUID consultationRoomId, PatientCategory patientCategory,
                                 Instant visitDateTime, String smsMobileNumber, VisitSmsStatus smsStatus) {
        static VisitResponse from(Visit v) {
            return new VisitResponse(v.getId(), v.getVisitNumber(), v.getPatientId(), v.getFacilityId(), v.getVisitType(),
                    v.getServiceStream(), v.getSubStreamId(), v.getReferredBy(), v.getFirstStop(),
                    v.getConsultationRoomId(), v.getPatientCategory(), v.getVisitDateTime(),
                    v.getSmsMobileNumber(), v.getSmsStatus());
        }
    }

    public record LastVisitResponse(String visitNumber, Instant visitDateTime, String facilityName,
                                    VisitType visitType, String serviceStream) {
    }

    // heldToday keeps its existing API name but includes unfinished overnight
    // tickets. visitRecorded says whether Add New Visit has already recorded
    // that ticket's visit; if not, saving records it on the same ticket.
    public record HeldTicketResponse(QueueTokenResponse token, String visitNumber, boolean visitRecorded) {
    }

    public record NewVisitContextResponse(int totalVisits, LastVisitResponse lastVisit, HeldTicketResponse heldToday,
                                          PatientCategory patientCategory) {
        static NewVisitContextResponse from(VisitService.NewVisitContext c) {
            Visit last = c.lastVisit();
            Visit held = c.visitHeldToday();
            return new NewVisitContextResponse(c.totalVisits(), last == null ? null
                    : new LastVisitResponse(last.getVisitNumber(), last.getVisitDateTime(), c.lastVisitFacilityName(),
                            last.getVisitType(), last.getServiceStream()),
                    c.tokenHeldToday() == null ? null : new HeldTicketResponse(QueueTokenResponse.from(c.tokenHeldToday()),
                            held == null ? null : held.getVisitNumber(), held != null && held.hasAllocation()),
                    c.patientCategory());
        }
    }

    public record AddedVisitResponse(VisitResponse visit, QueueTokenResponse token, String streamName,
                                     String subStreamName, String consultationRoomName, boolean onDeskTicket,
                                     String replacedTokenCode) {
        static AddedVisitResponse from(VisitService.AddedVisit added) {
            return new AddedVisitResponse(VisitResponse.from(added.visit()), QueueTokenResponse.from(added.token()),
                    added.stream().getName(), added.subStream() == null ? null : added.subStream().getName(),
                    added.room() == null ? null : added.room().getName(), added.onDeskTicket(),
                    added.replacedTokenCode());
        }
    }

    public record VisitWithTokenResponse(VisitResponse visit, QueueTokenResponse token) {
        static VisitWithTokenResponse from(VisitService.VisitWithToken result) {
            return new VisitWithTokenResponse(VisitResponse.from(result.visit()),
                    QueueTokenResponse.from(result.token()));
        }
    }

    public record PatientVisitResponse(UUID id, String visitNumber, UUID facilityId, String facilityName,
                                        VisitType visitType, String serviceStream, Instant visitDateTime,
                                        UUID transferredFromVisitId) {
        static PatientVisitResponse from(VisitService.PatientVisitView v) {
            return new PatientVisitResponse(v.visit().getId(), v.visit().getVisitNumber(), v.visit().getFacilityId(),
                    v.facilityName(),
                    v.visit().getVisitType(), v.visit().getServiceStream(), v.visit().getVisitDateTime(),
                    v.visit().getTransferredFromVisitId());
        }
    }
}

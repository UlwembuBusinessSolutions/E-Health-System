package co.ehealth.platform.pharmacy.dispensing;

import co.ehealth.platform.core.audit.AuditDetails;
import co.ehealth.platform.core.audit.AuditLogService;
import co.ehealth.platform.core.tenant.ModuleCode;
import co.ehealth.platform.facility.Facility;
import co.ehealth.platform.facility.FacilityRepository;
import co.ehealth.platform.identity.PermissionLevel;
import co.ehealth.platform.identity.PermissionService;
import co.ehealth.platform.identity.StaffService;
import co.ehealth.platform.identity.User;
import co.ehealth.platform.identity.UserRepository;
import co.ehealth.platform.pharmacy.Prescription;
import co.ehealth.platform.pharmacy.PrescriptionItem;
import co.ehealth.platform.pharmacy.PrescriptionItemNotFoundException;
import co.ehealth.platform.pharmacy.PrescriptionItemRepository;
import co.ehealth.platform.pharmacy.PrescriptionService;
import co.ehealth.platform.pharmacy.PrescriptionStatus;
import co.ehealth.platform.pharmacy.dispensing.DispenseAllocationService.DispenseOutcome;
import co.ehealth.platform.pharmacy.dispensing.DispenseAllocationService.DispenseRequest;
import co.ehealth.platform.visit.QueueService;
import co.ehealth.platform.visit.QueueToken;
import co.ehealth.platform.visit.QueueTokenRepository;
import co.ehealth.platform.visit.Visit;
import co.ehealth.platform.visit.VisitRepository;
import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

// Tshwane's Dispensing list and Dispensing/order page, on top of the
// item-level dispensing that already exists:
//  - the list: the day's prescriptions at the pharmacy with their ticket,
//    clinic and status, "Call name" and "Dispensing";
//  - the order: one submit that issues each line from the batch the
//    pharmacist chose (qty issued), records the lines not dispensed (ND) with
//    a reason, records the hand-over (notes, signature) and closes the
//    patient's pharmacy ticket;
//  - Return Prescription: sends the patient back to the clinic before
//    anything is dispensed.
// There is no "patient buys" line here: what the pharmacy cannot issue is not
// dispensed, with its reason.
@Service
public class DispenseOrderService {

    public static final List<String> NOT_DISPENSED_REASONS = List.of(
            "Out of stock", "Patient has enough at home", "Patient refused", "Prescriber cancelled the item",
            "Duplicate item", "Other");

    private final EntityManager em;
    private final DispensingGuard guard;
    private final PrescriptionItemRepository itemRepository;
    private final DispenseAllocationService allocationService;
    private final PrescriptionService prescriptionService;
    private final CollectionRules collectionRules;
    private final PrescriptionCollectionRepository collectionRepository;
    private final PrescriptionRollup rollup;
    private final QueueService queue;
    private final QueueTokenRepository tokens;
    private final VisitRepository visits;
    private final FacilityRepository facilities;
    private final UserRepository users;
    private final StaffService staff;
    private final PermissionService permissions;
    private final AuditLogService audit;
    private final Clock clock;

    public DispenseOrderService(EntityManager em, DispensingGuard guard, PrescriptionItemRepository itemRepository,
                                DispenseAllocationService allocationService, PrescriptionService prescriptionService,
                                CollectionRules collectionRules, PrescriptionCollectionRepository collectionRepository,
                                PrescriptionRollup rollup, QueueService queue, QueueTokenRepository tokens,
                                VisitRepository visits, FacilityRepository facilities, UserRepository users,
                                StaffService staff, PermissionService permissions, AuditLogService audit, Clock clock) {
        this.em = em;
        this.guard = guard;
        this.itemRepository = itemRepository;
        this.allocationService = allocationService;
        this.prescriptionService = prescriptionService;
        this.collectionRules = collectionRules;
        this.collectionRepository = collectionRepository;
        this.rollup = rollup;
        this.queue = queue;
        this.tokens = tokens;
        this.visits = visits;
        this.facilities = facilities;
        this.users = users;
        this.staff = staff;
        this.permissions = permissions;
        this.audit = audit;
        this.clock = clock;
    }

    // ---------------------------------------------------------------- list

    // state: WAITING (still to dispense), DONE (dispensed or closed with
    // lines not dispensed), RETURNED, or ALL.
    public record ListRow(UUID prescriptionId, String serialNumber, String status, String state, Instant createdAt,
                          UUID patientId, String patientName, String mpiNumber, UUID visitId, String ticket,
                          String ticketStatus, UUID clinicId, String clinicName, String prescriberName, int items,
                          int itemsWaiting, BigDecimal totalCost, Instant returnedAt, LocalDate followUpDate,
                          LocalTime followUpTime) {
    }

    @Transactional(readOnly = true)
    @SuppressWarnings("unchecked")
    public List<ListRow> list(UUID facilityId, LocalDate from, LocalDate to, String state, UUID clinicId, String search) {
        permissions.requireAccess(ModuleCode.PHRM, PermissionLevel.VIEW);
        Facility pharmacy = facilities.findById(facilityId)
                .orElseThrow(() -> new DispensingValidationException("Choose the pharmacy."));
        ZoneId zone = ZoneId.of(pharmacy.getTimezone());
        LocalDate today = LocalDate.now(clock.withZone(zone));
        LocalDate start = from == null ? today : from;
        LocalDate end = to == null ? today : to;
        if (end.isBefore(start)) {
            throw new DispensingValidationException("The 'to' date is before the 'from' date.");
        }
        if (start.plusDays(93).isBefore(end)) {
            throw new DispensingValidationException("Choose at most three months at a time.");
        }
        String wanted = state == null ? "ALL" : state;
        List<Object[]> rows = em.createNativeQuery("""
                SELECT p.id, p.serial_number, p.status, p.created_at, p.patient_id,
                       pt.first_name || ' ' || pt.last_name, pt.mpi_number, p.visit_id, o.facility_id, cf.name,
                       u.first_name || ' ' || u.last_name,
                       (SELECT count(*) FROM prescription_items i WHERE i.prescription_id = p.id),
                       (SELECT count(*) FROM prescription_items i WHERE i.prescription_id = p.id AND i.status = 'PENDING'),
                       p.total_cost, p.returned_at, a.appointment_date, a.appointment_time
                FROM prescriptions p
                JOIN patients pt ON pt.id = p.patient_id
                LEFT JOIN visits o ON o.id = COALESCE(p.prescribed_on_visit_id, p.visit_id)
                LEFT JOIN facilities cf ON cf.id = o.facility_id
                LEFT JOIN users u ON u.id = p.prescriber_id
                LEFT JOIN appointments a ON a.id = p.follow_up_appointment_id AND a.status <> 'CANCELLED'
                WHERE p.facility_id = :f AND p.created_at >= :from AND p.created_at < :to
                ORDER BY p.created_at
                """)
                .setParameter("f", facilityId)
                .setParameter("from", Timestamp.from(start.atStartOfDay(zone).toInstant()))
                .setParameter("to", Timestamp.from(end.plusDays(1).atStartOfDay(zone).toInstant()))
                .getResultList();
        String q = search == null ? "" : search.trim().toLowerCase();
        List<ListRow> result = new ArrayList<>();
        for (Object[] r : rows) {
            UUID visitId = (UUID) r[7];
            String status = (String) r[2];
            Instant returnedAt = instant(r[14]);
            String rowState = returnedAt != null ? "RETURNED"
                    : status.equals("PENDING") || status.equals("PARTIALLY_DISPENSED") ? "WAITING" : "DONE";
            if (!wanted.equals("ALL") && !wanted.equals(rowState)) {
                continue;
            }
            if (clinicId != null && !clinicId.equals(r[8])) {
                continue;
            }
            String name = (String) r[5];
            if (!q.isEmpty() && !(name.toLowerCase().contains(q) || ((String) r[6]).toLowerCase().contains(q)
                    || ((String) r[1]).toLowerCase().contains(q))) {
                continue;
            }
            QueueToken token = tokens.findFirstByVisitIdOrderByIssuedAtDesc(visitId).orElse(null);
            result.add(new ListRow((UUID) r[0], (String) r[1], status, rowState, instant(r[3]), (UUID) r[4], name,
                    (String) r[6], visitId, token == null ? null : token.getTokenCode(),
                    token == null ? null : token.getStatus().name(), (UUID) r[8], (String) r[9], (String) r[10],
                    ((Number) r[11]).intValue(), ((Number) r[12]).intValue(), (BigDecimal) r[13], returnedAt,
                    r[15] == null ? null : ((java.sql.Date) r[15]).toLocalDate(),
                    r[16] == null ? null : ((java.sql.Time) r[16]).toLocalTime()));
        }
        return result;
    }

    // ------------------------------------------------------- order header

    public record FollowUp(UUID appointmentId, LocalDate date, LocalTime time, String reason, String clinicName,
                           String status) {
    }

    public record Returned(Instant at, String byName, String note) {
    }

    public record OrderHeader(UUID prescriptionId, String ticket, String ticketStatus, String pharmacyName,
                              String dispenserName, String dispenserRegistration, boolean canDispense,
                              FollowUp followUp, Returned returned, List<String> notDispensedReasons) {
    }

    @Transactional(readOnly = true)
    public OrderHeader header(UUID prescriptionId, UUID userId) {
        permissions.requireAccess(ModuleCode.PHRM, PermissionLevel.VIEW);
        Prescription p = guard.loadPrescription(prescriptionId);
        QueueToken token = tokens.findFirstByVisitIdOrderByIssuedAtDesc(p.getVisitId()).orElse(null);
        Facility pharmacy = facilities.findById(p.getFacilityId()).orElse(null);
        User me = users.findById(userId).orElse(null);
        return new OrderHeader(prescriptionId, token == null ? null : token.getTokenCode(),
                token == null ? null : token.getStatus().name(), pharmacy == null ? null : pharmacy.getName(),
                me == null ? null : me.getFirstName() + " " + me.getLastName(),
                me == null ? null : me.getSapcNumber(), staff.getLicenseStatus(userId).canDispense(),
                followUp(prescriptionId), returned(prescriptionId), NOT_DISPENSED_REASONS);
    }

    @Transactional(readOnly = true)
    @SuppressWarnings("unchecked")
    public FollowUp followUp(UUID prescriptionId) {
        List<Object[]> rows = em.createNativeQuery("""
                SELECT a.id, a.appointment_date, a.appointment_time, a.reason, f.name, a.status
                FROM prescriptions p JOIN appointments a ON a.id = p.follow_up_appointment_id
                JOIN facilities f ON f.id = a.facility_id WHERE p.id = :id
                """).setParameter("id", prescriptionId).getResultList();
        if (rows.isEmpty()) {
            return null;
        }
        Object[] r = rows.get(0);
        return new FollowUp((UUID) r[0], ((java.sql.Date) r[1]).toLocalDate(), ((java.sql.Time) r[2]).toLocalTime(),
                (String) r[3], (String) r[4], (String) r[5]);
    }

    @SuppressWarnings("unchecked")
    private Returned returned(UUID prescriptionId) {
        List<Object[]> rows = em.createNativeQuery("""
                SELECT p.returned_at, u.first_name || ' ' || u.last_name, p.return_note
                FROM prescriptions p LEFT JOIN users u ON u.id = p.returned_by
                WHERE p.id = :id AND p.returned_at IS NOT NULL
                """).setParameter("id", prescriptionId).getResultList();
        return rows.isEmpty() ? null : new Returned(instant(rows.get(0)[0]), (String) rows.get(0)[1],
                (String) rows.get(0)[2]);
    }

    // ------------------------------------------------------------ dispense

    // quantity: the qty issued from batchId (null batch = first to expire).
    // notDispensed: ND, with notDispensedReason (and a note for "Other").
    public record BatchAllocation(UUID batchId, Integer quantity) {
    }

    public record OrderLine(UUID itemId, UUID batchId, Integer quantity, boolean notDispensed,
                            String notDispensedReason, String note, List<BatchAllocation> allocations) {
        // Keep the original single-batch request shape working for existing clients.
        public OrderLine(UUID itemId, UUID batchId, Integer quantity, boolean notDispensed,
                         String notDispensedReason, String note) {
            this(itemId, batchId, quantity, notDispensed, notDispensedReason, note, null);
        }
    }

    public record OrderInput(List<OrderLine> lines, String notes, String signature, WitnessCredentials witness) {
    }

    public record IssuedLine(UUID itemId, String drugName, int quantity, List<LotDraw> lots, int stillOwed) {
    }

    public record SkippedLine(UUID itemId, String drugName, String reason) {
    }

    public record OrderOutcome(UUID prescriptionId, String status, List<IssuedLine> issued, List<SkippedLine> notDispensed,
                               UUID collectionId, String ticket, boolean ticketClosed) {
    }

    @Transactional
    public OrderOutcome dispense(UUID prescriptionId, OrderInput input, UUID userId) {
        DispensingActor actor = guard.requireDispenser(userId);
        Prescription prescription = guard.loadPrescription(prescriptionId);
        if (prescription.getReturnedAt() != null) {
            throw new DispensingConflictException("This prescription was returned to the clinic. It can't be dispensed.");
        }
        List<OrderLine> lines = input == null || input.lines() == null ? List.of() : input.lines();
        if (lines.isEmpty()) {
            throw new DispensingValidationException("Enter the quantity issued for each medicine, or mark it not dispensed.");
        }
        String notes = trimmed(input.notes(), 500, "The notes");
        Map<UUID, PrescriptionItem> items = itemRepository.findByPrescriptionId(prescriptionId).stream()
                .collect(Collectors.toMap(PrescriptionItem::getId, Function.identity()));
        Set<UUID> seen = new HashSet<>();
        for (OrderLine line : lines) {
            PrescriptionItem item = items.get(line.itemId());
            if (item == null || !seen.add(line.itemId())) {
                throw new PrescriptionItemNotFoundException();
            }
            if (item.getStatus() == PrescriptionStatus.DISPENSED) {
                throw new DispensingConflictException(item.getDrugName() + " has already been dispensed.");
            }
            if (line.notDispensed()) {
                if (line.allocations() != null && !line.allocations().isEmpty()) {
                    throw new DispensingValidationException(item.getDrugName()
                            + ": remove the batch quantities before marking it not dispensed.");
                }
                if (line.notDispensedReason() == null || !NOT_DISPENSED_REASONS.contains(line.notDispensedReason())) {
                    throw new DispensingValidationException(item.getDrugName() + ": choose why it is not dispensed.");
                }
                if ("Other".equals(line.notDispensedReason()) && !StringUtils.hasText(line.note())) {
                    throw new DispensingValidationException(item.getDrugName() + ": say why it is not dispensed.");
                }
            } else if (line.allocations() != null && !line.allocations().isEmpty()) {
                Set<UUID> allocatedBatches = new HashSet<>();
                long allocationTotal = 0;
                for (BatchAllocation allocation : line.allocations()) {
                    if (allocation == null || allocation.batchId() == null || allocation.quantity() == null
                            || allocation.quantity() < 1) {
                        throw new DispensingValidationException(item.getDrugName()
                                + ": choose a batch and enter a quantity for each allocation.");
                    }
                    if (!allocatedBatches.add(allocation.batchId())) {
                        throw new DispensingValidationException(item.getDrugName()
                                + ": use each batch only once in the allocation list.");
                    }
                    allocationTotal += allocation.quantity();
                }
                if (allocationTotal > item.getRemainingQuantity()) {
                    throw new DispensingValidationException(item.getDrugName() + ": at most "
                            + item.getRemainingQuantity() + " can be issued across all batches.");
                }
            } else if (line.quantity() == null || line.quantity() < 1) {
                throw new DispensingValidationException(item.getDrugName()
                        + ": enter the quantity issued, or mark it not dispensed.");
            } else if (line.quantity() > item.getRemainingQuantity()) {
                throw new DispensingValidationException(item.getDrugName() + ": at most " + item.getRemainingQuantity()
                        + " can be issued.");
            }
        }
        // Checked before any stock moves; the patient takes the medicine.
        List<UUID> issuedIds = lines.stream().filter(l -> !l.notDispensed()).map(OrderLine::itemId).toList();
        WitnessCredentials witness = input.witness() == null ? WitnessCredentials.NONE : input.witness();
        CollectCommand handOver = new CollectCommand(issuedIds, true, null, false,
                StringUtils.hasText(input.signature()) ? input.signature() : null, null, notes, witness);
        collectionRules.validate(handOver, false);

        QueueToken ticket = queue.openPharmacyToken(prescription.getVisitId()).orElse(null);
        List<IssuedLine> issued = new ArrayList<>();
        List<SkippedLine> skipped = new ArrayList<>();
        // Item rows are locked in id order, as the hand-over does.
        for (OrderLine line : lines.stream().sorted((a, b) -> a.itemId().compareTo(b.itemId())).toList()) {
            PrescriptionItem item = items.get(line.itemId());
            if (line.notDispensed()) {
                String reason = line.notDispensedReason()
                        + (StringUtils.hasText(line.note()) ? ": " + line.note().trim() : "");
                prescriptionService.markItemOutOfStock(prescriptionId, item.getId(), userId,
                        reason.length() > 500 ? reason.substring(0, 500) : reason);
                skipped.add(new SkippedLine(item.getId(), item.getDrugName(), reason));
            } else {
                List<BatchAllocation> allocations = line.allocations();
                if (allocations == null || allocations.isEmpty()) {
                    DispenseOutcome outcome = allocationService.dispense(prescription, item.getId(),
                            new DispenseRequest(line.quantity(), line.batchId(), witness), actor);
                    issued.add(new IssuedLine(item.getId(), item.getDrugName(), outcome.dispensedNow(), outcome.draws(),
                            outcome.item().getRemainingQuantity()));
                } else {
                    List<LotDraw> draws = new ArrayList<>();
                    int quantity = 0;
                    PrescriptionItem latestItem = item;
                    for (BatchAllocation allocation : allocations) {
                        DispenseOutcome outcome = allocationService.dispense(prescription, item.getId(),
                                new DispenseRequest(allocation.quantity(), allocation.batchId(), witness), actor);
                        quantity += outcome.dispensedNow();
                        draws.addAll(outcome.draws());
                        latestItem = outcome.item();
                    }
                    issued.add(new IssuedLine(item.getId(), item.getDrugName(), quantity, draws,
                            latestItem.getRemainingQuantity()));
                }
            }
        }
        UUID collectionId = issued.isEmpty() ? null
                : collectionRepository.save(new PrescriptionCollection(prescriptionId, handOver, userId, clock.instant())).getId();
        rollup.refresh(prescription);
        // The patient leaves the counter: the pharmacy ticket is done.
        // (The rollup already closes it once nothing is left to dispense.)
        queue.completeAtPharmacy(prescription.getVisitId(), userId);
        QueueToken closed = ticket;
        audit.append(userId, prescription.getFacilityId(), "PRESCRIPTION_DISPENSED", "Prescription",
                prescriptionId.toString(), null, AuditDetails.of("serial", prescription.getSerialNumber(),
                        "issued", issued.size(), "notDispensed", skipped.size(),
                        "ticketClosed", closed != null, "signed", handOver.signature() != null));
        return new OrderOutcome(prescriptionId, prescription.getStatus().name(), issued, skipped, collectionId,
                closed == null ? null : closed.getTokenCode(), closed != null);
    }

    // ----------------------------------------------------- return to clinic

    public record ReturnOutcome(UUID prescriptionId, String clinicName, String newTicket) {
    }

    @Transactional
    public ReturnOutcome returnToClinic(UUID prescriptionId, String note, UUID userId) {
        guard.requireManager(userId);
        Prescription p = guard.loadPrescription(prescriptionId);
        String reason = trimmed(note, 1000, "The note");
        if (reason == null) {
            throw new DispensingValidationException("Say why the prescription goes back to the clinic.");
        }
        if (p.getReturnedAt() != null) {
            throw new DispensingConflictException("This prescription has already been returned to the clinic.");
        }
        if (itemRepository.findByPrescriptionId(prescriptionId).stream().anyMatch(i -> i.getDispensedQuantity() > 0)) {
            throw new DispensingConflictException("Medicine on this prescription has already been dispensed. "
                    + "Record a return of the medicine instead.");
        }
        Instant now = clock.instant();
        em.createNativeQuery("UPDATE prescriptions SET returned_at = :at, returned_by = :by, return_note = :note WHERE id = :id")
                .setParameter("at", Timestamp.from(now)).setParameter("by", userId).setParameter("note", reason)
                .setParameter("id", prescriptionId).executeUpdate();
        // The follow-up visit belonged to this prescription; the clinic books
        // it again with the new one.
        em.createNativeQuery("""
                UPDATE appointments SET status = 'CANCELLED', cancel_reason = 'Prescription returned by the pharmacy',
                       version = version + 1
                WHERE id = (SELECT follow_up_appointment_id FROM prescriptions WHERE id = :id) AND status <> 'CANCELLED'
                """).setParameter("id", prescriptionId).executeUpdate();
        UUID clinicFacilityId = clinicOf(prescriptionId, p);
        QueueService.QueueEntryView back = queue.returnFromPharmacy(p.getVisitId(), clinicFacilityId, reason, userId);
        Facility clinic = clinicFacilityId == null ? null : facilities.findById(clinicFacilityId).orElse(null);
        audit.append(userId, p.getFacilityId(), "PRESCRIPTION_RETURNED_TO_CLINIC", "Prescription", prescriptionId.toString(),
                null, AuditDetails.of("serial", p.getSerialNumber(), "patientMoved", back != null));
        return new ReturnOutcome(prescriptionId, clinic == null ? null : clinic.getName(),
                back == null ? null : back.token().getTokenCode());
    }

    @SuppressWarnings("unchecked")
    private UUID clinicOf(UUID prescriptionId, Prescription p) {
        List<Object> rows = em.createNativeQuery("SELECT prescribed_on_visit_id FROM prescriptions WHERE id = :id")
                .setParameter("id", prescriptionId).getResultList();
        UUID origin = rows.isEmpty() || rows.get(0) == null ? p.getVisitId() : (UUID) rows.get(0);
        return visits.findById(origin).map(Visit::getFacilityId).orElse(null);
    }

    // ---------------------------------------------------------- call name

    public record Called(String ticket, String status) {
    }

    @Transactional
    public Called call(UUID prescriptionId, UUID userId) {
        guard.requireManager(userId);
        Prescription p = guard.loadPrescription(prescriptionId);
        QueueToken token = queue.callAtPharmacy(p.getVisitId(), userId)
                .orElseThrow(() -> new DispensingConflictException("This patient has no open pharmacy ticket to call."));
        return new Called(token.getTokenCode(), token.getStatus().name());
    }

    // ------------------------------------------------------------- helpers

    private static String trimmed(String text, int max, String label) {
        if (text == null || text.isBlank()) {
            return null;
        }
        String value = text.trim();
        if (value.length() > max) {
            throw new DispensingValidationException(label + " can be at most " + max + " characters.");
        }
        return value;
    }

    private static Instant instant(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Instant i) {
            return i;
        }
        if (value instanceof Timestamp t) {
            return t.toInstant();
        }
        if (value instanceof OffsetDateTime o) {
            return o.toInstant();
        }
        throw new IllegalStateException("Unexpected time value " + value.getClass());
    }
}

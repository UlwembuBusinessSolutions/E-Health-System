package co.ehealth.platform.visit;

import co.ehealth.platform.core.audit.AuditDetails;
import co.ehealth.platform.core.audit.AuditLogService;
import co.ehealth.platform.core.common.CsvExport;
import co.ehealth.platform.core.tenant.ModuleCode;
import co.ehealth.platform.facility.Facility;
import co.ehealth.platform.facility.FacilityService;
import co.ehealth.platform.identity.PermissionLevel;
import co.ehealth.platform.identity.PermissionService;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

// Patient Registration -> Patients' Visits (Tshwane's visit list): a clinic's
// visits between two dates, newest first, searchable by MPI number, visit
// number or name, and filterable by who consulted and by status. The same
// list can be exported as CSV (every matching visit, not one page).
@Service
public class VisitListService {

    static final int MAX_PAGE_SIZE = 100;
    static final int MAX_RANGE_DAYS = 366;
    // An export is one file; more than this means choosing fewer dates.
    static final int MAX_EXPORT_ROWS = 5000;

    // How each status reads (the page's own labels, VISIT_STATUS_OPTIONS).
    static final Map<String, String> STATUS_LABELS = Map.ofEntries(
            Map.entry("WAITING", "Waiting"), Map.entry("CALLED", "Called"), Map.entry("MISSED", "Missed call"),
            Map.entry("VITALS_TAKEN", "Vitals taken"), Map.entry("IN_CONSULTATION", "In consultation"),
            Map.entry("CONSULTED", "Consulted"), Map.entry("PRESCRIBED", "Prescribed"),
            Map.entry("PARTLY_DISPENSED", "Partly dispensed"), Map.entry("DISPENSED", "Dispensed"),
            Map.entry("OUT_OF_STOCK", "Out of stock"), Map.entry("COMPLETED", "Completed"),
            Map.entry("CANCELLED", "Cancelled"));

    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd");
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");

    private final VisitListRepository repository;
    private final FacilityService facilityService;
    private final PermissionService permissionService;
    private final ServiceStreamRepository streamRepository;
    private final AuditLogService auditLogService;

    public VisitListService(VisitListRepository repository, FacilityService facilityService,
                            PermissionService permissionService, ServiceStreamRepository streamRepository,
                            AuditLogService auditLogService) {
        this.repository = repository;
        this.facilityService = facilityService;
        this.permissionService = permissionService;
        this.streamRepository = streamRepository;
        this.auditLogService = auditLogService;
    }

    public record VisitListQuery(UUID facilityId, LocalDate from, LocalDate to, String search, UUID staffId,
                                 String status, int page, int size) {
    }

    public record VisitListPage(Facility facility, List<VisitListRepository.VisitRow> items, int page, int size,
                                long totalItems, int totalPages, List<VisitListRepository.StaffOption> staff) {
    }

    // The checked filters, as the query takes them.
    private record Prepared(Facility facility, ZoneId zone, Instant fromTs, Instant toTs, String search,
                            String status) {
    }

    private Prepared prepare(VisitListQuery q) {
        permissionService.requireAccess(ModuleCode.RECQ, PermissionLevel.VIEW);
        if (q.facilityId() == null) {
            throw new InvalidVisitException("Choose the clinic.");
        }
        if (q.from() == null || q.to() == null) {
            throw new InvalidVisitException("Choose the start and end dates.");
        }
        if (q.to().isBefore(q.from())) {
            throw new InvalidVisitException("The end date can't be before the start date.");
        }
        if (ChronoUnit.DAYS.between(q.from(), q.to()) >= MAX_RANGE_DAYS) {
            throw new InvalidVisitException("Choose at most a year at a time.");
        }
        String status = StringUtils.hasText(q.status()) ? q.status().trim().toUpperCase() : null;
        if (status != null && !STATUS_LABELS.containsKey(status)) {
            throw new InvalidVisitException("Unknown visit status " + q.status() + ".");
        }
        Facility facility = facilityService.get(q.facilityId());
        ZoneId zone = ZoneId.of(facility.getTimezone());
        return new Prepared(facility, zone, q.from().atStartOfDay(zone).toInstant(),
                q.to().plusDays(1).atStartOfDay(zone).toInstant(),
                StringUtils.hasText(q.search()) ? q.search().trim() : null, status);
    }

    public VisitListPage list(VisitListQuery q) {
        Prepared p = prepare(q);
        int size = Math.min(Math.max(q.size(), 1), MAX_PAGE_SIZE);
        int page = Math.max(q.page(), 0);
        List<VisitListRepository.VisitRow> rows = repository.list(p.facility().getId(), p.fromTs(), p.toTs(),
                p.search(), q.staffId(), p.status(), size, page * size);
        long total = rows.isEmpty() ? 0 : rows.get(0).getTotal();
        int totalPages = (int) ((total + size - 1) / size);
        return new VisitListPage(p.facility(), rows, page, size, total, totalPages,
                repository.consultingStaff(p.facility().getId(), p.fromTs(), p.toTs()));
    }

    public record VisitListExport(String filename, String csv, int rows) {
    }

    // Every visit the filters match (not one page), as a CSV for a
    // spreadsheet. Dates and times are the clinic's. The export holds patient
    // details, so it is written to the audit trail.
    public VisitListExport export(VisitListQuery q, UUID staffUserId) {
        Prepared p = prepare(q);
        List<VisitListRepository.VisitRow> rows = repository.list(p.facility().getId(), p.fromTs(), p.toTs(),
                p.search(), q.staffId(), p.status(), MAX_EXPORT_ROWS, 0);
        long total = rows.isEmpty() ? 0 : rows.get(0).getTotal();
        if (total > MAX_EXPORT_ROWS) {
            throw new InvalidVisitException("There are " + total + " visits to export; export at most "
                    + MAX_EXPORT_ROWS + " at a time. Choose fewer dates.");
        }
        Map<String, String> streamNames = streamRepository.findAll().stream()
                .collect(Collectors.toMap(ServiceStream::getCode, ServiceStream::getName));

        List<String> header = List.of("Sr No", "Clinic", "MPI No.", "Visit No.", "Visit date", "Visit time",
                "First name", "Last name", "Stream", "Ticket", "Status", "Consultation date", "Consultation time",
                "Consultation by");
        List<List<String>> lines = new ArrayList<>();
        int n = 0;
        for (VisitListRepository.VisitRow r : rows) {
            var visitAt = Instant.ofEpochSecond(r.getVisitEpoch()).atZone(p.zone());
            var consultedAt = r.getConsultedEpoch() == null ? null
                    : Instant.ofEpochSecond(r.getConsultedEpoch()).atZone(p.zone());
            lines.add(List.of(
                    String.valueOf(++n),
                    p.facility().getName(),
                    r.getMpiNumber(),
                    r.getVisitNumber(),
                    DATE.format(visitAt),
                    TIME.format(visitAt),
                    nullToEmpty(r.getFirstName()),
                    nullToEmpty(r.getLastName()),
                    streamNames.getOrDefault(r.getServiceStream(), r.getServiceStream()),
                    nullToEmpty(r.getTokenCode()),
                    STATUS_LABELS.getOrDefault(r.getStatus(), r.getStatus()),
                    consultedAt == null ? "" : DATE.format(consultedAt),
                    consultedAt == null ? "" : TIME.format(consultedAt),
                    nullToEmpty(r.getConsultedByName())));
        }
        auditLogService.append(staffUserId, p.facility().getId(), "VISIT_LIST_EXPORTED", "Facility",
                p.facility().getId().toString(), null, AuditDetails.of("from", q.from().toString(), "to",
                        q.to().toString(), "search", p.search(), "status", p.status(),
                        "staffId", q.staffId() == null ? null : q.staffId().toString(), "rows", rows.size()));
        String code = p.facility().getCode() == null ? "clinic" : p.facility().getCode().replaceAll("[^A-Za-z0-9-]", "");
        String filename = "visits-" + code + "-" + q.from() + (q.from().equals(q.to()) ? "" : "-to-" + q.to()) + ".csv";
        return new VisitListExport(filename, CsvExport.toCsv(header, lines), rows.size());
    }

    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }
}

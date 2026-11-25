package co.ehealth.platform.visit;

import co.ehealth.platform.facility.Facility;
import co.ehealth.platform.facility.FacilityService;
import co.ehealth.platform.facility.FacilityType;
import co.ehealth.platform.identity.PermissionService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

// Patient Registration -> Patients' Visits (VisitListService).
class VisitListServiceTest {

    private final VisitListRepository repository = mock(VisitListRepository.class);
    private final FacilityService facilities = mock(FacilityService.class);
    private final ServiceStreamRepository streams = mock(ServiceStreamRepository.class);
    private final co.ehealth.platform.core.audit.AuditLogService audit = mock(co.ehealth.platform.core.audit.AuditLogService.class);
    private final VisitListService service = new VisitListService(repository, facilities, mock(PermissionService.class),
            streams, audit);
    private Facility clinic;

    @BeforeEach
    void setUp() {
        clinic = new Facility("Karen Park Clinic", "KPC", FacilityType.CLINIC);
        ReflectionTestUtils.setField(clinic, "id", UUID.randomUUID());
        when(facilities.get(clinic.getId())).thenReturn(clinic);
    }

    private VisitListService.VisitListQuery query(LocalDate from, LocalDate to, String status, int page, int size) {
        return new VisitListService.VisitListQuery(clinic.getId(), from, to, "  ", null, status, page, size);
    }

    @Test
    void theDatesAreWholeDaysInTheClinicsTimeZoneAndPagesAreCounted() {
        VisitListRepository.VisitRow row = mock(VisitListRepository.VisitRow.class);
        when(row.getTotal()).thenReturn(45L);
        when(repository.list(any(), any(), any(), any(), any(), any(), anyInt(), anyInt())).thenReturn(List.of(row));

        var page = service.list(query(LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 17), null, 2, 20));

        // 1 Nov 00:00 to the end of 17 Nov, South African time (UTC+2).
        verify(repository).list(eq(clinic.getId()), eq(Instant.parse("2026-10-31T22:00:00Z")),
                eq(Instant.parse("2026-11-17T22:00:00Z")), isNull(), isNull(), isNull(), eq(20), eq(40));
        assertEquals(45, page.totalItems());
        assertEquals(3, page.totalPages());
    }

    @Test
    void pageSizeIsCappedAndStatusIsChecked() {
        when(repository.list(any(), any(), any(), any(), any(), any(), anyInt(), anyInt())).thenReturn(List.of());

        service.list(query(LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 1), "dispensed", 0, 5000));

        verify(repository).list(any(), any(), any(), isNull(), isNull(), eq("DISPENSED"), eq(100), eq(0));
        assertThrows(InvalidVisitException.class,
                () -> service.list(query(LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 1), "LOST", 0, 20)));
    }

    @Test
    void theDateRangeMustMakeSense() {
        assertTrue(assertThrows(InvalidVisitException.class,
                () -> service.list(query(LocalDate.of(2026, 11, 17), LocalDate.of(2026, 11, 1), null, 0, 20)))
                .getMessage().contains("end date"));
        assertTrue(assertThrows(InvalidVisitException.class,
                () -> service.list(query(LocalDate.of(2025, 1, 1), LocalDate.of(2026, 11, 17), null, 0, 20)))
                .getMessage().contains("a year"));
    }

    private static VisitListRepository.VisitRow row(String visitNumber, String first, String last, String status,
                                                    Instant visitAt, Instant consultedAt, String by, long total) {
        VisitListRepository.VisitRow r = mock(VisitListRepository.VisitRow.class);
        when(r.getVisitNumber()).thenReturn(visitNumber);
        when(r.getVisitEpoch()).thenReturn(visitAt.getEpochSecond());
        when(r.getServiceStream()).thenReturn("CHRONIC_CARE");
        when(r.getMpiNumber()).thenReturn("KAR0000927");
        when(r.getFirstName()).thenReturn(first);
        when(r.getLastName()).thenReturn(last);
        when(r.getStatus()).thenReturn(status);
        when(r.getTokenCode()).thenReturn("C004");
        when(r.getConsultedEpoch()).thenReturn(consultedAt == null ? null : consultedAt.getEpochSecond());
        when(r.getConsultedByName()).thenReturn(by);
        when(r.getTotal()).thenReturn(total);
        return r;
    }

    @Test
    void theExportHasEveryMatchingVisitInTheClinicsTimeAndIsAudited() {
        when(streams.findAll()).thenReturn(List.of(TestStreams.CHRONIC_CARE));
        var first = row("VST261117-05", "Swine", "Flu", "PRESCRIBED", Instant.parse("2026-11-17T06:30:00Z"), null, null, 2);
        var second = row("VST261116-02", "=HYPERLINK(\"x\")", "Van Tonder", "DISPENSED",
                                Instant.parse("2026-11-16T07:00:00Z"), Instant.parse("2026-11-16T08:15:00Z"),
                                "Leatile Letswalo", 2);
        when(repository.list(any(), any(), any(), any(), any(), any(), eq(VisitListService.MAX_EXPORT_ROWS), eq(0)))
                .thenReturn(List.of(first, second));

        var export = service.export(query(LocalDate.of(2026, 11, 16), LocalDate.of(2026, 11, 17), null, 0, 0),
                UUID.randomUUID());

        String[] lines = export.csv().split("\r\n");
        assertEquals("﻿\"Sr No\",\"Clinic\",\"MPI No.\",\"Visit No.\",\"Visit date\",\"Visit time\",\"First name\","
                + "\"Last name\",\"Stream\",\"Ticket\",\"Status\",\"Consultation date\",\"Consultation time\","
                + "\"Consultation by\"", lines[0]);
        // 06:30 UTC is 08:30 at the clinic (UTC+2).
        assertEquals("\"1\",\"Karen Park Clinic\",\"KAR0000927\",\"VST261117-05\",\"2026-11-17\",\"08:30\",\"Swine\","
                + "\"Flu\",\"Chronic Care\",\"C004\",\"Prescribed\",\"\",\"\",\"\"", lines[1]);
        // A name that looks like a formula is kept as text.
        assertTrue(lines[2].contains("\"'=HYPERLINK(\"\"x\"\")\""), lines[2]);
        assertTrue(lines[2].endsWith("\"Dispensed\",\"2026-11-16\",\"10:15\",\"Leatile Letswalo\""), lines[2]);
        assertEquals("visits-KPC-2026-11-16-to-2026-11-17.csv", export.filename());
        verify(audit).append(any(), eq(clinic.getId()), eq("VISIT_LIST_EXPORTED"), eq("Facility"), any(), isNull(), any());
    }

    @Test
    void tooManyVisitsToExportAsksForFewerDates() {
        var many = row("VST261117-05", "A", "B", "WAITING", Instant.parse("2026-11-17T06:30:00Z"), null, null, 7200);
        when(repository.list(any(), any(), any(), any(), any(), any(), anyInt(), anyInt())).thenReturn(List.of(many));

        var e = assertThrows(InvalidVisitException.class, () -> service.export(
                query(LocalDate.of(2026, 1, 1), LocalDate.of(2026, 11, 17), null, 0, 0), UUID.randomUUID()));
        assertTrue(e.getMessage().contains("7200 visits"), e.getMessage());
    }
}

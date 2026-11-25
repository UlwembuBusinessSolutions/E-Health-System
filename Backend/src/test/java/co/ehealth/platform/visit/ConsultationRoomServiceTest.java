package co.ehealth.platform.visit;

import co.ehealth.platform.core.audit.AuditLogService;
import co.ehealth.platform.facility.Facility;
import co.ehealth.platform.facility.FacilityRepository;
import co.ehealth.platform.facility.FacilityType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

// Settings -> Consultation rooms (ConsultationRoomService).
class ConsultationRoomServiceTest {

    private static final Instant NOW = Instant.parse("2026-11-17T08:00:00Z");

    private final ConsultationRoomRepository roomRepository = mock(ConsultationRoomRepository.class);
    private final FacilityRepository facilities = mock(FacilityRepository.class);
    private final ConsultationRoomService service = new ConsultationRoomService(roomRepository, facilities,
            mock(AuditLogService.class), Clock.fixed(NOW, ZoneOffset.UTC));

    private Facility clinic;
    private Facility otherClinic;

    @BeforeEach
    void setUp() {
        clinic = withId(new Facility("Karen Park Clinic", "KPC", FacilityType.CLINIC));
        otherClinic = withId(new Facility("Laudium Clinic", "LAU", FacilityType.CLINIC));
        when(facilities.findById(clinic.getId())).thenReturn(Optional.of(clinic));
        when(roomRepository.save(any())).thenAnswer(inv -> withIdIfMissing(inv.getArgument(0)));
    }

    @Test
    void roomsAreAddedToAClinicInOrder() {
        when(roomRepository.findByFacilityIdOrderBySortOrderAscNameAsc(clinic.getId()))
                .thenReturn(List.of(new ConsultationRoom(clinic.getId(), "Room 1", null, 1, NOW)));

        ConsultationRoom room = service.create(clinic.getId(),
                new ConsultationRoomService.RoomInput("  Room   2 ", "Next to the pharmacy", null, null), UUID.randomUUID());

        assertEquals("Room 2", room.getName());
        assertEquals("Next to the pharmacy", room.getDescription());
        assertEquals(2, room.getSortOrder());
        assertTrue(room.isActive());
    }

    @Test
    void aClinicCantHaveTwoRoomsWithTheSameName() {
        when(roomRepository.findByFacilityIdAndNameIgnoreCase(clinic.getId(), "room 1"))
                .thenReturn(Optional.of(new ConsultationRoom(clinic.getId(), "Room 1", null, 1, NOW)));

        var e = assertThrows(InvalidServiceStreamException.class, () -> service.create(clinic.getId(),
                new ConsultationRoomService.RoomInput("room 1", null, null, null), UUID.randomUUID()));
        assertTrue(e.getMessage().contains("already has a room called Room 1"), e.getMessage());
    }

    @Test
    void aPharmacyHasNoConsultationRooms() {
        Facility pharmacy = withId(new Facility("Karen Park Pharmacy", "KPP", FacilityType.PHARMACY));
        when(facilities.findById(pharmacy.getId())).thenReturn(Optional.of(pharmacy));

        assertThrows(InvalidServiceStreamException.class, () -> service.create(pharmacy.getId(),
                new ConsultationRoomService.RoomInput("Room 1", null, null, null), UUID.randomUUID()));
    }

    @Test
    void aVisitsRoomMustBeAtItsClinicAndSwitchedOn() {
        ConsultationRoom room1 = withId(new ConsultationRoom(clinic.getId(), "Room 1", null, 1, NOW));
        ConsultationRoom elsewhere = withId(new ConsultationRoom(otherClinic.getId(), "Room 9", null, 1, NOW));
        ConsultationRoom closed = withId(new ConsultationRoom(clinic.getId(), "Room 2", null, 2, NOW));
        closed.update("Room 2", null, 2, false, NOW);
        for (ConsultationRoom r : List.of(room1, elsewhere, closed)) {
            when(roomRepository.findById(r.getId())).thenReturn(Optional.of(r));
        }
        when(roomRepository.findByFacilityIdOrderBySortOrderAscNameAsc(clinic.getId())).thenReturn(List.of(room1, closed));

        assertSame(room1, service.requireForVisit(room1.getId(), clinic));
        assertTrue(assertThrows(InvalidVisitException.class, () -> service.requireForVisit(elsewhere.getId(), clinic))
                .getMessage().contains("isn't at Karen Park Clinic"));
        assertTrue(assertThrows(InvalidVisitException.class, () -> service.requireForVisit(closed.getId(), clinic))
                .getMessage().contains("switched off"));
        assertTrue(assertThrows(InvalidVisitException.class, () -> service.requireForVisit(null, clinic))
                .getMessage().contains("Choose the consultation room"));
    }

    @Test
    void aClinicWithoutRoomsSaysWhereToAddThem() {
        when(roomRepository.findByFacilityIdOrderBySortOrderAscNameAsc(clinic.getId())).thenReturn(List.of());

        var e = assertThrows(InvalidVisitException.class, () -> service.requireForVisit(null, clinic));
        assertTrue(e.getMessage().contains("Settings -> Consultation rooms"), e.getMessage());
    }

    private static <T> T withId(T entity) {
        ReflectionTestUtils.setField(entity, "id", UUID.randomUUID());
        return entity;
    }

    private static <T> T withIdIfMissing(T entity) {
        if (ReflectionTestUtils.getField(entity, "id") == null) {
            ReflectionTestUtils.setField(entity, "id", UUID.randomUUID());
        }
        return entity;
    }
}

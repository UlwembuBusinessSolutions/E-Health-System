package co.ehealth.platform.visit;

import co.ehealth.platform.core.audit.AuditDetails;
import co.ehealth.platform.core.audit.AuditLogService;
import co.ehealth.platform.facility.Facility;
import co.ehealth.platform.facility.FacilityRepository;
import co.ehealth.platform.facility.FacilityType;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.Clock;
import java.util.List;
import java.util.UUID;

// Settings -> Consultation rooms (V72). Anyone signed in reads a clinic's
// rooms (Add New Visit lists them); only an organisation administrator
// changes them (/api/v1/admin/**, SecurityConfig).
@Service
public class ConsultationRoomService {

    static final int MAX_NAME = 80;
    static final int MAX_DESCRIPTION = 200;

    private final ConsultationRoomRepository roomRepository;
    private final FacilityRepository facilityRepository;
    private final AuditLogService auditLogService;
    private final Clock clock;

    public ConsultationRoomService(ConsultationRoomRepository roomRepository, FacilityRepository facilityRepository,
                                   AuditLogService auditLogService, Clock clock) {
        this.roomRepository = roomRepository;
        this.facilityRepository = facilityRepository;
        this.auditLogService = auditLogService;
        this.clock = clock;
    }

    // One clinic's rooms, or every clinic's when facilityId is null; switched-
    // off rooms only when asked for (Settings shows them to switch back on).
    public List<ConsultationRoom> list(UUID facilityId, boolean includeInactive) {
        List<ConsultationRoom> rooms = facilityId == null ? roomRepository.findAllByOrderBySortOrderAscNameAsc()
                : roomRepository.findByFacilityIdOrderBySortOrderAscNameAsc(facilityId);
        return rooms.stream().filter(r -> includeInactive || r.isActive()).toList();
    }

    // The room a patient going straight to consultation is given: one of this
    // clinic's rooms, switched on.
    public ConsultationRoom requireForVisit(UUID roomId, Facility facility) {
        if (roomId == null) {
            throw new InvalidVisitException(roomRepository.findByFacilityIdOrderBySortOrderAscNameAsc(facility.getId())
                    .stream().anyMatch(ConsultationRoom::isActive)
                    ? "Choose the consultation room."
                    : "No consultation rooms are set up for " + facility.getName()
                            + ". An administrator adds them in Settings -> Consultation rooms.");
        }
        ConsultationRoom room = roomRepository.findById(roomId)
                .orElseThrow(() -> new InvalidVisitException("That consultation room doesn't exist."));
        if (!room.getFacilityId().equals(facility.getId())) {
            throw new InvalidVisitException(room.getName() + " isn't at " + facility.getName() + ".");
        }
        if (!room.isActive()) {
            throw new InvalidVisitException(room.getName() + " is switched off in Settings.");
        }
        return room;
    }

    public record RoomInput(String name, String description, Integer sortOrder, Boolean active) {
    }

    @Transactional
    public ConsultationRoom create(UUID facilityId, RoomInput input, UUID staffUserId) {
        Facility facility = facilityRepository.findById(facilityId)
                .orElseThrow(() -> new InvalidServiceStreamException("That clinic doesn't exist."));
        if (facility.getType() != FacilityType.CLINIC && facility.getType() != FacilityType.HOSPITAL) {
            throw new InvalidServiceStreamException("Consultation rooms belong to a clinic or hospital, not "
                    + facility.getName() + ".");
        }
        String name = requireName(input.name());
        roomRepository.findByFacilityIdAndNameIgnoreCase(facilityId, name).ifPresent(existing -> {
            throw new InvalidServiceStreamException(facility.getName() + " already has a room called "
                    + existing.getName() + (existing.isActive() ? "." : " (switched off: switch it back on instead)."));
        });
        int sortOrder = input.sortOrder() != null ? input.sortOrder()
                : roomRepository.findByFacilityIdOrderBySortOrderAscNameAsc(facilityId).stream()
                        .mapToInt(ConsultationRoom::getSortOrder).max().orElse(0) + 1;
        ConsultationRoom room = new ConsultationRoom(facilityId, name, description(input.description()), sortOrder,
                clock.instant());
        roomRepository.save(room);
        auditLogService.append(staffUserId, facilityId, "CONSULTATION_ROOM_CREATED", "ConsultationRoom",
                room.getId().toString(), null, AuditDetails.of("name", name));
        return room;
    }

    @Transactional
    public ConsultationRoom update(UUID id, RoomInput input, UUID staffUserId) {
        ConsultationRoom room = roomRepository.findById(id)
                .orElseThrow(() -> new InvalidServiceStreamException("That consultation room doesn't exist."));
        String before = AuditDetails.of("name", room.getName(), "active", room.isActive());
        String name = requireName(input.name());
        roomRepository.findByFacilityIdAndNameIgnoreCase(room.getFacilityId(), name)
                .filter(other -> !other.getId().equals(id))
                .ifPresent(other -> {
                    throw new InvalidServiceStreamException("This clinic already has a room called " + other.getName() + ".");
                });
        room.update(name, description(input.description()),
                input.sortOrder() == null ? room.getSortOrder() : input.sortOrder(),
                input.active() == null ? room.isActive() : input.active(), clock.instant());
        roomRepository.save(room);
        auditLogService.append(staffUserId, room.getFacilityId(), "CONSULTATION_ROOM_UPDATED", "ConsultationRoom",
                id.toString(), before, AuditDetails.of("name", room.getName(), "active", room.isActive()));
        return room;
    }

    private static String requireName(String raw) {
        String name = raw == null ? "" : raw.trim().replaceAll("\\s+", " ");
        if (name.isEmpty()) {
            throw new InvalidServiceStreamException("Enter the room's name.");
        }
        if (name.length() > MAX_NAME) {
            throw new InvalidServiceStreamException("A room name can be at most " + MAX_NAME + " characters.");
        }
        return name;
    }

    private static String description(String raw) {
        if (!StringUtils.hasText(raw)) {
            return null;
        }
        String value = raw.trim();
        if (value.length() > MAX_DESCRIPTION) {
            throw new InvalidServiceStreamException("The description can be at most " + MAX_DESCRIPTION + " characters.");
        }
        return value;
    }
}

package co.ehealth.platform.visit;

import co.ehealth.platform.core.security.AuthenticatedPrincipal;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;
import java.util.UUID;

// Consultation rooms. Reading is open to anyone signed in; changing them is
// Settings -> Consultation rooms, under /api/v1/admin/** (ORG_ADMIN only).
@RestController
public class ConsultationRoomController {

    private final ConsultationRoomService roomService;

    public ConsultationRoomController(ConsultationRoomService roomService) {
        this.roomService = roomService;
    }

    // facilityId: one clinic's rooms; without it, every clinic's.
    @GetMapping("/api/v1/consultation-rooms")
    public ResponseEntity<Map<String, Object>> list(@RequestParam(required = false) UUID facilityId,
                                                    @RequestParam(defaultValue = "false") boolean includeInactive) {
        return ResponseEntity.ok(Map.of("items",
                roomService.list(facilityId, includeInactive).stream().map(RoomResponse::from).toList()));
    }

    @PostMapping("/api/v1/admin/consultation-rooms")
    public ResponseEntity<RoomResponse> create(@Valid @RequestBody CreateRoomRequest request,
                                               @AuthenticationPrincipal AuthenticatedPrincipal staff) {
        return ResponseEntity.status(HttpStatus.CREATED).body(RoomResponse.from(roomService.create(request.facilityId(),
                new ConsultationRoomService.RoomInput(request.name(), request.description(), request.sortOrder(), null),
                staff.userId())));
    }

    @PutMapping("/api/v1/admin/consultation-rooms/{id}")
    public ResponseEntity<RoomResponse> update(@PathVariable UUID id, @Valid @RequestBody UpdateRoomRequest request,
                                               @AuthenticationPrincipal AuthenticatedPrincipal staff) {
        return ResponseEntity.ok(RoomResponse.from(roomService.update(id,
                new ConsultationRoomService.RoomInput(request.name(), request.description(), request.sortOrder(),
                        request.active()), staff.userId())));
    }

    public record CreateRoomRequest(@NotNull UUID facilityId, @NotNull @Size(max = 80) String name,
                                    @Size(max = 200) String description, Integer sortOrder) {
    }

    public record UpdateRoomRequest(@NotNull @Size(max = 80) String name, @Size(max = 200) String description,
                                    Integer sortOrder, Boolean active) {
    }

    public record RoomResponse(UUID id, UUID facilityId, String name, String description, int sortOrder,
                               boolean active) {
        static RoomResponse from(ConsultationRoom r) {
            return new RoomResponse(r.getId(), r.getFacilityId(), r.getName(), r.getDescription(), r.getSortOrder(),
                    r.isActive());
        }
    }
}

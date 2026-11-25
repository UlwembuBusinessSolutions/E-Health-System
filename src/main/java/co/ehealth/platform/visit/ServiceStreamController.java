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

import java.util.List;
import java.util.Map;
import java.util.UUID;

// Streams and sub-streams. Reading is open to anyone signed in; changing
// them is Settings -> Streams, under /api/v1/admin/** (ORG_ADMIN only).
@RestController
public class ServiceStreamController {

    private final ServiceStreamService streamService;

    public ServiceStreamController(ServiceStreamService streamService) {
        this.streamService = streamService;
    }

    @GetMapping("/api/v1/service-streams")
    public ResponseEntity<Map<String, Object>> list(@RequestParam(defaultValue = "false") boolean includeInactive) {
        return ResponseEntity.ok(Map.of("items",
                streamService.list(includeInactive).stream().map(StreamResponse::from).toList()));
    }

    @PostMapping("/api/v1/admin/service-streams")
    public ResponseEntity<StreamResponse> create(@Valid @RequestBody StreamRequest request,
                                                 @AuthenticationPrincipal AuthenticatedPrincipal staff) {
        ServiceStream stream = streamService.create(request.toInput(), staff.userId());
        return ResponseEntity.status(HttpStatus.CREATED).body(StreamResponse.from(stream, List.of()));
    }

    @PutMapping("/api/v1/admin/service-streams/{code}")
    public ResponseEntity<Map<String, Object>> update(@PathVariable String code, @Valid @RequestBody StreamRequest request,
                                                      @AuthenticationPrincipal AuthenticatedPrincipal staff) {
        ServiceStream stream = streamService.update(code, request.toInput(), staff.userId());
        return ResponseEntity.ok(Map.of("code", stream.getCode()));
    }

    @PostMapping("/api/v1/admin/service-streams/{code}/sub-streams")
    public ResponseEntity<SubStreamResponse> createSubStream(@PathVariable String code,
                                                             @Valid @RequestBody SubStreamRequest request,
                                                             @AuthenticationPrincipal AuthenticatedPrincipal staff) {
        return ResponseEntity.status(HttpStatus.CREATED).body(SubStreamResponse.from(
                streamService.createSubStream(code, request.toInput(), staff.userId())));
    }

    @PutMapping("/api/v1/admin/service-streams/{code}/sub-streams/{id}")
    public ResponseEntity<SubStreamResponse> updateSubStream(@PathVariable String code, @PathVariable UUID id,
                                                             @Valid @RequestBody SubStreamRequest request,
                                                             @AuthenticationPrincipal AuthenticatedPrincipal staff) {
        return ResponseEntity.ok(SubStreamResponse.from(
                streamService.updateSubStream(code, id, request.toInput(), staff.userId())));
    }

    public record StreamRequest(@NotNull @Size(max = 80) String name, @Size(max = 120) String description,
                                @NotNull @Size(max = 1) String ticketLetter, @NotNull @Size(max = 7) String colour,
                                Integer sortOrder, Boolean active) {
        ServiceStreamService.StreamInput toInput() {
            return new ServiceStreamService.StreamInput(name, description, ticketLetter, colour, sortOrder, active);
        }
    }

    public record SubStreamRequest(@NotNull @Size(max = 100) String name, Integer sortOrder, Boolean active) {
        ServiceStreamService.SubStreamInput toInput() {
            return new ServiceStreamService.SubStreamInput(name, sortOrder, active);
        }
    }

    public record SubStreamResponse(UUID id, String streamCode, String name, int sortOrder, boolean active) {
        static SubStreamResponse from(ServiceSubStream s) {
            return new SubStreamResponse(s.getId(), s.getStreamCode(), s.getName(), s.getSortOrder(), s.isActive());
        }
    }

    public record StreamResponse(String code, String name, String description, String ticketLetter, String colour,
                                 int sortOrder, boolean active, List<SubStreamResponse> subStreams) {
        static StreamResponse from(ServiceStreamService.StreamView view) {
            return from(view.stream(), view.subStreams());
        }

        static StreamResponse from(ServiceStream s, List<ServiceSubStream> subStreams) {
            return new StreamResponse(s.getCode(), s.getName(), s.getDescription(), s.getTicketLetter(), s.getColour(),
                    s.getSortOrder(), s.isActive(), subStreams.stream().map(SubStreamResponse::from).toList());
        }
    }
}

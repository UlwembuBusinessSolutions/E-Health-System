package co.ehealth.platform.pharmacy.stock;

import co.ehealth.platform.core.security.AuthenticatedPrincipal;
import co.ehealth.platform.identity.User;
import co.ehealth.platform.identity.UserRepository;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/pharmacy/transfers")
public class InterFacilityTransferController {

    private final InterFacilityTransferService transferService;
    private final UserRepository userRepository;

    public InterFacilityTransferController(InterFacilityTransferService transferService, UserRepository userRepository) {
        this.transferService = transferService;
        this.userRepository = userRepository;
    }

    @GetMapping
    public List<InterFacilityTransferService.TransferView> list(@RequestParam UUID facilityId) {
        return transferService.list(facilityId);
    }

    @GetMapping("/facilities")
    public List<InterFacilityTransferService.TransferFacilityView> facilities(
            @RequestParam("facilityId") UUID sourceFacilityId,
            @AuthenticationPrincipal AuthenticatedPrincipal principal) {
        return transferService.availableFacilities(sourceFacilityId, actor(principal));
    }

    @GetMapping("/{id}")
    public InterFacilityTransferService.TransferView get(@PathVariable UUID id,
                                                          @AuthenticationPrincipal AuthenticatedPrincipal principal) {
        return transferService.get(id, actor(principal));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public InterFacilityTransferService.TransferView create(@Valid @RequestBody CreateTransferRequest request,
                                                             @AuthenticationPrincipal AuthenticatedPrincipal principal) {
        return transferService.create(new InterFacilityTransferService.CreateCommand(request.sourceFacilityId(),
                request.destinationFacilityId(), request.reason(), request.lines().stream()
                .map(line -> new InterFacilityTransferService.RequestedLine(line.productId(), line.quantity())).toList()),
                actor(principal));
    }

    @PostMapping("/{id}/approve")
    public InterFacilityTransferService.TransferView approve(@PathVariable UUID id,
                                                              @AuthenticationPrincipal AuthenticatedPrincipal principal) {
        return transferService.approve(id, actor(principal));
    }

    @PostMapping("/{id}/receive")
    public InterFacilityTransferService.TransferView receive(@PathVariable UUID id,
                                                              @Valid @RequestBody ReceiveTransferRequest request,
                                                              @AuthenticationPrincipal AuthenticatedPrincipal principal) {
        return transferService.receive(id, request.receivingFacilityId(), request.lines().stream()
                .map(line -> new InterFacilityTransferService.ReceiptLine(line.allocationId(), line.receivedQuantity(),
                        line.damagedQuantity(), line.varianceNote())).toList(), actor(principal));
    }

    private StockActor actor(AuthenticatedPrincipal principal) {
        User user = userRepository.findById(principal.userId()).orElseThrow();
        return new StockActor(user.getId(), user.getFirstName() + " " + user.getLastName());
    }

    public record CreateTransferRequest(@NotNull UUID sourceFacilityId, @NotNull UUID destinationFacilityId,
                                        @NotBlank @Size(min = 3, max = 500) String reason,
                                        @NotEmpty @Size(max = 100) List<@Valid TransferLineRequest> lines) { }

    public record TransferLineRequest(@NotNull UUID productId, @Positive int quantity) { }

    public record ReceiveTransferRequest(@NotNull UUID receivingFacilityId,
                                         @NotEmpty List<@Valid ReceiveLineRequest> lines) { }

    public record ReceiveLineRequest(@NotNull UUID allocationId, @Min(0) int receivedQuantity,
                                    @Min(0) int damagedQuantity, @Size(max = 500) String varianceNote) { }
}

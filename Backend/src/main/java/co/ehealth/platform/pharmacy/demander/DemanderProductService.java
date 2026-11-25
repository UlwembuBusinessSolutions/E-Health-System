package co.ehealth.platform.pharmacy.demander;

import co.ehealth.platform.core.audit.AuditDetails;
import co.ehealth.platform.core.audit.AuditLogService;
import co.ehealth.platform.pharmacy.stock.PharmacyProduct;
import co.ehealth.platform.pharmacy.stock.PharmacyProductNotFoundException;
import co.ehealth.platform.pharmacy.stock.PharmacyProductRepository;
import co.ehealth.platform.pharmacy.stock.PharmacyValidationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

// A demander's authorised items: the products it may requisition, each with
// the demander's own min and max (Tshwane's Authorised Items).
@Service
public class DemanderProductService {

    private static final int MAX_LEVEL = 10_000_000;

    private final DemanderService demanderService;
    private final DemanderProductRepository repository;
    private final PharmacyProductRepository productRepository;
    private final AuditLogService auditLogService;
    private final Clock clock;

    public DemanderProductService(DemanderService demanderService, DemanderProductRepository repository,
                                  PharmacyProductRepository productRepository, AuditLogService auditLogService,
                                  Clock clock) {
        this.demanderService = demanderService;
        this.repository = repository;
        this.productRepository = productRepository;
        this.auditLogService = auditLogService;
        this.clock = clock;
    }

    public record Change(int linked, int unlinked) {
    }

    // Authorises and withdraws many products in one go ("Link / Unlink all
    // visible"); products already in the asked-for state are skipped. One
    // audit entry names the product codes.
    @Transactional
    public Change change(UUID demanderId, Collection<UUID> link, Collection<UUID> unlink, UUID actorUserId) {
        Demander demander = demanderService.get(demanderId);
        Set<UUID> current = repository.findByDemanderId(demanderId).stream()
                .map(DemanderProduct::getProductId).collect(Collectors.toSet());
        List<UUID> toLink = link == null ? List.of()
                : link.stream().distinct().filter(id -> !current.contains(id)).toList();
        List<UUID> toUnlink = unlink == null ? List.of() : unlink.stream().distinct().filter(current::contains).toList();
        if (!toLink.isEmpty() && !demander.isActive()) {
            throw new PharmacyValidationException(demander.getName()
                    + " is inactive. Make it active before authorising products for it.");
        }
        List<String> linkedCodes = new ArrayList<>();
        for (PharmacyProduct product : productRepository.findAllById(toLink)) {
            repository.save(new DemanderProduct(demanderId, product.getId(), clock.instant()));
            linkedCodes.add(product.getCode());
        }
        if (linkedCodes.size() != toLink.size()) {
            throw new PharmacyProductNotFoundException();
        }
        List<String> unlinkedCodes = new ArrayList<>();
        productRepository.findAllById(toUnlink).forEach(product -> unlinkedCodes.add(product.getCode()));
        toUnlink.forEach(productId -> repository.deleteById(new DemanderProduct.Key(demanderId, productId)));
        if (!toLink.isEmpty() || !toUnlink.isEmpty()) {
            auditLogService.append(actorUserId, demander.getFacilityId(), "DEMANDER_ITEMS_CHANGED", "Demander",
                    demanderId.toString(), null, AuditDetails.of("demander", demander.getName(),
                            "authorised", joined(linkedCodes), "withdrawn", joined(unlinkedCodes)));
        }
        return new Change(linkedCodes.size(), toUnlink.size());
    }

    // Sets the demander's min and max for one authorised product.
    @Transactional
    public DemanderProduct setLevels(UUID demanderId, UUID productId, Integer min, Integer max, UUID actorUserId) {
        Demander demander = demanderService.get(demanderId);
        DemanderProduct item = repository.findById(new DemanderProduct.Key(demanderId, productId))
                .orElseThrow(() -> new PharmacyValidationException("Authorise the product for this demander first."));
        for (Integer level : new Integer[] {min, max}) {
            if (level != null && (level < 0 || level > MAX_LEVEL)) {
                throw new PharmacyValidationException("Min and max are whole numbers from 0.");
            }
        }
        if (min != null && max != null && min > max) {
            throw new PharmacyValidationException("The min can't be more than the max.");
        }
        if (Objects.equals(min, item.getMinQuantity()) && Objects.equals(max, item.getMaxQuantity())) {
            return item;
        }
        String code = productRepository.findById(productId).map(PharmacyProduct::getCode).orElse(null);
        auditLogService.append(actorUserId, demander.getFacilityId(), "DEMANDER_ITEM_LEVELS_SET", "Demander",
                demanderId.toString(),
                AuditDetails.of("demander", demander.getName(), "product", code, "min", item.getMinQuantity(),
                        "max", item.getMaxQuantity()),
                AuditDetails.of("demander", demander.getName(), "product", code, "min", min, "max", max));
        item.setLevels(min, max, clock.instant());
        return repository.save(item);
    }

    private static String joined(List<String> codes) {
        return codes.isEmpty() ? null : String.join(", ", codes.stream().sorted().toList());
    }
}

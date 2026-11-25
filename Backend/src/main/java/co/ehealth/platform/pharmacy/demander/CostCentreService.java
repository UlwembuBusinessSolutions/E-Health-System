package co.ehealth.platform.pharmacy.demander;

import co.ehealth.platform.core.audit.AuditDetails;
import co.ehealth.platform.core.audit.AuditLogService;
import co.ehealth.platform.facility.Facility;
import co.ehealth.platform.facility.FacilityRepository;
import co.ehealth.platform.pharmacy.stock.ChangedFields;
import co.ehealth.platform.pharmacy.stock.PharmacyValidationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

// Tshwane's Settings > Accounts & Cost Centres: each clinic's cost centre
// accounts (account name and code / vote required, the code unique within
// the clinic; switched off rather than deleted so demanders charged to one
// keep showing it), and whether a clinic's demanders must have one.
@Service
public class CostCentreService {

    private static final BigDecimal MAX_BUDGET = new BigDecimal("999999999999.99");

    private final CostCentreRepository repository;
    private final ClinicAccountSettingRepository settingRepository;
    private final FacilityRepository facilityRepository;
    private final AuditLogService auditLogService;
    private final Clock clock;

    public CostCentreService(CostCentreRepository repository, ClinicAccountSettingRepository settingRepository,
                             FacilityRepository facilityRepository, AuditLogService auditLogService, Clock clock) {
        this.repository = repository;
        this.settingRepository = settingRepository;
        this.facilityRepository = facilityRepository;
        this.auditLogService = auditLogService;
        this.clock = clock;
    }

    public record Requirement(UUID facilityId, String clinicName, boolean requiresCostCentre) {
    }

    /** One clinic's accounts, or every clinic's when facilityId is null. */
    @Transactional(readOnly = true)
    public List<CostCentre> list(UUID facilityId) {
        return facilityId == null
                ? repository.findAll().stream().sorted(Comparator.comparing(c -> c.details().accountNumber())).toList()
                : repository.findByFacilityIdOrderByAccountNumberAsc(facilityId);
    }

    /** Tshwane's default: a clinic requires a cost centre unless switched off. */
    @Transactional(readOnly = true)
    public boolean requiresCostCentre(UUID facilityId) {
        return settingRepository.findById(facilityId).map(ClinicAccountSetting::isRequiresCostCentre).orElse(true);
    }

    /** Tshwane's "Clinic Requirements" table: every active clinic and whether it requires a cost centre. */
    @Transactional(readOnly = true)
    public List<Requirement> requirements() {
        Map<UUID, ClinicAccountSetting> settings = settingRepository.findAll().stream()
                .collect(Collectors.toMap(ClinicAccountSetting::getFacilityId, Function.identity()));
        return facilityRepository.findAll().stream()
                .filter(Facility::isActive)
                .sorted(Comparator.comparing(Facility::getName, String.CASE_INSENSITIVE_ORDER))
                .map(f -> new Requirement(f.getId(), f.getName(),
                        !settings.containsKey(f.getId()) || settings.get(f.getId()).isRequiresCostCentre()))
                .toList();
    }

    @Transactional
    public Requirement setRequirement(UUID facilityId, boolean requires, UUID actorUserId) {
        Facility clinic = facilityRepository.findById(facilityId)
                .orElseThrow(() -> new PharmacyValidationException("That clinic no longer exists."));
        ClinicAccountSetting setting = settingRepository.findById(facilityId)
                .orElseGet(() -> new ClinicAccountSetting(facilityId));
        boolean before = setting.isRequiresCostCentre();
        if (before != requires || !settingRepository.existsById(facilityId)) {
            setting.setRequiresCostCentre(requires, actorUserId, clock.instant());
            settingRepository.save(setting);
            if (before != requires) {
                auditLogService.append(actorUserId, facilityId, "CLINIC_COST_CENTRE_REQUIREMENT_SET", "Facility",
                        facilityId.toString(), AuditDetails.of("clinic", clinic.getName(), "requiresCostCentre", before),
                        AuditDetails.of("clinic", clinic.getName(), "requiresCostCentre", requires));
            }
        }
        return new Requirement(facilityId, clinic.getName(), requires);
    }

    @Transactional
    public CostCentre add(UUID facilityId, CostCentreDetails details, UUID actorUserId) {
        if (facilityId == null || !facilityRepository.existsById(facilityId)) {
            throw new PharmacyValidationException("Please select a clinic.");
        }
        CostCentreDetails clean = clean(details);
        requireUniqueNumber(facilityId, clean.accountNumber(), null);
        CostCentre saved = repository.save(new CostCentre(facilityId, clean, clock.instant()));
        auditLogService.append(actorUserId, facilityId, "COST_CENTRE_ADDED", "CostCentre", saved.getId().toString(),
                null, AuditDetails.of(snapshot(clean, true)));
        return saved;
    }

    @Transactional
    public CostCentre update(UUID id, CostCentreDetails details, boolean active, UUID actorUserId) {
        CostCentre costCentre = repository.findById(id)
                .orElseThrow(() -> new PharmacyValidationException("That cost centre no longer exists."));
        CostCentreDetails clean = clean(details);
        requireUniqueNumber(costCentre.getFacilityId(), clean.accountNumber(), id);
        Object[] before = snapshot(costCentre.details(), costCentre.isActive());
        Object[] after = snapshot(clean, active);
        if (!Arrays.equals(before, after)) {
            costCentre.apply(clean, active, clock.instant());
            repository.save(costCentre);
            ChangedFields changes = ChangedFields.between(before, after, "accountNumber");
            auditLogService.append(actorUserId, costCentre.getFacilityId(), "COST_CENTRE_UPDATED", "CostCentre",
                    id.toString(), changes.before(), changes.after());
        }
        return costCentre;
    }

    private void requireUniqueNumber(UUID facilityId, String accountNumber, UUID exceptId) {
        boolean taken = repository.findByFacilityIdAndAccountNumberIgnoreCase(facilityId, accountNumber).stream()
                .anyMatch(other -> !other.getId().equals(exceptId));
        if (taken) {
            throw new PharmacyValidationException("Account " + accountNumber + " is already in this clinic's list.");
        }
    }

    private static CostCentreDetails clean(CostCentreDetails d) {
        String number = DemanderRules.text(d.accountNumber(), 30, "account code");
        String name = DemanderRules.text(d.name(), 150, "account name");
        if (name == null) {
            throw new PharmacyValidationException("Account Name is required.");
        }
        if (number == null) {
            throw new PharmacyValidationException("Account Code is required.");
        }
        BigDecimal budget = d.annualBudget();
        if (budget != null && (budget.signum() < 0 || budget.compareTo(MAX_BUDGET) > 0 || budget.scale() > 2)) {
            throw new PharmacyValidationException("Enter the annual budget in rand, e.g. 250000.00.");
        }
        return new CostCentreDetails(number, name, DemanderRules.text(d.accountType(), 50, "account type"),
                DemanderRules.text(d.financialYear(), 20, "financial year"),
                budget == null ? null : budget.setScale(2), DemanderRules.text(d.subProgramme(), 150, "sub-programme"),
                DemanderRules.text(d.description(), 500, "description"));
    }

    private static Object[] snapshot(CostCentreDetails d, boolean active) {
        return new Object[] {"accountNumber", d.accountNumber(), "name", d.name(), "type", d.accountType(),
                "financialYear", d.financialYear(),
                "annualBudget", d.annualBudget() == null ? null : d.annualBudget().toPlainString(),
                "subProgramme", d.subProgramme(), "description", d.description(), "active", active};
    }
}

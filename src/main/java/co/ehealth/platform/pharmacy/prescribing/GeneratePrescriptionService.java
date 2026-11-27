package co.ehealth.platform.pharmacy.prescribing;

import co.ehealth.platform.core.audit.AuditDetails;
import co.ehealth.platform.core.audit.AuditLogService;
import co.ehealth.platform.core.tenant.ModuleCode;
import co.ehealth.platform.diagnosis.Diagnosis;
import co.ehealth.platform.diagnosis.DiagnosisRepository;
import co.ehealth.platform.facility.Facility;
import co.ehealth.platform.facility.FacilityRepository;
import co.ehealth.platform.facility.FacilityService;
import co.ehealth.platform.identity.PermissionLevel;
import co.ehealth.platform.identity.PermissionService;
import co.ehealth.platform.identity.StaffService;
import co.ehealth.platform.identity.User;
import co.ehealth.platform.identity.UserRepository;
import co.ehealth.platform.patient.Patient;
import co.ehealth.platform.patient.PatientService;
import co.ehealth.platform.patientcare.ConsultationSectionRecord;
import co.ehealth.platform.patientcare.ConsultationSectionRecordRepository;
import co.ehealth.platform.pharmacy.MedicineDirections;
import co.ehealth.platform.pharmacy.Prescription;
import co.ehealth.platform.pharmacy.PrescriptionItem;
import co.ehealth.platform.pharmacy.PrescriptionItemRepository;
import co.ehealth.platform.pharmacy.PrescriptionRepository;
import co.ehealth.platform.pharmacy.PrescriptionService;
import co.ehealth.platform.pharmacy.catalogue.ProductUnitCosts;
import co.ehealth.platform.pharmacy.prescribing.PatientAllergyService.AllergyRecord;
import co.ehealth.platform.pharmacy.prescribing.PatientAllergyService.Status;
import co.ehealth.platform.pharmacy.prescribing.PrescribingStockService.Medicine;
import co.ehealth.platform.pharmacy.stock.PharmacyValidationException;
import co.ehealth.platform.reference.AllergyService;
import co.ehealth.platform.reference.AllergyService.AllergyConflict;
import co.ehealth.platform.triage.AdditionalObservations;
import co.ehealth.platform.triage.TriageAssessment;
import co.ehealth.platform.triage.TriageAssessmentRepository;
import co.ehealth.platform.visit.QueueService;
import co.ehealth.platform.visit.QueueToken;
import co.ehealth.platform.visit.QueueTokenRepository;
import co.ehealth.platform.visit.TokenStatus;
import co.ehealth.platform.visit.TokenType;
import co.ehealth.platform.visit.Visit;
import co.ehealth.platform.visit.VisitNotFoundException;
import co.ehealth.platform.visit.VisitRepository;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.Period;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

// Patient Care -> Consultation -> Generate prescription (City of Tshwane's
// Generate Prescription, Docs/generate-prescription-study.md):
//
//  - the prescriber, the patient, the visit, the clinic and the pharmacy
//    that dispenses for it, the visit's vitals;
//  - diagnoses (from the consultation's Diagnosis part, or added here) bring
//    their guideline medicines (Medicines & allergies -> Link medicine);
//  - the patient's coded allergies are checked against every medicine;
//  - a medicine that clashes with an allergy, or isn't in the guideline for
//    any of the chosen diagnoses, needs the prescriber's reason;
//  - Prescribe creates the prescription through PrescriptionService (its
//    registration and stock checks apply) and sends the patient to the
//    dispensing pharmacy's queue, where Pharmacy -> Dispensing picks it up.
@Service
public class GeneratePrescriptionService {

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    // How often: code -> words and doses a day (null: no daily amount to work out).
    public record Frequency(String code, String label, Double perDay) {
    }

    public static final List<Frequency> FREQUENCIES = List.of(
            new Frequency("OD", "once a day", 1.0),
            new Frequency("BD", "twice a day", 2.0),
            new Frequency("TDS", "three times a day", 3.0),
            new Frequency("QID", "four times a day", 4.0),
            new Frequency("Q4H", "every 4 hours", 6.0),
            new Frequency("Q6H", "every 6 hours", 4.0),
            new Frequency("Q8H", "every 8 hours", 3.0),
            new Frequency("Q12H", "every 12 hours", 2.0),
            new Frequency("MANE", "in the morning", 1.0),
            new Frequency("NOCTE", "at night", 1.0),
            new Frequency("WEEKLY", "once a week", 1.0 / 7),
            new Frequency("STAT", "once, now", null),
            new Frequency("PRN", "when needed", null));
    public static final List<String> ROUTES = List.of("PO", "IM", "IV", "SC", "TOP", "INH", "PR", "PV", "SL", "Eye", "Ear", "Nasal");

    private final EntityManager em;
    private final VisitRepository visits;
    private final PatientService patients;
    private final UserRepository users;
    private final StaffService staff;
    private final FacilityRepository facilities;
    private final FacilityService facilityService;
    private final TriageAssessmentRepository vitalsRepository;
    private final ConsultationSectionRecordRepository consultationRecords;
    private final DiagnosisRepository diagnoses;
    private final PatientAllergyService patientAllergies;
    private final AllergyService allergyCatalogue;
    private final PrescribingStockService stock;
    private final ProductUnitCosts unitCosts;
    private final PrescriptionService prescriptions;
    private final PrescriptionRepository prescriptionRepository;
    private final PrescriptionItemRepository itemRepository;
    private final QueueService queue;
    private final QueueTokenRepository tokens;
    private final co.ehealth.platform.appointment.AppointmentService appointments;
    private final PermissionService permissions;
    private final AuditLogService audit;
    private final ObjectMapper json;
    private final Clock clock;

    public GeneratePrescriptionService(EntityManager em, VisitRepository visits, PatientService patients, UserRepository users,
                                       StaffService staff, FacilityRepository facilities, FacilityService facilityService,
                                       TriageAssessmentRepository vitalsRepository,
                                       ConsultationSectionRecordRepository consultationRecords, DiagnosisRepository diagnoses,
                                       PatientAllergyService patientAllergies, AllergyService allergyCatalogue,
                                       PrescribingStockService stock, ProductUnitCosts unitCosts, PrescriptionService prescriptions,
                                       PrescriptionRepository prescriptionRepository, PrescriptionItemRepository itemRepository,
                                       QueueService queue, QueueTokenRepository tokens, PermissionService permissions,
                                       AuditLogService audit, ObjectMapper json, Clock clock,
                                       co.ehealth.platform.appointment.AppointmentService appointments) {
        this.em = em;
        this.visits = visits;
        this.patients = patients;
        this.users = users;
        this.staff = staff;
        this.facilities = facilities;
        this.facilityService = facilityService;
        this.vitalsRepository = vitalsRepository;
        this.consultationRecords = consultationRecords;
        this.diagnoses = diagnoses;
        this.patientAllergies = patientAllergies;
        this.allergyCatalogue = allergyCatalogue;
        this.stock = stock;
        this.unitCosts = unitCosts;
        this.prescriptions = prescriptions;
        this.prescriptionRepository = prescriptionRepository;
        this.itemRepository = itemRepository;
        this.queue = queue;
        this.tokens = tokens;
        this.appointments = appointments;
        this.permissions = permissions;
        this.audit = audit;
        this.json = json;
        this.clock = clock;
    }

    // ------------------------------------------------------------- context

    public record PatientView(UUID id, String name, String mpiNumber, String idNumber, String sex, String age,
                              LocalDate dateOfBirth) {
    }

    public record PlaceView(UUID id, String name, String address, String phone) {
    }

    public record PrescriberView(UUID userId, String name, String designation, String registration, boolean canPrescribe) {
    }

    public record VitalsView(String bloodPressure, Integer pulse, Integer respiratoryRate, Double temperature, Integer spo2,
                             Double weightKg, Double heightCm, Double glucose, Instant takenAt, String allergiesNoted) {
    }

    public record DiagnosisView(UUID id, String code, String name) {
    }

    // RETURNED: the pharmacy sent it back (returnNote says why); shown for
    // the visit it was written on and on the patient's next visit for 3 days.
    public record VisitPrescription(UUID id, String serialNumber, String status, Instant createdAt, int items,
                                    String returnNote) {
    }

    public record Context(UUID visitId, String visitNumber, String visitDate, PatientView patient, PlaceView clinic,
                          PlaceView dispensingPharmacy, PrescriberView prescriber, VitalsView vitals,
                          List<DiagnosisView> diagnoses, AllergyRecord allergies, List<VisitPrescription> prescriptions,
                          List<Frequency> frequencies, List<String> routes) {
    }

    @Transactional(readOnly = true)
    public Context context(UUID visitId, UUID userId) {
        permissions.requireAccess(ModuleCode.RECQ, PermissionLevel.VIEW);
        Visit visit = visit(visitId);
        Patient patient = patients.get(visit.getPatientId());
        Facility clinic = facilities.findById(visit.getFacilityId()).orElseThrow();
        Facility pharmacy = facilityService.dispensingFacilityFor(clinic.getId());
        User user = users.findById(userId).orElseThrow();
        boolean canPrescribe = staff.getLicenseStatus(userId).canPrescribe();
        ZoneId zone = ZoneId.of(clinic.getTimezone());
        LocalDate day = visit.getVisitDateTime().atZone(zone).toLocalDate();
        return new Context(visit.getId(), visit.getVisitNumber(), DAY.format(day), patientView(patient, day),
                place(clinic), place(pharmacy),
                new PrescriberView(user.getId(), user.getFirstName() + " " + user.getLastName(), user.getDesignation(),
                        registration(user), canPrescribe),
                vitals(visitId), consultationDiagnoses(visitId), patientAllergies.record(patient.getId()),
                visitPrescriptions(visitId), FREQUENCIES, ROUTES);
    }

    private static PlaceView place(Facility f) {
        return new PlaceView(f.getId(), f.getName(), f.getAddress(), f.getPhone());
    }

    static String registration(User u) {
        if (u.getHpcsaNumber() != null && !u.getHpcsaNumber().isBlank()) {
            return "HPCSA " + u.getHpcsaNumber();
        }
        if (u.getSancNumber() != null && !u.getSancNumber().isBlank()) {
            return "SANC " + u.getSancNumber();
        }
        return null;
    }

    private static PatientView patientView(Patient p, LocalDate on) {
        Period age = Period.between(p.getDateOfBirth(), on);
        String ageText = age.getYears() >= 2 ? age.getYears() + " years"
                : age.toTotalMonths() >= 1 ? age.toTotalMonths() + " months" : age.getDays() + " days";
        return new PatientView(p.getId(), p.getFirstName() + " " + p.getLastName(), p.getMpiNumber(), p.getIdNumber(),
                p.getGender() == null ? null : p.getGender().name(), ageText, p.getDateOfBirth());
    }

    VitalsView vitals(UUID visitId) {
        TriageAssessment v = vitalsRepository.findActiveOrderByObservedAtDesc(visitId).stream().findFirst().orElse(null);
        if (v == null) {
            return null;
        }
        AdditionalObservations extra = v.getAdditionalObservations();
        String bp = v.getSystolicBp() != null && v.getDiastolicBp() != null ? v.getSystolicBp() + "/" + v.getDiastolicBp() : null;
        String allergies = v.getAllergyStatus() == null ? null : switch (v.getAllergyStatus()) {
            case KNOWN -> v.getAllergies();
            case NONE_KNOWN -> "None known";
            default -> null;
        };
        return new VitalsView(bp, v.getHeartRate(), v.getRespiratoryRate(), v.getTemperatureCelsius(), v.getSpo2Percent(),
                extra == null ? null : extra.weightKg, extra == null ? null : extra.heightCm,
                extra == null ? null : extra.glucoseMmolL, v.getObservedAt(), allergies);
    }

    // The diagnoses recorded on the visit's consultation forms (Diagnosis part).
    List<DiagnosisView> consultationDiagnoses(UUID visitId) {
        Map<String, DiagnosisView> out = new LinkedHashMap<>();
        for (ConsultationSectionRecord record : consultationRecords.findByVisitIdOrderByFirstRecordedAtAsc(visitId)) {
            for (Object value : record.getAnswers().values()) {
                if (value instanceof List<?> list) {
                    for (Object item : list) {
                        if (item instanceof Map<?, ?> m && m.get("diagnosisId") != null && m.get("name") != null) {
                            String id = String.valueOf(m.get("diagnosisId"));
                            out.putIfAbsent(id, new DiagnosisView(UUID.fromString(id), (String) m.get("code"), (String) m.get("name")));
                        }
                    }
                }
            }
        }
        return List.copyOf(out.values());
    }

    @SuppressWarnings("unchecked")
    private List<VisitPrescription> visitPrescriptions(UUID visitId) {
        return ((List<Object[]>) em.createNativeQuery("SELECT p.id, p.serial_number,"
                        + " CASE WHEN p.returned_at IS NOT NULL THEN 'RETURNED' ELSE p.status END, p.created_at,"
                        + " (SELECT count(*) FROM prescription_items i WHERE i.prescription_id = p.id), p.return_note"
                        + " FROM prescriptions p WHERE p.visit_id = :v OR p.prescribed_on_visit_id = :v"
                        + " OR (p.patient_id = (SELECT patient_id FROM visits WHERE id = :v)"
                        + "     AND p.returned_at > now() - INTERVAL '3 days')"
                        + " ORDER BY p.created_at")
                .setParameter("v", visitId).getResultList())
                .stream().map(r -> new VisitPrescription((UUID) r[0], (String) r[1], (String) r[2], toInstant(r[3]),
                        ((Number) r[4]).intValue(), (String) r[5])).toList();
    }

    private static Instant toInstant(Object o) {
        return o instanceof Timestamp t ? t.toInstant() : o instanceof Instant i ? i : ((java.time.OffsetDateTime) o).toInstant();
    }

    // ------------------------------------------------------------- options

    // A medicine as Generate Prescription offers it: stock at the dispensing
    // pharmacy, the price of one stock unit, the patient's allergies it
    // clashes with, and which of the chosen diagnoses it is in the guideline
    // for. Most products are stocked as sealed packs (baseUnit SEALED_PACK):
    // the quantity issued is packs, packContents is how many doseUnits (tablets,
    // mL) one pack holds, so the screen can work out the packs from the dose.
    public record MedicineOption(UUID productId, String code, String name, String atcCode, String baseUnit,
                                 String doseUnit, BigDecimal packContents, long available, String stockLevel,
                                 BigDecimal unitPrice, List<String> allergyClashes, List<String> guidelineFor) {
    }

    public record DiagnosisMedicines(UUID diagnosisId, String code, String name, List<UUID> productIds) {
    }

    public record Options(List<DiagnosisMedicines> byDiagnosis, Map<UUID, MedicineOption> products) {
    }

    @Transactional(readOnly = true)
    public Options options(UUID visitId, List<UUID> diagnosisIds, List<UUID> extraProductIds) {
        permissions.requireAccess(ModuleCode.RECQ, PermissionLevel.VIEW);
        Visit visit = visit(visitId);
        List<UUID> chosen = distinct(diagnosisIds);
        Map<UUID, Diagnosis> found = diagnoses.findAllById(chosen).stream().collect(Collectors.toMap(Diagnosis::getId, d -> d));
        Map<UUID, List<UUID>> linked = linkedProducts(chosen);
        List<DiagnosisMedicines> byDiagnosis = new ArrayList<>();
        Set<UUID> productIds = new LinkedHashSet<>();
        for (UUID id : chosen) {
            Diagnosis d = found.get(id);
            if (d == null) {
                continue;
            }
            List<UUID> ids = linked.getOrDefault(id, List.of());
            productIds.addAll(ids);
            byDiagnosis.add(new DiagnosisMedicines(id, d.getCode(), d.getName(), ids));
        }
        productIds.addAll(distinct(extraProductIds));
        return new Options(byDiagnosis, optionsFor(visit, patients.get(visit.getPatientId()), productIds, chosen, found, linked));
    }

    @SuppressWarnings("unchecked")
    private Map<UUID, List<UUID>> linkedProducts(Collection<UUID> diagnosisIds) {
        Map<UUID, List<UUID>> out = new HashMap<>();
        if (diagnosisIds.isEmpty()) {
            return out;
        }
        for (Object[] r : (List<Object[]>) em.createNativeQuery("SELECT dp.diagnosis_id, dp.product_id FROM diagnosis_products dp"
                        + " JOIN pharmacy_products p ON p.id = dp.product_id WHERE p.active AND dp.diagnosis_id IN (:d)"
                        + " ORDER BY p.display_name")
                .setParameter("d", diagnosisIds).getResultList()) {
            out.computeIfAbsent((UUID) r[0], k -> new ArrayList<>()).add((UUID) r[1]);
        }
        return out;
    }

    private Map<UUID, MedicineOption> optionsFor(Visit visit, Patient patient, Collection<UUID> productIds, List<UUID> diagnosisIds,
                                                 Map<UUID, Diagnosis> diagnosisById, Map<UUID, List<UUID>> linked) {
        if (productIds.isEmpty()) {
            return Map.of();
        }
        Map<UUID, Medicine> stockById = stock.stockFor(visit.getFacilityId(), productIds);
        Map<UUID, BigDecimal> prices = unitCosts.forProducts(productIds);
        Map<UUID, Object[]> catalogue = catalogueFacts(productIds);
        Map<UUID, List<String>> clashes = clashes(patient.getId(), productIds);
        Map<UUID, MedicineOption> out = new LinkedHashMap<>();
        for (UUID id : productIds) {
            Medicine m = stockById.get(id);
            if (m == null) {
                continue;
            }
            List<String> guidelineFor = diagnosisIds.stream()
                    .filter(d -> linked.getOrDefault(d, List.of()).contains(id) && diagnosisById.containsKey(d))
                    .map(d -> diagnosisById.get(d).getName()).toList();
            Object[] facts = catalogue.getOrDefault(id, new Object[2]);
            BigDecimal contents = facts[1] instanceof BigDecimal b ? b.stripTrailingZeros()
                    : m.packSize() == null ? null : BigDecimal.valueOf(m.packSize());
            out.put(id, new MedicineOption(id, m.code(), m.name(), (String) facts[0], m.unit() == null ? null : m.unit().name(),
                    doseUnit(m.name(), m.dosageForm()), contents, m.available(), m.level().name(), prices.get(id),
                    clashes.getOrDefault(id, List.of()), guidelineFor));
        }
        return out;
    }

    // ATC code and pack contents from the Product Catalogue.
    @SuppressWarnings("unchecked")
    private Map<UUID, Object[]> catalogueFacts(Collection<UUID> productIds) {
        Map<UUID, Object[]> out = new HashMap<>();
        for (Object[] r : (List<Object[]>) em.createNativeQuery("SELECT product_id, atc_code, pack_size FROM pharmacy_product_catalogue"
                        + " WHERE product_id IN (:p)").setParameter("p", productIds).getResultList()) {
            out.put((UUID) r[0], new Object[]{r[1], r[2]});
        }
        return out;
    }

    // What one dose is counted in, from the product's form.
    static String doseUnit(String name, String dosageForm) {
        String text = ((dosageForm == null ? "" : dosageForm) + " " + (name == null ? "" : name)).toLowerCase(Locale.ROOT);
        if (text.contains("tablet")) {
            return "tablet";
        }
        if (text.contains("capsule")) {
            return "capsule";
        }
        if (text.matches(".*(syrup|suspension|solution|mixture|elixir|liquid|linctus).*")) {
            return "mL";
        }
        if (text.matches(".*(inhaler|inhalant|aerosol|puff).*")) {
            return "puff";
        }
        if (text.contains("drop")) {
            return "drop";
        }
        if (text.matches(".*(cream|ointment|gel|lotion).*")) {
            return "application";
        }
        if (text.contains("sachet")) {
            return "sachet";
        }
        if (text.contains("suppositor")) {
            return "suppository";
        }
        return "dose";
    }

    private Map<UUID, List<String>> clashes(UUID patientId, Collection<UUID> productIds) {
        List<UUID> allergyIds = patientAllergies.record(patientId).allergies().stream()
                .map(PatientAllergyService.PatientAllergy::allergyId).toList();
        Map<UUID, List<String>> out = new HashMap<>();
        for (AllergyConflict c : allergyCatalogue.conflicts(allergyIds, List.copyOf(productIds))) {
            out.computeIfAbsent(c.productId(), k -> new ArrayList<>()).add(c.allergyCode() + " " + c.allergyName());
        }
        return out;
    }

    // ------------------------------------------------------------ generate

    public record ItemInput(UUID productId, String dose, String frequency, Integer durationDays, String route,
                            String instructions, Integer quantity, Integer repeats, String note, String overrideReason) {
    }

    // Follow Up Visit Date (Tshwane): the date, the clinic slot and why the
    // patient comes back; booked at the clinic as an appointment.
    public record FollowUpInput(java.time.LocalDate date, java.time.LocalTime time, String reason, UUID assignedStaffId,
                                String notes) {
    }

    public record GenerateInput(List<UUID> diagnosisIds, List<ItemInput> items, String notes, FollowUpInput followUp) {
        public GenerateInput(List<UUID> diagnosisIds, List<ItemInput> items, String notes) {
            this(diagnosisIds, items, notes, null);
        }
    }

    public record BookedFollowUp(UUID appointmentId, java.time.LocalDate date, java.time.LocalTime time, String reason,
                                 String clinicName, String withName) {
    }

    public record Generated(UUID prescriptionId, String serialNumber, UUID visitId, String pharmacyName,
                            String pharmacyTicket, BigDecimal totalCost, int items, int totalQuantity,
                            BookedFollowUp followUp) {
    }

    @Transactional
    public Generated generate(UUID visitId, GenerateInput input, UUID userId) {
        permissions.requireAccess(ModuleCode.PHRM, PermissionLevel.MANAGE);
        if (!staff.getLicenseStatus(userId).canPrescribe()) {
            throw new PharmacyValidationException("You need a current HPCSA or SANC registration to prescribe.");
        }
        Visit visit = visit(visitId);
        Patient patient = patients.get(visit.getPatientId());
        if (patient.isArchived()) {
            throw new PharmacyValidationException("This patient's record is archived.");
        }
        AllergyRecord allergies = patientAllergies.record(patient.getId());
        if (allergies.status() == Status.UNKNOWN) {
            throw new PharmacyValidationException("Record the patient's allergies, or that they have none known, before prescribing.");
        }
        List<UUID> diagnosisIds = distinct(input.diagnosisIds());
        if (diagnosisIds.isEmpty()) {
            throw new PharmacyValidationException("Add the diagnosis the medicines are for.");
        }
        Map<UUID, Diagnosis> diagnosisById = diagnoses.findAllById(diagnosisIds).stream()
                .collect(Collectors.toMap(Diagnosis::getId, d -> d));
        if (diagnosisById.size() != diagnosisIds.size()) {
            throw new PharmacyValidationException("Choose the diagnoses from the list.");
        }
        List<ItemInput> items = input.items() == null ? List.of() : input.items();
        if (items.isEmpty()) {
            throw new PharmacyValidationException("Choose at least one medicine to prescribe.");
        }
        if (items.size() > 30) {
            throw new PharmacyValidationException("A prescription can have at most 30 medicines.");
        }
        Set<UUID> seen = new HashSet<>();
        for (ItemInput item : items) {
            if (item.productId() == null || !seen.add(item.productId())) {
                throw new PharmacyValidationException("Each medicine can be on the prescription once.");
            }
        }
        String notes = trimmed(input.notes(), 2000, "The notes");

        Map<UUID, List<UUID>> linked = linkedProducts(diagnosisIds);
        Map<UUID, MedicineOption> options = optionsFor(visit, patient, seen, diagnosisIds, diagnosisById, linked);
        List<PrescriptionService.PrescriptionItemInput> lines = new ArrayList<>();
        Map<UUID, Object[]> extras = new HashMap<>();
        BigDecimal total = BigDecimal.ZERO;
        int totalQuantity = 0;
        for (ItemInput item : items) {
            MedicineOption option = options.get(item.productId());
            if (option == null) {
                throw new PharmacyValidationException("One of the medicines isn't in the pharmacy's list any more. Search for it again.");
            }
            Frequency frequency = FREQUENCIES.stream().filter(f -> f.code().equals(item.frequency())).findFirst()
                    .orElseThrow(() -> new PharmacyValidationException(option.name() + ": choose how often it is taken."));
            String dose = trimmed(item.dose(), 30, option.name() + ": the dose");
            if (dose == null) {
                throw new PharmacyValidationException(option.name() + ": enter the dose (e.g. 1 or 0.5).");
            }
            Integer days = item.durationDays();
            if (frequency.perDay() != null && (days == null || days < 1 || days > 365)) {
                throw new PharmacyValidationException(option.name() + ": enter for how many days (1 to 365).");
            }
            int quantity = item.quantity() == null ? 0 : item.quantity();
            if (quantity < 1 || quantity > 10000) {
                throw new PharmacyValidationException(option.name() + ": enter the quantity to issue.");
            }
            int repeats = item.repeats() == null ? 0 : item.repeats();
            if (repeats < 0 || repeats > 11) {
                throw new PharmacyValidationException(option.name() + ": repeats can be 0 to 11.");
            }
            String route = item.route() == null || item.route().isBlank() ? null : item.route().trim();
            if (route != null && !ROUTES.contains(route)) {
                throw new PharmacyValidationException(option.name() + ": choose the route from the list.");
            }
            String instructions = trimmed(item.instructions(), 300, option.name() + ": the instructions");
            String note = trimmed(item.note(), 500, option.name() + ": the note");
            boolean clash = !option.allergyClashes().isEmpty();
            boolean offGuideline = option.guidelineFor().isEmpty();
            String warning = clash && offGuideline ? "BOTH" : clash ? "ALLERGY" : offGuideline ? "OFF_GUIDELINE" : null;
            String warningDetail = warning == null ? null : (clash ? "Allergy: " + String.join(", ", option.allergyClashes()) : "")
                    + (clash && offGuideline ? ". " : "")
                    + (offGuideline ? "Not in the treatment guideline for " + diagnosisIds.stream()
                    .map(d -> diagnosisById.get(d).getName()).collect(Collectors.joining(", ")) : "");
            String reason = trimmed(item.overrideReason(), 500, option.name() + ": the reason");
            if (warning != null && reason == null) {
                throw new PharmacyValidationException(option.name() + (clash
                        ? " clashes with the patient's allergy (" + String.join(", ", option.allergyClashes()) + "). Give your reason to prescribe it anyway."
                        : " isn't in the treatment guideline for the chosen diagnoses. Give your reason to prescribe it."));
            }
            String unit = unitWord(option.doseUnit(), dose);
            String directions = dose + " " + unit + " " + frequency.label()
                    + (frequency.perDay() != null ? " for " + days + (days == 1 ? " day" : " days") : "")
                    + (route != null ? " (" + route + ")" : "");
            lines.add(new PrescriptionService.PrescriptionItemInput(option.name(), directions, quantity, option.productId(),
                    new MedicineDirections(null, dose + " " + unit, route, frequency.label(),
                            frequency.perDay() != null ? days + (days == 1 ? " day" : " days") : null,
                            "SEALED_PACK".equals(option.baseUnit()) ? "pack"
                                    : option.baseUnit() == null ? null : option.baseUnit().toLowerCase(Locale.ROOT), instructions)));
            BigDecimal price = option.unitPrice() == null ? BigDecimal.ZERO : option.unitPrice();
            total = total.add(price.multiply(BigDecimal.valueOf(quantity)));
            totalQuantity += quantity;
            extras.put(option.productId(), new Object[]{repeats, note, price, warning,
                    warningDetail == null ? null : warningDetail.length() > 500 ? warningDetail.substring(0, 500) : warningDetail, reason});
        }

        // To the pharmacy that dispenses for the clinic: its queue, then the
        // prescription on the visit the pharmacy sees. If the patient already
        // has an open pharmacy ticket for this visit, it is used as it is.
        QueueToken latest = tokens.findFirstByVisitIdOrderByIssuedAtDesc(visitId).orElse(null);
        UUID prescriptionVisitId;
        String ticket;
        if (latest != null && latest.getTokenType() == TokenType.PHARMACY
                && latest.getStatus() != TokenStatus.COMPLETED && latest.getStatus() != TokenStatus.CANCELLED) {
            prescriptionVisitId = visitId;
            ticket = latest.getTokenCode();
        } else if (latest == null) {
            prescriptionVisitId = visitId;
            ticket = null;
        } else {
            QueueService.QueueEntryView sent = queue.sendVisitToPharmacy(visitId, "Prescription from the consultation", userId);
            prescriptionVisitId = sent.token().getVisitId();
            ticket = sent.token().getTokenCode();
        }
        Prescription prescription = prescriptions.create(new PrescriptionService.CreatePrescriptionCommand(prescriptionVisitId, lines, null),
                userId);

        Map<UUID, PrescriptionItem> byProduct = itemRepository.findByPrescriptionId(prescription.getId()).stream()
                .filter(i -> i.getProductId() != null).collect(Collectors.toMap(PrescriptionItem::getProductId, i -> i, (a, b) -> a));
        extras.forEach((productId, e) -> em.createNativeQuery("UPDATE prescription_items SET repeats = :r, item_note = :n, unit_price = :p,"
                        + " warning = :w, warning_detail = :wd, override_reason = :o WHERE id = :id")
                .setParameter("r", e[0]).setParameter("n", e[1]).setParameter("p", e[2]).setParameter("w", e[3])
                .setParameter("wd", e[4]).setParameter("o", e[5]).setParameter("id", byProduct.get(productId).getId()).executeUpdate());
        int order = 0;
        for (UUID id : diagnosisIds) {
            Diagnosis d = diagnosisById.get(id);
            em.createNativeQuery("INSERT INTO prescription_diagnoses (prescription_id, diagnosis_id, code, name, sort_order)"
                            + " VALUES (:p, :d, :c, :n, :o)")
                    .setParameter("p", prescription.getId()).setParameter("d", id).setParameter("c", d.getCode())
                    .setParameter("n", d.getName()).setParameter("o", order++).executeUpdate();
        }
        List<Map<String, String>> snapshot = allergies.allergies().stream()
                .map(a -> Map.of("code", a.code(), "name", a.name())).toList();
        BigDecimal totalCost = total.setScale(2, RoundingMode.HALF_UP);
        try {
            em.createNativeQuery("UPDATE prescriptions SET notes = :n, total_cost = :t, allergies_snapshot = CAST(:a AS jsonb),"
                            + " prescribed_on_visit_id = :v WHERE id = :id")
                    .setParameter("n", notes).setParameter("t", totalCost)
                    .setParameter("a", json.writeValueAsString(Map.of("status", allergies.status().name(), "allergies", snapshot)))
                    .setParameter("v", visitId).setParameter("id", prescription.getId()).executeUpdate();
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
        BookedFollowUp followUp = null;
        FollowUpInput wanted = input.followUp();
        if (wanted != null && (wanted.date() != null || wanted.time() != null)) {
            co.ehealth.platform.appointment.AppointmentService.Entry booked = appointments.bookFollowUp(visit.getFacilityId(),
                    patient.getId(), prescription.getId(), wanted.date(), wanted.time(), wanted.assignedStaffId(),
                    wanted.reason() == null ? "FOLLOW_UP" : wanted.reason(), wanted.notes(), userId);
            em.createNativeQuery("UPDATE prescriptions SET follow_up_appointment_id = :a WHERE id = :id")
                    .setParameter("a", booked.id()).setParameter("id", prescription.getId()).executeUpdate();
            String reasonLabel = co.ehealth.platform.appointment.AppointmentService.FOLLOW_UP_REASONS.stream()
                    .filter(r -> r.code().equals(wanted.reason() == null ? "FOLLOW_UP" : wanted.reason()))
                    .map(co.ehealth.platform.appointment.AppointmentService.FollowUpReason::label).findFirst().orElse(null);
            followUp = new BookedFollowUp(booked.id(), booked.date(), booked.time(), reasonLabel,
                    facilities.findById(visit.getFacilityId()).map(Facility::getName).orElse(null), booked.assignedStaffName());
        }
        long warnings = extras.values().stream().filter(e -> e[3] != null).count();
        audit.append(userId, visit.getFacilityId(), "PRESCRIPTION_GENERATED", "Prescription", prescription.getId().toString(), null,
                AuditDetails.of("serial", prescription.getSerialNumber(), "visitNumber", visit.getVisitNumber(),
                        "items", items.size(), "warningsOverridden", warnings, "followUpBooked", followUp != null));
        Facility pharmacy = facilityService.dispensingFacilityFor(visit.getFacilityId());
        return new Generated(prescription.getId(), prescription.getSerialNumber(), prescriptionVisitId, pharmacy.getName(), ticket,
                totalCost, items.size(), totalQuantity, followUp);
    }

    private static String unitWord(String doseUnit, String dose) {
        boolean one = "1".equals(dose.trim()) || dose.trim().startsWith("0.") || "0,5".equals(dose.trim());
        if (doseUnit == null || doseUnit.isBlank()) {
            return one ? "dose" : "doses";
        }
        return "mL".equals(doseUnit) || one ? doseUnit : doseUnit + "s";
    }

    private static String trimmed(String text, int max, String label) {
        if (text == null || text.isBlank()) {
            return null;
        }
        String value = text.trim();
        if (value.length() > max) {
            throw new PharmacyValidationException(label + " can be at most " + max + " characters.");
        }
        return value;
    }

    private static List<UUID> distinct(List<UUID> ids) {
        return ids == null ? List.of() : ids.stream().filter(Objects::nonNull).distinct().toList();
    }

    private Visit visit(UUID visitId) {
        return visits.findById(visitId).orElseThrow(VisitNotFoundException::new);
    }

    // -------------------------------------------- details (pharmacy, print)

    public record ItemExtra(UUID itemId, int repeats, String note, BigDecimal unitPrice, String warning, String warningDetail,
                            String overrideReason) {
    }

    // prescribedOnVisitNumber: the clinic visit it was written on.
    public record Details(UUID prescriptionId, String notes, BigDecimal totalCost, List<DiagnosisView> diagnoses,
                          Map<String, Object> allergiesWhenPrescribed, AllergyRecord allergiesNow, VitalsView vitals,
                          String visitNumber, String prescribedOnVisitNumber, String clinicName, String clinicAddress,
                          String clinicPhone, List<ItemExtra> items, FollowUpView followUp, ReturnView returned) {
    }

    public record FollowUpView(java.time.LocalDate date, java.time.LocalTime time, String reason, String clinicName,
                               String status) {
    }

    public record ReturnView(Instant at, String byName, String note) {
    }

    @Transactional(readOnly = true)
    @SuppressWarnings("unchecked")
    public Details details(UUID prescriptionId) {
        permissions.requireAccess(ModuleCode.PHRM, PermissionLevel.VIEW);
        Prescription p = prescriptionRepository.findById(prescriptionId)
                .orElseThrow(() -> new PharmacyValidationException("That prescription doesn't exist."));
        Object[] row = (Object[]) em.createNativeQuery("SELECT p.notes, p.total_cost, CAST(p.allergies_snapshot AS text),"
                + " p.prescribed_on_visit_id, a.appointment_date, a.appointment_time, a.reason, af.name, a.status,"
                + " p.returned_at, ru.first_name || ' ' || ru.last_name, p.return_note"
                + " FROM prescriptions p LEFT JOIN appointments a ON a.id = p.follow_up_appointment_id"
                + " LEFT JOIN facilities af ON af.id = a.facility_id LEFT JOIN users ru ON ru.id = p.returned_by"
                + " WHERE p.id = :id").setParameter("id", prescriptionId).getSingleResult();
        FollowUpView followUp = row[4] == null ? null : new FollowUpView(((java.sql.Date) row[4]).toLocalDate(),
                ((java.sql.Time) row[5]).toLocalTime(), (String) row[6], (String) row[7], (String) row[8]);
        ReturnView returned = row[9] == null ? null : new ReturnView(toInstant(row[9]), (String) row[10], (String) row[11]);
        List<DiagnosisView> dx = ((List<Object[]>) em.createNativeQuery("SELECT diagnosis_id, code, name FROM prescription_diagnoses"
                        + " WHERE prescription_id = :id ORDER BY sort_order").setParameter("id", prescriptionId).getResultList())
                .stream().map(r -> new DiagnosisView((UUID) r[0], (String) r[1], (String) r[2])).toList();
        List<ItemExtra> extras = ((List<Object[]>) em.createNativeQuery("SELECT id, repeats, item_note, unit_price, warning,"
                        + " warning_detail, override_reason FROM prescription_items WHERE prescription_id = :id")
                .setParameter("id", prescriptionId).getResultList())
                .stream().map(r -> new ItemExtra((UUID) r[0], ((Number) r[1]).intValue(), (String) r[2], (BigDecimal) r[3],
                        (String) r[4], (String) r[5], (String) r[6])).toList();
        Map<String, Object> snapshot = null;
        if (row[2] != null) {
            try {
                snapshot = json.readValue((String) row[2], LinkedHashMap.class);
            } catch (JsonProcessingException e) {
                snapshot = null;
            }
        }
        UUID prescribedOn = (UUID) row[3];
        Visit visit = visits.findById(p.getVisitId()).orElse(null);
        Visit origin = prescribedOn == null ? visit : visits.findById(prescribedOn).orElse(visit);
        Facility clinic = origin == null ? null : facilities.findById(origin.getFacilityId()).orElse(null);
        return new Details(prescriptionId, (String) row[0], (BigDecimal) row[1], dx, snapshot, patientAllergies.record(p.getPatientId()),
                origin == null ? null : vitals(origin.getId()), visit == null ? null : visit.getVisitNumber(),
                origin == null ? null : origin.getVisitNumber(), clinic == null ? null : clinic.getName(),
                clinic == null ? null : clinic.getAddress(), clinic == null ? null : clinic.getPhone(), extras, followUp, returned);
    }

    // ------------------------------------------------ the patient's record

    public record PrescriptionSummary(UUID id, String serialNumber, String status, Instant createdAt, String visitNumber,
                                      String prescribedOnVisitNumber, int items, BigDecimal totalCost, List<String> diagnoses,
                                      String returnNote, java.time.LocalDate followUpDate, java.time.LocalTime followUpTime) {
    }

    @Transactional(readOnly = true)
    @SuppressWarnings("unchecked")
    public List<PrescriptionSummary> forPatient(UUID patientId) {
        permissions.requireAccess(ModuleCode.PHRM, PermissionLevel.VIEW);
        return ((List<Object[]>) em.createNativeQuery("SELECT p.id, p.serial_number,"
                        + " CASE WHEN p.returned_at IS NOT NULL THEN 'RETURNED' ELSE p.status END, p.created_at, v.visit_number,"
                        + " o.visit_number, (SELECT count(*) FROM prescription_items i WHERE i.prescription_id = p.id), p.total_cost,"
                        + " (SELECT string_agg(d.name, '|' ORDER BY d.sort_order) FROM prescription_diagnoses d WHERE d.prescription_id = p.id),"
                        + " p.return_note, a.appointment_date, a.appointment_time"
                        + " FROM prescriptions p LEFT JOIN visits v ON v.id = p.visit_id LEFT JOIN visits o ON o.id = p.prescribed_on_visit_id"
                        + " LEFT JOIN appointments a ON a.id = p.follow_up_appointment_id AND a.status <> 'CANCELLED'"
                        + " WHERE p.patient_id = :p ORDER BY p.created_at DESC").setParameter("p", patientId).getResultList())
                .stream().map(r -> new PrescriptionSummary((UUID) r[0], (String) r[1], (String) r[2], toInstant(r[3]), (String) r[4],
                        (String) r[5], ((Number) r[6]).intValue(), (BigDecimal) r[7],
                        r[8] == null ? List.of() : List.of(((String) r[8]).split("\\|")), (String) r[9],
                        r[10] == null ? null : ((java.sql.Date) r[10]).toLocalDate(),
                        r[11] == null ? null : ((java.sql.Time) r[11]).toLocalTime())).toList();
    }
}

package co.ehealth.platform.patient;

import co.ehealth.platform.core.audit.AuditLogService;
import co.ehealth.platform.core.tenant.ModuleCode;
import co.ehealth.platform.identity.PermissionLevel;
import co.ehealth.platform.identity.PermissionService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

// Patient Registration's details beyond the core record (V62): the
// demographic profile and next of kin, plus the live "already used?" checks
// the Add New Patient form makes while it is filled in. The clinics a patient
// attends (and their file numbers) are PatientClinicService's.
@Service
public class PatientProfileService {

    static final int MAX_NEXT_OF_KIN = 3;
    private static final String PHONE = "^\\+?[0-9]{9,15}$";
    private static final String EMAIL = "^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$";
    // ISO 3166-1 two-letter codes: the same 249 the frontend's countries.ts lists.
    private static final Set<String> COUNTRY_CODES = Set.of(Locale.getISOCountries());
    private static final List<String> SA_PROVINCES = List.of("Eastern Cape", "Free State", "Gauteng",
            "KwaZulu-Natal", "Limpopo", "Mpumalanga", "Northern Cape", "North West", "Western Cape");

    private final PatientProfileRepository profileRepository;
    private final PatientNextOfKinRepository nextOfKinRepository;
    private final PatientFieldHistoryRepository fieldHistoryRepository;
    private final PatientRepository patientRepository;
    private final PatientClinicService clinicService;
    private final PermissionService permissionService;
    private final AuditLogService auditLogService;
    private final Clock clock;

    public PatientProfileService(PatientProfileRepository profileRepository,
                                 PatientNextOfKinRepository nextOfKinRepository,
                                 PatientFieldHistoryRepository fieldHistoryRepository,
                                 PatientRepository patientRepository, PatientClinicService clinicService,
                                 PermissionService permissionService, AuditLogService auditLogService, Clock clock) {
        this.profileRepository = profileRepository;
        this.nextOfKinRepository = nextOfKinRepository;
        this.fieldHistoryRepository = fieldHistoryRepository;
        this.patientRepository = patientRepository;
        this.clinicService = clinicService;
        this.permissionService = permissionService;
        this.auditLogService = auditLogService;
        this.clock = clock;
    }

    public record NextOfKinInput(String firstName, String lastName, NextOfKinRelationship relationship,
                                 String contactNumber, String address) {
    }

    public record ProfileView(PatientProfileDetails details, List<PatientNextOfKin> nextOfKin) {
    }

    // What the Add New Patient form warns about while it is being filled in.
    public record RegistrationCheck(Patient idNumberRegisteredTo, Patient fileNumberUsedBy,
                                    List<Patient> contactNumberUsedBy, Patient passportNumberRegisteredTo,
                                    Patient asylumNumberRegisteredTo) {
    }

    // Saves what the Add New Patient form captured beyond the core record. Runs
    // inside the registration's own transaction (PatientRegistrationService), so
    // a refused detail undoes the whole registration.
    void createAtRegistration(UUID patientId, PatientProfileDetails details, List<NextOfKinInput> nextOfKin,
                              UUID userId) {
        Instant now = clock.instant();
        Patient patient = requirePatient(patientId);
        PatientProfileDetails cleaned = validate(details == null ? PatientProfileDetails.empty() : details, patient);
        PatientProfile profile = new PatientProfile(patientId);
        profile.apply(cleaned, userId, now);
        profileRepository.save(profile);
        List<NextOfKinInput> kin = nextOfKin == null ? List.of() : nextOfKin;
        if (kin.size() > MAX_NEXT_OF_KIN) {
            throw new InvalidPatientDetailsException("A patient can have at most " + MAX_NEXT_OF_KIN + " next of kin.");
        }
        for (NextOfKinInput input : kin) {
            nextOfKinRepository.save(toNextOfKin(patientId, input, now, userId));
        }
    }

    public ProfileView get(UUID patientId) {
        permissionService.requireAccess(ModuleCode.PREG, PermissionLevel.VIEW);
        Patient patient = requirePatient(patientId);
        PatientProfile profile = profileRepository.findById(patientId).orElse(null);
        PatientProfileDetails details = profile == null ? PatientProfileDetails.empty() : profile.details();
        // Records from before citizenship was captured: an SA citizen's ID number
        // already says South Africa.
        if (details.citizenshipCountry() == null && patient.getCitizenshipStatus() == CitizenshipStatus.SA_CITIZEN) {
            details = details.withCitizenshipCountry(PatientProfileDetails.SOUTH_AFRICA);
        }
        return new ProfileView(details, nextOfKinRepository.findByPatientIdOrderByCreatedAtAsc(patientId));
    }

    // "Update profile": every changed detail is written to patient_field_history
    // with the reason given, like an edit to a core field.
    @Transactional
    public ProfileView update(UUID patientId, PatientProfileDetails details, String reason, UUID userId) {
        permissionService.requireAccess(ModuleCode.PREG, PermissionLevel.MANAGE);
        Patient patient = requirePatient(patientId);
        if (patient.isArchived()) {
            throw new InvalidPatientDetailsException("This patient's record is archived.");
        }
        PatientProfileDetails cleaned = validate(details, patient);
        Instant now = clock.instant();
        PatientProfile profile = profileRepository.findById(patientId).orElseGet(() -> new PatientProfile(patientId));
        Map<String, String[]> changes = profile.apply(cleaned, userId, now);
        profileRepository.save(profile);
        String why = StringUtils.hasText(reason) ? reason.trim() : "Profile updated";
        changes.forEach((field, values) -> fieldHistoryRepository.save(new PatientFieldHistory(patientId,
                "profile." + field, values[0], values[1], why, userId, now)));
        if (!changes.isEmpty()) {
            auditLogService.append(userId, null, "PATIENT_PROFILE_UPDATED", "Patient", patientId.toString(), null,
                    null);
        }
        return get(patientId);
    }

    @Transactional
    public PatientNextOfKin addNextOfKin(UUID patientId, NextOfKinInput input, UUID userId) {
        permissionService.requireAccess(ModuleCode.PREG, PermissionLevel.MANAGE);
        requirePatient(patientId);
        if (nextOfKinRepository.countByPatientId(patientId) >= MAX_NEXT_OF_KIN) {
            throw new InvalidPatientDetailsException("A patient can have at most " + MAX_NEXT_OF_KIN + " next of kin.");
        }
        PatientNextOfKin saved = nextOfKinRepository.save(toNextOfKin(patientId, input, clock.instant(), userId));
        auditLogService.append(userId, null, "PATIENT_NEXT_OF_KIN_ADDED", "Patient", patientId.toString(), null, null);
        return saved;
    }

    @Transactional
    public void removeNextOfKin(UUID patientId, UUID nextOfKinId, UUID userId) {
        permissionService.requireAccess(ModuleCode.PREG, PermissionLevel.MANAGE);
        PatientNextOfKin kin = nextOfKinRepository.findById(nextOfKinId)
                .filter(k -> k.getPatientId().equals(patientId))
                .orElseThrow(() -> new InvalidPatientDetailsException("That next of kin isn't on this patient's record."));
        nextOfKinRepository.delete(kin);
        auditLogService.append(userId, null, "PATIENT_NEXT_OF_KIN_REMOVED", "Patient", patientId.toString(), null,
                null);
    }

    public RegistrationCheck check(String idNumber, UUID facilityId, String fileNumber, String contactNumber) {
        return check(idNumber, facilityId, fileNumber, contactNumber, null, null);
    }

    // A Non-South African patient's passport or asylum/refugee permit number
    // stands in for the SA ID number: one already registered blocks the form.
    public RegistrationCheck check(String idNumber, UUID facilityId, String fileNumber, String contactNumber,
                                   String passportNumber, String asylumNumber) {
        permissionService.requireAccess(ModuleCode.PREG, PermissionLevel.VIEW);
        Patient byId = StringUtils.hasText(idNumber) ? patientRepository.findByIdNumber(idNumber.trim()).orElse(null)
                : null;
        Patient byFile = clinicService.fileNumberOwner(facilityId, fileNumber);
        List<Patient> byContact = StringUtils.hasText(contactNumber)
                ? patientRepository.findTop5ByContactNumberAndArchivedFalse(contactNumber.trim()) : List.of();
        Patient byPassport = StringUtils.hasText(passportNumber)
                ? patientRepository.findFirstByPassportNumberIgnoreCase(passportNumber.trim()).orElse(null) : null;
        Patient byAsylum = StringUtils.hasText(asylumNumber)
                ? patientRepository.findFirstByAsylumNumberIgnoreCase(asylumNumber.trim()).orElse(null) : null;
        return new RegistrationCheck(byId, byFile, byContact, byPassport, byAsylum);
    }

    static final int MAX_MEDICAL_AID_SUGGESTIONS = 200;

    // The medical aids patients here already have, most used first, for the
    // form's suggestions. Spellings that differ only in case or spacing
    // ("gems", "GEMS ") count as one, shown the way most patients have it.
    public List<String> medicalAidProviders() {
        permissionService.requireAccess(ModuleCode.PREG, PermissionLevel.VIEW);
        Map<String, String> byKey = new java.util.LinkedHashMap<>();
        Map<String, Long> totals = new java.util.HashMap<>();
        for (Object[] row : patientRepository.countMedicalAidProviders()) {
            String name = ((String) row[0]).trim().replaceAll("\\s+", " ");
            if (name.isEmpty()) {
                continue;
            }
            String key = name.toLowerCase(Locale.ROOT);
            byKey.putIfAbsent(key, name); // rows come most used first
            totals.merge(key, (Long) row[1], Long::sum);
        }
        return byKey.keySet().stream()
                .sorted(java.util.Comparator.comparing((String key) -> totals.get(key)).reversed())
                .limit(MAX_MEDICAL_AID_SUGGESTIONS)
                .map(byKey::get)
                .toList();
    }

    private PatientProfileDetails validate(PatientProfileDetails details, Patient patient) {
        PatientProfileDetails d = details.normalized();
        // Citizenship follows the patient's nationality: an SA citizen's is South
        // Africa; a permanent resident or a Non-South African is a citizen of
        // another country (which a Non-South African must give); a
        // Non-Documented patient must give theirs, South Africa included.
        boolean saCountry = PatientProfileDetails.SOUTH_AFRICA.equalsIgnoreCase(d.citizenshipCountry());
        switch (patient.getCitizenshipStatus()) {
            case SA_CITIZEN -> {
                if (d.citizenshipCountry() != null && !saCountry) {
                    throw new InvalidPatientDetailsException(
                            "This ID number belongs to a South African citizen, so their citizenship is South Africa.");
                }
                d = d.withCitizenshipCountry(PatientProfileDetails.SOUTH_AFRICA);
            }
            case PERMANENT_RESIDENT -> {
                if (saCountry) {
                    throw new InvalidPatientDetailsException(
                            "This ID number belongs to a permanent resident, not a South African citizen. "
                                    + "Choose the country they are a citizen of.");
                }
            }
            case FOREIGN_NATIONAL -> {
                if (d.citizenshipCountry() == null || saCountry) {
                    throw new InvalidPatientDetailsException(
                            "Choose the country this Non-South African patient is a citizen of.");
                }
            }
            case UNDOCUMENTED -> {
                if (d.citizenshipCountry() == null) {
                    throw new InvalidPatientDetailsException(
                            "Choose the country this Non-Documented patient is a citizen of.");
                }
            }
        }
        checkCountry(d.citizenshipCountry(), "citizenship");
        if (d.hasEmployerDetails() && (d.employmentStatus() == null || !d.employmentStatus().isEmployed())) {
            throw new InvalidPatientDetailsException(
                    "Employer details are only kept for an employed patient. Answer \"Is the patient employed?\" with yes.");
        }
        checkLength(d.workAddress(), 300, "Work address");
        checkCountry(d.employerCountry(), "employer's country");
        checkLength(d.employerProvince(), 60, "Employer's province");
        checkLength(d.employerCity(), 100, "Employer's city or town");
        checkLength(d.employerSuburb(), 100, "Employer's suburb");
        checkLength(d.employerPostalCode(), 10, "Employer's area code");
        checkLength(d.employerEmail(), 150, "Employer's email");
        if (d.employerEmail() != null && !d.employerEmail().matches(EMAIL)) {
            throw new InvalidPatientDetailsException("Enter a valid work email address, for example name@company.co.za.");
        }
        if (PatientProfileDetails.SOUTH_AFRICA.equals(d.employerCountry())) {
            if (d.employerProvince() != null && SA_PROVINCES.stream().noneMatch(d.employerProvince()::equalsIgnoreCase)) {
                throw new InvalidPatientDetailsException(
                        "Choose one of South Africa's nine provinces for the workplace.");
            }
            if (d.employerPostalCode() != null && !d.employerPostalCode().matches("^\\d{4}$")) {
                throw new InvalidPatientDetailsException("A South African area code has 4 digits.");
            }
        }
        if (d.hprsNumber() != null && !d.hprsNumber().matches("^[A-Z0-9-]{1,20}$")) {
            throw new InvalidPatientDetailsException("An HPRS number has up to 20 letters, digits or dashes.");
        }
        checkPhone(d.alternativeContactNumber(), "alternative number");
        checkPhone(d.workContactNumber(), "work number");
        checkLength(d.homeLanguage(), 30, "Home language");
        checkLength(d.religion(), 40, "Religion");
        checkLength(d.suburb(), 100, "Suburb");
        checkLength(d.city(), 100, "City or town");
        checkLength(d.postalCode(), 10, "Postal code");
        checkLength(d.ward(), 20, "Ward");
        checkLength(d.employerName(), 150, "Employer");
        checkLength(d.occupation(), 100, "Occupation");
        if (d.postalCode() != null && !d.postalCode().matches("^\\d{4}$")) {
            throw new InvalidPatientDetailsException("A South African postal code has 4 digits.");
        }
        return d;
    }

    private PatientNextOfKin toNextOfKin(UUID patientId, NextOfKinInput input, Instant now, UUID userId) {
        if (input == null || !StringUtils.hasText(input.firstName()) || !StringUtils.hasText(input.lastName())
                || input.relationship() == null || !StringUtils.hasText(input.contactNumber())) {
            throw new InvalidPatientDetailsException(
                    "Each next of kin needs a first name, surname, relationship and contact number.");
        }
        checkPhone(input.contactNumber().trim(), "next of kin's contact number");
        checkLength(input.firstName().trim(), 100, "Next of kin's first name");
        checkLength(input.lastName().trim(), 100, "Next of kin's surname");
        String address = StringUtils.hasText(input.address()) ? input.address().trim() : null;
        checkLength(address, 300, "Next of kin's address");
        return new PatientNextOfKin(patientId, input.firstName().trim(), input.lastName().trim(), input.relationship(),
                input.contactNumber().trim(), address, now, userId);
    }

    private static void checkCountry(String code, String label) {
        if (code != null && !COUNTRY_CODES.contains(code)) {
            throw new InvalidPatientDetailsException("Choose the " + label + " from the list of countries.");
        }
    }

    private static void checkPhone(String value, String label) {
        if (value != null && !value.matches(PHONE)) {
            throw new InvalidPatientDetailsException("The " + label + " must be 9 to 15 digits, for example 0821234567.");
        }
    }

    private static void checkLength(String value, int max, String label) {
        if (value != null && value.length() > max) {
            throw new InvalidPatientDetailsException(label + " can be at most " + max + " characters.");
        }
    }

    private Patient requirePatient(UUID patientId) {
        return patientRepository.findById(patientId).orElseThrow(PatientNotFoundException::new);
    }
}

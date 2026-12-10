package co.ehealth.platform.patient;

import co.ehealth.platform.core.audit.AuditLogService;
import co.ehealth.platform.core.tenant.ModuleCode;
import co.ehealth.platform.core.tenant.Organization;
import co.ehealth.platform.core.tenant.OrganizationRepository;
import co.ehealth.platform.core.tenant.TenantContext;
import co.ehealth.platform.identity.DuplicateFieldException;
import co.ehealth.platform.identity.Gender;
import co.ehealth.platform.identity.PermissionLevel;
import co.ehealth.platform.identity.PermissionService;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Service
public class PatientService {

    private final PatientRepository patientRepository;
    private final PatientFieldHistoryRepository fieldHistoryRepository;
    private final AuditLogService auditLogService;
    private final Clock clock;
    private final PermissionService permissionService;
    // Cross-tenant patient migration's MPI-collision fix — register() reads
    // the current tenant's own tenantCode to prefix a brand-new MPI with.
    // No TenantContext switch needed for this lookup: Organization is
    // @Table(schema="control"), always fully-qualified, reachable regardless
    // of whatever search_path is currently ambient (OrganizationBrandingService's
    // own findBySchemaName(TenantContext.getCurrentTenant()) is the exact
    // same precedent).
    private final OrganizationRepository organizationRepository;

    public PatientService(PatientRepository patientRepository, PatientFieldHistoryRepository fieldHistoryRepository,
            AuditLogService auditLogService, Clock clock, PermissionService permissionService,
            OrganizationRepository organizationRepository) {
        this.patientRepository = patientRepository;
        this.fieldHistoryRepository = fieldHistoryRepository;
        this.auditLogService = auditLogService;
        this.clock = clock;
        this.permissionService = permissionService;
        this.organizationRepository = organizationRepository;
    }

    // PREG-US-001: "an EPR is created and a unique MPI number is
    // generated ... the patient is immediately available in search and an
    // AUDT PATIENT_REGISTERED event is recorded." idNumber is the only
    // identity input the form takes — dateOfBirth/gender/citizenship all
    // come from SouthAfricanIdNumber.parse(), never from the request
    // directly, so there's no way for a caller to submit a DOB that
    // disagrees with the ID number it was supposedly derived from.
    //
    // Reception hitting an idNumber that a patient already self-registered
    // under (PatientAuthService.register() already ran registerSelf()
    // below for them) lands on the same DuplicateFieldException as any
    // other pre-existing patient — that's correct, not a gap: registerSelf()
    // always creates (or finds and links to) a real Patient row before its
    // PatientAccount is ever saved, so there's no "account exists but has
    // no Patient yet" state for this method to catch up on. Only the
    // reverse order needs reconciling — see registerSelf()'s own why-note.
    @Transactional
    public Patient register(RegisterPatientCommand cmd, UUID registeredByUserId) {
        return register(cmd, PatientIdentity.southAfrican(), registeredByUserId);
    }

    // Add New Patient's "Nationality" (V66). A South African is identified by
    // the SA ID number, exactly as above. A Non-South African or Non-Documented
    // patient has none: their date of birth and sex are given at the desk, and
    // a Non-South African's passport or asylum/refugee permit number stands in
    // for the ID number's "already registered" check.
    public record PatientIdentity(Nationality nationality, LocalDate dateOfBirth, Gender gender,
                                  String asylumNumber) {
        public static PatientIdentity southAfrican() {
            return new PatientIdentity(Nationality.SOUTH_AFRICAN, null, null, null);
        }
    }

    @Transactional
    public Patient register(RegisterPatientCommand cmd, PatientIdentity identity, UUID registeredByUserId) {
        permissionService.requireAccess(ModuleCode.PREG, PermissionLevel.MANAGE);
        if (identity == null || identity.nationality() == null || identity.nationality() == Nationality.SOUTH_AFRICAN) {
            return createPatient(cmd, registeredByUserId);
        }
        return createPatientWithoutSaId(cmd, identity, registeredByUserId);
    }

    private Patient createPatientWithoutSaId(RegisterPatientCommand cmd, PatientIdentity identity,
                                             UUID registeredByUserId) {
        if (StringUtils.hasText(cmd.idNumber())) {
            throw new InvalidPatientDetailsException(
                    "A patient with a South African ID number is South African: choose South African.");
        }
        LocalDate today = LocalDate.ofInstant(clock.instant(), java.time.ZoneId.of("Africa/Johannesburg"));
        if (identity.dateOfBirth() == null || identity.gender() == null) {
            throw new InvalidPatientDetailsException(
                    "A patient without an SA ID number needs their date of birth and sex.");
        }
        if (identity.dateOfBirth().isAfter(today) || identity.dateOfBirth().isBefore(today.minusYears(130))) {
            throw new InvalidPatientDetailsException("That date of birth isn't possible.");
        }

        boolean foreign = identity.nationality() == Nationality.NON_SOUTH_AFRICAN;
        String passport = foreign && StringUtils.hasText(cmd.passportNumber()) ? cmd.passportNumber().trim() : null;
        String asylum = foreign && StringUtils.hasText(identity.asylumNumber()) ? identity.asylumNumber().trim() : null;
        if (foreign) {
            if (passport == null && asylum == null) {
                throw new InvalidPatientDetailsException("A Non-South African patient needs a passport number or an "
                        + "asylum or refugee permit number. Without either, choose Non-Documented.");
            }
            if (asylum != null && asylum.length() > 30) {
                throw new InvalidPatientDetailsException("An asylum or refugee permit number is at most 30 characters.");
            }
            if (passport != null) {
                patientRepository.findFirstByPassportNumberIgnoreCase(passport).ifPresent(p -> {
                    throw new DuplicateFieldException("passportNumber", "Passport number " + passport
                            + " is already registered to " + p.getFirstName() + " " + p.getLastName()
                            + " (" + p.getMpiNumber() + ").");
                });
            }
            if (asylum != null) {
                patientRepository.findFirstByAsylumNumberIgnoreCase(asylum).ifPresent(p -> {
                    throw new DuplicateFieldException("asylumNumber", "Asylum or refugee permit number " + asylum
                            + " is already registered to " + p.getFirstName() + " " + p.getLastName()
                            + " (" + p.getMpiNumber() + ").");
                });
            }
        }

        Organization organization = organizationRepository.findBySchemaName(TenantContext.getCurrentTenant())
                .orElseThrow(() -> new IllegalStateException("Unknown organization for current tenant"));
        String mpiNumber = MpiNumberFormat.generate(organization.getTenantCode(),
                patientRepository.nextMpiSequenceValue());
        Patient patient = new Patient(mpiNumber, cmd.firstName(), cmd.lastName(), identity.dateOfBirth(),
                identity.gender(), foreign ? CitizenshipStatus.FOREIGN_NATIONAL : CitizenshipStatus.UNDOCUMENTED, null,
                cmd.address(), cmd.contactNumber(), cmd.email(), cmd.medicalAidProvider(), cmd.medicalAidNumber(),
                passport, foreign ? cmd.passportExpiry() : null, registeredByUserId, clock.instant());
        patient.recordAsylumNumber(asylum);
        patientRepository.save(patient);
        auditLogService.append(registeredByUserId, null, "PATIENT_REGISTERED", "Patient",
                patient.getId().toString(), null, null);
        return patient;
    }

    // The self-service counterpart to register() above — reached only from
    // PatientAuthService.register() when a patient signs up with an
    // idNumber no existing Patient row matches, never from a controller
    // directly, so there's no staff principal to gate: registeredByUserId
    // is always null here, meaning "this person registered themselves," a
    // real and already-nullable value on Patient (Patient.registeredByUserId
    // has no NOT NULL constraint). Shares every other invariant with
    // register() (ID-number parsing, MPI generation, duplicate check, audit
    // trail) via the same createPatient() helper — only the permission gate
    // and the actor differ. Called before the caller ever saves its
    // PatientAccount row, which is what keeps PatientAccount.patientId from
    // ever being null in practice: reception registering the same idNumber
    // later simply hits this Patient row as a normal duplicate (this
    // method's own why-note above).
    @Transactional
    public Patient registerSelf(RegisterPatientCommand cmd) {
        return createPatient(cmd, null);
    }

    // Offline-sync entry point (PREG offline story). Reuses createPatient()
    // unchanged, so ID-number parsing, MPI generation, duplicate check and the
    // PATIENT_REGISTERED audit row behave exactly as for online registration.
    // Only adds the original capture time and a distinct audit row.
    // OfflineRegistrationProcessor pre-checks the ID number and validates
    // capturedAt before calling this.
    @Transactional
    public Patient registerOffline(RegisterPatientCommand cmd, UUID registeredByUserId, Instant capturedAt) {
        permissionService.requireAccess(ModuleCode.PREG, PermissionLevel.MANAGE);
        Patient patient = createPatient(cmd, registeredByUserId);
        patient.markCapturedOffline(capturedAt);
        patientRepository.save(patient);
        auditLogService.append(registeredByUserId, null, "PATIENT_SYNCED_FROM_OFFLINE", "Patient",
                patient.getId().toString(), null, null);
        return patient;
    }

    private Patient createPatient(RegisterPatientCommand cmd, UUID registeredByUserId) {
        if (patientRepository.existsByIdNumber(cmd.idNumber())) {
            throw new DuplicateFieldException("idNumber", "A patient with this ID number is already registered.");
        }
        SouthAfricanIdNumber parsed = SouthAfricanIdNumber.parse(cmd.idNumber());

        Organization organization = organizationRepository.findBySchemaName(TenantContext.getCurrentTenant())
                .orElseThrow(() -> new IllegalStateException("Unknown organization for current tenant"));
        String mpiNumber = MpiNumberFormat.generate(organization.getTenantCode(),
                patientRepository.nextMpiSequenceValue());
        Patient patient = new Patient(mpiNumber, cmd.firstName(), cmd.lastName(), parsed.dateOfBirth(),
                parsed.gender(), parsed.citizenshipStatus(), cmd.idNumber(), cmd.address(), cmd.contactNumber(),
                cmd.email(), cmd.medicalAidProvider(), cmd.medicalAidNumber(), cmd.passportNumber(),
                cmd.passportExpiry(), registeredByUserId, clock.instant());
        patientRepository.save(patient);

        auditLogService.append(registeredByUserId, null, "PATIENT_REGISTERED", "Patient",
                patient.getId().toString(), null, null);

        return patient;
    }

    public Patient get(UUID id) {
        permissionService.requireAccess(ModuleCode.PREG, PermissionLevel.VIEW);
        return patientRepository.findById(id).orElseThrow(PatientNotFoundException::new);
    }

    // Queue desk lookup is deliberately limited to queue privileges. This lets a
    // Queue Marshall find the patient needed for ticket routing without granting
    // access to the full patient roster or EPR screens.
    public Patient getForQueue(UUID id) {
        permissionService.requireAccess(ModuleCode.RECQ, PermissionLevel.MANAGE);
        return patientRepository.findById(id).orElseThrow(PatientNotFoundException::new);
    }

    public List<QueuePatientMatch> searchForQueue(String query) {
        permissionService.requireAccess(ModuleCode.RECQ, PermissionLevel.MANAGE);
        String trimmed = query == null ? "" : query.trim();
        if (trimmed.length() < 3) return List.of();
        return patientRepository.search(trimmed, parseSearchDate(trimmed)).stream().limit(5)
                .map(p -> new QueuePatientMatch(p.getId(), p.getMpiNumber(), p.getFirstName(), p.getLastName(),
                        p.getDateOfBirth(), p.getGender(), p.getIdNumber(), p.isArchived()))
                .toList();
    }

    public QueuePatientMatch getForQueueSummary(UUID id) {
        permissionService.requireAccess(ModuleCode.RECQ, PermissionLevel.MANAGE);
        Patient patient = patientRepository.findById(id).orElseThrow(PatientNotFoundException::new);
        return new QueuePatientMatch(patient.getId(), patient.getMpiNumber(), patient.getFirstName(),
                patient.getLastName(), patient.getDateOfBirth(), patient.getGender(), patient.getIdNumber(),
                patient.isArchived());
    }

    public QueuePatientIdentity getQueueIdentity(UUID id) {
        permissionService.requireAccess(ModuleCode.RECQ, PermissionLevel.VIEW);
        Patient patient = patientRepository.findById(id).orElseThrow(PatientNotFoundException::new);
        return new QueuePatientIdentity(patient.getId(), patient.getMpiNumber(), patient.getFirstName(),
                patient.getLastName());
    }

    public record QueuePatientIdentity(UUID id, String mpiNumber, String firstName, String lastName) { }

    public record QueuePatientMatch(UUID id, String mpiNumber, String firstName, String lastName,
                                    LocalDate dateOfBirth, Gender gender, String idNumber, boolean archived) { }

    // The manual token desk's "is this walk-in actually registered already?"
    // check — an exact SA ID match, archived patients included (an archived
    // patient still owns their ID number).
    public Optional<Patient> findByIdNumber(String idNumber) {
        permissionService.requireAccess(ModuleCode.PREG, PermissionLevel.VIEW);
        return patientRepository.findByIdNumber(idNumber);
    }

    public Optional<Patient> findByIdNumberForQueue(String idNumber) {
        permissionService.requireAccess(ModuleCode.RECQ, PermissionLevel.MANAGE);
        return patientRepository.findByIdNumber(idNumber);
    }

    // PREG-US-016 — edit access is gated twice: SecurityConfig's own
    // /api/v1/admin/** -> hasRole("ORG_ADMIN") matcher on the controller
    // side (PatientController.update()'s own why-note), and this
    // module-permission check here, same as every other PatientService
    // method. ORG_ADMIN already carries PREG:MANAGE by default (V12's own
    // seed), so in practice this is belt-and-suspenders, not two
    // independent gates. Fields that don't actually change produce no
    // history row and no audit entry — a submit that changes nothing is a
    // no-op, not an event.
    @Transactional
    public Patient update(UUID patientId, UpdatePatientCommand cmd, UUID updatedByUserId) {
        permissionService.requireAccess(ModuleCode.PREG, PermissionLevel.MANAGE);
        Patient patient = patientRepository.findById(patientId).orElseThrow(PatientNotFoundException::new);
        if (patient.isArchived()) {
            throw new PatientArchivedException();
        }

        List<PatientFieldHistory> changes = new ArrayList<>();
        diff(changes, patientId, "firstName", patient.getFirstName(), cmd.firstName(), cmd.reason(), updatedByUserId);
        diff(changes, patientId, "lastName", patient.getLastName(), cmd.lastName(), cmd.reason(), updatedByUserId);
        diff(changes, patientId, "address", patient.getAddress(), cmd.address(), cmd.reason(), updatedByUserId);
        diff(changes, patientId, "contactNumber", patient.getContactNumber(), cmd.contactNumber(), cmd.reason(),
                updatedByUserId);
        diff(changes, patientId, "email", patient.getEmail(), cmd.email(), cmd.reason(), updatedByUserId);
        diff(changes, patientId, "medicalAidProvider", patient.getMedicalAidProvider(), cmd.medicalAidProvider(),
                cmd.reason(), updatedByUserId);
        diff(changes, patientId, "medicalAidNumber", patient.getMedicalAidNumber(), cmd.medicalAidNumber(),
                cmd.reason(), updatedByUserId);
        diff(changes, patientId, "passportNumber", patient.getPassportNumber(), cmd.passportNumber(), cmd.reason(),
                updatedByUserId);
        diff(changes, patientId, "passportExpiry", asString(patient.getPassportExpiry()),
                asString(cmd.passportExpiry()), cmd.reason(), updatedByUserId);

        if (changes.isEmpty()) {
            return patient;
        }

        patient.setFirstName(cmd.firstName());
        patient.setLastName(cmd.lastName());
        patient.setAddress(cmd.address());
        patient.setContactNumber(cmd.contactNumber());
        patient.setEmail(cmd.email());
        patient.setMedicalAidProvider(cmd.medicalAidProvider());
        patient.setMedicalAidNumber(cmd.medicalAidNumber());
        patient.setPassportNumber(cmd.passportNumber());
        patient.setPassportExpiry(cmd.passportExpiry());
        patientRepository.save(patient);
        fieldHistoryRepository.saveAll(changes);

        // null/null for before/after, same as every other auditLogService.append()
        // call site in this codebase (AuthService.java's own why-note on
        // this) — audit_log.before_value/after_value are JSONB, so a plain
        // joined string there would fail with "invalid input syntax for
        // type json", not silently truncate. The real per-field detail
        // already lives in patient_field_history, a proper table rather
        // than a JSON blob; this row just marks that an update happened.
        auditLogService.append(updatedByUserId, null, "PATIENT_UPDATED", "Patient", patient.getId().toString(),
                null, null);

        return patient;
    }

    // PREG-US-017 AC2 / PREG-US-018 — the only way a patient record leaves
    // active use; there is still no delete method anywhere in this module.
    // One-way (Patient.archive()'s own why-note) — no unarchive endpoint
    // exists, so double-check with the caller before wiring a UI that
    // fires this without confirmation.
    @Transactional
    public Patient archive(UUID patientId, String reason, LocalDate deceasedDate, UUID archivedByUserId) {
        permissionService.requireAccess(ModuleCode.PREG, PermissionLevel.MANAGE);
        Patient patient = patientRepository.findById(patientId).orElseThrow(PatientNotFoundException::new);
        if (patient.isArchived()) {
            throw new PatientAlreadyArchivedException();
        }
        patient.archive(reason, deceasedDate, archivedByUserId, clock.instant());
        patientRepository.save(patient);

        // null/null for before/after — same JSONB-column reasoning as
        // update()'s own why-note above; the reason/date/actor already live
        // on the patient row itself (getArchivedReason() etc.), no separate
        // history table needed the way field-level edits get one.
        auditLogService.append(archivedByUserId, null, "PATIENT_ARCHIVED", "Patient", patient.getId().toString(),
                null, null);

        return patient;
    }

    public List<PatientFieldHistory> getFieldHistory(UUID patientId) {
        permissionService.requireAccess(ModuleCode.PREG, PermissionLevel.VIEW);
        if (!patientRepository.existsById(patientId)) {
            throw new PatientNotFoundException();
        }
        return fieldHistoryRepository.findByPatientIdOrderByChangedAtDesc(patientId);
    }

    // Null and "" are treated as the same "nothing here" value — an
    // optional field going from null to "" (or vice versa) because of how
    // an empty form field round-trips isn't a real change worth a history
    // row and a forced reason.
    private void diff(List<PatientFieldHistory> changes, UUID patientId, String field, String oldVal, String newVal,
            String reason, UUID userId) {
        String normalizedOld = oldVal == null ? "" : oldVal;
        String normalizedNew = newVal == null ? "" : newVal;
        if (normalizedOld.equals(normalizedNew)) {
            return;
        }
        changes.add(new PatientFieldHistory(patientId, field, oldVal, newVal, reason, userId, clock.instant()));
    }

    private static String asString(LocalDate date) {
        return date == null ? null : date.toString();
    }

    // PREG-US-008: "matching results are returned within 3 seconds ...
    // offers registration path on no-match" — the second half is a
    // frontend concern (an empty result set is enough for the UI to show
    // that path), nothing this method needs to special-case.
    public List<Patient> search(String query) {
        permissionService.requireAccess(ModuleCode.PREG, PermissionLevel.VIEW);
        String trimmed = query == null ? "" : query.trim();
        if (trimmed.isEmpty()) {
            return List.of();
        }
        return patientRepository.search(trimmed, parseSearchDate(trimmed));
    }

    // A search typed as a date of birth: 1980-01-01, 01/01/1980 or 01-01-1980.
    static LocalDate parseSearchDate(String text) {
        for (java.time.format.DateTimeFormatter format : List.of(java.time.format.DateTimeFormatter.ISO_LOCAL_DATE,
                java.time.format.DateTimeFormatter.ofPattern("dd/MM/uuuu"),
                java.time.format.DateTimeFormatter.ofPattern("dd-MM-uuuu"))) {
            try {
                return LocalDate.parse(text, format);
            } catch (DateTimeParseException ignored) {
                // not this format
            }
        }
        return null;
    }

    // The default landing view for PatientSearchPage — the full roster,
    // paged, sorted, and optionally filtered, before anyone has typed a
    // search query. size is clamped the same way a page param would be
    // validated at any other paged endpoint; there's no @Max on the request
    // DTO here since this takes plain @RequestParams, not a validated body.
    // Every filter/sort param here comes in as a raw, untrusted string
    // straight off the query string — every one of them is parsed
    // defensively below and falls back to "no filter" / the default sort
    // rather than erroring, so a stale or hand-edited URL degrades instead
    // of 400ing. createdFrom/createdTo are plain "yyyy-MM-dd" calendar
    // dates (a date-picker's own value, not a timestamp) — interpreted as
    // UTC day boundaries rather than the server's local zone, so the
    // filter behaves the same regardless of what machine the API happens
    // to be deployed on.
    public Page<Patient> list(int page, int size, String sortBy, String sortDir, String gender, String medicalAid,
            String mpiNumber, String citizenship, String createdFrom, String createdTo) {
        permissionService.requireAccess(ModuleCode.PREG, PermissionLevel.VIEW);
        int safePage = Math.max(page, 0);
        int safeSize = Math.min(Math.max(size, 1), 100);
        Pageable pageable = PageRequest.of(safePage, safeSize, buildSort(sortBy, sortDir));
        return patientRepository.findFiltered(parseGender(gender), parseYesNo(medicalAid), parseMpi(mpiNumber),
                parseCitizenship(citizenship), parseDayStart(createdFrom), parseDayEnd(createdTo), pageable);
    }

    // "Youngest first" (age ascending) is the more recent date of birth —
    // the opposite of what a plain ascending sort on dateOfBirth would give,
    // so this is the one sort key where the human-facing direction and the
    // column's own natural ordering point opposite ways.
    private static Sort buildSort(String sortBy, String sortDir) {
        boolean descending = "desc".equalsIgnoreCase(sortDir);
        Sort.Direction direction = descending ? Sort.Direction.DESC : Sort.Direction.ASC;
        String key = sortBy == null ? "" : sortBy;
        return switch (key) {
            case "age" -> Sort.by(descending ? Sort.Direction.ASC : Sort.Direction.DESC, "dateOfBirth");
            case "registered" -> Sort.by(direction, "createdAt");
            case "mpi" -> Sort.by(direction, "mpiNumber");
            default -> Sort.by(direction, "lastName", "firstName");
        };
    }

    private static Gender parseGender(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return Gender.valueOf(raw.trim().toUpperCase());
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static Boolean parseYesNo(String raw) {
        if (raw == null) {
            return null;
        }
        return switch (raw.trim().toLowerCase()) {
            case "yes", "true" -> Boolean.TRUE;
            case "no", "false" -> Boolean.FALSE;
            default -> null;
        };
    }

    // Returns "" rather than null for "no filter" — deliberately, unlike
    // every other parseX() here — see findFiltered()'s own why-note on why
    // a bound NULL specifically breaks this one query branch.
    private static String parseMpi(String raw) {
        return raw == null ? "" : raw.trim();
    }

    private static CitizenshipStatus parseCitizenship(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return CitizenshipStatus.valueOf(raw.trim().toUpperCase());
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    // findFiltered()'s createdAt range is always bounded — a null Instant
    // bound into a bare "? IS NULL" check (no other typed context in that
    // position) makes Postgres unable to determine that parameter's type,
    // a sibling of parseMpi()'s own bytea issue. These sentinels stand in
    // for "no bound" instead: 1970-01-01 predates any real patient's
    // createdAt, and 9999-12-31 is deliberately short of Instant.MAX (year
    // ~1e9) — timestamptz's own range ends at 294276 AD, and a value past
    // that overflows the JDBC driver's binary encoding of it.
    private static final Instant NO_LOWER_BOUND = Instant.EPOCH;
    private static final Instant NO_UPPER_BOUND = Instant.parse("9999-12-31T23:59:59.999999999Z");

    private static Instant parseDayStart(String raw) {
        LocalDate date = parseDate(raw);
        return date == null ? NO_LOWER_BOUND : date.atStartOfDay(ZoneOffset.UTC).toInstant();
    }

    private static Instant parseDayEnd(String raw) {
        LocalDate date = parseDate(raw);
        return date == null ? NO_UPPER_BOUND : date.atTime(LocalTime.MAX).atZone(ZoneOffset.UTC).toInstant();
    }

    private static LocalDate parseDate(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return LocalDate.parse(raw.trim());
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    public record RegisterPatientCommand(String firstName, String lastName, String idNumber, String address,
            String contactNumber, String email, String medicalAidProvider,
            String medicalAidNumber, String passportNumber, LocalDate passportExpiry) {
    }

    // No idNumber/dateOfBirth/gender/citizenshipStatus/mpiNumber here at
    // all — Patient's own why-note on why none of them has a setter to
    // call. reason is required unconditionally (PatientFieldHistory's own
    // why-note on why this doesn't try to classify "clinically
    // significant" fields).
    // Reception's own edit (PREG:MANAGE, any staff member allowed to register
    // patients): how to reach the patient and their medical aid change often,
    // e.g. when a patient arrives from another clinic. Names, passport and
    // everything read from the ID number stay with update() above, an
    // administrator's edit. Same reason-required change history either way.
    public record ContactDetailsCommand(String address, String contactNumber, String email,
                                        String medicalAidProvider, String medicalAidNumber, String reason) {
    }

    @Transactional
    public Patient updateContactDetails(UUID patientId, ContactDetailsCommand cmd, UUID updatedByUserId) {
        Patient patient = patientRepository.findById(patientId).orElseThrow(PatientNotFoundException::new);
        return update(patientId, new UpdatePatientCommand(patient.getFirstName(), patient.getLastName(), cmd.address(),
                cmd.contactNumber(), cmd.email(), cmd.medicalAidProvider(), cmd.medicalAidNumber(),
                patient.getPassportNumber(), patient.getPassportExpiry(), cmd.reason()), updatedByUserId);
    }

    public record UpdatePatientCommand(String firstName, String lastName, String address, String contactNumber,
            String email, String medicalAidProvider, String medicalAidNumber,
            String passportNumber, LocalDate passportExpiry, String reason) {
    }
}

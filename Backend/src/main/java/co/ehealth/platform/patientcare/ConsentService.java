package co.ehealth.platform.patientcare;

import co.ehealth.platform.core.audit.AuditDetails;
import co.ehealth.platform.core.audit.AuditLogService;
import co.ehealth.platform.core.security.CurrentStaff;
import co.ehealth.platform.facility.Facility;
import co.ehealth.platform.facility.FacilityNotFoundException;
import co.ehealth.platform.facility.FacilityRepository;
import co.ehealth.platform.core.tenant.ModuleCode;
import co.ehealth.platform.identity.PermissionLevel;
import co.ehealth.platform.identity.ClinicalRoles;
import co.ehealth.platform.identity.PermissionService;
import co.ehealth.platform.identity.User;
import co.ehealth.platform.identity.UserRepository;
import co.ehealth.platform.patient.Patient;
import co.ehealth.platform.patient.PatientService;
import co.ehealth.platform.patientcare.ConsentForm.Acknowledgement;
import co.ehealth.platform.patientcare.ConsentForm.Decision;
import co.ehealth.platform.patientcare.ConsentForm.Signer;
import co.ehealth.platform.patientcare.ConsentSignatureStorage.Party;
import co.ehealth.platform.visit.Visit;
import co.ehealth.platform.visit.VisitNotFoundException;
import co.ehealth.platform.visit.VisitRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.Clock;
import java.time.LocalDate;
import java.time.Period;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

// Patient Care -> Consent form: the patient (or their parent/guardian) and the
// health worker sign a consent to, or a refusal of, a procedure. Each signed
// form belongs to the visit it was signed on and so to the patient's record.
@Service
public class ConsentService {

    // Below this age a parent or guardian signs for the patient (Children's
    // Act: a child of 12 may consent to their own medical treatment).
    static final int AGE_OF_OWN_CONSENT = 12;

    private final ConsentFormRepository consentRepository;
    private final ConsentSignatureStorage signatureStorage;
    private final VisitRepository visitRepository;
    private final PatientService patientService;
    private final UserRepository userRepository;
    private final FacilityRepository facilityRepository;
    private final AuditLogService auditLogService;
    private final PermissionService permissionService;
    private final Clock clock;

    public ConsentService(ConsentFormRepository consentRepository, ConsentSignatureStorage signatureStorage,
                          VisitRepository visitRepository, PatientService patientService,
                          UserRepository userRepository, FacilityRepository facilityRepository,
                          AuditLogService auditLogService, PermissionService permissionService, Clock clock) {
        this.facilityRepository = facilityRepository;
        this.consentRepository = consentRepository;
        this.signatureStorage = signatureStorage;
        this.visitRepository = visitRepository;
        this.patientService = patientService;
        this.userRepository = userRepository;
        this.auditLogService = auditLogService;
        this.permissionService = permissionService;
        this.clock = clock;
    }

    public record SignCommand(UUID visitId, Decision decision, String procedure, Signer signedBy, String guardianName,
                              List<Acknowledgement> acknowledgements, byte[] clientSignature,
                              byte[] healthWorkerSignature) {
    }

    public record ConsentView(ConsentForm form, String visitNumber, String healthWorkerName) {
    }

    // The signed-in clinician is the health worker who signs.
    @Transactional
    public ConsentView sign(SignCommand cmd, UUID staffUserId) {
        permissionService.requireAccess(ModuleCode.RECQ, PermissionLevel.MANAGE);
        permissionService.requireAnyRole(ClinicalRoles.NAMES, ClinicalRoles.DENIED_MESSAGE);
        Visit visit = visitRepository.findById(cmd.visitId()).orElseThrow(VisitNotFoundException::new);
        Patient patient = patientService.get(visit.getPatientId());

        if (cmd.decision() == null) {
            throw new InvalidPatientCareException("Say whether the patient consents to the procedure.");
        }
        String procedure = StringUtils.hasText(cmd.procedure()) ? cmd.procedure().trim() : null;
        if (procedure == null) {
            throw new InvalidPatientCareException("Enter the test, treatment or procedure.");
        }
        if (procedure.length() > 500) {
            throw new InvalidPatientCareException("The procedure can be at most 500 characters.");
        }
        if (cmd.signedBy() == null) {
            throw new InvalidPatientCareException("Say who is signing: the patient or a parent/guardian.");
        }
        int age = Period.between(patient.getDateOfBirth(), LocalDate.now(clock)).getYears();
        if (cmd.signedBy() == Signer.PATIENT && age < AGE_OF_OWN_CONSENT) {
            throw new InvalidPatientCareException("A parent or guardian signs for a patient under "
                    + AGE_OF_OWN_CONSENT + ".");
        }
        String guardianName = null;
        if (cmd.signedBy() == Signer.GUARDIAN) {
            if (!StringUtils.hasText(cmd.guardianName())) {
                throw new InvalidPatientCareException("Enter the parent or guardian's name.");
            }
            guardianName = cmd.guardianName().trim();
            if (guardianName.length() > 200) {
                throw new InvalidPatientCareException("The parent or guardian's name can be at most 200 characters.");
            }
        }
        if (!ConsentSignatureStorage.isSignatureImage(cmd.clientSignature())) {
            throw new InvalidPatientCareException(cmd.signedBy() == Signer.GUARDIAN
                    ? "The parent or guardian must sign." : "The patient must sign.");
        }
        if (!ConsentSignatureStorage.isSignatureImage(cmd.healthWorkerSignature())) {
            throw new InvalidPatientCareException("The health worker must sign.");
        }
        // Only a refusal carries acknowledgements.
        List<Acknowledgement> acknowledgements = cmd.decision() == Decision.REFUSAL && cmd.acknowledgements() != null
                ? cmd.acknowledgements().stream().distinct().sorted().toList() : List.of();

        Facility clinic = facilityRepository.findById(visit.getFacilityId()).orElseThrow(FacilityNotFoundException::new);
        LocalDate signedOn = LocalDate.ofInstant(clock.instant(), ZoneId.of(clinic.getTimezone()));
        String statement = ConsentWording.statement(cmd.decision(), cmd.signedBy(),
                patient.getFirstName() + " " + patient.getLastName(), guardianName, procedure, clinic.getName(), signedOn);

        ConsentForm form = consentRepository.save(new ConsentForm(visit.getId(), patient.getId(), visit.getFacilityId(),
                cmd.decision(), procedure, cmd.signedBy(), guardianName, acknowledgements, statement, staffUserId,
                clock.instant()));
        // After the row, in the same transaction: a failed upload undoes the form.
        signatureStorage.store(form.getId(), Party.CLIENT, cmd.clientSignature());
        signatureStorage.store(form.getId(), Party.HEALTH_WORKER, cmd.healthWorkerSignature());
        auditLogService.append(staffUserId, visit.getFacilityId(), "CONSENT_FORM_SIGNED", "ConsentForm",
                form.getId().toString(), null, AuditDetails.of("visitNumber", visit.getVisitNumber(),
                        "decision", form.getDecision().name(), "procedure", procedure,
                        "signedBy", form.getSignedBy().name()));
        return views(List.of(form)).get(0);
    }

    // Every form the patient has signed, newest first; the page shows this
    // visit's and the earlier ones apart.
    @Transactional(readOnly = true)
    public List<ConsentView> listForPatient(UUID patientId) {
        permissionService.requireAccess(ModuleCode.RECQ, PermissionLevel.VIEW);
        return views(consentRepository.findByPatientIdOrderBySignedAtDesc(patientId));
    }

    @Transactional
    public byte[] signature(UUID consentFormId, Party party) {
        permissionService.requireAccess(ModuleCode.RECQ, PermissionLevel.VIEW);
        ConsentForm form = consentRepository.findById(consentFormId).orElseThrow(ConsentFormNotFoundException::new);
        byte[] signature = signatureStorage.load(form.getId(), party);
        auditLogService.append(CurrentStaff.userId(), form.getFacilityId(), "CONSENT_SIGNATURE_VIEWED", "ConsentForm",
                form.getId().toString(), null, AuditDetails.of("patient", form.getPatientId().toString(),
                        "signature", party.name()));
        return signature;
    }

    private List<ConsentView> views(List<ConsentForm> forms) {
        Set<UUID> userIds = forms.stream().map(ConsentForm::getHealthWorkerUserId).collect(Collectors.toSet());
        Map<UUID, String> names = userRepository.findAllById(userIds).stream()
                .collect(Collectors.toMap(User::getId, u -> u.getFirstName() + " " + u.getLastName()));
        Map<UUID, String> visitNumbers = visitRepository
                .findAllById(forms.stream().map(ConsentForm::getVisitId).collect(Collectors.toSet())).stream()
                .filter(v -> v.getVisitNumber() != null)
                .collect(Collectors.toMap(Visit::getId, Visit::getVisitNumber));
        return forms.stream().map(f -> new ConsentView(f, visitNumbers.get(f.getVisitId()),
                names.get(f.getHealthWorkerUserId()))).toList();
    }
}

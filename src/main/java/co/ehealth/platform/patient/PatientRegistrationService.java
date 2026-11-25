package co.ehealth.platform.patient;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

// Patient Registration -> Add New Patient: the core record (PatientService)
// and the details registration captures on top of it (PatientProfileService)
// saved in one transaction, so a refused detail (e.g. a file number already
// used at the clinic) leaves no half-registered patient behind.
@Service
public class PatientRegistrationService {

    private final PatientService patientService;
    private final PatientProfileService profileService;
    private final PatientDependantService dependantService;
    private final PatientClinicService clinicService;

    public PatientRegistrationService(PatientService patientService, PatientProfileService profileService,
                                      PatientDependantService dependantService, PatientClinicService clinicService) {
        this.patientService = patientService;
        this.profileService = profileService;
        this.dependantService = dependantService;
        this.clinicService = clinicService;
    }

    // facilityId is the clinic registering the patient (and the one the file
    // number belongs to); every part of this is optional.
    public record RegistrationDetails(UUID facilityId, String fileNumber, PatientProfileDetails profile,
                                      List<PatientProfileService.NextOfKinInput> nextOfKin,
                                      List<PatientDependantService.DependantInput> dependants) {
        public static RegistrationDetails none() {
            return new RegistrationDetails(null, null, null, List.of(), List.of());
        }
    }

    @Transactional
    public Patient register(PatientService.RegisterPatientCommand command, RegistrationDetails details,
                            UUID registeredByUserId) {
        return register(command, PatientService.PatientIdentity.southAfrican(), details, registeredByUserId);
    }

    @Transactional
    public Patient register(PatientService.RegisterPatientCommand command, PatientService.PatientIdentity identity,
                            RegistrationDetails details, UUID registeredByUserId) {
        Patient patient = patientService.register(command, identity, registeredByUserId);
        RegistrationDetails d = details == null ? RegistrationDetails.none() : details;
        clinicService.registerAt(patient.getId(), d.facilityId(), d.fileNumber(), registeredByUserId);
        profileService.createAtRegistration(patient.getId(), d.profile(), d.nextOfKin(), registeredByUserId);
        dependantService.createAtRegistration(patient.getId(), d.dependants(), registeredByUserId);
        return patient;
    }
}

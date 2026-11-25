package co.ehealth.platform.patient;

import co.ehealth.platform.core.security.AuthenticatedPrincipal;
import co.ehealth.platform.identity.Gender;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

// Patient Registration's details beyond the core record (V62) and the Add New
// Patient page's own lookups. Same gating as PatientController: any signed-in
// staff member, with PREG:VIEW / PREG:MANAGE checked in PatientProfileService.
@RestController
public class PatientProfileController {

    private final PatientProfileService profileService;

    public PatientProfileController(PatientProfileService profileService) {
        this.profileService = profileService;
    }

    // Medical aids already given for patients here, most used first: the form
    // suggests them, so one typed in for a patient is offered to the next.
    @GetMapping("/api/v1/patients/medical-aid-providers")
    public ResponseEntity<Map<String, Object>> medicalAidProviders() {
        return ResponseEntity.ok(Map.of("items", profileService.medicalAidProviders()));
    }

    // The Add New Patient form's live warnings while it is filled in.
    @GetMapping("/api/v1/patients/registration-check")
    public ResponseEntity<RegistrationCheckResponse> registrationCheck(
            @RequestParam(required = false) String idNumber, @RequestParam(required = false) UUID facilityId,
            @RequestParam(required = false) String fileNumber, @RequestParam(required = false) String contactNumber,
            @RequestParam(required = false) String passportNumber, @RequestParam(required = false) String asylumNumber) {
        return ResponseEntity.ok(RegistrationCheckResponse.from(
                profileService.check(idNumber, facilityId, fileNumber, contactNumber, passportNumber, asylumNumber)));
    }

    @GetMapping("/api/v1/patients/{id}/profile")
    public ResponseEntity<ProfileResponse> get(@PathVariable UUID id) {
        return ResponseEntity.ok(ProfileResponse.from(profileService.get(id)));
    }

    @PutMapping("/api/v1/patients/{id}/profile")
    public ResponseEntity<ProfileResponse> update(@PathVariable UUID id, @Valid @RequestBody UpdateProfileRequest request,
                                                  @AuthenticationPrincipal AuthenticatedPrincipal staff) {
        return ResponseEntity.ok(ProfileResponse.from(
                profileService.update(id, request.profile().toDetails(), request.reason(), staff.userId())));
    }

    @PostMapping("/api/v1/patients/{id}/next-of-kin")
    public ResponseEntity<NextOfKinResponse> addNextOfKin(@PathVariable UUID id, @Valid @RequestBody NextOfKinRequest request,
                                                          @AuthenticationPrincipal AuthenticatedPrincipal staff) {
        return ResponseEntity.status(HttpStatus.CREATED).body(
                NextOfKinResponse.from(profileService.addNextOfKin(id, request.toInput(), staff.userId())));
    }

    @DeleteMapping("/api/v1/patients/{id}/next-of-kin/{nextOfKinId}")
    public ResponseEntity<Void> removeNextOfKin(@PathVariable UUID id, @PathVariable UUID nextOfKinId,
                                                @AuthenticationPrincipal AuthenticatedPrincipal staff) {
        profileService.removeNextOfKin(id, nextOfKinId, staff.userId());
        return ResponseEntity.noContent().build();
    }

    // ---- Requests ---------------------------------------------------------------

    public record ProfileRequest(PersonTitle title, MaritalStatus maritalStatus, @Size(max = 30) String homeLanguage,
                                 @Size(max = 40) String religion, PopulationGroup populationGroup,
                                 @Size(max = 2) String citizenshipCountry,
                                 @Size(max = 20) String alternativeContactNumber, @Size(max = 100) String suburb,
                                 @Size(max = 100) String city, Province province, @Size(max = 10) String postalCode,
                                 @Size(max = 20) String ward, EmploymentStatus employmentStatus,
                                 @Size(max = 150) String employerName, @Size(max = 100) String occupation,
                                 @Size(max = 20) String workContactNumber, @Size(max = 300) String workAddress,
                                 @Size(max = 150) String employerEmail, @Size(max = 2) String employerCountry,
                                 @Size(max = 60) String employerProvince, @Size(max = 100) String employerCity,
                                 @Size(max = 100) String employerSuburb, @Size(max = 10) String employerPostalCode,
                                 GenderIdentity genderIdentity, @Size(max = 20) String hprsNumber) {
        PatientProfileDetails toDetails() {
            return new PatientProfileDetails(title, maritalStatus, homeLanguage, religion, populationGroup,
                    citizenshipCountry, alternativeContactNumber, suburb, city, province, postalCode, ward,
                    employmentStatus, employerName, occupation, workContactNumber, workAddress, employerEmail,
                    employerCountry, employerProvince, employerCity, employerSuburb, employerPostalCode,
                    genderIdentity, hprsNumber);
        }
    }

    public record UpdateProfileRequest(@NotNull @Valid ProfileRequest profile, @Size(max = 500) String reason) {
    }

    public record NextOfKinRequest(@NotBlank @Size(max = 100) String firstName, @NotBlank @Size(max = 100) String lastName,
                                   @NotNull NextOfKinRelationship relationship,
                                   @NotBlank @Size(max = 20) String contactNumber, @Size(max = 300) String address) {
        PatientProfileService.NextOfKinInput toInput() {
            return new PatientProfileService.NextOfKinInput(firstName, lastName, relationship, contactNumber, address);
        }
    }

    // ---- Responses --------------------------------------------------------------

    public record NextOfKinResponse(UUID id, String firstName, String lastName, NextOfKinRelationship relationship,
                                    String contactNumber, String address, Instant createdAt) {
        static NextOfKinResponse from(PatientNextOfKin k) {
            return new NextOfKinResponse(k.getId(), k.getFirstName(), k.getLastName(), k.getRelationship(),
                    k.getContactNumber(), k.getAddress(), k.getCreatedAt());
        }
    }

    public record ProfileResponse(PatientProfileDetails profile, List<NextOfKinResponse> nextOfKin) {
        static ProfileResponse from(PatientProfileService.ProfileView view) {
            return new ProfileResponse(view.details(),
                    view.nextOfKin().stream().map(NextOfKinResponse::from).toList());
        }
    }

    // Just enough to recognise someone, for the live warnings and search list.
    public record PatientBrief(UUID id, String mpiNumber, String firstName, String lastName, String idNumber,
                               LocalDate dateOfBirth, Gender gender, String contactNumber, String passportNumber,
                               String asylumNumber, CitizenshipStatus citizenshipStatus, boolean archived) {
        static PatientBrief from(Patient p) {
            return p == null ? null : new PatientBrief(p.getId(), p.getMpiNumber(), p.getFirstName(), p.getLastName(),
                    p.getIdNumber(), p.getDateOfBirth(), p.getGender(), p.getContactNumber(), p.getPassportNumber(),
                    p.getAsylumNumber(), p.getCitizenshipStatus(), p.isArchived());
        }
    }

    public record RegistrationCheckResponse(PatientBrief idNumberRegisteredTo, PatientBrief fileNumberUsedBy,
                                            List<PatientBrief> contactNumberUsedBy,
                                            PatientBrief passportNumberRegisteredTo,
                                            PatientBrief asylumNumberRegisteredTo) {
        static RegistrationCheckResponse from(PatientProfileService.RegistrationCheck check) {
            return new RegistrationCheckResponse(PatientBrief.from(check.idNumberRegisteredTo()),
                    PatientBrief.from(check.fileNumberUsedBy()),
                    check.contactNumberUsedBy().stream().map(PatientBrief::from).toList(),
                    PatientBrief.from(check.passportNumberRegisteredTo()),
                    PatientBrief.from(check.asylumNumberRegisteredTo()));
        }
    }

    // A patient a search or lookup found: who they are, where they were
    // registered and every clinic they attend (with its file number).
    public record SearchHitResponse(PatientBrief patient, PatientClinicController.ClinicResponse registeredAt,
                                    List<PatientClinicController.ClinicResponse> clinics) {
        static SearchHitResponse from(PatientClinicService.PatientWithClinics hit) {
            return new SearchHitResponse(PatientBrief.from(hit.patient()),
                    hit.registeredAt() == null ? null : PatientClinicController.ClinicResponse.from(hit.registeredAt()),
                    hit.clinics().stream().map(PatientClinicController.ClinicResponse::from).toList());
        }
    }
}

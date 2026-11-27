package co.ehealth.platform.visit;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.UUID;

// PREG-US-019's "Visit entity" — "Entry point to all clinical workflow"
// per the FRS data model. No status field: the only thing that currently
// happens to a visit in this slice is being created and immediately handed
// off to the queue (VisitService.createVisit()'s own why-note) — nothing
// yet transitions it to any other state, so a status column would be
// unused dead weight until a later slice (consultation, visit completion)
// actually needs one.
@Entity
@Table(name = "visits")
public class Visit {

    @Id
    @GeneratedValue
    private UUID id;

    @Column(name = "patient_id", nullable = false)
    private UUID patientId;

    @Column(name = "facility_id", nullable = false)
    private UUID facilityId;

    @Enumerated(EnumType.STRING)
    @Column(name = "visit_type", nullable = false, length = 30)
    private VisitType visitType;

    // The stream's code (ServiceStream, Settings -> Streams).
    @Column(name = "service_stream", nullable = false, length = 30)
    private String serviceStream;

    // What Add New Visit asks (V70); null on visits opened other ways, except
    // the patient category, which every visit records.
    @Column(name = "sub_stream_id")
    private UUID subStreamId;

    @Enumerated(EnumType.STRING)
    @Column(name = "referred_by", length = 40)
    private ReferralSource referredBy;

    @Enumerated(EnumType.STRING)
    @Column(name = "first_stop", length = 20)
    private FirstStop firstStop;

    @Enumerated(EnumType.STRING)
    @Column(name = "patient_category", length = 20)
    private PatientCategory patientCategory;

    // The consultation room a patient going straight to consultation was
    // given (V72); null when they go to the vitals room first.
    @Column(name = "consultation_room_id")
    private UUID consultationRoomId;

    // VST261117-03 (V71): set once, before the visit is saved. A transfer's
    // second leg keeps the number of the visit it continues.
    @Column(name = "visit_number", nullable = false, length = 20, updatable = false)
    private String visitNumber;

    @Column(name = "visit_datetime", nullable = false)
    private Instant visitDateTime;

    @Column(name = "created_by_user_id")
    private UUID createdByUserId;

    // Set once, at construction, same as every other field here — never
    // retrofits Visit.facilityId into something mutable. Only non-null for
    // the destination-side visit QueueService.transferToken() creates; it
    // links back to the visit it replaced so a patient's path across
    // facilities stays traceable.
    @Column(name = "transferred_from_visit_id")
    private UUID transferredFromVisitId;

    // The clinician seeing the patient, chosen on Patient Care (V76).
    @Column(name = "clinician_user_id")
    private UUID clinicianUserId;

    @Column(name = "sms_mobile_number", length = 16)
    private String smsMobileNumber;

    @Enumerated(EnumType.STRING)
    @Column(name = "sms_status", length = 24)
    private VisitSmsStatus smsStatus;

    @Column(name = "sms_attempted_at")
    private Instant smsAttemptedAt;

    public void recordSms(String mobileNumber, VisitSmsStatus status, Instant attemptedAt) {
        this.smsMobileNumber = mobileNumber;
        this.smsStatus = status;
        this.smsAttemptedAt = attemptedAt;
    }

    public String getSmsMobileNumber() { return smsMobileNumber; }
    public VisitSmsStatus getSmsStatus() { return smsStatus; }
    public Instant getSmsAttemptedAt() { return smsAttemptedAt; }

    protected Visit() {
    }

    // The visit's details beyond its type and stream.
    public record Details(UUID subStreamId, ReferralSource referredBy, FirstStop firstStop,
                          PatientCategory patientCategory, UUID consultationRoomId) {
        public static Details none() {
            return new Details(null, null, null, null, null);
        }

        public static Details category(PatientCategory patientCategory) {
            return new Details(null, null, null, patientCategory, null);
        }
    }

    public Visit(UUID patientId, UUID facilityId, VisitType visitType, String serviceStream,
                 Instant visitDateTime, UUID createdByUserId) {
        this(patientId, facilityId, visitType, serviceStream, visitDateTime, createdByUserId, null, Details.none());
    }

    public Visit(UUID patientId, UUID facilityId, VisitType visitType, String serviceStream,
                 Instant visitDateTime, UUID createdByUserId, UUID transferredFromVisitId, Details details) {
        this.patientId = patientId;
        this.facilityId = facilityId;
        this.visitType = visitType;
        this.serviceStream = serviceStream;
        this.visitDateTime = visitDateTime;
        this.createdByUserId = createdByUserId;
        this.transferredFromVisitId = transferredFromVisitId;
        this.subStreamId = details.subStreamId();
        this.referredBy = details.referredBy();
        this.firstStop = details.firstStop();
        this.patientCategory = details.patientCategory();
        this.consultationRoomId = details.consultationRoomId();
    }

    public UUID getId() {
        return id;
    }

    public UUID getPatientId() {
        return patientId;
    }

    public UUID getFacilityId() {
        return facilityId;
    }

    public VisitType getVisitType() {
        return visitType;
    }

    public String getServiceStream() {
        return serviceStream;
    }

    // "VST" + the day (YYMMDD) + the day's sequence: VST261117-03.
    public static String number(LocalDate day, int sequence) {
        return "VST" + day.format(DateTimeFormatter.ofPattern("yyMMdd")) + "-" + String.format("%02d", sequence);
    }

    public void assignNumber(String visitNumber) {
        if (this.visitNumber != null) {
            throw new IllegalStateException("Visit " + this.visitNumber + " already has a number");
        }
        this.visitNumber = visitNumber;
    }

    public String getVisitNumber() {
        return visitNumber;
    }

    // Whether Add New Visit's stream allocation (vital location, sub-stream,
    // referral) has been recorded. A visit the manual token desk opened has
    // only its stream and reason until reception records the rest.
    public boolean hasAllocation() {
        return firstStop != null;
    }

    // Add New Visit for a patient already holding a ticket from the desk: the
    // allocation is recorded on the visit the desk opened. Reception may put it
    // in another stream than the desk did (the patient is then given a ticket
    // in that stream: QueueService.changeStream()).
    public void recordAllocation(VisitType visitType, String serviceStream, Details details) {
        if (hasAllocation()) {
            throw new IllegalStateException("Visit " + visitNumber + " already has its allocation");
        }
        this.visitType = visitType;
        this.serviceStream = serviceStream;
        this.subStreamId = details.subStreamId();
        this.referredBy = details.referredBy();
        this.firstStop = details.firstStop();
        this.patientCategory = details.patientCategory();
        this.consultationRoomId = details.consultationRoomId();
    }

    // Patient Care: the clinician seeing the patient on this visit (null clears it).
    public void assignClinician(UUID clinicianUserId) {
        this.clinicianUserId = clinicianUserId;
    }

    public UUID getClinicianUserId() {
        return clinicianUserId;
    }

    public Details details() {
        return new Details(subStreamId, referredBy, firstStop, patientCategory, consultationRoomId);
    }

    public UUID getConsultationRoomId() {
        return consultationRoomId;
    }

    // The consultation room the patient goes to: given at Add New Visit
    // (straight to consultation) or when the vitals room sends them on.
    public void assignConsultationRoom(UUID consultationRoomId) {
        this.consultationRoomId = consultationRoomId;
    }

    public UUID getSubStreamId() {
        return subStreamId;
    }

    public ReferralSource getReferredBy() {
        return referredBy;
    }

    public FirstStop getFirstStop() {
        return firstStop;
    }

    public PatientCategory getPatientCategory() {
        return patientCategory;
    }

    public Instant getVisitDateTime() {
        return visitDateTime;
    }

    public UUID getCreatedByUserId() {
        return createdByUserId;
    }

    public UUID getTransferredFromVisitId() {
        return transferredFromVisitId;
    }
}

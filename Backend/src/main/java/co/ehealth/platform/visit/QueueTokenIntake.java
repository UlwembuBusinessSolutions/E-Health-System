package co.ehealth.platform.visit;

import co.ehealth.platform.identity.Gender;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

// What reception captured at the manual token desk for one token: the reason
// for the visit, the walk-in's own details when they aren't registered yet,
// and whether their token was texted to them. One row per token issued from
// the desk (V61). Write-once apart from the SMS outcome; registering a
// walk-in links the token to a visit and is recorded as a REGISTERED event,
// it doesn't rewrite what was captured here.
@Entity
@Table(name = "queue_token_intakes")
public class QueueTokenIntake {

    @Id
    @Column(name = "token_id")
    private UUID tokenId;

    @Enumerated(EnumType.STRING)
    @Column(name = "visit_reason", nullable = false, length = 30)
    private VisitReason visitReason;

    @Column(name = "walk_in", nullable = false)
    private boolean walkIn;

    @Column(name = "walk_in_first_name", length = 100)
    private String walkInFirstName;

    @Column(name = "walk_in_last_name", length = 100)
    private String walkInLastName;

    @Column(name = "walk_in_id_number", length = 13)
    private String walkInIdNumber;

    @Column(name = "walk_in_date_of_birth")
    private LocalDate walkInDateOfBirth;

    @Enumerated(EnumType.STRING)
    @Column(name = "walk_in_gender", length = 10)
    private Gender walkInGender;

    @Column(name = "sms_mobile_number", length = 16)
    private String smsMobileNumber;

    @Enumerated(EnumType.STRING)
    @Column(name = "sms_status", length = 20)
    private SmsStatus smsStatus;

    @Column(name = "sms_attempted_at")
    private Instant smsAttemptedAt;

    // A walk-in who came only to collect medicine (V62): they register first,
    // then their token moves to the pharmacy.
    @Column(name = "to_pharmacy", nullable = false)
    private boolean toPharmacy;

    protected QueueTokenIntake() {
    }

    private QueueTokenIntake(UUID tokenId, VisitReason visitReason, boolean walkIn) {
        this.tokenId = tokenId;
        this.visitReason = visitReason;
        this.walkIn = walkIn;
    }

    public static QueueTokenIntake forRegisteredPatient(UUID tokenId, VisitReason visitReason) {
        return new QueueTokenIntake(tokenId, visitReason, false);
    }

    public static QueueTokenIntake forWalkIn(UUID tokenId, VisitReason visitReason, String firstName,
                                             String lastName, String idNumber, LocalDate dateOfBirth,
                                             Gender gender, boolean toPharmacy) {
        QueueTokenIntake intake = new QueueTokenIntake(tokenId, visitReason, true);
        intake.walkInFirstName = firstName;
        intake.walkInLastName = lastName;
        intake.walkInIdNumber = idNumber;
        intake.walkInDateOfBirth = dateOfBirth;
        intake.walkInGender = gender;
        intake.toPharmacy = toPharmacy;
        return intake;
    }

    public boolean isToPharmacy() {
        return toPharmacy;
    }

    public void recordSms(String mobileNumber, SmsStatus status, Instant attemptedAt) {
        this.smsMobileNumber = mobileNumber;
        this.smsStatus = status;
        this.smsAttemptedAt = attemptedAt;
    }

    public UUID getTokenId() {
        return tokenId;
    }

    public VisitReason getVisitReason() {
        return visitReason;
    }

    public boolean isWalkIn() {
        return walkIn;
    }

    public String getWalkInFirstName() {
        return walkInFirstName;
    }

    public String getWalkInLastName() {
        return walkInLastName;
    }

    public String getWalkInIdNumber() {
        return walkInIdNumber;
    }

    public LocalDate getWalkInDateOfBirth() {
        return walkInDateOfBirth;
    }

    public Gender getWalkInGender() {
        return walkInGender;
    }

    public String getSmsMobileNumber() {
        return smsMobileNumber;
    }

    public SmsStatus getSmsStatus() {
        return smsStatus;
    }

    public Instant getSmsAttemptedAt() {
        return smsAttemptedAt;
    }
}

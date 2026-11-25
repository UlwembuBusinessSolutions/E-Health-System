package co.ehealth.platform.patientcare;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.UUID;

public interface ClinicalFormEntryRepository extends JpaRepository<ClinicalFormEntry, UUID> {

    // The patient's current answers: the newest entry of each form.
    @Query(value = "select distinct on (form_code) * from clinical_form_entries where patient_id = :patientId "
            + "order by form_code, recorded_at desc", nativeQuery = true)
    List<ClinicalFormEntry> findLatestPerForm(@Param("patientId") UUID patientId);

    // Every saved version of one form, newest first.
    List<ClinicalFormEntry> findByPatientIdAndFormCodeOrderByRecordedAtDesc(UUID patientId, String formCode);
}

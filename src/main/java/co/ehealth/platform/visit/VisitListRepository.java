package co.ehealth.platform.visit;

import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

// Patient Registration -> Patients' Visits: one row per visit (visit number)
// opened at a clinic in a date range, with where that visit has got to. A
// visit's transfer legs (e.g. to the pharmacy) share its visit number, so its
// consultation, prescriptions, vitals and latest ticket are read across the
// whole journey.
//
// status, latest stage first: DISPENSED / PARTLY_DISPENSED / OUT_OF_STOCK /
// PRESCRIBED (prescriptions), CONSULTED (signed) / IN_CONSULTATION (draft),
// CANCELLED (ticket cancelled before consultation), VITALS_TAKEN, and the
// ticket's own CALLED / MISSED / COMPLETED / WAITING.
public interface VisitListRepository extends Repository<Visit, UUID> {

    String ROWS = "WITH j AS ("
            + " SELECT v.id, v.visit_number, v.facility_id, v.patient_id, v.visit_datetime, v.service_stream"
            + " FROM visits v"
            + " WHERE v.transferred_from_visit_id IS NULL AND v.facility_id = :facilityId"
            + " AND v.visit_datetime >= :fromTs AND v.visit_datetime < :toTs"
            + "), r AS ("
            + " SELECT j.id AS visit_id, j.visit_number, j.visit_datetime, j.service_stream, j.patient_id,"
            + " p.mpi_number, p.first_name, p.last_name,"
            + " c.consult_status, c.consulted_at, c.consulted_by, c.consulted_by_name,"
            + " t.token_code,"
            + " CASE"
            + "  WHEN rx.partly OR (rx.dispensed AND (rx.pending OR rx.out_of_stock)) THEN 'PARTLY_DISPENSED'"
            + "  WHEN rx.dispensed THEN 'DISPENSED'"
            + "  WHEN rx.out_of_stock THEN 'OUT_OF_STOCK'"
            + "  WHEN rx.pending THEN 'PRESCRIBED'"
            + "  WHEN c.consult_status = 'SIGNED' THEN 'CONSULTED'"
            + "  WHEN c.consult_status = 'DRAFT' THEN 'IN_CONSULTATION'"
            + "  WHEN t.token_status = 'CANCELLED' THEN 'CANCELLED'"
            + "  WHEN EXISTS (SELECT 1 FROM triage_assessments ta JOIN visits lv ON lv.id = ta.visit_id"
            + "   WHERE lv.visit_number = j.visit_number AND ta.status = 'ACTIVE') THEN 'VITALS_TAKEN'"
            + "  WHEN t.token_status = 'CALLED' THEN 'CALLED'"
            + "  WHEN t.token_status = 'MISSED' THEN 'MISSED'"
            + "  WHEN t.token_status = 'COMPLETED' THEN 'COMPLETED'"
            + "  ELSE 'WAITING' END AS status"
            + " FROM j JOIN patients p ON p.id = j.patient_id"
            + " LEFT JOIN LATERAL ("
            + "  SELECT co.status AS consult_status, COALESCE(co.signed_at, co.created_at) AS consulted_at,"
            + "  COALESCE(co.signed_by_user_id, co.author_user_id) AS consulted_by,"
            + "  CONCAT(u.first_name, ' ', u.last_name) AS consulted_by_name"
            + "  FROM consultations co JOIN visits lv ON lv.id = co.visit_id"
            + "  LEFT JOIN users u ON u.id = COALESCE(co.signed_by_user_id, co.author_user_id)"
            + "  WHERE lv.visit_number = j.visit_number AND co.status IN ('SIGNED', 'DRAFT')"
            + "  ORDER BY CASE co.status WHEN 'SIGNED' THEN 0 ELSE 1 END, COALESCE(co.signed_at, co.created_at) DESC"
            + "  LIMIT 1) c ON TRUE"
            + " LEFT JOIN LATERAL ("
            + "  SELECT COALESCE(bool_or(pr.status = 'DISPENSED'), FALSE) AS dispensed,"
            + "  COALESCE(bool_or(pr.status = 'PARTIALLY_DISPENSED'), FALSE) AS partly,"
            + "  COALESCE(bool_or(pr.status = 'PENDING'), FALSE) AS pending,"
            + "  COALESCE(bool_or(pr.status = 'OUT_OF_STOCK'), FALSE) AS out_of_stock"
            + "  FROM prescriptions pr JOIN visits lv ON lv.id = pr.visit_id WHERE lv.visit_number = j.visit_number"
            + "  ) rx ON TRUE"
            + " LEFT JOIN LATERAL ("
            + "  SELECT qt.status AS token_status, qt.token_prefix || CASE WHEN qt.token_number < 1000"
            + "  THEN lpad(CAST(qt.token_number AS VARCHAR), 3, '0') ELSE CAST(qt.token_number AS VARCHAR) END AS token_code"
            + "  FROM queue_tokens qt JOIN visits lv ON lv.id = qt.visit_id WHERE lv.visit_number = j.visit_number"
            + "  ORDER BY qt.issued_at DESC LIMIT 1) t ON TRUE"
            + " WHERE (CAST(:search AS VARCHAR) IS NULL"
            + "  OR p.mpi_number ILIKE CONCAT('%', CAST(:search AS VARCHAR), '%')"
            + "  OR j.visit_number ILIKE CONCAT('%', CAST(:search AS VARCHAR), '%')"
            + "  OR p.first_name ILIKE CONCAT('%', CAST(:search AS VARCHAR), '%')"
            + "  OR p.last_name ILIKE CONCAT('%', CAST(:search AS VARCHAR), '%')"
            + "  OR CONCAT(p.first_name, ' ', p.last_name) ILIKE CONCAT('%', CAST(:search AS VARCHAR), '%'))"
            + " AND (CAST(:staffId AS UUID) IS NULL OR c.consulted_by = CAST(:staffId AS UUID))"
            + ") ";

    @Query(value = ROWS
            + "SELECT r.visit_id AS \"visitId\", r.visit_number AS \"visitNumber\","
            + " CAST(FLOOR(EXTRACT(EPOCH FROM r.visit_datetime)) AS BIGINT) AS \"visitEpoch\","
            + " r.service_stream AS \"serviceStream\", r.patient_id AS \"patientId\", r.mpi_number AS \"mpiNumber\","
            + " r.first_name AS \"firstName\", r.last_name AS \"lastName\", r.status AS \"status\","
            + " r.token_code AS \"tokenCode\","
            + " CAST(FLOOR(EXTRACT(EPOCH FROM r.consulted_at)) AS BIGINT) AS \"consultedEpoch\","
            + " r.consulted_by_name AS \"consultedByName\", r.consult_status AS \"consultationStatus\","
            + " CAST(COUNT(*) OVER () AS BIGINT) AS \"total\""
            + " FROM r WHERE (CAST(:status AS VARCHAR) IS NULL OR r.status = CAST(:status AS VARCHAR))"
            + " ORDER BY r.visit_datetime DESC, r.visit_number DESC LIMIT :limit OFFSET :offset",
            nativeQuery = true)
    List<VisitRow> list(@Param("facilityId") UUID facilityId, @Param("fromTs") Instant from, @Param("toTs") Instant to,
                        @Param("search") String search, @Param("staffId") UUID staffId, @Param("status") String status,
                        @Param("limit") int limit, @Param("offset") int offset);

    // The staff who consulted visits opened at this clinic in the range: the
    // "Staff" filter only offers people who have visits to show.
    @Query(value = "SELECT DISTINCT u.id AS \"id\", CONCAT(u.first_name, ' ', u.last_name) AS \"name\""
            + " FROM visits rv JOIN visits lv ON lv.visit_number = rv.visit_number"
            + " JOIN consultations co ON co.visit_id = lv.id AND co.status IN ('SIGNED', 'DRAFT')"
            + " JOIN users u ON u.id = COALESCE(co.signed_by_user_id, co.author_user_id)"
            + " WHERE rv.transferred_from_visit_id IS NULL AND rv.facility_id = :facilityId"
            + " AND rv.visit_datetime >= :fromTs AND rv.visit_datetime < :toTs"
            + " ORDER BY \"name\"", nativeQuery = true)
    List<StaffOption> consultingStaff(@Param("facilityId") UUID facilityId, @Param("fromTs") Instant from,
                                      @Param("toTs") Instant to);

    interface VisitRow {
        UUID getVisitId();

        String getVisitNumber();

        long getVisitEpoch();

        String getServiceStream();

        UUID getPatientId();

        String getMpiNumber();

        String getFirstName();

        String getLastName();

        String getStatus();

        String getTokenCode();

        Long getConsultedEpoch();

        String getConsultedByName();

        String getConsultationStatus();

        long getTotal();
    }

    interface StaffOption {
        UUID getId();

        String getName();
    }
}

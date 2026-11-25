package co.ehealth.platform.pharmacy.demander;

import co.ehealth.platform.pharmacy.demander.DemanderEnums.Authority;
import co.ehealth.platform.pharmacy.demander.DemanderEnums.RequisitionDay;
import co.ehealth.platform.pharmacy.demander.DemanderEnums.RequisitionFrequency;
import co.ehealth.platform.pharmacy.demander.DemanderEnums.Type;
import co.ehealth.platform.pharmacy.demander.DemanderEnums.UnitType;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

// Everything the Add / Edit Demander form captures, step by step: basic
// info, contact & service, cost centre, staff & settings, notes.
public record DemanderDetails(
        // Basic info
        UUID facilityId,
        UnitType unitType,
        String name,
        String description,
        Type type,
        String accountNumber,
        Authority authority,
        Integer level,
        UUID storeLocationId,
        Integer bedCount,
        boolean dispensing,
        boolean useMax,
        // Contact & service
        String contactName,
        String phone,
        String fax,
        String email,
        Integer serviceBeds,
        Integer inPatients,
        Integer outPatients,
        Integer population,
        Integer pp,
        Integer lt,
        // Cost centre
        UUID costCentreId,
        // Staff & settings
        UUID headUserId,
        List<String> ipRanges,
        boolean restrictItems,
        boolean allowUrgent,
        boolean requireAuthorisation,
        boolean transfersBetween,
        boolean roomStock,
        RequisitionFrequency requisitionFrequency,
        RequisitionDay requisitionDay,
        BigDecimal maxRequisitionValue,
        // Notes
        String notes) {
}

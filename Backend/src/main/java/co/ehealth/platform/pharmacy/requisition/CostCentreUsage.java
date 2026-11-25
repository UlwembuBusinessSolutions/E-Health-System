package co.ehealth.platform.pharmacy.requisition;

import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

// What requisitions have used of a cost centre this financial year: the value
// of everything issued against it (Tshwane's Usage and Remaining columns).
// The financial year runs April to March, as government accounts do. An
// account's own "2025/26" year is used when it has one; otherwise the year
// today falls in.
@Repository
public class CostCentreUsage {

    private static final Pattern YEAR = Pattern.compile("^(\\d{4})\\s*/\\s*\\d{2,4}$");

    private final EntityManager entityManager;
    private final Clock clock;

    public CostCentreUsage(EntityManager entityManager, Clock clock) {
        this.entityManager = entityManager;
        this.clock = clock;
    }

    public record Usage(BigDecimal used, BigDecimal remaining) {
    }

    @Transactional(readOnly = true)
    public Map<UUID, Usage> forCostCentres(Collection<UUID> costCentreIds) {
        Map<UUID, Usage> usage = new HashMap<>();
        if (costCentreIds.isEmpty()) {
            return usage;
        }
        @SuppressWarnings("unchecked")
        List<Object[]> accounts = entityManager.createNativeQuery("SELECT id, financial_year, annual_budget"
                        + " FROM pharmacy_cost_centres WHERE id IN (:ids)")
                .setParameter("ids", costCentreIds).getResultList();
        for (Object[] account : accounts) {
            UUID id = (UUID) account[0];
            LocalDate start = yearStart((String) account[1]);
            BigDecimal used = (BigDecimal) entityManager.createNativeQuery("SELECT COALESCE(SUM(i.value), 0)"
                            + " FROM pharmacy_requisition_issues i"
                            + " JOIN pharmacy_requisitions r ON r.id = i.requisition_id"
                            + " WHERE r.cost_centre_id = :id AND i.issued_at >= :from AND i.issued_at < :to")
                    .setParameter("id", id)
                    .setParameter("from", start.atStartOfDay(zone()).toInstant())
                    .setParameter("to", start.plusYears(1).atStartOfDay(zone()).toInstant())
                    .getSingleResult();
            BigDecimal budget = (BigDecimal) account[2];
            usage.put(id, new Usage(used, budget == null ? null : budget.subtract(used)));
        }
        return usage;
    }

    LocalDate yearStart(String financialYear) {
        if (financialYear != null) {
            Matcher matcher = YEAR.matcher(financialYear.trim());
            if (matcher.matches()) {
                return LocalDate.of(Integer.parseInt(matcher.group(1)), 4, 1);
            }
        }
        LocalDate today = LocalDate.now(clock);
        int year = today.getMonthValue() >= 4 ? today.getYear() : today.getYear() - 1;
        return LocalDate.of(year, 4, 1);
    }

    private ZoneId zone() {
        return clock.getZone();
    }
}

package com.supportflow.aigateway;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Tenant-filtered by Hibernate (@TenantId). */
interface AiUsageRepository extends JpaRepository<AiUsage, UUID> {

    record Totals(String feature, String model, long calls, long inputTokens, long outputTokens) {
    }

    @Query("""
            select new com.supportflow.aigateway.AiUsageRepository$Totals(
                u.feature, u.model, count(u), coalesce(sum(u.inputTokens), 0), coalesce(sum(u.outputTokens), 0))
            from AiUsage u where u.at >= :since group by u.feature, u.model order by u.feature""")
    List<Totals> totalsSince(Instant since);

    @Query("select coalesce(sum(u.inputTokens + u.outputTokens), 0) from AiUsage u where u.at >= :since")
    long tokensSince(Instant since);
}

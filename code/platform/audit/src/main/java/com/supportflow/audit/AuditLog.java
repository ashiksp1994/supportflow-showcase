package com.supportflow.audit;

import org.springframework.stereotype.Service;
import com.supportflow.tenancy.TenantContext;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;

import jakarta.persistence.criteria.Predicate;
import org.jspecify.annotations.Nullable;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Record and read the current tenant's audit trail. Bind TenantContext first. */
@Service
public class AuditLog {

    private final AuditEntryRepository entries;
    private final JdbcClient jdbc;

    AuditLog(AuditEntryRepository entries, JdbcClient jdbc) {
        this.entries = entries;
        this.jdbc = jdbc;
    }

    /**
     * GDPR erasure: entries about this person keep what happened and when, but lose details that named them
     * (e.g. "chris@example.com (CUSTOMER)"), and failed sign-ins recorded under their username lose it.
     * The only change ever made to the append-only log, hence plain SQL past @Immutable.
     */
    @Transactional
    public void forget(UUID userId, String formerUsername) {
        UUID tenant = TenantContext.current().orElseThrow();
        jdbc.sql("update audit_entries set details = null where tenant_id = ? and target_type = 'user' and target_id = ?")
                .params(tenant, userId.toString()).update();
        jdbc.sql("update audit_entries set target_id = null where tenant_id = ? and target_type = 'username' and target_id = ?")
                .params(tenant, formerUsername).update();
    }

    @Transactional
    public void record(AuditRecord record) {
        entries.save(new AuditEntry(record));
    }

    /** Filters are optional. category = the action's first part: auth, user, ticket, sla, ai, platform. Newest first. */
    @Transactional(readOnly = true)
    public Page<AuditRecord> search(@Nullable UUID actorId, @Nullable String category, @Nullable Instant from,
                                    @Nullable Instant to, Pageable page) {
        Specification<AuditEntry> where = (root, query, cb) -> {
            List<Predicate> and = new ArrayList<>();
            if (actorId != null) and.add(cb.equal(root.get("actorId"), actorId));
            if (category != null) and.add(cb.like(root.get("action"), category + ".%"));
            if (from != null) and.add(cb.greaterThanOrEqualTo(root.get("occurredAt"), from));
            if (to != null) and.add(cb.lessThan(root.get("occurredAt"), to));
            return cb.and(and.toArray(Predicate[]::new));
        };
        return entries.findAll(where, PageRequest.of(page.getPageNumber(), page.getPageSize(), Sort.by(Sort.Direction.DESC, "occurredAt")))
                .map(AuditEntry::toRecord);
    }
}

package com.supportflow.audit;

import org.springframework.stereotype.Service;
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

    AuditLog(AuditEntryRepository entries) {
        this.entries = entries;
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

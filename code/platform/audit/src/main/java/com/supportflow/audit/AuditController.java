package com.supportflow.audit;

import com.supportflow.directory.Person;
import com.supportflow.directory.UserDirectory;
import org.jspecify.annotations.Nullable;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/** RP-2. HTTP lives here: the ticket admin reads the trail (who did what), newest first, filtered and paged. */
@RestController
class AuditController {

    static final Set<String> CATEGORIES = Set.of("auth", "user", "ticket", "sla", "ai", "platform");

    record AuditView(java.time.Instant occurredAt, @Nullable UUID actorId, @Nullable String actorName, String action,
                     @Nullable String targetType, @Nullable String targetId, @Nullable String details) {
    }

    record AuditPage(List<AuditView> items, int page, int size, long totalItems, int totalPages) {
    }

    private final AuditLog audit;
    private final UserDirectory users;

    AuditController(AuditLog audit, UserDirectory users) {
        this.audit = audit;
        this.users = users;
    }

    /** ?actor={userId}&category=auth|user|ticket|sla|ai|platform&from=2026-12-01&to=2026-12-13 (whole UTC days)&page=0&size=50 */
    @GetMapping("/api/audit-entries")
    @PreAuthorize("hasRole('TENANT_ADMIN')")
    AuditPage listAuditEntries(@RequestParam(required = false) @Nullable UUID actor,
                               @RequestParam(required = false) @Nullable String category,
                               @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) @Nullable LocalDate from,
                               @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) @Nullable LocalDate to,
                               @PageableDefault(size = 50) Pageable pageable) {
        if (category != null && !CATEGORIES.contains(category)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "category must be one of " + CATEGORIES);
        }
        if (pageable.getPageSize() > 200) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "size is at most 200");
        }
        Page<AuditRecord> page = audit.search(actor, category, day(from), to == null ? null : day(to.plusDays(1)), pageable);
        Map<UUID, Person> people = users.findAllById(page.stream().map(AuditRecord::actorId).filter(Objects::nonNull).distinct().toList());
        List<AuditView> items = page.stream().map(r -> new AuditView(r.occurredAt(), r.actorId(),
                r.actorId() == null ? null : people.containsKey(r.actorId()) ? people.get(r.actorId()).name() : "Unknown",
                r.action(), r.targetType(), r.targetId(), r.details())).toList();
        return new AuditPage(items, page.getNumber(), page.getSize(), page.getTotalElements(), page.getTotalPages());
    }

    private static @Nullable Instant day(@Nullable LocalDate date) {
        return date == null ? null : date.atStartOfDay(ZoneOffset.UTC).toInstant();
    }
}

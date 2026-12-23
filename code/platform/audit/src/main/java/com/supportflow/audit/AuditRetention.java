package com.supportflow.audit;

import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;

/** GDPR storage limitation: audit entries (who did what) are kept a year by default, then deleted. All tenants. */
@Component
public class AuditRetention {

    private final JdbcClient jdbc;
    private final Duration keep;

    AuditRetention(JdbcClient jdbc, @Value("${supportflow.retention.audit:P365D}") Duration keep) {
        this.jdbc = jdbc;
        this.keep = keep;
    }

    @Scheduled(cron = "${supportflow.retention.cron:0 20 3 * * *}")
    @SchedulerLock(name = "audit-retention")
    public void purge() {
        jdbc.sql("delete from audit_entries where occurred_at < ?").param(Timestamp.from(Instant.now().minus(keep))).update();
    }
}

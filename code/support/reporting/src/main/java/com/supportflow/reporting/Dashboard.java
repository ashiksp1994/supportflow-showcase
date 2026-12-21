package com.supportflow.reporting;

import com.supportflow.directory.Person;
import com.supportflow.directory.UserDirectory;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * RP-1: the numbers for one company, read from the read model. Days are UTC days.
 * ponytail: fixed periods (7/30 days, 14-day chart); add a date-range parameter when someone asks for other periods.
 */
@Service
class Dashboard {

    record Count(String key, long count) {
    }

    record SlaCompliance(int days, long met, long breached, @Nullable Double percent) {
    }

    record AgentLoad(UUID agentId, String name, long open, long resolvedLast7Days) {
    }

    record Day(LocalDate day, long opened, long resolved) {
    }

    record Csat(@Nullable Double average, long responses) {
    }

    record View(List<Count> byStatus, List<Count> openByPriority, List<SlaCompliance> sla, List<AgentLoad> workload,
                List<Day> last14Days, @Nullable Double avgFirstResponseMinutes, Csat csat30Days) {
    }

    private static final String OPEN = "status IN ('NEW', 'OPEN', 'PENDING')";

    private final JdbcClient jdbc;
    private final UserDirectory users;

    Dashboard(JdbcClient jdbc, UserDirectory users) {
        this.jdbc = jdbc;
        this.users = users;
    }

    @Transactional(readOnly = true)
    View view(UUID tenant) {
        List<Count> byStatus = counts("SELECT status, count(*) FROM reporting_tickets WHERE tenant_id = ? AND status IS NOT NULL GROUP BY status", tenant);
        List<Count> openByPriority = counts("SELECT priority, count(*) FROM reporting_tickets WHERE tenant_id = ? AND " + OPEN
                + " AND priority IS NOT NULL GROUP BY priority", tenant);
        List<SlaCompliance> sla = List.of(sla(tenant, 7), sla(tenant, 30));

        record Load(UUID agent, long open, long resolved) {
        }
        List<Load> loads = jdbc.sql("""
                        SELECT assignee_id, count(*) FILTER (WHERE %s),
                               count(*) FILTER (WHERE resolved_at >= now() - interval '7 days')
                        FROM reporting_tickets WHERE tenant_id = ? AND assignee_id IS NOT NULL
                        GROUP BY assignee_id""".formatted(OPEN))
                .param(tenant).query((rs, i) -> new Load(rs.getObject(1, UUID.class), rs.getLong(2), rs.getLong(3))).list();
        Map<UUID, Person> people = users.findAllById(loads.stream().map(Load::agent).toList());
        List<AgentLoad> workload = loads.stream()
                .map(l -> new AgentLoad(l.agent(), people.containsKey(l.agent()) ? people.get(l.agent()).name() : "Unknown", l.open(), l.resolved()))
                .sorted((a, b) -> Long.compare(b.open(), a.open()))
                .toList();

        List<Day> days = jdbc.sql("""
                        SELECT d::date,
                               (SELECT count(*) FROM reporting_tickets WHERE tenant_id = ? AND created_at >= d AND created_at < d + interval '1 day'),
                               (SELECT count(*) FROM reporting_tickets WHERE tenant_id = ? AND resolved_at >= d AND resolved_at < d + interval '1 day')
                        FROM generate_series(date_trunc('day', now() AT TIME ZONE 'UTC') - interval '13 days',
                                             date_trunc('day', now() AT TIME ZONE 'UTC'), interval '1 day') AS d""")
                .params(tenant, tenant)
                .query((rs, i) -> new Day(rs.getObject(1, LocalDate.class), rs.getLong(2), rs.getLong(3))).list();

        Double firstResponse = jdbc.sql("""
                        SELECT avg(extract(epoch FROM first_response_at - created_at) / 60) FROM reporting_tickets
                        WHERE tenant_id = ? AND created_at >= now() - interval '30 days' AND first_response_at IS NOT NULL""")
                .param(tenant).query(Double.class).optional().orElse(null);
        Csat csat = jdbc.sql("SELECT avg(rating), count(rating) FROM reporting_tickets WHERE tenant_id = ? AND rated_at >= now() - interval '30 days'")
                .param(tenant).query((rs, i) -> new Csat(rs.getObject(1) == null ? null : rs.getDouble(1), rs.getLong(2))).single();
        return new View(byStatus, openByPriority, sla, workload, days, firstResponse, csat);
    }

    private SlaCompliance sla(UUID tenant, int days) {
        return jdbc.sql("""
                        SELECT count(*) FILTER (WHERE outcome = 'MET'), count(*) FILTER (WHERE outcome = 'BREACHED')
                        FROM reporting_sla WHERE tenant_id = ? AND decided_at >= now() - make_interval(days => ?)""")
                .params(tenant, days)
                .query((rs, i) -> {
                    long met = rs.getLong(1), breached = rs.getLong(2);
                    return new SlaCompliance(days, met, breached, met + breached == 0 ? null : 100.0 * met / (met + breached));
                }).single();
    }

    private List<Count> counts(String sql, UUID tenant) {
        return jdbc.sql(sql).param(tenant).query((rs, i) -> new Count(rs.getString(1), rs.getLong(2))).list();
    }
}

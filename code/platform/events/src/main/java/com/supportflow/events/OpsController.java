package com.supportflow.events;

import org.apache.kafka.clients.admin.AdminClient;
import org.apache.kafka.clients.admin.GroupListing;
import org.apache.kafka.clients.admin.ListGroupsOptions;
import org.apache.kafka.clients.admin.OffsetSpec;
import org.apache.kafka.clients.consumer.OffsetAndMetadata;
import org.apache.kafka.common.TopicPartition;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaAdmin;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * OP-1, the operations console: one service's view of the event pipeline, at /api/ops/{service}. The console calls
 * each service through the gateway; a service that doesn't answer is down. Every service reports its own outbox
 * (events stored but not yet delivered to their listeners or Kafka) and the cluster-wide consumer lag and dead letters.
 */
@RestController
@PreAuthorize("hasRole('SUPER_ADMIN')")
class OpsController {

    /** lag: messages the group hasn't processed yet, summed over its partitions. */
    record ConsumerGroupLag(String group, long lag) {
    }

    record DeadLetters(String topic, long messages) {
    }

    record ServiceStatus(String service, long pendingEvents, @Nullable Instant oldestPendingAt,
                         List<ConsumerGroupLag> consumerGroups, List<DeadLetters> deadLetters, @Nullable String kafkaError) {
    }

    private final JdbcTemplate jdbc;
    private final KafkaAdmin kafka;
    private final String service;

    OpsController(JdbcTemplate jdbc, KafkaAdmin kafka, @Value("${spring.application.name}") String service) {
        this.jdbc = jdbc;
        this.kafka = kafka;
        this.service = service;
    }

    @GetMapping("/api/ops/${spring.application.name}")
    ServiceStatus opsStatus() {
        var pending = jdbc.queryForMap("select count(*) as n, min(publication_date) as oldest from event_publication where completion_date is null");
        Instant oldest = pending.get("oldest") instanceof java.sql.Timestamp t ? t.toInstant()
                : pending.get("oldest") instanceof java.time.OffsetDateTime o ? o.toInstant() : null;
        long count = ((Number) pending.get("n")).longValue();
        try (AdminClient admin = AdminClient.create(kafka.getConfigurationProperties())) {
            return new ServiceStatus(service, count, oldest, lag(admin, service), deadLetters(admin), null);
        } catch (Exception e) { // Kafka down or slow: still show the outbox, which is the usual symptom
            return new ServiceStatus(service, count, oldest, List.of(), List.of(), e.getClass().getSimpleName() + ": " + e.getMessage());
        }
    }

    /** Only this service's groups: they are named after it (ticket, ticket-audit, ...); the cluster holds everyone's. */
    private static List<ConsumerGroupLag> lag(AdminClient admin, String service) throws Exception {
        List<ConsumerGroupLag> result = new ArrayList<>();
        for (GroupListing group : admin.listGroups(ListGroupsOptions.forConsumerGroups()).all().get(5, TimeUnit.SECONDS)) {
            if (!group.groupId().equals(service) && !group.groupId().startsWith(service + "-")) {
                continue;
            }
            Map<TopicPartition, OffsetAndMetadata> committed = admin.listConsumerGroupOffsets(group.groupId())
                    .partitionsToOffsetAndMetadata().get(5, TimeUnit.SECONDS);
            Map<TopicPartition, Long> ends = latest(admin, committed.keySet());
            long lag = committed.entrySet().stream().filter(e -> e.getValue() != null)
                    .mapToLong(e -> Math.max(0, ends.getOrDefault(e.getKey(), 0L) - e.getValue().offset())).sum();
            result.add(new ConsumerGroupLag(group.groupId(), lag));
        }
        result.sort((a, b) -> a.group().compareTo(b.group()));
        return result;
    }

    /** Messages a consumer gave up on (topics named *.dlt): their count is end offset minus start offset. */
    private static List<DeadLetters> deadLetters(AdminClient admin) throws Exception {
        List<String> topics = admin.listTopics().names().get(5, TimeUnit.SECONDS).stream().filter(t -> t.endsWith(".dlt")).sorted().toList();
        List<TopicPartition> partitions = admin.describeTopics(topics).allTopicNames().get(5, TimeUnit.SECONDS).values().stream()
                .flatMap(d -> d.partitions().stream().map(p -> new TopicPartition(d.name(), p.partition()))).toList();
        Map<TopicPartition, Long> ends = latest(admin, partitions);
        Map<TopicPartition, Long> starts = offsets(admin, partitions, OffsetSpec.earliest());
        return topics.stream().map(topic -> new DeadLetters(topic, partitions.stream().filter(p -> p.topic().equals(topic))
                .mapToLong(p -> ends.getOrDefault(p, 0L) - starts.getOrDefault(p, 0L)).sum())).toList();
    }

    private static Map<TopicPartition, Long> latest(AdminClient admin, Collection<TopicPartition> partitions) throws Exception {
        return offsets(admin, partitions, OffsetSpec.latest());
    }

    private static Map<TopicPartition, Long> offsets(AdminClient admin, Collection<TopicPartition> partitions, OffsetSpec spec) throws Exception {
        if (partitions.isEmpty()) {
            return Map.of();
        }
        return admin.listOffsets(partitions.stream().collect(Collectors.toMap(Function.identity(), p -> spec)))
                .all().get(5, TimeUnit.SECONDS).entrySet().stream()
                .collect(Collectors.toMap(Map.Entry::getKey, e -> e.getValue().offset()));
    }
}

package com.supportflow.events;

import org.springframework.context.annotation.Import;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.serialization.StringSerializer;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.core.ProducerFactory;
import org.springframework.kafka.listener.CommonErrorHandler;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.support.ExponentialBackOffWithMaxRetries;
import org.apache.kafka.common.config.TopicConfig;
import org.apache.kafka.common.header.Headers;
import org.apache.kafka.common.header.internals.RecordHeaders;
import org.springframework.kafka.support.converter.ByteArrayJacksonJsonMessageConverter;
import org.springframework.kafka.support.converter.RecordMessageConverter;
import org.springframework.messaging.Message;
import tools.jackson.databind.json.JsonMapper;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.kafka.core.KafkaAdmin;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.modulith.events.EventExternalizationConfiguration;
import org.springframework.modulith.events.RoutingTarget;
import org.springframework.modulith.events.IncompleteEventPublications;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import javax.sql.DataSource;

import net.javacrumbs.shedlock.core.LockProvider;
import net.javacrumbs.shedlock.provider.jdbctemplate.JdbcTemplateLockProvider;
import net.javacrumbs.shedlock.spring.annotation.EnableSchedulerLock;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.context.annotation.Bean;
import org.springframework.core.task.TaskDecorator;
import org.springframework.core.task.support.ContextPropagatingTaskDecorator;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Shared by every service. Event listeners run asynchronously after the publishing transaction commits. Each delivery is
 * recorded in event_publication; a listener that throws leaves its row incomplete, and this job retries it.
 */
@AutoConfiguration
@Import(OpsController.class)
@EnableAsync
@EnableScheduling
@EnableSchedulerLock(defaultLockAtMostFor = "PT5M") // if an instance dies holding a lock, it frees itself after 5 min
public class EventsConfiguration {

    private final IncompleteEventPublications incomplete;

    EventsConfiguration(IncompleteEventPublications incomplete) {
        this.incomplete = incomplete;
    }

    /** ShedLock: with several app instances, only the one holding the "retry-events" row in the shedlock table runs this. */
    @Scheduled(fixedDelayString = "${supportflow.events.retry-every:PT1M}")
    @SchedulerLock(name = "retry-events")
    void retryFailedListeners() {
        incomplete.resubmitIncompletePublicationsOlderThan(Duration.ofMinutes(1));
    }

    /**
     * Which events leave the service, and where to: every type with an {@link EventRoute} bean. The eventType header
     * is raw UTF-8 (byte[] skips Spring's JSON header encoding) so non-Java consumers can read it.
     * Static: Modulith's listener factory needs this bean early; the routes are looked up on first use.
     */
    @Bean
    static EventExternalizationConfiguration eventExternalization(ObjectProvider<EventRoute<?>> routes) {
        return EventExternalizationConfiguration.externalizing()
                .select(e -> routes.stream().anyMatch(r -> r.matches(e)))
                .routeAll(e -> {
                    EventRoute<?> route = routes.stream().filter(r -> r.matches(e)).findFirst().orElseThrow();
                    return RoutingTarget.forTarget(route.topic()).andKey(route.keyOf(e));
                })
                .headers(e -> Map.of("eventType", e.getClass().getSimpleName().getBytes(StandardCharsets.UTF_8)))
                .build();
    }

    /**
     * Replaces Modulith's default converter (same JSON) without the __TypeId__ header it adds: that header holds the
     * Java class name, which would tie consumers in other languages and services to our package layout.
     */
    @Bean
    RecordMessageConverter kafkaMessageConverter(JsonMapper json) {
        return new ByteArrayJacksonJsonMessageConverter(json) {
            @Override
            protected Headers initialRecordHeaders(Message<?> message) {
                return new RecordHeaders();
            }
        };
    }

    /**
     * The topics this service writes to, created at startup if missing. Partitions = max parallel consumers in one
     * group; replicas = broker default. Compacted topics keep the newest message per key forever (older ones go within 7 days).
     */
    @Bean
    KafkaAdmin.NewTopics eventTopics(List<EventRoute<?>> routes) {
        return new KafkaAdmin.NewTopics(routes.stream()
                .collect(java.util.stream.Collectors.toMap(EventRoute::topic, EventRoute::compacted, Boolean::logicalOr))
                .entrySet().stream()
                .map(t -> t.getValue()
                        ? TopicBuilder.name(t.getKey()).partitions(3).compact()
                                // GDPR: after an erasure the person's older records must really go. Kafka only compacts
                                // closed segments, so roll one daily and force compaction within 7 days.
                                .config(TopicConfig.SEGMENT_MS_CONFIG, String.valueOf(Duration.ofDays(1).toMillis()))
                                .config(TopicConfig.MAX_COMPACTION_LAG_MS_CONFIG, String.valueOf(Duration.ofDays(7).toMillis()))
                                .build()
                        : TopicBuilder.name(t.getKey()).partitions(3)
                                .config(TopicConfig.CLEANUP_POLICY_CONFIG, TopicConfig.CLEANUP_POLICY_DELETE).build())
                .toArray(org.apache.kafka.clients.admin.NewTopic[]::new));
    }

    /**
     * Listeners run on another thread after the commit, and thread-locals (the current trace) don't cross threads.
     * Boot puts this decorator on its task executor: each task starts with a snapshot of the publisher's context, so
     * the listener's work, including the Kafka send, continues the request's trace. (A retry by the job above runs
     * later on its own and starts a new trace.)
     */
    @Bean
    TaskDecorator contextPropagatingTaskDecorator() {
        return new ContextPropagatingTaskDecorator();
    }

    /**
     * A record a listener keeps failing on: 3 more tries (1 s, 2 s, 4 s), then a copy goes to {@code <topic>.dlt} and
     * the consumer moves on. Spring adds headers naming the consumer group, the exception and the original
     * partition/offset, so one dead-letter topic can be shared with the Python consumers (Intelligence uses the same
     * name) and the Operations page counts it. Boot puts this handler on every @KafkaListener container.
     * Listeners receive String values but the shared producer sends byte[], so the copy has its own String template.
     */
    @Bean
    CommonErrorHandler kafkaErrorHandler(ProducerFactory<Object, Object> producers) {
        var strings = new KafkaTemplate<>(producers, Map.of(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class));
        var toDeadLetters = new DeadLetterPublishingRecoverer(strings, (record, e) -> new TopicPartition(record.topic() + ".dlt", -1));
        return new DefaultErrorHandler(toDeadLetters, new ExponentialBackOffWithMaxRetries(3));
    }

    /** Locks live in Postgres (table shedlock); usingDbTime() so instance clock drift can't break them. */
    @Bean
    LockProvider lockProvider(DataSource dataSource) {
        return new JdbcTemplateLockProvider(JdbcTemplateLockProvider.Configuration.builder()
                .withJdbcTemplate(new JdbcTemplate(dataSource))
                .usingDbTime()
                .build());
    }
}

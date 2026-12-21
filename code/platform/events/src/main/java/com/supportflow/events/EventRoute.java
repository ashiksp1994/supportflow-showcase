package com.supportflow.events;

import java.util.function.Function;

/**
 * "Events of this type leave the service on this Kafka topic, with this key." Declare one as a bean next to the
 * events. Kafka orders messages per partition and the key picks the partition, so events with the same key arrive
 * in order. Compacted topics keep only the newest message per key (a table of current values, e.g. users).
 */
public record EventRoute<T>(Class<T> type, String topic, Function<T, String> key, boolean compacted) {

    public static <T> EventRoute<T> of(Class<T> type, String topic, Function<T, String> key) {
        return new EventRoute<>(type, topic, key, false);
    }

    public static <T> EventRoute<T> compacted(Class<T> type, String topic, Function<T, String> key) {
        return new EventRoute<>(type, topic, key, true);
    }

    boolean matches(Object event) {
        return type.isInstance(event);
    }

    String keyOf(Object event) {
        return key.apply(type.cast(event));
    }
}

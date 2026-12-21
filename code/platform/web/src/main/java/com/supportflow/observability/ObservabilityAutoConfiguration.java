package com.supportflow.observability;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import io.micrometer.tracing.Span;
import io.micrometer.tracing.Tracer;
import io.opentelemetry.api.OpenTelemetry;
import io.opentelemetry.instrumentation.logback.appender.v1_0.OpenTelemetryAppender;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.jspecify.annotations.Nullable;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.core.MethodParameter;
import org.springframework.core.Ordered;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyAdvice;

import java.io.IOException;

/**
 * Observability every service shares (Phase 11):
 * <ul>
 *   <li>Every response carries {@code X-Request-Id}: the trace id. Error bodies repeat it as {@code requestId}, so a
 *       user can quote it and you find the exact trace (and its logs) in Grafana.</li>
 *   <li>Log lines go to OpenTelemetry too (Loki), stamped with the trace and span of the request that wrote them.</li>
 * </ul>
 * Traces, metrics and their export are Spring Boot's (spring-boot-starter-opentelemetry); see
 * {@code supportflow-observability.yml} for the settings.
 */
@AutoConfiguration(afterName = {
        "org.springframework.boot.micrometer.tracing.autoconfigure.MicrometerTracingAutoConfiguration",
        "org.springframework.boot.opentelemetry.autoconfigure.OpenTelemetrySdkAutoConfiguration"})
@ConditionalOnClass(Tracer.class)
public class ObservabilityAutoConfiguration {

    public static final String REQUEST_ID_HEADER = "X-Request-Id";

    @Bean
    @ConditionalOnBean(Tracer.class)
    FilterRegistrationBean<RequestIdFilter> requestIdFilter(Tracer tracer) {
        var registration = new FilterRegistrationBean<>(new RequestIdFilter(tracer));
        // Right after Spring's ServerHttpObservationFilter (HIGHEST_PRECEDENCE + 1), which opens the request's span,
        // and before Spring Security, so 401 and 403 answers carry the id too.
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE + 2);
        return registration;
    }

    @Bean
    @ConditionalOnBean(Tracer.class)
    RequestIdInProblemDetails requestIdInProblemDetails(Tracer tracer) {
        return new RequestIdInProblemDetails(tracer);
    }

    /** Connects Logback to OpenTelemetry once the SDK exists. Without an OTLP endpoint the records go nowhere. */
    @Bean
    @ConditionalOnBean(OpenTelemetry.class)
    SmartInitializingSingleton logsToOpenTelemetry(OpenTelemetry openTelemetry) {
        return () -> {
            if (!(LoggerFactory.getILoggerFactory() instanceof LoggerContext context)) {
                return; // another logging system: nothing to attach to
            }
            Logger root = context.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME);
            if (root.getAppender("OpenTelemetry") == null) {
                var appender = new OpenTelemetryAppender();
                appender.setName("OpenTelemetry");
                appender.setContext(context);
                appender.start();
                root.addAppender(appender);
            }
            OpenTelemetryAppender.install(openTelemetry);
        };
    }

    static @Nullable String traceId(Tracer tracer) {
        Span span = tracer.currentSpan();
        return span == null ? null : span.context().traceId();
    }

    static class RequestIdFilter extends OncePerRequestFilter {
        private final Tracer tracer;

        RequestIdFilter(Tracer tracer) {
            this.tracer = tracer;
        }

        @Override
        protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
                throws ServletException, IOException {
            String id = traceId(tracer);
            if (id != null) {
                response.setHeader(REQUEST_ID_HEADER, id);
            }
            chain.doFilter(request, response);
        }
    }

    /** Adds {@code requestId} to every ProblemDetail error body, whichever handler produced it. */
    @RestControllerAdvice
    static class RequestIdInProblemDetails implements ResponseBodyAdvice<Object> {
        private final Tracer tracer;

        RequestIdInProblemDetails(Tracer tracer) {
            this.tracer = tracer;
        }

        @Override
        public boolean supports(MethodParameter returnType, Class<? extends HttpMessageConverter<?>> converterType) {
            return true; // handlers return ProblemDetail in many wrappers (ResponseEntity<Object>...): checked below
        }

        @Override
        public @Nullable Object beforeBodyWrite(@Nullable Object body, MethodParameter returnType, MediaType contentType,
                                                Class<? extends HttpMessageConverter<?>> converterType,
                                                ServerHttpRequest request, ServerHttpResponse response) {
            String id = traceId(tracer);
            if (body instanceof ProblemDetail problem && id != null) {
                problem.setProperty("requestId", id);
            }
            return body;
        }
    }
}

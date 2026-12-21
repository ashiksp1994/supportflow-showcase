"""Traces, metrics and logs with OpenTelemetry (Phase 11). The same file lives in each Python service.

Always on: trace context flows through HTTP calls (httpx), SQL (psycopg) and Kafka headers, and log lines carry the
trace id. Exported only when OTEL_EXPORTER_OTLP_ENDPOINT is set (compose: SUPPORTFLOW_OBSERVABILITY=1): spans,
metrics and logs then go to the collector in the "lgtm" container. The standard OTEL_* variables configure the rest.
"""

import json
import logging
import os

from opentelemetry import metrics, propagate, trace
from opentelemetry.logs import set_logger_provider
from opentelemetry.exporter.otlp.proto.http.log_exporter import OTLPLogExporter
from opentelemetry.exporter.otlp.proto.http.metric_exporter import OTLPMetricExporter
from opentelemetry.exporter.otlp.proto.http.trace_exporter import OTLPSpanExporter
from opentelemetry.instrumentation.httpx import HTTPXClientInstrumentor
from opentelemetry.instrumentation.psycopg import PsycopgInstrumentor
from opentelemetry.instrumentation.logging.handler import LoggingHandler
from opentelemetry.sdk.logs import LoggerProvider
from opentelemetry.sdk.logs.export import BatchLogRecordProcessor
from opentelemetry.sdk.metrics import MeterProvider
from opentelemetry.sdk.metrics.export import PeriodicExportingMetricReader
from opentelemetry.sdk.resources import Resource
from opentelemetry.sdk.trace import TracerProvider
from opentelemetry.sdk.trace.export import BatchSpanProcessor

_done = False


def setup(service_name: str) -> None:
    """Once per process, before any connection is opened (instrumentation patches the client libraries)."""
    global _done
    if _done:
        return
    _done = True
    _configure_logging(service_name)
    HTTPXClientInstrumentor().instrument()             # outgoing calls carry "traceparent"
    PsycopgInstrumentor().instrument(enable_commenter=False)  # a span per SQL statement
    if not os.environ.get("OTEL_EXPORTER_OTLP_ENDPOINT"):
        return  # API only: spans aren't recorded, but trace ids still pass through
    resource = Resource.create({"service.name": service_name,
                                "deployment.environment.name": os.environ.get("SUPPORTFLOW_ENVIRONMENT", "dev")})
    # The exporters read OTEL_EXPORTER_OTLP_ENDPOINT and add /v1/traces, /v1/metrics, /v1/logs themselves.
    traces = TracerProvider(resource=resource)
    traces.add_span_processor(BatchSpanProcessor(OTLPSpanExporter()))
    trace.set_tracer_provider(traces)
    metrics.set_meter_provider(MeterProvider(resource=resource, metric_readers=[
        PeriodicExportingMetricReader(OTLPMetricExporter(), export_interval_millis=15_000)]))
    logs = LoggerProvider(resource=resource)
    logs.add_log_record_processor(BatchLogRecordProcessor(OTLPLogExporter()))
    set_logger_provider(logs)
    logging.getLogger().addHandler(LoggingHandler(logger_provider=logs))  # log records to Loki, with trace ids


def kafka_context(headers: list[tuple[str, bytes]] | None):
    """The trace a Kafka record belongs to, from its W3C "traceparent" header (set by the Java producers)."""
    return propagate.extract({k: v.decode() for k, v in headers or [] if k in ("traceparent", "tracestate")})


def kafka_headers() -> dict[str, bytes]:
    """The current trace as Kafka headers, so the consumer of what we send continues it."""
    carrier: dict[str, str] = {}
    propagate.inject(carrier)
    return {k: v.encode() for k, v in carrier.items()}


class JsonFormatter(logging.Formatter):
    """One JSON object per line, with the trace and span ids of whatever was running (like the Java services)."""

    def __init__(self, service: str):
        super().__init__()
        self._service = service

    def format(self, record: logging.LogRecord) -> str:
        entry = {"time": self.formatTime(record, "%Y-%m-%dT%H:%M:%S%z"), "level": record.levelname,
                 "service": self._service, "logger": record.name, "message": record.getMessage()}
        span = trace.get_current_span().get_span_context()
        if span.is_valid:
            entry["traceId"], entry["spanId"] = format(span.trace_id, "032x"), format(span.span_id, "016x")
        if record.exc_info:
            entry["error"] = self.formatException(record.exc_info)
        return json.dumps(entry)


def _configure_logging(service: str) -> None:
    handler = logging.StreamHandler()
    if os.environ.get("SUPPORTFLOW_LOG_FORMAT") == "json":  # containers; a terminal keeps readable lines
        handler.setFormatter(JsonFormatter(service))
    else:
        handler.setFormatter(logging.Formatter("%(asctime)s %(levelname)s %(name)s: %(message)s"))
    root = logging.getLogger()
    root.handlers[:] = [handler]
    root.setLevel(logging.INFO)

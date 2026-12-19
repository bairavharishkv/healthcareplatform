# Architecture decisions

## ADR-001: Transactional outbox instead of direct Kafka publication

A booking transaction commits appointment, audit, notification intent, optional idempotency response and outbox payload together. A crash before commit rolls back all. A relay selects one eligible row using FOR UPDATE SKIP LOCKED and waits for Kafka acknowledgement. A failure persists retry count and next-attempt timestamp with bounded exponential delay (1–256 seconds, indefinite retry). A crash after Kafka ACK but before marking published can cause a second send; that is intentional at-least-once delivery, not exactly-once transport. No transaction spans PostgreSQL and Kafka.

Trade-off: a DB connection and lock are held for a bounded Kafka send; throughput can be improved with a claim/lease mechanism or CDC (Debezium) after measuring. A failed event blocks later original events for the same aggregate, not unrelated aggregates. The original events key on tenant:appointment and preserve relay publication order. Operator replay can interleave with later events; projection operations are per-event, not last-write-wins. A domain projection requiring original aggregate order would need sequence/version checks.

## ADR-002: Database-backed idempotency and retry

HTTP booking dedupe uses a unique tenant/user/key; the database arbitrates concurrent claims. Request hash covers the serialized request and the stored response is returned on exact repeat. The old API contract accepts missing keys; clients should always send one. Unique partial index protects slot allocation independently. Cancellation is status-idempotent under a row lock. Dates checked after replay lookup so retries return the original response.

Consumer verifies the event envelope against the immutable archive, then inserts processed_event and updates notification in one transaction. Failure rolls both back. Kafka ACK happens after commit, so redelivery after crash is skipped safely. This guarantees one durable projection per event ID, not one external email/SMS; actual side effects need a separate delivery outbox and provider idempotency support.

Transient consumer failures get three one-second retries after the initial failure. Invalid/unrecognized events are not retried. DLT publish must be acknowledged before offset proceeds. DLT is a quarantine, not automatically looped. Archived valid events can be redriven by a tenant administrator; unknown malformed messages must be inspected by an operator. A failed notification remains PENDING until processed; DLT metrics and topic identify terminal attempts.

## ADR-003: Tenant isolation

Identity belongs to one tenant; JWT claims must match current DB user tenant. Do not trust tenant headers/request IDs. Directory and booking queries scope tenant; patient record queries scope tenant and user; child logs/events are reachable only via a scoped parent. Database composite foreign keys reject cross-tenant user/doctor association. PostgreSQL is shared-schema; application-level filtering plus FK integrity are not independent row-level authorization for arbitrary SQL. Database RLS/tenant-specific credentials and automated policy verification are production hardening items.

Redis directory cache is inherently scope-aware through tenant-prefixed keys and TTL of two minutes; cache is non-authoritative, unavailable cache falls back to DB. Availability is not cached. Redis on this local demo is unauthenticated inside private network; enable auth/TLS/ACLs in production.

## ADR-004: Operations and evolvability

Flyway versioned migrations, real integration tests, portable Docker/Kind, dedicated management port, low-cardinality metrics and tracing. Event schema v1 on a v2 topic avoids sending existing legacy PII-rich messages to the new consumer. Producer payload contains IDs, version, type, time; no names, emails, phone numbers or notes. The full appointment response and legacy payload still contain synthetic personal-like data; do not run against actual patient data. Apply data lifecycle policies to archive, idempotency records, notification status and Kafka retention before production. Do not purge records still needed for replay/deduplication. Use restricted telemetry access, trace redaction, broker ACLs and external identity provider.

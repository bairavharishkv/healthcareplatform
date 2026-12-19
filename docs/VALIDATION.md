# Validation evidence — 19 December 2026

## Executed

- Original repository base: `ce8a8c39be55a0268bafe062b6dde803fb3c88ee`.
- OpenJDK/Temurin 21.0.13.1+2, Maven 3.9.9, Spring Boot 3.5.16.
- Embedded **real PostgreSQL 14.20** and **real Kafka 3.9.2** (KRaft), Linux, single test process. Test sandbox reported nine CPUs and 9.7 GiB memory; not dedicated benchmark infrastructure. Redis intentionally unavailable in tests to demonstrate read-through fallback.
- `mvn -B -ntp verify`: BUILD SUCCESS; five tests passed, zero failures, errors or skips. Includes Spring Boot executable JAR packaging.
- `npm run build`: production Vite build passed after final frontend changes. Lockfile generated.
- Compose, 13 Kubernetes YAML documents, CI and monitoring YAML parsed successfully; Grafana dashboard JSON parsed. Python HTTP benchmark script byte-compiled. These syntax checks are not deployment smoke tests.

### Real integration test coverage

| Test | Observed result |
| --- | --- |
| Tenant isolation, booking idempotency and replay | Repeat request returns identical appointment; changed request rejected; wrong-tenant doctor and appointment denied; spoofed tenant header ineffective; patient and cross-tenant admin replay denied; correct-tenant admin replay succeeds; ledger has one row; repeat cancel emits one event; cancelled slot reusable. |
| Concurrent slot competition and atomicity | 8 simultaneous requests for one slot: 1 accepted, 7 database conflicts. Exactly one booking, one outbox event and one idempotency record persisted. |
| Consumer retry, DLT and redrive | Injected projection DB failure, retried, acknowledged DLT publish, no processed ledger entry until fault removed, then successful redrive and one processed notification. |
| Durable producer retry | Mock producer failure inside real PostgreSQL transaction persists attempts=1 and leaves event unpublished; scheduled real Kafka relay subsequently publishes and consumer processes. |
| Concurrent end-to-end measurement | All 40 unique bookings committed and all 40 notification projections processed. |

### Final benchmark observation

Source: `PlatformIntegrationTest.concurrentMeasuredEndToEnd` from the verified integration suite.

| Metric | Measured |
| --- | ---: |
| Bookings | 40 |
| Concurrent workers | 8 |
| Committed booking phase | 187 ms |
| Wall-clock from first booking dispatch to all projection commits observed | 617 ms |
| End-to-end throughput | 64.83 events/s |
| Projection completion | 40/40 (100%) |
| Duplicate appointment IDs | 0 |

Raw console summary:

```text
BENCHMARK bookings=40 concurrency=8 booking_ms=187 e2e_ms=617 e2e_events_per_second=64.83 completion=100%
Tests run: 5, Failures: 0, Errors: 0, Skipped: 0
BUILD SUCCESS
```

This is a **small local service-layer integration workload**, not an HTTP load test, sustained production benchmark, availability SLA, multi-node benchmark or throughput ceiling. It excludes account setup, request network transit, authentication and Redis hits; real Kafka and PostgreSQL participate. Awaitility polls for completion, so elapsed time includes observation delay. The HTTP benchmark in `benchmark/run.py` records p50/p95, throughput and completion ratio, but was not executed against a deployed Compose/Kubernetes stack in this environment.

## Not executed / remaining verification

- Docker Compose and kind/Kubernetes runtime (no Docker or kubectl in test environment). Validate images, storage, networking, readiness, autoscaler and multi-replica relay behavior locally or in CI.
- Redis hit/cache-expiry against a live Redis server; fallback with real database was tested.
- Full broker-outage and process-crash drills, legacy migration on an existing production-like backup, separate DLT consumer inspection and telemetry UI/runtime verification.
- Long duration load/soak, capacity planning, multi-broker/replica availability, external identity and provider integrations, security scan and healthcare regulatory validation.

Do not claim production readiness or measured SLA from this test. See the runbook for reproducible deployment drills and the benchmark script for larger HTTP workloads.

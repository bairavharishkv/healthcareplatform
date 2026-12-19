# Healthcare Platform — Enterprise Event-Driven Reference Architecture

An appointment management reference platform demonstrating durable business-event processing, concurrency correctness, tenant isolation and operational recovery. Built on the original Healthcare Appointment Platform; it retains the patient React experience rather than replacing it with an unrelated demo.

**Stack:** Java 21 · Spring Boot 3.5 · Apache Kafka (KRaft) · PostgreSQL · Redis · React · Docker Compose · Kubernetes · OpenTelemetry · Prometheus · Grafana

> Portfolio/reference implementation using synthetic data. Not a healthcare-compliant production system or a real notification provider. Do not enter real medical or patient data.

## Architecture

```mermaid
flowchart LR
  UI[React / REST client] -->|JWT + Idempotency-Key| API[Spring Boot API replicas]
  API -->|Tenant-scoped directory| Redis[(Redis TTL cache)]
  API -->|One transaction| PG[(PostgreSQL)]
  PG --- B[Appointment + audit + notification + outbox]
  PG -->|SKIP LOCKED, backoff| Relay[Outbox relay]
  Relay -->|acks=all, stable event ID| Kafka[Kafka appointment-events.v2]
  Kafka -->|Consumer group, record ACK| Worker[Java notification consumer]
  Worker -->|Atomic inbox + projection| PG
  Kafka -->|Bounded retry then recoverer| DLT[Kafka DLT]
  Admin[Tenant administrator] -->|Audited replay by event ID| API
  API -->|Replay original envelope| Kafka
  API -->|Metrics & traces| Obs[Prometheus / Grafana / Jaeger]
```

## Engineering capabilities

| Requirement | Design | Verification |
| --- | --- | --- |
| Durable event publication | Atomic transactional outbox. Publish only committed rows; wait for broker acknowledgement. Stable event UUID + aggregate partition key. | Integration tests exercise persisted events and real Kafka delivery. |
| API idempotency | Optional `Idempotency-Key` scoped to tenant + user; PostgreSQL unique key and request SHA-256; same key/body returns original response; different body returns 409. | Repeat booking and concurrent conflict test. |
| Consumer idempotency | Deduplication ledger and notification update in the same DB transaction; commit Kafka offset only after success. | Duplicate replay; forced DB rollback and redrive. |
| Retry & DLT | Relay retries durable rows with capped exponential backoff; consumer retries transient exceptions 3 times after initial attempt; invalid events go directly to DLT. | Fault-injected DB projection failure. |
| Replay | Tenant-admin-only list + single-event replay from durable archive; unchanged event ID; audit intent. | HTTP authorization and re-delivery tests. |
| Tenant isolation | Immutable tenant via authenticated DB principal and signed JWT binding; scoped queries, composite foreign keys and cache keys. | Cross-tenant HTTP, appointment and doctor tests. |
| Booking concurrency | PostgreSQL partial unique active-slot index; pessimistic cancel lock; cancelled slots reusable. | 8-way contention and rebooking test. |
| Observability | Actuator liveness/readiness, Prometheus metrics, alert rules, Grafana dashboard; OTel traces to Jaeger in Compose. | Dashboard/config supplied; integration tests assert processing counters. |
| Scalability | Multi-replica relay lock and group consumer; Redis cache-aside for directory, no cache for availability. | Concurrent end-to-end test; Kubernetes demo manifests. |
| Performance | Actual embedded Kafka/PostgreSQL test plus HTTP benchmark script. | See [results and limitations](docs/VALIDATION.md). |

## Run with Docker Compose

Prerequisites: Docker with Compose v2, Git and at least 6 GB available RAM (Kafka, PostgreSQL and observability stack).

```bash
git clone https://github.com/bairavharishkv/healthcareplatform.git
cd healthcareplatform
cp .env.example .env
# Generate a local secret (replace the blank line in .env).
export JWT_SECRET="$(openssl rand -hex 32)"
docker compose up --build -d
docker compose ps
curl http://localhost:8081/actuator/health/readiness
```

Alternatively store the generated secret in the ignored `.env` so subsequent invocations reuse it. The shell variable takes precedence over `.env`. Use the **same** key across replicas. Never commit secrets.

| Component | Local URL |
| --- | --- |
| React UI | http://localhost:3000 |
| REST/OpenAPI | http://localhost:8080/swagger-ui.html |
| Health and metrics | http://localhost:8081/actuator/health and /actuator/prometheus |
| Prometheus | http://localhost:9090 |
| Grafana | http://localhost:3001 (default demo login admin/admin; change promptly) |
| Jaeger | http://localhost:16686 |

Compose binds published ports to loopback. Fresh PostgreSQL initializes via Flyway. Existing installations must follow the migration guide below; **do not remove volumes to upgrade**.

### Demonstration workflow

1. Register a synthetic account in Alpha Health and one in Beta Health. Each directory contains different doctors.
2. Book an available weekday slot. The API returns after committing the database transaction, independently of the Kafka relay. UI reports notification queued, not delivered.
3. Open appointment details → Events; refresh until status is `PROCESSED` (simulated notification projection, not an actual SMS/email).
4. Cancel and rebook the slot. Duplicate cancel does not produce another cancellation event.
5. Admin replay: use the operator instructions in [the runbook](docs/RUNBOOK.md). Replaying a processed event increases duplicate delivery metrics, not projection count.
6. Run the load generator. Inspect p95 latency, throughput, completion ratio and dashboard counters.

### API example

```bash
curl -s -X POST http://localhost:8080/api/auth/register \
  -H 'Content-Type: application/json' \
  -d '{"name":"Synthetic Demo","email":"synthetic@example.invalid","password":"Demo-password-123!","tenantId":"demo-alpha"}'
# Set TOKEN to the returned data.token.
curl -s http://localhost:8080/api/doctors -H "Authorization: Bearer $TOKEN"
# Use the returned doctor ID and an available future weekday slot:
curl -s -X POST http://localhost:8080/api/appointments \
  -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' \
  -H 'Idempotency-Key: demo-booking-1' \
  -d '{"doctorId":"REPLACE_WITH_DOCTOR_UUID","appointmentDate":"REPLACE_WITH_AVAILABLE_DATE","startTime":"09:00:00"}'
```

Patients can only access their own appointments and their tenant's doctor directory. Public enrollment exists strictly for the two synthetic demo organizations; set `DEMO_ENROLLMENT=false` for closed enrollment. Current email identifiers are globally unique; production identity management should use an IdP and explicit provisioning.

## Tests and measurable reliability

```bash
cd spring-boot-service
mvn -B -ntp verify
cd ../frontend
npm ci && npm run build
cd ..
python3 benchmark/run.py --requests 100 --concurrency 10
```

The integration suite starts PostgreSQL and a real embedded KRaft Kafka cluster (no Docker required; supported non-root OS and available ports required). Test dependencies download platform-specific Postgres binaries. It uses Redis-unavailable fallback intentionally. HTTP benchmark targets a disposable Compose stack and retries no failed bookings automatically; output captures errors, latency and actual PROCESSED records. Run benchmark multiple times, report configuration/results/variance; do not equate a local run to an SLA.

## Kubernetes (local kind example)

Prerequisites: kind, kubectl, Docker and a default StorageClass. The provided manifests show two API replicas, graceful startup/readiness/liveness, resource sizing, HPA, PDB, PVC-backed single-node Kafka and PostgreSQL, Redis and frontend. HPA requires Metrics Server.

```bash
kind create cluster --name healthcare
docker build -t healthcare-api:enterprise spring-boot-service
docker build -t healthcare-frontend:enterprise frontend
kind load docker-image healthcare-api:enterprise healthcare-frontend:enterprise --name healthcare
kubectl create namespace healthcare
kubectl -n healthcare create secret generic platform-secrets \
  --from-literal=jwt-secret="$(openssl rand -hex 32)" \
  --from-literal=postgres-password="$(openssl rand -hex 24)"
kubectl apply -f k8s/platform.yaml
kubectl -n healthcare rollout status deploy/healthcare-api --timeout=300s
kubectl -n healthcare port-forward svc/frontend 3000:80
# Separate shell:
kubectl -n healthcare port-forward svc/spring-boot-service 8080:8080 8081:8081
```

Kubernetes manifests do not install an observability operator; use pod scrape annotations with your monitoring stack, set OTLP endpoint/export flags when a collector is installed, or use Compose for the included dashboards. Production requires multi-broker Kafka, HA PostgreSQL/Redis, managed secrets, TLS/mTLS/ACLs, network policy, backups, testing and observability retention.

## Architecture decisions

- [Design, guarantees and trade-offs](docs/ARCHITECTURE.md)
- [Operations, safe migration and failure drills](docs/RUNBOOK.md)
- [Validation summary and benchmark evidence](docs/VALIDATION.md)
- [HTTP load generator](benchmark/run.py)
- [CI workflow](.github/workflows/ci.yml)

Original Python worker is retained as legacy reference only. The Java transactional consumer now owns the v2 topic. Do not run the legacy worker alongside the new stack or point it to v2.

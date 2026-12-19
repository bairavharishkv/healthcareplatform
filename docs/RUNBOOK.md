# Operational runbook

## Existing PostgreSQL migration

1. Back up and test restoring the existing database first. Quiesce writes; stop the legacy Java and Python services.
2. V1 recreates the original schema for an empty database; V2 assigns legacy users, doctors and appointments to demo-alpha, adds tenant FKs, active-slot uniqueness and durable event tables. Existing records have no event_id; old PENDING notification rows are legacy and not automatically replayable. Existing tokens lack a tenant claim; sign in again.
3. On a database verified to match the original `docker/init.sql` (including all five tables), set `SPRING_FLYWAY_BASELINE_ON_MIGRATE=true` for the **first migration only**; default baseline version 1. Revert after migration. Never baseline an unknown schema. Validate Flyway history and cross-tenant constraints before opening traffic. Retain backups and a rollback plan; V2 changes are not backward-compatible with legacy binaries.
4. Old Kafka messages remain on the old topic; do not copy them into appointment-events.v2 or restart legacy worker. Reconcile historical PENDING notifications separately. Test migration under a production-like restored snapshot.

## Admin and replay

There is no public admin registration. For local synthetic demo only, register a patient, then promote its role using a privileged local operator SQL command:
```bash
docker compose exec postgres psql -U healthcare_user -d healthcare_db \
  -c "UPDATE users SET role='ADMIN' WHERE email='synthetic@example.invalid' AND tenant_id='demo-alpha';"
```
Sign in and set TOKEN to the resulting bearer token. Retrieve tenant-only published/outbox metadata:
```bash
curl -s http://localhost:8080/api/admin/events -H "Authorization: Bearer $TOKEN"
curl -s -X POST http://localhost:8080/api/admin/events/EVENT_UUID/replay -H "Authorization: Bearer $TOKEN"
```
Replay returns PUBLISHED only after acknowledgement, or 503 UNCONFIRMED (can safely retry). Audit records intent, not guaranteed delivery. Replay one event at a time; no arbitrary offsets, cross-tenant replay, or unbounded bulk command. For a projection already processed replay is a no-op. It does not rebuild a deleted projection or reset the deduplication ledger. No direct DLT payload override.

## Failure drill (disposable Compose stack only)

- Stop Kafka: `docker compose stop kafka`. Book a free slot; confirm API returns 201 and outbox pending rises. Wait for retry and check retry counters.
- Restore Kafka: `docker compose start kafka`. Poll event status until processed and backlog drains. Check exactly one processed row per event. Repeat with a restart of the API mid-delivery; duplicate sends are possible and expected.
- Stop Redis: `docker compose stop redis`. Directory still serves via PostgreSQL; availability/booking unaffected. Start Redis and observe cache misses/hits.
- Inspect dead-letter queue locally:
  ```bash
  docker compose exec kafka /opt/kafka/bin/kafka-console-consumer.sh \
    --bootstrap-server kafka:29092 --topic appointment-events.v2.DLT --from-beginning --timeout-ms 5000
  ```
  Use only synthetic events; quarantine records may contain unexpected payloads and exception metadata. Fix the cause, confirm archive metadata, invoke tenant-admin replay. A malformed/unknown event cannot be redriven via the admin API.
- Integration suite includes a targeted database trigger failure to demonstrate retry, real DLT publication and replay; don't deploy fault injection into production.

## Indicators

- `platform_outbox_pending`, `platform_outbox_oldest_seconds`: backlog and maximum age. -1 means DB metric unavailable.
- `platform_outbox_retries_total`, `platform_outbox_published_total`: relay activity.
- `platform_notification_processed_total`, `platform_notification_duplicates_total`, `platform_notification_deadletters_total`: processing outcomes. Counts are in-process counters; use SQL for durable reconciliation.
- `platform_notification_pending`: valid v2 notification backlog. Excludes legacy null event IDs.
- HTTP p95 / error ratio and cache hit/miss. HTTP success is not event completion. Alert rules are example thresholds, not contractual SLA. Configure Alertmanager separately for paging.

Reconcile with SQL (read-only) on disposable environment:
```sql
SELECT count(*) AS total, count(published_at) AS published FROM outbox_events;
SELECT status,count(*) FROM notification_events WHERE event_id IS NOT NULL GROUP BY status;
SELECT count(*) FROM processed_events;
SELECT tenant_id, count(*) FROM replay_audit GROUP BY tenant_id;
```

Kafka consumer lag is inspectable using kafka-consumer-groups.sh --describe for healthcare-notifications-v2; dedicated lag exporter is a production enhancement.

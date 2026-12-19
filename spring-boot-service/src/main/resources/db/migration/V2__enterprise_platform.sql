-- Existing legacy records are assigned to demo-alpha; all new writes carry a tenant.
CREATE TABLE tenants (id VARCHAR(64) PRIMARY KEY, name VARCHAR(255) NOT NULL, public_enrollment BOOLEAN NOT NULL DEFAULT FALSE);
INSERT INTO tenants VALUES ('demo-alpha','Alpha Health (synthetic)',true), ('demo-beta','Beta Health (synthetic)',true);

ALTER TABLE users ADD COLUMN tenant_id VARCHAR(64) NOT NULL DEFAULT 'demo-alpha' REFERENCES tenants(id);
ALTER TABLE doctors ADD COLUMN tenant_id VARCHAR(64) NOT NULL DEFAULT 'demo-alpha' REFERENCES tenants(id);
ALTER TABLE appointments ADD COLUMN tenant_id VARCHAR(64) NOT NULL DEFAULT 'demo-alpha' REFERENCES tenants(id);
ALTER TABLE users ADD CONSTRAINT users_tenant_id_unique UNIQUE(tenant_id,id);
ALTER TABLE doctors ADD CONSTRAINT doctors_tenant_id_unique UNIQUE(tenant_id,id);
ALTER TABLE appointments ADD CONSTRAINT appointments_tenant_id_unique UNIQUE(tenant_id,id);
ALTER TABLE appointments ADD CONSTRAINT appointments_tenant_user_fk FOREIGN KEY(tenant_id,user_id) REFERENCES users(tenant_id,id);
ALTER TABLE appointments ADD CONSTRAINT appointments_tenant_doctor_fk FOREIGN KEY(tenant_id,doctor_id) REFERENCES doctors(tenant_id,id);
ALTER TABLE appointments DROP CONSTRAINT unique_doctor_slot;
CREATE UNIQUE INDEX unique_active_doctor_slot ON appointments(tenant_id,doctor_id,appointment_date,start_time) WHERE status <> 'CANCELLED';
CREATE INDEX appointments_tenant_user_date ON appointments(tenant_id,user_id,appointment_date DESC);
CREATE INDEX doctors_tenant ON doctors(tenant_id);
INSERT INTO doctors (tenant_id,name,specialization,email,phone)
VALUES ('demo-beta','Dr. Demo Rao','General Medicine','doctor.beta@example.invalid',NULL);

-- Events use stable UUIDs and minimized payloads (no contact details or notes).
CREATE TABLE outbox_events (
  sequence BIGSERIAL PRIMARY KEY, event_id UUID NOT NULL UNIQUE, tenant_id VARCHAR(64) NOT NULL,
  appointment_id UUID NOT NULL, event_type VARCHAR(100) NOT NULL,
  payload JSONB NOT NULL, created_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
  published_at TIMESTAMPTZ, attempts INTEGER NOT NULL DEFAULT 0,
  next_attempt_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
  FOREIGN KEY(tenant_id,appointment_id) REFERENCES appointments(tenant_id,id),
  UNIQUE(tenant_id,event_id)
);
CREATE INDEX outbox_pending ON outbox_events(next_attempt_at,sequence) WHERE published_at IS NULL;
CREATE INDEX outbox_aggregate ON outbox_events(tenant_id,appointment_id,sequence) WHERE published_at IS NULL;
CREATE INDEX outbox_tenant_recent ON outbox_events(tenant_id,sequence DESC);
ALTER TABLE notification_events ADD COLUMN event_id UUID UNIQUE REFERENCES outbox_events(event_id);
CREATE TABLE processed_events (
  tenant_id VARCHAR(64) NOT NULL, event_id UUID NOT NULL, processed_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
  PRIMARY KEY(tenant_id,event_id), FOREIGN KEY(tenant_id,event_id) REFERENCES outbox_events(tenant_id,event_id)
);
CREATE TABLE booking_idempotency (
  tenant_id VARCHAR(64) NOT NULL, user_id UUID NOT NULL, request_key VARCHAR(128) NOT NULL, request_hash VARCHAR(64) NOT NULL,
  response JSONB, created_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
  PRIMARY KEY(tenant_id,user_id,request_key), FOREIGN KEY(tenant_id,user_id) REFERENCES users(tenant_id,id)
);
CREATE TABLE replay_audit (
  id BIGSERIAL PRIMARY KEY, tenant_id VARCHAR(64) NOT NULL, event_id UUID NOT NULL, requested_by UUID NOT NULL,
  requested_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
  FOREIGN KEY(tenant_id,event_id) REFERENCES outbox_events(tenant_id,event_id),
  FOREIGN KEY(tenant_id,requested_by) REFERENCES users(tenant_id,id)
);
-- Remove defaults to prevent accidental unscoped insertion.
ALTER TABLE users ALTER COLUMN tenant_id DROP DEFAULT;
ALTER TABLE doctors ALTER COLUMN tenant_id DROP DEFAULT;
ALTER TABLE appointments ALTER COLUMN tenant_id DROP DEFAULT;

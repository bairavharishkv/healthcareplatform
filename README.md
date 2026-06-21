# 🏥 Healthcare Appointment Platform

A production-style healthcare appointment management system built with Spring Boot, Python, Kafka, PostgreSQL, and React/Vite.

---

## 🏗 Architecture

```
┌─────────────────────────────────────────────────────────────────┐
│                        React/Vite Frontend                       │
│          (Dashboard · Book · My Appointments · Detail)           │
└────────────────────────────┬────────────────────────────────────┘
                             │ REST / JWT
┌────────────────────────────▼────────────────────────────────────┐
│                   Spring Boot Service (:8080)                    │
│   Auth · Appointment · Doctor · Slot APIs + Swagger UI           │
│   JWT Security · Validation · Exception Handling                 │
└──────────┬──────────────────────────────┬───────────────────────┘
           │ JPA/Hibernate                │ Kafka Producer
           ▼                              ▼
┌─────────────────┐          ┌────────────────────────────────────┐
│   PostgreSQL    │          │           Kafka Broker              │
│  (healthcare_db)│          │   Topic: appointment-events         │
│                 │          │   Topic: notification-status        │
│ - users         │          └──────────────┬─────────────────────┘
│ - doctors       │                         │ Kafka Consumer
│ - appointments  │          ┌──────────────▼─────────────────────┐
│ - appt_logs     │          │      Python Notification Worker     │
│ - notif_events  │◄─────────│  Consumes events · Sends email/SMS  │
└─────────────────┘          │  Updates notification_events table  │
                             └────────────────────────────────────┘
```

---

## 🚀 Quick Start (Docker — Recommended)

### Prerequisites
- Docker Desktop 4.x+
- Docker Compose v2+

### 1. Clone & Start
```bash
git clone <your-repo-url>
cd healthcare-platform
docker compose up --build
```

All 6 services start automatically:
| Service | URL |
|---|---|
| Frontend | http://localhost:3000 |
| Spring Boot API | http://localhost:8080 |
| Swagger UI | http://localhost:8080/swagger-ui.html |
| PostgreSQL | localhost:5432 |
| Kafka | localhost:9092 |

---

## 🛠 Local Development (Without Docker)

### Prerequisites
- Java 17+
- Maven 3.8+
- Python 3.10+
- PostgreSQL 15+
- Kafka 3.x (or use the docker-compose for infra only)

### Start infra only
```bash
docker compose up postgres kafka zookeeper -d
```

### Spring Boot
```bash
cd spring-boot-service
mvn spring-boot:run
```

### Python Worker
```bash
cd python-worker
pip install -r requirements.txt
KAFKA_BOOTSTRAP_SERVERS=localhost:9092 \
DATABASE_URL=postgresql://healthcare_user:healthcare_pass@localhost:5432/healthcare_db \
python worker.py
```

### Frontend
```bash
cd frontend
npm install
npm run dev
# Opens at http://localhost:5173
```

---

## 📡 API Reference

### Authentication
| Method | Endpoint | Description |
|---|---|---|
| POST | `/api/auth/register` | Register new patient |
| POST | `/api/auth/login` | Login, returns JWT |

### Doctors
| Method | Endpoint | Description |
|---|---|---|
| GET | `/api/doctors` | List all doctors |
| GET | `/api/doctors/{id}/slots?date=YYYY-MM-DD` | Available time slots |

### Appointments *(JWT required)*
| Method | Endpoint | Description |
|---|---|---|
| POST | `/api/appointments` | Book appointment |
| GET | `/api/appointments` | Get user's appointments |
| GET | `/api/appointments/{id}` | Get appointment details |
| DELETE | `/api/appointments/{id}` | Cancel appointment |
| GET | `/api/appointments/{id}/logs` | Audit log history |
| GET | `/api/appointments/{id}/events` | Kafka notification events |

### Sample cURL
```bash
# Register
curl -X POST http://localhost:8080/api/auth/register \
  -H "Content-Type: application/json" \
  -d '{"name":"Bairav Harish","email":"bairav@test.com","password":"pass123","phone":"+91-9876543210"}'

# Login
TOKEN=$(curl -s -X POST http://localhost:8080/api/auth/login \
  -H "Content-Type: application/json" \
  -d '{"email":"bairav@test.com","password":"pass123"}' | python3 -c "import sys,json; print(json.load(sys.stdin)['data']['token'])")

# Get doctors
curl http://localhost:8080/api/doctors

# Get slots
curl "http://localhost:8080/api/doctors/{DOCTOR_ID}/slots?date=2026-06-20"

# Book appointment
curl -X POST http://localhost:8080/api/appointments \
  -H "Authorization: Bearer $TOKEN" \
  -H "Content-Type: application/json" \
  -d '{"doctorId":"{DOCTOR_ID}","appointmentDate":"2026-06-20","startTime":"09:00:00","notes":"Regular checkup"}'
```

---

## 🗄 Database Schema

```sql
users              -- Patient accounts (UUID PK, email unique, BCrypt password)
doctors            -- Doctor profiles (specialization, slot config, working hours)
appointments       -- Bookings (unique constraint on doctor+date+startTime)
appointment_logs   -- Full audit trail (action, old/new status, timestamp)
notification_events-- Kafka processing status (PENDING → PROCESSED/FAILED)
```

---

## 🔄 Event-Driven Workflow

```
1. User books via React UI
2. Spring Boot validates + saves to PostgreSQL (status: BOOKED)
3. Spring Boot publishes AppointmentEvent to Kafka topic: appointment-events
4. Python worker consumes event:
   a. Sends email notification (simulated)
   b. Sends SMS notification (simulated)
   c. Updates notification_events table (PENDING → PROCESSED)
   d. Publishes status to notification-status topic
5. React UI polls /appointments/{id}/events to show processing status live
```

---

## 🔐 Security

- **JWT Bearer Token** authentication (HS256, 24h expiry)
- **BCrypt** password hashing
- **CORS** configured for development
- **Input validation** via Jakarta Validation
- **User isolation** — users can only access their own appointments
- **Concurrent booking protection** via DB unique constraint + application-level check

---

## 🐳 Production Considerations

- Replace simulated email/SMS in Python worker with **SendGrid / AWS SES / Twilio**
- Add **Kafka Dead Letter Queue** for failed events
- Enable **Spring Boot Actuator** + Prometheus metrics
- Use **Kubernetes** Horizontal Pod Autoscaler for Spring Boot
- Add **Redis** for JWT token blacklist (logout)
- Enable **SSL/TLS** via Let's Encrypt or AWS ACM
- Use **AWS RDS** for PostgreSQL + **MSK** for Kafka

---

## 📁 Project Structure

```
healthcare-platform/
├── docker-compose.yml
├── docker/
│   └── init.sql                     # DB schema + seed data
├── spring-boot-service/
│   ├── Dockerfile
│   ├── pom.xml
│   └── src/main/java/com/healthcare/
│       ├── HealthcareApplication.java
│       ├── config/                  # Security, Kafka, OpenAPI
│       ├── controller/              # REST controllers
│       ├── dto/                     # Request/Response DTOs
│       ├── entity/                  # JPA entities
│       ├── event/                   # Kafka event models
│       ├── exception/               # Custom exceptions + handler
│       ├── repository/              # Spring Data JPA repos
│       └── service/                 # Business logic
├── python-worker/
│   ├── Dockerfile
│   ├── requirements.txt
│   └── worker.py                    # Kafka consumer + notification processor
└── frontend/
    ├── Dockerfile
    ├── nginx.conf
    ├── vite.config.js
    └── src/
        ├── App.jsx
        ├── context/AuthContext.jsx
        ├── services/api.js
        ├── components/Layout.jsx
        └── pages/
            ├── Login.jsx
            ├── Register.jsx
            ├── Dashboard.jsx
            ├── BookAppointment.jsx  # Step-by-step with live event status
            ├── MyAppointments.jsx
            └── AppointmentDetail.jsx # Kafka events + audit logs
```

---

## 🧪 Running Tests

```bash
cd spring-boot-service
mvn test
```

---

## 📊 Evaluation Checklist

| Requirement | Status |
|---|---|
| Spring Boot backend | ✅ |
| Python worker service | ✅ |
| Kafka event-driven communication | ✅ |
| PostgreSQL database | ✅ |
| JWT authentication | ✅ |
| Register / Login | ✅ |
| Book / Cancel / Fetch appointments | ✅ |
| Available slot detection | ✅ |
| Duplicate booking prevention | ✅ |
| Concurrent request handling | ✅ |
| Appointment logs / audit trail | ✅ |
| Swagger API docs | ✅ |
| React frontend with booking UI | ✅ |
| Event processing status on UI | ✅ |
| Docker Compose deployment | ✅ |
| Clean architecture | ✅ |

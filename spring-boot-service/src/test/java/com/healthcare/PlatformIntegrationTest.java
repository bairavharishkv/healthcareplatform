package com.healthcare;

import com.healthcare.config.KafkaConfig;
import com.healthcare.dto.AppointmentDTOs.*;
import com.healthcare.dto.AuthDTOs.*;
import com.healthcare.entity.User;
import com.healthcare.event.AppointmentEvent;
import com.healthcare.repository.UserRepository;
import com.healthcare.service.*;
import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertThrows;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT, properties={
    "jwt.secret=integration-test-signing-key-which-is-long-enough",
    "platform.demo-enrollment=true","management.server.port=0",
    "spring.data.redis.port=1","platform.outbox.poll-ms=100",
    "spring.kafka.admin.fail-fast=true"})
@EmbeddedKafka(partitions=3, topics={KafkaConfig.APPOINTMENT_EVENTS_TOPIC,KafkaConfig.DEAD_LETTER_TOPIC},
    bootstrapServersProperty="spring.kafka.bootstrap-servers",kraft=true)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
@org.springframework.test.annotation.DirtiesContext(classMode=org.springframework.test.annotation.DirtiesContext.ClassMode.AFTER_CLASS)
class PlatformIntegrationTest {
    static EmbeddedPostgres pg;
    static {
        try { pg=EmbeddedPostgres.builder().setPort(0).setServerConfig("unix_socket_directories","").start(); }
        catch (Exception e) { throw new ExceptionInInitializerError(e); }
    }
    @DynamicPropertySource static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url",()->pg.getJdbcUrl("postgres","postgres"));
        r.add("spring.datasource.username",()->"postgres");
        r.add("spring.datasource.password",()->"");
    }
    // EmbeddedPostgres installs a shutdown hook; the test context is closed before its process exits.

    @Autowired JdbcTemplate jdbc;
    @Autowired AuthService auth;
    @Autowired UserRepository users;
    @Autowired AppointmentService appointments;
    @Autowired EventArchive archive;
    @Autowired TestRestTemplate http;
    @Autowired KafkaTemplate<String,String> kafka;
    @Autowired com.healthcare.security.JwtUtil jwt;
    @Autowired org.springframework.transaction.support.TransactionTemplate tx;
    @Autowired io.micrometer.core.instrument.MeterRegistry meters;

    User create(String tenant) {
        var response=auth.register(RegisterRequest.builder().name("Synthetic").email(UUID.randomUUID()+"@example.invalid")
            .password("StrongDemoPassword!").tenantId(tenant).build());
        return users.findById(response.getUserId()).orElseThrow();
    }
    UUID doctor(String tenant) { return jdbc.queryForObject("SELECT id FROM doctors WHERE tenant_id=? ORDER BY name LIMIT 1",UUID.class,tenant); }
    LocalDate date(int offset) {
        LocalDate d=LocalDate.now().plusDays(offset);
        while (d.getDayOfWeek()==DayOfWeek.SATURDAY || d.getDayOfWeek()==DayOfWeek.SUNDAY) d=d.plusDays(1);
        return d;
    }
    BookingRequest booking(String tenant,int offset,LocalTime slot) {
        return BookingRequest.builder().doctorId(doctor(tenant)).appointmentDate(date(offset)).startTime(slot).build();
    }
    long count(String sql,Object... args) { return jdbc.queryForObject(sql,Long.class,args); }
    UUID event(UUID apt,String type) { return jdbc.queryForObject("SELECT event_id FROM outbox_events WHERE appointment_id=? AND event_type=?",UUID.class,apt,type); }
    void processed(UUID event) { await().atMost(Duration.ofSeconds(30)).untilAsserted(()->assertThat(count("SELECT count(*) FROM processed_events WHERE event_id=?",event)).isEqualTo(1)); }
    void published(UUID event) { await().atMost(Duration.ofSeconds(30)).untilAsserted(()->assertThat(count("SELECT count(*) FROM outbox_events WHERE event_id=? AND published_at IS NOT NULL",event)).isEqualTo(1)); }

    @Test @Order(1)
    void tenantIsolationAndIdempotencyAndReplay() throws Exception {
        User a=create("demo-alpha"), b=create("demo-beta");
        var req=booking("demo-alpha",5,LocalTime.of(9,0));
        var first=appointments.bookAppointment(a,req,"same-key");
        var replay=appointments.bookAppointment(a,req,"same-key");
        assertThat(replay.getId()).isEqualTo(first.getId());
        req.setNotes("different");
        assertThrows(com.healthcare.exception.ConflictException.class,()->appointments.bookAppointment(a,req,"same-key"));
        assertThrows(com.healthcare.exception.ResourceNotFoundException.class,()->appointments.bookAppointment(b,req,"other"));
        assertThrows(com.healthcare.exception.ResourceNotFoundException.class,()->appointments.getAppointmentById(first.getId(),b));
        assertThat(appointments.getAllDoctors(b)).allMatch(d->d.getId().equals(doctor("demo-beta")));
        UUID eid=event(first.getId(),"BOOKED"); processed(eid); published(eid);
        var crossHeaders=new HttpHeaders();
        crossHeaders.setBearerAuth(jwt.generateToken(b));
        crossHeaders.set("X-Tenant-Id","demo-alpha");
        assertThat(http.exchange("/api/appointments/"+first.getId(),HttpMethod.GET,new HttpEntity<>(crossHeaders),String.class)
            .getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(http.exchange("/api/admin/events/"+eid+"/replay",HttpMethod.POST,new HttpEntity<>(crossHeaders),String.class)
            .getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        jdbc.update("UPDATE users SET role='ADMIN' WHERE id=?",b.getId());
        assertThat(http.exchange("/api/admin/events/"+eid+"/replay",HttpMethod.POST,new HttpEntity<>(crossHeaders),String.class)
            .getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        jdbc.update("UPDATE users SET role='ADMIN' WHERE id=?",a.getId());
        var adminHeaders=new HttpHeaders();adminHeaders.setBearerAuth(jwt.generateToken(a));
        assertThat(http.exchange("/api/admin/events/"+eid+"/replay",HttpMethod.POST,new HttpEntity<>(adminHeaders),String.class)
            .getStatusCode()).isEqualTo(HttpStatus.OK);
        await().atMost(Duration.ofSeconds(15)).untilAsserted(()->assertThat(meters.counter("platform.notification.duplicates").count()).isGreaterThan(0));
        assertThat(count("SELECT count(*) FROM processed_events WHERE event_id=?",eid)).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM notification_events WHERE event_id=? AND status='PROCESSED'",eid)).isEqualTo(1);
        appointments.cancelAppointment(first.getId(),a);
        appointments.cancelAppointment(first.getId(),a);
        assertThat(count("SELECT count(*) FROM outbox_events WHERE appointment_id=? AND event_type='CANCELLED'",first.getId())).isEqualTo(1);
        req.setNotes(null);
        assertThat(appointments.bookAppointment(a,req,"new-key").getId()).isNotEqualTo(first.getId());
    }

    @Test @Order(2)
    void concurrentSlotWinnerAndOutboxAtomicity() throws Exception {
        User a=create("demo-alpha");
        var r=booking("demo-alpha",14,LocalTime.of(10,0));
        try(var pool=Executors.newFixedThreadPool(8)) {
            var jobs=new ArrayList<Callable<Boolean>>();
            for(int i=0;i<8;i++) jobs.add(()->{
                try { appointments.bookAppointment(a,r,UUID.randomUUID().toString()); return true; }
                catch(org.springframework.dao.DataIntegrityViolationException e) { return false; }
            });
            long wins=0; for(var result:pool.invokeAll(jobs)) if(result.get()) wins++;
            assertThat(wins).isEqualTo(1);
        }
        assertThat(count("SELECT count(*) FROM appointments WHERE user_id=?",a.getId())).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM outbox_events WHERE appointment_id IN (SELECT id FROM appointments WHERE user_id=?)",a.getId())).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM booking_idempotency WHERE user_id=?",a.getId())).isEqualTo(1);
    }

    @Test @Order(3)
    void failureRetryDeadLetterAndRedrive() throws Exception {
        User a=create("demo-beta");
        // A real transaction failure on the projection simulates a poison/dependency failure.
        // Scope the trigger to this appointment via type and tenant so unrelated events still succeed.
        jdbc.execute("""
            CREATE FUNCTION fail_demo_notification() RETURNS trigger LANGUAGE plpgsql AS $$
            BEGIN
              IF NEW.appointment_id IN (SELECT id FROM appointments WHERE tenant_id='demo-beta')
              THEN RAISE EXCEPTION 'injected synthetic failure'; END IF;
              RETURN NEW;
            END $$;
            """);
        jdbc.execute("CREATE TRIGGER demo_fault BEFORE UPDATE ON notification_events FOR EACH ROW EXECUTE FUNCTION fail_demo_notification()");
        UUID eid;
        try {
            var appointment=appointments.bookAppointment(a,booking("demo-beta",21,LocalTime.of(11,0)),"fault-key");
            eid=event(appointment.getId(),"BOOKED"); published(eid);
            await().atMost(Duration.ofSeconds(30)).untilAsserted(()->assertThat(meters.counter("platform.notification.deadletters").count()).isGreaterThan(0));
            assertThat(count("SELECT count(*) FROM processed_events WHERE event_id=?",eid)).isZero();
        } finally { jdbc.execute("DROP TRIGGER demo_fault ON notification_events"); jdbc.execute("DROP FUNCTION fail_demo_notification()"); }
        String payload=archive.publishedPayload(a.getTenantId(),eid);
        kafka.send(KafkaConfig.APPOINTMENT_EVENTS_TOPIC,archive.decode(payload).key(),payload).get(10,TimeUnit.SECONDS);
        processed(eid);
        assertThat(count("SELECT count(*) FROM notification_events WHERE event_id=? AND status='PROCESSED'",eid)).isEqualTo(1);
    }

    @Test @Order(4)
    void durableOutboxRetryAfterProducerFailure() {
        User a=create("demo-alpha");
        @SuppressWarnings("unchecked") KafkaTemplate<String,String> broken =
            org.mockito.Mockito.mock(KafkaTemplate.class);
        org.mockito.Mockito.when(broken.send(org.mockito.ArgumentMatchers.anyString(),
            org.mockito.ArgumentMatchers.anyString(),org.mockito.ArgumentMatchers.anyString()))
            .thenReturn(CompletableFuture.failedFuture(new IllegalStateException("Synthetic broker failure")));
        var relay=new OutboxRelay(jdbc,broken,archive,tx,meters);
        org.springframework.test.util.ReflectionTestUtils.setField(relay,"batchSize",1);
        // Outer transaction makes the new outbox row invisible to the scheduled relay until the
        // simulated failure and its durable backoff update have both committed.
        UUID eventId=tx.execute(status->{
            var booked=appointments.bookAppointment(a,booking("demo-alpha",28,LocalTime.of(12,0)),"broker-fault");
            UUID id=event(booked.getId(),"BOOKED");
            relay.poll();
            assertThat(count("SELECT count(*) FROM outbox_events WHERE event_id=? AND attempts=1 AND published_at IS NULL",id)).isEqualTo(1);
            assertThat(count("SELECT count(*) FROM processed_events WHERE event_id=?",id)).isZero();
            return id;
        });
        published(eventId);
        processed(eventId);
        assertThat(count("SELECT count(*) FROM outbox_events WHERE event_id=? AND attempts=1",eventId)).isEqualTo(1);
    }

    @Test @Order(5)
    void concurrentMeasuredEndToEnd() throws Exception {
        User a=create("demo-alpha"); int n=40;
        long begin=System.nanoTime();
        List<UUID> ids=new ArrayList<>();
        try(var pool=Executors.newFixedThreadPool(8)) {
            List<Callable<UUID>> jobs=new ArrayList<>();
            for(int i=0;i<n;i++) {
                final int j=i;
                jobs.add(()->appointments.bookAppointment(a,booking("demo-alpha",35+7*(j/16),LocalTime.of(9,0).plusMinutes(30*(j%16))),"benchmark-"+j).getId());
            }
            for(var future:pool.invokeAll(jobs)) ids.add(future.get());
        }
        long bookingMs=TimeUnit.NANOSECONDS.toMillis(System.nanoTime()-begin);
        await().atMost(Duration.ofSeconds(45)).untilAsserted(()->assertThat(count("""
            SELECT count(*) FROM processed_events p JOIN outbox_events o ON p.event_id=o.event_id
            JOIN appointments a ON a.id=o.appointment_id WHERE a.user_id=?
            """,a.getId())).isEqualTo(n));
        long endMs=TimeUnit.NANOSECONDS.toMillis(System.nanoTime()-begin);
        System.out.printf(Locale.ROOT,"BENCHMARK bookings=%d concurrency=8 booking_ms=%d e2e_ms=%d e2e_events_per_second=%.2f completion=100%% %n",n,bookingMs,endMs,n*1000.0/endMs);
        assertThat(ids).doesNotHaveDuplicates();
    }
}

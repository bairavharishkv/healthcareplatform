"""
Healthcare Platform - Python Notification Worker
Consumes appointment events from Kafka and processes notifications
"""

import json
import logging
import os
import time
import uuid
from datetime import datetime
from typing import Dict, Any

import psycopg2
import psycopg2.extras
from kafka import KafkaConsumer, KafkaProducer
from kafka.errors import NoBrokersAvailable

# Configure logging
logging.basicConfig(
    level=logging.INFO,
    format='%(asctime)s [%(name)s] %(levelname)s: %(message)s',
    datefmt='%Y-%m-%d %H:%M:%S'
)
logger = logging.getLogger('healthcare-worker')

# Config from environment
KAFKA_BOOTSTRAP_SERVERS = os.getenv('KAFKA_BOOTSTRAP_SERVERS', 'localhost:9092')
DATABASE_URL = os.getenv('DATABASE_URL', 'postgresql://healthcare_user:healthcare_pass@localhost:5432/healthcare_db')
APPOINTMENT_EVENTS_TOPIC = 'appointment-events'
NOTIFICATION_STATUS_TOPIC = 'notification-status'
GROUP_ID = 'healthcare-python-worker'


def get_db_connection():
    """Create a PostgreSQL connection"""
    conn = psycopg2.connect(DATABASE_URL)
    conn.autocommit = False
    return conn


def create_kafka_consumer(retries: int = 10) -> KafkaConsumer:
    """Create Kafka consumer with retry logic"""
    for attempt in range(retries):
        try:
            consumer = KafkaConsumer(
                APPOINTMENT_EVENTS_TOPIC,
                bootstrap_servers=KAFKA_BOOTSTRAP_SERVERS,
                group_id=GROUP_ID,
                auto_offset_reset='earliest',
                enable_auto_commit=False,
                value_deserializer=lambda v: json.loads(v.decode('utf-8')),
                key_deserializer=lambda k: k.decode('utf-8') if k else None,
                session_timeout_ms=30000,
                heartbeat_interval_ms=10000,
                max_poll_interval_ms=300000,
            )
            logger.info("✅ Kafka consumer connected successfully")
            return consumer
        except NoBrokersAvailable:
            logger.warning(f"⏳ Kafka not available, retrying ({attempt + 1}/{retries})...")
            time.sleep(5)
    raise RuntimeError("Failed to connect to Kafka after multiple retries")


def create_kafka_producer() -> KafkaProducer:
    """Create Kafka producer for status updates"""
    return KafkaProducer(
        bootstrap_servers=KAFKA_BOOTSTRAP_SERVERS,
        value_serializer=lambda v: json.dumps(v, default=str).encode('utf-8'),
        key_serializer=lambda k: k.encode('utf-8') if k else None,
        retries=3,
        acks='all',
    )


def send_email_notification(event: Dict[str, Any]) -> bool:
    """
    Simulate sending email notification.
    In production, integrate with SendGrid / SES / Mailgun.
    """
    event_type = event.get('eventType', 'UNKNOWN')
    user_name = event.get('userName', 'Patient')
    user_email = event.get('userEmail', '')
    doctor_name = event.get('doctorName', 'Doctor')
    appointment_date = event.get('appointmentDate', '')
    start_time = event.get('startTime', '')

    templates = {
        'BOOKED': f"""
📧 EMAIL NOTIFICATION SENT
To: {user_email}
Subject: Appointment Confirmed - {doctor_name}

Dear {user_name},
Your appointment with {doctor_name} has been confirmed for {appointment_date} at {start_time}.
Please arrive 10 minutes early.

Best regards,
Healthcare Platform Team
        """,
        'CANCELLED': f"""
📧 EMAIL NOTIFICATION SENT
To: {user_email}
Subject: Appointment Cancelled

Dear {user_name},
Your appointment with {doctor_name} on {appointment_date} at {start_time} has been cancelled.

Best regards,
Healthcare Platform Team
        """,
    }

    message = templates.get(event_type, f"Appointment event: {event_type}")
    logger.info(message)

    # Simulate network delay
    time.sleep(0.5)
    return True


def send_sms_notification(event: Dict[str, Any]) -> bool:
    """
    Simulate sending SMS notification.
    In production, integrate with Twilio / AWS SNS.
    """
    event_type = event.get('eventType', 'UNKNOWN')
    user_phone = event.get('userPhone', '')
    doctor_name = event.get('doctorName', 'Doctor')
    appointment_date = event.get('appointmentDate', '')
    start_time = event.get('startTime', '')

    if not user_phone:
        logger.info("📵 No phone number provided, skipping SMS")
        return True

    sms_messages = {
        'BOOKED': f"SMS to {user_phone}: Your appointment with {doctor_name} on {appointment_date} at {start_time} is confirmed.",
        'CANCELLED': f"SMS to {user_phone}: Your appointment with {doctor_name} on {appointment_date} has been cancelled.",
    }

    message = sms_messages.get(event_type, f"SMS: Appointment event {event_type}")
    logger.info(f"📱 {message}")
    return True


def update_notification_status(conn, appointment_id: str, event_type: str, status: str, error_msg: str = None):
    """Update the notification event status in the database"""
    try:
        cursor = conn.cursor()
        cursor.execute("""
            UPDATE notification_events
            SET status = %s,
                processed_at = %s,
                error_message = %s
            WHERE appointment_id = %s::uuid
              AND event_type = %s
              AND status = 'PENDING'
        """, (status, datetime.utcnow(), error_msg, appointment_id, event_type))
        conn.commit()
        cursor.close()
        rows_updated = cursor.rowcount
        if rows_updated > 0:
            logger.info(f"✅ Updated notification_events: appointment={appointment_id}, type={event_type}, status={status}")
        else:
            logger.warning(f"⚠️  No pending notification event found for appointment={appointment_id}, type={event_type}")
    except Exception as e:
        conn.rollback()
        logger.error(f"❌ Failed to update notification status: {e}")


def process_event(event: Dict[str, Any], db_conn, producer: KafkaProducer):
    """Main event processing logic"""
    appointment_id = event.get('appointmentId')
    event_type = event.get('eventType')
    event_id = event.get('eventId', str(uuid.uuid4()))

    logger.info(f"🔄 Processing event: type={event_type}, appointmentId={appointment_id}, eventId={event_id}")

    try:
        # Step 1: Send email notification
        email_sent = send_email_notification(event)

        # Step 2: Send SMS notification
        sms_sent = send_sms_notification(event)

        # Step 3: Update status in database
        update_notification_status(db_conn, appointment_id, f"APPOINTMENT_{event_type}", "PROCESSED")

        # Step 4: Publish status update back to Kafka
        status_update = {
            'eventId': event_id,
            'appointmentId': appointment_id,
            'eventType': event_type,
            'status': 'PROCESSED',
            'emailSent': email_sent,
            'smsSent': sms_sent,
            'processedAt': datetime.utcnow().isoformat(),
            'processorId': 'python-worker-1',
        }

        producer.send(
            NOTIFICATION_STATUS_TOPIC,
            key=appointment_id,
            value=status_update
        )
        producer.flush()

        logger.info(f"✅ Event processed successfully: type={event_type}, appointmentId={appointment_id}")

    except Exception as e:
        error_msg = str(e)
        logger.error(f"❌ Failed to process event: type={event_type}, appointmentId={appointment_id}, error={error_msg}")

        # Update status as FAILED
        update_notification_status(db_conn, appointment_id, f"APPOINTMENT_{event_type}", "FAILED", error_msg)

        # Publish failure status
        producer.send(NOTIFICATION_STATUS_TOPIC, key=appointment_id, value={
            'eventId': event_id,
            'appointmentId': appointment_id,
            'eventType': event_type,
            'status': 'FAILED',
            'error': error_msg,
            'processedAt': datetime.utcnow().isoformat(),
        })
        producer.flush()
        raise


def main():
    logger.info("🚀 Healthcare Python Notification Worker starting...")
    logger.info(f"   Kafka: {KAFKA_BOOTSTRAP_SERVERS}")
    logger.info(f"   Topics: {APPOINTMENT_EVENTS_TOPIC} → {NOTIFICATION_STATUS_TOPIC}")

    # Wait for dependent services
    time.sleep(10)

    db_conn = None
    consumer = None
    producer = None

    try:
        # Establish DB connection
        db_conn = get_db_connection()
        logger.info("✅ PostgreSQL connected")

        # Create Kafka consumer and producer
        consumer = create_kafka_consumer()
        producer = create_kafka_producer()
        logger.info("✅ Kafka producer ready")

        logger.info("👂 Listening for appointment events...")

        for message in consumer:
            event = message.value
            logger.info(f"📨 Received message: topic={message.topic}, partition={message.partition}, offset={message.offset}")

            try:
                process_event(event, db_conn, producer)
                # Commit offset after successful processing
                consumer.commit()
            except Exception as e:
                logger.error(f"Event processing failed (offset={message.offset}): {e}")
                # In production: implement dead-letter queue here
                consumer.commit()  # Still commit to avoid infinite retry

    except KeyboardInterrupt:
        logger.info("🛑 Worker shutting down...")
    except Exception as e:
        logger.error(f"Fatal worker error: {e}")
        raise
    finally:
        if consumer:
            consumer.close()
        if producer:
            producer.close()
        if db_conn:
            db_conn.close()
        logger.info("👋 Worker stopped.")


if __name__ == '__main__':
    main()

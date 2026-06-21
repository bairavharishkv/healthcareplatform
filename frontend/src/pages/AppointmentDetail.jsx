import React, { useEffect, useState } from 'react'
import { useParams, useNavigate } from 'react-router-dom'
import { appointmentAPI } from '../services/api'
import { format } from 'date-fns'

const EventTimeline = ({ events }) => {
  if (events.length === 0) return (
    <div style={{ padding: '20px 0', textAlign: 'center', color: 'var(--gray-500)', fontSize: 14 }}>
      No notification events yet
    </div>
  )

  return (
    <div>
      {events.map((e, i) => (
        <div key={e.id} className="event-step">
          <div style={{ position: 'relative', display: 'flex', flexDirection: 'column', alignItems: 'center' }}>
            <div className={`event-dot event-dot-${e.status.toLowerCase()}`} />
            {i < events.length - 1 && (
              <div style={{ position: 'absolute', top: 14, width: 1, height: 'calc(100% + 12px)', background: 'var(--gray-200)' }} />
            )}
          </div>
          <div style={{ flex: 1 }}>
            <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
              <span style={{ fontWeight: 600, fontSize: 13 }}>{e.eventType.replace(/_/g, ' ')}</span>
              <span className={`badge badge-${e.status.toLowerCase()}`}>{e.status}</span>
            </div>
            <div style={{ fontSize: 12, color: 'var(--gray-500)', marginTop: 4 }}>
              Created: {format(new Date(e.createdAt), 'MMM d, yyyy HH:mm:ss')}
            </div>
            {e.processedAt && (
              <div style={{ fontSize: 12, color: 'var(--success)', marginTop: 2 }}>
                ✅ Processed by Python worker: {format(new Date(e.processedAt), 'MMM d, yyyy HH:mm:ss')}
              </div>
            )}
          </div>
        </div>
      ))}
    </div>
  )
}

export default function AppointmentDetail() {
  const { id } = useParams()
  const navigate = useNavigate()
  const [appointment, setAppointment] = useState(null)
  const [logs, setLogs] = useState([])
  const [events, setEvents] = useState([])
  const [loading, setLoading] = useState(true)
  const [cancelling, setCancelling] = useState(false)
  const [activeTab, setActiveTab] = useState('details')

  useEffect(() => {
    Promise.all([
      appointmentAPI.getById(id),
      appointmentAPI.getLogs(id),
      appointmentAPI.getEvents(id),
    ]).then(([apptRes, logsRes, eventsRes]) => {
      setAppointment(apptRes.data.data)
      setLogs(logsRes.data.data || [])
      setEvents(eventsRes.data.data || [])
    }).catch(console.error)
    .finally(() => setLoading(false))
  }, [id])

  // Poll for event updates if any are still pending
  useEffect(() => {
    const hasPending = events.some(e => e.status === 'PENDING')
    if (!hasPending || loading) return
    const timer = setInterval(() => {
      appointmentAPI.getEvents(id).then(r => setEvents(r.data.data || []))
    }, 3000)
    return () => clearInterval(timer)
  }, [events, loading, id])

  const handleCancel = async () => {
    if (!confirm('Are you sure you want to cancel this appointment?')) return
    setCancelling(true)
    try {
      const res = await appointmentAPI.cancel(id)
      setAppointment(res.data.data)
      // Reload logs and events
      const [logsRes, eventsRes] = await Promise.all([
        appointmentAPI.getLogs(id),
        appointmentAPI.getEvents(id),
      ])
      setLogs(logsRes.data.data || [])
      setEvents(eventsRes.data.data || [])
    } catch (e) {
      alert(e.response?.data?.message || 'Cancel failed')
    } finally { setCancelling(false) }
  }

  if (loading) return (
    <div style={{ display: 'flex', justifyContent: 'center', padding: 80 }}>
      <span className="spinner" style={{ width: 32, height: 32 }} />
    </div>
  )

  if (!appointment) return (
    <div className="card" style={{ textAlign: 'center', padding: 40 }}>
      <p>Appointment not found.</p>
    </div>
  )

  const tabs = [
    { key: 'details', label: '📋 Details' },
    { key: 'events', label: `📡 Kafka Events ${events.some(e => e.status === 'PENDING') ? '🔄' : ''}` },
    { key: 'logs', label: '📝 Audit Logs' },
  ]

  return (
    <div style={{ maxWidth: 700, margin: '0 auto' }}>
      {/* Back + header */}
      <button className="btn btn-ghost btn-sm" onClick={() => navigate('/appointments')}
        style={{ marginBottom: 20 }}>← Back to appointments</button>

      <div className="card" style={{ marginBottom: 20 }}>
        <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'flex-start', flexWrap: 'wrap', gap: 12 }}>
          <div>
            <div style={{ display: 'flex', alignItems: 'center', gap: 12, marginBottom: 6 }}>
              <h1 style={{ fontSize: 20, fontWeight: 700 }}>Appointment Details</h1>
              <span className={`badge badge-${appointment.status.toLowerCase()}`}>{appointment.status}</span>
            </div>
            <div style={{ fontSize: 13, color: 'var(--gray-500)' }}>
              ID: <code style={{ background: 'var(--gray-100)', padding: '2px 6px', borderRadius: 4, fontSize: 11 }}>{appointment.id}</code>
            </div>
          </div>
          {(appointment.status === 'BOOKED' || appointment.status === 'CONFIRMED') && (
            <button className="btn btn-danger btn-sm" onClick={handleCancel} disabled={cancelling}>
              {cancelling ? <span className="spinner" style={{ width: 14, height: 14 }} /> : '❌ Cancel Appointment'}
            </button>
          )}
        </div>
      </div>

      {/* Tab nav */}
      <div style={{ display: 'flex', gap: 4, marginBottom: 16, background: 'var(--gray-100)', padding: 4, borderRadius: 10 }}>
        {tabs.map(t => (
          <button key={t.key} onClick={() => setActiveTab(t.key)}
            style={{
              flex: 1, padding: '8px 12px', border: 'none', borderRadius: 8, cursor: 'pointer',
              fontSize: 13, fontWeight: 500, transition: 'all 0.15s',
              background: activeTab === t.key ? 'var(--white)' : 'transparent',
              boxShadow: activeTab === t.key ? 'var(--shadow-sm)' : 'none',
              color: activeTab === t.key ? 'var(--primary)' : 'var(--gray-500)',
            }}>
            {t.label}
          </button>
        ))}
      </div>

      <div className="card">
        {/* Details tab */}
        {activeTab === 'details' && (
          <div style={{ display: 'flex', flexDirection: 'column', gap: 16 }}>
            <div style={{ display: 'grid', gridTemplateColumns: '1fr 1fr', gap: 16 }}>
              <div>
                <div style={{ fontSize: 12, color: 'var(--gray-500)', marginBottom: 4, fontWeight: 500 }}>DOCTOR</div>
                <div style={{ fontWeight: 600 }}>{appointment.doctorName}</div>
                <div style={{ fontSize: 13, color: 'var(--gray-500)' }}>{appointment.specialization}</div>
              </div>
              <div>
                <div style={{ fontSize: 12, color: 'var(--gray-500)', marginBottom: 4, fontWeight: 500 }}>PATIENT</div>
                <div style={{ fontWeight: 600 }}>{appointment.userName}</div>
                <div style={{ fontSize: 13, color: 'var(--gray-500)' }}>{appointment.userEmail}</div>
              </div>
              <div>
                <div style={{ fontSize: 12, color: 'var(--gray-500)', marginBottom: 4, fontWeight: 500 }}>DATE</div>
                <div style={{ fontWeight: 600 }}>{format(new Date(appointment.appointmentDate + 'T00:00:00'), 'MMMM d, yyyy')}</div>
              </div>
              <div>
                <div style={{ fontSize: 12, color: 'var(--gray-500)', marginBottom: 4, fontWeight: 500 }}>TIME</div>
                <div style={{ fontWeight: 600 }}>{appointment.startTime} – {appointment.endTime}</div>
              </div>
              <div>
                <div style={{ fontSize: 12, color: 'var(--gray-500)', marginBottom: 4, fontWeight: 500 }}>BOOKED ON</div>
                <div style={{ fontWeight: 600 }}>{format(new Date(appointment.createdAt), 'MMM d, yyyy HH:mm')}</div>
              </div>
              <div>
                <div style={{ fontSize: 12, color: 'var(--gray-500)', marginBottom: 4, fontWeight: 500 }}>LAST UPDATED</div>
                <div style={{ fontWeight: 600 }}>{format(new Date(appointment.updatedAt), 'MMM d, yyyy HH:mm')}</div>
              </div>
            </div>
            {appointment.notes && (
              <div style={{ padding: '14px 16px', background: 'var(--gray-50)', borderRadius: 8, borderLeft: '3px solid var(--primary)' }}>
                <div style={{ fontSize: 12, color: 'var(--gray-500)', marginBottom: 4, fontWeight: 500 }}>NOTES</div>
                <div style={{ fontSize: 14 }}>{appointment.notes}</div>
              </div>
            )}
          </div>
        )}

        {/* Kafka events tab */}
        {activeTab === 'events' && (
          <div>
            <div style={{ marginBottom: 16 }}>
              <h3 style={{ fontSize: 15, fontWeight: 600 }}>📡 Event-Driven Processing Status</h3>
              <p style={{ fontSize: 13, color: 'var(--gray-500)', marginTop: 4 }}>
                Events published to Kafka and processed by the Python notification worker.
              </p>
            </div>

            {/* Legend */}
            <div style={{ display: 'flex', gap: 16, marginBottom: 16, fontSize: 12 }}>
              {[['pending', '#D97706', 'Queued in Kafka'], ['processed', '#16A34A', 'Processed by Python'], ['failed', '#DC2626', 'Processing failed']].map(([s, c, l]) => (
                <div key={s} style={{ display: 'flex', alignItems: 'center', gap: 6 }}>
                  <div style={{ width: 8, height: 8, borderRadius: '50%', background: c }} />
                  <span style={{ color: 'var(--gray-500)' }}>{l}</span>
                </div>
              ))}
            </div>

            <EventTimeline events={events} />

            {events.some(e => e.status === 'PENDING') && (
              <div style={{ marginTop: 14, display: 'flex', alignItems: 'center', gap: 8, fontSize: 13, color: 'var(--warning)' }}>
                <span className="spinner" style={{ width: 14, height: 14, borderTopColor: 'var(--warning)' }} />
                Auto-refreshing every 3 seconds...
              </div>
            )}
          </div>
        )}

        {/* Audit logs tab */}
        {activeTab === 'logs' && (
          <div>
            <h3 style={{ fontSize: 15, fontWeight: 600, marginBottom: 16 }}>📝 Audit History</h3>
            {logs.length === 0 ? (
              <div className="empty-state" style={{ padding: '24px 0' }}>No logs yet</div>
            ) : (
              <div style={{ display: 'flex', flexDirection: 'column', gap: 10 }}>
                {logs.map(log => (
                  <div key={log.id} style={{
                    padding: '12px 14px', background: 'var(--gray-50)',
                    borderRadius: 8, border: '1px solid var(--gray-200)'
                  }}>
                    <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: 6 }}>
                      <span style={{ fontWeight: 600, fontSize: 13 }}>{log.action}</span>
                      <span style={{ fontSize: 12, color: 'var(--gray-500)' }}>
                        {format(new Date(log.createdAt), 'MMM d, HH:mm:ss')}
                      </span>
                    </div>
                    {log.oldStatus && (
                      <div style={{ fontSize: 12, color: 'var(--gray-500)' }}>
                        Status: <span style={{ textDecoration: 'line-through' }}>{log.oldStatus}</span> → <strong>{log.newStatus}</strong>
                      </div>
                    )}
                    {log.message && <div style={{ fontSize: 13, marginTop: 4 }}>{log.message}</div>}
                    {log.performedBy && (
                      <div style={{ fontSize: 12, color: 'var(--gray-500)', marginTop: 4 }}>By: {log.performedBy}</div>
                    )}
                  </div>
                ))}
              </div>
            )}
          </div>
        )}
      </div>
    </div>
  )
}

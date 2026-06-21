import React, { useEffect, useState } from 'react'
import { Link } from 'react-router-dom'
import { appointmentAPI } from '../services/api'
import { format } from 'date-fns'

const STATUS_FILTERS = ['ALL', 'BOOKED', 'CONFIRMED', 'COMPLETED', 'CANCELLED']

export default function MyAppointments() {
  const [appointments, setAppointments] = useState([])
  const [loading, setLoading] = useState(true)
  const [filter, setFilter] = useState('ALL')
  const [cancelling, setCancelling] = useState(null)

  const load = () => {
    setLoading(true)
    appointmentAPI.getAll()
      .then(r => setAppointments(r.data.data || []))
      .catch(console.error)
      .finally(() => setLoading(false))
  }

  useEffect(load, [])

  const handleCancel = async (id) => {
    if (!confirm('Cancel this appointment?')) return
    setCancelling(id)
    try {
      await appointmentAPI.cancel(id)
      setAppointments(prev => prev.map(a => a.id === id ? { ...a, status: 'CANCELLED' } : a))
    } catch (e) {
      alert(e.response?.data?.message || 'Cancel failed')
    } finally { setCancelling(null) }
  }

  const filtered = filter === 'ALL' ? appointments : appointments.filter(a => a.status === filter)

  if (loading) return (
    <div style={{ display: 'flex', justifyContent: 'center', padding: 80 }}>
      <span className="spinner" style={{ width: 32, height: 32 }} />
    </div>
  )

  return (
    <div>
      <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'flex-start', marginBottom: 28 }}>
        <div>
          <h1 style={{ fontSize: 24, fontWeight: 700 }}>My Appointments</h1>
          <p style={{ color: 'var(--gray-500)', marginTop: 4 }}>{appointments.length} total appointments</p>
        </div>
        <Link to="/book" className="btn btn-primary">📅 New Booking</Link>
      </div>

      {/* Filter tabs */}
      <div style={{ display: 'flex', gap: 6, marginBottom: 20, flexWrap: 'wrap' }}>
        {STATUS_FILTERS.map(f => (
          <button key={f} onClick={() => setFilter(f)}
            className={`btn btn-sm ${filter === f ? 'btn-primary' : 'btn-ghost'}`}>
            {f}
            {f !== 'ALL' && (
              <span style={{
                marginLeft: 6, padding: '1px 6px', borderRadius: 99,
                background: filter === f ? 'rgba(255,255,255,0.25)' : 'var(--gray-200)',
                fontSize: 11
              }}>
                {appointments.filter(a => a.status === f).length}
              </span>
            )}
          </button>
        ))}
      </div>

      {filtered.length === 0 ? (
        <div className="card">
          <div className="empty-state">
            <span style={{ fontSize: 40 }}>📭</span>
            <h3>No appointments found</h3>
            <p style={{ fontSize: 14 }}>
              {filter === 'ALL' ? 'You have no appointments yet.' : `No ${filter.toLowerCase()} appointments.`}
            </p>
            <Link to="/book" className="btn btn-primary" style={{ marginTop: 8 }}>Book your first appointment</Link>
          </div>
        </div>
      ) : (
        <div style={{ display: 'flex', flexDirection: 'column', gap: 12 }}>
          {filtered.map(a => (
            <div key={a.id} className="card" style={{ padding: '18px 20px' }}>
              <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'flex-start', flexWrap: 'wrap', gap: 12 }}>
                <div style={{ display: 'flex', gap: 14, alignItems: 'flex-start' }}>
                  <div style={{
                    width: 44, height: 44, borderRadius: '50%', background: 'var(--primary-light)',
                    display: 'flex', alignItems: 'center', justifyContent: 'center', fontSize: 20, flexShrink: 0
                  }}>👨‍⚕️</div>
                  <div>
                    <div style={{ fontWeight: 600, fontSize: 15 }}>{a.doctorName}</div>
                    <div style={{ fontSize: 13, color: 'var(--gray-500)' }}>{a.specialization}</div>
                    <div style={{ display: 'flex', gap: 14, marginTop: 6, fontSize: 13, color: 'var(--gray-700)' }}>
                      <span>📅 {format(new Date(a.appointmentDate + 'T00:00:00'), 'MMM d, yyyy')}</span>
                      <span>🕐 {a.startTime} – {a.endTime}</span>
                    </div>
                    {a.notes && (
                      <div style={{ fontSize: 12, color: 'var(--gray-500)', marginTop: 6, fontStyle: 'italic' }}>
                        "{a.notes}"
                      </div>
                    )}
                  </div>
                </div>

                <div style={{ display: 'flex', flexDirection: 'column', alignItems: 'flex-end', gap: 10 }}>
                  <span className={`badge badge-${a.status.toLowerCase()}`}>{a.status}</span>
                  <div style={{ display: 'flex', gap: 8 }}>
                    <Link to={`/appointments/${a.id}`} className="btn btn-ghost btn-sm">Details</Link>
                    {(a.status === 'BOOKED' || a.status === 'CONFIRMED') && (
                      <button className="btn btn-danger btn-sm"
                        disabled={cancelling === a.id}
                        onClick={() => handleCancel(a.id)}>
                        {cancelling === a.id
                          ? <span className="spinner" style={{ width: 12, height: 12 }} />
                          : '❌ Cancel'}
                      </button>
                    )}
                  </div>
                </div>
              </div>
            </div>
          ))}
        </div>
      )}
    </div>
  )
}

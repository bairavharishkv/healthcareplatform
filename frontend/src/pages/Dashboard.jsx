import React, { useEffect, useState } from 'react'
import { Link } from 'react-router-dom'
import { useAuth } from '../context/AuthContext'
import { appointmentAPI, doctorAPI } from '../services/api'
import { format } from 'date-fns'

const StatCard = ({ icon, label, value, color }) => (
  <div className="card" style={{ display: 'flex', alignItems: 'center', gap: 16 }}>
    <div style={{
      width: 52, height: 52, borderRadius: 12,
      background: color + '20', display: 'flex', alignItems: 'center',
      justifyContent: 'center', fontSize: 24, flexShrink: 0
    }}>{icon}</div>
    <div>
      <div style={{ fontSize: 28, fontWeight: 700 }}>{value}</div>
      <div style={{ fontSize: 13, color: 'var(--gray-500)' }}>{label}</div>
    </div>
  </div>
)

export default function Dashboard() {
  const { user } = useAuth()
  const [appointments, setAppointments] = useState([])
  const [doctors, setDoctors] = useState([])
  const [loading, setLoading] = useState(true)

  useEffect(() => {
    Promise.all([appointmentAPI.getAll(), doctorAPI.getAll()])
      .then(([apptRes, docRes]) => {
        setAppointments(apptRes.data.data || [])
        setDoctors(docRes.data.data || [])
      })
      .catch(console.error)
      .finally(() => setLoading(false))
  }, [])

  const booked = appointments.filter(a => a.status === 'BOOKED' || a.status === 'CONFIRMED').length
  const cancelled = appointments.filter(a => a.status === 'CANCELLED').length
  const completed = appointments.filter(a => a.status === 'COMPLETED').length

  const upcoming = appointments
    .filter(a => a.status === 'BOOKED' || a.status === 'CONFIRMED')
    .sort((a, b) => new Date(a.appointmentDate) - new Date(b.appointmentDate))
    .slice(0, 3)

  if (loading) return (
    <div style={{ display: 'flex', justifyContent: 'center', padding: 80 }}>
      <span className="spinner" style={{ width: 32, height: 32 }} />
    </div>
  )

  return (
    <div>
      {/* Header */}
      <div style={{ marginBottom: 32 }}>
        <h1 style={{ fontSize: 26, fontWeight: 700 }}>Good morning, {user?.name?.split(' ')[0]} 👋</h1>
        <p style={{ color: 'var(--gray-500)', marginTop: 4 }}>
          Here's your healthcare summary for today, {format(new Date(), 'MMMM d, yyyy')}
        </p>
      </div>

      {/* Stats */}
      <div style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fit, minmax(200px, 1fr))', gap: 16, marginBottom: 32 }}>
        <StatCard icon="📅" label="Active Appointments" value={booked} color="#0066CC" />
        <StatCard icon="✅" label="Completed" value={completed} color="#16A34A" />
        <StatCard icon="❌" label="Cancelled" value={cancelled} color="#DC2626" />
        <StatCard icon="👨‍⚕️" label="Available Doctors" value={doctors.length} color="#7C3AED" />
      </div>

      <div style={{ display: 'grid', gridTemplateColumns: '1fr 1fr', gap: 24 }}>
        {/* Upcoming appointments */}
        <div className="card">
          <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: 20 }}>
            <h2 style={{ fontSize: 16, fontWeight: 600 }}>Upcoming Appointments</h2>
            <Link to="/appointments" style={{ fontSize: 13, color: 'var(--primary)', textDecoration: 'none' }}>View all →</Link>
          </div>
          {upcoming.length === 0 ? (
            <div className="empty-state" style={{ padding: '32px 0' }}>
              <span style={{ fontSize: 32 }}>📭</span>
              <p style={{ fontSize: 14 }}>No upcoming appointments</p>
              <Link to="/book" className="btn btn-primary btn-sm">Book now</Link>
            </div>
          ) : (
            <div style={{ display: 'flex', flexDirection: 'column', gap: 12 }}>
              {upcoming.map(a => (
                <Link key={a.id} to={`/appointments/${a.id}`}
                  style={{ textDecoration: 'none', color: 'inherit' }}>
                  <div style={{
                    padding: '12px 14px', borderRadius: 8, background: 'var(--gray-50)',
                    border: '1px solid var(--gray-200)', transition: 'all 0.15s',
                    cursor: 'pointer'
                  }}>
                    <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'flex-start' }}>
                      <div>
                        <div style={{ fontWeight: 600, fontSize: 14 }}>{a.doctorName}</div>
                        <div style={{ fontSize: 12, color: 'var(--gray-500)', marginTop: 2 }}>{a.specialization}</div>
                      </div>
                      <span className={`badge badge-${a.status.toLowerCase()}`}>{a.status}</span>
                    </div>
                    <div style={{ marginTop: 8, fontSize: 12, color: 'var(--gray-700)', display: 'flex', gap: 12 }}>
                      <span>📅 {format(new Date(a.appointmentDate), 'MMM d, yyyy')}</span>
                      <span>🕐 {a.startTime}</span>
                    </div>
                  </div>
                </Link>
              ))}
            </div>
          )}
        </div>

        {/* Doctors list */}
        <div className="card">
          <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: 20 }}>
            <h2 style={{ fontSize: 16, fontWeight: 600 }}>Our Doctors</h2>
            <Link to="/book" style={{ fontSize: 13, color: 'var(--primary)', textDecoration: 'none' }}>Book now →</Link>
          </div>
          <div style={{ display: 'flex', flexDirection: 'column', gap: 10 }}>
            {doctors.slice(0, 5).map(d => (
              <div key={d.id} style={{
                display: 'flex', alignItems: 'center', gap: 12,
                padding: '10px 12px', borderRadius: 8, background: 'var(--gray-50)',
                border: '1px solid var(--gray-200)'
              }}>
                <div style={{
                  width: 38, height: 38, borderRadius: '50%',
                  background: 'var(--primary-light)', display: 'flex',
                  alignItems: 'center', justifyContent: 'center', fontSize: 16, flexShrink: 0
                }}>👨‍⚕️</div>
                <div style={{ flex: 1, minWidth: 0 }}>
                  <div style={{ fontWeight: 600, fontSize: 13, whiteSpace: 'nowrap', overflow: 'hidden', textOverflow: 'ellipsis' }}>{d.name}</div>
                  <div style={{ fontSize: 12, color: 'var(--gray-500)' }}>{d.specialization}</div>
                </div>
                <div style={{ fontSize: 11, color: 'var(--gray-500)', flexShrink: 0 }}>
                  {d.slotDurationMinutes}min slots
                </div>
              </div>
            ))}
          </div>
        </div>
      </div>

      {/* Quick action */}
      <div className="card" style={{
        marginTop: 24, background: 'linear-gradient(135deg, #0066CC, #0052A3)',
        color: '#fff', display: 'flex', justifyContent: 'space-between', alignItems: 'center'
      }}>
        <div>
          <h3 style={{ fontSize: 18, fontWeight: 700 }}>Need to see a doctor?</h3>
          <p style={{ opacity: 0.85, fontSize: 14, marginTop: 4 }}>
            Book an appointment in less than 2 minutes.
          </p>
        </div>
        <Link to="/book" className="btn" style={{
          background: '#fff', color: 'var(--primary)', fontWeight: 600, flexShrink: 0
        }}>📅 Book Appointment</Link>
      </div>
    </div>
  )
}

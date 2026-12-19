import React, { useEffect, useState, useRef } from 'react'
import { useNavigate } from 'react-router-dom'
import { doctorAPI, appointmentAPI } from '../services/api'
import { format, addDays } from 'date-fns'

const STEPS = ['Select Doctor', 'Choose Date & Slot', 'Confirm']

const EventStatus = ({ status }) => {
  const steps = [
    { key: 'select', label: 'Slot selected', done: status >= 2 },
    { key: 'book',   label: 'Booking submitted', done: status >= 2 },
    { key: 'confirm',label: 'Appointment booked successfully ✅', done: status >= 3 },
    { key: 'outbox', label: 'Notification queued for asynchronous delivery', done: status >= 4 },
  ]
  return (
    <div style={{ display: 'flex', flexDirection: 'column', gap: 8, marginTop: 16 }}>
      {steps.filter(s => s.done).map(s => (
        <div key={s.key} style={{
          display: 'flex', alignItems: 'center', gap: 10,
          padding: '8px 14px', borderRadius: 8,
          background: s.key === 'confirm' ? 'var(--success-light)' : 'var(--gray-50)',
          border: '1px solid ' + (s.key === 'confirm' ? 'var(--success)' : 'var(--gray-200)'),
          animation: 'fadeIn 0.3s ease'
        }}>
          <span>{s.done ? '✅' : '⏳'}</span>
          <span style={{ fontSize: 13 }}>{s.label}</span>
        </div>
      ))}
    </div>
  )
}

export default function BookAppointment() {
  const navigate = useNavigate()
  const attempt = useRef(null)
  const [step, setStep] = useState(0)
  const [doctors, setDoctors] = useState([])
  const [selectedDoctor, setSelectedDoctor] = useState(null)
  const [selectedDate, setSelectedDate] = useState(format(addDays(new Date(), 1), 'yyyy-MM-dd'))
  const [slots, setSlots] = useState([])
  const [selectedSlot, setSelectedSlot] = useState(null)
  const [notes, setNotes] = useState('')
  const [loading, setLoading] = useState(false)
  const [slotsLoading, setSlotsLoading] = useState(false)
  const [error, setError] = useState('')
  const [eventStatus, setEventStatus] = useState(0)
  const [booked, setBooked] = useState(null)

  useEffect(() => {
    doctorAPI.getAll().then(r => setDoctors(r.data.data || [])).catch(console.error)
  }, [])

  const fetchSlots = async (doctorId, date) => {
    setSlotsLoading(true); setSlots([]); setSelectedSlot(null)
    setEventStatus(1)
    try {
      const r = await doctorAPI.getSlots(doctorId, date)
      setSlots(r.data.data || [])
    } catch (e) {
      setError('Failed to fetch slots')
    } finally { setSlotsLoading(false) }
  }

  const handleDoctorSelect = (doc) => {
    setSelectedDoctor(doc); setStep(1)
    fetchSlots(doc.id, selectedDate)
  }

  const handleDateChange = (e) => {
    setSelectedDate(e.target.value)
    if (selectedDoctor) fetchSlots(selectedDoctor.id, e.target.value)
  }

  const handleBook = async () => {
    if (!selectedSlot) return
    setLoading(true); setError(''); setEventStatus(2)

    try {
      const payload = {
        doctorId: selectedDoctor.id,
        appointmentDate: selectedDate,
        startTime: selectedSlot.startTime,
        notes,
      }
      const fingerprint = JSON.stringify(payload)
      if (attempt.current?.fingerprint !== fingerprint) {
        attempt.current = { fingerprint, key: globalThis.crypto.randomUUID() }
      }
      const res = await appointmentAPI.book(payload, attempt.current.key)
      setBooked(res.data.data)
      setEventStatus(4)
      setLoading(false)
      setTimeout(() => navigate('/appointments'), 1800)
    } catch (e) {
      setError(e.response?.data?.message || 'Booking failed. Slot may already be taken.')
      setLoading(false); setEventStatus(0)
    }
  }

  const minDate = format(addDays(new Date(), 1), 'yyyy-MM-dd')

  return (
    <div style={{ maxWidth: 720, margin: '0 auto' }}>
      <div style={{ marginBottom: 28 }}>
        <h1 style={{ fontSize: 24, fontWeight: 700 }}>Book Appointment</h1>
        <p style={{ color: 'var(--gray-500)', marginTop: 4 }}>Choose your doctor and preferred time slot</p>
      </div>

      {/* Step indicator */}
      <div style={{ display: 'flex', alignItems: 'center', gap: 0, marginBottom: 28 }}>
        {STEPS.map((s, i) => (
          <React.Fragment key={s}>
            <div style={{ display: 'flex', alignItems: 'center', gap: 8 }}>
              <div style={{
                width: 28, height: 28, borderRadius: '50%', display: 'flex',
                alignItems: 'center', justifyContent: 'center',
                fontSize: 12, fontWeight: 700,
                background: step >= i ? 'var(--primary)' : 'var(--gray-200)',
                color: step >= i ? '#fff' : 'var(--gray-500)',
                transition: 'all 0.2s'
              }}>{i + 1}</div>
              <span style={{ fontSize: 13, fontWeight: step === i ? 600 : 400, color: step === i ? 'var(--primary)' : 'var(--gray-500)' }}>{s}</span>
            </div>
            {i < STEPS.length - 1 && (
              <div style={{ flex: 1, height: 1, background: step > i ? 'var(--primary)' : 'var(--gray-200)', margin: '0 10px', transition: 'background 0.2s' }} />
            )}
          </React.Fragment>
        ))}
      </div>

      {/* Step 0: Select Doctor */}
      {step === 0 && (
        <div className="card">
          <h2 style={{ fontSize: 16, fontWeight: 600, marginBottom: 16 }}>👨‍⚕️ Choose a Doctor</h2>
          <div style={{ display: 'flex', flexDirection: 'column', gap: 10 }}>
            {doctors.map(d => (
              <button key={d.id} onClick={() => handleDoctorSelect(d)}
                style={{
                  display: 'flex', alignItems: 'center', gap: 14, padding: '14px 16px',
                  border: '1px solid var(--gray-200)', borderRadius: 10, cursor: 'pointer',
                  background: 'var(--white)', textAlign: 'left', transition: 'all 0.15s',
                  ':hover': { borderColor: 'var(--primary)' }
                }}
                onMouseEnter={e => e.currentTarget.style.borderColor = 'var(--primary)'}
                onMouseLeave={e => e.currentTarget.style.borderColor = 'var(--gray-200)'}
              >
                <div style={{
                  width: 44, height: 44, borderRadius: '50%', background: 'var(--primary-light)',
                  display: 'flex', alignItems: 'center', justifyContent: 'center', fontSize: 20, flexShrink: 0
                }}>👨‍⚕️</div>
                <div style={{ flex: 1 }}>
                  <div style={{ fontWeight: 600, fontSize: 15 }}>{d.name}</div>
                  <div style={{ fontSize: 13, color: 'var(--gray-500)', marginTop: 2 }}>{d.specialization}</div>
                  <div style={{ fontSize: 12, color: 'var(--gray-500)', marginTop: 4 }}>
                    🕐 {d.startTime} – {d.endTime} &nbsp;·&nbsp; {d.slotDurationMinutes} min/slot
                  </div>
                </div>
                <span style={{ fontSize: 18, color: 'var(--gray-300)' }}>›</span>
              </button>
            ))}
          </div>
        </div>
      )}

      {/* Step 1: Date & Slot */}
      {step === 1 && (
        <div style={{ display: 'flex', flexDirection: 'column', gap: 16 }}>
          <div className="card">
            <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: 12 }}>
              <div>
                <div style={{ fontWeight: 600 }}>{selectedDoctor?.name}</div>
                <div style={{ fontSize: 13, color: 'var(--gray-500)' }}>{selectedDoctor?.specialization}</div>
              </div>
              <button className="btn btn-ghost btn-sm" onClick={() => { setStep(0); setEventStatus(0) }}>← Change</button>
            </div>

            <div className="form-group" style={{ marginTop: 16 }}>
              <label className="form-label">📅 Appointment Date</label>
              <input className="form-input" type="date" min={minDate}
                value={selectedDate} onChange={handleDateChange}
                style={{ maxWidth: 220 }} />
            </div>
          </div>

          <div className="card">
            <h3 style={{ fontSize: 15, fontWeight: 600, marginBottom: 14 }}>⏰ Available Slots</h3>

            {/* Kafka event status indicator */}
            {eventStatus >= 1 && (
              <div style={{ display: 'flex', alignItems: 'center', gap: 8, marginBottom: 14, fontSize: 13, color: 'var(--gray-500)' }}>
                {slotsLoading ? <span className="spinner" style={{ width: 14, height: 14 }} /> : <span>✅</span>}
                {slotsLoading ? "Fetching available slots…" : "Available slots refreshed"}
              </div>
            )}

            {slotsLoading ? (
              <div style={{ display: 'flex', justifyContent: 'center', padding: 32 }}>
                <span className="spinner" style={{ width: 28, height: 28 }} />
              </div>
            ) : (
              <>
                <div style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fill, minmax(120px, 1fr))', gap: 8 }}>
                  {slots.map((slot, i) => (
                    <button key={i}
                      disabled={!slot.available}
                      onClick={() => { setSelectedSlot(slot); setStep(2) }}
                      style={{
                        padding: '10px 8px', borderRadius: 8, border: '1px solid',
                        borderColor: !slot.available ? 'var(--gray-200)'
                          : selectedSlot?.startTime === slot.startTime ? 'var(--primary)' : 'var(--gray-300)',
                        background: !slot.available ? 'var(--gray-100)'
                          : selectedSlot?.startTime === slot.startTime ? 'var(--primary-light)' : 'var(--white)',
                        color: !slot.available ? 'var(--gray-300)' : 'var(--gray-900)',
                        cursor: slot.available ? 'pointer' : 'not-allowed',
                        fontSize: 13, fontWeight: 500, transition: 'all 0.15s',
                      }}
                    >
                      {slot.startTime}
                      {!slot.available && <div style={{ fontSize: 10, color: 'var(--gray-400)' }}>Booked</div>}
                    </button>
                  ))}
                </div>
                {slots.length === 0 && !slotsLoading && (
                  <div className="empty-state" style={{ padding: '28px 0' }}>
                    <span>📭</span> No slots available for this date
                  </div>
                )}
              </>
            )}
          </div>
        </div>
      )}

      {/* Step 2: Confirm */}
      {step === 2 && (
        <div className="card">
          <h2 style={{ fontSize: 16, fontWeight: 600, marginBottom: 20 }}>✅ Confirm Booking</h2>

          <div style={{ display: 'flex', flexDirection: 'column', gap: 12, marginBottom: 20 }}>
            {[
              ['Doctor', selectedDoctor?.name],
              ['Specialization', selectedDoctor?.specialization],
              ['Date', format(new Date(selectedDate + 'T00:00:00'), 'MMMM d, yyyy')],
              ['Time', `${selectedSlot?.startTime} – ${selectedSlot?.endTime}`],
            ].map(([label, value]) => (
              <div key={label} style={{ display: 'flex', gap: 16, fontSize: 14, padding: '8px 0', borderBottom: '1px solid var(--gray-100)' }}>
                <span style={{ color: 'var(--gray-500)', width: 120, flexShrink: 0 }}>{label}</span>
                <span style={{ fontWeight: 500 }}>{value}</span>
              </div>
            ))}
          </div>

          <div className="form-group" style={{ marginBottom: 20 }}>
            <label className="form-label">Notes (optional)</label>
            <textarea className="form-input" rows={3} placeholder="Describe your symptoms or reason for visit..."
              value={notes} onChange={e => setNotes(e.target.value)}
              style={{ resize: 'vertical', fontFamily: 'inherit' }} />
          </div>

          {error && (
            <div className="error-msg" style={{ background: 'var(--danger-light)', padding: '10px 14px', borderRadius: 'var(--radius)', marginBottom: 16 }}>
              ❌ {error}
            </div>
          )}

          {/* Event workflow status */}
          {eventStatus > 0 && <EventStatus status={eventStatus} />}

          <div style={{ display: 'flex', gap: 12, marginTop: 20 }}>
            <button className="btn btn-ghost" onClick={() => setStep(1)} disabled={loading}>← Back</button>
            <button className="btn btn-primary" onClick={handleBook} disabled={loading}
              style={{ flex: 1, justifyContent: 'center' }}>
              {loading
                ? <><span className="spinner" style={{ width: 16, height: 16 }} /> Processing...</>
                : '📅 Confirm Booking'}
            </button>
          </div>
        </div>
      )}
    </div>
  )
}

import React from 'react'
import { Outlet, NavLink, useNavigate } from 'react-router-dom'
import { useAuth } from '../context/AuthContext'

const NAV = [
  { to: '/', label: 'Dashboard', icon: '🏥', end: true },
  { to: '/book', label: 'Book Appointment', icon: '📅' },
  { to: '/appointments', label: 'My Appointments', icon: '📋' },
]

export default function Layout() {
  const { user, logout } = useAuth()
  const navigate = useNavigate()

  const handleLogout = () => { logout(); navigate('/login') }

  return (
    <div style={{ display: 'flex', minHeight: '100vh' }}>
      {/* Sidebar */}
      <aside style={{
        width: 240, background: '#0066CC', color: '#fff',
        display: 'flex', flexDirection: 'column', flexShrink: 0,
        position: 'sticky', top: 0, height: '100vh'
      }}>
        <div style={{ padding: '28px 20px 20px', borderBottom: '1px solid rgba(255,255,255,0.15)' }}>
          <div style={{ fontSize: 20, fontWeight: 700, display: 'flex', alignItems: 'center', gap: 8 }}>
            <span>🏥</span> HealthCare
          </div>
          <div style={{ fontSize: 12, opacity: 0.7, marginTop: 4 }}>Appointment Platform</div>
          {user?.tenantId && <div style={{ fontSize: 12, marginTop: 8, fontWeight: 600 }}>{user.tenantId === "demo-alpha" ? "Alpha Health" : user.tenantId === "demo-beta" ? "Beta Health" : user.tenantId}</div>}
        </div>

        <nav style={{ flex: 1, padding: '16px 12px' }}>
          {NAV.map(({ to, label, icon, end }) => (
            <NavLink
              key={to} to={to} end={end}
              style={({ isActive }) => ({
                display: 'flex', alignItems: 'center', gap: 10,
                padding: '10px 12px', borderRadius: 8,
                textDecoration: 'none', fontSize: 14, fontWeight: 500,
                color: isActive ? '#fff' : 'rgba(255,255,255,0.75)',
                background: isActive ? 'rgba(255,255,255,0.18)' : 'transparent',
                marginBottom: 4, transition: 'all 0.15s',
              })}
            >
              <span>{icon}</span> {label}
            </NavLink>
          ))}
        </nav>

        <div style={{ padding: '16px 20px', borderTop: '1px solid rgba(255,255,255,0.15)' }}>
          <div style={{ fontSize: 13, fontWeight: 600, marginBottom: 2 }}>{user?.name}</div>
          <div style={{ fontSize: 12, opacity: 0.65, marginBottom: 14 }}>{user?.email}</div>
          <button onClick={handleLogout} className="btn btn-ghost btn-sm"
            style={{ width: '100%', color: '#fff', borderColor: 'rgba(255,255,255,0.3)', justifyContent: 'center' }}>
            Sign out
          </button>
        </div>
      </aside>

      {/* Main content */}
      <main style={{ flex: 1, padding: '32px', overflowY: 'auto', maxWidth: '100%' }}>
        <Outlet />
      </main>
    </div>
  )
}

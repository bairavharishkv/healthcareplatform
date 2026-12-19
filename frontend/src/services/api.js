import axios from 'axios'

const api = axios.create({
  baseURL: '/api',
  headers: { 'Content-Type': 'application/json' },
})

// Attach JWT token to every request
api.interceptors.request.use((config) => {
  const token = localStorage.getItem('token')
  if (token) config.headers.Authorization = `Bearer ${token}`
  return config
})

// Handle 401 globally
api.interceptors.response.use(
  (res) => res,
  (err) => {
    if (err.response?.status === 401) {
      localStorage.removeItem('token')
      localStorage.removeItem('user')
      window.location.href = '/login'
    }
    return Promise.reject(err)
  }
)

// Auth
export const authAPI = {
  register: (data) => api.post('/auth/register', data),
  login: (data) => api.post('/auth/login', data),
}

// Doctors
export const doctorAPI = {
  getAll: () => api.get('/doctors'),
  getSlots: (doctorId, date) => api.get(`/doctors/${doctorId}/slots?date=${date}`),
}

// Appointments
export const appointmentAPI = {
  book: (data, key) => api.post('/appointments', data, { headers: { 'Idempotency-Key': key } }),
  cancel: (id) => api.delete(`/appointments/${id}`),
  getAll: () => api.get('/appointments'),
  getById: (id) => api.get(`/appointments/${id}`),
  getLogs: (id) => api.get(`/appointments/${id}/logs`),
  getEvents: (id) => api.get(`/appointments/${id}/events`),
}

export default api

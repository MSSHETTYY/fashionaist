import { type FormEvent, useState } from 'react'
import { Navigate, useNavigate } from 'react-router-dom'
import { errorMessage } from '../api'
import { useAuth } from '../auth'

const DEMO = [
  { email: 'customer@fashionaist.demo', label: 'Customer' },
  { email: 'retailer@aurora.demo', label: 'Retailer · Aurora Couture' },
  { email: 'retailer@saffron.demo', label: 'Retailer · Saffron Threads' },
]

export default function Login() {
  const { user, login } = useAuth()
  const navigate = useNavigate()
  const [email, setEmail] = useState(DEMO[0].email)
  const [password, setPassword] = useState('demo1234')
  const [error, setError] = useState<string | null>(null)
  const [busy, setBusy] = useState(false)

  if (user) return <Navigate to="/" replace />

  async function submit(e: FormEvent) {
    e.preventDefault()
    setBusy(true)
    setError(null)
    try {
      const me = await login(email, password)
      navigate(me.roles.includes('RETAILER') ? '/retailer' : '/discover')
    } catch (err) {
      setError(errorMessage(err))
    } finally {
      setBusy(false)
    }
  }

  return (
    <div className="login-split">
      <div className="login-art">
        <img src="/catalogue/lehenga-rani-garden.jpg" alt="" />
        <p className="caption">Turn the dress you love into the one you design.</p>
      </div>
      <div className="login-panel">
      <div className="login card stack">
        <div>
          <h1 style={{ fontSize: '2.8rem', marginBottom: 0 }}>Fashion<span style={{ color: 'var(--gold)' }}>AI</span>st</h1>
          <p className="hero-tag">Design it. Style it. Make it yours.</p>
        </div>
        <form className="stack" onSubmit={submit}>
          <label className="field">Email
            <input className="input" type="email" value={email} onChange={(e) => setEmail(e.target.value)} autoComplete="username" required />
          </label>
          <label className="field">Password
            <input className="input" type="password" value={password} onChange={(e) => setPassword(e.target.value)} autoComplete="current-password" required />
          </label>
          {error && <div className="notice error" role="alert">{error}</div>}
          <button className="btn primary" disabled={busy}>{busy ? 'Signing in…' : 'Sign in'}</button>
        </form>
        <div className="stack">
          <span className="small muted">Demo accounts (password <code>demo1234</code>):</span>
          <div className="row">
            {DEMO.map((d) => (
              <button key={d.email} type="button" className="btn small" onClick={() => { setEmail(d.email); setPassword('demo1234') }}>
                {d.label}
              </button>
            ))}
          </div>
        </div>
      </div>
      </div>
    </div>
  )
}

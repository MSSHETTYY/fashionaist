import type { ReactNode } from 'react'
import { NavLink, Navigate, Route, Routes } from 'react-router-dom'
import { useAuth } from './auth'
import Assistant from './pages/Assistant'
import Designs from './pages/Designs'
import Discover from './pages/Discover'
import Login from './pages/Login'
import Playground from './pages/Playground'
import ProfilePage from './pages/Profile'
import Retailer from './pages/Retailer'
import Studio from './pages/Studio'

function Wordmark() {
  return (
    <NavLink to="/" className="wordmark" aria-label="FashionAIst home">
      Fashion<span className="ai">AI</span>st
    </NavLink>
  )
}

function Shell({ children }: { children: ReactNode }) {
  const { user, logout, isRetailer } = useAuth()
  const links = isRetailer
    ? [['/retailer', 'Retailer Studio'], ['/assistant', 'Ask']]
    : [['/discover', 'Discover'], ['/studio', 'AI Studio'], ['/playground', 'Playground'], ['/designs', 'My designs'],
       ['/assistant', 'Ask'], ['/profile', 'Progress']]
  return (
    <div className="shell">
      <header className="topbar">
        <Wordmark />
        <nav className="nav" aria-label="Main">
          {links.map(([to, text]) => <NavLink key={to} to={to}>{text}</NavLink>)}
        </nav>
        <div className="who">
          <span>{user?.displayName}</span>
          <button className="btn small" onClick={logout}>Sign out</button>
        </div>
      </header>
      <main>{children}</main>
    </div>
  )
}

function Guard({ children, role = 'customer' }: { children: ReactNode; role?: 'customer' | 'retailer' | 'any' }) {
  const { user, loading, isRetailer } = useAuth()
  if (loading) return <main className="muted">Loading…</main>
  if (!user) return <Navigate to="/login" replace />
  if (role === 'retailer' && !isRetailer) return <Navigate to="/discover" replace />
  if (role === 'customer' && isRetailer) return <Navigate to="/retailer" replace />
  return <Shell>{children}</Shell>
}

function Home() {
  const { user, loading, isRetailer } = useAuth()
  if (loading) return null
  if (!user) return <Navigate to="/login" replace />
  return <Navigate to={isRetailer ? '/retailer' : '/discover'} replace />
}

export default function App() {
  return (
    <Routes>
      <Route path="/" element={<Home />} />
      <Route path="/login" element={<Login />} />
      <Route path="/discover" element={<Guard><Discover /></Guard>} />
      <Route path="/studio" element={<Guard><Studio /></Guard>} />
      {/* One route with an optional id: saving a new design swaps the URL without remounting the Playground. */}
      <Route path="/playground/:id?" element={<Guard><Playground /></Guard>} />
      <Route path="/designs" element={<Guard><Designs /></Guard>} />
      <Route path="/profile" element={<Guard><ProfilePage /></Guard>} />
      <Route path="/retailer" element={<Guard role="retailer"><Retailer /></Guard>} />
      <Route path="/assistant" element={<Guard role="any"><Assistant /></Guard>} />
      <Route path="*" element={<Navigate to="/" replace />} />
    </Routes>
  )
}

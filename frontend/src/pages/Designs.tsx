import { useEffect, useState } from 'react'
import { Link } from 'react-router-dom'
import { type Design, type Order, api, errorMessage, get, inr } from '../api'
import Garment from '../design/Garment'
import { label } from '../design/spec'

export default function Designs() {
  const [designs, setDesigns] = useState<Design[] | null>(null)
  const [orders, setOrders] = useState<Order[]>([])
  const [error, setError] = useState<string | null>(null)

  const load = () => {
    get<Design[]>('/api/v1/designs').then(setDesigns).catch((e) => setError(errorMessage(e)))
    get<Order[]>('/api/v1/orders').then(setOrders).catch(() => {})
  }
  useEffect(load, [])

  async function cancel(order: Order) {
    try {
      await api(`/api/v1/orders/${order.id}/status`, { method: 'PATCH', json: { status: 'CANCELLED' } })
      load()
    } catch (e) { setError(errorMessage(e)) }
  }

  return (
    <>
      <div className="page-head">
        <div><h1>My designs</h1><p>Every save is a version; open one to keep refining it.</p></div>
        <Link to="/playground" className="btn primary">New design</Link>
      </div>
      {error && <div className="notice error">{error}</div>}
      {designs?.length === 0 && <div className="notice">No designs yet. Start in the <Link to="/studio">AI Studio</Link> or the <Link to="/playground">Playground</Link>.</div>}
      <div className="grid products">
        {designs?.map((d) => (
          <Link key={d.id} to={`/playground/${d.id}`} className="card product" style={{ textDecoration: 'none', color: 'inherit' }}>
            <div className="thumb"><Garment spec={d.spec} size={120} title={d.name} /></div>
            <span className="name">{d.name}</span>
            <span className="row small muted">v{d.version} · {label(d.spec.fabric)} {label(d.spec.garment).toLowerCase()}</span>
            <span className="row"><span className="price">{inr(d.estimatedPrice)}</span><span className="spacer" />
              {d.parentDesignId && <span className="chip">remix</span>}</span>
            {d.tags.length > 0 && <span className="row">{d.tags.map((t) => <span key={t} className="chip">{label(t)}</span>)}</span>}
          </Link>
        ))}
      </div>

      {orders.length > 0 && (
        <section style={{ marginTop: 32 }}>
          <h2>Quote requests</h2>
          <div className="card" style={{ overflowX: 'auto' }}>
            <table className="table">
              <thead><tr><th>Design</th><th>Retailer</th><th>Estimate</th><th>Status</th><th /></tr></thead>
              <tbody>
                {orders.map((o) => (
                  <tr key={o.id}>
                    <td><b>{o.designName}</b> <span className="muted small">v{o.designVersion}</span></td>
                    <td>{o.tenantName}</td>
                    <td>{inr(o.estimatedPrice)}</td>
                    <td><span className="chip">{label(o.status)}</span></td>
                    <td>{['SUBMITTED', 'UNDER_REVIEW'].includes(o.status) && <button className="btn small" onClick={() => cancel(o)}>Cancel</button>}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </section>
      )}
    </>
  )
}

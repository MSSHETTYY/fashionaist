import { type FormEvent, useCallback, useEffect, useState } from 'react'
import { type Dashboard, type Order, type Product, api, errorMessage, get, inr, post } from '../api'
import { PALETTE, label } from '../design/spec'

const KPI_LABELS: Record<string, string> = {
  activeProducts: 'Active products', productViews30d: 'Product views (30 days)', designsSaved30d: 'Designs saved on platform (30 days)',
  searches30d: 'Searches (30 days)', openOrders: 'Open quote requests',
}

export default function Retailer() {
  const [includeSeeded, setIncludeSeeded] = useState(true)
  const [dash, setDash] = useState<Dashboard | null>(null)
  const [orders, setOrders] = useState<Order[]>([])
  const [products, setProducts] = useState<Product[]>([])
  const [tab, setTab] = useState<'insights' | 'orders' | 'catalogue'>('insights')
  const [error, setError] = useState<string | null>(null)

  const load = useCallback(() => {
    get<Dashboard>(`/api/v1/retailer/analytics?includeSeeded=${includeSeeded}`).then(setDash).catch((e) => setError(errorMessage(e)))
    get<Order[]>('/api/v1/orders').then(setOrders).catch(() => {})
    get<Product[]>('/api/v1/retailer/products').then(setProducts).catch(() => {})
  }, [includeSeeded])
  useEffect(load, [load])

  async function move(order: Order, status: string) {
    try {
      await api(`/api/v1/orders/${order.id}/status`, { method: 'PATCH', json: { status } })
      load()
    } catch (e) { setError(errorMessage(e)) }
  }

  return (
    <>
      <div className="page-head">
        <div><h1>Retailer Studio</h1><p>What customers are designing, against what you stock.</p></div>
        <div className="row" role="tablist">
          {(['insights', 'orders', 'catalogue'] as const).map((t) => (
            <button key={t} role="tab" aria-selected={tab === t} className={`btn small ${tab === t ? 'primary' : ''}`} onClick={() => setTab(t)}>
              {label(t)}{t === 'orders' && orders.length ? ` (${orders.length})` : ''}
            </button>
          ))}
        </div>
      </div>
      {error && <div className="notice error" role="alert">{error}</div>}

      {tab === 'insights' && dash && <>
        <div className="row" style={{ marginBottom: 14 }}>
          {dash.includesSeeded && <span className="chip warn">Includes demo data</span>}
          <label className="row small"><input type="checkbox" checked={includeSeeded} onChange={(e) => setIncludeSeeded(e.target.checked)} /> Show demo data</label>
        </div>
        <div className="grid three" style={{ marginBottom: 18 }}>
          {Object.entries(dash.kpis).map(([k, v]) => (
            <div key={k} className="card kpi"><span className="value">{v.toLocaleString('en-IN')}</span><span className="label">{KPI_LABELS[k] ?? k}</span></div>
          ))}
        </div>
        <section className="card stack" style={{ marginBottom: 18 }}>
          <h2>Demand gaps</h2>
          <p className="small muted" style={{ margin: 0 }}>Most-designed looks on FashionAIst this month, and how many matching pieces you stock.</p>
          {dash.demand.length === 0 && <p className="muted">No designs saved in this period yet.</p>}
          {dash.demand.map((d) => (
            <div key={d.colourName + d.silhouette + d.garment} className="row">
              <span className="dot" style={{ background: d.colourHex, width: 22, height: 22 }} aria-hidden="true" />
              <span style={{ flex: 1 }}>{d.insight}</span>
              <span className={`chip ${d.youStock === 0 ? 'warn' : 'ok'}`}>{d.youStock === 0 ? 'gap' : `${d.youStock} in stock`}</span>
            </div>
          ))}
        </section>
        <div className="grid three">
          <TopList title="Colours customers design" items={dash.topColours} />
          <TopList title="Silhouettes" items={dash.topSilhouettes} format={label} />
          <TopList title="Fabrics" items={dash.topFabrics} format={label} />
          <TopList title="Top searches" items={dash.topSearches} />
          <TopList title="Your most viewed" items={dash.topViewed} />
        </div>
      </>}

      {tab === 'orders' && (
        <div className="card" style={{ overflowX: 'auto' }}>
          {orders.length === 0 ? <p className="muted">No quote requests yet.</p> : (
            <table className="table">
              <thead><tr><th>Design</th><th>Estimate</th><th>Status</th><th>Actions</th></tr></thead>
              <tbody>
                {orders.map((o) => (
                  <tr key={o.id}>
                    <td><b>{o.designName}</b> <span className="small muted">v{o.designVersion}</span><div className="small muted">{o.designSummary}</div>
                      {o.note && <div className="small">“{o.note}”</div>}</td>
                    <td>{inr(o.estimatedPrice)}</td>
                    <td><span className="chip">{label(o.status)}</span></td>
                    <td><div className="row">{o.nextStatuses.map((s) => <button key={s} className="btn small" onClick={() => move(o, s)}>{label(s)}</button>)}</div></td>
                  </tr>
                ))}
              </tbody>
            </table>
          )}
        </div>
      )}

      {tab === 'catalogue' && <Catalogue products={products} onChange={load} onError={setError} />}
    </>
  )
}

function TopList({ title, items, format = (s) => s }: { title: string; items: { key: string; count: number }[]; format?: (s: string) => string }) {
  const max = Math.max(1, ...items.map((i) => i.count))
  return (
    <section className="card stack">
      <h3>{title}</h3>
      {items.length === 0 && <span className="muted small">No data yet.</span>}
      {items.map((i) => (
        <div key={i.key} className="stack" style={{ gap: 2 }}>
          <div className="row small"><span>{format(i.key)}</span><span className="spacer" /><b>{i.count}</b></div>
          <div className="bar"><span style={{ width: `${(i.count / max) * 100}%` }} /></div>
        </div>
      ))}
    </section>
  )
}

const EMPTY = { sku: '', name: '', description: '', category: 'GOWN', silhouette: 'A_LINE', fabric: 'SILK', colour: 'sage green', occasion: 'WEDDING', priceInr: '', imageUrl: '' }

function Catalogue({ products, onChange, onError }: { products: Product[]; onChange: () => void; onError: (e: string) => void }) {
  const [form, setForm] = useState(EMPTY)
  const garment = form.category === 'GOWN' || form.category === 'LEHENGA'
  const set = (k: keyof typeof EMPTY) => (e: { target: { value: string } }) => setForm({ ...form, [k]: e.target.value })

  async function add(e: FormEvent) {
    e.preventDefault()
    const colour = PALETTE.find((c) => c.name === form.colour)!
    try {
      await post('/api/v1/retailer/products', {
        sku: form.sku, name: form.name, description: form.description, category: form.category,
        garment: garment ? form.category : null, silhouette: garment ? form.silhouette : null, fabric: garment ? form.fabric : null,
        colourName: colour.name, colourHex: colour.hex, occasion: form.occasion, priceInr: Number(form.priceInr),
        imageUrl: form.imageUrl.trim() || null,
      })
      setForm(EMPTY)
      onChange()
    } catch (err) { onError(errorMessage(err)) }
  }

  async function deactivate(p: Product) {
    try { await api(`/api/v1/retailer/products/${p.id}`, { method: 'DELETE' }); onChange() } catch (err) { onError(errorMessage(err)) }
  }

  return (
    <div className="grid two">
      <form className="card stack" onSubmit={add}>
        <h2>Add a product</h2>
        <div className="row">
          <label className="field" style={{ flex: 1 }}>SKU<input className="input" required maxLength={64} value={form.sku} onChange={set('sku')} /></label>
          <label className="field" style={{ flex: 2 }}>Name<input className="input" required maxLength={200} value={form.name} onChange={set('name')} /></label>
        </div>
        <label className="field">Description<textarea className="input" required rows={3} maxLength={2000} value={form.description} onChange={set('description')} /></label>
        <div className="row">
          <label className="field">Category<select className="input" value={form.category} onChange={set('category')}>
            {['GOWN', 'LEHENGA', 'SHOES', 'BAG', 'JEWELLERY', 'DUPATTA', 'OUTERWEAR'].map((c) => <option key={c} value={c}>{label(c)}</option>)}</select></label>
          {garment && <label className="field">Silhouette<select className="input" value={form.silhouette} onChange={set('silhouette')}>
            {['A_LINE', 'BALL_GOWN', 'MERMAID', 'SHEATH', 'EMPIRE'].map((c) => <option key={c} value={c}>{label(c)}</option>)}</select></label>}
          {garment && <label className="field">Fabric<select className="input" value={form.fabric} onChange={set('fabric')}>
            {['COTTON', 'CHIFFON', 'SATIN', 'SILK', 'VELVET'].map((c) => <option key={c} value={c}>{label(c)}</option>)}</select></label>}
        </div>
        <div className="row">
          <label className="field">Colour<select className="input" value={form.colour} onChange={set('colour')}>
            {PALETTE.map((c) => <option key={c.name} value={c.name}>{c.name}</option>)}</select></label>
          <label className="field">Occasion<select className="input" value={form.occasion} onChange={set('occasion')}>
            {['WEDDING', 'FESTIVE', 'COCKTAIL', 'PARTY', 'CASUAL'].map((c) => <option key={c} value={c}>{label(c)}</option>)}</select></label>
          <label className="field">Price (₹)<input className="input" type="number" min="1" required value={form.priceInr} onChange={set('priceInr')} /></label>
        </div>
        <label className="field">Photo URL (https, optional)
          <input className="input" type="url" pattern="https://.*" maxLength={300} value={form.imageUrl} onChange={set('imageUrl')}
            placeholder="https://… (without one, gowns are drawn from their attributes)" />
        </label>
        <button className="btn primary">Add product</button>
        <span className="small muted">New products are embedded for semantic search within a minute.</span>
      </form>
      <div className="card" style={{ overflowX: 'auto' }}>
        <h2>Your catalogue ({products.filter((p) => p.active).length} active)</h2>
        <table className="table">
          <thead><tr><th>Product</th><th>Price</th><th /></tr></thead>
          <tbody>
            {products.map((p) => (
              <tr key={p.id} style={{ opacity: p.active ? 1 : 0.5 }}>
                <td><span className="row"><span className="dot" style={{ background: p.colourHex }} /> <b>{p.name}</b></span>
                  <span className="small muted">{p.sku} · {label(p.category)}</span></td>
                <td>{inr(p.priceInr)}</td>
                <td>{p.active ? <button className="btn small" onClick={() => deactivate(p)}>Deactivate</button> : <span className="small muted">inactive</span>}</td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
    </div>
  )
}

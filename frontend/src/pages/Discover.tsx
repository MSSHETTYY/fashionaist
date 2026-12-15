import { type FormEvent, useCallback, useEffect, useState } from 'react'
import { Link } from 'react-router-dom'
import { type Page, type Product, type Scored, errorMessage, get, inr, post } from '../api'
import ProductCard, { ProductThumb } from '../components/ProductCard'
import { label } from '../design/spec'

const CATEGORIES = ['', 'GOWN', 'LEHENGA', 'SHOES', 'BAG', 'JEWELLERY', 'DUPATTA', 'OUTERWEAR']
const OCCASIONS = ['', 'WEDDING', 'FESTIVE', 'COCKTAIL', 'PARTY', 'CASUAL']

interface NaturalResult {
  filters: Record<string, string | number>; parser: string; products: Product[]; semantic: Scored[]; relaxedColour: string | null
}

export default function Discover() {
  const [filters, setFilters] = useState({ category: '', occasion: '', colour: '', priceMax: '', q: '' })
  const [page, setPage] = useState<Page<Product> | null>(null)
  const [natural, setNatural] = useState('')
  const [nl, setNl] = useState<NaturalResult | null>(null)
  const [open, setOpen] = useState<Product | null>(null)
  const [error, setError] = useState<string | null>(null)

  const load = useCallback(async (f: typeof filters) => {
    const params = new URLSearchParams(Object.entries(f).filter(([, v]) => v !== '') as [string, string][])
    params.set('size', '48')
    try {
      setPage(await get<Page<Product>>(`/api/v1/products?${params}`))
      setError(null)
    } catch (e) { setError(errorMessage(e)) }
  }, [])

  useEffect(() => { load(filters) }, [filters, load])

  async function ask(e: FormEvent) {
    e.preventDefault()
    if (!natural.trim()) return
    try {
      setNl(await post<NaturalResult>('/api/v1/search/natural', { query: natural }))
      setError(null)
    } catch (err) { setError(errorMessage(err)) }
  }

  const set = (k: keyof typeof filters) => (e: { target: { value: string } }) => setFilters({ ...filters, [k]: e.target.value })

  return (
    <>
      <section className="hero">
        <div className="stack">
          <span className="chip gold" style={{ alignSelf: 'flex-start' }}>New season · Wedding & festive edit</span>
          <h1>Design it. Style it. <em>Make it yours.</em></h1>
          <p>Shop gowns and lehengas from independent ateliers, or turn a photo you love into an original design of your own.</p>
          <div className="row">
            <Link to="/studio" className="btn primary">Upload an inspiration</Link>
            <Link to="/playground" className="btn">Start from scratch</Link>
          </div>
        </div>
        <div className="hero-collage" aria-hidden="true">
          <img src="/catalogue/gown-lavender-tulle.jpg" alt="" />
          <img src="/catalogue/lehenga-blush-embroidered.jpg" alt="" />
          <img src="/catalogue/gown-ruby-mermaid.jpg" alt="" />
        </div>
      </section>

      <form className="card row" onSubmit={ask} style={{ marginBottom: 16 }}>
        <label className="sr-only" htmlFor="nl">Describe what you want</label>
        <input id="nl" className="input" style={{ flex: 1, minWidth: 220 }} value={natural} onChange={(e) => setNatural(e.target.value)}
          placeholder="e.g. emerald lehenga for a sangeet under 15k" />
        <button className="btn primary">Search</button>
      </form>

      {nl && (
        <section className="card stack" style={{ marginBottom: 20 }} aria-live="polite">
          <div className="row">
            <strong>Understood:</strong>
            {Object.keys(nl.filters).length === 0 && <span className="muted small">no specific filters, showing closest matches</span>}
            {Object.entries(nl.filters).map(([k, v]) => (
              <span key={k} className="chip gold">{k}: {k === 'priceMax' ? `≤ ${inr(Number(v))}` : label(String(v))}</span>
            ))}
            <span className="spacer" />
            <button className="btn small ghost" onClick={() => setNl(null)}>Clear</button>
          </div>
          {nl.products.length > 0 && <>
            {nl.relaxedColour && (
              <div className="notice small">
                No {String(nl.filters.colour)} pieces match yet, so here are other {nl.relaxedColour} shades.
              </div>
            )}
            <h3>{nl.relaxedColour ? 'Closest colour matches' : 'Exact matches'} ({nl.products.length})</h3>
            <div className="grid products">{nl.products.map((p) => <ProductCard key={p.id} p={p} onOpen={setOpen} />)}</div>
          </>}
          <h3>Closest by meaning</h3>
          <div className="grid products">{nl.semantic.map((s) => <ProductCard key={s.product.id} p={s.product} similarity={s.similarity} onOpen={setOpen} />)}</div>
        </section>
      )}

      <div className="card row" style={{ marginBottom: 16 }}>
        <label className="field">Category
          <select className="input" value={filters.category} onChange={set('category')}>
            {CATEGORIES.map((c) => <option key={c} value={c}>{c ? label(c) : 'All'}</option>)}
          </select>
        </label>
        <label className="field">Occasion
          <select className="input" value={filters.occasion} onChange={set('occasion')}>
            {OCCASIONS.map((c) => <option key={c} value={c}>{c ? label(c) : 'Any'}</option>)}
          </select>
        </label>
        <label className="field">Colour<input className="input" value={filters.colour} onChange={set('colour')} placeholder="e.g. green" /></label>
        <label className="field">Max price (₹)<input className="input" type="number" min="0" value={filters.priceMax} onChange={set('priceMax')} /></label>
        <label className="field" style={{ flex: 1 }}>Keyword<input className="input" value={filters.q} onChange={set('q')} placeholder="name or description" /></label>
      </div>

      {error && <div className="notice error" role="alert">{error}</div>}
      {page && <p className="muted small">{page.total} products</p>}
      <div className="grid products">{page?.items.map((p) => <ProductCard key={p.id} p={p} onOpen={setOpen} />)}</div>

      {open && <ProductModal product={open} onClose={() => setOpen(null)} onOpen={setOpen} />}
    </>
  )
}

function ProductModal({ product, onClose, onOpen }: { product: Product; onClose: () => void; onOpen: (p: Product) => void }) {
  const [detail, setDetail] = useState<Product | null>(null)
  const [similar, setSimilar] = useState<Scored[]>([])
  useEffect(() => {
    get<Product>(`/api/v1/products/${product.id}`).then(setDetail).catch(() => setDetail(product))
    get<Scored[]>(`/api/v1/products/${product.id}/similar?limit=4`).then(setSimilar).catch(() => setSimilar([]))
  }, [product])
  useEffect(() => {
    const onKey = (e: KeyboardEvent) => e.key === 'Escape' && onClose()
    window.addEventListener('keydown', onKey)
    return () => window.removeEventListener('keydown', onKey)
  }, [onClose])
  const p = detail ?? product
  return (
    <div className="modal-backdrop" onClick={onClose}>
      <div className="card modal stack" role="dialog" aria-modal="true" aria-label={p.name} onClick={(e) => e.stopPropagation()}>
        <div className="row" style={{ alignItems: 'flex-start' }}>
          <div style={{ width: 280, maxWidth: '100%' }}><ProductThumb p={p} size={280} /></div>
          <div className="stack" style={{ flex: 1, minWidth: 220 }}>
            <h2>{p.name}</h2>
            <span className="price" style={{ fontSize: '1.3rem' }}>{inr(p.priceInr)}</span>
            <p>{p.description}</p>
            <div className="row">
              <span className="chip"><span className="dot" style={{ background: p.colourHex }} />{p.colourName}</span>
              {p.fabric && <span className="chip">{label(p.fabric)}</span>}
              {p.silhouette && <span className="chip">{label(p.silhouette)}</span>}
              <span className="chip">{label(p.occasion)}</span>
            </div>
            <span className="muted small">Sold by {p.tenantName}</span>
          </div>
          <button className="btn small ghost" onClick={onClose} aria-label="Close">✕</button>
        </div>
        {similar.length > 0 && <>
          <h3>Similar pieces</h3>
          <div className="grid products">{similar.map((s) => <ProductCard key={s.product.id} p={s.product} similarity={s.similarity} onOpen={onOpen} />)}</div>
        </>}
      </div>
    </div>
  )
}

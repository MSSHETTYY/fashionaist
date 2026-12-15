import { Suspense, lazy, useCallback, useEffect, useMemo, useReducer, useRef, useState } from 'react'
import { Link, useLocation, useNavigate, useParams } from 'react-router-dom'
import {
  type Completion, type Design, type Page, type Product, type Profile, type Retailer, type Review, type Scored,
  api, errorMessage, get, inr, post,
} from '../api'
import ProductCard, { ProductThumb } from '../components/ProductCard'
import Garment from '../design/Garment'
import { AccessoryPicker, ColourRow, EmbellishmentCards, FabricTiles, PromptBar, SilhouetteTiles } from '../design/controls'
import { BLANK_SPEC, type DesignSpec, OPTIONS, TAGS, applyPatch, describe, label } from '../design/spec'
import AvatarPanel from '../design3d/AvatarPanel'
import { type Avatar, loadAvatar, saveAvatar } from '../design3d/avatar'

// three.js is large: load the 3D studio only when the Playground opens.
const Viewer3D = lazy(() => import('../design3d/Viewer3D'))

// --- undo/redo: history is a stack of specs (the renderer is a pure function of the spec) --------

interface History { past: DesignSpec[]; present: DesignSpec; future: DesignSpec[] }
type Action = { type: 'set'; spec: DesignSpec } | { type: 'reset'; spec: DesignSpec } | { type: 'undo' } | { type: 'redo' }

function history(state: History, action: Action): History {
  switch (action.type) {
    case 'set':
      if (JSON.stringify(action.spec) === JSON.stringify(state.present)) return state
      return { past: [...state.past, state.present].slice(-50), present: action.spec, future: [] }
    case 'reset':
      return { past: [], present: action.spec, future: [] }
    case 'undo':
      if (!state.past.length) return state
      return { past: state.past.slice(0, -1), present: state.past[state.past.length - 1], future: [state.present, ...state.future] }
    case 'redo':
      if (!state.future.length) return state
      return { past: [...state.past, state.present], present: state.future[0], future: state.future.slice(1) }
  }
}

type Tab = 'shape' | 'fabric' | 'details' | 'styling' | 'model' | 'save'
const TABS: [Tab, string][] = [['shape', 'Shape'], ['fabric', 'Fabric'], ['details', 'Embellish'], ['styling', 'Accessories'], ['model', 'Your model'], ['save', 'Save']]

export default function Playground() {
  const { id } = useParams()
  const location = useLocation()
  const navigate = useNavigate()
  const incoming = (location.state ?? {}) as { spec?: DesignSpec; name?: string }

  const [state, dispatch] = useReducer(history, { past: [], present: incoming.spec ?? BLANK_SPEC, future: [] })
  const spec = state.present
  const [design, setDesign] = useState<Design | null>(null)
  const [name, setName] = useState(incoming.name ?? 'My design')
  const [tags, setTags] = useState<string[]>([])
  const [estimate, setEstimate] = useState<number | null>(null)
  const [review, setReview] = useState<Review | null>(null)
  const [dismissed, setDismissed] = useState<string[]>([])
  const [budget, setBudget] = useState('')
  const [catalogue, setCatalogue] = useState<Product[]>([])
  const [closest, setClosest] = useState<Scored[]>([])
  const [message, setMessage] = useState<{ kind: 'ok' | 'error'; text: string } | null>(null)
  const [saving, setSaving] = useState(false)
  const [tab, setTab] = useState<Tab>('shape')
  const [view, setView] = useState<'3d' | 'sketch'>('3d')
  const [avatar, setAvatarState] = useState<Avatar>(loadAvatar)
  const setAvatar = (a: Avatar) => { setAvatarState(a); saveAvatar(a) }

  const set = useCallback((patch: Partial<DesignSpec>) => dispatch({ type: 'set', spec: { ...spec, ...patch } }), [spec])
  const dirty = !design || JSON.stringify(design.spec) !== JSON.stringify(spec) || design.name !== name
    || JSON.stringify(design.tags) !== JSON.stringify(tags)

  // Load a saved design; going from /playground/:id back to /playground starts a fresh one.
  const previousId = useRef(id)
  useEffect(() => {
    const leftDesign = previousId.current && !id
    previousId.current = id
    if (leftDesign) {
      setDesign(null); setName('My design'); setTags([]); setReview(null); setClosest([]); setMessage(null)
      dispatch({ type: 'reset', spec: BLANK_SPEC })
      return
    }
    if (!id) return
    get<Design>(`/api/v1/designs/${id}`).then((d) => {
      setDesign(d); setName(d.name); setTags(d.tags); dispatch({ type: 'reset', spec: d.spec })
    }).catch((e) => setMessage({ kind: 'error', text: errorMessage(e) }))
  }, [id])

  // Accessories for the styling studio.
  useEffect(() => {
    Promise.all(['SHOES', 'BAG', 'JEWELLERY', 'DUPATTA', 'OUTERWEAR'].map((c) =>
      get<Page<Product>>(`/api/v1/products?category=${c}&size=60`).then((p) => p.items)))
      .then((lists) => setCatalogue(lists.flat())).catch(() => setCatalogue([]))
  }, [])

  // Live price estimate (debounced).
  useEffect(() => {
    const t = window.setTimeout(() => {
      post<{ estimatedPrice: number }>('/api/v1/designs/estimate', { spec }).then((r) => setEstimate(r.estimatedPrice)).catch(() => setEstimate(null))
    }, 250)
    return () => window.clearTimeout(t)
  }, [spec])

  // Keyboard undo/redo.
  useEffect(() => {
    const onKey = (e: KeyboardEvent) => {
      if (!(e.ctrlKey || e.metaKey) || e.key.toLowerCase() !== 'z') return
      if ((e.target as HTMLElement).tagName === 'INPUT' || (e.target as HTMLElement).tagName === 'TEXTAREA') return
      e.preventDefault()
      dispatch({ type: e.shiftKey ? 'redo' : 'undo' })
    }
    window.addEventListener('keydown', onKey)
    return () => window.removeEventListener('keydown', onKey)
  }, [])

  async function save() {
    setSaving(true); setMessage(null)
    try {
      if (!design) {
        const { data } = await api<Design>('/api/v1/designs', { method: 'POST', json: { name, spec, tags } })
        setDesign(data)
        navigate(`/playground/${data.id}`, { replace: true })
        setMessage({ kind: 'ok', text: 'Saved. +10 XP for your first save of this design.' })
      } else {
        const { data } = await api<Design>(`/api/v1/designs/${design.id}`, {
          method: 'PUT', json: { name, spec, tags }, headers: { 'If-Match': `"${design.version}"` },
        })
        setDesign(data)
        setMessage({ kind: 'ok', text: `Saved version ${data.version}.` })
      }
    } catch (e) {
      setMessage({ kind: 'error', text: errorMessage(e) })
    } finally { setSaving(false) }
  }

  async function askStylist() {
    try {
      setReview(await post<Review>('/api/v1/stylist/review', { spec, tags, budget: budget ? Number(budget) : null }))
      setDismissed([])
    } catch (e) { setMessage({ kind: 'error', text: errorMessage(e) }) }
  }

  function accept(s: Review['suggestions'][number]) {
    dispatch({ type: 'set', spec: applyPatch(spec, s.patch) })
    setDismissed([...dismissed, s.id])
  }

  async function duplicate() {
    if (!design) return
    const copy = await post<Design>(`/api/v1/designs/${design.id}/duplicate`)
    navigate(`/playground/${copy.id}`)
  }

  async function shopClosest() {
    if (!design) return
    try { setClosest(await get<Scored[]>(`/api/v1/designs/${design.id}/closest-match?limit=4`)) }
    catch (e) { setMessage({ kind: 'error', text: errorMessage(e) }) }
  }

  const productById = useMemo(() => new Map(catalogue.map((p) => [p.id, p])), [catalogue])
  const lehenga = spec.garment === 'LEHENGA'
  const silhouettes = lehenga ? (['A_LINE', 'BALL_GOWN'] as const) : OPTIONS.silhouette
  const styling = spec.styling ?? {}
  const chosen = [styling.shoes, styling.bag, ...(styling.jewellery ?? []), styling.outerwear]
    .filter(Boolean).map((pid) => productById.get(pid as string)).filter(Boolean) as Product[]
  const lookTotal = (estimate ?? 0) + chosen.reduce((sum, p) => sum + Number(p.priceInr), 0)

  function setStyling(key: string, value: string) {
    const next = { ...styling, [key]: key === 'jewellery' ? (value ? [value] : []) : (value || null) }
    set({ styling: next })
  }

  return (
    <>
      <div className="page-head">
        <div>
          <h1>Design Playground</h1>
          <p>{spec.source?.kind === 'INSPIRATION' ? 'Pre-filled from your inspiration photo. ' : ''}Every change redraws instantly. Ctrl+Z to undo.</p>
        </div>
        <div className="row">
          <button className="btn" onClick={() => dispatch({ type: 'undo' })} disabled={!state.past.length}>↶ Undo</button>
          <button className="btn" onClick={() => dispatch({ type: 'redo' })} disabled={!state.future.length}>↷ Redo</button>
          {design && <button className="btn" onClick={duplicate}>Duplicate</button>}
          <button className="btn primary" onClick={save} disabled={saving || !dirty}>
            {saving ? 'Saving…' : design ? (dirty ? `Save v${design.version + 1}` : `Saved v${design.version}`) : 'Save design'}
          </button>
        </div>
      </div>
      {message && <div className={`notice ${message.kind}`} role="status" style={{ marginBottom: 14 }}>{message.text}</div>}

      <div className="playground">
        <div className="stage">
          <div className="view-toggle" role="group" aria-label="Preview style">
            <button type="button" className={view === '3d' ? 'on' : ''} aria-pressed={view === '3d'} onClick={() => setView('3d')}>3D model</button>
            <button type="button" className={view === 'sketch' ? 'on' : ''} aria-pressed={view === 'sketch'} onClick={() => setView('sketch')}>Sketch</button>
          </div>
          {view === '3d'
            ? <Suspense fallback={<div className="viewer3d-canvas loading" style={{ height: 560 }}>Loading the 3D studio…</div>}>
                <Viewer3D spec={spec} avatar={avatar} />
              </Suspense>
            : <Garment spec={spec} size={340} />}
          <p className="small muted" aria-live="polite" style={{ textAlign: 'center', maxWidth: 340 }}>{describe(spec)}</p>
          <div className="card row" style={{ width: '100%' }}>
            <div className="kpi"><span className="value">{inr(estimate)}</span><span className="label">Estimate, not a quote</span></div>
            <span className="spacer" />
            {chosen.length > 0 && <div className="kpi"><span className="value" style={{ fontSize: '1.3rem' }}>{inr(lookTotal)}</span><span className="label">Full look</span></div>}
          </div>
          {chosen.length > 0 && (
            <div className="card" style={{ width: '100%' }}>
              <h3>Moodboard</h3>
              <div className="grid" style={{ gridTemplateColumns: 'repeat(4, 1fr)', gap: 8 }}>
                {chosen.map((p) => <div key={p.id} title={p.name}><ProductThumb p={p} size={80} /></div>)}
              </div>
            </div>
          )}
        </div>

        <div className="controls">
          <PromptBar spec={spec} tags={tags} onApply={(next, nextTags) => { dispatch({ type: 'set', spec: next }); setTags(nextTags) }} />

          <div className="card stack" style={{ gap: 16 }}>
            <div className="tabs" role="tablist" aria-label="Design controls">
              {TABS.map(([key, text]) => (
                <button key={key} role="tab" aria-selected={tab === key} className={`tab ${tab === key ? 'on' : ''}`} onClick={() => setTab(key)}>
                  {text}
                </button>
              ))}
            </div>

            {tab === 'shape' && <>
              <Choice legend="Garment" options={OPTIONS.garment} value={spec.garment} onChange={(garment) => set({
                garment, silhouette: garment === 'LEHENGA' && !['A_LINE', 'BALL_GOWN'].includes(spec.silhouette) ? 'A_LINE' : spec.silhouette,
                length: garment === 'LEHENGA' ? 'FLOOR' : spec.length,
                embellishments: garment === 'LEHENGA' ? spec.embellishments : spec.embellishments.filter((e) => e.zone !== 'DUPATTA'),
              })} />
              <SilhouetteTiles options={silhouettes} value={spec.silhouette}
                onChange={(silhouette) => set({ silhouette, waistline: silhouette === 'EMPIRE' ? 'EMPIRE' : spec.waistline })} />
              <Choice legend="Neckline" options={OPTIONS.neckline} value={spec.neckline} onChange={(neckline) => set({ neckline })} />
              <Choice legend="Sleeves" options={OPTIONS.sleeves} value={spec.sleeves} onChange={(sleeves) => set({ sleeves })} />
              {!lehenga && <Choice legend="Length" options={OPTIONS.length} value={spec.length} onChange={(length) => set({ length })} />}
              {!lehenga && <Choice legend="Waistline" options={OPTIONS.waistline} value={spec.waistline} onChange={(waistline) => set({ waistline })} />}
            </>}

            {tab === 'fabric' && <>
              <FabricTiles value={spec.fabric} colour={spec.palette.primary} onChange={(fabric) => set({ fabric })} />
              <ColourRow legend="Main colour" value={spec.palette.primary}
                onChange={(primary) => primary && set({ palette: { ...spec.palette, primary } })} />
              <ColourRow legend="Accent (trims and embellishments)" value={spec.palette.accent ?? null} allowNone
                onChange={(accent) => set({ palette: { ...spec.palette, accent } })} />
            </>}

            {tab === 'details' && (
              <EmbellishmentCards value={spec.embellishments} lehenga={lehenga}
                accent={spec.palette.accent ?? (spec.palette.primary)} onChange={(embellishments) => set({ embellishments })} />
            )}

            {tab === 'styling' && <>
              <p className="small muted" style={{ margin: 0 }}>Tap a piece to add it to your look; tap again to remove it.</p>
              <AccessoryPicker title="Shoes" items={catalogue.filter((p) => p.category === 'SHOES')} selected={styling.shoes ?? null}
                onPick={(pid) => setStyling('shoes', pid ?? '')} />
              <AccessoryPicker title="Bag" items={catalogue.filter((p) => p.category === 'BAG')} selected={styling.bag ?? null}
                onPick={(pid) => setStyling('bag', pid ?? '')} />
              <AccessoryPicker title="Jewellery" items={catalogue.filter((p) => p.category === 'JEWELLERY')} selected={styling.jewellery?.[0] ?? null}
                onPick={(pid) => setStyling('jewellery', pid ?? '')} />
              <AccessoryPicker title={lehenga ? 'Dupatta' : 'Dupatta / outerwear'} items={catalogue.filter((p) => p.category === 'DUPATTA' || p.category === 'OUTERWEAR')}
                selected={styling.outerwear ?? null} onPick={(pid) => setStyling('outerwear', pid ?? '')} />
            </>}

            {tab === 'model' && <AvatarPanel avatar={avatar} onChange={setAvatar} />}

            {tab === 'save' && <>
              <label className="field">Design name<input className="input" value={name} maxLength={120} onChange={(e) => setName(e.target.value)} /></label>
              <fieldset className="segmented">
                <legend>Occasion & season</legend>
                {TAGS.map((t) => (
                  <label key={t}>
                    <input type="checkbox" checked={tags.includes(t)}
                      onChange={(e) => setTags(e.target.checked ? [...tags, t] : tags.filter((x) => x !== t))} />
                    <span>{label(t)}</span>
                  </label>
                ))}
              </fieldset>
              <button className="btn primary" onClick={save} disabled={saving || !dirty} style={{ alignSelf: 'flex-start' }}>
                {saving ? 'Saving…' : design ? (dirty ? `Save version ${design.version + 1}` : 'All changes saved') : 'Save design'}
              </button>
            </>}
          </div>
        </div>

        <div className="stack">
          <section className="card stack">
            <h2 style={{ margin: 0 }}>AI stylist</h2>
            <p className="small muted" style={{ margin: 0 }}>Explainable suggestions from colour theory, proportion, occasion and budget. Accept or reject each.</p>
            <div className="row">
              <label className="field" style={{ flex: 1 }}>Budget (₹, optional)
                <input className="input" type="number" min="1" value={budget} onChange={(e) => setBudget(e.target.value)} />
              </label>
              <button className="btn gold" style={{ alignSelf: 'flex-end' }} onClick={askStylist}>Review my look</button>
            </div>
            {review && <p className="small" style={{ margin: 0 }}>{review.summary}</p>}
            {review?.suggestions.filter((s) => !dismissed.includes(s.id)).map((s) => (
              <div key={s.id} className="suggestion">
                <h4>{s.message}</h4>
                <p>{s.rationale}</p>
                <div className="row">
                  <button className="btn small primary" onClick={() => accept(s)}>Accept</button>
                  <button className="btn small" onClick={() => setDismissed([...dismissed, s.id])}>Reject</button>
                  <span className="chip">{label(s.category)}</span>
                </div>
              </div>
            ))}
            <Link to="/assistant" state={{ designId: design?.id }} className="small">Ask the assistant about this design →</Link>
          </section>

          {design && !dirty && <ChallengePanel designId={design.id} />}
          {design && !dirty && <QuotePanel designId={design.id} />}

          {design && (
            <section className="card stack">
              <h3 style={{ margin: 0 }}>Shop the closest match</h3>
              <p className="small muted" style={{ margin: 0 }}>Real pieces nearest to your design, found by embedding search.</p>
              <button className="btn" onClick={shopClosest}>Find similar pieces</button>
              <div className="grid" style={{ gridTemplateColumns: '1fr 1fr' }}>
                {closest.map((s) => <ProductCard key={s.product.id} p={s.product} similarity={s.similarity} />)}
              </div>
            </section>
          )}
          {!design && <div className="notice small">Save the design to complete challenges, request a quote and shop the closest match.</div>}
          {design && dirty && <div className="notice small">Save your changes to complete challenges or request a quote.</div>}
        </div>
      </div>
    </>
  )
}

function Choice<T extends string>({ legend, options, value, onChange }: {
  legend: string; options: readonly T[]; value: T; onChange: (v: T) => void
}) {
  return (
    <fieldset className="segmented">
      <legend>{legend}</legend>
      {options.map((o) => (
        <label key={o}>
          <input type="radio" name={legend} value={o} checked={value === o} onChange={() => onChange(o)} />
          <span>{label(o)}</span>
        </label>
      ))}
    </fieldset>
  )
}

function ChallengePanel({ designId }: { designId: string }) {
  const [profile, setProfile] = useState<Profile | null>(null)
  const [result, setResult] = useState<Completion | null>(null)
  useEffect(() => { get<Profile>('/api/v1/gamification/profile').then(setProfile).catch(() => setProfile(null)) }, [result])
  if (!profile) return null
  const open = profile.challenges.filter((c) => !c.completed)
  return (
    <section className="card stack">
      <div className="row"><h3 style={{ margin: 0 }}>Challenges</h3><span className="spacer" /><span className="chip gold">{profile.xp} XP</span></div>
      {open.length === 0 && <p className="small muted">All challenges complete. Impressive!</p>}
      {open.map((c) => (
        <div key={c.id} className="row small">
          <span style={{ flex: 1 }}><b>{c.title}</b> · {c.xpReward} XP<br /><span className="muted">{c.description}</span></span>
          <button className="btn small" onClick={async () => setResult(await post<Completion>(`/api/v1/gamification/challenges/${c.id}/complete`, { designId }))}>
            Submit
          </button>
        </div>
      ))}
      {result && (
        <div className={`notice ${result.completed ? 'ok' : 'error'}`} role="status">
          {result.completed ? (result.xpAwarded ? `+${result.xpAwarded} XP! ` : '') : 'Not yet: '}{result.reason}
        </div>
      )}
    </section>
  )
}

function QuotePanel({ designId }: { designId: string }) {
  const [retailers, setRetailers] = useState<Retailer[]>([])
  const [tenant, setTenant] = useState('')
  const [note, setNote] = useState('')
  const [done, setDone] = useState<string | null>(null)
  const [error, setError] = useState<string | null>(null)
  // One key per form instance: a double click or retry can never create two orders.
  const [key] = useState(() => crypto.randomUUID())
  useEffect(() => { get<Retailer[]>('/api/v1/retailers').then((r) => { setRetailers(r); setTenant(r[0]?.id ?? '') }).catch(() => {}) }, [])
  async function submit() {
    try {
      const order = await post<{ id: string; status: string; tenantName: string }>('/api/v1/orders', { designId, tenantId: tenant, note: note || null }, { 'Idempotency-Key': key })
      setDone(`Sent to ${order.tenantName}: ${order.status.toLowerCase()}. Track it in My designs.`)
    } catch (e) { setError(errorMessage(e)) }
  }
  return (
    <section className="card stack">
      <h3 style={{ margin: 0 }}>Request a quote</h3>
      {done ? <div className="notice ok">{done}</div> : <>
        <label className="field">Retailer
          <select className="input" value={tenant} onChange={(e) => setTenant(e.target.value)}>
            {retailers.map((r) => <option key={r.id} value={r.id}>{r.name}</option>)}
          </select>
        </label>
        <label className="field">Note (optional)<textarea className="input" rows={2} maxLength={1000} value={note} onChange={(e) => setNote(e.target.value)} /></label>
        {error && <div className="notice error">{error}</div>}
        <button className="btn" onClick={submit} disabled={!tenant}>Submit for quote</button>
      </>}
    </section>
  )
}

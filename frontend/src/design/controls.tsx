import { type FormEvent, useState } from 'react'
import { type Product, errorMessage, inr, post } from '../api'
import { type DesignSpec, type Embellishment, type EmbellishmentType, type Zone, PALETTE, colourName, label } from './spec'

// --- "Describe a change" -------------------------------------------------------------------------

interface PromptResult {
  spec: DesignSpec; tags: string[]; changes: string[]; unknown: string[]; estimatedPrice: number; description: string
}

const EXAMPLES = [
  'red velvet mermaid with long sleeves',
  'add gold embroidery on the hem',
  'make it a lehenga with a zari border',
  'off shoulder, blush pink chiffon',
  'add silver heels and a clutch',
  'a bit darker, and shorter',
]

/** Plain-English edits. The result is applied as one undoable step, with a list of exactly what changed. */
export function PromptBar({ spec, tags, onApply }: {
  spec: DesignSpec; tags: string[]; onApply: (spec: DesignSpec, tags: string[]) => void
}) {
  const [text, setText] = useState('')
  const [busy, setBusy] = useState(false)
  const [result, setResult] = useState<PromptResult | null>(null)
  const [error, setError] = useState<string | null>(null)

  async function run(prompt: string, e?: FormEvent) {
    e?.preventDefault()
    if (!prompt.trim() || busy) return
    setBusy(true); setError(null)
    try {
      const r = await post<PromptResult>('/api/v1/designs/prompt', { prompt, spec, tags })
      setResult(r)
      if (r.changes.length) onApply(r.spec, r.tags)
      setText('')
    } catch (err) {
      setError(errorMessage(err))
    } finally { setBusy(false) }
  }

  return (
    <section className="card prompt-card">
      <form className="prompt-row" onSubmit={(e) => run(text, e)}>
        <span className="prompt-icon" aria-hidden="true">✦</span>
        <label className="sr-only" htmlFor="design-prompt">Describe a change</label>
        <input id="design-prompt" className="prompt-input" value={text} maxLength={300} onChange={(e) => setText(e.target.value)}
          placeholder="Describe a change, e.g. “make it emerald silk with gold embroidery on the hem”" autoComplete="off" />
        <button className="btn primary" disabled={busy || !text.trim()}>{busy ? 'Applying…' : 'Apply'}</button>
      </form>
      {!result && !error && (
        <div className="row small">
          <span className="muted">Try:</span>
          {EXAMPLES.map((ex) => <button key={ex} type="button" className="chip-btn" onClick={() => run(ex)}>{ex}</button>)}
        </div>
      )}
      {error && <div className="notice error small" role="alert">{error}</div>}
      {result && (
        <div className="prompt-result" role="status">
          {result.changes.length > 0
            ? <ul>{result.changes.map((c) => <li key={c}>✓ {c}</li>)}</ul>
            : <p className="small muted" style={{ margin: 0 }}>Nothing to change in that.</p>}
          {result.unknown.length > 0 && (
            <p className="small" style={{ margin: '6px 0 0' }}>
              I didn’t understand: <b>{result.unknown.join(', ')}</b>. Try colours, fabrics, silhouettes, necklines, sleeves,
              lengths, embroidery, sequins, borders, or accessories like heels and clutches.
            </p>
          )}
          <button type="button" className="btn small ghost" onClick={() => setResult(null)}>Dismiss</button>
        </div>
      )}
    </section>
  )
}

// --- silhouette pictures -------------------------------------------------------------------------

const SIL_ICON: Record<string, string> = {
  A_LINE: 'M20 6 L28 6 L30 18 L40 58 L8 58 L18 18 Z',
  BALL_GOWN: 'M20 6 L28 6 L30 18 C44 26 46 46 46 58 L2 58 C2 46 4 26 18 18 Z',
  MERMAID: 'M20 6 L28 6 L30 18 L31 30 L28 42 C34 48 40 54 42 58 L6 58 C8 54 14 48 20 42 L17 30 L18 18 Z',
  SHEATH: 'M20 6 L28 6 L30 18 L31 30 L30 58 L18 58 L17 30 L18 18 Z',
  EMPIRE: 'M20 6 L28 6 L29 13 C34 26 38 42 39 58 L9 58 C10 42 14 26 19 13 Z',
}

export function SilhouetteTiles({ options, value, onChange }: {
  options: readonly string[]; value: string; onChange: (v: DesignSpec['silhouette']) => void
}) {
  return (
    <fieldset className="tiles">
      <legend>Silhouette</legend>
      {options.map((o) => (
        <label key={o} className={`tile ${value === o ? 'on' : ''}`}>
          <input type="radio" name="silhouette" value={o} checked={value === o} onChange={() => onChange(o as DesignSpec['silhouette'])} />
          <svg viewBox="0 0 48 62" width="40" height="52" aria-hidden="true"><path d={SIL_ICON[o]} fill="currentColor" /></svg>
          <span>{label(o)}</span>
        </label>
      ))}
    </fieldset>
  )
}

// --- real fabric swatches, tinted with the chosen colour -----------------------------------------

const FABRIC_INFO: Record<DesignSpec['fabric'], string> = {
  SATIN: 'Glossy, fluid, catches the light',
  SILK: 'Soft lustre, rich drape',
  VELVET: 'Plush and deep, for winter',
  CHIFFON: 'Light, sheer and floaty',
  COTTON: 'Matte, breathable, for daytime',
}

export function FabricTiles({ value, colour, onChange }: {
  value: DesignSpec['fabric']; colour: string; onChange: (f: DesignSpec['fabric']) => void
}) {
  return (
    <fieldset className="tiles fabrics">
      <legend>Fabric</legend>
      {(Object.keys(FABRIC_INFO) as DesignSpec['fabric'][]).map((f) => (
        <label key={f} className={`tile fabric ${value === f ? 'on' : ''}`}>
          <input type="radio" name="fabric" value={f} checked={value === f} onChange={() => onChange(f)} />
          <span className="swatch-img" style={{ backgroundColor: colour, backgroundImage: `url(/fabrics/${f.toLowerCase()}.jpg)` }} aria-hidden="true" />
          <span className="tile-text"><b>{label(f)}</b><small>{FABRIC_INFO[f]}</small></span>
        </label>
      ))}
    </fieldset>
  )
}

export function ColourRow({ legend, value, onChange, allowNone = false }: {
  legend: string; value: string | null; onChange: (hex: string | null) => void; allowNone?: boolean
}) {
  return (
    <fieldset className="tiles">
      <legend>{legend}: <span className="muted">{colourName(value)}</span></legend>
      <div className="swatches">
        {allowNone && (
          <button type="button" className="swatch" aria-pressed={value === null} aria-label="No accent" title="none"
            style={{ background: 'repeating-linear-gradient(45deg, var(--surface), var(--surface) 4px, var(--line) 4px, var(--line) 6px)' }}
            onClick={() => onChange(null)} />
        )}
        {PALETTE.map((c) => (
          <button key={c.hex} type="button" className="swatch" style={{ background: c.hex }} title={c.name} aria-label={c.name}
            aria-pressed={value?.toUpperCase() === c.hex} onClick={() => onChange(c.hex)} />
        ))}
        <label className="swatch" title="Custom colour" style={{ background: 'conic-gradient(red, yellow, lime, aqua, blue, magenta, red)', position: 'relative' }}>
          <span className="sr-only">Custom {legend.toLowerCase()}</span>
          <input type="color" value={value ?? '#ffffff'} onChange={(e) => onChange(e.target.value.toUpperCase())}
            style={{ opacity: 0, position: 'absolute', inset: 0, cursor: 'pointer' }} />
        </label>
      </div>
    </fieldset>
  )
}

// --- embellishment cards -------------------------------------------------------------------------

const EMB: { type: EmbellishmentType; title: string; hint: string; zones: Zone[]; preview: string }[] = [
  { type: 'FLORAL_EMBROIDERY', title: 'Floral embroidery', hint: 'Thread flowers in your accent colour', zones: ['BODICE', 'SKIRT', 'SLEEVES', 'HEM', 'DUPATTA'], preview: '' },
  { type: 'SEQUINS', title: 'Sequins', hint: 'Sparkle that catches the light', zones: ['SKIRT', 'BODICE', 'SLEEVES', 'HEM', 'DUPATTA'], preview: '/fabrics/sequins.jpg' },
  { type: 'ZARI_BORDER', title: 'Zari border', hint: 'Gold metallic embroidery band', zones: ['HEM', 'BODICE', 'SLEEVES', 'DUPATTA'], preview: '/fabrics/zari.jpg' },
]

export function EmbellishmentCards({ value, accent, lehenga, onChange }: {
  value: Embellishment[]; accent: string; lehenga: boolean; onChange: (e: Embellishment[]) => void
}) {
  return (
    <div className="emb-grid">
      {EMB.map((m) => {
        const current = value.filter((e) => e.type === m.type)
        const zones = m.zones.filter((z) => lehenga || z !== 'DUPATTA')
        return (
          <div key={m.type} className={`emb-card ${current.length ? 'on' : ''}`}>
            <span className="emb-preview" aria-hidden="true"
              style={m.preview ? { backgroundColor: accent, backgroundImage: `url(${m.preview})` }
                : { background: `radial-gradient(circle at 30% 35%, ${accent} 0 4px, transparent 5px), radial-gradient(circle at 70% 65%, ${accent} 0 4px, transparent 5px), var(--surface-2)` }} />
            <div className="stack" style={{ gap: 4, flex: 1 }}>
              <b>{m.title}</b>
              <span className="small muted">{m.hint}</span>
              <div className="row" style={{ gap: 4 }}>
                {zones.map((z) => {
                  const on = current.some((e) => e.zone === z)
                  return (
                    <button key={z} type="button" className={`chip-btn ${on ? 'on' : ''}`} aria-pressed={on}
                      onClick={() => {
                        if (on) onChange(value.filter((e) => !(e.type === m.type && e.zone === z)))
                        else onChange([...value, { type: m.type, zone: z }].slice(-3))
                      }}>
                      {label(z)}
                    </button>
                  )
                })}
              </div>
            </div>
          </div>
        )
      })}
      <p className="small muted" style={{ margin: 0 }}>Up to 3 placements. Embellishments use your accent colour.</p>
    </div>
  )
}

// --- accessory photo cards -----------------------------------------------------------------------

export function AccessoryPicker({ title, items, selected, onPick }: {
  title: string; items: Product[]; selected: string | null; onPick: (id: string | null) => void
}) {
  if (!items.length) return null
  return (
    <div className="stack" style={{ gap: 6 }}>
      <b className="small" style={{ textTransform: 'uppercase', letterSpacing: '0.05em', color: 'var(--ink-2)' }}>{title}</b>
      <div className="acc-row">
        {items.map((p) => (
          <button key={p.id} type="button" className={`acc-card ${selected === p.id ? 'on' : ''}`} aria-pressed={selected === p.id}
            onClick={() => onPick(selected === p.id ? null : p.id)} title={`${p.name}, ${inr(p.priceInr)}`}>
            {p.imageUrl ? <img src={p.imageUrl} alt="" loading="lazy" /> : <span className="dot" style={{ background: p.colourHex, width: 40, height: 40 }} />}
            <span className="acc-name">{p.name}</span>
            <span className="acc-price">{inr(p.priceInr)}</span>
          </button>
        ))}
      </div>
    </div>
  )
}

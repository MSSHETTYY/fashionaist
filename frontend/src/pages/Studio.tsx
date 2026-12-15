import { type ChangeEvent, useEffect, useRef, useState } from 'react'
import { useNavigate } from 'react-router-dom'
import { type AnalysisJob, type Scored, api, errorMessage, get, post } from '../api'
import ProductCard from '../components/ProductCard'
import { type DesignSpec, OPTIONS, label } from '../design/spec'

type AttrName = keyof typeof OPTIONS

export default function Studio() {
  const navigate = useNavigate()
  const [preview, setPreview] = useState<string | null>(null)
  const [job, setJob] = useState<AnalysisJob | null>(null)
  const [corrections, setCorrections] = useState<Record<string, string>>({})
  const [matches, setMatches] = useState<Scored[]>([])
  const [error, setError] = useState<string | null>(null)
  const [busy, setBusy] = useState(false)
  const poll = useRef<number | null>(null)

  useEffect(() => () => { if (poll.current) window.clearTimeout(poll.current) }, [])

  async function onFile(e: ChangeEvent<HTMLInputElement>) {
    const file = e.target.files?.[0]
    if (!file) return
    setError(null); setJob(null); setCorrections({}); setMatches([])
    if (file.size > 8 * 1024 * 1024) { setError('Please choose an image under 8 MB.'); return }
    setPreview(URL.createObjectURL(file))
    setBusy(true)
    try {
      const form = new FormData()
      form.append('file', file)
      const { data: uploaded } = await api<{ imageId: string }>('/api/v1/images', { method: 'POST', body: form })
      const started = await post<AnalysisJob>('/api/v1/image-analysis', { imageId: uploaded.imageId })
      follow(started.jobId)
    } catch (err) {
      setError(errorMessage(err))
      setBusy(false)
    }
  }

  function follow(jobId: string) {
    get<AnalysisJob>(`/api/v1/image-analysis/${jobId}`).then((j) => {
      setJob(j)
      if (j.status === 'DONE' || j.status === 'FAILED') {
        setBusy(false)
        setMatches(j.matches)
        if (j.status === 'FAILED') setError(j.error)
      } else {
        poll.current = window.setTimeout(() => follow(jobId), 1200)
      }
    }).catch((err) => { setError(errorMessage(err)); setBusy(false) })
  }

  async function correct(attr: string, value: string) {
    const next = { ...corrections, [attr]: value }
    setCorrections(next)
    if (job) setMatches(await post<Scored[]>(`/api/v1/image-analysis/${job.jobId}/matches`, { corrections: next }))
  }

  async function designMyOwn() {
    if (!job) return
    try {
      const spec = await post<DesignSpec>(`/api/v1/image-analysis/${job.jobId}/draft-spec`, { corrections })
      navigate('/playground', { state: { spec, name: 'Inspired design' } })
    } catch (err) { setError(errorMessage(err)) }
  }

  const uncertain = job?.attributes ? Object.values(job.attributes).filter((a) => a.needs_confirmation).length : 0

  return (
    <>
      <div className="page-head">
        <div>
          <h1>AI Fashion Studio</h1>
          <p>Upload an inspiration photo. We extract generic attributes (never brands or logos), you confirm them, then design your own version.</p>
        </div>
      </div>

      <div className="grid two">
        <section className="card stack">
          <label className="btn primary" style={{ alignSelf: 'flex-start' }}>
            Choose a photo
            <input type="file" accept="image/jpeg,image/png,image/webp" onChange={onFile} className="sr-only" />
          </label>
          <span className="small muted">JPEG, PNG or WebP, up to 8 MB. Photos stay on our servers and are deleted after 30 days.</span>
          {preview && <img src={preview} alt="Your inspiration" style={{ maxWidth: '100%', maxHeight: 420, objectFit: 'contain', borderRadius: 12 }} />}
        </section>

        <section className="card stack" aria-live="polite">
          <div className="row">
            <h2 style={{ margin: 0 }}>Attributes</h2>
            <span className="spacer" />
            {job?.simulated && <span className="chip warn" title="The mock vision provider is active">Simulated AI</span>}
            {job && <span className="chip">{job.status.toLowerCase()}</span>}
          </div>
          {!job && !busy && <p className="muted">Results appear here.</p>}
          {busy && <p className="muted">Analysing your photo…</p>}
          {error && <div className="notice error" role="alert">{error}</div>}
          {job?.attributes && <>
            {uncertain > 0 && <div className="notice">{uncertain} attribute{uncertain > 1 ? 's' : ''} below 60% confidence. Please confirm.</div>}
            {(Object.keys(OPTIONS) as AttrName[]).filter((a) => job.attributes?.[a]).map((attr) => {
              const guess = job.attributes![attr]
              const value = corrections[attr] ?? guess.value
              return (
                <div key={attr} className="stack" style={{ gap: 4 }}>
                  <div className="row">
                    <label htmlFor={`attr-${attr}`} style={{ fontWeight: 600, minWidth: 90 }}>{label(attr)}</label>
                    <select id={`attr-${attr}`} className="input" style={{ width: 'auto', flex: 1 }} value={value}
                      onChange={(e) => correct(attr, e.target.value)}>
                      {OPTIONS[attr].map((o) => <option key={o} value={o}>{label(o)}</option>)}
                    </select>
                    {guess.needs_confirmation && !corrections[attr] && <span className="chip warn">confirm</span>}
                    {corrections[attr] && <span className="chip ok">corrected</span>}
                  </div>
                  <div className="row small muted">
                    <div className="bar" style={{ flex: 1 }} aria-hidden="true"><span style={{ width: `${guess.confidence * 100}%` }} /></div>
                    {Math.round(guess.confidence * 100)}% sure it's {label(guess.value).toLowerCase()}
                  </div>
                </div>
              )
            })}
            <div className="row">
              <strong>Colours</strong>
              {job.colours?.map((c) => <span key={c.hex} className="chip"><span className="dot" style={{ background: c.hex }} />{c.name} {Math.round(c.share * 100)}%</span>)}
            </div>
            <button className="btn gold" onClick={designMyOwn}>Design my own version →</button>
          </>}
        </section>
      </div>

      {matches.length > 0 && (
        <section style={{ marginTop: 24 }}>
          <h2>Matching catalogue pieces</h2>
          <div className="grid products">{matches.map((s) => <ProductCard key={s.product.id} p={s.product} similarity={s.similarity} />)}</div>
        </section>
      )}
    </>
  )
}

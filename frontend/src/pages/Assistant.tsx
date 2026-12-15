import { type FormEvent, useEffect, useRef, useState } from 'react'
import { useLocation } from 'react-router-dom'
import { type AssistantReply, type Design, errorMessage, get, post } from '../api'
import { useAuth } from '../auth'

interface Message { role: 'user' | 'assistant'; content: string; reply?: AssistantReply }

const EXAMPLES = [
  'What should I wear to a winter wedding?',
  'Which jewellery suits an off-shoulder neckline?',
  'What colours are good for a mehendi?',
  'Can a mermaid gown be knee length?',
  'How do I care for a silk lehenga?',
  'How do challenges and XP work?',
]

const KIND_LABEL = { KNOWLEDGE: 'Style guide', PRODUCT: 'Catalogue', DESIGN: 'Your design' } as const

/**
 * RAG chat: questions are answered from FashionAIst's style guides, the live catalogue and
 * (optionally) one of your designs, with numbered citations you can check.
 */
export default function Assistant() {
  const { isRetailer } = useAuth()
  const location = useLocation()
  const [messages, setMessages] = useState<Message[]>([])
  const [input, setInput] = useState('')
  const [designs, setDesigns] = useState<Design[]>([])
  const [designId, setDesignId] = useState<string>((location.state as { designId?: string } | null)?.designId ?? '')
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<string | null>(null)
  const end = useRef<HTMLDivElement>(null)

  useEffect(() => { if (!isRetailer) get<Design[]>('/api/v1/designs').then(setDesigns).catch(() => {}) }, [isRetailer])
  useEffect(() => { end.current?.scrollIntoView({ behavior: 'smooth' }) }, [messages, busy])

  async function ask(question: string, e?: FormEvent) {
    e?.preventDefault()
    const q = question.trim()
    if (!q || busy) return
    const history = messages.map(({ role, content }) => ({ role, content }))
    setMessages((m) => [...m, { role: 'user', content: q }])
    setInput('')
    setBusy(true)
    setError(null)
    try {
      const reply = await post<AssistantReply>('/api/v1/assistant/ask', { question: q, designId: designId || null, history })
      setMessages((m) => [...m, { role: 'assistant', content: reply.answer, reply }])
    } catch (err) {
      setError(errorMessage(err))
    } finally {
      setBusy(false)
    }
  }

  return (
    <>
      <div className="page-head">
        <div>
          <h1>Ask FashionAIst</h1>
          <p>Answers come from our style guides and catalogue, with sources you can check.</p>
        </div>
        {designs.length > 0 && (
          <label className="field">Ground answers in a design
            <select className="input" value={designId} onChange={(e) => setDesignId(e.target.value)}>
              <option value="">No design</option>
              {designs.map((d) => <option key={d.id} value={d.id}>{d.name}</option>)}
            </select>
          </label>
        )}
      </div>

      <div className="card chat">
        {messages.length === 0 && (
          <div className="stack">
            <p className="muted">Try one of these:</p>
            <div className="row">{EXAMPLES.map((q) => <button key={q} className="btn small" onClick={() => ask(q)}>{q}</button>)}</div>
          </div>
        )}
        {messages.map((m, i) => (
          <div key={i} className={`msg ${m.role}`}>
            {m.content}
            {m.reply && (
              <div className="sources">
                {m.reply.citations.length > 0 && <span className="small muted">Sources</span>}
                {m.reply.citations.map((c) => (
                  <div key={c.id} className="source">
                    <b>[{c.id}]</b>
                    <span className="chip">{KIND_LABEL[c.kind]}</span>
                    <span><b>{c.title}</b>{c.kind === 'KNOWLEDGE' && <> · {c.source}</>}{c.kind === 'PRODUCT' && <> · {c.source}</>}</span>
                  </div>
                ))}
                <div className="row small muted">
                  <span className="chip" title="How the answer was generated">
                    {m.reply.provider === 'extractive' ? 'Quoted from sources' : m.reply.provider}
                  </span>
                  {m.reply.fallback && <span className="chip warn">local LLM unavailable, quoted instead</span>}
                  <span>{m.reply.retrieved} passages retrieved</span>
                </div>
              </div>
            )}
          </div>
        ))}
        {busy && <div className="msg assistant muted">Looking through the style guides…</div>}
        {error && <div className="notice error" role="alert">{error}</div>}
        <div ref={end} />
      </div>

      <form className="card row" style={{ marginTop: 14 }} onSubmit={(e) => ask(input, e)}>
        <label className="sr-only" htmlFor="ask">Your question</label>
        <input id="ask" className="input" style={{ flex: 1 }} maxLength={500} value={input} onChange={(e) => setInput(e.target.value)}
          placeholder="Ask about colours, fabrics, occasions, styling, care, orders…" />
        <button className="btn primary" disabled={busy || !input.trim()}>Ask</button>
      </form>
    </>
  )
}

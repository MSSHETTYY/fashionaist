import { useEffect, useState } from 'react'
import { Link } from 'react-router-dom'
import { type Completion, type Design, type Profile, errorMessage, get, post } from '../api'

export default function ProfilePage() {
  const [profile, setProfile] = useState<Profile | null>(null)
  const [designs, setDesigns] = useState<Design[]>([])
  const [pick, setPick] = useState<Record<string, string>>({})
  const [results, setResults] = useState<Record<string, Completion>>({})
  const [error, setError] = useState<string | null>(null)

  const load = () => get<Profile>('/api/v1/gamification/profile').then(setProfile).catch((e) => setError(errorMessage(e)))
  useEffect(() => {
    load()
    get<Design[]>('/api/v1/designs').then(setDesigns).catch(() => {})
  }, [])

  async function complete(challengeId: string) {
    const designId = pick[challengeId] ?? designs[0]?.id
    if (!designId) return
    try {
      const r = await post<Completion>(`/api/v1/gamification/challenges/${challengeId}/complete`, { designId })
      setResults({ ...results, [challengeId]: r })
      load()
    } catch (e) { setError(errorMessage(e)) }
  }

  if (!profile) return error ? <div className="notice error">{error}</div> : <p className="muted">Loading…</p>

  return (
    <>
      <div className="page-head"><div><h1>Your progress</h1><p>XP rewards creativity, never purchases.</p></div></div>
      <div className="grid two">
        <section className="card stack">
          <div className="row">
            <div className="kpi"><span className="value">{profile.xp} XP</span><span className="label">Level {profile.level} · {profile.levelName}</span></div>
          </div>
          <div className="bar" role="progressbar" aria-valuenow={Math.round(profile.progress * 100)} aria-valuemin={0} aria-valuemax={100}
            aria-label="Progress to next level"><span style={{ width: `${profile.progress * 100}%` }} /></div>
          <span className="small muted">{profile.nextLevelXp > profile.xp ? `${profile.nextLevelXp - profile.xp} XP to the next level` : 'Top level reached'}</span>
          <h3>Badges</h3>
          <div className="grid" style={{ gridTemplateColumns: 'repeat(2, 1fr)' }}>
            {profile.badges.map((b) => (
              <div key={b.id} className="card" style={{ opacity: b.earned ? 1 : 0.45, padding: 12 }}>
                <b>{b.earned ? '★ ' : '☆ '}{b.name}</b><div className="small muted">{b.description}</div>
              </div>
            ))}
          </div>
          <h3>Recent XP</h3>
          {profile.recent.length === 0 && <p className="small muted">Save a design to earn your first XP.</p>}
          {profile.recent.map((r, i) => (
            <div key={i} className="row small"><span className="chip gold">+{r.amount}</span>{r.reason}<span className="spacer" />
              <span className="muted">{new Date(r.at).toLocaleDateString()}</span></div>
          ))}
        </section>

        <section className="card stack">
          <h2>Challenges</h2>
          <p className="small muted" style={{ margin: 0 }}>Pick a saved design; the server checks the rule and awards XP once.</p>
          {designs.length === 0 && <div className="notice">You need a saved design first. <Link to="/playground">Open the Playground</Link>.</div>}
          {profile.challenges.map((c) => (
            <div key={c.id} className="suggestion">
              <h4>{c.completed ? '✓ ' : ''}{c.title} <span className="chip gold">{c.xpReward} XP</span></h4>
              <p>{c.description}</p>
              {!c.completed && designs.length > 0 && (
                <div className="row">
                  <select className="input" style={{ width: 'auto', flex: 1 }} aria-label={`Design for ${c.title}`}
                    value={pick[c.id] ?? designs[0].id} onChange={(e) => setPick({ ...pick, [c.id]: e.target.value })}>
                    {designs.map((d) => <option key={d.id} value={d.id}>{d.name}</option>)}
                  </select>
                  <button className="btn small primary" onClick={() => complete(c.id)}>Submit</button>
                </div>
              )}
              {results[c.id] && (
                <div className={`notice ${results[c.id].completed ? 'ok' : 'error'} small`} role="status" style={{ marginTop: 8 }}>
                  {results[c.id].completed && results[c.id].xpAwarded ? `+${results[c.id].xpAwarded} XP! ` : ''}{results[c.id].reason}
                </div>
              )}
            </div>
          ))}
        </section>
      </div>
    </>
  )
}

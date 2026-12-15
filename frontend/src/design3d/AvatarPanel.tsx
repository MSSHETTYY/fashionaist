import { type ChangeEvent, type MouseEvent, useRef, useState } from 'react'
import type { Avatar } from './avatar'

const SKIN = ['#F3D2C1', '#E8B796', '#D09A7E', '#B07A5B', '#8D5A3F', '#5E3B2A']
const HAIR = [
  { hex: '#1A181B', name: 'black' }, { hex: '#3B2A20', name: 'dark brown' }, { hex: '#6A4A35', name: 'brown' },
  { hex: '#8E4A2B', name: 'auburn' }, { hex: '#C9A66B', name: 'blonde' }, { hex: '#9C9C9C', name: 'grey' },
]

/**
 * The 3D model's look. "Match from my photo" samples colours from a photo the customer taps on. The photo
 * is read in the browser only (never uploaded or stored); only the two picked colours are kept.
 */
export default function AvatarPanel({ avatar, onChange }: { avatar: Avatar; onChange: (a: Avatar) => void }) {
  const [photo, setPhoto] = useState<string | null>(null)
  const [step, setStep] = useState<'skin' | 'hair' | null>(null)
  const canvas = useRef<HTMLCanvasElement>(null)
  const set = (patch: Partial<Avatar>) => onChange({ ...avatar, ...patch })

  function onFile(e: ChangeEvent<HTMLInputElement>) {
    const file = e.target.files?.[0]
    if (!file) return
    const url = URL.createObjectURL(file)
    const img = new Image()
    img.onload = () => {
      const c = canvas.current!
      const scale = Math.min(1, 360 / img.width)
      c.width = Math.round(img.width * scale)
      c.height = Math.round(img.height * scale)
      c.getContext('2d')!.drawImage(img, 0, 0, c.width, c.height)
      URL.revokeObjectURL(url)
      setPhoto('loaded')
      setStep('skin')
    }
    img.src = url
  }

  function pick(e: MouseEvent<HTMLCanvasElement>) {
    if (!step) return
    const c = canvas.current!
    const rect = c.getBoundingClientRect()
    const x = Math.round(((e.clientX - rect.left) / rect.width) * c.width)
    const y = Math.round(((e.clientY - rect.top) / rect.height) * c.height)
    const d = c.getContext('2d')!.getImageData(Math.max(0, x - 4), Math.max(0, y - 4), 9, 9).data
    const rgb = [0, 0, 0]
    for (let i = 0; i < d.length; i += 4) for (let k = 0; k < 3; k++) rgb[k] += d[i + k]
    const n = d.length / 4
    let [r, g, b] = rgb.map((v) => v / n)
    if (step === 'skin') { // photos are usually lit brighter than a studio render; deepen slightly
      r *= 0.9; g *= 0.88; b *= 0.86
    }
    const hex = '#' + [r, g, b].map((v) => Math.round(Math.min(255, v)).toString(16).padStart(2, '0')).join('').toUpperCase()
    if (step === 'skin') {
      set({ skin: hex })
      setStep('hair')
    } else {
      set({ hair: hex })
      setStep(null)
    }
  }

  return (
    <div className="stack" style={{ gap: 14 }}>
      <fieldset className="tiles">
        <legend>Skin tone</legend>
        <div className="swatches">
          {SKIN.map((s) => (
            <button key={s} type="button" className="swatch" style={{ background: s }} aria-label={`Skin ${s}`}
              aria-pressed={avatar.skin.toUpperCase() === s} onClick={() => set({ skin: s })} />
          ))}
          <label className="swatch" title="Custom" style={{ background: avatar.skin, position: 'relative' }}>
            <span className="sr-only">Custom skin tone</span>
            <input type="color" value={avatar.skin} onChange={(e) => set({ skin: e.target.value.toUpperCase() })}
              style={{ opacity: 0, position: 'absolute', inset: 0, cursor: 'pointer' }} />
          </label>
        </div>
      </fieldset>
      <fieldset className="tiles">
        <legend>Hair</legend>
        <div className="swatches">
          {HAIR.map((h) => (
            <button key={h.hex} type="button" className="swatch" style={{ background: h.hex }} title={h.name} aria-label={`${h.name} hair`}
              aria-pressed={avatar.hair.toUpperCase() === h.hex} onClick={() => set({ hair: h.hex })} />
          ))}
        </div>
        <div className="row" style={{ marginTop: 8 }}>
          {(['long', 'bun', 'short'] as const).map((s) => (
            <button key={s} type="button" className={`chip-btn ${avatar.hairStyle === s ? 'on' : ''}`} aria-pressed={avatar.hairStyle === s}
              onClick={() => set({ hairStyle: s })}>{s === 'long' ? 'Long, open' : s === 'bun' ? 'Bun' : 'Shoulder length'}</button>
          ))}
        </div>
      </fieldset>
      <label className="field">Height: {Math.round(avatar.height * 100)} cm
        <input type="range" min="1.48" max="1.82" step="0.01" value={avatar.height} onChange={(e) => set({ height: Number(e.target.value) })} />
      </label>

      <div className="emb-card" style={{ flexDirection: 'column' }}>
        <b>Match from my photo</b>
        <span className="small muted">Your photo stays on this device: it is read in the browser, never uploaded, and only the two
          colours you tap are kept.</span>
        <label className="btn small" style={{ alignSelf: 'flex-start' }}>
          Choose a photo
          <input type="file" accept="image/*" className="sr-only" onChange={onFile} />
        </label>
        <canvas ref={canvas} onClick={pick} style={{ display: photo ? 'block' : 'none', maxWidth: '100%', borderRadius: 10,
          cursor: step ? 'crosshair' : 'default' }} />
        {step && <div className="notice small">Tap your {step === 'skin' ? 'cheek (skin tone)' : 'hair'} in the photo.</div>}
        {photo && !step && <div className="notice ok small">Matched. Tap “Choose a photo” to try again.</div>}
      </div>
    </div>
  )
}

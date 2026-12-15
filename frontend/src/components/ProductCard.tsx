import type { ReactNode } from 'react'
import { type Product, inr } from '../api'
import Garment from '../design/Garment'
import { BLANK_SPEC, type DesignSpec, label, shade } from '../design/spec'

/** The product photo; products without one fall back to the Playground renderer (garments) or an icon. */
export function ProductThumb({ p, size = 150 }: { p: Product; size?: number }) {
  if (p.imageUrl) {
    return (
      <div className="thumb photo">
        <img src={p.imageUrl} alt={p.name} loading="lazy" decoding="async" />
      </div>
    )
  }
  if (p.garment) {
    const spec: DesignSpec = {
      ...BLANK_SPEC,
      garment: p.garment as DesignSpec['garment'],
      silhouette: (p.silhouette ?? 'A_LINE') as DesignSpec['silhouette'],
      fabric: (p.fabric ?? 'SATIN') as DesignSpec['fabric'],
      neckline: p.garment === 'LEHENGA' ? 'V_NECK' : 'SWEETHEART',
      sleeves: p.garment === 'LEHENGA' ? 'THREE_QUARTER' : 'CAP',
      palette: { primary: p.colourHex, accent: null },
      embellishments: p.garment === 'LEHENGA' ? [{ type: 'ZARI_BORDER', zone: 'HEM' }] : [],
    }
    return <div className="thumb"><Garment spec={spec} size={size * 0.62} showFigure={false} title={p.name} /></div>
  }
  const c = p.colourHex
  const dark = shade(c, -0.3)
  const icon: Record<string, ReactNode> = {
    SHOES: <path d="M14 60 Q16 40 28 38 L40 52 Q60 58 82 60 Q90 62 88 70 L16 70 Z" fill={c} stroke={dark} strokeWidth="2" />,
    BAG: <g><path d="M30 34 Q50 10 70 34" fill="none" stroke={dark} strokeWidth="3" /><rect x="18" y="34" width="64" height="40" rx="8" fill={c} stroke={dark} strokeWidth="2" /></g>,
    JEWELLERY: <g fill="none" stroke={dark} strokeWidth="2"><path d="M22 22 Q50 70 78 22" stroke={c} strokeWidth="5" /><circle cx="50" cy="56" r="8" fill={c} /></g>,
    DUPATTA: <path d="M20 16 Q50 30 80 16 L74 84 Q50 74 26 84 Z" fill={c} opacity="0.75" stroke={dark} strokeWidth="2" />,
    OUTERWEAR: <path d="M30 18 L50 26 L70 18 L84 40 L74 46 L72 84 L28 84 L26 46 L16 40 Z" fill={c} stroke={dark} strokeWidth="2" />,
  }
  return (
    <div className="thumb">
      <svg viewBox="0 0 100 100" width={size * 0.6} height={size * 0.6} role="img" aria-label={p.name}>
        {icon[p.category] ?? <circle cx="50" cy="50" r="30" fill={c} />}
      </svg>
    </div>
  )
}

export default function ProductCard({ p, onOpen, similarity }: { p: Product; onOpen?: (p: Product) => void; similarity?: number }) {
  return (
    <button className="card product" onClick={() => onOpen?.(p)} aria-label={`${p.name}, ${inr(p.priceInr)}`}>
      <ProductThumb p={p} />
      <span className="name">{p.name}</span>
      <span className="row small muted">
        <span className="dot" style={{ background: p.colourHex }} aria-hidden="true" />
        {p.colourName} · {label(p.category)}
      </span>
      <span className="row">
        <span className="price">{inr(p.priceInr)}</span>
        <span className="spacer" />
        {similarity != null && <span className="chip gold" title="Cosine similarity">{Math.round(similarity * 100)}% match</span>}
      </span>
      <span className="small muted">{p.tenantName}</span>
    </button>
  )
}

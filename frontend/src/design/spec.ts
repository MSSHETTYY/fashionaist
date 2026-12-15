// DesignSpec: the canonical design document. Mirrors ai.fashionaist.design.DesignSpec (Java)
// and the option lists in the AI service; keep the three in sync.

export const OPTIONS = {
  garment: ['GOWN', 'LEHENGA'],
  silhouette: ['A_LINE', 'BALL_GOWN', 'MERMAID', 'SHEATH', 'EMPIRE'],
  neckline: ['SWEETHEART', 'V_NECK', 'ROUND', 'BOAT', 'HALTER', 'OFF_SHOULDER'],
  sleeves: ['SLEEVELESS', 'CAP', 'SHORT', 'THREE_QUARTER', 'FULL'],
  length: ['KNEE', 'MIDI', 'ANKLE', 'FLOOR'],
  waistline: ['NATURAL', 'EMPIRE', 'DROPPED'],
  fabric: ['COTTON', 'CHIFFON', 'SATIN', 'SILK', 'VELVET'],
} as const

export const EMBELLISHMENT_TYPES = ['FLORAL_EMBROIDERY', 'SEQUINS', 'ZARI_BORDER'] as const
export const ZONES = ['BODICE', 'SKIRT', 'HEM', 'SLEEVES', 'DUPATTA'] as const
export const TAGS = ['WEDDING', 'FESTIVE', 'COCKTAIL', 'CASUAL', 'PARTY', 'SUMMER', 'WINTER'] as const

export type Garment = (typeof OPTIONS.garment)[number]
export type Silhouette = (typeof OPTIONS.silhouette)[number]
export type Neckline = (typeof OPTIONS.neckline)[number]
export type Sleeves = (typeof OPTIONS.sleeves)[number]
export type Length = (typeof OPTIONS.length)[number]
export type Waistline = (typeof OPTIONS.waistline)[number]
export type Fabric = (typeof OPTIONS.fabric)[number]
export type EmbellishmentType = (typeof EMBELLISHMENT_TYPES)[number]
export type Zone = (typeof ZONES)[number]

export interface Embellishment { type: EmbellishmentType; zone: Zone }
export interface Styling { shoes?: string | null; bag?: string | null; jewellery?: string[] | null; outerwear?: string | null }

export interface DesignSpec {
  schemaVersion: 1
  garment: Garment
  silhouette: Silhouette
  neckline: Neckline
  sleeves: Sleeves
  length: Length
  waistline: Waistline
  fabric: Fabric
  palette: { primary: string; accent?: string | null }
  embellishments: Embellishment[]
  styling?: Styling | null
  source?: { kind: 'BLANK' | 'INSPIRATION' | 'REMIX'; analysisJobId?: string | null; parentDesignId?: string | null } | null
}

export const BLANK_SPEC: DesignSpec = {
  schemaVersion: 1,
  garment: 'GOWN',
  silhouette: 'A_LINE',
  neckline: 'SWEETHEART',
  sleeves: 'CAP',
  length: 'FLOOR',
  waistline: 'NATURAL',
  fabric: 'SATIN',
  palette: { primary: '#F4C2C2', accent: '#C0C0C0' },
  embellishments: [],
  styling: null,
  source: { kind: 'BLANK' },
}

/** Named swatches: every colour carries a name for colour-blind users and screen readers. */
export const PALETTE: { name: string; hex: string }[] = [
  { name: 'ivory', hex: '#FFFFF0' }, { name: 'champagne', hex: '#F7E7CE' }, { name: 'blush pink', hex: '#F4C2C2' },
  { name: 'dusty rose', hex: '#D8A7B1' }, { name: 'coral', hex: '#F08080' }, { name: 'ruby red', hex: '#9B111E' },
  { name: 'maroon', hex: '#800000' }, { name: 'rani pink', hex: '#E0218A' }, { name: 'marigold', hex: '#EAA221' },
  { name: 'mustard', hex: '#D4A017' }, { name: 'sage green', hex: '#9CAF88' }, { name: 'emerald', hex: '#2E8B57' },
  { name: 'mint', hex: '#AAF0D1' }, { name: 'teal', hex: '#008080' }, { name: 'powder blue', hex: '#B0E0E6' },
  { name: 'royal blue', hex: '#4169E1' }, { name: 'midnight navy', hex: '#1F2A44' }, { name: 'lavender', hex: '#C8A2C8' },
  { name: 'plum', hex: '#673147' }, { name: 'silver', hex: '#C0C0C0' }, { name: 'gold', hex: '#D4AF37' },
  { name: 'charcoal', hex: '#36454F' }, { name: 'black', hex: '#111111' }, { name: 'white', hex: '#FFFFFF' },
]

export function label(value: string): string {
  const s = value.toLowerCase().replace(/_/g, ' ')
  return s === 'a line' ? 'A-line' : s.charAt(0).toUpperCase() + s.slice(1)
}

function rgb(hex: string): [number, number, number] {
  const v = parseInt(hex.slice(1), 16)
  return [(v >> 16) & 255, (v >> 8) & 255, v & 255]
}

export function colourName(hex: string | null | undefined): string {
  if (!hex) return 'none'
  const [r, g, b] = rgb(hex)
  let best = PALETTE[0]
  let bestD = Infinity
  for (const c of PALETTE) {
    const [r2, g2, b2] = rgb(c.hex)
    // Weighted RGB distance ("redmean"): cheap and good enough for naming.
    const rm = (r + r2) / 2
    const d = (2 + rm / 256) * (r - r2) ** 2 + 4 * (g - g2) ** 2 + (2 + (255 - rm) / 256) * (b - b2) ** 2
    if (d < bestD) { bestD = d; best = c }
  }
  return best.name
}

/** Lighten (pct > 0) or darken (pct < 0) a colour. */
export function shade(hex: string, pct: number): string {
  const [r, g, b] = rgb(hex)
  const f = (c: number) => Math.round(pct >= 0 ? c + (255 - c) * pct : c * (1 + pct))
  return '#' + [f(r), f(g), f(b)].map((c) => Math.max(0, Math.min(255, c)).toString(16).padStart(2, '0')).join('')
}

export function luminance(hex: string): number {
  const [r, g, b] = rgb(hex)
  return (0.2126 * r + 0.7152 * g + 0.0722 * b) / 255
}

/** Applies a stylist patch such as {path: 'palette.accent', value: '#C0C0C0'} immutably. */
export function applyPatch(spec: DesignSpec, patches: { path: string; value: unknown }[]): DesignSpec {
  const out: Record<string, unknown> = structuredClone(spec) as unknown as Record<string, unknown>
  for (const { path, value } of patches) {
    const keys = path.split('.')
    let node = out
    for (const k of keys.slice(0, -1)) {
      if (typeof node[k] !== 'object' || node[k] === null) node[k] = {}
      node = node[k] as Record<string, unknown>
    }
    node[keys[keys.length - 1]] = value
  }
  return out as unknown as DesignSpec
}

/** A short sentence for the aria-live summary. */
export function describe(s: DesignSpec): string {
  const garment = s.garment === 'LEHENGA' ? 'lehenga' : `${label(s.silhouette).toLowerCase()} gown`
  const accent = s.palette.accent ? `, accented in ${colourName(s.palette.accent)}` : ''
  const emb = s.embellishments.length
    ? `, with ${s.embellishments.map((e) => `${label(e.type).toLowerCase()} on the ${e.zone.toLowerCase()}`).join(' and ')}`
    : ''
  return `${label(s.length)} ${colourName(s.palette.primary)} ${s.fabric.toLowerCase()} ${garment}, ${label(s.neckline).toLowerCase()} neckline, ${label(s.sleeves).toLowerCase()} sleeves${accent}${emb}.`
}

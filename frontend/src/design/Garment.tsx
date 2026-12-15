import { useId } from 'react'
import { type DesignSpec, type Length, type Silhouette, describe, luminance, shade } from './spec'

/**
 * Fashion illustration rendered from a DesignSpec: render(spec) -> SVG.
 *
 * A pure function of the spec, so undo/redo is a stack of specs and every combination is testable.
 * Layers, back to front: floor shadow -> croquis (9-head fashion figure) -> skirt (fabric fill, side shading,
 * soft blurred folds, flounced hem) -> bodice (shading, seams) -> sleeves -> embellishments clipped to zones
 * -> waist trim -> dupatta. Fabric is a fill (gradient / texture), colour is that fill's base, so every
 * fabric works in any colour without new drawing.
 */

const CX = 150
const SKIN_LIGHT = '#F2DCCD'
const SKIN_DARK = '#DDB59E'
const SKIN_LINE = '#B98E78'
const HAIR = '#2E211C'
const HEM: Record<Length, number> = { KNEE: 392, MIDI: 452, ANKLE: 532, FLOOR: 566 }

interface Geometry {
  W: number // skirt waist
  H: number // hem
  w0: number // half-width at the waist
  hw: number // half-width at the hem
  bodiceBottom: number
}

function geometry(spec: DesignSpec): Geometry {
  const lehenga = spec.garment === 'LEHENGA'
  const empire = !lehenga && (spec.waistline === 'EMPIRE' || spec.silhouette === 'EMPIRE')
  const W = lehenga ? 212 : empire ? 160 : spec.waistline === 'DROPPED' ? 234 : 200
  const H = lehenga ? Math.max(HEM[spec.length], 548) : HEM[spec.length]
  const w0 = empire ? 26 : W > 220 ? 27 : W > 205 ? 23 : 19
  const drop = H - W
  const hw = Math.min(130, (() => { // capped so the widest skirts stay on the canvas
    switch (spec.silhouette) {
      case 'BALL_GOWN': return Math.min(134, w0 + drop * (lehenga ? 0.6 : 0.62))
      case 'MERMAID': return H - Math.min(H - 40, 420) > 80 ? 92 : 60
      case 'SHEATH': return 31
      case 'EMPIRE': return w0 + drop * 0.27
      default: return w0 + drop * (lehenga ? 0.44 : 0.36)
    }
  })())
  return { W, H, w0, hw, bodiceBottom: lehenga ? 178 : W }
}

/** A flounced hem from left to right: soft scallops read as fabric falling in folds. */
function hem(left: number, right: number, y: number, amp: number): string {
  const n = Math.max(3, Math.round((right - left) / 24))
  const step = (right - left) / n
  let d = ''
  for (let i = 0; i < n; i++) {
    const x0 = left + i * step
    const dip = i % 2 === 0 ? amp : amp * 0.35
    d += ` Q${(x0 + step / 2).toFixed(1)} ${(y + dip).toFixed(1)} ${(x0 + step).toFixed(1)} ${y.toFixed(1)}`
  }
  return d
}

function skirtPath(sil: Silhouette, g: Geometry): string {
  const { W, H, w0, hw } = g
  const l = CX - w0
  const r = CX + w0
  switch (sil) {
    case 'BALL_GOWN':
      return `M${l} ${W} C${l - 34} ${W + 22} ${CX - hw} ${H - 150} ${CX - hw} ${H}${hem(CX - hw, CX + hw, H, 9)} `
        + `C${CX + hw} ${H - 150} ${r + 34} ${W + 22} ${r} ${W} Z`
    case 'MERMAID': {
      const K = Math.min(H - 40, 420)
      return `M${l} ${W} C${l - 12} ${W + 30} ${CX - 33} 236 ${CX - 31} 262 C${CX - 29} ${K - 60} ${CX - 22} ${K - 20} ${CX - 22} ${K} `
        + `C${CX - 30} ${K + 30} ${CX - hw} ${H - 30} ${CX - hw - 6} ${H}${hem(CX - hw - 6, CX + hw + 6, H, 7)} `
        + `C${CX + hw} ${H - 30} ${CX + 30} ${K + 30} ${CX + 22} ${K} C${CX + 22} ${K - 20} ${CX + 29} ${K - 60} ${CX + 31} 262 `
        + `C${CX + 33} 236 ${r + 12} ${W + 30} ${r} ${W} Z`
    }
    case 'SHEATH':
      return `M${l} ${W} C${l - 12} ${W + 26} ${CX - 32} 236 ${CX - 31} 262 C${CX - 30} ${H - 120} ${CX - hw} ${H - 40} ${CX - hw} ${H} `
        + `Q${CX} ${H + 5} ${CX + hw} ${H} C${CX + hw} ${H - 40} ${CX + 30} ${H - 120} ${CX + 31} 262 C${CX + 32} 236 ${r + 12} ${W + 26} ${r} ${W} Z`
    case 'EMPIRE':
      return `M${l} ${W} C${l - 8} ${W + 70} ${CX - hw} ${H - 120} ${CX - hw} ${H}${hem(CX - hw, CX + hw, H, 6)} `
        + `C${CX + hw} ${H - 120} ${r + 8} ${W + 70} ${r} ${W} Z`
    default: // A_LINE
      return `M${l} ${W} C${l - 8} ${W + 40} ${CX - hw + 14} ${H - 90} ${CX - hw} ${H}${hem(CX - hw, CX + hw, H, 7)} `
        + `C${CX + hw - 14} ${H - 90} ${r + 8} ${W + 40} ${r} ${W} Z`
  }
}

/** The top edge of the bodice for each neckline, drawn left to right. */
function necklineEdge(neckline: DesignSpec['neckline']): { edge: string; left: [number, number]; right: [number, number] } {
  switch (neckline) {
    case 'V_NECK':
      return { edge: 'M115 114 L134 106 C140 126 146 146 150 160 C154 146 160 126 166 106 L185 114', left: [115, 114], right: [185, 114] }
    case 'ROUND':
      return { edge: 'M114 114 L136 105 C140 120 160 120 164 105 L186 114', left: [114, 114], right: [186, 114] }
    case 'BOAT':
      return { edge: 'M110 117 C128 110 172 110 190 117', left: [110, 117], right: [190, 117] }
    case 'HALTER':
      return { edge: 'M121 148 C127 128 137 108 143 84 L157 84 C163 108 173 128 179 148', left: [121, 148], right: [179, 148] }
    case 'OFF_SHOULDER':
      return { edge: 'M100 132 C124 141 176 141 200 132', left: [100, 132], right: [200, 132] }
    default: // SWEETHEART
      return { edge: 'M120 141 C123 128 137 125 150 140 C163 125 177 128 180 141', left: [120, 141], right: [180, 141] }
  }
}

function bodicePath(spec: DesignSpec, bottom: number): string {
  const { edge, right, left } = necklineEdge(spec.neckline)
  if (bottom < 170) { // empire: the bodice ends under the bust
    return `${edge} L${Math.max(right[0], 181)} ${Math.min(right[1] + 6, 150)} L177 ${bottom} Q150 ${bottom + 3} 123 ${bottom} `
      + `L${Math.min(left[0], 119)} ${Math.min(left[1] + 6, 150)} Z`
  }
  const dip = bottom === 178 ? 2 : 7 // a soft basque point at a natural waist
  return `${edge} C${Math.max(right[0], 182)} ${right[1] + 10} 181 146 180 154 C178 170 172 ${bottom - 14} 170 ${bottom} `
    + `Q150 ${bottom + dip} 130 ${bottom} C128 ${bottom - 14} 122 170 120 154 C119 146 ${Math.min(left[0], 118)} ${left[1] + 10} ${left[0]} ${left[1]} Z`
}

const SLEEVE_END: Record<DesignSpec['sleeves'], number> = { SLEEVELESS: 0, CAP: 136, SHORT: 170, THREE_QUARTER: 238, FULL: 282 }

/** Left sleeve; the right one is the same path mirrored. Sleeves widen slightly towards the cuff. */
function sleevePath(spec: DesignSpec): string | null {
  const end = SLEEVE_END[spec.sleeves]
  if (!end) return null
  const top = spec.neckline === 'OFF_SHOULDER' ? 128 : 108
  const armX = (y: number) => 114 - ((y - 112) / 170) * 22 // outer edge of the arm at height y
  if (spec.neckline === 'OFF_SHOULDER' && (spec.sleeves === 'CAP' || spec.sleeves === 'SHORT')) {
    // A soft band hugging the upper arm, continuing the neckline.
    const bottom = spec.sleeves === 'CAP' ? top + 16 : top + 34
    return `M112 ${top + 1} C104 ${top - 2} 98 ${top + 2} 96 ${top + 8} C95 ${bottom - 6} 97 ${bottom} 100 ${bottom} `
      + `C106 ${bottom + 2} 111 ${bottom} 114 ${bottom - 4} C114 ${top + 10} 114 ${top + 4} 112 ${top + 1} Z`
  }
  if (spec.sleeves === 'CAP') {
    return `M121 ${top} C108 ${top - 2} 99 ${top + 8} 97 ${end} C103 ${end + 4} 110 ${end + 2} 116 ${end - 4} Z`
  }
  const flare = spec.sleeves === 'FULL' ? 7 : 4
  return `M121 ${top} C107 ${top - 2} 100 ${top + 10} 98 ${top + 30} C${armX(end) - 6} ${(top + end) / 2} ${armX(end) - flare} ${end - 20} `
    + `${armX(end) - flare} ${end} Q${armX(end) + 5} ${end + 5} ${armX(end) + 13} ${end} C${armX(end) + 13} ${end - 40} 114 ${top + 60} 118 ${top + 26} Z`
}

const DUPATTA = 'M114 116 C132 152 168 196 196 232 C206 246 210 262 210 282 L215 516 C216 528 196 532 192 522 L188 302 C186 272 176 252 160 236 C138 212 116 170 102 128 Z'
const DUPATTA_EDGE = 'M114 116 C132 152 168 196 196 232 C206 246 210 262 210 282 L215 516'

interface Props {
  spec: DesignSpec
  size?: number
  title?: string
  showFigure?: boolean
}

export default function Garment({ spec, size = 320, title, showFigure = true }: Props) {
  const uid = useId().replace(/:/g, '')
  const id = (name: string) => `${name}-${uid}`
  const url = (name: string) => `url(#${id(name)})`
  const primary = spec.palette.primary
  const accent = spec.palette.accent ?? (luminance(primary) > 0.6 ? '#C0C0C0' : '#D4AF37')
  const ink = shade(primary, -0.5)
  const lehenga = spec.garment === 'LEHENGA'
  const g = geometry(spec)
  const skirt = skirtPath(spec.silhouette, g)
  const bodice = bodicePath(spec, g.bodiceBottom)
  const sleeve = sleevePath(spec)
  const sheer = spec.fabric === 'CHIFFON'
  const has = (zone: string) => spec.embellishments.filter((e) => e.zone === zone).map((e) => e.type)
  const patternFor = (type: string) => (type === 'FLORAL_EMBROIDERY' ? 'floral' : type === 'SEQUINS' ? 'sequins' : 'zari')
  const tex = TEXTURE[spec.fabric]
  // The real fabric photo, as a grey light map blended over the colour: folds, sheen, weave and nap stay real.
  const fabricLight = (d: string, key?: string) => (
    <path key={key} d={d} fill={url('tex')} opacity={tex.opacity} style={{ mixBlendMode: 'overlay' }} />
  )
  const zonePath: Record<string, string> = {
    BODICE: bodice, SKIRT: skirt, SLEEVES: sleeve ?? '', DUPATTA: lehenga ? DUPATTA : '',
  }
  const shadowWidth = Math.max(46, g.hw + 18)
  const folds = spec.silhouette === 'SHEATH' ? [-0.35, 0.35] : spec.silhouette === 'BALL_GOWN' ? [-0.8, -0.45, -0.12, 0.2, 0.52, 0.85] : [-0.7, -0.3, 0.1, 0.45, 0.8]
  const foldTop = spec.silhouette === 'MERMAID' ? Math.min(g.H - 40, 420) : g.W + 24
  const mirror = 'matrix(-1 0 0 1 300 0)'

  return (
    <svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 300 600" width={size} height={(size * 600) / 300} role="img"
      aria-label={title ?? describe(spec)} className="garment-svg">
      <defs>
        <FabricFill id={id('fabric')} fabric={spec.fabric} colour={primary} />
        <pattern id={id('tex')} patternUnits="userSpaceOnUse" x="0" y="0" width={tex.tile ?? 300} height={tex.tile ?? 600}>
          <image href={tex.src} width={tex.tile ?? 300} height={tex.tile ?? 600} preserveAspectRatio="xMidYMid slice" />
        </pattern>
        <linearGradient id={id('skin')} x1="0" x2="1">
          <stop offset="0" stopColor={SKIN_DARK} /><stop offset="0.45" stopColor={SKIN_LIGHT} /><stop offset="1" stopColor={SKIN_DARK} />
        </linearGradient>
        {/* darker at the sides, so the skirt and bodice read as round. Spans the skirt's own width. */}
        <linearGradient id={id('skirtSide')} gradientUnits="userSpaceOnUse" x1={CX - g.hw - 8} x2={CX + g.hw + 8} y1="0" y2="0">
          <stop offset="0" stopColor="#000" stopOpacity="0.24" />
          <stop offset="0.24" stopColor="#000" stopOpacity="0" />
          <stop offset="0.68" stopColor="#000" stopOpacity="0" />
          <stop offset="1" stopColor="#000" stopOpacity="0.28" />
        </linearGradient>
        <linearGradient id={id('side')} x1="0" x2="1">
          <stop offset="0" stopColor="#000" stopOpacity="0.32" />
          <stop offset="0.22" stopColor="#000" stopOpacity="0" />
          <stop offset="0.7" stopColor="#000" stopOpacity="0" />
          <stop offset="1" stopColor="#000" stopOpacity="0.38" />
        </linearGradient>
        <linearGradient id={id('hemShade')} x1="0" x2="0" y1="0" y2="1">
          <stop offset="0" stopColor="#000" stopOpacity="0" /><stop offset="1" stopColor="#000" stopOpacity="0.13" />
        </linearGradient>
        <filter id={id('soft')} x="-20%" y="-5%" width="140%" height="110%"><feGaussianBlur stdDeviation="3.2" /></filter>
        <filter id={id('blur')} x="-50%" y="-50%" width="200%" height="200%"><feGaussianBlur stdDeviation="5" /></filter>
        <filter id={id('velvet')}>
          <feTurbulence type="fractalNoise" baseFrequency="1.1" numOctaves="2" seed="5" />
          <feColorMatrix values="0 0 0 0 0  0 0 0 0 0  0 0 0 0 0  0 0 0 0.16 0" />
          <feComposite in2="SourceGraphic" operator="in" />
        </filter>
        <pattern id={id('floral')} width="26" height="26" patternUnits="userSpaceOnUse" patternTransform="rotate(14)">
          {[[13, 8], [8.5, 12], [17.5, 12], [10.5, 17], [15.5, 17]].map(([x, y]) => (
            <ellipse key={`${x}-${y}`} cx={x} cy={y} rx="2.6" ry="2.2" fill={shade(accent, 0.15)} opacity="0.95" />
          ))}
          <circle cx="13" cy="13" r="1.9" fill={shade(accent, -0.4)} />
          <path d="M2 24 q4 -6 9 -3" stroke={shade(accent, -0.25)} strokeWidth="0.9" fill="none" />
          <ellipse cx="5" cy="22" rx="2.2" ry="1" fill={shade(accent, -0.15)} transform="rotate(-30 5 22)" />
        </pattern>
        {/* real sequin photo (grey sparkle map) tinted with the accent colour */}
        <pattern id={id('sequins')} width="26" height="26" patternUnits="userSpaceOnUse">
          <rect width="26" height="26" fill={accent} />
          <image href="/fabrics/sequins.jpg" width="26" height="26" style={{ mixBlendMode: 'overlay' }} />
        </pattern>
        {/* real gold zari embroidery photo */}
        <pattern id={id('zari')} width="44" height="44" patternUnits="userSpaceOnUse">
          <rect width="44" height="44" fill="#B8912C" />
          <image href="/fabrics/zari.jpg" width="44" height="44" />
        </pattern>
        {Object.entries(zonePath).map(([zone, d]) => d && (
          <clipPath key={zone} id={id(`clip-${zone}`)}>
            {zone === 'SLEEVES' ? <><path d={d} /><path d={d} transform={mirror} /></> : <path d={d} />}
          </clipPath>
        ))}
      </defs>

      {/* floor shadow */}
      <ellipse cx={CX} cy={Math.min(g.H, 570) + 6} rx={shadowWidth} ry="8" fill="#000" opacity="0.13" filter={url('blur')} />

      {showFigure && <Croquis skin={url('skin')} />}

      {/* skirt: a second, offset layer for chiffon reads as floating sheer fabric */}
      {sheer && (
        <path d={skirt} fill={shade(primary, 0.2)} opacity="0.4" transform={`translate(0 7) translate(${CX} 0) scale(1.05 1) translate(${-CX} 0)`} />
      )}
      <g data-part="skirt">
        <path d={skirt} fill={url('fabric')} opacity={sheer ? 0.86 : 1} />
        {fabricLight(skirt)}
        {spec.fabric === 'VELVET' && <path d={skirt} fill={primary} filter={url('velvet')} />}
        <g clipPath={url('clip-SKIRT')}>
          <rect x="0" y={g.W} width="300" height={g.H - g.W + 20} fill={url('skirtSide')} />
          <rect x="0" y={g.H - 70} width="300" height="90" fill={url('hemShade')} />
          <g filter={url('soft')}>
            {folds.map((k, i) => {
              const x1 = CX + k * g.w0 * 0.9
              const x2 = CX + k * g.hw * 0.92
              const d = `M${x1.toFixed(1)} ${foldTop} C${x1.toFixed(1)} ${(foldTop + 60).toFixed(1)} ${x2.toFixed(1)} ${(g.H - 80).toFixed(1)} ${x2.toFixed(1)} ${g.H + 6}`
              return (
                <g key={k}>
                  <path d={d} stroke={i % 2 ? '#000' : '#fff'} strokeOpacity={i % 2 ? 0.2 : 0.26} strokeWidth={spec.silhouette === 'BALL_GOWN' ? 13 : 9} fill="none" />
                </g>
              )
            })}
          </g>
        </g>
        <path d={skirt} fill="none" stroke={ink} strokeOpacity="0.55" strokeWidth="0.9" />
      </g>

      {/* bodice */}
      <g data-part="bodice">
        <path d={bodice} fill={url('fabric')} />
        {fabricLight(bodice)}
        {spec.fabric === 'VELVET' && <path d={bodice} fill={primary} filter={url('velvet')} />}
        <g clipPath={url('clip-BODICE')}>
          <rect x="95" y="80" width="110" height={g.bodiceBottom - 70} fill={url('side')} />
          <ellipse cx="139" cy="150" rx="9" ry="13" fill="#fff" opacity="0.14" filter={url('soft')} />
          <ellipse cx="161" cy="150" rx="9" ry="13" fill="#fff" opacity="0.1" filter={url('soft')} />
          <path d={`M138 158 Q140 ${g.bodiceBottom - 18} 141 ${g.bodiceBottom} M162 158 Q160 ${g.bodiceBottom - 18} 159 ${g.bodiceBottom}`}
            stroke={ink} strokeOpacity="0.25" strokeWidth="0.7" fill="none" />
        </g>
        <path d={bodice} fill="none" stroke={ink} strokeOpacity="0.55" strokeWidth="0.9" />
      </g>

      {/* sleeves */}
      {sleeve && (
        <g data-part="sleeves">
          {[undefined, mirror].map((t) => (
            <g key={t ?? 'left'} transform={t}>
              <path data-part="sleeve" d={sleeve} fill={url('fabric')} opacity={sheer ? 0.82 : 1} stroke={ink} strokeOpacity="0.5" strokeWidth="0.8" />
              {fabricLight(sleeve)}
            </g>
          ))}
        </g>
      )}

      {/* embellishments, each clipped to its zone */}
      {(['BODICE', 'SKIRT', 'SLEEVES'] as const).flatMap((zone) =>
        has(zone).map((type) => zonePath[zone] && (
          <rect key={zone + type} x="0" y="0" width="300" height="600" fill={url(patternFor(type))}
            opacity={type === 'ZARI_BORDER' ? 0.55 : 0.88} clipPath={url(`clip-${zone}`)} />
        )))}
      {has('HEM').map((type) => (
        <g key={'hem' + type} clipPath={url('clip-SKIRT')}>
          <rect x="0" y={g.H - (type === 'ZARI_BORDER' ? 16 : 34)} width="300" height="40" fill={url(patternFor(type))} />
          {type === 'ZARI_BORDER' && <rect x="0" y={g.H - 18} width="300" height="2" fill="#F3DB86" />}
        </g>
      ))}

      {/* waist trim in the accent colour */}
      {lehenga
        ? <rect x={CX - g.w0 - 1} y={g.W - 4} width={(g.w0 + 1) * 2} height="8" rx="2" fill={url('zari')} />
        : <path d={`M${CX - g.w0 - 2} ${g.W - 2} Q${CX} ${g.W + 4} ${CX + g.w0 + 2} ${g.W - 2} L${CX + g.w0 + 2} ${g.W + 3} Q${CX} ${g.W + 9} ${CX - g.w0 - 2} ${g.W + 3} Z`}
            fill={accent} opacity="0.92" />}

      {/* dupatta (lehenga only): sheer drape with a zari edge */}
      {lehenga && (
        <g data-part="dupatta">
          <path d={DUPATTA} fill={spec.palette.accent ? shade(accent, 0.15) : shade(primary, 0.3)} opacity="0.5" />
          <path d={DUPATTA} fill={url('side')} opacity="0.5" />
          {has('DUPATTA').map((type) => (
            <path key={'dup' + type} d={DUPATTA} fill={url(patternFor(type))} opacity="0.65" clipPath={url('clip-DUPATTA')} />
          ))}
          <path d={DUPATTA_EDGE} stroke="#C9A43A" strokeWidth="3.2" fill="none" opacity="0.9" />
          <path d="M192 522 Q204 530 215 516" stroke="#C9A43A" strokeWidth="5" fill="none" />
        </g>
      )}
    </svg>
  )
}

/** A 9-head fashion croquis: elongated, faceless, softly shaded. */
function Croquis({ skin }: { skin: string }) {
  const arm = 'M117 110 C105 113 100 128 99 150 C97 176 95 196 93 216 C91 240 90 262 90 282 C89 293 91 302 95 307 C99 303 100 293 100 283 C101 262 103 240 106 217 C108 197 110 177 113 157 C115 141 118 127 121 118 Z'
  const leg = 'M134 248 C132 320 135 400 138 470 C139 510 140 536 141 556 L149 556 C149 516 150 470 150 420 C150 360 150 300 150 250 Z'
  return (
    <g aria-hidden="true">
      {[undefined, 'matrix(-1 0 0 1 300 0)'].map((t) => (
        <g key={t ?? 'l'} transform={t}>
          <path d={leg} fill={skin} stroke={SKIN_LINE} strokeOpacity="0.5" strokeWidth="0.6" />
          <path d="M139 554 C137 562 140 568 147 568 C151 566 151 560 149 554 Z" fill={HAIR} opacity="0.85" />
          <path d={arm} fill={skin} stroke={SKIN_LINE} strokeOpacity="0.5" strokeWidth="0.6" />
        </g>
      ))}
      <path d="M112 116 C114 108 130 104 150 104 C170 104 186 108 188 116 C186 132 182 144 180 154 C178 172 172 188 170 202 C176 216 180 232 180 250 L120 250 C120 232 124 216 130 202 C128 188 122 172 120 154 C118 144 114 132 112 116 Z"
        fill={skin} stroke={SKIN_LINE} strokeOpacity="0.45" strokeWidth="0.6" />
      <path d="M142 70 C143 85 141 95 138 105 L162 105 C159 95 157 85 158 70 Z" fill={skin} />
      <path d="M140 102 Q150 108 160 102" stroke={SKIN_LINE} strokeOpacity="0.35" strokeWidth="0.8" fill="none" />
      <ellipse cx="150" cy="48" rx="17.5" ry="23" fill={skin} stroke={SKIN_LINE} strokeOpacity="0.45" strokeWidth="0.6" />
      {/* hair: a sleek centre-parted updo with a low bun */}
      <path d="M132 48 C130 26 142 20 150 20 C160 20 171 26 168 48 C165 36 158 30 150 31 C142 30 135 36 132 48 Z" fill={HAIR} />
      <ellipse cx="150" cy="21" rx="11" ry="7" fill={HAIR} />
      <path d="M150 31 L150 22" stroke="#4A372F" strokeWidth="0.8" />
    </g>
  )
}

/**
 * Real fabric photos (frontend/public/fabrics), stored as neutral grey light maps and overlay-blended onto the
 * colour, so any colour gets real folds and sheen. Draped fabrics cover the garment in one piece (no seams);
 * cotton's fine weave repeats as a small tile.
 */
const TEXTURE: Record<DesignSpec['fabric'], { src: string; opacity: number; tile?: number }> = {
  SATIN: { src: '/fabrics/satin.jpg', opacity: 0.95 },
  SILK: { src: '/fabrics/silk.jpg', opacity: 0.72 },
  VELVET: { src: '/fabrics/velvet.jpg', opacity: 0.85 },
  CHIFFON: { src: '/fabrics/chiffon.jpg', opacity: 0.75 },
  COTTON: { src: '/fabrics/cotton.jpg', opacity: 0.7, tile: 80 },
}

/** The base colour with gentle volume; the fabric photo on top supplies the sheen and texture. */
function FabricFill({ id, fabric, colour }: { id: string; fabric: DesignSpec['fabric']; colour: string }) {
  switch (fabric) {
    case 'SATIN':
    case 'SILK':
      return (
        <linearGradient id={id} x1="0" x2="1" y1="0" y2="0.1">
          <stop offset="0" stopColor={shade(colour, -0.14)} />
          <stop offset="0.4" stopColor={shade(colour, 0.06)} />
          <stop offset="1" stopColor={shade(colour, -0.16)} />
        </linearGradient>
      )
    case 'VELVET': // deep, light-absorbing
      return (
        <radialGradient id={id} cx="0.42" cy="0.3" r="0.85">
          <stop offset="0" stopColor={shade(colour, 0.12)} />
          <stop offset="0.55" stopColor={shade(colour, -0.22)} />
          <stop offset="1" stopColor={shade(colour, -0.55)} />
        </radialGradient>
      )
    case 'CHIFFON': // airy, lighter towards the hem
      return (
        <linearGradient id={id} x1="0" x2="0" y1="0" y2="1">
          <stop offset="0" stopColor={colour} />
          <stop offset="1" stopColor={shade(colour, 0.32)} />
        </linearGradient>
      )
    default: // COTTON: matte
      return (
        <linearGradient id={id} x1="0" x2="1">
          <stop offset="0" stopColor={shade(colour, -0.08)} />
          <stop offset="0.5" stopColor={colour} />
          <stop offset="1" stopColor={shade(colour, -0.1)} />
        </linearGradient>
      )
  }
}

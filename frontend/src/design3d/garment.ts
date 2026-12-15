import * as THREE from 'three'
import type { DesignSpec } from '../design/spec'
import type { Body } from './body'

/**
 * The 3D garment, cut around a measured Body and (optionally) skinned to its skeleton.
 *
 * Skirt, bodice, neckline, sleeves, sash, embellishments and dupatta all follow the DesignSpec. Every vertex
 * carries bone weights by region: the skirt and sash ride the hips, the bodice blends up the spine, sleeves
 * follow the upper and lower arm, so the dress moves with the character when she walks.
 */

const TAU = Math.PI * 2

/** Bone influences for a vertex: [boneName, weight][] (normalised later). */
type Weights = [string, number][]
export type WeightFn = (p: THREE.Vector3, u: number, v: number) => Weights

export interface Piece { geometry: THREE.BufferGeometry; material: THREE.Material; weights: WeightFn; shadow: boolean }

function surface(nu: number, nv: number, fn: (u: number, v: number) => THREE.Vector3): THREE.BufferGeometry {
  const pos: number[] = []
  const uv: number[] = []
  const idx: number[] = []
  for (let j = 0; j <= nv; j++) {
    for (let i = 0; i <= nu; i++) {
      const p = fn(i / nu, j / nv)
      pos.push(p.x, p.y, p.z)
      uv.push(i / nu, 1 - j / nv)
    }
  }
  for (let j = 0; j < nv; j++) {
    for (let i = 0; i < nu; i++) {
      const a = j * (nu + 1) + i
      const b = a + nu + 1
      idx.push(a, b, a + 1, b, b + 1, a + 1)
    }
  }
  const g = new THREE.BufferGeometry()
  g.setAttribute('position', new THREE.Float32BufferAttribute(pos, 3))
  g.setAttribute('uv', new THREE.Float32BufferAttribute(uv, 2))
  g.setIndex(idx)
  g.computeVertexNormals()
  // remember (u, v) for skinning
  const uvs = new Float32Array((nu + 1) * (nv + 1) * 2)
  for (let j = 0; j <= nv; j++) for (let i = 0; i <= nu; i++) { const n = (j * (nu + 1) + i) * 2; uvs[n] = i / nu; uvs[n + 1] = j / nv }
  g.userData.grid = uvs
  return g
}

const ringAt = (body: Body, r: number, theta: number, y: number) =>
  new THREE.Vector3(r * Math.sin(theta), y, body.cz(y) + r * Math.cos(theta))

const smoothstep = (a: number, b: number, x: number) => { const t = Math.min(1, Math.max(0, (x - a) / (b - a))); return t * t * (3 - 2 * t) }

// --- layout from the body's landmarks ----------------------------------------------------------------

interface Layout { skirtTop: number; bodiceBottom: number; hem: number }

function layout(spec: DesignSpec, b: Body): Layout {
  const h = b.h
  const hem = { FLOOR: h.floor + 0.025, ANKLE: h.floor + 0.09, MIDI: h.knee - 0.15, KNEE: h.knee - 0.01 }[spec.length]
  if (spec.garment === 'LEHENGA') return { skirtTop: h.waist - 0.03, bodiceBottom: h.underBust - 0.005, hem: h.floor + 0.025 }
  const empire = spec.waistline === 'EMPIRE' || spec.silhouette === 'EMPIRE'
  const w = empire ? h.underBust : spec.waistline === 'DROPPED' ? h.waist - 0.11 : h.waist
  return { skirtTop: w, bodiceBottom: w - 0.025, hem } // bodice tucks under the skirt: no gap at the back
}

// --- skirt -------------------------------------------------------------------------------------------

function skirtR(spec: DesignSpec, b: Body, L: Layout, v: number, theta: number, r0avg: number): number {
  const y = L.skirtTop + (L.hem - L.skirtTop) * v
  const drop = L.skirtTop - L.hem
  const body = b.r(y, theta) + (y < b.h.hip ? 0.028 : 0.014) // legs move: fitted skirts need room below the hip
  const base = b.r(L.skirtTop, theta) + 0.012
  const lehenga = spec.garment === 'LEHENGA'
  let target: number
  switch (spec.silhouette) {
    case 'BALL_GOWN': {
      const rH = Math.min(0.62, r0avg + drop * (lehenga ? 0.58 : 0.6))
      target = r0avg + (rH - r0avg) * (1 - (1 - v) ** 2.2)
      break
    }
    case 'MERMAID': {
      const knee = Math.max(L.hem + 0.08, b.h.knee - 0.02)
      if (y > knee) return body
      const flare = Math.min(0.38, 0.12 + (knee - L.hem) * 0.55)
      const kneeR = b.r(knee, theta) + 0.028
      return Math.max(body, kneeR + (flare - kneeR) * ((knee - y) / (knee - L.hem)) ** 1.6)
    }
    case 'SHEATH':
      return Math.max(body, base * 0.6 + 0.06)
    case 'EMPIRE':
      target = r0avg + drop * 0.3 * v ** 1.1
      break
    default:
      target = r0avg + drop * (lehenga ? 0.48 : 0.4) * v ** 0.95
  }
  const r = base + (target - base) * smoothstep(0, 0.35, v)
  return Math.max(r, body)
}

function skirtGeometry(spec: DesignSpec, b: Body, extra = 0, v0 = 0, v1 = 1): THREE.BufferGeometry {
  const L = layout(spec, b)
  const folds = spec.silhouette === 'BALL_GOWN' ? 14 : spec.silhouette === 'SHEATH' ? 6 : spec.silhouette === 'MERMAID' ? 10 : 11
  const amp = spec.silhouette === 'SHEATH' ? 0.006 : spec.fabric === 'CHIFFON' ? 0.05 : 0.035
  let r0avg = 0
  for (let k = 0; k < 24; k++) r0avg += (b.r(L.skirtTop, (k / 24) * TAU) + 0.012) / 24
  return surface(160, 64, (u, vv) => {
    const v = v0 + (v1 - v0) * vv
    const theta = u * TAU
    const y = L.skirtTop + (L.hem - L.skirtTop) * v
    const pleat = 1 + amp * v ** 1.3 * (0.5 + 0.5 * Math.sin(folds * theta + 0.6 * Math.sin(theta * 3))) // outward only
    const hemWave = v > 0.97 ? 0.01 * Math.cos(folds * theta) : 0
    return ringAt(b, (skirtR(spec, b, L, v, theta, r0avg) + extra) * pleat, theta, y + hemWave)
  })
}

// --- bodice ------------------------------------------------------------------------------------------

function necklineTop(spec: DesignSpec, b: Body, theta: number): number {
  let a = ((theta + Math.PI) % TAU) - Math.PI
  if (a < -Math.PI) a += TAU
  const f = Math.abs(a)
  const neck = b.h.neck - 0.005
  const bust = b.h.bust
  switch (spec.neckline) {
    case 'V_NECK': return neck - (neck - (bust + 0.005)) * Math.max(0, 1 - f / 0.42)
    case 'ROUND': return neck - 0.035 * Math.max(0, Math.cos(a)) ** 6
    case 'BOAT': return neck - 0.012 - 0.008 * Math.max(0, Math.cos(a))
    case 'HALTER': return bust + 0.005 + (neck + 0.01 - bust - 0.005) * Math.min(1, Math.max(0, (1.05 - f) / 0.45))
    case 'OFF_SHOULDER': return b.h.shoulder - 0.035
    default: return bust + 0.03 - 0.032 * Math.max(0, 1 - f / 0.22) // sweetheart
  }
}

function bodiceGeometry(spec: DesignSpec, b: Body, extra = 0): THREE.BufferGeometry {
  const L = layout(spec, b)
  const off = spec.neckline === 'OFF_SHOULDER'
  return surface(112, 44, (u, v) => {
    const theta = u * TAU
    const top = necklineTop(spec, b, theta)
    const y = L.bodiceBottom + (top - L.bodiceBottom) * v
    let r = b.r(y, theta) + 0.011 + extra
    if (off && y > b.h.shoulder - 0.08) {
      const side = Math.abs(Math.sin(theta))
      r += (b.shoulderHalf + 0.05 - r) * side * smoothstep(b.h.shoulder - 0.08, b.h.shoulder - 0.04, y)
    }
    return ringAt(b, r, theta, y)
  })
}

// --- sleeves -----------------------------------------------------------------------------------------

/** Where each sleeve ends, as a fraction from shoulder to wrist (1 = at the wrist). */
const SLEEVE_END: Record<DesignSpec['sleeves'], number> = { SLEEVELESS: 0, CAP: 0.14, SHORT: 0.32, THREE_QUARTER: 0.75, FULL: 0.98 }

function tube(curve: THREE.Curve<THREE.Vector3>, radius: (t: number) => number, t0: number, t1: number): THREE.BufferGeometry {
  const nv = 36
  const frames = curve.computeFrenetFrames(nv, false)
  const g = surface(24, nv, (u, v) => {
    const t = t0 + (t1 - t0) * v
    const k = Math.min(nv, Math.round(v * nv))
    const p = curve.getPointAt(t)
    const a = u * TAU
    return p.clone().addScaledVector(frames.normals[k], Math.cos(a) * radius(t)).addScaledVector(frames.binormals[k], Math.sin(a) * radius(t))
  })
  g.userData.t0 = t0
  g.userData.t1 = t1
  return g
}

function sleeves(spec: DesignSpec, b: Body, extra = 0): { geometry: THREE.BufferGeometry; side: 'Left' | 'Right' }[] {
  let end = SLEEVE_END[spec.sleeves] * b.wristT
  let start = spec.neckline === 'OFF_SHOULDER' ? 0.07 : 0
  if (spec.neckline === 'HALTER') return []
  if (spec.neckline === 'SWEETHEART' && spec.sleeves === 'CAP') { start = 0.08; end = 0.17 } // soft bands on the upper arm
  if (!end) return []
  const puff = spec.sleeves === 'CAP' ? 0.012 : 0
  return b.arms.map((arm, i) => ({
    geometry: tube(arm, (t) => b.armR(t) + 0.009 + extra + puff * Math.sin((Math.PI * (t - start)) / (end - start)), start, end),
    side: i === 0 ? 'Left' as const : 'Right' as const,
  }))
}

// --- dupatta -----------------------------------------------------------------------------------------

/** A path drawn for a 1.6 m figure, mapped onto this body's landmarks. */
function dupattaPath(b: Body): THREE.CatmullRomCurve3 {
  const sx = b.shoulderHalf / 0.172
  const mapY = (y: number) => {
    const from = [0, 0.48, 1.04, 1.318]
    const to = [b.h.floor, b.h.knee, b.h.waist, b.h.shoulder]
    for (let i = 1; i < from.length; i++) if (y <= from[i]) return to[i - 1] + ((to[i] - to[i - 1]) * (y - from[i - 1])) / (from[i] - from[i - 1])
    return to[3] + (y - from[3])
  }
  const pts: [number, number, number][] = [[0.15, 1.345, -0.02], [0.1, 1.27, 0.125], [-0.02, 1.12, 0.135], [-0.16, 0.98, 0.14],
    [-0.27, 0.78, 0.12], [-0.33, 0.4, 0.1], [-0.35, 0.08, 0.06]]
  return new THREE.CatmullRomCurve3(pts.map(([x, y, z]) => {
    const yy = mapY(y)
    return new THREE.Vector3(x * sx, yy, b.cz(yy) + z * (b.r(yy, 0) / 0.13))
  }))
}

/** A draped band along a path. `clear` pushes each point outside the garment, so it lies over the skirt, not through it. */
function ribbon(path: THREE.CatmullRomCurve3, width: (v: number) => number, clear: (p: THREE.Vector3, extra?: number) => THREE.Vector3,
                extra = 0): THREE.BufferGeometry {
  return surface(12, 90, (u, v) => {
    const p = path.getPointAt(v)
    const side = new THREE.Vector3().crossVectors(path.getTangentAt(v), new THREE.Vector3(0, 0, 1)).normalize()
    const ripple = 0.012 * Math.sin(u * Math.PI * 3 + v * 12)
    return clear(p.clone().addScaledVector(side, (u - 0.5) * 2 * width(v)).add(new THREE.Vector3(0, 0, ripple)), extra)
  })
}

/** Minimum distance from the body axis at a point: just outside the skirt below the waist, the body above it. */
function clearance(spec: DesignSpec, b: Body): (p: THREE.Vector3, extra?: number) => THREE.Vector3 {
  const L = layout(spec, b)
  let r0avg = 0
  for (let k = 0; k < 24; k++) r0avg += (b.r(L.skirtTop, (k / 24) * TAU) + 0.012) / 24
  return (p, extra = 0) => {
    const cz = b.cz(p.y)
    const dz = p.z - cz
    const theta = Math.atan2(p.x, dz)
    const r = Math.hypot(p.x, dz)
    const v = (L.skirtTop - p.y) / (L.skirtTop - L.hem)
    const min = (v > 0 && v <= 1 ? skirtR(spec, b, L, v, theta, r0avg) * 1.04 + 0.02 : b.r(p.y, theta) + 0.03) + extra
    if (r >= min || r < 1e-6) return p
    const k = min / r
    return new THREE.Vector3(p.x * k, p.y, cz + dz * k)
  }
}

/** Dupatta fabric: the veil colour with a woven gold border along both edges (u runs across the width). */
function dupattaTexture(colour: string): THREE.Texture {
  const c = document.createElement('canvas')
  c.width = 128
  c.height = 16
  const x = c.getContext('2d')!
  x.fillStyle = colour
  x.fillRect(0, 0, 128, 16)
  for (const [a, w] of [[0, 11], [117, 11]] as const) {
    x.fillStyle = '#b8912c'
    x.fillRect(a, 0, w, 16)
    x.fillStyle = '#f1d67a'
    for (let y = 0; y < 16; y += 4) x.fillRect(a + 2, y, w - 4, 1.5)
  }
  const t = new THREE.CanvasTexture(c)
  t.colorSpace = THREE.SRGBColorSpace
  t.wrapT = THREE.RepeatWrapping
  t.repeat.set(1, 30)
  return t
}

// --- materials ---------------------------------------------------------------------------------------

const loader = new THREE.TextureLoader()
const textures = new Map<string, THREE.Texture>()

function texture(src: string, repeat: [number, number], colour = false, offsetX = 0): THREE.Texture {
  const key = `${src}|${repeat}|${colour}|${offsetX}`
  let t = textures.get(key)
  if (!t) {
    t = loader.load(src)
    t.wrapS = THREE.MirroredRepeatWrapping
    t.wrapT = THREE.MirroredRepeatWrapping
    t.repeat.set(...repeat)
    t.offset.x = offsetX
    t.anisotropy = 8
    if (colour) t.colorSpace = THREE.SRGBColorSpace
    textures.set(key, t)
  }
  return t
}

/**
 * In 3D the folds are real geometry, so draped fabric photos would paint a second set of folds on top. Satin, silk
 * and chiffon therefore use only a fine, non-directional weave as surface texture (bump) and get their look from the shading
 * model (gloss, clearcoat, sheen). Velvet's nap and cotton's weave are small-scale, so they stay as colour maps.
 */
const FABRIC: Record<DesignSpec['fabric'], {
  src: string; repeat: [number, number]; asColour: boolean; roughness: number; sheen: number; bump: number
  clearcoat?: number; opacity?: number
}> = {
  SATIN: { src: '/fabrics/cotton.jpg', repeat: [60, 40], asColour: false, roughness: 0.24, sheen: 0.6, bump: 0.08, clearcoat: 0.35 },
  SILK: { src: '/fabrics/cotton.jpg', repeat: [60, 40], asColour: false, roughness: 0.36, sheen: 0.35, bump: 0.1, clearcoat: 0.08 },
  VELVET: { src: '/fabrics/velvet.jpg', repeat: [10, 6], asColour: true, roughness: 0.92, sheen: 0.7, bump: 1.4 },
  CHIFFON: { src: '/fabrics/cotton.jpg', repeat: [80, 50], asColour: false, roughness: 0.6, sheen: 0.3, bump: 0.06, opacity: 0.86 },
  COTTON: { src: '/fabrics/cotton.jpg', repeat: [24, 16], asColour: true, roughness: 0.88, sheen: 0.06, bump: 1.2 },
}

/** Colour maps are grey light maps averaging 50%, so the colour is scaled up to restore the chosen shade. */
export function fabricMaterial(spec: DesignSpec, colour: string): THREE.MeshPhysicalMaterial {
  const f = FABRIC[spec.fabric]
  const tex = texture(f.src, f.repeat, false, 0.5) // mirror seams at the sides, not centre front
  const c = new THREE.Color(colour)
  const k = f.asColour ? 1.75 : 1
  return new THREE.MeshPhysicalMaterial({
    color: new THREE.Color(Math.min(2, c.r * k), Math.min(2, c.g * k), Math.min(2, c.b * k)),
    // smooth fabrics get no surface texture: a repeating fine tile shows up as stripes at garment scale
    map: f.asColour ? tex : null, bumpMap: f.asColour ? tex : null, bumpScale: f.bump, roughness: f.roughness,
    clearcoat: f.clearcoat ?? 0, clearcoatRoughness: 0.3, sheen: f.sheen,
    sheenColor: new THREE.Color(colour).lerp(new THREE.Color('#ffffff'), 0.12), sheenRoughness: spec.fabric === 'VELVET' ? 0.35 : 0.45,
    side: THREE.DoubleSide, transparent: f.opacity !== undefined, opacity: f.opacity ?? 1,
  })
}

function embellishmentMaterial(type: string, accent: string): THREE.MeshPhysicalMaterial {
  if (type === 'ZARI_BORDER') {
    return new THREE.MeshPhysicalMaterial({ map: texture('/fabrics/zari.jpg', [24, 1], true), metalness: 0.65, roughness: 0.35, side: THREE.DoubleSide })
  }
  if (type === 'SEQUINS') {
    const c = new THREE.Color(accent)
    const t = texture('/fabrics/sequins.jpg', [40, 30])
    return new THREE.MeshPhysicalMaterial({ color: new THREE.Color(c.r * 1.8, c.g * 1.8, c.b * 1.8), map: t, bumpMap: t, bumpScale: 1.5,
      metalness: 0.75, roughness: 0.22, transparent: true, opacity: 0.92, side: THREE.DoubleSide })
  }
  return new THREE.MeshPhysicalMaterial({ map: floralTexture(accent), transparent: true, alphaTest: 0.05, roughness: 0.6, side: THREE.DoubleSide })
}

const florals = new Map<string, THREE.Texture>()
function floralTexture(accent: string): THREE.Texture {
  let t = florals.get(accent)
  if (t) return t
  const c = document.createElement('canvas')
  c.width = c.height = 256
  const x = c.getContext('2d')!
  const leaf = new THREE.Color(accent).lerp(new THREE.Color('#2e5d3a'), 0.55).getStyle()
  let seed = 7
  const rnd = () => ((seed = (seed * 16807) % 2147483647) / 2147483647)
  for (let k = 0; k < 14; k++) {
    const cx = rnd() * 256
    const cy = rnd() * 256
    x.fillStyle = leaf
    x.beginPath(); x.ellipse(cx + 9, cy + 6, 7, 3, 0.6, 0, TAU); x.fill()
    x.fillStyle = accent
    for (let p = 0; p < 5; p++) {
      const a = (p / 5) * TAU
      x.beginPath(); x.arc(cx + Math.cos(a) * 5, cy + Math.sin(a) * 5, 4.2, 0, TAU); x.fill()
    }
    x.fillStyle = new THREE.Color(accent).multiplyScalar(0.55).getStyle()
    x.beginPath(); x.arc(cx, cy, 2.6, 0, TAU); x.fill()
  }
  t = new THREE.CanvasTexture(c)
  t.colorSpace = THREE.SRGBColorSpace
  t.wrapS = t.wrapT = THREE.RepeatWrapping
  t.repeat.set(10, 6)
  florals.set(accent, t)
  return t
}

// --- skin weights ------------------------------------------------------------------------------------

const HIPS: WeightFn = () => [['Hips', 1]]
const SPINE2: WeightFn = () => [['Spine2', 1]]

/** Bodice: blend between the two spine bones whose bind heights bracket the vertex. */
function spineWeights(b: Body): WeightFn {
  return (p) => {
    const s = b.spine
    if (p.y <= s[0][1]) return [[s[0][0], 1]]
    for (let i = 1; i < s.length; i++) {
      if (p.y <= s[i][1]) {
        const t = (p.y - s[i - 1][1]) / (s[i][1] - s[i - 1][1])
        return [[s[i - 1][0], 1 - t], [s[i][0], t]]
      }
    }
    return [[s[s.length - 1][0], 1]]
  }
}

/** Sleeve: upper arm until the elbow, forearm after, blended across the joint. */
function armWeights(b: Body, side: 'Left' | 'Right', t0: number, t1: number): WeightFn {
  return (_p, _u, v) => {
    const t = t0 + (t1 - t0) * v
    const k = smoothstep(b.elbowT - 0.05, b.elbowT + 0.05, t)
    return [[`${side}Arm`, 1 - k], [`${side}ForeArm`, k]]
  }
}

// --- assemble ----------------------------------------------------------------------------------------

export function garmentPieces(spec: DesignSpec, b: Body): Piece[] {
  const accent = spec.palette.accent ?? (new THREE.Color(spec.palette.primary).getHSL({ h: 0, s: 0, l: 0 }).l > 0.6 ? '#C0C0C0' : '#D4AF37')
  const fabric = fabricMaterial(spec, spec.palette.primary)
  const pieces: Piece[] = []
  const add = (geometry: THREE.BufferGeometry, material: THREE.Material, weights: WeightFn, shadow = true) =>
    pieces.push({ geometry, material, weights, shadow })
  const bodiceW = spineWeights(b)

  add(skirtGeometry(spec, b), fabric, HIPS)
  add(bodiceGeometry(spec, b), fabric, bodiceW)
  for (const s of sleeves(spec, b)) add(s.geometry, fabric, armWeights(b, s.side, s.geometry.userData.t0, s.geometry.userData.t1))

  const L = layout(spec, b)
  const sash = spec.garment === 'LEHENGA' ? embellishmentMaterial('ZARI_BORDER', accent)
    : new THREE.MeshPhysicalMaterial({ color: accent, roughness: 0.3, metalness: 0.4 })
  add(surface(112, 2, (u, v) => {
    const theta = u * TAU
    const y = L.skirtTop + 0.012 - v * 0.024
    return ringAt(b, b.r(y, theta) + 0.016, theta, y)
  }), sash, HIPS, false)

  for (const e of spec.embellishments) {
    const mat = embellishmentMaterial(e.type, accent)
    if (e.zone === 'BODICE') add(bodiceGeometry(spec, b, 0.002), mat, bodiceW, false)
    else if (e.zone === 'SKIRT') add(skirtGeometry(spec, b, 0.003, 0.02, e.type === 'ZARI_BORDER' ? 0.12 : 1), mat, HIPS, false)
    else if (e.zone === 'HEM') add(skirtGeometry(spec, b, 0.004, e.type === 'ZARI_BORDER' ? 0.93 : 0.8, 1), mat, HIPS, false)
    else if (e.zone === 'SLEEVES') {
      for (const s of sleeves(spec, b, 0.002)) add(s.geometry, mat, armWeights(b, s.side, s.geometry.userData.t0, s.geometry.userData.t1), false)
    } else if (e.zone === 'DUPATTA' && spec.garment === 'LEHENGA') add(ribbon(dupattaPath(b), (v) => 0.11 + 0.05 * v, clearance(spec, b), 0.004), mat, SPINE2, false)
  }

  if (spec.garment === 'LEHENGA') {
    const veilColour = spec.palette.accent ? new THREE.Color(spec.palette.accent).lerp(new THREE.Color('#ffffff'), 0.2)
      : new THREE.Color(spec.palette.primary).lerp(new THREE.Color('#ffffff'), 0.3)
    const veil = new THREE.MeshPhysicalMaterial({
      map: dupattaTexture('#' + veilColour.getHexString()), transparent: true, opacity: 0.62, roughness: 0.6, sheen: 0.5,
      side: THREE.DoubleSide, depthWrite: false,
    })
    add(ribbon(dupattaPath(b), (v) => 0.11 + 0.05 * v, clearance(spec, b)), veil, SPINE2, false)
  }
  return pieces
}

/** Plain meshes (no skeleton): for the procedural figure. */
export function garmentGroup(spec: DesignSpec, b: Body): THREE.Group {
  const g = new THREE.Group()
  for (const p of garmentPieces(spec, b)) {
    const m = new THREE.Mesh(p.geometry, p.material)
    m.castShadow = p.shadow
    m.receiveShadow = true
    g.add(m)
  }
  return g
}

/** Skinned meshes bound to the character's skeleton, in the body mesh's own space. */
export function skinnedGarment(spec: DesignSpec, b: Body, bodyMesh: THREE.SkinnedMesh): THREE.Group {
  const g = new THREE.Group()
  const bones = bodyMesh.skeleton.bones
  const index = new Map(bones.map((bn, i) => [bn.name.replace(/^mixamorig:?/, ''), i]))
  for (const p of garmentPieces(spec, b)) {
    const geo = p.geometry
    const pos = geo.getAttribute('position')
    const grid = geo.userData.grid as Float32Array
    const si = new Uint16Array(pos.count * 4)
    const sw = new Float32Array(pos.count * 4)
    const v = new THREE.Vector3()
    for (let i = 0; i < pos.count; i++) {
      v.fromBufferAttribute(pos, i)
      const w = p.weights(v, grid[i * 2], grid[i * 2 + 1]).filter(([n]) => index.has(n)).slice(0, 4)
      const total = w.reduce((s, [, x]) => s + x, 0) || 1
      w.forEach(([n, x], k) => { si[i * 4 + k] = index.get(n)!; sw[i * 4 + k] = x / total })
      if (!w.length) { si[i * 4] = index.get('Hips') ?? 0; sw[i * 4] = 1 }
    }
    geo.setAttribute('skinIndex', new THREE.Uint16BufferAttribute(si, 4))
    geo.setAttribute('skinWeight', new THREE.Float32BufferAttribute(sw, 4))
    const m = new THREE.SkinnedMesh(geo, p.material)
    m.castShadow = p.shadow
    m.receiveShadow = true
    m.frustumCulled = false
    m.bind(bodyMesh.skeleton, bodyMesh.bindMatrix)
    g.add(m)
  }
  return g
}

export function disposeGroup(g: THREE.Object3D): void {
  g.traverse((o) => {
    const m = o as THREE.Mesh
    if (m.geometry) m.geometry.dispose()
    const mats = Array.isArray(m.material) ? m.material : m.material ? [m.material] : []
    mats.forEach((mat) => mat.dispose()) // textures are cached and shared
  })
}

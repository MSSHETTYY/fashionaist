import * as THREE from 'three'
import type { Body } from './body'

/**
 * Procedural 3D fashion figure and garment, built from the DesignSpec (metres, y up, facing +z).
 *
 * Everything is generated: a proportioned female figure, long hair, and a dress whose skirt, bodice,
 * neckline, sleeves and dupatta follow the spec, with pleats that deepen towards the hem. Fabric
 * photos (frontend/public/fabrics) are used as colour-neutral light maps and bump maps, so any colour
 * keeps real folds, weave and sheen.
 */

import type { Avatar } from './avatar'

export type { Avatar }

const TAU = Math.PI * 2

// --- body profile: torso radius by height (front/back depth is scaled separately) -------------------

const TORSO: [number, number][] = [
  [0.76, 0.12], [0.8, 0.15], [0.86, 0.165], [0.92, 0.155], [0.98, 0.13], [1.04, 0.115], [1.1, 0.122],
  [1.15, 0.135], [1.2, 0.158], [1.25, 0.156], [1.3, 0.166], [1.33, 0.164], [1.345, 0.11], [1.37, 0.058], [1.405, 0.05],
]

function interp(table: [number, number][], y: number): number {
  if (y <= table[0][0]) return table[0][1]
  for (let i = 1; i < table.length; i++) {
    const [y1, r1] = table[i]
    const [y0, r0] = table[i - 1]
    if (y <= y1) {
      const t = (y - y0) / (y1 - y0)
      const s = t * t * (3 - 2 * t) // smoothstep, no kinks
      return r0 + (r1 - r0) * s
    }
  }
  return table[table.length - 1][1]
}

/** Radius that clears the legs below the hips, for fitted skirts. */
function legsEnvelope(y: number): number {
  return interp([[0.1, 0.09], [0.48, 0.118], [0.76, 0.155]], y)
}

export function torsoRadius(y: number): number {
  return y < 0.76 ? legsEnvelope(y) : interp(TORSO, y)
}

const DEPTH = 0.68 // bodies are flatter front-to-back than side-to-side

/** Extra depth at the front for the bust, and at the back for the seat. */
function shapeFactor(y: number, theta: number): number {
  const front = Math.max(0, Math.cos(theta))
  const back = Math.max(0, -Math.cos(theta))
  const bust = Math.exp(-(((y - 1.21) / 0.05) ** 2)) * 0.2 * front ** 2
  const seat = Math.exp(-(((y - 0.86) / 0.07) ** 2)) * 0.1 * back ** 2
  return 1 + bust + seat
}

// --- generic surface builder ------------------------------------------------------------------------

function surface(nu: number, nv: number, fn: (u: number, v: number) => THREE.Vector3): THREE.BufferGeometry {
  const pos: number[] = []
  const uv: number[] = []
  const idx: number[] = []
  for (let j = 0; j <= nv; j++) {
    for (let i = 0; i <= nu; i++) {
      const u = i / nu
      const v = j / nv
      const p = fn(u, v)
      pos.push(p.x, p.y, p.z)
      uv.push(u, 1 - v)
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
  return g
}

/** A point on an elliptical ring around the body axis; theta 0 is the front. */
function ring(r: number, theta: number, y: number, depth = DEPTH, cx = 0): THREE.Vector3 {
  return new THREE.Vector3(cx + r * Math.sin(theta), y, r * Math.cos(theta) * depth)
}

/** A tube with varying radius along a curve (arms, legs, sleeves). */
function tube(curve: THREE.Curve<THREE.Vector3>, radius: (t: number) => number, t0 = 0, t1 = 1, nu = 24, nv = 40): THREE.BufferGeometry {
  const frames = curve.computeFrenetFrames(nv, false)
  return surface(nu, nv, (u, v) => {
    const t = t0 + (t1 - t0) * v
    const k = Math.min(nv, Math.round(v * nv))
    const p = curve.getPointAt(t)
    const n = frames.normals[k]
    const b = frames.binormals[k]
    const a = u * TAU
    const r = radius(t)
    return p.clone().addScaledVector(n, Math.cos(a) * r).addScaledVector(b, Math.sin(a) * r)
  })
}

const ARM_L = new THREE.CatmullRomCurve3([
  new THREE.Vector3(0.172, 1.318, -0.005), new THREE.Vector3(0.2, 1.19, -0.012), new THREE.Vector3(0.214, 1.06, -0.01),
  new THREE.Vector3(0.226, 0.94, 0.01), new THREE.Vector3(0.232, 0.82, 0.03),
])
const ARM_R = new THREE.CatmullRomCurve3(ARM_L.points.map((p) => new THREE.Vector3(-p.x, p.y, p.z)))
const armRadius = (t: number) => 0.044 - 0.011 * Math.min(1, t / 0.5) - 0.007 * Math.max(0, (t - 0.5) / 0.5)

function legCurve(side: 1 | -1): THREE.CatmullRomCurve3 {
  return new THREE.CatmullRomCurve3([
    new THREE.Vector3(side * 0.075, 0.8, 0), new THREE.Vector3(side * 0.07, 0.52, 0.005),
    new THREE.Vector3(side * 0.064, 0.3, -0.005), new THREE.Vector3(side * 0.06, 0.07, 0),
  ])
}
const legRadius = (t: number) => interp([[0, 0.083], [0.38, 0.052], [0.55, 0.056], [0.92, 0.031], [1, 0.034]], t)

// --- the figure ---------------------------------------------------------------------------------------

export function buildFigure(avatar: Avatar): THREE.Group {
  const g = new THREE.Group()
  g.name = 'figure'
  const skin = new THREE.MeshPhysicalMaterial({
    color: avatar.skin, roughness: 0.62, sheen: 0.12, sheenColor: new THREE.Color(avatar.skin).lerp(new THREE.Color('#ffffff'), 0.3),
    sheenRoughness: 0.7,
  })
  const add = (geom: THREE.BufferGeometry, mat: THREE.Material) => {
    const m = new THREE.Mesh(geom, mat)
    m.castShadow = true
    m.receiveShadow = true
    g.add(m)
    return m
  }

  add(surface(48, 60, (u, v) => {
    const theta = u * TAU
    const y = 0.76 + v * (1.405 - 0.76)
    return ring(interp(TORSO, y) * shapeFactor(y, theta), theta, y)
  }), skin)
  for (const side of [1, -1] as const) {
    add(tube(legCurve(side), legRadius), skin)
    const foot = add(new THREE.SphereGeometry(1, 20, 14), skin)
    foot.scale.set(0.034, 0.028, 0.1)
    foot.position.set(side * 0.06, 0.035, 0.045)
  }
  for (const arm of [ARM_L, ARM_R]) {
    add(tube(arm, armRadius), skin)
    const shoulder = add(new THREE.SphereGeometry(0.046, 20, 16), skin)
    shoulder.position.copy(arm.points[0])
    const hand = add(new THREE.SphereGeometry(1, 16, 12), skin)
    const end = arm.getPointAt(1)
    hand.scale.set(0.024, 0.068, 0.014)
    hand.position.set(end.x + Math.sign(end.x) * 0.004, end.y - 0.07, end.z)
  }
  add(new THREE.CylinderGeometry(0.043, 0.048, 0.1, 24), skin).position.set(0, 1.44, 0)
  const head = add(new THREE.SphereGeometry(1, 40, 32), skin)
  head.scale.set(0.074, 0.103, 0.088)
  head.position.set(0, 1.555, 0.006)
  const nose = add(new THREE.SphereGeometry(1, 16, 12), skin)
  nose.scale.set(0.011, 0.022, 0.014)
  nose.position.set(0, 1.548, 0.089)

  g.add(buildHair(avatar))
  g.scale.setScalar(avatar.height / 1.6)
  return g
}

/** A tube with an elliptical cross-section (width w, depth d): a lock of hair rather than a flat board. */
function lock(curve: THREE.Curve<THREE.Vector3>, w: (t: number) => number, d: number): THREE.BufferGeometry {
  return surface(16, 30, (u, v) => {
    const p = curve.getPointAt(v)
    const tangent = curve.getTangentAt(v)
    const out = new THREE.Vector3(p.x, 0, p.z).normalize() // away from the body axis
    const side = new THREE.Vector3().crossVectors(tangent, out).normalize()
    const a = u * TAU
    return p.clone().addScaledVector(side, Math.cos(a) * w(v)).addScaledVector(out, Math.sin(a) * d * (1 - 0.5 * v))
  })
}

function buildHair(avatar: Avatar): THREE.Group {
  const g = new THREE.Group()
  const mat = new THREE.MeshPhysicalMaterial({
    color: avatar.hair, roughness: 0.5, sheen: 0.25, sheenColor: new THREE.Color(avatar.hair).lerp(new THREE.Color('#8a7a70'), 0.4),
    side: THREE.DoubleSide, bumpMap: hairStrands(), bumpScale: 0.4,
  })
  const add = (geom: THREE.BufferGeometry) => {
    const m = new THREE.Mesh(geom, mat)
    m.castShadow = true
    g.add(m)
  }
  // cap: covers the skull; the hairline is high at the front and low at the back and sides
  add(surface(48, 24, (u, v) => {
    const theta = u * TAU
    const front = Math.max(0, Math.cos(theta))
    const limit = 1.95 - 1.15 * front ** 3 // polar angle reached by the hair
    const polar = v * limit
    const r = 1.06 + 0.02 * Math.sin(theta * 8) * v
    return new THREE.Vector3(Math.sin(polar) * Math.sin(theta) * 0.074 * r, 1.555 + Math.cos(polar) * 0.103 * r + 0.004,
      0.006 + Math.sin(polar) * Math.cos(theta) * 0.088 * r)
  }))
  if (avatar.hairStyle === 'bun') {
    const bun = new THREE.Mesh(new THREE.SphereGeometry(0.045, 20, 16), mat)
    bun.position.set(0, 1.6, -0.09)
    g.add(bun)
    return g
  }
  const length = avatar.hairStyle === 'long' ? 1.1 : 1.36
  // back: from the crown down the back of the head, then lying on the shoulders and back
  add(surface(40, 36, (u, v) => {
    const theta = Math.PI * (0.62 + 0.76 * u)
    const y = 1.6 - v * (1.6 - length)
    let r: number
    let depth: number
    if (y > 1.47) { // around the skull
      const k = (y - 1.555) / 0.11
      r = 0.08 * Math.sqrt(Math.max(0.15, 1 - k * k))
      depth = 1.15
    } else if (y > 1.37) { // nape: narrowing to the neck, then out to the shoulders
      const k = (1.47 - y) / 0.1
      r = 0.074 + 0.06 * k * k
      depth = 1.15 - 0.4 * k
    } else {
      r = torsoRadius(y) * shapeFactor(y, theta) + 0.016
      depth = DEPTH + 0.05
    }
    const strands = 0.004 * Math.sin(u * 60 + v * 4)
    return ring(r + strands, theta, y, depth)
  }))
  if (avatar.hairStyle === 'long') {
    // open hair: a lock each side, falling from the temples over the front of the shoulders (as in the photo)
    for (const side of [1, -1]) {
      const path = new THREE.CatmullRomCurve3([
        new THREE.Vector3(side * 0.068, 1.565, 0.035), new THREE.Vector3(side * 0.08, 1.48, 0.04),
        new THREE.Vector3(side * 0.1, 1.4, 0.05), new THREE.Vector3(side * 0.13, 1.33, 0.07),
        new THREE.Vector3(side * 0.14, 1.22, 0.09), new THREE.Vector3(side * 0.135, 1.12, 0.085),
      ])
      add(lock(path, (t) => 0.022 + 0.022 * Math.sin(Math.PI * Math.min(1, t * 1.3)), 0.012))
    }
  }
  return g
}

let strands: THREE.Texture | null = null
function hairStrands(): THREE.Texture {
  if (strands) return strands
  const c = document.createElement('canvas')
  c.width = 256
  c.height = 64
  const x = c.getContext('2d')!
  for (let i = 0; i < 256; i++) {
    const v = 110 + Math.random() * 120
    x.fillStyle = `rgb(${v},${v},${v})`
    x.fillRect(i, 0, 1, 64)
  }
  strands = new THREE.CanvasTexture(c)
  strands.wrapS = strands.wrapT = THREE.RepeatWrapping
  strands.repeat.set(3, 1)
  return strands
}

// --- the procedural figure as a Body, so the same garment code dresses it -----------------------------

export function proceduralBody(): Body {
  const r = (y: number, theta: number) => {
    const R = (y < 0.76 ? legsEnvelope(y) : interp(TORSO, y)) * (y < 0.76 ? 1 : shapeFactor(y, theta))
    return R * Math.sqrt(Math.sin(theta) ** 2 + (DEPTH * Math.cos(theta)) ** 2)
  }
  return {
    r, cz: () => 0, arms: [ARM_L, ARM_R], armR: armRadius, elbowT: 0.5, wristT: 1, shoulderHalf: 0.172,
    h: { floor: 0, knee: 0.48, hip: 0.8, waist: 1.04, underBust: 1.13, bust: 1.21, shoulder: 1.318, neck: 1.405, top: 1.66 },
    spine: [],
  }
}

export function disposeGroup(g: THREE.Object3D): void {
  g.traverse((o) => {
    const m = o as THREE.Mesh
    if (m.geometry) m.geometry.dispose()
    const mats = Array.isArray(m.material) ? m.material : m.material ? [m.material] : []
    mats.forEach((mat) => mat.dispose())
  })
}

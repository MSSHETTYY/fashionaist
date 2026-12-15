import * as THREE from 'three'

/**
 * A body the garment is cut around. Distances are in metres, y up, front +z.
 * r(y, theta) is the distance from the body's axis to the skin at height y and angle theta (0 = front),
 * so the dress follows the real waist, bust, hips and legs instead of a generic shape.
 */
export interface Body {
  r(y: number, theta: number): number
  cz(y: number): number
  arms: [THREE.CatmullRomCurve3, THREE.CatmullRomCurve3]
  armR(t: number): number
  elbowT: number
  wristT: number
  shoulderHalf: number
  h: { floor: number; knee: number; hip: number; waist: number; underBust: number; bust: number; shoulder: number; neck: number; top: number }
  /** Bind-pose heights of the spine bones, for skinning the bodice: [boneName, y]. */
  spine: [string, number][]
}

const TAU = Math.PI * 2
const THETA_BINS = 48
const DY = 0.01

/** Measures a rigged MakeHuman/Mixamo body in its bind pose (mesh-local space). */
export function measureBody(mesh: THREE.SkinnedMesh): Body {
  const pos = mesh.geometry.getAttribute('position')
  const si = mesh.geometry.getAttribute('skinIndex')
  const sw = mesh.geometry.getAttribute('skinWeight')
  const bones = mesh.skeleton.bones
  const names = bones.map((b) => b.name.replace(/^mixamorig:?/, ''))

  // Bone positions in mesh space at bind time: bindMatrixInverse * inverse(boneInverse) * origin.
  const bindInv = mesh.bindMatrixInverse
  const boneAt = (name: string): THREE.Vector3 => {
    const i = names.indexOf(name)
    if (i < 0) throw new Error(`Bone ${name} not found`)
    const m = mesh.skeleton.boneInverses[i].clone().invert().premultiply(bindInv)
    return new THREE.Vector3().setFromMatrixPosition(m)
  }

  const isArm = (n: string) => /Arm|Hand/.test(n)
  const isHead = (n: string) => n === 'Head'
  let floor = Infinity
  let top = -Infinity
  const torso: THREE.Vector3[] = []
  const armPts: [THREE.Vector3[], THREE.Vector3[]] = [[], []]
  const v = new THREE.Vector3()
  for (let i = 0; i < pos.count; i++) {
    v.fromBufferAttribute(pos, i)
    floor = Math.min(floor, v.y)
    top = Math.max(top, v.y)
    let best = 0
    for (let k = 1; k < 4; k++) if (sw.getComponent(i, k) > sw.getComponent(i, best)) best = k
    const name = names[si.getComponent(i, best)] ?? ''
    if (isArm(name)) { if (/Arm$/.test(name)) armPts[name.startsWith('Left') ? 0 : 1].push(v.clone()) }
    else if (!isHead(name)) torso.push(v.clone())
  }

  const neckY = boneAt('Neck').y
  const yMin = floor
  const nY = Math.ceil((neckY + 0.04 - yMin) / DY) + 1
  const grid: number[][] = Array.from({ length: nY }, () => new Array(THETA_BINS).fill(0))
  const zLo = new Array(nY).fill(Infinity)
  const zHi = new Array(nY).fill(-Infinity)
  // Each 1 cm slice is measured from the vertices within +/-2.5 cm, so every slice sees a full ring of the body.
  // (A thin slice can catch only a few vertices on one side, which skews its centre and shrinks its radius.)
  const SPREAD = 2
  const slices = (y: number) => {
    const j = Math.round((y - yMin) / DY)
    const out: number[] = []
    for (let d = -SPREAD; d <= SPREAD; d++) if (j + d >= 0 && j + d < nY) out.push(j + d)
    return out
  }
  for (const p of torso) {
    for (const j of slices(p.y)) {
      zLo[j] = Math.min(zLo[j], p.z)
      zHi[j] = Math.max(zHi[j], p.z)
    }
  }
  const czAt: number[] = zLo.map((lo, j) => (Number.isFinite(lo) ? (lo + zHi[j]) / 2 : NaN))
  fillGaps(czAt)
  for (const p of torso) {
    for (const j of slices(p.y)) {
      const dz = p.z - czAt[j]
      const theta = (Math.atan2(p.x, dz) + TAU) % TAU
      const k = Math.round((theta / TAU) * THETA_BINS) % THETA_BINS
      grid[j][k] = Math.max(grid[j][k], Math.hypot(p.x, dz))
    }
  }
  // Fill empty bins around each ring. Slices with no vertices at all (the mesh is coarser than 1 cm in places)
  // take their shape from the nearest slices above and below, never a tiny default, or the dress pinches in.
  const empty = grid.map((row) => !row.some((x) => x > 0))
  grid.forEach((row, j) => { if (!empty[j]) fillRing(row) })
  for (let k = 0; k < THETA_BINS; k++) {
    const col = grid.map((row, j) => (empty[j] ? NaN : row[k]))
    fillGaps(col)
    col.forEach((x, j) => { grid[j][k] = x })
  }
  smooth(grid)

  const rAt = (y: number, theta: number): number => {
    const fy = Math.min(nY - 1, Math.max(0, (y - yMin) / DY))
    const j0 = Math.floor(fy)
    const j1 = Math.min(nY - 1, j0 + 1)
    const ty = fy - j0
    const ft = ((((theta % TAU) + TAU) % TAU) / TAU) * THETA_BINS
    const k0 = Math.floor(ft) % THETA_BINS
    const k1 = (k0 + 1) % THETA_BINS
    const tk = ft - Math.floor(ft)
    const a = grid[j0][k0] * (1 - tk) + grid[j0][k1] * tk
    const b = grid[j1][k0] * (1 - tk) + grid[j1][k1] * tk
    return a * (1 - ty) + b * ty
  }
  const czFn = (y: number) => {
    const fy = Math.min(nY - 1, Math.max(0, (y - yMin) / DY))
    const j0 = Math.floor(fy)
    const j1 = Math.min(nY - 1, j0 + 1)
    return czAt[j0] + (czAt[j1] - czAt[j0]) * (fy - j0)
  }
  const avg = (y: number) => {
    let s = 0
    for (let k = 0; k < THETA_BINS; k++) s += rAt(y, (k / THETA_BINS) * TAU)
    return s / THETA_BINS
  }

  const knee = boneAt('LeftLeg').y
  const hip = boneAt('LeftUpLeg').y
  const shoulderPt = boneAt('LeftArm')
  const spine2 = boneAt('Spine2').y
  let waist = hip + 0.12
  let best = Infinity
  for (let y = hip + 0.06; y < spine2; y += DY) {
    const a = avg(y)
    if (a < best) { best = a; waist = y }
  }
  let bust = waist + 0.15
  best = -Infinity
  for (let y = waist + 0.06; y < shoulderPt.y - 0.04; y += DY) {
    const f = rAt(y, 0)
    if (f > best) { best = f; bust = y }
  }

  const arms = (['Left', 'Right'] as const).map((side) => {
    const a = boneAt(`${side}Arm`)
    const e = boneAt(`${side}ForeArm`)
    const w = boneAt(`${side}Hand`)
    const tip = w.clone().add(w.clone().sub(e).setLength(0.07))
    return new THREE.CatmullRomCurve3([a, e, w, tip])
  }) as [THREE.CatmullRomCurve3, THREE.CatmullRomCurve3]
  const elbowT = nearestT(arms[0], boneAt('LeftForeArm'))
  const wristT = nearestT(arms[0], boneAt('LeftHand'))
  const armR = armRadiusTable(arms[0], armPts[0])

  const spine = (['Hips', 'Spine', 'Spine1', 'Spine2'] as const)
    .filter((n) => names.includes(n)).map((n) => [n, boneAt(n).y] as [string, number])

  return {
    r: rAt, cz: czFn, arms, armR, elbowT, wristT, shoulderHalf: Math.abs(shoulderPt.x),
    h: { floor, knee, hip, waist, underBust: bust - 0.07, bust, shoulder: shoulderPt.y, neck: neckY, top },
    spine,
  }
}

function nearestT(curve: THREE.Curve<THREE.Vector3>, p: THREE.Vector3): number {
  let bestT = 0
  let bestD = Infinity
  for (let i = 0; i <= 200; i++) {
    const d = curve.getPointAt(i / 200).distanceToSquared(p)
    if (d < bestD) { bestD = d; bestT = i / 200 }
  }
  return bestT
}

/** Arm thickness along the arm: a high percentile of skin distance from the bone line, per segment. */
function armRadiusTable(curve: THREE.Curve<THREE.Vector3>, pts: THREE.Vector3[]): (t: number) => number {
  const N = 24
  const samples = Array.from({ length: 201 }, (_, i) => curve.getPointAt(i / 200))
  const bins: number[][] = Array.from({ length: N }, () => [])
  for (let n = 0; n < pts.length; n += 2) {
    const p = pts[n]
    let bi = 0
    let bd = Infinity
    for (let i = 0; i < samples.length; i++) {
      const d = samples[i].distanceToSquared(p)
      if (d < bd) { bd = d; bi = i }
    }
    bins[Math.min(N - 1, Math.floor((bi / 200) * N))].push(Math.sqrt(bd))
  }
  const table = bins.map((b) => {
    if (!b.length) return NaN
    b.sort((x, y) => x - y)
    return b[Math.floor(b.length * 0.85)]
  })
  fillGaps(table)
  return (t: number) => {
    const f = Math.min(N - 1, Math.max(0, t * N - 0.5))
    const i = Math.floor(f)
    const j = Math.min(N - 1, i + 1)
    return Math.min(0.06, table[i] + (table[j] - table[i]) * (f - i))
  }
}

function fillGaps(a: number[]): void {
  let last = a.findIndex((x) => Number.isFinite(x))
  if (last < 0) { a.fill(0.1); return }
  for (let i = 0; i < last; i++) a[i] = a[last]
  for (let i = last + 1; i < a.length; i++) {
    if (Number.isFinite(a[i])) {
      for (let k = last + 1; k < i; k++) a[k] = a[last] + ((a[i] - a[last]) * (k - last)) / (i - last)
      last = i
    }
  }
  for (let i = last + 1; i < a.length; i++) a[i] = a[last]
}

function fillRing(row: number[]): void {
  const n = row.length
  if (!row.some((x) => x > 0)) { row.fill(0.05); return }
  for (let k = 0; k < n; k++) {
    if (row[k] > 0) continue
    let l = 1
    let r = 1
    while (row[(k - l + n) % n] === 0) l++
    while (row[(k + r) % n] === 0) r++
    const a = row[(k - l + n) % n]
    const b = row[(k + r) % n]
    row[k] = a + ((b - a) * l) / (l + r)
  }
}

/** Gaussian smoothing across angle and height, then a small outward margin so the blur never cuts into skin. */
function smooth(grid: number[][]): void {
  const n = grid[0].length
  const kernel = [1, 4, 6, 4, 1]
  for (let pass = 0; pass < 3; pass++) {
    for (const row of grid) {
      const copy = row.slice()
      for (let k = 0; k < n; k++) {
        let s = 0
        for (let d = -2; d <= 2; d++) s += kernel[d + 2] * copy[(k + d + n) % n]
        row[k] = s / 16
      }
    }
    for (let k = 0; k < n; k++) {
      const col = grid.map((r) => r[k])
      for (let j = 0; j < grid.length; j++) {
        let s = 0
        let w = 0
        for (let d = -2; d <= 2; d++) {
          const jj = j + d
          if (jj < 0 || jj >= grid.length) continue
          s += kernel[d + 2] * col[jj]
          w += kernel[d + 2]
        }
        grid[j][k] = s / w
      }
    }
  }
  for (const row of grid) for (let k = 0; k < n; k++) row[k] += 0.004
}

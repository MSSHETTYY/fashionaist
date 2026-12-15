import * as THREE from 'three'
import { GLTFLoader } from 'three/examples/jsm/loaders/GLTFLoader.js'
import type { Avatar } from './avatar'
import { type Body, measureBody } from './body'

/**
 * The game character: a CC0 MakeHuman model (tools/avatar/build_avatar.py) with a Mixamo-compatible skeleton.
 * This module loads it, applies the customer's skin and hair colours, and animates it procedurally
 * (idle, runway walk, twirl) by rotating bones around body axes, so no animation files are needed.
 */

export const MODEL_URL = '/avatar/fashionaist-model.glb'

export interface Character {
  root: THREE.Group // moves and turns on the runway
  body: THREE.SkinnedMesh
  measured: Body
  bones: Map<string, THREE.Bone>
  rest: Map<THREE.Bone, THREE.Quaternion>
  materials: { skin: THREE.MeshStandardMaterial[]; hair: THREE.MeshStandardMaterial[]; suit: THREE.MeshStandardMaterial[] }
}

let cached: Promise<THREE.Group> | null = null

export async function loadCharacter(): Promise<Character> {
  cached ??= new GLTFLoader().loadAsync(MODEL_URL).then((gltf) => gltf.scene)
  const scene = (await cached).clone(true)
  // clone() shares skeletons; rebind each skinned mesh to the cloned bones
  const bonesByName = new Map<string, THREE.Bone>()
  scene.traverse((o) => { if ((o as THREE.Bone).isBone) bonesByName.set(o.name, o as THREE.Bone) })
  const skin: THREE.MeshStandardMaterial[] = []
  const hair: THREE.MeshStandardMaterial[] = []
  const suit: THREE.MeshStandardMaterial[] = []
  let body: THREE.SkinnedMesh | null = null
  scene.traverse((o) => {
    const m = o as THREE.SkinnedMesh
    if (!m.isSkinnedMesh) return
    m.skeleton = new THREE.Skeleton(m.skeleton.bones.map((b) => bonesByName.get(b.name)!), m.skeleton.boneInverses)
    m.castShadow = true
    m.receiveShadow = true
    m.frustumCulled = false
    const mat = (m.material as THREE.MeshStandardMaterial).clone()
    m.material = mat
    const name = mat.name.toLowerCase()
    // MakeHuman exports every material as alpha-blended. Blended surfaces sort badly (eyeballs and the inside of
    // the mouth show through the face), so skin and eyes are made solid and hair/brows/lashes alpha-cut.
    const cutout = /long|hair|eyebrow|eyelash|high-poly|low-poly/.test(name) // eyes: the cornea shell is alpha
    mat.transparent = false
    mat.depthWrite = true
    mat.opacity = 1
    mat.alphaTest = cutout ? 0.4 : 0
    if (cutout) mat.side = THREE.DoubleSide
    if (name.includes('body')) { skin.push(mat); body = m }
    else if (name.includes('long') || name.includes('hair') || name.includes('eyebrow') || name.includes('eyelash')) hair.push(mat)
    else if (name.includes('basesuit')) suit.push(mat)
  })
  if (!body) throw new Error('No body mesh in the character model')
  const root = new THREE.Group()
  root.add(scene)
  const bones = new Map<string, THREE.Bone>()
  bonesByName.forEach((b, n) => bones.set(n.replace(/^mixamorig:?/, ''), b)) // the loader strips ':' from names
  const rest = new Map<THREE.Bone, THREE.Quaternion>()
  bonesByName.forEach((b) => rest.set(b, b.quaternion.clone()))
  return { root, body, measured: measureBody(body), bones, rest, materials: { skin, hair, suit } }
}

/** The MakeHuman skin texture is light; tint it toward the chosen tone. Hair is tinted to the chosen colour. */
export function applyAvatar(c: Character, a: Avatar): void {
  const skinBase = new THREE.Color('#e9cfc0') // average of the bundled skin texture
  const target = new THREE.Color(a.skin)
  const tint = new THREE.Color(Math.min(1.4, target.r / skinBase.r), Math.min(1.4, target.g / skinBase.g), Math.min(1.4, target.b / skinBase.b))
  c.materials.skin.forEach((m) => { m.color.copy(tint); m.roughness = 0.62 })
  c.materials.suit.forEach((m) => m.color.copy(target).multiplyScalar(0.88))
  const hairBase = new THREE.Color('#7a5a46')
  const h = new THREE.Color(a.hair)
  c.materials.hair.forEach((m) => {
    m.color.setRGB(Math.min(1.5, h.r / hairBase.r * 0.9), Math.min(1.5, h.g / hairBase.g * 0.9), Math.min(1.5, h.b / hairBase.b * 0.9))
  })
  c.root.scale.setScalar(a.height / (c.measured.h.top - c.measured.h.floor))
}

// --- procedural animation ------------------------------------------------------------------------------

export type Motion = 'idle' | 'walk' | 'twirl'

const X = new THREE.Vector3(1, 0, 0)
const Y = new THREE.Vector3(0, 1, 0)
const Z = new THREE.Vector3(0, 0, 1)
const _q = new THREE.Quaternion()
const _pq = new THREE.Quaternion()
const _rootQ = new THREE.Quaternion()
const _axis = new THREE.Vector3()

/** Rotates a bone about an axis given in the character's own frame (x right, y up, z front). */
function turn(c: Character, name: string, axis: THREE.Vector3, angle: number): void {
  const bone = c.bones.get(name)
  if (!bone || !bone.parent || angle === 0) return
  c.root.getWorldQuaternion(_rootQ)
  _axis.copy(axis).applyQuaternion(_rootQ)
  bone.parent.getWorldQuaternion(_pq)
  _q.setFromAxisAngle(_axis, angle)
  const local = _pq.clone().invert().multiply(_q).multiply(_pq)
  bone.quaternion.premultiply(local)
  bone.updateMatrixWorld(true)
}

export interface Runway { length: number } // metres of catwalk in front of the start mark

/**
 * Poses the character for time t (seconds since the motion started). Returns the root position along the
 * runway so the camera can follow. Bones are reset to the rest pose every frame, then posed parent-first.
 */
export function animate(c: Character, motion: Motion, t: number, runway: Runway): void {
  c.rest.forEach((q, b) => b.quaternion.copy(q))
  c.root.updateMatrixWorld(true)

  const breathe = Math.sin(t * 1.6) * 0.012
  let stride = 0
  let walking = false
  let heading = 0
  let z = 0
  let hipSway = 0

  if (motion === 'walk') {
    // walk forward from the back of the runway, stop at the front, hold a pose
    const speed = 0.72
    const walkTime = runway.length / speed
    const start = -runway.length + 0.4
    if (t < walkTime) {
      walking = true
      z = start + speed * t
      stride = t * (Math.PI * 2) / 1.05
    } else {
      z = start + runway.length
    }
    hipSway = walking ? Math.sin(stride) : 0
  } else if (motion === 'twirl') {
    heading = Math.min(1, t / 1.8) * Math.PI * 2
    const ease = heading
    heading = ease - Math.sin(ease) * 0.25 // ease in and out
  }
  c.root.position.set(walking ? 0.035 * hipSway : 0, walking ? 0.012 * Math.abs(Math.cos(stride)) : 0, z)
  c.root.rotation.set(0, heading, 0)
  c.root.updateMatrixWorld(true)

  // hips and spine
  turn(c, 'Hips', Y, walking ? 0.09 * Math.sin(stride) : 0)
  turn(c, 'Hips', Z, walking ? 0.05 * Math.sin(stride) : Math.sin(t * 0.5) * 0.01)
  turn(c, 'Spine', Y, walking ? -0.07 * Math.sin(stride) : 0)
  turn(c, 'Spine2', X, -breathe)

  // arms: lowered from the A-pose to rest beside the body, elbows softly bent
  const swing = walking ? 0.22 * Math.sin(stride) : 0
  turn(c, 'LeftArm', Z, -0.62)
  turn(c, 'RightArm', Z, 0.62)
  turn(c, 'LeftArm', X, -swing - 0.05)
  turn(c, 'RightArm', X, swing - 0.05)
  turn(c, 'LeftForeArm', X, -0.28 - (walking ? 0.1 * Math.max(0, -Math.sin(stride)) : 0))
  turn(c, 'RightForeArm', X, -0.28 - (walking ? 0.1 * Math.max(0, Math.sin(stride)) : 0))
  if (motion === 'twirl') {
    const open = Math.sin(Math.min(1, t / 1.8) * Math.PI)
    turn(c, 'LeftArm', Z, 0.6 * open)
    turn(c, 'RightArm', Z, -0.6 * open)
  }

  // legs: a runway walk crosses slightly, knees bend on the swing
  if (walking) {
    const l = Math.sin(stride)
    turn(c, 'LeftUpLeg', X, -0.42 * l)
    turn(c, 'RightUpLeg', X, 0.42 * l)
    turn(c, 'LeftLeg', X, 0.75 * Math.max(0, Math.sin(stride + Math.PI / 2)) * (l > 0 ? 1 : 0.3))
    turn(c, 'RightLeg', X, 0.75 * Math.max(0, Math.sin(stride - Math.PI / 2)) * (l < 0 ? 1 : 0.3))
    turn(c, 'LeftFoot', X, 0.25 * Math.max(0, -l))
    turn(c, 'RightFoot', X, 0.25 * Math.max(0, l))
  } else {
    turn(c, 'LeftUpLeg', Z, 0.04) // relaxed stance, weight on one hip
    turn(c, 'RightUpLeg', Z, -0.02)
  }
  turn(c, 'Head', X, walking ? 0 : Math.sin(t * 0.7) * 0.02)
}

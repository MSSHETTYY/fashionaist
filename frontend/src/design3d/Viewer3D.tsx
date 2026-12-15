import { useEffect, useRef, useState } from 'react'
import * as THREE from 'three'
import { OrbitControls } from 'three/examples/jsm/controls/OrbitControls.js'
import { RoomEnvironment } from 'three/examples/jsm/environments/RoomEnvironment.js'
import { describe, type DesignSpec } from '../design/spec'
import type { Avatar } from './avatar'
import { type Character, type Motion, animate, applyAvatar, loadCharacter } from './character'
import { disposeGroup, garmentGroup, skinnedGarment } from './garment'
import { buildFigure, disposeGroup as disposeFigure, proceduralBody } from './model'

interface Props { spec: DesignSpec; avatar: Avatar; height?: number }

const RUNWAY = { length: 5.2 }

/**
 * The 3D studio. A rigged game character (CC0 MakeHuman, Mixamo skeleton) wears the current design, cut to her
 * measured body and skinned to her skeleton. Studio mode is a bright backdrop for designing; Runway mode is a
 * dark stage where she walks the catwalk.
 */
export default function Viewer3D({ spec, avatar, height = 560 }: Props) {
  const host = useRef<HTMLDivElement>(null)
  const st = useRef<{
    scene: THREE.Scene; camera: THREE.PerspectiveCamera; controls: OrbitControls; renderer: THREE.WebGLRenderer
    studio: THREE.Group; runway: THREE.Group; spot: THREE.SpotLight
    character?: Character; fallback?: THREE.Group; garment?: THREE.Group
    motion: Motion; motionStart: number; mode: 'studio' | 'runway'; clock: THREE.Clock
  } | null>(null)
  const [mode, setMode] = useState<'studio' | 'runway'>('studio')
  const [status, setStatus] = useState<'loading' | 'character' | 'simple' | 'failed'>('loading')
  const [spin, setSpin] = useState(false)

  useEffect(() => {
    const el = host.current
    if (!el) return
    let renderer: THREE.WebGLRenderer
    try {
      renderer = new THREE.WebGLRenderer({ antialias: true, alpha: true })
    } catch {
      setStatus('failed')
      return
    }
    renderer.setPixelRatio(Math.min(window.devicePixelRatio, 2))
    renderer.outputColorSpace = THREE.SRGBColorSpace
    renderer.toneMapping = THREE.ACESFilmicToneMapping
    renderer.toneMappingExposure = 0.95
    renderer.shadowMap.enabled = true
    renderer.shadowMap.type = THREE.PCFSoftShadowMap
    el.appendChild(renderer.domElement)

    const scene = new THREE.Scene()
    const pmrem = new THREE.PMREMGenerator(renderer)
    scene.environment = pmrem.fromScene(new RoomEnvironment(), 0.04).texture
    scene.environmentIntensity = 0.5

    const camera = new THREE.PerspectiveCamera(28, 1, 0.1, 60)
    camera.position.set(0.35, 1.05, 4.3)
    const controls = new OrbitControls(camera, renderer.domElement)
    controls.target.set(0, 0.88, 0)
    controls.enableDamping = true
    controls.minDistance = 1.2
    controls.maxDistance = 7
    controls.maxPolarAngle = Math.PI * 0.62
    controls.enablePan = false
    controls.autoRotateSpeed = 1.6

    const key = new THREE.DirectionalLight('#fff4ea', 2.1)
    key.position.set(1.6, 3.2, 2.6)
    key.castShadow = true
    key.shadow.mapSize.set(2048, 2048)
    Object.assign(key.shadow.camera, { left: -1.2, right: 1.2, top: 2, bottom: -0.2 })
    key.shadow.radius = 6
    key.shadow.bias = -0.0004
    scene.add(key)
    const fill = new THREE.DirectionalLight('#e8eeff', 0.7)
    fill.position.set(-2.2, 1.6, 1.4)
    scene.add(fill)
    const rim = new THREE.DirectionalLight('#ffffff', 1.1)
    rim.position.set(-0.6, 2.4, -2.6)
    scene.add(rim)
    scene.add(new THREE.HemisphereLight('#fffaf2', '#c9b9a6', 0.45))

    const studio = new THREE.Group()
    const floor = new THREE.Mesh(new THREE.CircleGeometry(1.6, 64), new THREE.ShadowMaterial({ opacity: 0.16 }))
    floor.rotation.x = -Math.PI / 2
    floor.receiveShadow = true
    studio.add(floor)
    scene.add(studio)

    const runway = buildRunway()
    runway.visible = false
    scene.add(runway)
    const spot = new THREE.SpotLight('#fff1e0', 0, 12, Math.PI / 9, 0.6, 1.2)
    spot.position.set(0, 5.5, 2.5)
    spot.castShadow = true
    spot.shadow.mapSize.set(1024, 1024)
    scene.add(spot, spot.target)

    const resize = () => {
      renderer.setSize(el.clientWidth, el.clientHeight)
      camera.aspect = el.clientWidth / el.clientHeight
      camera.updateProjectionMatrix()
    }
    const observer = new ResizeObserver(resize)
    observer.observe(el)
    resize()

    const clock = new THREE.Clock()
    let frame = 0
    const loop = () => {
      const s = st.current!
      const now = clock.getElapsedTime()
      if (s.character) {
        animate(s.character, s.motion, now - s.motionStart, RUNWAY)
        if (s.mode === 'runway') {
          const p = s.character.root.position
          spot.target.position.set(p.x, 0.9, p.z)
          spot.position.set(0, 5.5, p.z + 2.2)
          controls.target.lerp(new THREE.Vector3(0, 1.0, p.z), 0.08)
        }
      }
      controls.update()
      renderer.render(scene, camera)
      frame = requestAnimationFrame(loop)
    }
    st.current = { scene, camera, controls, renderer, studio, runway, spot, motion: 'idle', motionStart: 0, mode: 'studio', clock }
    loop()

    loadCharacter().then((c) => {
      if (!st.current) return
      st.current.character = c
      scene.add(c.root)
      setStatus('character')
    }).catch(() => {
      if (!st.current) return
      setStatus('simple')
    })

    return () => {
      cancelAnimationFrame(frame)
      observer.disconnect()
      controls.dispose()
      const s = st.current
      if (s?.garment) disposeGroup(s.garment)
      if (s?.fallback) disposeFigure(s.fallback)
      pmrem.dispose()
      renderer.dispose()
      renderer.domElement.remove()
      st.current = null
    }
  }, [])

  // skin, hair and height
  useEffect(() => {
    const s = st.current
    if (!s) return
    if (status === 'character' && s.character) applyAvatar(s.character, avatar)
    if (status === 'simple') {
      if (s.fallback) { s.scene.remove(s.fallback); disposeFigure(s.fallback) }
      s.fallback = buildFigure(avatar)
      s.scene.add(s.fallback)
    }
  }, [avatar, status])

  // the garment: rebuilt for every design change, cut to the measured body
  useEffect(() => {
    const s = st.current
    if (!s || status === 'loading' || status === 'failed') return
    if (s.garment) { s.garment.removeFromParent(); disposeGroup(s.garment) }
    if (s.character) {
      const c = s.character
      s.garment = skinnedGarment(spec, c.measured, c.body)
      c.body.parent!.add(s.garment) // same space as the body mesh
      s.garment.position.copy(c.body.position)
      s.garment.quaternion.copy(c.body.quaternion)
      s.garment.scale.copy(c.body.scale)
    } else {
      s.garment = garmentGroup(spec, proceduralBody())
      s.garment.scale.setScalar(avatar.height / 1.6)
      s.scene.add(s.garment)
    }
  }, [spec, status, avatar.height])

  useEffect(() => { if (st.current) st.current.controls.autoRotate = spin }, [spin])

  useEffect(() => {
    const s = st.current
    if (!s) return
    s.mode = mode
    s.studio.visible = mode === 'studio'
    s.runway.visible = mode === 'runway'
    s.spot.intensity = mode === 'runway' ? 60 : 0
    s.scene.environmentIntensity = mode === 'runway' ? 0.25 : 0.5
    s.scene.background = mode === 'runway' ? new THREE.Color('#120e0c') : null
    s.scene.fog = mode === 'runway' ? new THREE.Fog('#120e0c', 6, 16) : null
    if (mode === 'runway') {
      s.camera.position.set(0.6, 1.35, 3.6)
      play('walk')
    } else {
      play('idle')
      s.camera.position.set(0.35, 1.05, 4.3)
      s.controls.target.set(0, 0.88, 0)
    }
     
  }, [mode])

  function play(m: Motion) {
    const s = st.current
    if (!s) return
    s.motion = m
    s.motionStart = s.clock.getElapsedTime()
    setSpin(false)
  }

  function view(angle: number) {
    const s = st.current
    if (!s) return
    setSpin(false)
    const d = s.camera.position.distanceTo(s.controls.target)
    s.camera.position.set(Math.sin(angle) * d + s.controls.target.x, 1.05, Math.cos(angle) * d + s.controls.target.z)
  }

  if (status === 'failed') {
    return <div className="notice">3D needs WebGL, which this browser has turned off. Switch to the sketch view.</div>
  }
  return (
    <div className={`viewer3d ${mode}`}>
      <div ref={host} className="viewer3d-canvas" style={{ height }} role="img" aria-label={`3D view: ${describe(spec)}`} />
      <div className="viewer3d-bar">
        <button type="button" className={`chip-btn ${mode === 'studio' ? 'on' : ''}`} onClick={() => setMode('studio')}>Studio</button>
        <button type="button" className={`chip-btn ${mode === 'runway' ? 'on' : ''}`} onClick={() => setMode('runway')}>Runway</button>
        <span className="bar-gap" />
        {mode === 'runway'
          ? <>
              <button type="button" className="chip-btn" onClick={() => play('walk')}>Walk</button>
              <button type="button" className="chip-btn" onClick={() => play('twirl')}>Twirl</button>
            </>
          : <>
              <button type="button" className="chip-btn" onClick={() => view(0)}>Front</button>
              <button type="button" className="chip-btn" onClick={() => view(Math.PI / 2)}>Side</button>
              <button type="button" className="chip-btn" onClick={() => view(Math.PI)}>Back</button>
              <button type="button" className="chip-btn" onClick={() => play('twirl')}>Twirl</button>
              <button type="button" className={`chip-btn ${spin ? 'on' : ''}`} aria-pressed={spin} onClick={() => setSpin(!spin)}>Turn</button>
            </>}
      </div>
      {status === 'loading' && <span className="viewer3d-hint">Loading the model…</span>}
      {status !== 'loading' && <span className="viewer3d-hint">Drag to rotate · scroll to zoom</span>}
    </div>
  )
}

/** A catwalk: glossy floor, light strips along the edges, a backdrop with the wordmark. */
function buildRunway(): THREE.Group {
  const g = new THREE.Group()
  const len = RUNWAY.length + 3
  const floor = new THREE.Mesh(new THREE.BoxGeometry(1.5, 0.06, len),
    new THREE.MeshPhysicalMaterial({ color: '#1d1916', roughness: 0.16, clearcoat: 0.8, clearcoatRoughness: 0.1 }))
  floor.position.set(0, -0.03, -len / 2 + 1.8)
  floor.receiveShadow = true
  g.add(floor)
  const stripMat = new THREE.MeshBasicMaterial({ color: '#ffd9a0' })
  for (const x of [-0.76, 0.76]) {
    const strip = new THREE.Mesh(new THREE.BoxGeometry(0.02, 0.02, len), stripMat)
    strip.position.set(x, 0.005, floor.position.z)
    g.add(strip)
    for (let z = 1.6; z > -len + 1.8; z -= 0.6) {
      const dot = new THREE.PointLight('#ffcf8a', 0.25, 1.2)
      dot.position.set(x, 0.05, z)
      g.add(dot)
    }
  }
  const ground = new THREE.Mesh(new THREE.PlaneGeometry(30, 30), new THREE.MeshStandardMaterial({ color: '#0d0a09', roughness: 0.9 }))
  ground.rotation.x = -Math.PI / 2
  ground.position.y = -0.061
  g.add(ground)
  const c = document.createElement('canvas')
  c.width = 1024
  c.height = 512
  const x = c.getContext('2d')!
  const grad = x.createLinearGradient(0, 0, 0, 512)
  grad.addColorStop(0, '#2a211c')
  grad.addColorStop(1, '#0f0b0a')
  x.fillStyle = grad
  x.fillRect(0, 0, 1024, 512)
  x.font = '600 120px Georgia, serif'
  x.textAlign = 'center'
  x.fillStyle = '#efe6d8'
  x.fillText('Fashion', 400, 290)
  x.fillStyle = '#d8b860'
  x.fillText('AI', 620, 290)
  x.fillStyle = '#efe6d8'
  x.fillText('st', 735, 290)
  const back = new THREE.Mesh(new THREE.PlaneGeometry(6, 3), new THREE.MeshBasicMaterial({ map: new THREE.CanvasTexture(c) }))
  ;(back.material.map as THREE.Texture).colorSpace = THREE.SRGBColorSpace
  back.position.set(0, 1.6, -len + 1.6)
  g.add(back)
  return g
}

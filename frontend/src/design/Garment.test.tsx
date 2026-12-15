import { renderToStaticMarkup } from 'react-dom/server'
import { describe, expect, it } from 'vitest'
import Garment from './Garment'
import { BLANK_SPEC, type DesignSpec, OPTIONS, applyPatch, colourName, describe as describeSpec, shade } from './spec'

const render = (spec: DesignSpec) => renderToStaticMarkup(<Garment spec={spec} />)

describe('Garment renderer', () => {
  // Every combination must produce well-formed path data: a NaN or "undefined" in a path silently
  // breaks the drawing, which is exactly the regression this guards against.
  for (const garment of OPTIONS.garment) {
    for (const silhouette of garment === 'LEHENGA' ? (['A_LINE', 'BALL_GOWN'] as const) : OPTIONS.silhouette) {
      it(`draws a ${garment} ${silhouette} in every neckline, sleeve and length`, () => {
        for (const neckline of OPTIONS.neckline) {
          for (const sleeves of OPTIONS.sleeves) {
            for (const length of OPTIONS.length) {
              const svg = render({ ...BLANK_SPEC, garment, silhouette, neckline, sleeves, length })
              expect(svg).toMatch(/^<svg/)
              expect(svg).not.toMatch(/NaN|undefined|Infinity/)
            }
          }
        }
      })
    }
  }

  it('overlays the real fabric photo for each fabric', () => {
    for (const fabric of OPTIONS.fabric) {
      const svg = render({ ...BLANK_SPEC, fabric })
      expect(svg).toContain(`href="/fabrics/${fabric.toLowerCase()}.jpg"`)
      expect(svg).toContain('mix-blend-mode:overlay')
    }
  })

  it('draws two sleeves only when the design has them', () => {
    const sleeves = (s: DesignSpec) => (render(s).match(/data-part="sleeve"/g) ?? []).length
    expect(sleeves({ ...BLANK_SPEC, sleeves: 'FULL' })).toBe(2)
    expect(sleeves({ ...BLANK_SPEC, sleeves: 'SLEEVELESS' })).toBe(0)
  })

  it('draws a dupatta for lehengas only', () => {
    expect(render({ ...BLANK_SPEC, garment: 'LEHENGA' })).toContain('data-part="dupatta"')
    expect(render(BLANK_SPEC)).not.toContain('data-part="dupatta"')
  })

  // Visual snapshots: real .svg files, so a change to any drawing is a reviewable diff.
  const SHOWCASE: [string, Partial<DesignSpec>][] = [
    ['gown-a-line-satin', {}],
    ['gown-ball-silk-floral', { silhouette: 'BALL_GOWN', neckline: 'V_NECK', sleeves: 'THREE_QUARTER', fabric: 'SILK', palette: { primary: '#1F2A44', accent: '#D4AF37' }, embellishments: [{ type: 'FLORAL_EMBROIDERY', zone: 'BODICE' }] }],
    ['gown-mermaid-velvet', { silhouette: 'MERMAID', neckline: 'OFF_SHOULDER', fabric: 'VELVET', palette: { primary: '#9B111E', accent: null } }],
    ['gown-sheath-halter-midi', { silhouette: 'SHEATH', neckline: 'HALTER', sleeves: 'SLEEVELESS', length: 'MIDI', fabric: 'COTTON', palette: { primary: '#9CAF88', accent: '#FFFFF0' } }],
    ['gown-empire-chiffon-sequins', { silhouette: 'EMPIRE', waistline: 'EMPIRE', neckline: 'BOAT', sleeves: 'FULL', length: 'ANKLE', fabric: 'CHIFFON', palette: { primary: '#B0E0E6', accent: '#C0C0C0' }, embellishments: [{ type: 'SEQUINS', zone: 'SKIRT' }] }],
    ['lehenga-silk-zari', { garment: 'LEHENGA', neckline: 'V_NECK', sleeves: 'THREE_QUARTER', fabric: 'SILK', palette: { primary: '#2E8B57', accent: '#D4AF37' }, embellishments: [{ type: 'ZARI_BORDER', zone: 'HEM' }, { type: 'FLORAL_EMBROIDERY', zone: 'DUPATTA' }] }],
    ['lehenga-ball-velvet', { garment: 'LEHENGA', silhouette: 'BALL_GOWN', neckline: 'ROUND', sleeves: 'SHORT', fabric: 'VELVET', palette: { primary: '#800000', accent: '#EAA221' }, embellishments: [{ type: 'SEQUINS', zone: 'BODICE' }, { type: 'ZARI_BORDER', zone: 'HEM' }] }],
    ['gown-knee-dropped-cotton', { length: 'KNEE', waistline: 'DROPPED', neckline: 'ROUND', sleeves: 'SHORT', fabric: 'COTTON', palette: { primary: '#EAA221', accent: null } }],
  ]
  for (const [name, patch] of SHOWCASE) {
    it(`matches the visual snapshot: ${name}`, async () => {
      await expect(render({ ...BLANK_SPEC, ...patch })).toMatchFileSnapshot(`__snapshots__/${name}.svg`)
    })
  }

  it('clips embellishments to their zone', () => {
    const svg = render({ ...BLANK_SPEC, embellishments: [{ type: 'SEQUINS', zone: 'BODICE' }] })
    expect(svg).toMatch(/fill="url\(#sequins-[^"]+\)"[^>]*clip-path="url\(#clip-BODICE-/)
  })

  it('has an accessible description of the design', () => {
    expect(render(BLANK_SPEC)).toContain('aria-label="Floor blush pink satin a-line gown, sweetheart neckline, cap sleeves, accented in silver."')
  })
})

describe('spec helpers', () => {
  it('names colours from the palette', () => {
    expect(colourName('#F5C3C3')).toBe('blush pink')
    expect(colourName('#2F8C58')).toBe('emerald')
  })

  it('applies stylist patches immutably, including nested paths', () => {
    const next = applyPatch(BLANK_SPEC, [{ path: 'palette.accent', value: '#D4AF37' }, { path: 'styling.shoes', value: 'p1' }])
    expect(next.palette.accent).toBe('#D4AF37')
    expect(next.styling?.shoes).toBe('p1')
    expect(BLANK_SPEC.palette.accent).toBe('#C0C0C0')
  })

  it('shades colours within range', () => {
    expect(shade('#808080', 1)).toBe('#ffffff')
    expect(shade('#808080', -1)).toBe('#000000')
  })

  it('describes embellishments in the summary', () => {
    const s = { ...BLANK_SPEC, embellishments: [{ type: 'ZARI_BORDER' as const, zone: 'HEM' as const }] }
    expect(describeSpec(s)).toContain('zari border on the hem')
  })
})

// **The Lands Department credit, and the obligation that had quietly stopped being met.**
//
// Their terms require the logo and the notice on the map face wherever their tiles are drawn — a licence
// obligation rather than decoration (ADR-049), which is why `attribution` is a required member of the
// `TileSource` port. Until ADR-189 only `MiniMap` rendered it. Both MapLibre maps set
// `attributionControl: false` — correctly, since MapLibre's own control is not the licence-bearing one —
// and then **nothing replaced it**, so Home and Route detail had been drawing LandsD tiles with no credit
// at all for as long as each had had a map. Nothing caught it: `place-detail.spec.json` asserted the slot
// on the one screen that was compliant, and the two that were not passed by not being it.
//
// One map means one credit, which is the argument for the layer arriving a level up. This is what holds it
// there. It replaces the screen-level slot rather than joining it: the obligation attaches to the tiles,
// the tiles are in exactly one place, and a per-screen assertion would be asserting that a screen draws
// something the shell draws.
//
// WHAT THIS CAN AND CANNOT SEE
// jsdom has no WebGL, so `MapView` catches `GPUInitializationError` and leaves its host empty — there is
// no canvas here and there never will be. That does not weaken the claim: the credit is a **sibling** of
// the map element rather than a child of the canvas, deliberately, so it is present exactly when the layer
// is. Whether it is legible over a given tile is a question for a human with eyes.

import { mapIntent } from '@nextbus/core'
import { t } from '@nextbus/i18n'
import { act } from 'react'
import { createRoot, type Root } from 'react-dom/client'
import { MemoryRouter } from 'react-router'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

vi.mock('maplibre-gl/dist/maplibre-gl-worker.mjs?worker&url', () => ({ default: '/worker.mjs' }))

const { MapSurface, useMapIntent } = await import('../src/map/MapSurface')
const { LocaleProvider } = await import('../src/providers/LocaleProvider')
const { tileSource } = await import('../src/adapters/tileSource')

const LOCALE = 'en'
const HK = { lat: 22.3193, lng: 114.1694 }

let container: HTMLElement
let root: Root | null = null

beforeEach(() => {
  container = document.createElement('div')
  document.body.appendChild(container)
  root = createRoot(container)
})
afterEach(() => {
  act(() => root?.unmount())
  root = null
  container.remove()
})

/** A screen, reduced to the one thing every screen on this layer does: declare a camera. */
function Screen({ frame }: { frame: { lat: number; lng: number }[] }) {
  useMapIntent('test', mapIntent({ frame }, { zooms: { minZoom: 10, maxZoom: 20 } }), {})
  return null
}

const mount = (frame: { lat: number; lng: number }[]) => {
  act(() => {
    root?.render(
      // A router, because the layer keys its remembered cameras on the history **entry** (ADR-190) and
      // therefore reads `useLocation`. Nothing here navigates; it just has to be inside one.
      <MemoryRouter>
        <LocaleProvider>
          <MapSurface>
            <Screen frame={frame} />
          </MapSurface>
        </LocaleProvider>
      </MemoryRouter>,
    )
  })
}

/** The notice, as a real control — see below for why that matters. */
const credit = () =>
  [...container.querySelectorAll('button')].find(
    (b) => b.textContent === tileSource.attribution.notice[LOCALE],
  )

describe('the shared map carries its licence credit', () => {
  it('draws the notice and the logo as soon as a screen asks for a camera', () => {
    mount([HK, { lat: 22.32, lng: 114.17 }])
    const notice = credit()
    expect(notice, 'the map is up and the Lands Department credit is not on it').toBeDefined()
    // Both halves are required, and the logo is the half a text-only assertion would miss.
    const logo = container.querySelector(`img[alt="${t(LOCALE, 'mapAttribution')}"]`)
    expect(logo, 'the credit has its notice but not the required logo').not.toBeNull()
  })

  it('is a real control, not text — it has to reach the disclaimer', () => {
    // The mistake the old OSM attribution made: a credit a rider cannot follow is a credit that does not
    // discharge the obligation. It opens through the `LinkOpener` port, so no renderer composes the URL.
    mount([HK, { lat: 22.32, lng: 114.17 }])
    expect(credit()?.getAttribute('aria-label')).toBe(tileSource.attribution.a11yLabel[LOCALE])
  })

  it('is absent exactly when the map is, and not otherwise', () => {
    // The anti-vacuous half. The layer defers its own construction until a screen names somewhere worth
    // looking at (`hold` is a real intent — see `mapIntent`), so before that there are no tiles on screen
    // and therefore nothing to credit. A credit floating over a screen with no map would be claiming a
    // provider we are not currently using.
    mount([])
    expect(credit(), 'a credit with no map under it').toBeUndefined()
    mount([HK, { lat: 22.32, lng: 114.17 }])
    expect(credit(), 'the map came up and the credit did not follow').toBeDefined()
  })
})

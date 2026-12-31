import { describe, expect, it } from 'vitest'
import corpus from '../spec/map-intent.spec.json'
import {
  type MapIntent,
  type MapIntentInput,
  type MapIntentOptions,
  mapIntent,
} from '../src/map-intent'
import { specCases } from './corpus'

// One `describe` per `@spec` group in ../spec/map-intent.spec.json.

type Args = { input: MapIntentInput; opts: MapIntentOptions }

const cases = () => specCases<Args, MapIntent>(corpus, 'mapIntent')

describe('map-intent#mapIntent', () => {
  for (const c of cases()) {
    it(c.name, () => {
      expect(mapIntent(c.args.input, c.args.opts)).toEqual(c.expect)
    })
  }

  // ── The properties, over every row ───────────────────────────────────────────────────────────

  it('never invents a place the screen did not name', () => {
    // The property that makes `hold` trustworthy, and the one a default centre would break. Every
    // camera this returns has to be **somewhere the screen handed it** — a point it framed, a point it
    // focused, or the rider. A fallback coordinate is the one way a shared map can show a rider
    // somewhere they have never been, and it is invisible in a screenshot because a map always looks
    // like a map.
    for (const c of cases()) {
      const got = mapIntent(c.args.input, c.args.opts)
      if (got.kind === 'hold') continue
      const given = [
        ...c.args.input.frame,
        ...(c.args.input.rider === undefined ? [] : [c.args.input.rider]),
      ]
      if (got.kind === 'point') {
        expect(
          given.some((p) => p.lat === got.at.lat && p.lng === got.at.lng),
          `${c.name}: centred on a point nobody asked for`,
        ).toBe(true)
        continue
      }
      for (const p of given) {
        expect(p.lat, `${c.name}: a given point is outside the frame`).toBeGreaterThanOrEqual(
          got.bounds.south,
        )
        expect(p.lat, `${c.name}: a given point is outside the frame`).toBeLessThanOrEqual(
          got.bounds.north,
        )
        expect(p.lng, `${c.name}: a given point is outside the frame`).toBeGreaterThanOrEqual(
          got.bounds.west,
        )
        expect(p.lng, `${c.name}: a given point is outside the frame`).toBeLessThanOrEqual(
          got.bounds.east,
        )
      }
    }
  })

  it('only ever flies when the rider asked and the camera was already somewhere', () => {
    // The arc is an answer to a tap. Two ways to get this wrong and both have shipped in this repo:
    // flying on the opening frame (a swoop across the harbour to arrive where the screen should have
    // opened, ADR-045) and cutting on a tap (the rider loses track of what moved).
    for (const c of cases()) {
      const got = mapIntent(c.args.input, c.args.opts)
      if (got.kind === 'hold') continue
      const asked = c.args.input.focus !== undefined && c.args.opts.placed === true
      expect(got.ease === 'fly', `${c.name}: ease is ${got.ease}`).toBe(asked)
    }
  })

  it('never returns a box with no extent — that is what the point arm is for', () => {
    for (const c of cases()) {
      const got = mapIntent(c.args.input, c.args.opts)
      if (got.kind !== 'frame') continue
      // `fitBounds` on a zero-area box zooms to the source's maximum, which is a single kerb filling
      // the screen with no street around it. The rule is stated as "no extent", not "one point":
      // two members of one place can publish the identical coordinate (ADR-086).
      expect(
        got.bounds.north !== got.bounds.south || got.bounds.east !== got.bounds.west,
        `${c.name}: a degenerate box reached the frame arm`,
      ).toBe(true)
    }
  })

  it('keeps every zoom inside the tile source’s own range', () => {
    for (const c of cases()) {
      const got = mapIntent(c.args.input, c.args.opts)
      if (got.kind !== 'point') continue
      // LandsD answers 404 above z20 and the map renders as a hole rather than a coarser map
      // (ADR-049). The range is the source's; nothing here may compile one in.
      expect(got.zoom, `${c.name}: above the source`).toBeLessThanOrEqual(c.args.opts.zooms.maxZoom)
      expect(got.zoom, `${c.name}: below the source`).toBeGreaterThanOrEqual(
        c.args.opts.zooms.minZoom,
      )
    }
  })

  it('is the only camera decision — `hold` is reachable and is not an error', () => {
    // The anti-vacuous control for the arm that does nothing. A `hold` nobody can produce would mean
    // the shared layer always has an opinion, which is how a loading screen comes to throw away a
    // camera the rider was already reading.
    expect(cases().some((c) => c.expect.kind === 'hold')).toBe(true)
    expect(cases().some((c) => c.expect.kind === 'frame')).toBe(true)
    expect(cases().some((c) => c.expect.kind === 'point')).toBe(true)
  })
})

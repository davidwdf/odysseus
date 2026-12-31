import { describe, expect, it } from 'vitest'
import corpus from '../spec/departures.spec.json'
import {
  AXIS_MIN_DEPARTURES,
  AXIS_PACKED,
  type DepartureAxis,
  type DepartureInput,
  departureAxis,
} from '../src/departures'
import type { Locale } from '../src/types'
import { specCases } from './corpus'

// One `describe` per `@spec` group in ../spec/departures.spec.json.

type Args = { rows: DepartureInput[]; nowIso: string; locale: Locale; windowMin?: number }

const cases = () => specCases<Args, DepartureAxis | null>(corpus, 'departureAxis')

const run = (a: Args): DepartureAxis | undefined =>
  departureAxis(a.rows, {
    now: Date.parse(a.nowIso),
    locale: a.locale,
    ...(a.windowMin === undefined ? {} : { windowMin: a.windowMin }),
  })

/** The corpus holds JSON `null` where the language has an absent value. */
const expected = (c: { expect: DepartureAxis | null }) => c.expect ?? undefined

describe('departures#departureAxis', () => {
  for (const c of cases()) {
    it(c.name, () => {
      expect(run(c.args)).toEqual(expected(c))
    })
  }

  // ── The properties, asserted across every row ────────────────────────────────────────────────
  //
  // Each of these is a claim a single golden can satisfy by accident, and each is something a rider
  // would be hurt by rather than merely surprised at. They are the same shape `home.test.ts` uses for
  // the sections, and they are the half of the suite a port should copy first.

  const axes = () =>
    cases()
      .map((c) => ({ name: c.name, axis: run(c.args), args: c.args }))
      .filter((r): r is { name: string; axis: DepartureAxis; args: Args } => r.axis !== undefined)

  it('fills the axis exactly — the last mark is 1000 and the first is 0', () => {
    for (const { name, axis } of axes()) {
      const first = axis.ticks[0]
      const last = axis.ticks[axis.ticks.length - 1]
      expect(first?.at, `${name}: the ruler does not start at the top`).toBe(0)
      // The one number every port's arithmetic has to close on. A layout that distributed the free
      // space wrong lands at 980 or 1020 and looks fine on screen — the axis just stops short of, or
      // runs past, its own last mark, which nothing but this would notice.
      expect(last?.at, `${name}: the ruler does not end at the bottom`).toBe(1000)
      expect(last?.minute, `${name}: the ruler does not mark its own end`).toBe(axis.windowMin)
    }
  })

  it('never places a bus above the origin or below the window', () => {
    for (const { name, axis } of axes())
      for (const token of axis.tokens) {
        expect(token.at, `${name}/${token.routeNo}: above the axis`).toBeGreaterThanOrEqual(0)
        expect(token.at, `${name}/${token.routeNo}: below the axis`).toBeLessThanOrEqual(1000)
      }
  })

  it('draws them soonest first, and a later bus is never drawn higher', () => {
    for (const { name, axis } of axes()) {
      const seconds = axis.tokens.map((t) => t.seconds)
      expect(
        [...seconds].sort((a, b) => a - b),
        `${name}: not soonest first`,
      ).toEqual(seconds)
      // The ordering claim the *position* makes, which is a different claim from the array's order and
      // the one a rider actually reads. A monotonic mapping is the whole basis for calling this an axis.
      const at = axis.tokens.map((t) => t.at)
      expect(
        [...at].sort((a, b) => a - b),
        `${name}: a later bus is drawn higher`,
      ).toEqual(at)
    }
  })

  it('gives every distinct instant room, so a clump stays legible', () => {
    for (const { name, axis } of axes()) {
      const instants = [...new Set(axis.tokens.filter((t) => t.seconds > 0).map((t) => t.seconds))]
      if (instants.length === 0) continue
      const slot = AXIS_PACKED / instants.length
      const positions = [...new Set(axis.tokens.map((t) => t.at))].sort((a, b) => a - b)
      for (let i = 1; i < positions.length; i++) {
        const gap = (positions[i] as number) - (positions[i - 1] as number)
        // The guarantee `AXIS_PACKED` exists to make, and the reason the axis is not linear: three
        // buses 65 seconds apart must not be drawn on top of each other. Rounding costs at most 1‰.
        expect(gap, `${name}: two buses are drawn ${gap}‰ apart`).toBeGreaterThanOrEqual(slot - 1)
      }
    }
  })

  it('hides nothing it was given that has somewhere to be', () => {
    for (const { name, axis, args } of axes()) {
      const placeable = args.rows.filter((r) => {
        if (r.arrivalIso === undefined) return false
        const sec = (Date.parse(r.arrivalIso) - Date.parse(args.nowIso)) / 1000
        return sec > -60 && sec <= (args.windowMin ?? 10) * 60
      })
      // The silent-filter check (ADR-008). A cap on the axis would be the most natural thing in the
      // world to add at a busy interchange and the least honest: the rider cannot tell a short axis
      // from a quiet place.
      expect(axis.tokens.length, `${name}: the axis dropped a placeable bus`).toBe(placeable.length)
    }
  })

  it('is absent, never short, below the floor', () => {
    for (const { name, axis } of axes())
      expect(axis.tokens.length, `${name}: an axis under the floor`).toBeGreaterThanOrEqual(
        AXIS_MIN_DEPARTURES,
      )
  })

  // ── Two branches a corpus row cannot reach ──────────────────────────────────────────────────

  it('is empty-handed rather than undefined-handed with no rows at all', () => {
    // Not a corpus row because it is not a rule about a place — no screen ever calls this with an empty
    // list, since a place with no routes has no Place screen. It is here so the arithmetic that divides
    // by a count is proven never to run rather than assumed not to.
    expect(departureAxis([], { now: Date.parse('2026-09-21T12:00:00+08:00'), locale: 'en' })).toBe(
      undefined,
    )
  })
})

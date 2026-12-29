import { describe, expect, it } from 'vitest'
import corpus from '../spec/ids.spec.json'
import {
  compareCodePoints,
  expandLegacyFavoriteKey,
  type FavoriteRouteKeyParts,
  formatFavoriteRouteKey,
  formatRouteId,
  formatStopId,
  migrateStopId,
  parseFavoriteRouteKey,
  parseRouteId,
  parseStopId,
  type RouteIdParts,
  type StopIdParts,
} from '../src/ids'
import type { Bound, OperatorId } from '../src/types'
import { specCases } from './corpus'

// The id grammar's corpus-driven suite (WP1-2, ADR-059), moved here from `apps/mobile/test/` and
// converted to the `@spec` harness at integration.
//
// It lived in the app only because `packages/core` had no test runner when WP1-2 landed, and its
// corpus lived in `packages/contract` as "the port-facing artefact". Both reasons dissolved once
// WP1-5 landed: `core` has a runner, and *every* corpus is port-facing — WP1-5's are equally meant
// for Swift and Kotlin, so that argument never distinguished them. Leaving it split had a real
// cost, not just an untidy one: `src/ids.ts` was covered by **neither** gate. It carried no `@spec`
// tag, so the rot check could not see it, and it was missing from the coverage `include` list, so
// the "100% branches on core" figure silently excluded the module that parses persisted rider
// state. Both are now closed.
//
// The ABNF stays at `packages/contract/src/ids/id-grammar.abnf` — that is a grammar specification,
// not test data.

const cases = <A, E>(group: string) => specCases<A, E>(corpus, group)

describe('ids#parseStopId', () => {
  for (const c of cases<{ id: string }, StopIdParts | null>('parseStopId')) {
    it(c.name, () => {
      expect(parseStopId(c.args.id)).toEqual(c.expect)
    })
  }
})

describe('ids#parseRouteId', () => {
  for (const c of cases<{ id: string }, RouteIdParts | null>('parseRouteId')) {
    it(c.name, () => {
      expect(parseRouteId(c.args.id)).toEqual(c.expect)
    })
  }
})

describe('ids#parseFavoriteRouteKey', () => {
  for (const c of cases<{ id: string }, FavoriteRouteKeyParts | null>('parseFavoriteRouteKey')) {
    it(c.name, () => {
      expect(parseFavoriteRouteKey(c.args.id)).toEqual(c.expect)
    })
  }
})

describe('ids#migrateStopId', () => {
  for (const c of cases<{ id: string }, string | null>('migrateStopId')) {
    it(c.name, () => {
      expect(migrateStopId(c.args.id)).toBe(c.expect)
    })
  }
})

describe('ids#expandLegacyFavoriteKey', () => {
  for (const c of cases<{ key: string }, string[] | null>('expandLegacyFavoriteKey')) {
    it(c.name, () => {
      expect(expandLegacyFavoriteKey(c.args.key)).toEqual(c.expect)
    })
  }
})

describe('ids: code-point order', () => {
  it('is digits, upper case, lower case, and equal only to itself', () => {
    expect(['b', 'B', 'a', '2', '10'].sort(compareCodePoints)).toEqual(['10', '2', 'B', 'a', 'b'])
    expect(compareCodePoints('KMB:A', 'KMB:A')).toBe(0)
  })
})

describe('ids#formatStopId', () => {
  for (const c of cases<{ operator: OperatorId; rawId: string }, string>('formatStopId')) {
    it(c.name, () => {
      expect(formatStopId(c.args.operator, c.args.rawId)).toBe(c.expect)
    })
  }
})

describe('ids#formatRouteId', () => {
  for (const c of cases<
    { operator: OperatorId; routeNo: string; bound: Bound; variant: string },
    string
  >('formatRouteId')) {
    it(c.name, () => {
      expect(formatRouteId(c.args.operator, c.args.routeNo, c.args.bound, c.args.variant)).toBe(
        c.expect,
      )
    })
  }
})

describe('ids#formatFavoriteRouteKey', () => {
  for (const c of cases<{ stopId: string; routeId: string }, string>('formatFavoriteRouteKey')) {
    it(c.name, () => {
      expect(formatFavoriteRouteKey(c.args.stopId, c.args.routeId)).toBe(c.expect)
    })
  }
})

// ── Properties over the corpus, not values in it ────────────────────────────────────────────
// These belong in the suite rather than the corpus because they quantify over every row. A port
// that satisfied each row individually could still fail them.

describe('ids: round-trip properties', () => {
  it('every parseable stop id re-formats to itself', () => {
    for (const c of cases<{ id: string }, StopIdParts | null>('parseStopId')) {
      if (!c.expect) continue
      expect(formatStopId(c.expect.operator, c.expect.rawId)).toBe(c.args.id)
    }
  })

  it('every parseable route id re-formats to itself', () => {
    for (const c of cases<{ id: string }, RouteIdParts | null>('parseRouteId')) {
      if (!c.expect) continue
      const { operator, routeNo, bound, variant } = c.expect
      expect(formatRouteId(operator, routeNo, bound, variant)).toBe(c.args.id)
    }
  })

  it('every parseable favourite key re-formats to itself', () => {
    for (const c of cases<{ id: string }, FavoriteRouteKeyParts | null>('parseFavoriteRouteKey')) {
      if (!c.expect) continue
      expect(formatFavoriteRouteKey(c.expect.stopId, c.expect.routeId)).toBe(c.args.id)
    }
  })
})

describe('ids: migration properties', () => {
  it('lands on an id of today’s form, and a second run changes nothing', () => {
    for (const c of cases<{ id: string }, string | null>('migrateStopId')) {
      const once = migrateStopId(c.args.id)
      if (once === null) continue
      expect(migrateStopId(once), c.name).toBe(once)
      if (once !== c.args.id) expect(parseStopId(once), c.name).not.toBeNull()
    }
  })

  it('expands to keys that are all readable', () => {
    for (const c of cases<{ key: string }, string[] | null>('expandLegacyFavoriteKey')) {
      for (const key of expandLegacyFavoriteKey(c.args.key) ?? [])
        expect(parseFavoriteRouteKey(key), `${c.name}: ${key}`).not.toBeNull()
    }
  })
})

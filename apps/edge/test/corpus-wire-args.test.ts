import {
  BoardPlaceSchema,
  EtaFailureSchema,
  EtaReportSchema,
  EtaSchema,
  NearbyStopSchema,
  RouteDetailSchema,
  RouteLiteSchema,
  SearchIndexSchema,
  ServerFrameSchema,
  StopDetailSchema,
  StopLiteSchema,
  WatchTargetSchema,
} from '@nextbus/contract'
import eta from '@nextbus/core/spec/eta.spec.json'
import favourites from '@nextbus/core/spec/favourites.spec.json'
import home from '@nextbus/core/spec/home.spec.json'
import live from '@nextbus/core/spec/live.spec.json'
import routeDetail from '@nextbus/core/spec/route-detail.spec.json'
import search from '@nextbus/core/spec/search.spec.json'
import stopCard from '@nextbus/core/spec/stop-card.spec.json'
import stopDetail from '@nextbus/core/spec/stop-detail.spec.json'
import watch from '@nextbus/core/spec/watch.spec.json'
import { describe, expect, it } from 'vitest'
import type { z } from 'zod'

// A port decodes the corpora's arguments with types generated from the contract, so a payload the
// schema refuses is a row that cannot run there. TypeScript never notices: core's own suite casts.
// Here and not in `packages/core`, whose gate refuses a runtime import of the contract even in a test.

interface Corpus {
  module: string
  groups: Record<string, { cases: Array<{ name: string; args: Record<string, unknown> }> }>
}

const etas = EtaSchema.array()
const failures = EtaFailureSchema.array()

// The readings `dedupeEtas` is given are its answer too, so their two clocks would be noise in every
// `expect`. Nothing in that rule reads them.
const etasWithoutClocks = EtaSchema.omit({ dataTimestamp: true, observedAt: true }).array()

/** Rows whose point is a payload this build's contract does not know. Each must really be refused. */
const DELIBERATELY_UNKNOWN = new Set([
  'live#applyLiveFrame/an-unknown-frame-type-is-ignored-not-fatal',
  'stop-detail#placeDetailView/an-operator-this-build-has-never-heard-of-still-heads-its-poles',
])

/** module → group → argument → the schema that argument has on the wire. */
const WIRE_ARGS: Array<[unknown, string, Record<string, z.ZodType>]> = [
  [eta, 'dedupeEtas', { etas: etasWithoutClocks }],
  [eta, 'newestNearbyBoard', { stops: NearbyStopSchema.array() }],
  [eta, 'newestPlaceBoard', { places: StopDetailSchema.array() }],
  [favourites, 'favouritesView', { places: StopDetailSchema.array() }],
  [favourites, 'savedRows', { routes: StopDetailSchema.shape.routes }],
  [home, 'homeView', { places: StopDetailSchema.array(), nearby: BoardPlaceSchema.array() }],
  [stopDetail, 'placeDetailView', { detail: StopDetailSchema }],
  [routeDetail, 'routeDetailView', { detail: RouteDetailSchema }],
  [routeDetail, 'routeFactSheet', { detail: RouteDetailSchema }],
  [routeDetail, 'routeStopBoard', { report: EtaReportSchema }],
  [routeDetail, 'routeStopEta', { report: EtaReportSchema }],
  [watch, 'watchView', { report: EtaReportSchema }],
  [live, 'sameReading', { a: EtaSchema, b: EtaSchema }],
  [live, 'diffEtas', { prev: etas, next: etas }],
  [live, 'retainFailedPoles', { prev: etas, next: etas }],
  [live, 'applyLiveFrame', { frame: ServerFrameSchema }],
  [live, 'acceptTargets', { targets: WatchTargetSchema.array() }],
  [live, 'liveShardFor', { targets: WatchTargetSchema.array() }],
  [live, 'liveTargetsKey', { targets: WatchTargetSchema.array() }],
  [live, 'applyLiveEtasToStopDetail', { detail: StopDetailSchema, etas, failed: failures }],
  [live, 'applyLiveEtasToNearby', { stops: NearbyStopSchema.array(), etas, failed: failures }],
  [live, 'applyLiveEtasToRouteDetail', { detail: RouteDetailSchema, etas, failed: failures }],
  [live, 'narrowEtasToRoutes', { etas }],
  [live, 'sameFailures', { a: failures, b: failures }],
  [live, 'unionFailures', { lists: failures.array() }],
  [stopCard, 'nearbyView', { stops: NearbyStopSchema.array() }],
  [search, 'searchRoutes', { routes: RouteLiteSchema.array() }],
  [search, 'searchStops', { stops: StopLiteSchema.array() }],
  [search, 'searchView', { index: SearchIndexSchema }],
]

for (const [corpus, group, schemas] of WIRE_ARGS) {
  const { module, groups } = corpus as Corpus
  const id = `${module}#${group}`
  describe(`${id}: arguments match the wire contract`, () => {
    for (const c of groups[group]?.cases ?? []) {
      it(c.name, () => {
        // `null` is the corpus's absent argument.
        const given = Object.entries(schemas).filter(([arg]) => c.args[arg] != null)
        if (DELIBERATELY_UNKNOWN.has(`${id}/${c.name}`)) {
          expect(given.some(([arg, schema]) => !schema.safeParse(c.args[arg]).success)).toBe(true)
          return
        }
        // Compared with the input because a parse drops keys the contract does not declare.
        for (const [arg, schema] of given) {
          expect(schema.parse(c.args[arg]), arg).toEqual(c.args[arg])
        }
      })
    }
  })
}

import { dedupeRoutes, etaLineKey } from '@nextbus/core'
import { afterEach, beforeEach, expect, it } from 'vitest'
import type { DatasetSource } from '../src/dataset'
import { resetEtaCache } from '../src/eta-cache'
import { routeEtasBatch, stopDetail, stopEtas } from '../src/stop-route'

// Two minibus routes with one number and one direction at one pole, going opposite ways. The real pair,
// at a real pole. Keyed on the number, one of them used to vanish from every answer.

const POLE = 'GMB:20012871'
const STANLEY = 'GMB:52:outbound:2005220'
const ABERDEEN = 'GMB:52:outbound:2005286'
const text = (en: string, tc: string) => ({ en, 'zh-Hant': tc, 'zh-Hans': tc })

const route = (id: string, operatorRouteId: string, destination: ReturnType<typeof text>) => ({
  id,
  operator: 'GMB',
  routeNo: '52',
  bound: 'outbound',
  serviceType: '1',
  operatorRouteId,
  origin: text('Somewhere', '某處'),
  destination,
})
const pole = {
  id: POLE,
  operator: 'GMB',
  stopId: '20012871',
  name: text('Wong Chuk Hang Road', '黃竹坑道'),
  lat: 22.247,
  lng: 114.174,
}
const routes = [
  { stopId: POLE, route: route(STANLEY, '2005220', text('Stanley Prison', '赤柱監獄')) },
  { stopId: POLE, route: route(ABERDEEN, '2005286', text('Aberdeen', '香港仔')) },
]
const dataset = {
  origin: 'inline',
  buildHash: null,
  place: async () => ({
    ...pole,
    poleIds: [POLE],
    members: [pole],
    routes,
    routeCount: 2,
    gmbLive: { '2005220:outbound': STANLEY, '2005286:outbound': ABERDEEN },
  }),
  route: async (id: string) => ({
    route: routes.find((r) => r.route.id === id)?.route,
    stops: [{ ...pole, seq: 1 }],
  }),
  cells: async () => [],
  searchIndex: async () => ({ routes: [], stops: [] }),
  holidays: async () => [],
} as unknown as DatasetSource

const board = (route_id: number, timestamp: string) => ({
  route_id,
  route_seq: 1,
  stop_seq: 3,
  enabled: true,
  eta: [{ eta_seq: 1, diff: 5, timestamp, remarks_en: null, remarks_tc: null, remarks_sc: null }],
})
const realFetch = globalThis.fetch
beforeEach(() => {
  resetEtaCache()
  globalThis.fetch = (async () =>
    Response.json({
      type: 'ETA-Stop',
      version: '1.0',
      generated_timestamp: '2026-12-29T17:00:00.000+08:00',
      data: [
        board(2005220, '2026-12-29T17:11:00.000+08:00'),
        board(2005286, '2026-12-29T17:04:00.000+08:00'),
      ],
    })) as typeof fetch
})
afterEach(() => {
  globalThis.fetch = realFetch
})

it('publishes both routes, each with its own destination', async () => {
  const { etas } = await stopEtas(dataset, POLE)
  expect(etas.map((e) => [e.routeId, e.destination?.en])).toEqual([
    [ABERDEEN, 'Aberdeen'],
    [STANLEY, 'Stanley Prison'],
  ])
  expect(new Set(etas.map(etaLineKey)).size).toBe(2)
})

it('gives the stop screen a row and a time for each', async () => {
  const detail = await stopDetail(dataset, POLE)
  const rows = dedupeRoutes(detail.routes, detail.members)
  expect(rows.map((r) => [r.route.id, r.eta?.arrivals[0]?.slice(11, 16)])).toEqual([
    [STANLEY, '17:11'],
    [ABERDEEN, '17:04'],
  ])
})

it('still answers for the later route when its own screen asks', async () => {
  // The collapse ran before the narrowing, so this stop read as "no bus" on Stanley's route screen.
  const { reports } = await routeEtasBatch(dataset, STANLEY)
  expect(reports[0]?.etas.map((e) => e.routeId)).toEqual([STANLEY])
})

import {
  fetchConsolidatedIndex,
  type PlaceDoc,
  placeDocFor,
  type StaticIndex,
} from '@nextbus/data-normalize'
import { afterEach, beforeEach, describe, expect, it } from 'vitest'
import { resetEtaCache } from '../src/eta-cache'
import { stopArrivals } from '../src/stop-route'

// Citybus flips a loop from "O" to "I" halfway round and counts its stops straight on. Route 85 here is
// one outbound loop (T A B C T) beside a real inbound 85 (D C E), as it is in the live data.

const T0 = '2026-12-29T12:00:00+08:00'
const at = (hhmm: string) => `2026-12-29T${hhmm}:00+08:00`
const POLES = ['T', 'A', 'B', 'C', 'D', 'E']
const realFetch = globalThis.fetch

const route = (bound: string, stops: string[], dest: string) => ({
  co: ['ctb'],
  route: '85',
  serviceType: '1',
  bound: { ctb: bound },
  orig: { en: 'START', zh: '起點' },
  dest: { en: dest, zh: dest },
  stops: { ctb: stops },
  fares: stops.map(() => '6.7'),
})

const dataset = {
  routeList: {
    loop: route('O', ['T', 'A', 'B', 'C', 'T'], 'LOOP'),
    back: route('I', ['D', 'C', 'E'], 'BACK'),
  },
  stopList: Object.fromEntries(
    POLES.map((id, i) => [
      id,
      { location: { lat: 22.3 + i / 100, lng: 114.1 }, name: { en: `STOP ${id}`, zh: `站${id}` } },
    ]),
  ),
}

type Row = { dir: string; seq: number; eta: string | null; rmk?: string }
let board: Row[] = []
let index: StaticIndex

beforeEach(async () => {
  resetEtaCache()
  globalThis.fetch = (async (input: RequestInfo | URL) => {
    const url = String(input)
    if (url.includes('hkbus')) return Response.json(dataset)
    return Response.json({
      generated_timestamp: T0,
      data: board.map(({ dir, seq, eta, rmk = '' }, i) => ({
        co: 'CTB',
        route: '85',
        dir,
        seq,
        dest_en: '',
        dest_tc: '',
        dest_sc: '',
        eta,
        eta_seq: i + 1,
        rmk_en: rmk,
        rmk_tc: rmk,
        rmk_sc: rmk,
        data_timestamp: T0,
      })),
    })
  }) as typeof fetch
  index = await fetchConsolidatedIndex()
})

afterEach(() => {
  globalThis.fetch = realFetch
})

async function arrivalsAt(pole: string, rows: Row[]) {
  board = rows
  const { etas } = await stopArrivals(placeDocFor(index, `CTB:${pole}`) as PlaceDoc)
  return etas.map((e) => [e.routeId, e.destination?.en, e.arrivals.map((a) => a.slice(11, 16))])
}

describe('a Citybus loop on a stop board', () => {
  it('files the far half under the loop, and the real inbound bus under its own route', async () => {
    expect(
      await arrivalsAt('C', [
        { dir: 'I', seq: 4, eta: at('12:05') },
        { dir: 'I', seq: 2, eta: at('12:09') },
      ]),
    ).toEqual([
      ['CTB:85:outbound:1', 'LOOP', ['12:05']],
      ['CTB:85:inbound:1', 'BACK', ['12:09']],
    ])
  })

  it('reads the two calls at a terminus as one line', async () => {
    expect(
      await arrivalsAt('T', [
        { dir: 'I', seq: 5, eta: at('12:08') },
        { dir: 'O', seq: 1, eta: at('12:03') },
      ]),
    ).toEqual([['CTB:85:outbound:1', 'LOOP', ['12:03', '12:08']]])
  })
})

it("takes a reading's remark from the bus that is coming, not from an empty slot", async () => {
  board = [
    { dir: 'O', seq: 2, eta: null, rmk: 'KMB Cycle' },
    { dir: 'O', seq: 2, eta: at('12:05') },
  ]
  const { etas } = await stopArrivals(placeDocFor(index, 'CTB:A') as PlaceDoc)
  expect(etas.map((e) => e.remark)).toEqual([undefined])
})

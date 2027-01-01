import { fetchConsolidatedIndex, routeDocFor } from '@nextbus/data-normalize'
import { describe, expect, it } from 'vitest'

// The feed lists some routes twice under one number, direction and service type (`settleRepeats`).

const ALL = ['1', '1', '1', '1', '1', '1', '1']
const WEEK = ['0', '1', '1', '1', '1', '1', '0']

interface Listing {
  co?: 'kmb' | 'ctb'
  bound?: string
  stops: string[]
  gtfsId?: string
  runs?: 'ALL' | 'WEEK'
}

async function indexOf(...listings: Listing[]) {
  const ids = [...new Set(listings.flatMap((l) => l.stops))]
  const data = {
    serviceDayMap: { ALL, WEEK },
    stopList: Object.fromEntries(
      ids.map((id, i) => [
        id,
        { location: { lat: 22.3 + i / 100, lng: 114.1 }, name: { en: id, zh: id } },
      ]),
    ),
    routeList: Object.fromEntries(
      listings.map(({ co = 'ctb', bound = 'O', stops, gtfsId, runs }, i) => [
        `r${i}`,
        {
          co: [co],
          route: '11',
          serviceType: '1',
          bound: { [co]: bound },
          orig: { en: stops[0] },
          dest: { en: stops.at(-1) },
          stops: { [co]: stops },
          gtfsId: gtfsId ?? null,
          freq: runs ? { [runs]: { '0600': ['2300', '600'] } } : {},
        },
      ]),
    ),
  }
  return fetchConsolidatedIndex(async () => new Response(JSON.stringify(data)))
}

describe('a route the feed lists twice', () => {
  it('drops the copy with no timetable, wherever it comes in the feed', async () => {
    const known = { stops: ['A', 'B'], gtfsId: '1673', runs: 'ALL' } satisfies Listing
    const bare = { stops: ['A', 'B', 'C'] }
    const orders: Listing[][] = [
      [known, bare],
      [bare, known],
    ]
    for (const listings of orders) {
      const index = await indexOf(...listings)
      expect([...index.routeMeta.keys()]).toEqual(['CTB:11:outbound:1'])
      expect(index.routeMeta.get('CTB:11:outbound:1')?.service?.hours).toBeDefined()
      expect(index.stopToRoutes.has('CTB:C')).toBe(false)
    }
  })

  it('keeps both versions Citybus runs, and the plain id is the one on more days', async () => {
    const index = await indexOf(
      { stops: ['A', 'B', 'C', 'D'], bound: 'OI', gtfsId: '1775', runs: 'WEEK' },
      { stops: ['A', 'B', 'E'], gtfsId: '1776', runs: 'ALL' },
      { stops: ['E', 'A'], bound: 'I', gtfsId: '1777', runs: 'ALL' },
    )
    const stopsOf = (id: string) => index.routeToStops.get(id)?.map((s) => s.stopId)
    expect(stopsOf('CTB:11:outbound:1')).toEqual(['CTB:A', 'CTB:B', 'CTB:E'])
    expect(stopsOf('CTB:11:outbound:1-1775')).toEqual(['CTB:A', 'CTB:B', 'CTB:C', 'CTB:D'])
    // A stop names only routes whose own page calls there, the usual version first.
    expect(index.stopToRoutes.get('CTB:C')?.map((r) => r.id)).toEqual(['CTB:11:outbound:1-1775'])
    expect(index.stopToRoutes.get('CTB:B')?.map((r) => r.id)).toEqual([
      'CTB:11:outbound:1',
      'CTB:11:outbound:1-1775',
    ])
    // And the way back leads to the usual version.
    expect(routeDocFor(index, 'CTB:11:inbound:1')?.reverse?.id).toBe('CTB:11:outbound:1')
  })

  it('takes the longer of two that run on the same days', async () => {
    const index = await indexOf(
      { stops: ['A', 'B'], gtfsId: '1', runs: 'ALL' },
      { stops: ['A', 'B', 'C'], gtfsId: '2', runs: 'ALL' },
    )
    expect(index.routeToStops.get('CTB:11:outbound:1')).toHaveLength(3)
  })

  it('keeps one for KMB, whose live feed knows one', async () => {
    const index = await indexOf(
      { co: 'kmb', stops: ['A', 'B'], gtfsId: '1', runs: 'ALL' },
      { co: 'kmb', stops: ['A', 'B', 'C'], gtfsId: '2', runs: 'ALL' },
    )
    expect([...index.routeMeta.keys()]).toEqual(['KMB:11:outbound:1'])
    expect(index.routeToStops.get('KMB:11:outbound:1')).toHaveLength(2)
  })
})

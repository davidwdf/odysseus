import { fetchConsolidatedIndex } from '@nextbus/data-normalize'
import { describe, expect, it } from 'vitest'

// When a route sets off, by day (`RouteServiceSummary.runs`), from the feed's frequency table: service id,
// then "HHMM" start, then `[end, headway]`, or null for a single departure.

type Freq = Record<string, Record<string, [string, string] | null>>

const DAYS = {
  WEEK: ['0', '1', '1', '1', '1', '1', '0'],
  SAT: ['0', '0', '0', '0', '0', '0', '1'],
  SUN: ['1', '0', '0', '0', '0', '0', '0'],
  ALL: ['1', '1', '1', '1', '1', '1', '1'],
}

async function indexWith(freq: Freq) {
  const data = {
    holidays: ['20270101'],
    serviceDayMap: DAYS,
    stopList: {
      A: { location: { lat: 22.3, lng: 114.1 }, name: { en: 'A', zh: 'A' } },
      B: { location: { lat: 22.4, lng: 114.1 }, name: { en: 'B', zh: 'B' } },
    },
    routeList: {
      r: {
        co: ['kmb'],
        route: '1',
        serviceType: '1',
        bound: { kmb: 'O' },
        orig: {},
        dest: {},
        stops: { kmb: ['A', 'B'] },
        freq,
      },
    },
  }
  return fetchConsolidatedIndex(async () => new Response(JSON.stringify(data)))
}

const serviceOf = async (freq: Freq) => [...(await indexWith(freq)).routeMeta.values()][0]?.service

describe('when a route sets off', () => {
  it('puts days with the same hours together, whatever service id they came under', async () => {
    const band = { '0600': ['2300', '600'] as [string, string] }
    const service = await serviceOf({ WEEK: band, SAT: band, SUN: { '0700': ['2200', '900'] } })
    expect(service?.runs).toEqual([
      { days: '0111111', from: 360, to: 1380 },
      { days: '1000000', from: 420, to: 1320 },
    ])
  })

  it('carries an end past midnight into the next day', async () => {
    const service = await serviceOf({ ALL: { '2350': ['0230', '1800'] } })
    expect(service?.runs).toEqual([{ days: '1111111', from: 1430, to: 1590 }])
  })

  it('splits only where nothing leaves for more than two hours', async () => {
    const service = await serviceOf({
      ALL: { '0700': ['0800', '600'], '1000': ['1030', '600'], '1700': ['1900', '600'] },
    })
    expect(service?.runs).toEqual([
      { days: '1111111', from: 420, to: 630 },
      { days: '1111111', from: 1020, to: 1140 },
    ])
  })

  it('keeps single departures, which used to be dropped', async () => {
    const service = await serviceOf({ WEEK: { '0715': null, '0745': null } })
    expect(service?.runs).toEqual([{ days: '0111110', from: 435, to: 465 }])
    expect(service?.hours).toEqual({ start: '07:15', end: '07:45' })
    expect(service?.headway).toBeUndefined()
    expect(service?.patterns?.[0]?.bands.map((b) => [b.start, b.end])).toEqual([
      ['07:15', '07:15'],
      ['07:45', '07:45'],
    ])
  })

  it('ends a day after midnight, however the feed writes it', async () => {
    // Minibuses write midnight as "0000", and list the buses after it at the top of the day.
    const service = await serviceOf({
      ALL: { '0000': ['0115', '900'], '0530': ['2030', '240'], '2030': ['0000', '300'] },
    })
    expect(service?.hours).toEqual({ start: '05:30', end: '01:15' })
    const [day] = service?.patterns ?? []
    expect([day?.first, day?.last]).toEqual(['05:30', '01:15'])
    expect(day?.bands.map((b) => [b.start, b.end])).toEqual([
      ['05:30', '20:30'],
      ['20:30', '00:00'],
      ['00:00', '01:15'],
    ])
  })

  it('reads the public holidays as dates', async () => {
    expect((await indexWith({})).holidays).toEqual(['2027-01-01'])
  })
})

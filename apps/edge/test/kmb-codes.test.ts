import { fetchConsolidatedIndex } from '@nextbus/data-normalize'
import { describe, expect, it } from 'vitest'

// KMB stopped sending the code on each stop's flag in November 2026. The names get it back from a table.

const stop = (lat: number, en: string, zh: string) => ({
  location: { lat, lng: 114.198 },
  name: { en, zh },
})
const DATA = {
  routeList: {
    a: {
      co: ['kmb'],
      route: '284',
      serviceType: '1',
      bound: { kmb: 'O' },
      orig: { en: 'A', zh: 'A' },
      dest: { en: 'B', zh: 'B' },
      stops: { kmb: ['4039C75BB85BF238', '179D40F1BB78ACDC', 'FFFFFFFFFFFFFFFF'] },
      fares: null,
      freq: null,
    },
  },
  stopList: {
    '4039C75BB85BF238': stop(22.3847, 'BELAIR GARDEN', '富豪花園'),
    '179D40F1BB78ACDC': stop(22.39, 'BELAIR GARDEN (ST999)', '富豪花園 (ST999)'),
    FFFFFFFFFFFFFFFF: stop(22.4, 'SOMEWHERE NEW', '新站'),
  },
}

describe('KMB stop codes', () => {
  it('puts back a known code, in every language, and leaves any other name alone', async () => {
    const index = await fetchConsolidatedIndex(async () => new Response(JSON.stringify(DATA)))
    const name = (id: string) => index.stops.find((s) => s.stopId === id)?.name
    expect(name('4039C75BB85BF238')).toEqual({
      en: 'BELAIR GARDEN (ST513)',
      'zh-Hant': '富豪花園 (ST513)',
      'zh-Hans': '富豪花園 (ST513)',
    })
    expect(name('179D40F1BB78ACDC')?.en).toBe('BELAIR GARDEN (ST999)')
    expect(name('FFFFFFFFFFFFFFFF')?.en).toBe('SOMEWHERE NEW')
  })
})

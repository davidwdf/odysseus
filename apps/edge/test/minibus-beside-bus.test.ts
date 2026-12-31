import { fetchConsolidatedIndex, type StaticIndex } from '@nextbus/data-normalize'
import { describe, expect, it } from 'vitest'
import { buildSearchIndex } from '../src/search-index'

// Minibus stands join the bus place at their own kerb (docs/02, "Stop merging"). Names and positions
// at Belair Garden are the published ones; the other places are cut down to the one thing they test.

interface Pole {
  co: 'kmb' | 'ctb' | 'gmb'
  id: string
  en: string
  zh: string
  lat: number
  lng: number
  /** Direction of travel, degrees. Several for a stand whose routes pull different ways. */
  travel: number[]
}

const M_LAT = 111_195
const M_LNG = M_LAT * Math.cos((22.38 * Math.PI) / 180)

/** A pole `east`/`north` metres from a fixed point, for the cases that are about distance. */
const at = (east: number, north: number) => ({
  lat: 22.38 + north / M_LAT,
  lng: 114.2 + east / M_LNG,
})

/** One route per pole and direction, running straight through it from 500 m before to 500 m after. */
async function indexOf(poles: Pole[]): Promise<StaticIndex> {
  const stopList: Record<string, unknown> = {}
  const routeList: Record<string, unknown> = {}
  for (const p of poles) {
    stopList[p.id] = { location: { lat: p.lat, lng: p.lng }, name: { en: p.en, zh: p.zh } }
    p.travel.forEach((deg, i) => {
      const rad = (deg * Math.PI) / 180
      const ends = [-500, 500].map((m) => {
        const id = `${p.id}-${i}-${m}`
        stopList[id] = {
          location: {
            lat: p.lat + (m * Math.cos(rad)) / M_LAT,
            lng: p.lng + (m * Math.sin(rad)) / M_LNG,
          },
          name: { en: `END ${id}`, zh: `終點 ${id}` },
        }
        return id
      })
      const route = `${p.id}${i}`
      routeList[route] = {
        co: [p.co],
        route,
        serviceType: '1',
        bound: { [p.co]: 'O' },
        orig: { en: 'A', zh: '甲' },
        dest: { en: 'B', zh: '乙' },
        stops: { [p.co]: [ends[0], p.id, ends[1]] },
        ...(p.co === 'gmb' ? { gtfsId: route } : {}),
      }
    })
  }
  return fetchConsolidatedIndex(
    (async () => new Response(JSON.stringify({ routeList, stopList }))) as typeof fetch,
  )
}

/** The poles grouped with this one, itself included; just itself when it stands alone. */
const beside = (index: StaticIndex, id: string) => index.placeByStopId.get(id)?.poleIds ?? [id]

const bus = (id: string, en: string, zh: string, where: { lat: number; lng: number }): Pole => ({
  co: 'kmb',
  id,
  en,
  zh,
  ...where,
  travel: [0],
})
const minibus = (
  id: string,
  en: string,
  zh: string,
  where: { lat: number; lng: number },
): Pole => ({
  ...bus(id, en, zh, where),
  co: 'gmb',
})

const PARK = bus('PARK', 'CITY PARK (AB123)', '城市公園 (AB123)', at(0, 0))

describe('a minibus stand beside a bus stop', () => {
  const belair: Pole[] = [
    {
      co: 'ctb',
      id: '001965',
      en: 'Belair Garden, Tai Chung Kiu Road',
      zh: '富豪花園, 大涌橋路',
      lat: 22.38482,
      lng: 114.19821,
      travel: [225],
    },
    {
      co: 'kmb',
      id: 'SW',
      en: 'BELAIR GARDEN',
      zh: '富豪花園',
      lat: 22.38471,
      lng: 114.19817,
      travel: [225],
    },
    {
      co: 'kmb',
      id: 'NE',
      en: 'BELAIR GARDEN',
      zh: '富豪花園',
      lat: 22.38506,
      lng: 114.19813,
      travel: [54],
    },
    {
      co: 'gmb',
      id: '20001553',
      en: 'Tai Chung Kiu Road, outside Belair Gardens',
      zh: '大涌橋路, 富豪花園外',
      lat: 22.38497,
      lng: 114.19844,
      travel: [226],
    },
    {
      co: 'gmb',
      id: '20001557',
      en: 'Tai Chung Kiu Road, opposite Belair Gardens',
      zh: '大涌橋路, 富豪花園對面',
      lat: 22.38507,
      lng: 114.19813,
      travel: [54],
    },
  ]

  it('joins the stops on its own side of the road, not the opposite kerb', async () => {
    const index = await indexOf(belair)
    expect(beside(index, 'GMB:20001553')).toEqual(['CTB:001965', 'GMB:20001553', 'KMB:SW'])
    expect(beside(index, 'GMB:20001557')).toEqual(['GMB:20001557', 'KMB:NE'])
  })

  it('takes the bus name, in the place and in search', async () => {
    const index = await indexOf(belair)
    const place = index.placeByStopId.get('GMB:20001553')
    expect(place?.name.en).toBe('Belair Garden, Tai Chung Kiu Road')
    const hit = (await buildSearchIndex(index)).stops.find((s) => s.id === place?.id)
    expect(hit?.name.en).toBe('Belair Garden, Tai Chung Kiu Road')
    expect(hit?.operators).toEqual(['CTB', 'GMB', 'KMB'])
    const others = hit?.otherNames?.map((n) => n.en) ?? []
    expect(others.some((n) => n.startsWith('Tai Chung Kiu Road, '))).toBe(true)
    expect(others).not.toContain(hit?.name.en)
  })

  it('keeps the minibus name when the bus name is only a road', async () => {
    const index = await indexOf([
      bus('ROAD', 'LUNG MA ROAD', '龍馬路', at(0, 0)),
      minibus('1', 'Lung Ma Road, near One Queens Hill', '龍馬路, 近皇后山一號', at(0, 10)),
    ])
    expect(index.placeByStopId.get('GMB:1')?.name.en).toBe('Lung Ma Road, near One Queens Hill')
  })

  it('matches on Chinese alone', async () => {
    const stand = minibus('1', 'Main Road, near Town Gardens', '大路, 近城市公園', at(0, 10))
    expect(beside(await indexOf([PARK, stand]), 'GMB:1')).toEqual(['GMB:1', 'KMB:PARK'])
  })
})

describe('a minibus stand stays apart', () => {
  const stand = (north: number, east = 0) =>
    minibus('1', 'Main Road, near City Park', '大路, 近城市公園', at(east, north))
  const alone = async (poles: Pole[]) =>
    expect(beside(await indexOf(poles), 'GMB:1')).toEqual(['GMB:1'])

  it('when only the road is shared', async () => {
    await alone([
      bus('X', 'TOWN HALL, MAIN ROAD', '大會堂, 大路', at(0, 0)),
      minibus('1', 'High Street, near Main Road', '高街, 近大路', at(0, 5)),
    ])
  })

  it('across the direction of travel, though near and going the same way', async () => {
    expect(beside(await indexOf([PARK, stand(20, 5)]), 'GMB:1')).toHaveLength(2)
    await alone([PARK, stand(0, 14)])
  })

  it('when its routes pull different ways, so its direction means nothing', async () => {
    await alone([PARK, { ...stand(5), travel: [0, 10, 170] }])
  })

  it('when both names give a road and the roads differ', async () => {
    await alone([
      bus('PARK', 'City Park, High Street', '城市公園, 高街', at(0, 0)),
      minibus('1', 'Main Road, near City Park', '大路, 近城市公園', at(0, 5)),
    ])
  })
})

describe('what a minibus stand may not do to the places around it', () => {
  it('puts "outside X" and "opposite X" in different places', async () => {
    const index = await indexOf([
      PARK,
      minibus('1', 'Main Road, outside City Park', '大路, 城市公園外', at(0, 5)),
      minibus('2', '12 Main Road, opposite City Park', '大路12號, 城市公園對面', at(0, -8)),
    ])
    expect(beside(index, 'GMB:1')).toEqual(['GMB:1', 'KMB:PARK'])
    expect(beside(index, 'GMB:2')).toEqual(['GMB:2'])
  })

  it('never joins two bus stops to each other', async () => {
    const index = await indexOf([
      PARK,
      bus('HALL', 'TOWN HALL', '大會堂', at(0, 20)),
      minibus('1', 'City Park, outside Town Hall', '城市公園, 大會堂外', at(0, 8)),
    ])
    expect(beside(index, 'GMB:1')).toEqual(['GMB:1', 'KMB:PARK'])
    expect(beside(index, 'KMB:HALL')).toEqual(['KMB:HALL'])
  })
})

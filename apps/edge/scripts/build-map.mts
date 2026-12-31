/**
 * Build the Android app's own map, `map.db` (docs/12-android.md).
 *
 *   pnpm map:build
 *
 * The ground (water, green, roads, rails, buildings) is OpenStreetMap's, from Protomaps' daily build.
 * The words are the Government's: street names from the Transport Department's road network and place
 * names from the Lands Department, official in English and Chinese. So are the footbridges and subways.
 * Shapes carry no colour: the app paints them from its own colour scheme.
 */
import { mkdirSync, renameSync, rmSync, statSync } from 'node:fs'
import { dirname, join } from 'node:path'
import { DatabaseSync } from 'node:sqlite'
import { fileURLToPath } from 'node:url'
import { deflateRawSync } from 'node:zlib'
import { VectorTile } from '@mapbox/vector-tile'
import { PbfReader } from 'pbf'
import { PMTiles } from 'pmtiles'

/** Bump on any change to the tables or the tile format; `MapStore` refuses any other. */
const SCHEMA_VERSION = 1
const OUT = join(
  dirname(fileURLToPath(import.meta.url)),
  '../../android/app/src/main/assets/map.db',
)
/** Everywhere a route goes: west, south, east, north. */
const HONG_KONG = [113.81, 22.13, 114.45, 22.57] as const
/** The zooms kept. The app draws those between from the one below. */
const LEVELS = [10, 12, 14, 15] as const
const GRID = 4096

type Point = [number, number]

// ── The tile format ──────────────────────────────────────────────────────────────────────────────
// Deflated. For each shape: its kind (one byte), how many parts, and for each part how many points and
// then their steps from the last point drawn, on a 4096 grid, as zigzag varints. MapStore.kt reads it.

/** In the order they are painted. `KIND` in MapStore.kt is the same list. */
const KINDS = [
  'green',
  'water',
  'pier',
  'stream',
  'runway',
  'building',
  'subwayWalk',
  'roadTunnel',
  'railTunnel',
  'path',
  'minor',
  'major',
  'highway',
  'rail',
  'minorBridge',
  'majorBridge',
  'highwayBridge',
  'railBridge',
  'footbridge',
] as const
type Kind = (typeof KINDS)[number]

class Shapes {
  private readonly byKind = new Map<Kind, Point[][][]>()

  add(kind: Kind, parts: Point[][]) {
    const all = this.byKind.get(kind)
    if (all) all.push(parts)
    else this.byKind.set(kind, [parts])
  }

  bytes(): Buffer {
    const out: number[] = []
    const varint = (n: number) => {
      let v = n
      while (v > 127) {
        out.push((v & 127) | 128)
        v >>>= 7
      }
      out.push(v)
    }
    const step = (n: number) => varint(n < 0 ? -n * 2 - 1 : n * 2)
    for (const [i, kind] of KINDS.entries()) {
      for (const parts of this.byKind.get(kind) ?? []) {
        out.push(i)
        varint(parts.length)
        let [x, y] = [0, 0]
        for (const part of parts) {
          varint(part.length)
          for (const [px, py] of part) {
            step(px - x)
            step(py - y)
            ;[x, y] = [px, py]
          }
        }
      }
    }
    return deflateRawSync(Buffer.from(out), { level: 9 })
  }
}

// ── Geometry ─────────────────────────────────────────────────────────────────────────────────────

/** A place as fractions of the whole Mercator square. */
const world = ([lng, lat]: Point): Point => [
  (lng + 180) / 360,
  (1 - Math.asinh(Math.tan((lat * Math.PI) / 180)) / Math.PI) / 2,
]

const area = (ring: Point[]) =>
  Math.abs(
    ring.reduce((sum, [x, y], i) => {
      const [nx, ny] = ring[(i + 1) % ring.length] as Point
      return sum + x * ny - nx * y
    }, 0) / 2,
  )

const length = (line: Point[]) =>
  line.reduce((sum, [x, y], i) => {
    const [px, py] = line[Math.max(0, i - 1)] as Point
    return sum + Math.hypot(x - px, y - py)
  }, 0)

/** Douglas–Peucker. */
function simplify(line: Point[], tolerance: number): Point[] {
  if (line.length < 3) return line
  const [ax, ay] = line[0] as Point
  const [bx, by] = line.at(-1) as Point
  const span = Math.hypot(bx - ax, by - ay)
  let far = 0
  let at = 0
  for (let i = 1; i < line.length - 1; i++) {
    const [x, y] = line[i] as Point
    const off =
      span === 0
        ? Math.hypot(x - ax, y - ay)
        : Math.abs((bx - ax) * (ay - y) - (ax - x) * (by - ay)) / span
    if (off > far) {
      far = off
      at = i
    }
  }
  if (far <= tolerance) return [line[0] as Point, line.at(-1) as Point]
  return [
    ...simplify(line.slice(0, at + 1), tolerance).slice(0, -1),
    ...simplify(line.slice(at), tolerance),
  ]
}

/** The tiles a line touches, with the part near each. Whole segments are kept: the app clips. */
function* perTile(line: Point[], z: number): Generator<[key: string, part: Point[]]> {
  const n = 2 ** z
  const pieces = new Map<string, Point[][]>()
  const pad = 0.02
  for (let i = 1; i < line.length; i++) {
    const a = line[i - 1] as Point
    const b = line[i] as Point
    for (
      let x = Math.floor(Math.min(a[0], b[0]) * n - pad);
      x <= Math.floor(Math.max(a[0], b[0]) * n + pad);
      x++
    )
      for (
        let y = Math.floor(Math.min(a[1], b[1]) * n - pad);
        y <= Math.floor(Math.max(a[1], b[1]) * n + pad);
        y++
      ) {
        const at = (p: Point): Point => [
          Math.round((p[0] * n - x) * GRID),
          Math.round((p[1] * n - y) * GRID),
        ]
        const key = `${x}/${y}`
        const held = pieces.get(key) ?? []
        pieces.set(key, held)
        const last = held.at(-1)?.at(-1)
        const [from, to] = [at(a), at(b)]
        if (last && last[0] === from[0] && last[1] === from[1]) (held.at(-1) as Point[]).push(to)
        else held.push([from, to])
      }
  }
  for (const [key, parts] of pieces) for (const part of parts) yield [key, part]
}

/** Both servers drop a connection now and then in the middle of a long read. */
async function ask<T>(url: string, read: (r: Response) => Promise<T>, init?: RequestInit) {
  for (let tries = 1; ; tries++) {
    try {
      const answer = await fetch(url, { ...init, signal: AbortSignal.timeout(60_000) })
      if (!answer.ok) throw new Error(`HTTP ${answer.status}`)
      return await read(answer)
    } catch (cause) {
      if (tries === 4) throw new Error(`could not read ${url}`, { cause })
      await new Promise((done) => setTimeout(done, 2000 * tries))
    }
  }
}

// ── OpenStreetMap, by way of Protomaps ───────────────────────────────────────────────────────────

/** Reads one very large file a megabyte at a time. Neighbouring tiles sit together in it. */
class Blocks {
  private readonly held = new Map<number, Promise<Buffer>>()
  private readonly side = 1 << 20
  constructor(private readonly url: string) {}
  getKey() {
    return this.url
  }
  private block(i: number) {
    const found = this.held.get(i)
    if (found) return found
    const range = `bytes=${i * this.side}-${(i + 1) * this.side - 1}`
    const read = async (r: Response) => {
      // The whole archive is over 100 GB.
      if (r.status !== 206) throw new Error('not a part of the file')
      return Buffer.from(await r.arrayBuffer())
    }
    const asked = ask(this.url, read, { headers: { range } })
    this.held.set(i, asked)
    return asked
  }
  async getBytes(offset: number, size: number) {
    const first = Math.floor(offset / this.side)
    const blocks: Promise<Buffer>[] = []
    for (let i = first; i <= Math.floor((offset + size - 1) / this.side); i++)
      blocks.push(this.block(i))
    const start = offset - first * this.side
    const cut = Buffer.concat(await Promise.all(blocks)).subarray(start, start + size)
    return { data: new Uint8Array(cut).buffer }
  }
}

/** Yesterday's build, or the newest before it. They are kept for about a week. */
async function newestBuild(): Promise<{ url: string; day: string }> {
  for (let ago = 0; ago < 7; ago++) {
    const day = new Date(Date.now() - ago * 86_400_000).toISOString().slice(0, 10)
    const url = `https://build.protomaps.com/${day.replaceAll('-', '')}.pmtiles`
    if ((await fetch(url, { method: 'HEAD' })).ok) return { url, day }
  }
  throw new Error('no Protomaps build in the last week')
}

const GREEN = new Set(
  'park garden grass wood forest scrub grassland nature_reserve recreation_ground golf_course cemetery village_green meadow farmland orchard wetland national_park protected_area pitch playground dog_park zoo'.split(
    ' ',
  ),
)

interface Station {
  en: string
  tc: string
  at: Point
}

type Properties = Record<string, string | number | boolean>

function roadKind(p: Properties, z: number): Kind | null {
  const tunnel = p.is_tunnel === true
  const bridge = p.is_bridge === true
  switch (p.kind) {
    case 'highway':
    case 'major_road': {
      if (tunnel) return 'roadTunnel'
      const big = p.kind === 'highway' || p.kind_detail === 'trunk'
      if (big) return bridge ? 'highwayBridge' : 'highway'
      return bridge ? 'majorBridge' : 'major'
    }
    case 'minor_road':
      if (tunnel) return null
      if (p.kind_detail === 'service' || p.kind_detail === 'driveway') return z < 15 ? null : 'path'
      return bridge ? 'minorBridge' : 'minor'
    // The Government's footbridges and subways are drawn instead of these.
    case 'path':
      return z < 15 || tunnel || bridge || p.kind_detail === 'sidewalk' ? null : 'path'
    case 'rail':
      if (p.kind_detail === 'disused' || p.kind_detail === 'miniature' || p.kind_detail === 'depot')
        return null
      return tunnel || (p.kind_detail === 'subway' && !bridge)
        ? 'railTunnel'
        : bridge
          ? 'railBridge'
          : 'rail'
    case 'aeroway':
      return p.kind_detail === 'runway' ? 'runway' : null
    default:
      return null
  }
}

async function ground(tiles: PMTiles, into: Map<string, Shapes>, stations: Map<string, Station>) {
  const wanted = LEVELS.flatMap((z) => {
    const n = 2 ** z
    const [left, top] = world([HONG_KONG[0], HONG_KONG[3]])
    const [right, bottom] = world([HONG_KONG[2], HONG_KONG[1]])
    const ids: [number, number, number][] = []
    for (let x = Math.floor(left * n); x <= Math.floor(right * n); x++)
      for (let y = Math.floor(top * n); y <= Math.floor(bottom * n); y++) ids.push([z, x, y])
    return ids
  })
  const queue = wanted.values()
  const work = async () => {
    for (const [z, x, y] of queue) {
      const file = await tiles.getZxy(z, x, y)
      if (!file) continue
      const { layers } = new VectorTile(new PbfReader(new Uint8Array(file.data)))
      const shapes = new Shapes()
      into.set(`${z}/${x}/${y}`, shapes)
      const each = (
        name: string,
        take: (p: Properties, geometry: () => Point[][], type: number) => void,
      ) => {
        const layer = layers[name]
        for (let i = 0; i < (layer?.length ?? 0); i++) {
          const feature = layer?.feature(i)
          if (!feature) continue
          take(
            feature.properties as Properties,
            () =>
              feature
                .loadGeometry()
                .map((part) =>
                  part.map(
                    (p): Point => [
                      Math.round((p.x * GRID) / feature.extent),
                      Math.round((p.y * GRID) / feature.extent),
                    ],
                  ),
                ),
            feature.type,
          )
        }
      }
      /** Rings too small to see at this zoom, or worth less than their bytes, are left out. */
      const fill = (kind: Kind, rings: Point[][], smallest: number, tolerance: number) => {
        const kept = rings
          .filter((r) => area(r) >= smallest)
          .map((r) => simplify(r.slice(0, -1), tolerance))
          .filter((r) => r.length > 2)
        if (kept.length > 0) shapes.add(kind, kept)
      }
      each('landuse', (p, geometry) => {
        if (GREEN.has(`${p.kind}`)) fill('green', geometry(), 600, 5)
        else if (p.kind === 'pier') fill('pier', geometry(), 100, 2)
      })
      each('landcover', (p, geometry) => {
        if (p.kind === 'forest' || p.kind === 'grassland') fill('green', geometry(), 600, 5)
      })
      each('water', (p, geometry, type) => {
        if (type === 3) fill('water', geometry(), 200, 2)
        else if (type === 2 && z >= 14 && (p.kind === 'river' || p.kind === 'canal'))
          for (const line of geometry()) shapes.add('stream', [simplify(line, 3)])
      })
      if (z === 15) each('buildings', (_, geometry) => fill('building', geometry(), 250, 4))
      each('roads', (p, geometry, type) => {
        const kind = type === 2 ? roadKind(p, z) : null
        if (kind === null) return
        for (const line of geometry()) {
          const thin = simplify(line, z === 15 ? 2 : 4)
          if (length(thin) > (kind === 'path' ? 60 : 12)) shapes.add(kind, [thin])
        }
      })
      if (z === 15)
        each('pois', (p, geometry) => {
          const [en, tc] = [p['name:en'], p['name:zh-Hant'] ?? p['name:zh'] ?? p.name]
          if (p.kind !== 'station' || !en || !tc) return
          const at = geometry()[0]?.[0]
          if (!at || at[0] < 0 || at[1] < 0 || at[0] >= GRID || at[1] >= GRID) return
          const n = 2 ** z
          // One label for a station that is mapped once per line.
          stations.set(`${en}`, {
            en: `${en}`.replace(/ Station$/, ''),
            tc: `${tc}`.replace(/站$/, ''),
            at: [(x + at[0] / GRID) / n, (y + at[1] / GRID) / n],
          })
        })
    }
  }
  await Promise.all(Array.from({ length: 8 }, work))
}

// ── The Government's data, from the CSDI portal ──────────────────────────────────────────────────

const CSDI = 'https://portal.csdi.gov.hk'

interface Feature<P> {
  properties: P
  geometry: { type: string; coordinates: unknown } | null
}

async function* features<P>(
  layer: string,
  where: string,
  fields: (keyof P & string)[],
): AsyncGenerator<Feature<P>> {
  const page = 3000
  for (let offset = 0; ; offset += page) {
    const query = new URLSearchParams({
      where,
      outFields: fields.join(),
      outSR: '4326',
      // About a metre. The survey itself has a point every ten centimetres.
      maxAllowableOffset: '0.00001',
      geometryPrecision: '6',
      orderByFields: 'OBJECTID',
      resultOffset: `${offset}`,
      resultRecordCount: `${page}`,
      f: 'geojson',
    })
    const found = await ask(
      `${CSDI}/server/rest/services/common/${layer}/query?${query}`,
      async (r) => {
        const body = (await r.json()) as { features?: Feature<P>[] }
        if (!body.features) throw new Error('no features in the answer')
        return body.features
      },
    )
    yield* found
    if (found.length < page) return
  }
}

const linesOf = ({ geometry }: Feature<unknown>): Point[][] =>
  geometry === null
    ? []
    : geometry.type === 'MultiLineString'
      ? (geometry.coordinates as Point[][])
      : [geometry.coordinates as Point[]]

/** The road network shouts: `KING'S ROAD`, `D'AGUILAR STREET`. */
const quiet = (name: string) =>
  name
    .toLowerCase()
    .replace(/(^|[\s(/-]|\bd')(\p{L})/gu, (_, before, letter) => before + letter.toUpperCase())
    .replace(/\bD'(?=\p{Lu})/gu, "D'")
    .replace(/ (Of|And|The|To) /g, (word) => word.toLowerCase())

interface Street {
  en: string
  tc: string
  /** A numbered route: a highway or a trunk road. */
  trunk: boolean
  lines: Point[][]
}

async function streets(): Promise<Street[]> {
  const found = new Map<string, Street>()
  const fields = ['STREET_ENAME', 'STREET_CNAME', 'ROUTE_NUM'] as const
  type Row = { STREET_ENAME: string; STREET_CNAME: string | null; ROUTE_NUM: number | null }
  for await (const road of features<Row>(
    'td_rcd_1638949160594_2844/FeatureServer/10',
    "STREET_ENAME IS NOT NULL AND STREET_ENAME <> '-99'",
    [...fields],
  )) {
    const { STREET_ENAME: name, STREET_CNAME: chinese, ROUTE_NUM: number } = road.properties
    const key = `${name}|${chinese}`
    const street = found.get(key) ?? {
      en: quiet(name.trim()),
      tc: (chinese ?? '').replace(/\s+/g, ' ').trim(),
      trunk: false,
      lines: [],
    }
    found.set(key, street)
    street.trunk ||= number !== null
    street.lines.push(...linesOf(road).map((line) => line.map(world)))
  }
  for (const street of found.values()) {
    street.lines = chains(street.lines)
      .map((line) => simplify(line, 2 / (GRID * 2 ** 15)))
      .filter((line) => length(line) > 0)
  }
  return [...found.values()]
}

/** Joins pieces of one street end to end, as straight on as they go, so a name has room to lie. */
function chains(pieces: Point[][]): Point[][] {
  const key = ([x, y]: Point) => `${Math.round(x * 2 ** 27)},${Math.round(y * 2 ** 27)}`
  const free = new Set(pieces.filter((p) => p.length > 1))
  const ends = new Map<string, Set<Point[]>>()
  for (const piece of free)
    for (const end of [piece[0], piece.at(-1)] as Point[]) {
      const at = ends.get(key(end)) ?? new Set()
      ends.set(key(end), at.add(piece))
    }
  const heading = (a: Point, b: Point) => Math.atan2(b[1] - a[1], b[0] - a[0])
  const grow = (line: Point[]) => {
    for (;;) {
      const tip = line.at(-1) as Point
      const way = heading(line.at(-2) as Point, tip)
      let best: Point[] | undefined
      let least = Math.PI / 3
      for (const piece of ends.get(key(tip)) ?? []) {
        if (!free.has(piece)) continue
        const next = key(piece[0] as Point) === key(tip) ? piece : [...piece].reverse()
        const bend = heading(next[0] as Point, next[1] as Point) - way
        const turn = Math.abs(Math.atan2(Math.sin(bend), Math.cos(bend)))
        if (turn < least) [least, best] = [turn, piece]
      }
      if (!best) return
      free.delete(best)
      const next = key(best[0] as Point) === key(tip) ? best : [...best].reverse()
      line.push(...next.slice(1))
    }
  }
  const out: Point[][] = []
  for (const piece of free) {
    free.delete(piece)
    const line = [...piece]
    grow(line)
    line.reverse()
    grow(line)
    out.push(line)
  }
  return out
}

/** Over and under the road, on foot: escalators and ramps up to a bridge are part of it. */
async function walkways(): Promise<[Kind, Point[]][]> {
  const found: [Kind, Point[]][] = []
  const layer = 'landsd_rcd_1637222018065_52265/FeatureServer/0'
  type Row = { FeatureType: number; Location: number }
  // 2 is a footbridge, 4 a subway. 1 is outdoors, 2 indoors, 3 past a ticket gate.
  for await (const walk of features<Row>(layer, 'FeatureType IN (2,4) AND Location <> 3', [
    'FeatureType',
    'Location',
  ])) {
    const kind = walk.properties.FeatureType === 2 ? 'footbridge' : 'subwayWalk'
    for (const line of linesOf(walk)) found.push([kind, line.map(world)])
  }
  return found
}

interface Place {
  en: string
  tc: string
  at: Point
  kind: string
  /** The zoom it appears at. */
  from: number
}

/** What a rider steers by. Reefs, rocks, capes and streams are left to the walkers' maps. */
const PLACE_ZOOM: Record<string, [kind: string, from: number]> = {
  Town: ['town', 10],
  Area: ['area', 12],
  Island: ['area', 12],
  Harbour: ['water', 12.5],
  Bay: ['water', 13.5],
  Hill: ['hill', 13.5],
  Village: ['village', 14],
}

async function places(): Promise<Place[]> {
  const file = <P,>(layer: string) =>
    ask(
      `${CSDI}/csdi-webpage/file-api?dataset_id=landsd_rcd_1648571595120_89752&format=geojson&layer_name=${layer}`,
      async (r) => ((await r.json()) as { features: Feature<P>[] }).features,
    )
  const [names, spots] = await Promise.all([
    file<{ GEO_NAME_ID: string; NAME_EN: string; NAME_TC: string; NAME_STATUS: string }>(
      'PLACE_NAME',
    ),
    file<{ GEO_NAME_ID: string; PLACE_TYPE: string }>('GEO_PLACE_NAME'),
  ])
  const official = new Map(
    names
      .filter((n) => n.properties.NAME_STATUS === 'Official')
      .map((n) => [n.properties.GEO_NAME_ID, n.properties]),
  )
  return spots.flatMap((spot) => {
    const name = official.get(spot.properties.GEO_NAME_ID)
    const [kind, from] = PLACE_ZOOM[spot.properties.PLACE_TYPE] ?? []
    if (!name?.NAME_EN || !name.NAME_TC || !kind || from === undefined || !spot.geometry) return []
    return [
      {
        en: name.NAME_EN,
        tc: name.NAME_TC,
        kind,
        from,
        at: world(spot.geometry.coordinates as Point),
      },
    ]
  })
}

// ── Together ─────────────────────────────────────────────────────────────────────────────────────

const SCHEMA = `
CREATE TABLE meta(key TEXT PRIMARY KEY, value TEXT NOT NULL) WITHOUT ROWID;
CREATE TABLE tile(z INTEGER NOT NULL, x INTEGER NOT NULL, y INTEGER NOT NULL, shapes BLOB NOT NULL,
  PRIMARY KEY(z, x, y));
CREATE TABLE place(pk INTEGER PRIMARY KEY, kind TEXT NOT NULL, from_zoom REAL NOT NULL,
  x REAL NOT NULL, y REAL NOT NULL, name_en TEXT NOT NULL, name_tc TEXT NOT NULL);
CREATE TABLE street(pk INTEGER PRIMARY KEY, trunk INTEGER NOT NULL,
  name_en TEXT NOT NULL, name_tc TEXT NOT NULL);
CREATE TABLE street_line(street_pk INTEGER NOT NULL REFERENCES street(pk), line BLOB NOT NULL);
`

/** World fractions as 32-bit floats would be a metre out, so: steps on a grid of 2^30, zigzag varints. */
function packed(line: Point[]): Buffer {
  const out: number[] = []
  let [x, y] = [0, 0]
  const step = (n: number) => {
    let v = n < 0 ? -n * 2 - 1 : n * 2
    while (v > 127) {
      out.push((v % 128) | 128)
      v = Math.floor(v / 128)
    }
    out.push(v)
  }
  for (const [wx, wy] of line) {
    const [px, py] = [Math.round(wx * 2 ** 30), Math.round(wy * 2 ** 30)]
    step(px - x)
    step(py - y)
    ;[x, y] = [px, py]
  }
  return Buffer.from(out)
}

async function main() {
  const { url, day } = await newestBuild()
  const tiles = new Map<string, Shapes>()
  const stations = new Map<string, Station>()
  const [named, spots, walks] = await Promise.all([
    streets(),
    places(),
    walkways(),
    ground(new PMTiles(new Blocks(url)), tiles, stations),
  ])
  for (const [kind, line] of walks)
    for (const z of [14, 15])
      for (const [key, part] of perTile(line, z)) tiles.get(`${z}/${key}`)?.add(kind, [part])

  // A feed that answers with next to nothing must not quietly become the map.
  const enough: [string, number, number][] = [
    ['tiles', tiles.size, 3000],
    ['stations', stations.size, 90],
    ['streets', named.length, 3000],
    ['places', spots.length, 1500],
    ['footbridges and subways', walks.length, 5000],
  ]
  for (const [what, count, least] of enough)
    if (count < least) throw new Error(`only ${count} ${what}; expected at least ${least}`)

  mkdirSync(dirname(OUT), { recursive: true })
  const partial = `${OUT}.partial`
  rmSync(partial, { force: true })
  const db = new DatabaseSync(partial)
  db.exec('PRAGMA page_size = 4096; PRAGMA journal_mode = OFF; BEGIN;')
  db.exec(`PRAGMA user_version = ${SCHEMA_VERSION}`)
  db.exec(SCHEMA)
  const meta = db.prepare('INSERT INTO meta VALUES (?, ?)')
  meta.run('osm_day', day)
  const tile = db.prepare('INSERT INTO tile VALUES (?, ?, ?, ?)')
  const byLevel = new Map<number, number>()
  for (const [key, shapes] of tiles) {
    const [z, x, y] = key.split('/').map(Number) as [number, number, number]
    const bytes = shapes.bytes()
    byLevel.set(z, (byLevel.get(z) ?? 0) + bytes.length)
    tile.run(z, x, y, bytes)
  }
  const place = db.prepare('INSERT INTO place VALUES (NULL, ?, ?, ?, ?, ?, ?)')
  for (const s of stations.values()) place.run('station', 13, s.at[0], s.at[1], s.en, s.tc)
  for (const p of spots) place.run(p.kind, p.from, p.at[0], p.at[1], p.en, p.tc)
  const street = db.prepare('INSERT INTO street VALUES (?, ?, ?, ?)')
  const line = db.prepare('INSERT INTO street_line VALUES (?, ?)')
  for (const [pk, s] of named.entries()) {
    street.run(pk, s.trunk ? 1 : 0, s.en, s.tc)
    for (const l of s.lines) line.run(pk, packed(l))
  }
  db.exec('COMMIT; VACUUM;')
  db.close()
  renameSync(partial, OUT)
  const mb = (n: number) => `${(n / 1e6).toFixed(1)} MB`
  console.log(`map.db: ${mb(statSync(OUT).size)}, OpenStreetMap of ${day}`)
  console.log(`  tiles by zoom: ${[...byLevel].map(([z, n]) => `${z}: ${mb(n)}`).join(', ')}`)
  console.log(`  ${enough.map(([what, count]) => `${count} ${what}`).join(', ')}`)
}

await main()

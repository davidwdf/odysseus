/**
 * Build the Android app's on-device dataset, `nextbus.db` (schema: docs/12-android.md).
 *
 *   pnpm dataset:sqlite
 *
 * Reads only the derivations the shard build publishes (`placeDocFor`, `routeDocFor`,
 * `buildSearchIndex`), so the phone and the Worker cannot disagree about grouping. Ids are opaque here.
 */
import { createHash } from 'node:crypto'
import { mkdirSync, readFileSync, renameSync, rmSync } from 'node:fs'
import { dirname, join } from 'node:path'
import { DatabaseSync } from 'node:sqlite'
import { fileURLToPath } from 'node:url'
import { gzipSync } from 'node:zlib'
import { type I18nText, routeSortKey } from '@nextbus/core'
import {
  allPlaceIds,
  allRouteIds,
  fetchConsolidatedIndex,
  placeDocFor,
  routeDocFor,
  type StaticIndex,
} from '@nextbus/data-normalize'
import { buildSearchIndex } from '../src/search-index'

/** Bump on any change to the tables; `StaticStore` refuses a file whose version it does not know. */
export const SCHEMA_VERSION = 2

const OUT = join(
  dirname(fileURLToPath(import.meta.url)),
  '../../android/app/src/main/assets/nextbus.db',
)

const SCHEMA = `
CREATE TABLE meta(key TEXT PRIMARY KEY, value TEXT NOT NULL) WITHOUT ROWID;
CREATE TABLE place(
  pk INTEGER PRIMARY KEY, id TEXT NOT NULL UNIQUE,
  name_en TEXT NOT NULL, name_tc TEXT NOT NULL, name_sc TEXT NOT NULL,
  lat REAL NOT NULL, lng REAL NOT NULL, bearing_deg REAL, route_count INTEGER NOT NULL);
CREATE TABLE pole(
  pk INTEGER PRIMARY KEY, id TEXT NOT NULL UNIQUE,
  operator TEXT NOT NULL, operator_stop_id TEXT NOT NULL,
  name_en TEXT NOT NULL, name_tc TEXT NOT NULL, name_sc TEXT NOT NULL,
  lat REAL NOT NULL, lng REAL NOT NULL,
  place_pk INTEGER NOT NULL REFERENCES place(pk), member_pk INTEGER NOT NULL REFERENCES pole(pk));
CREATE TABLE route(
  pk INTEGER PRIMARY KEY, id TEXT NOT NULL UNIQUE,
  operator TEXT NOT NULL, route_no TEXT NOT NULL, bound TEXT NOT NULL, service_type TEXT NOT NULL,
  operator_route_id TEXT, region TEXT, sort_key TEXT NOT NULL,
  origin_en TEXT NOT NULL, origin_tc TEXT NOT NULL, origin_sc TEXT NOT NULL,
  dest_en TEXT NOT NULL, dest_tc TEXT NOT NULL, dest_sc TEXT NOT NULL,
  service_json TEXT, reverse_pk INTEGER REFERENCES route(pk), in_search INTEGER NOT NULL,
  survey_id TEXT);
CREATE TABLE route_stop(
  route_pk INTEGER NOT NULL REFERENCES route(pk), seq INTEGER NOT NULL,
  pole_pk INTEGER NOT NULL REFERENCES pole(pk), fare TEXT,
  PRIMARY KEY(route_pk, seq)) WITHOUT ROWID;
`
const INDEXES = `
CREATE INDEX pole_lat_lng ON pole(lat, lng);
CREATE INDEX pole_place ON pole(place_pk);
CREATE INDEX route_stop_pole ON route_stop(pole_pk);
CREATE INDEX route_sort ON route(sort_key);
`

const sha = (s: string) => createHash('sha256').update(s).digest('hex')
const text = (t: I18nText): [string, string, string] => [t.en, t['zh-Hant'], t['zh-Hans']]
/** Code-point order, so keys do not depend on the build machine's locale. */
const byCodePoint = (a: string, b: string) => (a < b ? -1 : a > b ? 1 : 0)

export interface Counts {
  places: number
  poles: number
  routes: number
  routeStops: number
  searchRoutes: number
}

type Table = 'place' | 'pole' | 'route' | 'route_stop'
type Rows = Record<Table, Array<Array<string | number | null>>>

/** Every row of every table, in key order. */
async function rowsOf(index: StaticIndex): Promise<Rows> {
  const rows: Rows = { place: [], pole: [], route: [], route_stop: [] }

  const placeIds = allPlaceIds(index).sort(byCodePoint)
  const poles: Array<{ id: string; memberId: string; placePk: number }> = []
  placeIds.forEach((id, i) => {
    const doc = placeDocFor(index, id)
    if (!doc) throw new Error(`no document for place ${id}`)
    const pk = i + 1
    rows.place.push([
      ...[pk, doc.id, ...text(doc.name), doc.lat, doc.lng],
      ...[doc.bearingDeg ?? null, doc.routeCount],
    ])
    for (const m of doc.members) {
      for (const poleId of [m.id, ...(m.aliasIds ?? [])]) {
        poles.push({ id: poleId, memberId: m.id, placePk: pk })
      }
    }
  })

  poles.sort((a, b) => byCodePoint(a.id, b.id))
  const polePk = new Map(poles.map((p, i) => [p.id, i + 1]))
  const poleOf = (id: string): number => {
    const pk = polePk.get(id)
    if (pk === undefined) throw new Error(`pole ${id} belongs to no place`)
    return pk
  }
  for (const p of poles) {
    const s = index.stopById.get(p.id)
    if (!s) throw new Error(`no stop record for pole ${p.id}`)
    rows.pole.push([
      ...[poleOf(p.id), p.id, s.operator, s.stopId, ...text(s.name), s.lat, s.lng],
      ...[p.placePk, poleOf(p.memberId)],
    ])
  }

  const routeIds = allRouteIds(index).sort(byCodePoint)
  const routePk = new Map(routeIds.map((id, i) => [id, i + 1]))
  const searchable = new Set((await buildSearchIndex(index)).routes.map((r) => r.id))
  for (const id of searchable)
    if (!routePk.has(id)) throw new Error(`search lists dead route ${id}`)
  for (const id of routeIds) {
    const doc = routeDocFor(index, id)
    const meta = index.routeMeta.get(id)
    const pk = routePk.get(id)
    if (!doc || !meta || !pk) throw new Error(`no document for route ${id}`)
    const { route } = doc
    rows.route.push([
      ...[pk, id, route.operator, route.routeNo, route.bound, route.serviceType],
      ...[route.operatorRouteId ?? null, meta.region ?? null],
      ...[routeSortKey(route.routeNo), ...text(route.origin), ...text(route.destination)],
      route.service ? JSON.stringify(route.service) : null,
      doc.reverse ? (routePk.get(doc.reverse.id) ?? null) : null,
      searchable.has(id) ? 1 : 0,
      meta.gtfsId ?? null,
    ])
    for (const s of doc.stops) rows.route_stop.push([pk, s.seq, poleOf(s.id), s.fare ?? null])
  }
  return rows
}

export interface EmitOptions {
  sourceHash: string
  builtAt: string
}

/** Write `file`, verify it by query, and only then put it in place. */
export async function emitSqlite(
  index: StaticIndex,
  file: string,
  { sourceHash, builtAt }: EmitOptions,
): Promise<Counts> {
  const rows = await rowsOf(index)
  const tmp = `${file}.tmp`
  mkdirSync(dirname(file), { recursive: true })
  rmSync(tmp, { force: true })
  const db = new DatabaseSync(tmp)
  try {
    // DELETE, not WAL: a bundled asset has to be one file.
    db.exec(`PRAGMA journal_mode = DELETE; PRAGMA foreign_keys = OFF; BEGIN; ${SCHEMA}`)
    for (const [table, list] of Object.entries(rows)) {
      if (!list[0]) continue
      const insert = db.prepare(`INSERT INTO ${table} VALUES (${list[0].map(() => '?').join(',')})`)
      for (const row of list) insert.run(...row)
    }
    const meta = db.prepare('INSERT INTO meta VALUES (?, ?)')
    meta.run('schema_version', String(SCHEMA_VERSION))
    meta.run('build_hash', sha(JSON.stringify([SCHEMA_VERSION, index.holidays, rows])).slice(0, 16))
    meta.run('source_hash', sourceHash)
    meta.run('holidays', index.holidays.join(','))
    meta.run('built_at', builtAt)
    db.exec(`${INDEXES} PRAGMA user_version = ${SCHEMA_VERSION}; COMMIT; ANALYZE; VACUUM;`)
    const counts = verify(db, index)
    db.close()
    renameSync(tmp, file)
    return counts
  } catch (err) {
    if (db.isOpen) db.close()
    rmSync(tmp, { force: true })
    throw err
  }
}

/** Read the finished file back and hold it to the index it came from. */
function verify(db: DatabaseSync, index: StaticIndex): Counts {
  const count = (sql: string) => Number((db.prepare(sql).get() as { n: number }).n)
  const expect = (what: string, got: number, want: number) => {
    if (got !== want) throw new Error(`nextbus.db: ${what}: ${got}, expected ${want}`)
  }
  const none = (what: string, from: string) =>
    expect(what, count(`SELECT count(*) n FROM ${from}`), 0)

  const counts: Counts = {
    places: count('SELECT count(*) n FROM place'),
    poles: count('SELECT count(*) n FROM pole'),
    routes: count('SELECT count(*) n FROM route'),
    routeStops: count('SELECT count(*) n FROM route_stop'),
    searchRoutes: count('SELECT count(*) n FROM route WHERE in_search = 1'),
  }
  const loadable = [...index.routeToStops.values()].filter((stops) => stops.length > 0)
  expect('poles', counts.poles, index.stops.length)
  const lone = index.stops.filter((s) => !index.placeByStopId.has(s.id)).length
  expect('places', counts.places, index.places.length + lone)
  expect('routes', counts.routes, loadable.length)
  expect(
    'route stops',
    counts.routeStops,
    loadable.reduce((n, stops) => n + stops.length, 0),
  )

  expect('foreign keys', db.prepare('PRAGMA foreign_key_check').all().length, 0)
  none('places without a pole', 'place WHERE pk NOT IN (SELECT place_pk FROM pole)')
  none(
    'places not named after their lowest pole',
    `place WHERE id <> (SELECT min(id) FROM pole WHERE place_pk = place.pk)`,
  )
  none(
    'poles folded across places, or onto a folded pole',
    `pole p JOIN pole m ON m.pk = p.member_pk
     WHERE m.place_pk <> p.place_pk OR m.member_pk <> m.pk`,
  )
  none(
    'minibus routes that cannot join the live board',
    `route WHERE operator = 'GMB' AND operator_route_id IS NULL`,
  )
  none(
    'minibus routes sharing a live-board key',
    `(SELECT 1 FROM route WHERE operator = 'GMB'
      GROUP BY operator_route_id, bound HAVING count(*) > 1)`,
  )
  expect(
    'integrity',
    (db.prepare('PRAGMA integrity_check').get() as { integrity_check: string }).integrity_check ===
      'ok'
      ? 0
      : 1,
    0,
  )
  return counts
}

if (process.argv[1]?.endsWith('build-sqlite.mts')) {
  let body = ''
  const index = await fetchConsolidatedIndex(async (url, init) => {
    const res = await fetch(url, init)
    if (!res.ok) throw new Error(`consolidated dataset ${res.status}`)
    body = await res.text()
    return new Response(body)
  })
  const builtAt = new Date().toISOString()
  const c = await emitSqlite(index, OUT, { sourceHash: sha(body), builtAt })
  const file = readFileSync(OUT)
  const mb = (n: number) => `${(n / 1e6).toFixed(1)} MB`
  console.log(
    `✓ ${OUT}\n  ${mb(file.length)}, ${mb(gzipSync(file).length)} gzipped\n` +
      `  ${c.places} places · ${c.poles} poles · ${c.routes} routes (${c.searchRoutes} in search) · ` +
      `${c.routeStops} route stops`,
  )
}

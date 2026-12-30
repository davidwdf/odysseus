/**
 * `node --import tsx --test scripts/build-sqlite.selftest.mts` from `apps/edge`.
 *
 * Not `*.test.mts`: vitest runs this package inside workerd, which has no `node:sqlite`.
 */
import assert from 'node:assert/strict'
import { existsSync, mkdtempSync, readFileSync, rmSync } from 'node:fs'
import { tmpdir } from 'node:os'
import { join } from 'node:path'
import { DatabaseSync } from 'node:sqlite'
import { after, test } from 'node:test'
import { fetchConsolidatedIndex, type StaticIndex } from '@nextbus/data-normalize'
import { emitSqlite, SCHEMA_VERSION } from './build-sqlite.mts'

const dir = mkdtempSync(join(tmpdir(), 'nextbus-sqlite-'))
after(() => rmSync(dir, { recursive: true, force: true }))

const stop = (en: string, lat: number, lng: number) => ({
  name: { en, zh: `${en}站` },
  location: { lat, lng },
})
const route = (co: string, no: string, bound: string, stops: string[], extra = {}) => ({
  co: [co],
  route: no,
  serviceType: '1',
  bound: { [co]: bound },
  orig: { en: 'A', zh: '甲' },
  dest: { en: 'B', zh: '乙' },
  stops: { [co]: stops },
  fares: stops.map(() => '6.7'),
  ...extra,
})
// K1 and C1 are one kerb, four metres apart; the minibus shares its number with a second route.
const DATA = {
  stopList: {
    K0: stop('West', 22.3, 114.1),
    K1: stop('Middle Road', 22.3, 114.11),
    K2: stop('East', 22.3, 114.12),
    C0: stop('West Pier', 22.301, 114.1),
    C1: stop('Middle Road', 22.30002, 114.11003),
    C2: stop('East Pier', 22.301, 114.12),
    G0: stop('Village', 22.4, 114.2),
    G1: stop('Market', 22.41, 114.2),
  },
  routeList: {
    a: route('kmb', '6', 'O', ['K0', 'K1', 'K2'], { jt: '42' }),
    b: route('kmb', '6', 'I', ['K2', 'K1', 'K0']),
    c: route('ctb', '11', 'O', ['C0', 'C1', 'C2']),
    d: route('gmb', '1', 'O', ['G0', 'G1'], {
      gtfsId: '2000001',
      freq: { DAILY: { '0540': ['0540', '60'], '0650': ['2130', '1200'] } },
    }),
    e: route('gmb', '1', 'O', ['G1', 'G0'], {
      gtfsId: '2000002',
      freq: { DAILY: { '0745': ['0745', '60'], '0830': ['0830', '60'] } },
    }),
  },
}
const load = () => fetchConsolidatedIndex(async () => new Response(JSON.stringify(DATA)))
const emit = async (name: string, index?: StaticIndex, builtAt = 'then') => {
  const file = join(dir, name)
  const counts = await emitSqlite(index ?? (await load()), file, { sourceHash: 's', builtAt })
  return { file, counts }
}

test('writes every stop and route, with facts as columns', async () => {
  const { file, counts } = await emit('facts.db')
  assert.equal(counts.poles, 8)
  assert.equal(counts.routes, 5)
  assert.equal(counts.routeStops, 13)

  const db = new DatabaseSync(file, { readOnly: true })
  const all = (sql: string) => db.prepare(sql).all() as Array<Record<string, unknown>>
  assert.equal(all('PRAGMA user_version')[0]?.user_version, SCHEMA_VERSION)
  assert.deepEqual(
    all(
      `SELECT operator_route_id o, service_type s FROM route WHERE operator = 'GMB' ORDER BY 1`,
    ).map((r) => [r.o, r.s]),
    [
      ['2000001', '1'],
      ['2000002', '1'],
    ],
  )
  // One departure is not a frequency, whatever the feed says.
  assert.deepEqual(
    all(`SELECT service_json s FROM route WHERE operator = 'GMB' ORDER BY operator_route_id`)
      .map((r) => JSON.parse(String(r.s)))
      .map(({ headway, hours }) => ({ headway, hours })),
    [
      { headway: { min: 20, max: 20 }, hours: { start: '05:40', end: '21:30' } },
      { headway: undefined, hours: { start: '07:45', end: '08:30' } },
    ],
  )
  // The minibus pair shares number and direction but not route_id, so neither reverses the other.
  assert.deepEqual(
    all(`SELECT r.route_no n, v.route_no v, v.bound b FROM route r JOIN route v ON v.pk = r.reverse_pk
         ORDER BY b`).map((r) => [r.n, r.v, r.b]),
    [
      ['6', '6', 'inbound'],
      ['6', '6', 'outbound'],
    ],
  )
  assert.deepEqual(
    all('SELECT key FROM meta ORDER BY key').map((r) => r.key),
    ['build_hash', 'built_at', 'holidays', 'schema_version', 'source_hash'],
  )
  db.close()
})

test('identical input gives identical bytes, and only built_at differs otherwise', async () => {
  const [a, b, later] = [
    await emit('a.db'),
    await emit('b.db'),
    await emit('c.db', undefined, 'now'),
  ]
  assert.ok(readFileSync(a.file).equals(readFileSync(b.file)))
  const metaOf = (file: string) => {
    const db = new DatabaseSync(file, { readOnly: true })
    const rows = db.prepare('SELECT key, value FROM meta').all() as Array<{
      key: string
      value: string
    }>
    db.close()
    return Object.fromEntries(rows.map((r) => [r.key, r.value]))
  }
  assert.deepEqual({ ...metaOf(later.file), built_at: 'then' }, metaOf(a.file))
})

test('an index that fails verification leaves no file behind', async () => {
  const index = await load()
  const orphan = { ...index, stops: [...index.stops, { ...index.stops[0], id: 'KMB:GHOST' }] }
  await assert.rejects(emit('bad.db', orphan as StaticIndex))
  assert.ok(!existsSync(join(dir, 'bad.db')) && !existsSync(join(dir, 'bad.db.tmp')))
})

import {
  compareCodePoints,
  type I18nText,
  type OperatorId,
  type RouteLite,
  routeSortKey,
  type SearchIndex,
  type StopLite,
} from '@nextbus/core'
import type { IndexPlace, IndexRouteMeta, IndexStop, StaticIndex } from '@nextbus/data-normalize'

// Build the compact on-device search index (ADR-037). Routes are collapsed to one record per
// (operator, number, direction) — riders search by number, not service-type variant — and stops
// are pre-merged so a same-kerb KMB+CTB place appears once.
//
// Pure: a function of a `StaticIndex`, nothing more. Since WP0-1 the production copy is built
// **once by the daily job** and stored as an R2 object (`builds/<hash>/search-index.json`); the
// Worker streams that object rather than deriving it. This function is still what produces it,
// and it's what the dev fallback calls, so there is one definition of the index either way.

/** Prefer service type "1" as the representative variant, else the lowest. */
function preferServiceType(a: string, b: string): string {
  if (a === '1') return a
  if (b === '1') return b
  return a.localeCompare(b, 'en', { numeric: true }) <= 0 ? a : b
}

function operatorsAt(poles: readonly IndexStop[]): OperatorId[] {
  return [...new Set(poles.map((pole) => pole.operator))].sort(compareCodePoints)
}

const nameKey = (n: I18nText) => JSON.stringify([n.en, n['zh-Hant'], n['zh-Hans']])

/** What the poles here are called, each once, leaving out the place's own name. */
function otherNames(place: IndexPlace): I18nText[] | undefined {
  const names = new Map(place.members.map((pole) => [nameKey(pole.name), pole.name]))
  names.delete(nameKey(place.name))
  return names.size > 0 ? [...names.values()] : undefined
}

/**
 * SHA-256 of the payload, first 16 hex — the **same digest recipe** `scripts/build-dataset.mts`
 * uses for the build hash. Deliberately not a cheaper non-cryptographic hash: a second hashing
 * scheme in one system is a thing to keep in step for no benefit, and this runs once per build.
 * `crypto.subtle` rather than `node:crypto` because this function has two runtimes — the node
 * build script and the Worker's inline fallback — and only one of them has node's.
 */
async function contentHash(payload: string): Promise<string> {
  const digest = await crypto.subtle.digest('SHA-256', new TextEncoder().encode(payload))
  return [...new Uint8Array(digest)]
    .map((b) => b.toString(16).padStart(2, '0'))
    .join('')
    .slice(0, 16)
}

export async function buildSearchIndex(index: StaticIndex): Promise<SearchIndex> {
  // Collapse directional/service-type variants to one route per (operator, no, bound).
  // GMB needs a different key: its public numbers repeat across regions (route "1" exists in
  // HKI *and* NT — genuinely different routes we must keep separate), yet within a region a
  // number can have several route_ids that are just variants ("Normal"/"Special" departures of
  // one route). So we key GMB on **number + direction + origin + destination** — the rider-facing
  // identity: cross-region routes differ in from/to and stay split; same-route variants share
  // from/to and collapse. The representative is the fullest variant (most stops), tie-broken by
  // id. ADR-047.
  //
  // **ADR-176 gives every GMB route a `region`, and deliberately does not put it in this key.** It
  // is tempting — region is the *real* identity, and `GMB:1:outbound` in HKI and in NT would then
  // key apart without leaning on two name strings. But swapping it in would also merge what the
  // names currently keep separate: within one region a number's variants can run to genuinely
  // different termini, and a key of number+bound+region would drop all but one of them from
  // Search. The tag's job is to tell a rider which `1` they are looking at; it is not a licence to
  // show them fewer routes. (No collapse key spans two regions in the live dataset — checked over
  // all 1,154 GMB route-directions — so the `region` a representative carries is the whole group's.)
  const byNumber = new Map<string, IndexRouteMeta>()
  for (const meta of index.routeMeta.values()) {
    const key =
      meta.operator === 'GMB'
        ? `${meta.operator}:${meta.route}:${meta.bound}:${meta.origin.en}:${meta.destination.en}`
        : `${meta.operator}:${meta.route}:${meta.bound}`
    const existing = byNumber.get(key)
    if (existing) {
      if (meta.operator === 'GMB') {
        // Prefer the fuller routing (most stops); tie → lower id. Deterministic.
        const curN = index.routeToStops.get(existing.id)?.length ?? 0
        const newN = index.routeToStops.get(meta.id)?.length ?? 0
        if (newN < curN || (newN === curN && meta.id >= existing.id)) continue
      } else {
        const kept = preferServiceType(meta.serviceType, existing.serviceType)
        if (kept === existing.serviceType) continue
      }
    }
    byNumber.set(key, meta)
  }
  const routes = [...byNumber.values()].map(
    (meta): RouteLite => ({
      id: meta.id,
      operator: meta.operator,
      routeNo: meta.route,
      bound: meta.bound,
      origin: meta.origin,
      destination: meta.destination,
      // GMB only, and absent rather than guessed for a route the committed table has not met
      // (ADR-176). `undefined` is dropped by `JSON.stringify`, so a KMB row costs no bytes for it.
      region: meta.region,
      // Precomputed here so the *display order* is data the client reads rather than a collator
      // call it makes — the one thing three platforms could not be relied on to agree about
      // (ADR-063). `routeSortKey` is the definition; the client can still derive it.
      sortKey: routeSortKey(meta.route),
    }),
  )

  // Stops: each same-kerb place once, plus every stop that isn't part of a place.
  const stops: StopLite[] = index.places.map((p) => ({
    id: p.id,
    name: p.name,
    otherNames: otherNames(p),
    operators: operatorsAt(p.members),
    lat: p.lat,
    lng: p.lng,
  }))
  for (const s of index.stops) {
    if (index.placeByStopId.has(s.id)) continue
    stops.push({ id: s.id, name: s.name, operators: [s.operator], lat: s.lat, lng: s.lng })
  }

  // The version is a **content hash of what we are about to ship**, not a pair of collection
  // sizes. The size pair collided the moment a build added one route and dropped another — or one
  // stop and one place — which is the ordinary shape of a daily dataset diff, and the collision
  // is silent: the client compares two identical strings and keeps an index that no longer
  // describes the network. It also moved for changes riders never see. This moves exactly when
  // the bytes move, and doubles as the endpoint's ETag (ADR-063).
  //
  // Deliberately *not* the dataset build hash, which is available a few lines up the call stack:
  // that hash digests every shard, so a fare change on one route would re-download the whole
  // index for content identical to what the client already holds.
  const version = await contentHash(JSON.stringify({ routes, stops }))
  return { version, routes, stops }
}

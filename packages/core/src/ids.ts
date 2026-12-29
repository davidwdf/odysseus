// The id grammar: the only module that builds or takes apart an id string.
//
// **Ids are opaque.** Every fact that used to be read out of one is a field on the wire
// (`Eta.routeNo`, `Stop.poleIds`, …), so the callers left are the code that mints ids, the validation
// of ids that arrive from outside, and the migration of keys saved under the old `P:` scheme.
// `scripts/check-no-adhoc-id-parsing.mjs` enforces that list.
//
// Where the pieces live, and why they are not all in one package:
//   · The grammar itself is `packages/contract/src/ids/id-grammar.abnf` — ABNF, because the
//     artefact an iOS/Android port reads must not be TypeScript.
//   · The corpus is `packages/core/spec/ids.spec.json` — language-neutral rows. This
//     parser is hand-written and a Swift port will be hand-written too, so the corpus (not the
//     grammar file, and certainly not this file) is the mechanism that proves the two agree.
//     That is exactly ADR-052 decision (2)'s division: generated shapes get equivalence by
//     construction, hand-ported *rules* get it from a shared fixture corpus.
//   · The parser is here, in `core`, and not in `contract`, because `packages/core/src/live.ts`
//     validates the ids it is asked to watch — and `core` may not acquire a runtime dependency on `contract` (that is
//     gated by `scripts/check-type-only-contract.mjs`). `core` is the portable kernel; pure
//     string logic with no dependencies is precisely what belongs in it.
//
// House rules this module keeps:
//   · **Total functions.** Nothing here throws. Ids reach us from persisted rider state and from
//     URLs, so "unparseable" is ordinary input, not an exception.
//   · **Strict about delimiters, permissive inside a field.** `:`, `+` and `|` are structural and
//     can never appear inside a field; everything else printable can. Being stricter than that
//     would mean rejecting a real HK stop or route number we have not seen yet — the operators
//     mint those, not us — and the failure mode of over-strictness is a rider's saved favourite
//     going 404 on the strength of a grammar we wrote afterwards.
//   · **Shape, not vocabulary, for the operator.** See `OPERATOR_RE` below.

import type { Bound, OperatorId } from './types'

// ── The alphabet ────────────────────────────────────────────────────────────────────────────

/** Field separator inside a stop id (`KMB:123`) and a route id (`KMB:6:outbound:1`). */
const FIELD_SEP = ':'
/** Member separator inside a **legacy** place id (`P:<a>+<b>`). Still structural, so old ids stay readable. */
const MEMBER_SEP = '+'
/** The two halves of a favourite key (`<stopId>|<routeId>`). */
const FAVORITE_SEP = '|'
/** Prefix of a legacy place id. One character, so it can never be an operator code (`OPERATOR_RE`). */
const PLACE_PREFIX = `P${FIELD_SEP}`

/**
 * One field of an id: printable ASCII except space and the three structural characters
 * (`+` = %x2B, `:` = %x3A, `|` = %x7C). Mirrors `idchar` in the ABNF.
 *
 * Real values are much narrower than this — upper-case alphanumerics (`18492910339E23AA`,
 * `002403`, `680X`) — and the ABNF says so in a comment. The check stays wide on purpose: see the
 * permissiveness note in the header.
 */
const ID_CHAR_RE = /^[\x21-\x2a\x2c-\x39\x3b-\x7b\x7d-\x7e]+$/

/**
 * An operator code: an upper-case letter then 1–7 more upper-case letters or digits.
 *
 * This validates **shape, not vocabulary** — deliberately not `KMB|LWB|CTB|GMB`. ADR-052 decision
 * (4) requires that the day a fifth operator ships, a client that has never heard of it degrades
 * instead of breaking; a closed list here would turn every one of that operator's ids into `null`
 * and blank out its stops. A closed list would also be a *second* declaration of `OperatorId`,
 * whose one true home is the contract's zod enum.
 *
 * The consequence is stated plainly because it is a real cost: `parseStopId('XYZ:1').operator` is
 * typed `OperatorId` but may hold a code the union does not list. That cast lives here, once, with
 * this comment — rather than as `as OperatorId` at five call sites, which is what it replaced.
 */
const OPERATOR_RE = /^[A-Z][A-Z0-9]{1,7}$/

/**
 * The two directions. Unlike the operator code this vocabulary is **ours**: `toBound()` in
 * `@nextbus/data-normalize` mints it from the upstream `I`/`O`, so there is no third value an
 * operator can spring on us, and validating it is what lets `parseRouteId` return a typed `Bound`
 * instead of a string that hopefully is one.
 */
const BOUNDS = ['inbound', 'outbound'] as const satisfies readonly Bound[]

/**
 * Compile-time proof that `BOUNDS` lists **every** member of `Bound`.
 *
 * `satisfies` above catches a *wrong* entry; this catches a *missing* one, which is the failure
 * that would matter: add `'circular'` to the contract's `BoundSchema` and, without this,
 * `parseRouteId` would silently start returning `null` for every circular route. Purely
 * type-level, so it erases — `core` keeps its empty runtime dependency list.
 */
type Assert<T extends true> = T
type _BoundsAreExhaustive = Assert<
  [Exclude<Bound, (typeof BOUNDS)[number]>] extends [never] ? true : false
>

function isBound(value: string): value is Bound {
  return (BOUNDS as readonly string[]).includes(value)
}

// ── Parsed shapes ───────────────────────────────────────────────────────────────────────────

/** A single physical pole, e.g. `KMB:18492910339E23AA`. */
export interface StopIdParts {
  /** See `OPERATOR_RE`: typed as the union, but tolerant of an operator we do not know yet. */
  operator: OperatorId
  /** The operator's own stop id — what the live ETA endpoints take. */
  rawId: string
}

/** A route direction, e.g. `KMB:6:outbound:1`. */
export interface RouteIdParts {
  operator: OperatorId
  routeNo: string
  bound: Bound
  /**
   * The id's last field: what keeps two routes with one number apart. KMB/CTB: the service type. GMB:
   * the operator's `route_id`, which is **not** `Route.serviceType` (always `"1"` there).
   */
  variant: string
}

/** A favourited route-at-stop pair (ADR-032), e.g. `KMB:18492910339E23AA|KMB:6:outbound:1`. */
export interface FavoriteRouteKeyParts {
  /** The pole the rider saved. */
  stopId: string
  routeId: string
}

// ── Order ───────────────────────────────────────────────────────────────────────────────────

/**
 * Code-point order: the one order ids are sorted in, on every platform. Never `localeCompare`, whose
 * answer belongs to the host's ICU. JavaScript's `<` compares UTF-16 units, which is the same thing for
 * ids because the grammar is ASCII.
 */
export function compareCodePoints(a: string, b: string): number {
  if (a < b) return -1
  if (a > b) return 1
  return 0
}

// ── Parsers ─────────────────────────────────────────────────────────────────────────────────

/**
 * A canonical pole id: `<operator>:<rawId>`. `null` if it is anything else, a legacy place id included.
 *
 * The **exactly two fields** rule is what makes stop ids and route ids tell each other apart by
 * shape alone, so `parseStopId('KMB:6:outbound:1')` is `null` rather than a stop at KMB pole `6`.
 *
 * @spec ids#parseStopId
 */
export function parseStopId(id: string): StopIdParts | null {
  const fields = id.split(FIELD_SEP)
  if (fields.length !== 2) return null
  // The length check above makes both elements present; the assertion is what stops
  // `noUncheckedIndexedAccess` demanding `?? ''` fallbacks that can never run. Dead branches matter
  // here beyond coverage: this module is hand-ported, and a porter would faithfully reproduce a
  // case that cannot happen.
  const [operator, rawId] = fields as [string, string]
  if (!OPERATOR_RE.test(operator) || !ID_CHAR_RE.test(rawId)) return null
  return { operator: operator as OperatorId, rawId }
}

/** `P:a+b` → its poles, in the order written, or `null`. One bad pole invalidates the whole id. */
function legacyPlacePoles(id: string): string[] | null {
  if (!id.startsWith(PLACE_PREFIX)) return null
  const poles = id.slice(PLACE_PREFIX.length).split(MEMBER_SEP)
  return poles.every((pole) => parseStopId(pole) !== null) ? poles : null
}

/**
 * A stop or place id saved under any scheme → the id to use now, or `null` when it denotes nothing.
 *
 * A legacy `P:<a>+<b>` becomes its lowest pole by code point, which is how a place is named today. If
 * places have been regrouped since, that pole still resolves to whichever place holds it. Anything that
 * is not a `P:` id is returned as it is, readable or not: this migrates, it does not validate.
 *
 * @spec ids#migrateStopId
 */
export function migrateStopId(id: string): string | null {
  if (!id.startsWith(PLACE_PREFIX)) return id
  return legacyPlacePoles(id)?.sort(compareCodePoints)[0] ?? null
}

/**
 * A favourite key saved against a legacy place id → one key per pole of that place, or `null` when the
 * key is not of that form. See `migrateFavouriteKeys` for why every pole and not a guess at one.
 *
 * @spec ids#expandLegacyFavoriteKey
 */
export function expandLegacyFavoriteKey(key: string): string[] | null {
  const halves = splitFavoriteKey(key)
  if (halves === null) return null
  const poles = legacyPlacePoles(halves.stopId)
  if (poles === null || parseRouteId(halves.routeId) === null) return null
  return poles.map((pole) => formatFavoriteRouteKey(pole, halves.routeId))
}

/**
 * A canonical route id: `<operator>:<routeNo>:<bound>:<variant>`, e.g. `KMB:6:outbound:1` or
 * GMB's `GMB:19M:outbound:2003497`. Exactly four fields, and `bound` must be one of the two real
 * directions — a route id whose direction we cannot read is not usable for anything we do with it.
 *
 * @spec ids#parseRouteId
 */
export function parseRouteId(id: string): RouteIdParts | null {
  const fields = id.split(FIELD_SEP)
  if (fields.length !== 4) return null
  // See parseStopId: the length check makes the assertion sound and removes four dead branches.
  const [operator, routeNo, bound, variant] = fields as [string, string, string, string]
  if (!OPERATOR_RE.test(operator)) return null
  if (!ID_CHAR_RE.test(routeNo) || !ID_CHAR_RE.test(variant)) return null
  if (!isBound(bound)) return null
  return { operator: operator as OperatorId, routeNo, bound, variant }
}

/**
 * A favourite key: `<stopId>|<routeId>`.
 *
 * **The grammar encodes the route-at-stop tuple, which is more general than the name suggests** (D3).
 * The same pair is the identity of a *live reading*: `EtaRef` on the wire, and the key
 * `packages/core/src/live.ts` indexes readings by. That is a feature rather than a coincidence to be
 * tidied away — a Widget watching a saved favourite maps 1:1 onto a live target, so the two must not
 * drift into two spellings. The name stays `favorite` because ADR-062's stored-preferences migration
 * keys on it; renaming to a concept-level name would be a data migration wearing a refactor's clothes.
 *
 * **Exactly one `|`.** This is the one id form where the naive split is not merely untidy but
 * wrong: `key.split('|')` destructured into `[stopId, routeId]` on a key carrying two pipes
 * yields a perfectly plausible pair and silently discards the rest — a corrupt entry then reads
 * as a *valid* favourite for a route the rider never saved. Neither half may contain a `|`, so
 * two pipes means corruption, and the honest answer is `null`. (The same reasoning rules out
 * "split on the first `|`", which is what `favoriteRouteKey`'s doc comment used to suggest.)
 *
 * Both halves come back opaque. A key saved against a legacy `P:` place is `null` here: it is
 * `expandLegacyFavoriteKey`'s to read, once, at migration.
 *
 * @spec ids#parseFavoriteRouteKey
 */
export function parseFavoriteRouteKey(key: string): FavoriteRouteKeyParts | null {
  const halves = splitFavoriteKey(key)
  if (halves === null) return null
  if (parseStopId(halves.stopId) === null || parseRouteId(halves.routeId) === null) return null
  return halves
}

function splitFavoriteKey(key: string): FavoriteRouteKeyParts | null {
  const halves = key.split(FAVORITE_SEP)
  if (halves.length !== 2) return null
  // See parseStopId.
  const [stopId, routeId] = halves as [string, string]
  return { stopId, routeId }
}

// ── Formatters ──────────────────────────────────────────────────────────────────────────────
// The minting side of the same grammar. These are the only places an id string is built, so the
// grammar has one implementation per direction rather than one per call site. They trust their
// arguments (canonical fields from the dataset builder); the corpus round-trips them through the
// parsers, which is what proves the two directions agree.

/** `KMB` + `18492910339E23AA` → `KMB:18492910339E23AA`.  *
 * @spec ids#formatStopId
 */
export function formatStopId(operator: OperatorId, rawId: string): string {
  return `${operator}${FIELD_SEP}${rawId}`
}

/**
 * `KMB`, `6`, `outbound`, `1` → `KMB:6:outbound:1`.
 *
 * `variant` is the service type, except for GMB, whose numbers repeat across regions (ADR-047): there it
 * is the operator's `route_id`, and passing `Route.serviceType` would give two routes one id.
 *
 * @spec ids#formatRouteId
 */
export function formatRouteId(
  operator: OperatorId,
  routeNo: string,
  bound: Bound,
  variant: string,
): string {
  return `${operator}${FIELD_SEP}${routeNo}${FIELD_SEP}${bound}${FIELD_SEP}${variant}`
}

/** A route-at-stop favourite key (ADR-032). `stopId` is the pole the rider saved, folded or not, and is
 *  never re-based onto the place it belongs to.
 *
 *  Also the identity of a live ETA reading: `packages/core/src/live.ts` keys readings with this, and
 *  `EtaRef` is the same tuple on the wire. One grammar for the pair, not two — see
 *  `parseFavoriteRouteKey`, and note the `|` is structural, which is what makes the key unambiguous
 *  where a `:`-joined one would collide with a route id's own fields.  *
 * @spec ids#formatFavoriteRouteKey
 */
export function formatFavoriteRouteKey(stopId: string, routeId: string): string {
  return `${stopId}${FAVORITE_SEP}${routeId}`
}

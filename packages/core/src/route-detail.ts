import {
  type EtaLabelParts,
  type EtaUrgency,
  estimateChildFare,
  estimateElderlyFare,
  etaLabelParts,
  etaUrgency,
  etaView,
  fareRange,
  fareStages,
  formatFare,
  formatFareRange,
  formatFrequency,
  formatHeadway,
  formatInterval,
  formatJourney,
  formatServiceHours,
  formatServiceTime,
  isStale,
  joyYouEligible,
  newestBoard,
} from './eta'
import { formatDistance, routeDistanceM } from './geo'
import { formatFavoriteRouteKey } from './ids'
import { CLIENT_POLICY_DEFAULTS } from './policy'
import { type BusMarker, inferBusMarkers } from './route-position'
import {
  NAMED_DAYS,
  nextServiceStart,
  type ServiceLabels,
  serviceStartText,
  timetableDay,
} from './service-hours'
import { displayName, type StopCardName } from './stop-card'
import { loopVia, splitStopCode, titleCaseName } from './stop-name'
import type {
  Eta,
  EtaReport,
  FreqPattern,
  I18nText,
  Locale,
  OperatorId,
  ResolvedClientPolicy,
  RouteDetail,
  RouteServiceInfo,
} from './types'

// The rules the route-detail screen used to hold inline. They are judgements about what a rider is
// told — which arrivals count, which bus is worth a token, what the two ends of a route are called —
// so they are the kind of thing that has to be hand-ported to Swift and Kotlin rather than generated
// from a schema (ADR-052 context, kind 2). Living in a `.tsx` file made them invisible to every
// platform but this one.
//
// `@spec <module>#<export>` below means: that export's behaviour is pinned by the language-neutral
// JSON corpus at `../spec/<module>.spec.json`, group `<export>`. Change a rule and you edit the
// corpus; every platform's suite then goes red until it has been ported.
// `scripts/check-spec-coverage.mjs` fails a tagged export with no corpus **and** a corpus with no tag.

/**
 * Upcoming (not-yet-departed) arrivals at a stop, capped at `maxArrivals`.
 *
 * Order is the feed's, not ours: the operators publish soonest-first and the rest of the app
 * (`dedupeEtas`, the soonest-arrival scan behind the bus tokens) already reads `arrivals[0]` as the
 * next bus. Sorting here would hide a feed that had stopped doing that from the one place a rider
 * would notice it.
 *
 * The cap is the served `ClientPolicy.maxArrivals` (ADR-053), defaulting to the shipped value. It was
 * a module constant here until Wave 3, which was already one improvement on the `.slice(0, 3)` that
 * lived in the screen — but it still meant the number could only change in a store release, while two
 * other screens answered the same question differently.
 *
 * @spec route-detail#upcoming
 */
export function upcoming(
  arrivals: string[] | undefined,
  now: number,
  maxArrivals: number = CLIENT_POLICY_DEFAULTS.maxArrivals,
): string[] {
  return (arrivals ?? []).filter((a) => !etaView(a, now).hasDeparted).slice(0, maxArrivals)
}

/**
 * How soon a bus at the origin must be leaving before it earns a token on the rail.
 *
 * Every journey on this route starts at stop 0, so the origin *always* has a bus sitting on it —
 * the feed reports the next departure long before anyone boards it. Drawn faithfully, that is a
 * token permanently parked on the first node: not information, just furniture, and worse, it reads
 * as a bus the rider could catch. Two minutes is the point at which "there is a bus at the
 * terminus" turns into "a bus is about to leave", which is the only version of the fact a rider can
 * act on. It is a judgement about honest presentation (ADR-008), not a property of the data, so it
 * is named and pinned rather than inlined as a constant nobody can find.
 */
export const ORIGIN_BUS_DEPARTS_WITHIN_SEC = 120

/**
 * The markers worth drawing on the rail: every inferred bus except one still parked at the origin.
 *
 * `markers` and `soonest` must be the same pair passed to `inferBusMarkers` — the suppression reads
 * stop 0's arrival to decide about stop 0's marker, so two different arrays would let the rail show
 * a bus judged against somebody else's clock reading.
 *
 * A marker at index 0 with **no** arrival behind it cannot come out of `inferBusMarkers` (it only
 * emits a marker where a live reading exists), but it is suppressed anyway: there is no departure
 * time, so there is nothing to be within two minutes of, and inventing a token from an absent
 * reading is the failure this whole rule is about.
 *
 * @spec route-detail#visibleBusMarkers
 */
export function visibleBusMarkers(
  markers: BusMarker[],
  soonest: Array<string | null>,
  now: number,
): BusMarker[] {
  return markers.filter((m) => {
    if (m.toIndex !== 0) return true
    const first = soonest[0]
    if (!first) return false
    return etaView(first, now).seconds <= ORIGIN_BUS_DEPARTS_WITHIN_SEC
  })
}

/** A route's own end labels, as the payload carries them. Structural, so a `Route` satisfies it. */
export interface RouteEnds {
  origin: I18nText
  destination: I18nText
}

/**
 * The far end of a route as the header should announce it: a terminus to name, or a loop to
 * describe. A circular route has no second terminus — `via` is the turnaround place, and the caller
 * wraps it in its own words (`circularVia` in `@nextbus/i18n`), because the kernel holds no prose.
 */
export type RouteTerminus = { kind: 'terminus'; name: string } | { kind: 'circular'; via: string }

/** Both ends of a route, ready for the header card. `origin` is the boarding terminus. */
export interface RouteHeaderNames {
  origin: string
  destination: RouteTerminus
}

/** Full stop name, cleaned for display: the trailing operator stop code split off, title-cased. */
function cleanStopName(name: string): string {
  return titleCaseName(splitStopCode(name).label)
}

/**
 * The two ends of a route, for the header card.
 *
 * Prefers the route's own names, the ones a list of routes shows, so the header repeats the row the
 * rider tapped. They are also far shorter: a terminus stop is often named after its whole address. The
 * first and last stops are only the fallback for a name the operator left blank.
 *
 * Circular routes loop back to where they started, so the first and last stops are the same place
 * and a faithful "A → A" tells the rider nothing. The loop is flagged in the destination name
 * itself, HK-style ("TAI KOK TSUI (CIRCULAR)" / "大角咀(循環線)"), so we detect it there and hand
 * back the turnaround place for a "Circular via …" line instead (ADR-046).
 *
 * @spec route-detail#routeTerminusNames
 */
export function routeTerminusNames(
  stopNames: I18nText[],
  route: RouteEnds | undefined,
  locale: Locale,
): RouteHeaderNames {
  const named = (own: I18nText | undefined, stop: I18nText | undefined): string => {
    if (own?.[locale]) return titleCaseName(own[locale])
    return stop ? cleanStopName(stop[locale]) : ''
  }
  const origin = named(route?.origin, stopNames[0])
  const via = route && loopVia(route.destination, locale)
  if (via !== undefined) return { origin, destination: { kind: 'circular', via } }
  const name = named(route?.destination, stopNames[stopNames.length - 1])
  return { origin, destination: { kind: 'terminus', name } }
}

// ── The whole screen, in one call (WP6-6) ──────────────────────────────────────────────────────
//
// Everything above is a *rule*; `routeDetailView` is the **composition** of those rules into the thing a
// renderer draws — the same move WP4-0 made for `stopCardView`, WP6-3a for `placeDetailView` and WP6-5a for
// `searchView`, and for the same reason: until now the composition lived in `apps/mobile/app/route/[id].tsx`
// and two leaf components, reachable only by rendering a React tree, so a second renderer could only
// re-implement it and a re-implementation looks right on the day it is written.
//
// **Sixteen decisions, which is the most any screen in this app has held.** `proposals/04` picked Place
// detail as *"the most domain rules in the app"* and Place detail had nine; this screen has:
//
//   1. which row is the boarding anchor — and that a direction flip **drops** it, because the reverse
//      serves the opposite kerbs and the stop the rider arrived at is not on it;
//   2. each row's soonest *upcoming* arrival, which is what the bus inference is fed;
//   3. which inferred buses earn a token (`visibleBusMarkers` over that same array);
//   4. **where each token sits** — on a node, or midway along the segment leading into one — including the
//      rule that an origin bus is always on the node, because stop 0 has no segment leading into it;
//   5. the sectional fare span across the boarding stops;
//   6. which rows are the rider's saved routes *at that pole*;
//   7. what the two ends of the route are called, and whether it is a loop;
//   8. what the header reads at rest and once collapsed — two compositions that lived in `RouteHeader`;
//   9. each row's display name, code split off and title-cased;
//  10. each row's arrivals, capped by served policy, with their readouts;
//  11. first/last, which decide whether the rail draws a connector above or below;
//  12. the straight-line route distance;
//  13. the tapped stop's name for the action sheet — which was `titleCaseName(splitStopCode(…).label)`, a
//      **second spelling of `displayName`'s answer in the same file** (see `RouteStopRowView.name`);
//  14. which static facts exist, in what order, and the fare's fallback from a span to the origin fare;
//  15. whether a reverse direction exists at all, which is the toggle's whole existence;
//  16. what a bus token is *called* — see `RailBus.label`, which is the finding this row turned up.
//
// **Words the kernel composes with are injected, never imported** (ADR-054: core owns the rule, i18n owns
// the word) — the same shape `PlaceDetailLabels` uses.

/** Which static fact a pill carries. `stops` is a navigation affordance, never a sheet (ADR-044). */
export type RouteFactKey = 'fare' | 'times' | 'stops'

/** One pill in the static-facts strip: the fact it names, its value, and an optional qualifier. */
export interface RouteFact {
  key: RouteFactKey
  /** Ready to print — "$13.4 → $6.9", "10 – 25 min · 05:30 – 00:15", "24 stops". */
  value: string
  /** The value in full, for a screen reader, where it is shortened: "every 10 – 25 min · 05:30 – 00:15". */
  spoken?: string
  /** The holiday fare, where upstream publishes a different one. Never a second pill. */
  note?: string
}

/** One arrival slot on a stop row. */
export interface RouteStopArrival {
  /**
   * The arrival's own timestamp. **Never displayed** — it is the identity a renderer keys the slot on, so
   * a bus keeps its place when the round refreshes rather than the third time sliding into the first
   * slot's box. The RN row already keyed on it; declaring it here is what stops the DOM row keying on an
   * array index and getting a different animation for the same data.
   */
  iso: string
  /** The figure and its unit, or the status word — never a fabricated sub-minute number (ADR-008). */
  label: EtaLabelParts
  /** What it means. A renderer maps this to its own colour system; it is never a colour. */
  urgency: EtaUrgency
  /** Old enough to say so. Shared by every slot on the row, because staleness is the *board's*. */
  stale: boolean
}

/** One stop on the vertical schematic. */
export interface RouteStopRowView {
  seq: number
  /**
   * The **raw** pole id this row names — the key a favourite is saved under (ADR-042), the target of
   * `?pole=` when the rider opens the place, and the id `saved` was tested against.
   */
  stopId: string
  /**
   * The stop's name, title-cased with its printed code split off (ADR-034).
   *
   * `name.label` is also what the action sheet's title is: the RN screen computed that separately as
   * `titleCaseName(splitStopCode(s.stop.name[locale]).label)`, which is `displayName`'s definition
   * inlined — one answer written twice, eleven lines apart, in the file that also passed the *other*
   * spelling to the row. Neither was wrong; that is precisely the problem, because the day one of them
   * grows a rule the other does not is the day the sheet and the row disagree about a stop's name.
   */
  name: StopCardName
  /** Up to `policy.maxArrivals` upcoming readouts, soonest first. Empty when there is no reading. */
  arrivals: RouteStopArrival[]
  /**
   * Boarding fare here, HK$ decimal string, **as the wire carries it** — compared, never displayed.
   *
   * Two fields for one thing, and each has a job the other cannot do: `fareStages` groups contiguous runs
   * by comparing this value, so it must stay the raw decimal, while `fareLabel` is what a rider reads. It is
   * the same split `RouteStopArrival` makes between `iso` (an identity) and `label` (a reading), and the
   * same one `poleNameKey` makes with its *"compared, never displayed"*.
   */
  fare?: string
  /**
   * The printed fare, `$` and all — `formatFare`'s answer.
   *
   * The prefix is a composition, and a composition is exactly what the kernel owns: `RouteFact.value`
   * already arrives formatted for the same reason. It also makes the row projectable, which the raw value is
   * not: a spec cannot express `formatFare`, so a projection reading `fare` would expect `18.9` where every
   * renderer draws `$18.9` — a divergence the spec would report against both of them.
   */
  fareLabel?: string
  /** The stop the rider opened this route from, so the row is emphasised and scrolled to. */
  here: boolean
  /** First / last in the sequence — which rail connectors this row draws. */
  first: boolean
  last: boolean
  /** This route, saved at this pole (ADR-042) — the node gets a star. */
  saved: boolean
  /**
   * **We could not ask about this kerb** — so an empty `arrivals` here is not "no bus due" (ADR-116).
   *
   * Absent in every case but one: a live route watch asks each of the route's 13–41 poles separately, so
   * one board can refuse while the rest answer, and `applyLiveEtasToRouteDetail` puts that pole in the
   * payload's `failed`. The server never populates it — a route is fetched in one upstream call, which is
   * what `liveArrivals` says once for the whole screen — so on an HTTP-only render this is always absent.
   *
   * A row and not the screen, deliberately: `liveArrivals` cannot express "38 of 41 answered" and would
   * have to choose between claiming the screen has no times (false for 38 rows) and saying nothing (false
   * for 3). It is the same distinction `StopCardView.incomplete` (ADR-077) and `routeStopBoard`'s
   * `incomplete` (ADR-115) already draw, at the one granularity a live round actually has.
   *
   * **Only when the screen is not already saying it**, which is the half a review found missing. A round in
   * which *every* pole refused leaves `liveArrivals` standing — correctly, nothing was answered — and
   * marking all 41 rows as well would print one sentence 42 times down a screen, which is exactly what
   * `noLiveBoard`'s own invariant forbids ("34 copies of one sentence is not more honest than one"). So the
   * row speaks only when the screen is silent.
   *
   * **It can sit beside a reading, and that is not a contradiction.** `retainFailedPoles` keeps a refused
   * pole's *previous* times rather than blanking the row (ADR-073), so the honest render is the ageing time
   * **and** the sentence: the reading is real, and we could not re-ask. A renderer that showed only one of
   * the two would be dropping either the rider's last known time or the reason it is not moving.
   */
  incomplete?: boolean
}

/**
 * A bus on the rail, positioned by stop index rather than by pixel.
 *
 * **Which node a bus is at is content; where that node is on screen is geometry.** That line is what
 * lets one declaration serve a 52 px RN rail and a DOM list whose rows measure themselves: the kernel
 * says *"between stops 7 and 8"* and each renderer turns that into a y.
 */
export type RailBus =
  | {
      kind: 'node'
      /** The stop it is standing at. */
      index: number
      label: string
    }
  | {
      kind: 'segment'
      /** The stop behind it and the stop ahead — it is drawn midway between their nodes. */
      from: number
      to: number
      label: string
    }

/** What the header shows, and the journey said on one line. */
export interface RouteJourneyHeader {
  operator: OperatorId
  routeNo: string
  /** The boarding terminus, title-cased. */
  origin: string
  /** The far end, as a finished sentence: a terminus name, or the caller's "Circular via …" line. */
  destination: string
  /** A loop: no second terminus to name, and no direction toggle (ADR-046). */
  circular: boolean
  /** The whole journey on one line, for a page title or a screen reader. */
  label: string
  /**
   * **The sequence numbers of the two ends** — the figures the schematic prints in its first and last
   * node, so a header that draws those two nodes draws the same numerals the list does.
   *
   * Here rather than read off `stops[0]` and `stops[stops.length - 1]` by whoever is drawing, for the
   * reason this interface exists at all: a renderer that indexes the list itself is a renderer that can
   * disagree with it, and the wire's `seq` is **not** the array index (a payload whose sequence does not
   * start at 1 is a real thing, ADR-162). Absent together when the payload carries no stop sequence —
   * which is the same emptiness `origin` and `destination` answer by naming nothing.
   */
  originSeq?: number
  /**
   * **Absent on a loop whose turning point we can name** — see `viaSeq`. A circular route's last row is
   * the same pole as its first, so a figure against its *far end* is a number for a place that is not one.
   */
  destinationSeq?: number
  /**
   * **Where a loop turns**, as a sequence number — the row whose name is the place the operator names the
   * route after (KMB 284 is *"RAVANA GARDEN (CIRCULAR)"*, and Ravana Garden is its **stop 6**, not its
   * stop 12).
   *
   * This is the fact a circular header was getting wrong: it printed the last row's figure, 12, beside
   * the words *"Circular via Ravana Garden"*, so the number and the words named different places. A loop
   * has one terminus, visited twice, and one turning point; the turning point is what a rider wants and
   * what the schematic can point at.
   *
   * Absent when no row's name matches the operator's label — a real outcome, not an error, since the two
   * come from different upstream fields and need not agree. A renderer with no `viaSeq` falls back to the
   * two-terminus form, which is what the header did before this existed.
   */
  viaSeq?: number
  /**
   * The opposite direction's route id, where the dataset carries one.
   *
   * Absent **is** the answer to "should there be a toggle" — the RN screen spelled that
   * `canReverse={!!reverse}` beside a separate `flip` closure reading the id, so the control's existence
   * and the id it navigates to were two facts a renderer could get out of step. One field, and a renderer
   * that has nothing to flip to draws nothing.
   */
  reverseId?: string
}

/**
 * One board's readings, as row slots — the **one** place a route arrival is turned into text.
 *
 * Private on purpose and shared by two callers: every stop row on the schematic, and the board the action
 * sheet fetches on demand for a single stop (`routeStopBoard`). The sheet's own docblock records what
 * happens when this sort of thing is written twice — `displayName` was inlined eleven lines from its own
 * call and the sheet and the row could have disagreed about a stop's *name*. A time is worse: they would
 * disagree about a bus.
 *
 * Staleness is the **board's**, not the arrival's: one `dataTimestamp` per board, so every slot dims
 * together. A per-slot answer would make the third time look fresher than the first.
 */
function arrivalsFrom(
  eta: Eta | null | undefined,
  now: number,
  locale: Locale,
  policy: ResolvedClientPolicy,
): RouteStopArrival[] {
  const stale = eta ? isStale(eta, now, policy.staleAfterMs) : false
  return upcoming(eta?.arrivals, now, policy.maxArrivals).map((iso) => ({
    iso,
    label: etaLabelParts(iso, now, locale, policy.dueUnderSec),
    urgency: etaUrgency(iso, now, policy),
    stale,
  }))
}

/**
 * This route's next arrivals at **one** pole, read out of that pole's own board.
 *
 * The Route screen shows per-stop times for KMB and LWB only, because those are the operators with a bulk
 * route-eta feed; on Citybus and GMB `liveArrivals` is `perStopOnly` and every row is blank (ADR-114). Their
 * *per-pole* boards answer perfectly well though, so a rider who taps one stop can be told about that stop —
 * which is what the action sheet does, for the cost of one call about the thing they just asked about.
 *
 * Three decisions, and they are here rather than in a renderer because two renderers would answer the third
 * one differently:
 *
 *  1. **The formatting is the row's**, via `arrivalsFrom`, so a time in the sheet reads exactly as it would
 *     in the list.
 *  2. **`incomplete` is `failed`'s**, not an empty list's. A pole whose board did not answer has no readings
 *     *and* nothing due, and those are different sentences (ADR-077). Without this the sheet would say "no
 *     bus due" about a board that refused us — the same conflation ADR-114 just removed one level up.
 *  3. **Which reading belongs to this pole.** A board is requested for a pole and the server may resolve
 *     that id to a *place* whose alias table promotes it (ADR-042), so a report can carry two readings for
 *     one route at two kerbs — and on a schematic those are different rows. So: the reading whose `stopId`
 *     matches exactly, or — when the route has exactly one reading in the report — that one, because a
 *     single reading is unambiguously the answer to the question we asked. Never a guess between two.
 *
 * @spec route-detail#routeStopBoard
 */
export function routeStopBoard(
  report: EtaReport | undefined,
  opts: {
    poleId: string
    routeId: string
    now: number
    locale: Locale
    policy?: ResolvedClientPolicy
  },
): { arrivals: RouteStopArrival[]; incomplete: boolean } {
  const policy = opts.policy ?? CLIENT_POLICY_DEFAULTS
  if (report === undefined) return { arrivals: [], incomplete: false }
  const eta = routeStopEta(report, { poleId: opts.poleId, routeId: opts.routeId })
  return {
    arrivals: arrivalsFrom(eta, opts.now, opts.locale, policy),
    // Named for the pole we asked about, so a place-wide failure list does not make one kerb's silence
    // look like an outage at another.
    incomplete: (report.failed ?? []).some((f) => f.stopId === opts.poleId),
  }
}

/**
 * **Which reading in a report belongs to this route at this pole** — decision 3 of `routeStopBoard`,
 * now a function of its own because a second caller needs the *reading* and not only its times.
 *
 * A board is requested for a pole and the server may resolve that id to a **place** whose alias table
 * promotes it (ADR-042), so one report can carry two readings for one route at two kerbs — and those are
 * different rows on a schematic. The rule, unchanged: the reading whose `stopId` matches exactly, or —
 * when the route has exactly one reading in the report — that one, because a single reading is
 * unambiguously the answer to the question we asked. **Never a guess between two.**
 *
 * Extracted for `watchView`, which needs the `Eta` itself: the pill's honesty cue is whether the lead time
 * is a *timetable* rather than a sighting (`remarkKind`), and that lives on the reading, not on its
 * formatted slots. Restating the selection there would have been the failure `arrivalsFrom`'s own docblock
 * warns about one level down — two callers disagreeing about **which bus** rather than about a name.
 *
 * @spec route-detail#routeStopEta
 */
export function routeStopEta(
  report: EtaReport | undefined,
  opts: { poleId: string; routeId: string },
): Eta | undefined {
  if (report === undefined) return undefined
  const forRoute = report.etas.filter((e) => e.routeId === opts.routeId)
  const exact = forRoute.find((e) => e.stopId === opts.poleId)
  const only = forRoute.length === 1 ? forRoute[0] : undefined
  return exact ?? only
}

/** What a renderer needs to draw the Route screen, with nothing left to decide. */
/**
 * What kind of vehicle a route runs, as far as the operator lets us say.
 *
 * **Two words, because two is what the data supports.** A Green Minibus route is a light bus; everything
 * else this app serves is drawn as *a bus*. It is deliberately not a taxonomy of chassis: NLB and MTR Bus
 * run single-deckers in reality, and calling them `bus` overstates the deck count — but the alternative is
 * a third word the feed cannot justify, and the decker has been this app's glyph for *a bus* since Wave 1
 * (`docs/09` §8). The overstatement is recorded rather than fixed.
 *
 * **Why this is the kernel's and not the renderer's.** It is one line, and it is exactly the line two gates
 * forbid a view from writing: `check-no-derivation` bans a renderer selecting on data, and
 * `check-no-adhoc-id-parsing` bans reaching into an id for the operator. So the kernel names the vehicle
 * and each renderer maps that name to a drawing — the same shape as `etaUrgency` naming a band and each
 * renderer owning its own colour for it (ADR-053).
 *
 * **Unknown operators degrade to `bus`**, which is ADR-051's rule applied here: the id grammar is shape and
 * not vocabulary, so the day a fifth operator ships, a client that has never heard of it must draw
 * *something* rather than nothing. A closed list would have made that day a blank rail.
 *
 * @spec route-detail#routeVehicle
 */
export function routeVehicle(operator: OperatorId): RouteVehicle {
  return operator === 'GMB' ? 'minibus' : 'bus'
}

/** The vehicle a route runs — see `routeVehicle` for why there are only two. */
export type RouteVehicle = 'bus' | 'minibus'

export interface RouteDetailView {
  header: RouteJourneyHeader
  /** The static-facts strip, in pill order. Empty when the payload carries no service block at all. */
  facts: RouteFact[]
  /** The schematic, in sequence order. */
  stops: RouteStopRowView[]
  /** The buses on the rail, in route order. */
  buses: RailBus[]
  /**
   * The **freshest board this screen drew**, or `null` when it drew no readings at all — the data half of
   * the screen's freshness notice (`feedNotice`).
   *
   * The view's, not the screen's, because the view is what knows *which* boards it used: a route's rows can
   * carry readings of different ages, and "the newest one" is a fact about the list rather than about the
   * fetch. The other half — whether the network or our edge failed — is the screen's, and `feedNotice` joins
   * the two.
   */
  lastUpdatedIso: string | null
  /**
   * Which vehicle to draw for those buses — `routeVehicle`'s answer, carried so no renderer has to ask.
   *
   * On the view rather than on each `RailBus` because every bus on one route is the same vehicle: putting
   * it per-token would be the same fact repeated once per bus, and two renderers would eventually disagree
   * about which copy was authoritative.
   */
  vehicle: RouteVehicle
  /**
   * Where the boarding row is, or `-1`.
   *
   * A renderer needs the index and not only the row's own `here` flag, because the *second beat* of
   * ADR-043's reveal is a scroll to it — and "which row to scroll to" is a question about the list, not
   * about a row. `-1` is the ordinary state, not an error: the screen is reachable from search, from a
   * saved route and from a deep link, and it is also what a **flip** produces.
   */
  hereIndex: number
  /**
   * Straight-line-through-stops distance in metres, `0` when the sequence is too short to have one.
   *
   * Explicitly an estimate — a straight-line sum through the stops (ADR-044) — and it is the kernel's because
   * the alternative is two renderers summing the same haversines in two languages.
   */
  distanceM: number
  /**
   * Whether the per-stop readings on this schematic are a complete answer, and if not, why not (ADR-114).
   *
   * **`'answered'` where the wire says nothing**, which is the one piece of work this field does rather
   * than merely restating `RouteDetail.liveArrivals`: the wire omits the field when there is nothing to
   * report (the convention `failed` set — *"every board answered" and "we have nothing to say" should not
   * be the same bytes*), and a spec's `oneOf` discriminant has to be **total** or it throws. Turning
   * absence into a named arm here is what lets `route-detail.spec.json` declare all three.
   *
   * Every stop having `eta: null` is not a statement that no bus is due — it is also what a route nobody
   * asked about looks like, and telling those apart is the whole of this field. A renderer says it **once
   * for the screen**, never per row: a rider cannot act on *which* rows, and 34 copies of one sentence is
   * not more honest than one.
   */
  liveArrivals: 'answered' | 'unavailable' | 'perStopOnly'
}

/** The words this view composes with, supplied by the caller's catalogue. */
export interface RouteDetailLabels {
  /** The whole "N stops" phrase, not the noun — the plural rule is the catalogue's (ADR-054). */
  stopCount: (n: number) => string
  /** The qualifier on a holiday fare, e.g. "hol". */
  holiday: string
  /** "via Ravana Garden": where a loop goes, beside an icon that says it is one. */
  via: (place: string) => string
  /** The same for a screen reader, which has no icon. */
  circularVia: (place: string) => string
  /**
   * What a bus token is called, given the stop it is heading to.
   *
   * **This label is the finding of WP6-6, and it came out of the spec format rather than out of the
   * screen.** A component spec's vocabulary is *text*; a bus token is a disc with a glyph in it, so the
   * conformance walker cannot see one at all. The honest fix is not to exempt the tokens — it is that a
   * graphic carrying information a rider acts on needs an accessible name, which ADR-075 puts squarely on
   * the identity side (*"every element's role and its label content"*). `BusToken` had none:
   * `pointerEvents` is `none`, there is no `accessibilityLabel`, and the screen's signature element was
   * invisible to a screen reader. Naming it makes it projectable *and* closes the accessibility hole,
   * which is the same fix.
   */
  busApproaching: (stop: string) => string
  /** …and the same for one standing at a stop, which is a different fact and a different sentence. */
  busAtStop: (stop: string) => string
}

export interface RouteDetailOptions {
  locale: Locale
  /** The clock, as an explicit argument — every readout below is derived against it. */
  now: number
  policy?: ResolvedClientPolicy
  labels: RouteDetailLabels
  /**
   * The **pole** the rider opened this route from, if any — a row's own `stopId`, never a place's id,
   * which names one pole of several and is often not the one this route calls at.
   */
  arrivedFromStop?: string
  /**
   * True once the rider has flipped direction, which **drops the anchor**.
   *
   * A separate flag rather than "did `arrivedFromStop` match anything", because the two are different
   * facts and the difference is visible: a route whose reverse happens to serve the same pole would
   * otherwise keep an anchor that no longer means what it meant. Once flipped, the stop the rider
   * arrived at belongs to the direction they left.
   */
  flipped?: boolean
  /** The rider's saved route-at-stop keys, verbatim from the store. */
  savedRouteKeys?: readonly string[]
}

/**
 * The Route screen's content, derived once.
 *
 * @spec route-detail#routeDetailView
 */
export function routeDetailView(detail: RouteDetail, opts: RouteDetailOptions): RouteDetailView {
  const { locale, now, labels } = opts
  const policy = opts.policy ?? CLIENT_POLICY_DEFAULTS
  const { route, stops } = detail

  const ends = routeTerminusNames(
    stops.map((s) => s.stop.name),
    route,
    locale,
  )
  // Narrowed on the union itself rather than on a `circular` boolean, so the two cannot drift apart: the
  // flag and the sentence are read from one discriminant.
  const far = ends.destination
  const circular = far.kind === 'circular'
  const destination = far.kind === 'circular' ? labels.via(far.via) : far.name

  // The anchor, and the flip that drops it. `-1` for "no anchor" is the value the reveal's second beat
  // already tests against, kept rather than an `undefined` a renderer would have to remember to check.
  const hereIndex =
    opts.flipped === true ? -1 : stops.findIndex((s) => s.stop.id === opts.arrivedFromStop)

  const saved = new Set(opts.savedRouteKeys ?? [])
  // The kerbs the round could not ask about, as a set, so a 41-row walk is not 41 array scans. Read from
  // the payload rather than passed in as an option: it arrives on the same document the readings do, which
  // is what keeps a failure from outliving the round that produced it (`applyLiveEtasToRouteDetail`).
  //
  // **Empty while the screen is speaking.** `liveArrivals` present means the screen draws its own one-line
  // notice, and a round in which every pole refused is exactly that case — so marking the rows too would
  // print the same sentence once per row underneath it. See `RouteStopRowView.incomplete`.
  const refused = new Set(
    detail.liveArrivals === undefined ? (detail.failed ?? []).map((f) => f.stopId) : [],
  )
  const rows: RouteStopRowView[] = stops.map((s, i) => {
    return {
      seq: s.seq,
      stopId: s.stop.id,
      name: displayName(s.stop.name[locale]),
      arrivals: arrivalsFrom(s.eta, now, locale, policy),
      ...(s.fare === undefined ? {} : { fare: s.fare, fareLabel: formatFare(s.fare) }),
      here: i === hereIndex,
      first: i === 0,
      last: i === stops.length - 1,
      saved: saved.has(formatFavoriteRouteKey(s.stop.id, route.id)),
      // Only when true, so an HTTP-only render is byte-identical to what it always was — which is what the
      // 18 existing corpus rows and both renderers' 19 projected states are measured against.
      ...(refused.has(s.stop.id) ? { incomplete: true } : {}),
    }
  })

  // The bus inference and its suppression read the **same** array, which is `visibleBusMarkers`' own
  // documented requirement: two different arrays would let the rail show a bus judged against somebody
  // else's clock reading. Composing them here is what makes that unrestatable.
  const soonest = stops.map((s) => upcoming(s.eta?.arrivals, now, policy.maxArrivals)[0] ?? null)
  const byTarget = new Map(
    visibleBusMarkers(inferBusMarkers(soonest, now), soonest, now).map((m) => [m.toIndex, m]),
  )
  // Walked over the **rows** rather than over the markers, which is what puts the tokens in route order
  // and — the reason it is written this way — leaves no dead branch. Mapping the markers instead needs a
  // `rows[m.toIndex] === undefined` guard to get a name to label the token with, and that arm is
  // unreachable by construction: `inferBusMarkers` only ever emits an index of the array it was handed.
  // The 100 % branch threshold refuses an unreachable arm, correctly — it is the same finding as
  // WP6-3a's `?? []`, and the same shape fixes it, because here "no marker for this row" is the
  // ordinary case.
  const buses = rows.flatMap((row, i) => {
    const marker = byTarget.get(i)
    return marker === undefined ? [] : [railBus(marker, row.name.label, labels)]
  })

  // Whichever pole answered most recently is what "last updated" means to a rider looking at the whole
  // schematic. `newestBoard` is the one rule; this is only the payload adapter for it.
  const lastUpdatedIso = newestBoard(stops.map((st) => st.eta?.dataTimestamp))

  // The two ends of the sequence, for the header's nodes. `at(-1)` rather than an index expression so an
  // empty list is `undefined` rather than a lookup at -1.
  const firstRow = rows[0]
  const lastRow = rows.at(-1)
  // …and, on a loop, the row it turns at — which takes the second node's place (see `viaSeq`).
  const viaSeq = far.kind === 'circular' ? loopViaSeq(rows, far.via) : undefined

  return {
    lastUpdatedIso,
    vehicle: routeVehicle(route.operator),
    header: {
      operator: route.operator,
      routeNo: route.routeNo,
      origin: ends.origin,
      destination,
      circular,
      // A loop's far end is already a sentence about the whole journey ("Circular via Tai Kok Tsui"), so
      // naming the origin before it would read as travelling *to* the loop rather than around it.
      label:
        far.kind === 'circular' ? labels.circularVia(far.via) : `${ends.origin} – ${destination}`,
      // The rows' own numerals, taken from the rows rather than counted here — `rows` is already the
      // stop list this view hands over, and its `seq` is the wire's.
      ...(firstRow === undefined ? {} : { originSeq: firstRow.seq }),
      // **A loop that knows where it turns has no second terminus to number.** The two are mutually
      // exclusive by construction rather than by a renderer's choice: whichever is present is the figure
      // the second node carries.
      ...(lastRow === undefined || viaSeq !== undefined ? {} : { destinationSeq: lastRow.seq }),
      ...(viaSeq === undefined ? {} : { viaSeq }),
      ...(detail.reverse === undefined ? {} : { reverseId: detail.reverse.id }),
    },
    facts: routeFacts(route.service, stops, locale, labels),
    stops: rows,
    buses,
    hereIndex,
    distanceM: routeDistanceM(stops.map((s) => s.stop.location)),
    // Absence is an answer here and it is the *good* one — see the field's own note. `?? 'answered'` is
    // therefore not a defensive default; it is the wire's convention being read.
    liveArrivals: detail.liveArrivals ?? 'answered',
  }
}

/**
 * A marker, placed and named.
 *
 * The **origin exception** is the one rule here a renderer would plausibly get wrong, and the RN screen
 * spelled it `m.atStop || m.toIndex === 0`: stop 0 has no segment leading into it, so a bus heading to it
 * has nowhere to be but on the node. `visibleBusMarkers` has already decided *whether* an origin bus is
 * drawn at all (it must be nearly leaving — `ORIGIN_BUS_DEPARTS_WITHIN_SEC`); this decides only where the
 * one that survived goes.
 */
function railBus(marker: BusMarker, name: string, labels: RouteDetailLabels): RailBus {
  if (marker.atStop || marker.toIndex === 0) {
    return { kind: 'node', index: marker.toIndex, label: labels.busAtStop(name) }
  }
  return {
    kind: 'segment',
    from: marker.toIndex - 1,
    to: marker.toIndex,
    label: labels.busApproaching(name),
  }
}

/**
 * The static-facts strip: fare · frequency · hours · stop count, in that order, skipping what the
 * dataset does not carry (ADR-036, the **Static** honesty tier).
 *
 * Three decisions that were inside `RouteMeta.tsx`, where a second renderer would have had to find them:
 *
 *  · **the fare falls back from the sectional span to the origin's full fare.** A route whose stops carry
 *    no per-stop fares still has one number worth printing, so it stands in for the
 *    range. `wholeRouteStage` is the other half of this decision and reads the same field: whatever this pill falls back to, the sheet behind it opens
 *    with, or the rider taps a fare and is shown nothing;
 *  · **the holiday fare is a note on the fare pill, never a pill of its own**, and only where upstream
 *    published a different one;
 *  · **no service block at all means no strip**, which is a real state: the dataset has routes with no
 *    service facts and a strip of nothing is furniture.
 *
 * Whole-route journey time is deliberately absent (`service.journeyMin` exists): it is an origin→terminus
 * figure with little to say to a rider boarding mid-route, and it is shown in the overview sheet instead.
 */
function routeFacts(
  service: RouteServiceInfo | undefined,
  stops: RouteDetail['stops'],
  locale: Locale,
  labels: RouteDetailLabels,
): RouteFact[] {
  if (service === undefined) return []
  const fares = fareRange(stops.map((s) => s.fare))
  const fare = fares
    ? formatFareRange(fares)
    : service.fareFull
      ? formatFare(service.fareFull)
      : undefined
  const facts: RouteFact[] = []
  if (fare !== undefined) {
    facts.push({
      key: 'fare',
      value: fare,
      ...(service.fareFullHoliday === undefined
        ? {}
        : { note: `${formatFare(service.fareFullHoliday)} ${labels.holiday}` }),
    })
  }
  const { headway, hours } = service
  const span =
    hours &&
    (headway === undefined && hours.start === hours.end
      ? formatServiceTime(hours.start)
      : formatServiceHours(hours))
  // One pill, because they open one sheet.
  const times = (often: string | undefined) =>
    [often, span].filter((part) => part !== undefined).join(DAY_SEPARATOR)
  const full = times(formatFrequency(service, locale))
  if (headway) {
    facts.push({ key: 'times', value: times(formatInterval(headway, locale)), spoken: full })
  } else if (full !== '') facts.push({ key: 'times', value: full })
  // A route with **no stops** gets no count pill rather than a "0 stops" one, which is the RN strip's
  // behaviour (`if (stopCount)`) preserved: zero stops is a broken payload, and printing it as a fact
  // states a route length we do not believe.
  if (stops.length > 0) facts.push({ key: 'stops', value: labels.stopCount(stops.length) })
  return facts
}

// ── The four fact sheets (WP6-6c) ──────────────────────────────────────────────────────────────
//
// `routeDetailView` hoisted the *strip*; these are the four surfaces a pill opens (ADR-044), and they were
// the last derivation left on this screen — 397 lines of `RouteFactSheets.tsx`, and the reason that file was
// deliberately absent from `check-no-derivation`'s `POLICED` list until now.
//
// Eight decisions lived there, and the pattern is the wave's: each looks like formatting and each is a
// judgement about what a rider is told. A **ninth** was added afterwards and had lived nowhere: what the
// fare timeline opens with when the per-stop fares are unreadable, which until then was nothing at all —
// see `wholeRouteStage`.

/** Which pill opened a sheet. The same three keys the strip carries, so a renderer switches once. */
export type RouteFactSheetKind = RouteFactKey

/** Which passenger class a concession figure is for. **A name, not a word** (ADR-054). */
export type ConcessionClass = 'child' | 'elderly'

/** Which whole-route figure a stat row states. A name, so the caller picks both word and glyph. */
export type RouteStatKind = 'stops' | 'journey' | 'distance'

/** One concession figure on a fare stage. */
export interface ConcessionFigure {
  class: ConcessionClass
  /** `$` included, a leading `~` where the operator's own rule is not known to us, and a dash for `notCovered`. */
  fare: string
  /** Which rule the figure follows, so a renderer can say it beside the figure. */
  rule: 'half' | 'aboutHalf' | 'atMostTwo' | 'fifth' | 'notCovered'
}

/** One step of the sectional fare, in the order the stops come. */
export interface FareStageRow {
  /**
   * The stops this price covers, 1-based and inclusive. `fromSeq` is also the row's identity.
   *
   * **Positions in the stop list, not the wire's `seq`** — `fareStages` numbers its stages from the array it
   * was handed, and the fallback stage below spans `1 … stops.length` for the same reason. A payload whose
   * sequence is offset (seq 5…9) numbers these 1…5 and still names the right boarding stops, which is what
   * `a-sequence-that-does-not-start-at-one-still-names-the-right-boarding-stops` measures.
   */
  fromSeq: number
  toSeq: number
  /** The adult fare, printed. */
  fare: string
  /** Where a rider boards to pay it — the stop's display name, the same one the schematic shows. */
  boardingStop: string
  /** The stops it covers, e.g. "Stops 2 – 6", in the caller's words. */
  span: string
  /** **Empty where the fare cannot be parsed, or is nothing at all.** */
  concessions: ConcessionFigure[]
  /** Present where the rider boards, absent elsewhere. */
  here?: true
}

/** One whole-route figure behind the stop-count pill. */
export interface RouteStatRow {
  stat: RouteStatKind
  value: string
  /**
   * True where the figure is an explicit estimate, so a renderer must say so.
   *
   * The route distance is a straight-line sum through the stops, which always understates the road — and
   * the `~` on the pill is what says so. **A surveyed line exists since ADR-151 and would measure this
   * exactly**, which is a real improvement and deliberately not taken here: the line arrives on a second
   * request that a route screen renders long before (ADR-152), so reading it would make a static fact wait
   * on a network round, and would make one route show two different distances depending on what had loaded.
   * The
   * journey time is the dataset's own origin→terminus figure. One is a guess and one is not, and a renderer
   * that treated them alike would either over- or under-claim. It is a flag rather than a `~` in the string
   * because the *caveat* is a whole sentence the catalogue owns, where the `~` on a concession fare is a
   * mark inside a figure.
   */
  estimate: boolean
}

/** Hong Kong's clock: whose timetables today and yesterday run to, Sunday being 0, and the minutes since midnight. */
interface HongKongClock {
  today: number
  yesterday: number
  minutes: number
}

/** Hong Kong has kept UTC+8 with no daylight saving since 1979. No clock in, none out. */
function hongKongClock(
  now: number | undefined,
  holidays: readonly string[] = [],
): HongKongClock | undefined {
  if (now === undefined) return undefined
  const localMinutes = Math.floor(now / 60_000) + HK_OFFSET_MIN
  const day = Math.floor(localMinutes / MINUTES_PER_DAY)
  return {
    today: timetableDay(day, holidays),
    yesterday: timetableDay(day - 1, holidays),
    minutes: localMinutes - day * MINUTES_PER_DAY,
  }
}

/** Does this pattern run on the day the rider is in? */
function runsToday(pattern: FreqPattern, clock: HongKongClock | undefined): boolean {
  return clock !== undefined && pattern.days[clock.today] === true
}

/**
 * **Is this the band a rider is standing in?**
 *
 * Two tests rather than one, and the second is the whole reason this is a function. A band may run past
 * midnight: the wire says so with an end before its start, or a start before the day's first bus. So at 01:00 on a Saturday the band
 * that is actually running is **Friday's** late one, and a check against today's pattern alone would mark
 * nothing at all on exactly the nights a rider most wants to know. So a band matches if it covers *now* on
 * a day this pattern runs, or covers *now + 24 h* on a day it ran yesterday.
 */
function runningNow(
  pattern: FreqPattern,
  band: { start: string; end: string },
  clock: HongKongClock | undefined,
): boolean {
  if (clock === undefined) return false
  const late = hhmmToMinutes(band.start) < hhmmToMinutes(pattern.first) ? MINUTES_PER_DAY : 0
  const start = hhmmToMinutes(band.start) + late
  const length = hhmmToMinutes(band.end) + late - start
  const end = start + (length < 0 ? length + MINUTES_PER_DAY : length)
  const covers = (minute: number) => minute >= start && minute < end
  return (
    (pattern.days[clock.today] === true && covers(clock.minutes)) ||
    (pattern.days[clock.yesterday] === true && covers(clock.minutes + MINUTES_PER_DAY))
  )
}

/**
 * `"07:30"` → 450, and `"25:35"` → 1535 — the wire's own convention, where a band may run past midnight.
 *
 * **A regex rather than a `split(':')`**, which is this file's established way of reading one of these
 * (`wrapPastMidnight` in `eta.ts` uses the same expression) and is also what keeps `check-no-adhoc-id-parsing`
 * honest: that gate reads a `split(':')` as somebody taking an id apart by hand, and a clock string happens
 * to share the delimiter. Its allowlist is empty and the goal is that it stays that way, so the answer is to
 * not write the shape rather than to excuse it.
 *
 * **No validation branch, deliberately.** A value that does not match yields `NaN` through the optional
 * chain, every comparison against `NaN` is false, and the band simply never matches — the same answer a
 * guard would produce, with no arm that only a hand-written fixture can reach.
 */
function hhmmToMinutes(hhmm: string): number {
  const parts = HHMM.exec(hhmm)
  return Number(parts?.[1]) * 60 + Number(parts?.[2])
}

/** `"HH:mm"`, with the hours allowed past 24 — `FreqBand`'s documented shape. */
const HHMM = /^(\d{1,3}):(\d{2})$/

const HK_OFFSET_MIN = 8 * 60
const MINUTES_PER_DAY = 24 * 60

/** One day's timetable: its first bus, how often they come between, and its last. */
export interface TimesDayRow {
  /** What this day is called — a named type, or the running days composed from the mask. */
  day: string
  first: string
  /** Absent where the first bus is the only one. */
  last?: string
  bands: Array<{
    /** The band's span, e.g. "07:00 – 09:30", or the times of departures that keep to no interval. */
    hours: string
    /** e.g. "every 10 – 15 min". Absent for departures that keep to no interval. */
    headway?: string
    /** Present only on the band that is running. */
    now?: true
  }>
  /** Present only on the rider's own day. */
  today?: true
}

/** What a renderer needs to draw one fact sheet, with nothing left to decide. */
export type RouteFactSheetView =
  | {
      kind: 'fare'
      /**
       * In stop order. The fare usually falls along the route, but on a cross-harbour or circular one it
       * may rise again.
       *
       * **One stage spanning the whole route is the fallback, not a malformed timeline** — it is what a route
       * whose per-stop fares are unreadable gets, carrying the same figure the pill that opened the sheet
       * showed (`wholeRouteStage`). A renderer draws it exactly as it draws any other stage; the sheet is
       * deliberately silent about *why* there is only one, because "we cannot describe this route's sections"
       * is not a sentence a rider can act on.
       */
      stages: FareStageRow[]
      /**
       * Which concession classes the legend explains, or empty for no legend at all.
       *
       * **Empty is a real state**: a route with no priceable fare anywhere — no readable per-stop fare *and*
       * no whole-route fare to fall back to — has no estimate to make, and a legend keyed to figures that are
       * not on screen is worse than none. The RN sheet spelled this
       * `stages.some((st) => estimateChildFare(st.fare) && estimateElderlyFare(st.fare))`, which is a decision
       * about what a rider is shown rather than a formatting step.
       *
       * It used to read "a GMB route whose fares upstream publishes as a non-numeric string", and that
       * example is now wrong: such a route falls back to its origin full fare and therefore *does* get a
       * legend. The state survived the fix; the only payload that reaches it did not.
       */
      concessions: ConcessionClass[]
      /** Where the rider boards and the index of the stage that prices it; the first stage's stop otherwise. */
      rider?: { seq: number; stop: string; stage: number }
      /** The last stop, where nobody boards. Absent where a stage already reaches it. */
      last?: { seq: number; stop: string }
      /** Some stage is listed at $0, which is what an operator publishes for changing buses. */
      free?: true
      /** Some figure is an estimate, and has a `~`. */
      estimates?: true
      /** The $2 Scheme leaves this route out. */
      notCovered?: true
    }
  | {
      kind: 'times'
      days: TimesDayRow[]
      /** The exact interval now, and the last bus of the day it belongs to. Absent when none is running. */
      now?: { headway: string; last: string }
      /** "from 06:00", "Mon 07:00": when it next sets off, where the timetable says it is not running. */
      next?: string
      /** Without `now`, today's hours; without a table, the route's. */
      span?: string
      /** The coarse range, where there is no table. */
      headway?: string
    }
  | { kind: 'stops'; stats: RouteStatRow[] }

/** The words this view composes with, supplied by the caller's catalogue. */
export interface RouteFactLabels {
  /** "Stops 2 – 6", or "Stop 1" where the two are the same. */
  stopSpan: (from: number, to: number) => string
  /** The names of days. */
  service: ServiceLabels
  /** "Daily". */
  daily: string
  /** For a pattern that says no days at all. */
  otherDays: string
}

// There is deliberately **no** `concession` label here, and the absence is the ADR-054 line drawn tightly: the
// kernel decides *which* passenger classes have a figure and *what that figure reads* (the `~` and the `$`),
// and it never joins their names to anything — so the word stays in each renderer's own table beside the glyph
// it belongs with. It was in this interface for one draft, unused, and `noUnusedFunctionParameters` said so.

export interface RouteFactSheetOptions {
  locale: Locale
  labels: RouteFactLabels
  /**
   * **The rider's clock**, in epoch milliseconds — read at the screen and handed in, never read in here.
   * The `kernel-nondeterminism` gate forbids the kernel its own clock, and the reason is not purity: a
   * sheet that reads the time is a sheet no corpus can pin, because every run of it is a different case.
   *
   * Optional, and its absence is a real answer rather than a default: a caller with no clock gets a table
   * with nothing marked, which is exactly what the sheet showed before this existed. Every corpus case
   * written before it is therefore still byte-identical.
   */
  now?: number
  /** The payload's own, `YYYY-MM-DD`: a public holiday runs to the Sunday timetable. */
  holidays?: readonly string[] | undefined
}

/**
 * One fact sheet's content, derived once.
 *
 * Takes the same `RouteDetail` payload the screen already has plus the view it already computed, because two
 * of the four sheets are about the **stop list** (the fare timeline's boarding names, the stop count) and two
 * are about the **service block**. Handing over the view rather than re-deriving from the payload is what
 * keeps the fare timeline naming its stages exactly as the schematic above it does — the failure WP6-6a found
 * when this file built a third list of its own.
 *
 * @spec route-detail#routeFactSheet
 */
export function routeFactSheet(
  kind: RouteFactSheetKind,
  view: RouteDetailView,
  service: RouteServiceInfo | undefined,
  opts: RouteFactSheetOptions,
): RouteFactSheetView {
  const { locale, labels } = opts
  if (kind === 'fare') return fareSheet(view, service, labels)
  if (kind === 'times') return timesSheet(service, opts)
  return { kind: 'stops', stats: routeStats(view, service, locale) }
}

function fareSheet(
  view: RouteDetailView,
  service: RouteServiceInfo | undefined,
  labels: RouteFactLabels,
): RouteFactSheetView {
  // The **raw** fares, which is why `RouteStopRowView` keeps both: `fareStages` groups contiguous runs by
  // comparing the decimal, and `fareLabel` is what is printed.
  const rows = view.stops
  const byPosition = new Map(fareStages(rows.map((row) => row.fare)).map((s) => [s.fromSeq, s]))
  // **Walked over the rows, and the stage looked up by POSITION rather than by `seq`.** Two reasons, and the
  // second is a bug this shape closes. `fareStages` numbers its stages from the *array* it was handed
  // (`fromSeq` is `index + 1`), while a row's `seq` is what the **wire** numbered it — the two agree on every
  // payload seen so far and a route whose sequence did not start at 1 would make them differ, at which point
  // a `find` by `seq` would name no stop at all and the timeline would print blank headings. And walking the
  // rows leaves no dead branch: "this row does not start a stage" is the ordinary case, where a `find` with a
  // `?? ''` fallback has an arm no payload can reach — the same finding as WP6-3a's `?? []`.
  const sectional: FareStageRow[] = rows.flatMap((row, index) => {
    const stage = byPosition.get(index + 1)
    if (stage === undefined) return []
    return [
      {
        fromSeq: stage.fromSeq,
        toSeq: stage.toSeq,
        fare: formatFare(stage.fare),
        // The name from the row itself, so the timeline and the schematic cannot name one stop two ways.
        boardingStop: row.name.label,
        span: labels.stopSpan(stage.fromSeq, stage.toSeq),
        concessions: concessionFigures(stage.fare, view.header),
      },
    ]
  })
  const stages = (
    sectional.length > 0 ? sectional : wholeRouteStage(rows, service, labels, view.header)
  ).map((stage) => {
    const boards = view.hereIndex + 1
    return stage.fromSeq <= boards && boards <= stage.toSeq
      ? { ...stage, here: true as const }
      : stage
  })
  // The legend explains exactly the classes that appear, which is what makes it honest: a class with no
  // figure anywhere on screen has nothing to explain. Read off the **finished** timeline, fallback included,
  // so the legend cannot explain a class the sheet does not show or omit one it does.
  const figures = stages.flatMap((stage) => stage.concessions)
  const own = stages.findIndex((stage) => stage.here)
  const [first] = stages
  const boards = rows[view.hereIndex]
  const end = rows[rows.length - 1]
  return {
    kind: 'fare',
    stages,
    concessions: CONCESSION_CLASSES.filter((klass) => figures.some((f) => f.class === klass)),
    ...(own >= 0 && boards !== undefined
      ? { rider: { seq: view.hereIndex + 1, stop: boards.name.label, stage: own } }
      : first !== undefined
        ? { rider: { seq: first.fromSeq, stop: first.boardingStop, stage: 0 } }
        : {}),
    ...(end !== undefined && stages.length > 0 && stages.every((s) => s.toSeq < rows.length)
      ? { last: { seq: rows.length, stop: end.name.label } }
      : {}),
    ...(rows.some((row) => isFree(row.fare)) ? { free: true as const } : {}),
    ...(figures.some((f) => f.rule === 'aboutHalf') ? { estimates: true as const } : {}),
    ...(figures.some((f) => f.rule === 'notCovered') ? { notCovered: true as const } : {}),
  }
}

/**
 * The whole route as **one** stage, priced at the fare the strip's pill is already showing.
 *
 * ## What it fixes
 *
 * `fareStages` skips any per-stop fare `Number()` cannot read, so a route whose fares upstream publishes as
 * a string — `"n/a"`, a range, a footnote marker — yielded **no stages at all**, and no concessions with
 * them. That much was self-consistent. The defect was one level up: `fareRange` rejects *exactly the same
 * values*, so the strip fell through to `service.fareFull` and printed `$13.4` — and a rider who tapped that
 * pill got an empty sheet. Found by WP6-6c and carried in the corpus as a `knownDefect` until now.
 *
 * ## Why the two conditions are the same condition
 *
 * The fallback is only correct because `fareRange` and `fareStages` reject an identical set (`null`, `''`,
 * and anything `Number()` reads as `NaN`): **no stages** therefore implies **no span**, which is precisely
 * when the pill is showing `formatFare(service.fareFull)` and nothing else. So this is not a second guess at
 * what the pill said — it is the same datum, read again. Should those two guards ever diverge, a sectional
 * span could coexist with an empty timeline and this would put the wrong figure on screen, which is why the
 * pairing is written down here and measured by a property in the suite rather than left to be noticed.
 *
 * ## What it deliberately does not say
 *
 * A whole-route fare says where a rider boards (the origin) and what they pay for the ride. It says nothing
 * about where the sections change, and neither does this: **one** stage covering `1 … stops.length`, the
 * terminus included, because "the whole route" is the only span the datum supports. Inventing plausible
 * section boundaries from a full fare would be fabricating route data (ADR-008), and a caveat about sections
 * we cannot describe is a sentence a rider cannot act on.
 *
 * The concessions come from `concessionFigures`, the **same** helper every sectional stage uses, so the $2
 * Scheme's `min(adult, max($2, 20%))` cap (ADR-107) is applied once for the whole app rather than copied for
 * this path. A route reaching this fallback is exactly the sort with a `$0` interchange leg, which is the
 * fare that made the cap necessary.
 *
 * Walked as `rows.slice(0, 1)` rather than read as `rows[0]` with a guard, the shape this file uses
 * throughout: a route with **no stops** is a real payload (`routeFacts` still prints a fare pill for one, off
 * `fareFull`) and there is no stop to name as the boarding point, so it yields no stage — which is the
 * ordinary case for an empty list, not an arm to defend against.
 */
function wholeRouteStage(
  rows: RouteStopRowView[],
  service: RouteServiceInfo | undefined,
  labels: RouteFactLabels,
  route: Priced,
): FareStageRow[] {
  const fullFare = service?.fareFull
  // The **same truthiness test the pill uses** (`routeFacts`), so a `fareFull` of `''` yields neither a pill
  // nor a stage — rather than a sheet whose one price reads "$" under a strip showing no fare at all.
  if (!fullFare) return []
  return rows.slice(0, 1).map((row) => ({
    fromSeq: 1,
    toSeq: rows.length,
    fare: formatFare(fullFare),
    boardingStop: row.name.label,
    span: labels.stopSpan(1, rows.length),
    concessions: concessionFigures(fullFare, route),
  }))
}

/** In legend order, which is the order the figures appear on a stage. */
const CONCESSION_CLASSES: readonly ConcessionClass[] = ['child', 'elderly']

/**
 * **What it costs to board one stop — the adult fare and the two concession estimates.**
 *
 * The fare block in a stop's action sheet. `routeFactSheet`'s `fare` sheet answers the same question for
 * the *whole route*, stage by stage; this answers it for the one stop a rider has just tapped, which is
 * the question they asked by tapping it.
 *
 * **`undefined` means there is no fare to show at all**, and it is the ordinary case rather than an
 * error: a terminus carries no boarding fare (you cannot board the last stop), and GMB fares are dropped
 * upstream as non-sectional (ADR-047), so most GMB stops land here. A renderer's arm for it is to say
 * nothing about fares — never to print an empty row or a `$—`.
 *
 * `concessions` is `concessionFigures`' answer and inherits its both-or-neither rule: a fare the
 * estimators cannot parse yields the adult figure with an **empty** concession list, not two
 * `~$undefined`s. So a caller has three shapes to render, not one.
 *
 * The fare is printed here, `$` and all — as `fareLabel` is on the row — because nothing downstream
 * compares it.
 *
 * @spec route-detail#stopFares
 */
export function stopFares(
  fare: string | undefined | null,
  route: Priced = {},
): { adult: string; concessions: ConcessionFigure[] } | undefined {
  // `null` as well as `undefined`, because that is what the wire carries: the dataset's sectional array
  // is `Array<string | null>`, so a stop with no fare arrives as an explicit null rather than a hole.
  if (fare === undefined || fare === null || fare.trim() === '') return undefined
  return { adult: formatFare(fare), concessions: concessionFigures(fare, route) }
}

/** What a concession turns on, besides the fare. */
interface Priced {
  operator?: OperatorId | undefined
  routeNo?: string | undefined
}

const isFree = (fare: string | undefined) =>
  fare !== undefined && fare.trim() !== '' && Number(fare) === 0

/**
 * What a child and a JoyYou holder pay on one adult fare. None where the fare cannot be read, or is nothing.
 *
 * KMB publishes half fare for children. Citybus is taken to do the same and is marked with a `~`. Each
 * minibus route sets its own child fare, which no feed carries, so there is no figure for one.
 */
function concessionFigures(adultFare: string, { operator, routeNo }: Priced): ConcessionFigure[] {
  const child = estimateChildFare(adultFare)
  const elderly = estimateElderlyFare(adultFare)
  if (child === undefined || elderly === undefined || isFree(adultFare)) return []
  const figures: ConcessionFigure[] = []
  if (operator !== 'GMB') {
    const half = formatFare(plain(child))
    figures.push(
      operator === 'KMB'
        ? { class: 'child', fare: half, rule: 'half' }
        : { class: 'child', fare: `~${half}`, rule: 'aboutHalf' },
    )
  }
  // Said on the card, or a holder would board an airport bus and expect to pay $2.
  if (!joyYouEligible(routeNo)) {
    figures.push({ class: 'elderly', fare: '–', rule: 'notCovered' })
  } else {
    const rule = Number(adultFare) > 10 ? 'fifth' : 'atMostTwo'
    figures.push({ class: 'elderly', fare: formatFare(plain(elderly)), rule })
  }
  return figures
}

/** "2.0" as the operators print it. */
const plain = (fare: string) => fare.replace(/\.0$/, '')

/** Headways this close are one band to a rider. 89X has fifteen bands a day, some a minute apart. */
const SAME_BAND_MIN = 5

type TimesBand = { start: string; end: string; min: number; max: number; now: boolean }

/** Neighbouring bands joined while their headways stay close, and departures with no interval listed together. */
function timesBands(
  pattern: FreqPattern,
  locale: Locale,
  clock: HongKongClock | undefined,
): TimesDayRow['bands'] {
  const joined: Array<TimesBand | string[]> = []
  const ends = [pattern.first, pattern.last].map(formatServiceTime)
  for (const { start, end, headwayMin } of pattern.bands) {
    const before = joined[joined.length - 1]
    if (start === end) {
      // The first and last bus have rows of their own.
      const time = formatServiceTime(start)
      if (ends.includes(time)) continue
      if (Array.isArray(before)) before.push(time)
      else joined.push([time])
      continue
    }
    const now = runningNow(pattern, { start, end }, clock)
    if (before !== undefined && !Array.isArray(before) && before.end === start) {
      const min = Math.min(before.min, headwayMin)
      const max = Math.max(before.max, headwayMin)
      if (max - min <= SAME_BAND_MIN && max <= 2 * min) {
        joined[joined.length - 1] = { start: before.start, end, min, max, now: before.now || now }
        continue
      }
    }
    joined.push({ start, end, min: headwayMin, max: headwayMin, now })
  }
  return joined.map((band) =>
    Array.isArray(band)
      ? { hours: band.join(DAY_SEPARATOR) }
      : {
          hours: formatServiceHours(band),
          headway: formatHeadway(band, locale),
          ...(band.now ? { now: true as const } : {}),
        },
  )
}

function timesSheet(
  service: RouteServiceInfo | undefined,
  { locale, labels, now, holidays }: RouteFactSheetOptions,
): RouteFactSheetView {
  const clock = hongKongClock(now, holidays)
  const start = now === undefined ? undefined : nextServiceStart([service], now, holidays)
  const next =
    now === undefined || start === undefined
      ? undefined
      : serviceStartText(start, now, labels.service)
  // The week starts on a Monday: some feeds list the Sunday timetable first.
  const patterns = [...(service?.patterns ?? [])].sort((a, b) => firstDay(a) - firstDay(b))
  const days = patterns.map((pattern) => ({
    day: dayLabel(pattern, labels),
    first: formatServiceTime(pattern.first),
    ...(pattern.first === pattern.last ? {} : { last: formatServiceTime(pattern.last) }),
    bands: timesBands(pattern, locale, clock),
    ...(runsToday(pattern, clock) ? { today: true as const } : {}),
  }))
  const [running] = patterns.flatMap((pattern) =>
    pattern.bands
      .filter((band) => runningNow(pattern, band, clock))
      .map(({ headwayMin }) => ({
        headway: formatHeadway({ min: headwayMin, max: headwayMin }, locale),
        last: formatServiceTime(pattern.last),
      })),
  )
  const hours =
    days.length === 0
      ? service?.hours
      : patterns
          .filter((pattern) => runsToday(pattern, clock))
          .map(({ first, last }) => ({ start: first, end: last }))[0]
  const frequency = days.length > 0 ? undefined : formatFrequency(service, locale)
  return {
    kind: 'times',
    days,
    ...(running === undefined ? {} : { now: running }),
    ...(next === undefined ? {} : { next: `${next.day} ${next.time}` }),
    ...(running !== undefined || hours === undefined
      ? {}
      : {
          span:
            hours.start === hours.end ? formatServiceTime(hours.start) : formatServiceHours(hours),
        }),
    ...(frequency === undefined ? {} : { headway: frequency }),
  }
}

/**
 * **Which row a loop turns at**, by matching the operator's own label against the stop list.
 *
 * Upstream names a circular route after the place it turns at — 284's `destination` is
 * `"RAVANA GARDEN (CIRCULAR)"` — and that place is an ordinary row in the middle of the sequence. So the
 * question *"which stop is the via"* has an answer in the data, and the answer is a name match rather
 * than a guess.
 *
 * **Why not geometry.** The obvious alternative is the stop farthest from the origin, which is robust and
 * needs no matching — and which would have named *Garden Vista* on 284, where the operator says Ravana
 * Garden. A header that disagrees with the route's own name is worse than a header with no figure on its
 * second node, so the operator's word stays authoritative and an unmatched label simply yields nothing.
 *
 * Normalised on both sides — case, spacing and punctuation — because one side has been through
 * `titleCaseName` and the other through `displayName`, and *"RAVANA GARDEN"* against *"Ravana Garden"* is
 * the same place. The **first** match wins: a loop can pass one stop twice, and the outward visit is the
 * one a rider boarding at the terminus reaches first.
 */
function loopViaSeq(rows: readonly RouteStopRowView[], via: string): number | undefined {
  const wanted = comparableName(via)
  if (wanted === '') return undefined
  for (const row of rows) if (comparableName(row.name.label) === wanted) return row.seq
  return undefined
}

/** Lower-case, letters and digits only — enough to compare two spellings of one place. */
function comparableName(name: string): string {
  return name.toLowerCase().replace(/[^a-z0-9]+/g, '')
}

/**
 * The whole-route figures, each present only where the dataset supports it.
 *
 * The stop count is always there (it is what the pill counted); the journey time only where upstream
 * published one; the distance only where the sequence had enough coordinates to have one. `journeyMin` of
 * zero is treated as absent, which is the RN sheet's `journeyMin ?` truthiness preserved: a route that
 * takes no time is a broken row, not a fast bus.
 */
function routeStats(
  view: RouteDetailView,
  service: RouteServiceInfo | undefined,
  locale: Locale,
): RouteStatRow[] {
  // The count is a **bare number** here, not "34 stops": the row beside it already says "Stops", where the
  // strip's pill has no label of its own and therefore carries the whole phrase. Same datum, two honest
  // readings — which is why `labels.stopCount` is not consulted on this sheet.
  const stats: RouteStatRow[] = [
    { stat: 'stops', value: String(view.stops.length), estimate: false },
  ]
  const journeyMin = service?.journeyMin
  if (journeyMin !== undefined && journeyMin > 0) {
    // `formatJourney` already carries its own "~" (or 約 / 约), because "about 62 min" is how the figure is
    // said rather than a caveat about it. `estimate` is still true: the *sentence* under it is the caveat.
    stats.push({ stat: 'journey', value: formatJourney(journeyMin, locale), estimate: true })
  }
  if (view.distanceM > 0) {
    stats.push({ stat: 'distance', value: `~${formatDistance(view.distanceM)}`, estimate: true })
  }
  return stats
}

/** The first day it runs, Monday being 0. */
function firstDay(pattern: FreqPattern): number {
  return [1, 2, 3, 4, 5, 6, 0].findIndex((day) => pattern.days[day])
}

/** "Mon – Sat", or day by day where the catalogue has no phrase for the set. */
function dayLabel(pattern: FreqPattern, labels: RouteFactLabels): string {
  if (pattern.days.every(Boolean)) return labels.daily
  const named = NAMED_DAYS[pattern.days.map((runs) => (runs ? '1' : '0')).join('')]
  if (named !== undefined) return labels.service.days(named)
  const running = labels.service.dayNames.filter((_, day) => pattern.days[day])
  return running.length > 0 ? running.join(DAY_SEPARATOR) : labels.otherDays
}

/** The separator between running days. The same `' · '` the app uses to bind two readings of one thing. */
const DAY_SEPARATOR = ' · '

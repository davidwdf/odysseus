// The time axis — `proposals/08` Q5, rung 4 (H-10).
//
// `@spec <module>#<export>` below means: that export's behaviour is pinned by the language-neutral
// corpus in `../spec/departures.spec.json`, which the Swift and Kotlin suites read from the same bytes.

import { type EtaLabelParts, type EtaUrgency, etaLabelParts, etaUrgency, etaView } from './eta'
import type { Locale, OperatorId } from './types'

// ── The five constants the axis is made of ─────────────────────────────────────────────────────
//
// All five are here rather than in a renderer because each is a claim about *what a rider is told*, and a
// second renderer choosing its own would be a second answer. They are not styling: `AXIS_PACKED` decides
// whether two buses a minute apart are legibly two buses, and `AXIS_MIN_DEPARTURES` decides whether the
// screen makes the claim at all.

/**
 * How far ahead the axis looks, in minutes. **Ten, and short on purpose** — the owner's round-3 note is
 * *"keep the timeline short … so it holds four or five tokens and reads as a headline rather than a second
 * list"*. Thirty minutes at a Nathan Road interchange is forty tokens in a column, which is the objection
 * `proposals/08 §7c` raised against the axis in the first place; the window is the answer to it.
 */
export const AXIS_WINDOW_MIN = 10

/**
 * Below this many departures in the window there is no axis at all.
 *
 * **This is the "floor" the round-3 mockup left open**, decided here rather than in a view because it is a
 * rule about what the screen claims. A ruler holding one or two marks is a list wearing a costume: it shows
 * no clumping, no gap and no shape, and it costs a rider the vertical space the real list needs. Three is
 * where a shape can first exist.
 *
 * Note what it is deliberately **not** gated on: whether the place is grouped. The tempting rule was *"only
 * at a multi-kerb place"*, on the argument that merging kerbs is what the axis is for. It loses, because
 * the grouped list is in **server order** rather than time order at a one-kerb place too — so the axis is
 * still answering a question nothing else on the screen answers. What one kerb removes is the *badge*, not
 * the axis; see `kerb` on `DepartureInput`.
 */
export const AXIS_MIN_DEPARTURES = 3

/** A ruler mark every two minutes: `Due · 2 · 4 · 6 · 8 · 10`. */
export const AXIS_TICK_EVERY_MIN = 2

/**
 * The share of the axis reserved for the tokens themselves, in per-mille — the rest is distributed in
 * proportion to elapsed time.
 *
 * **This is the whole elasticity, and it is a compromise between two lies.** A strictly linear axis is the
 * honest one right up until three buses arrive inside ninety seconds, where it draws them on top of each
 * other and the rider learns nothing. A strictly packed axis (one row per bus, evenly spaced) is a list
 * with a line down the side — the gap that is the point disappears. Reserving 780‰ for the rows and
 * letting 220‰ stretch by time keeps every token legible *and* keeps a real fifteen-minute hole visibly a
 * hole. The ticks say where the stretch happened, so the reader is not asked to trust a uniform ruler that
 * is not uniform.
 */
export const AXIS_PACKED = 780

/**
 * How much faster than a uniform ruler an interval must be drawn before the axis admits it is stretched.
 * Per-mille of per-mille, so 1350 is 1.35×: below that the distortion is not worth a cue, above it the
 * reader is being shown a gap the clock does not have.
 */
export const AXIS_STRETCH_FACTOR = 1350

/** The axis is measured in per-mille of its own height — see `DeparturePlacement.at`. */
const FULL = 1000

// ── What goes in ───────────────────────────────────────────────────────────────────────────────

/** One candidate departure. A row of the place, as the axis needs to see it. */
export interface DepartureInput {
  routeId: string
  /** The **raw** boarding pole. What a favourite is keyed on, and where a tap goes (ADR-062). */
  stopId: string
  operator: OperatorId
  routeNo: string
  destination: string
  /**
   * The boarding point's printed code — `ST510`, `GM1247` — and **the reason the axis is not a duplicate
   * of the list below it.** It carries the one fact that list is organised around, so a rider reads a token
   * and walks to the right kerb rather than scrolling to find out which one it was.
   *
   * Absent at a place with one boarding point, where a badge repeated on every token names nothing. The
   * caller decides that, because only the caller knows how many kerbs the place has.
   */
  kerb?: string
  /** The soonest arrival at that kerb. Absent for a row reading a headway or a dash — see `departureAxis`. */
  arrivalIso?: string
  /** Whether the rider saved this route *here*. Drawn on the token; never used to order or to filter. */
  saved?: boolean
}

// ── What comes out ─────────────────────────────────────────────────────────────────────────────

/**
 * Where something sits on the axis: **per-mille of the axis's own height**, 0 at *Due* and 1000 at the
 * window's end.
 *
 * An integer rather than a fraction, and the reason is the corpus rather than taste. A corpus is compared
 * byte-for-byte by a Swift and a Kotlin suite (ADR-051), and `0.1 + 0.2` is not `0.3` in any of the three
 * languages — a float axis would have needed a tolerance, and a tolerance is a hole the size of whatever
 * number you put in it. Per-mille is exact everywhere and finer than any screen can draw.
 */
export type AxisPosition = number

/** One bus, placed. */
export interface DepartureToken extends DepartureInput {
  /**
   * Seconds until due, which is what it was placed on. Not for rendering — a figure in seconds is the
   * fake precision ADR-008 exists to forbid. It is here because it is what `at` was computed from, and a
   * corpus row that pinned the position without the input would be checking arithmetic against itself.
   */
  seconds: AxisPosition
  /**
   * The reading, in the same two pieces every other readout in the app uses — *Due*, or a figure and its
   * unit. Built by `etaLabelParts`, so a token and the row for the same bus one zone down are the same
   * call rather than two renderings that agree today.
   */
  label: EtaLabelParts
  /** What that reading means. A renderer maps it to a colour; it is never a colour (`etaUrgency`). */
  urgency: EtaUrgency
  at: AxisPosition
}

/** One ruler mark. */
export interface DepartureTick {
  /**
   * Whether this mark reads as a **word** or as a **numeral** — the origin is *Due*, every other mark is
   * its minute.
   *
   * A named kind rather than leaving a renderer to test `minute === 0`, for two reasons that point the
   * same way. A comparison against a numeric literal in a view is the shape `check-no-derivation` exists
   * to catch, and more to the point the published spec's `oneOf` can only branch on a **string** — so a
   * screen whose ruler said *Due* at the top would have no way to declare that it did, and the one mark a
   * rider reads as language rather than as a figure would go unmeasured.
   */
  kind: 'due' | 'minute'
  /** The minute it stands for. `0` at the origin, where `kind` is `due` and the numeral is not drawn. */
  minute: number
  at: AxisPosition
  /**
   * True where the interval **above** this mark is drawn wider than a uniform ruler would draw it, so a
   * renderer can say so. An elastic axis that does not admit it is elastic is the dishonest version of
   * this idea (ADR-008): the rider reads a distance as a duration and it is not one.
   */
  stretched: boolean
}

/** The whole axis, with nothing left for a renderer to decide but pixels. */
export interface DepartureAxis {
  /** The window, in minutes — so a renderer can caption it without knowing the constant. */
  windowMin: number
  ticks: DepartureTick[]
  /**
   * True where **any** band was drawn wider than the clock — the axis's own admission that it is not a
   * linear ruler, as one fact about the whole drawing rather than one per mark.
   *
   * Here rather than left to a renderer's `.some(…)` over the ticks for the ordinary reason: it is a claim
   * about what the screen is telling a rider, so two renderers must not each decide it. It is also what
   * lets the published spec declare the words that carry the cue to a screen reader, which can perceive
   * none of the dashed marks that carry it to everyone else.
   */
  stretched: boolean
  /** Soonest first. Never empty, and never shorter than `AXIS_MIN_DEPARTURES`. */
  tokens: DepartureToken[]
}

// ── The rule ───────────────────────────────────────────────────────────────────────────────────

/**
 * Place a place's departures on a ten-minute axis, or decide there is no axis to draw.
 *
 * ## What it refuses to do, which is most of its value
 *
 * **It hides nothing.** A bus on the axis is also a row in the saved block and a row under its kerb, and
 * all three stay. That repetition is the known cost of the three-zone screen and it was accepted with its
 * eyes open: dimming or dropping a duplicate is the silent filter ADR-008 forbids, and a rider who cannot
 * find the bus they just saw on the axis has lost more than a rider who sees it twice.
 *
 * **It does not interpolate.** A token moves when a round lands and at no other time — there is no clock
 * driving it between updates, for the same reason there is no per-second countdown anywhere in the app.
 *
 * **It does not round the position to the reading.** A bus at 4 min 50 s is drawn near the 5 and labelled
 * *4 min*, and that looks like a discrepancy until you see the alternative: snapping to the floored minute
 * would draw three buses at 4:01, 4:30 and 4:59 on exactly the same spot, which is a *worse* claim than the
 * one it avoids. The position is the more precise of the two and it is the one that carries no numeral —
 * which is the optimistic half of `proposals/08 §11`'s argument for the axis, resolved in its favour.
 *
 * @spec departures#departureAxis
 */
export function departureAxis(
  rows: readonly DepartureInput[],
  opts: { now: number; locale: Locale; windowMin?: number },
): DepartureAxis | undefined {
  const windowMin = opts.windowMin ?? AXIS_WINDOW_MIN
  const windowSec = windowMin * 60

  // Only rows with a live reading, still ahead of us, and inside the window. A headway ("every 12–15 min")
  // is a fact about a timetable and has no instant to be placed at; a departed reading is a bus that has
  // gone. Neither is a silent filter — both are rows with nothing to put on a ruler, and both keep their
  // place in the list below.
  //
  // **A bus inside the due grace window is placed at the origin rather than dropped.** `etaView` keeps
  // reporting a bus for `dueUnderSec` after its published time — upstream republishes about once a
  // minute, so a reading a few seconds past is the normal case and not an error. Its `seconds` is
  // negative; the list one zone down says *Due* for it, and an axis that omitted the very bus the list
  // calls Due would be the two halves of one screen disagreeing.
  const placed: { row: DepartureInput; seconds: number; i: number }[] = []
  for (const row of rows) {
    if (row.arrivalIso === undefined) continue
    const eta = etaView(row.arrivalIso, opts.now)
    if (eta.hasDeparted || eta.seconds > windowSec) continue
    placed.push({ row, seconds: eta.seconds < 0 ? 0 : eta.seconds, i: placed.length })
  }
  if (placed.length < AXIS_MIN_DEPARTURES) return undefined

  // **The tiebreak is the caller's order, carried explicitly rather than inherited from a stable sort.**
  // Ties are ordinary — a place publishing two lines off one board gives two readings the same second —
  // so something has to break them, and the two obvious candidates both fail a port. `localeCompare` is
  // banned in this package because the host's ICU decides its answer (the comparator note in `live.ts`),
  // and *relying on the sort being stable* is worse than it looks: Kotlin's `sortedBy` is stable and
  // Swift's `sort` is not, so the same corpus row would order two buses differently on iOS.
  placed.sort((a, b) => a.seconds - b.seconds || a.i - b.i)

  // The marks the ruler is built from: the origin, every instant something is due at, and the window's
  // end. Two buses due at the same second share one mark and therefore one slot — they are one clump, and
  // drawing them apart would claim an order the data does not have.
  const instants = [...new Set(placed.map((p) => p.seconds))]
  const marks = [...new Set([0, ...instants, windowSec])].sort((a, b) => a - b)

  // Each occupied mark gets an equal share of `AXIS_PACKED`; the remainder stretches with the clock. A
  // departure at the origin is already at the top and reserves nothing above itself, so it is not counted
  // — otherwise a place where the first bus is Due would leave a slot's worth of unused axis at the end.
  const slotted = instants.filter((s) => s > 0).length
  const slot = slotted === 0 ? 0 : AXIS_PACKED / slotted
  const free = FULL - slot * slotted
  // `marks` always holds the origin and the window end, so the last entry exists.
  const spanTotal = marks[marks.length - 1] as number

  /** Where each mark lands, cumulatively. `at[i]` is the position of `marks[i]`. */
  const at: number[] = [0]
  for (let i = 1; i < marks.length; i++) {
    const from = marks[i - 1] as number
    const to = marks[i] as number
    const need = instants.includes(to) ? slot : 0
    // `spanTotal` is zero only when every mark is the origin, which cannot happen: `windowSec` is always a
    // mark and is always positive. Guarding it would be a branch no corpus row could reach.
    const grown = need + (free * (to - from)) / spanTotal
    at.push((at[i - 1] as number) + grown)
  }

  /**
   * Per-mille, rounded once here so every consumer sees the same integer.
   *
   * The bracket is found by walking rather than by searching-then-falling-back, which is not a style
   * choice: `marks` always holds at least the origin and the window's end, every input is inside them,
   * and a `return` for the outside case would be a line no corpus row could reach — the shape the 100 %
   * branch threshold is there to refuse.
   */
  const positionOf = (seconds: number): AxisPosition => {
    let i = 1
    while (i < marks.length - 1 && seconds > (marks[i] as number)) i++
    const from = marks[i - 1] as number
    const to = marks[i] as number
    const a = at[i - 1] as number
    const b = at[i] as number
    return Math.round(a + ((seconds - from) / (to - from)) * (b - a))
  }

  // ── The honesty cue ──────────────────────────────────────────────────────────────────────────
  //
  // A uniform ruler draws one second as `FULL / spanTotal`. A tick is marked where the band **between it
  // and the tick above it** is drawn more than `AXIS_STRETCH_FACTOR` wider than that, because that band is
  // what a reader actually measures against — the mark-to-mark spans the layout is built from are invisible.
  //
  // **Only stretch, never compression, and that is a decision rather than an omission.** The packing makes
  // both: a busy minute is drawn wider than it is, so a quiet one is necessarily drawn narrower. Marking
  // both would put a cue on almost every tick of a busy axis, which is a cue on nothing. Stretch is the one
  // worth the ink because it is the direction that invents time a rider does not have — a band that looks
  // roomy and is not. Compression understates a wait, and the figure on the token says the real one.
  const uniform = FULL / spanTotal
  const stretchThreshold = (uniform * AXIS_STRETCH_FACTOR) / FULL

  // The origin is stated rather than computed: it is always at 0, and it has nothing above it to be
  // stretched relative to. Every later mark is measured against the one before it, so the loop below
  // needs no "is there a previous" arm — a branch nothing could reach.
  const ticks: DepartureTick[] = [{ kind: 'due', minute: 0, at: positionOf(0), stretched: false }]
  let previous = { seconds: 0, at: 0 }
  const addTick = (minute: number): void => {
    const seconds = minute * 60
    const at = positionOf(seconds)
    ticks.push({
      kind: 'minute',
      minute,
      at,
      stretched: (at - previous.at) / (seconds - previous.seconds) > stretchThreshold,
    })
    previous = { seconds, at }
  }
  for (let minute = AXIS_TICK_EVERY_MIN; minute <= windowMin; minute += AXIS_TICK_EVERY_MIN)
    addTick(minute)
  // **The last mark is the window's end, whether or not the step lands on it.** At the shipped ten minutes
  // it does — 0, 2, … 10 — and this arm never runs. It exists because `windowMin` is the caller's, and a
  // ruler that stops at 4 on a five-minute axis leaves its own bottom edge unlabelled: every token below
  // the last mark then reads as "later than 4" with no upper bound, which is vaguer than the data. Found
  // by a corpus row rather than by a screen, which is most of the argument for having one.
  if (previous.seconds !== windowMin * 60) addTick(windowMin)

  return {
    windowMin,
    ticks,
    stretched: ticks.some((tick) => tick.stretched),
    tokens: placed.map(({ row, seconds }) => ({
      ...row,
      seconds,
      // `arrivalIso` is what put the row in `placed` at all, so it is present; the `as` records that
      // rather than an `?? ''` arm no payload can reach — the shape a 100 % branch threshold refuses.
      label: etaLabelParts(row.arrivalIso as string, opts.now, opts.locale),
      urgency: etaUrgency(row.arrivalIso, opts.now),
      at: positionOf(seconds),
    })),
  }
}

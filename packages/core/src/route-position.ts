import { etaView } from './eta'

// `@spec <module>#<export>` below means: that export's behaviour is pinned by the language-neutral
// JSON corpus at `../spec/<module>.spec.json`, group `<export>`. These are **domain rules** — the
// one kind of change no schema can generate (ADR-052 context, kind 2), so they are hand-ported to
// Swift and Kotlin and the corpus is the only thing keeping the ports equal. Change a rule and you
// edit the corpus; every platform's suite then goes red until it has been ported.
// `scripts/check-spec-coverage.mjs` fails a tagged export with no corpus **and** a corpus with no tag.

/**
 * A bus inferred to be somewhere on the route (ADR-030).
 * `toIndex` is the stop it is heading to (its *next* stop, by array order).
 * `atStop` is true when that arrival is imminent (< 1 min) — the bus is drawn **on**
 * the stop node; otherwise it is drawn at the **midpoint of the segment leading into**
 * that stop. We never interpolate a position from a clock — the marker only moves when
 * fresh ETA data arrives (honest with ADR-008).
 */
export interface BusMarker {
  toIndex: number
  atStop: boolean
}

/**
 * Infer bus positions along an ordered route from each stop's arrivals, soonest first.
 *
 * A bus reaches successive stops at increasing times, and buses are taken not to overtake. So a stop's
 * list is its predecessor's with the buses between the two put in front, and how many that is comes
 * from the smallest shift at which no bus reaches this stop sooner than the one before. Comparing only
 * the first arrivals misses a bus whenever the one behind it is nearer its own next stop.
 *
 * Pure: pass `now` in. ISO strings carry a fixed +08:00 offset, so lexical `>` is chronological.
 *
 * @spec route-position#inferBusMarkers
 */
export function inferBusMarkers(arrivals: string[][], now: number): BusMarker[] {
  // Departed readings go first: as a predecessor, one would hide the bus behind it.
  const live = arrivals.map((list) => list.filter((a) => !etaView(a, now).hasDeparted))
  return live.flatMap((list, i) => {
    const first = list[0]
    if (first === undefined || (i > 0 && busesBetween(live[i - 1] as string[], list) === 0))
      return []
    return [{ toIndex: i, atStop: etaView(first, now).isDue }]
  })
}

/** How many of the buses due at a stop are already past the stop before it. */
function busesBetween(before: string[], here: string[]): number {
  if (before.length === 0) return here.length
  const fits = (shift: number) => here.slice(shift).every((a, j) => a >= (before[j] ?? ''))
  let shift = 0
  while (!fits(shift)) shift++
  return shift
}

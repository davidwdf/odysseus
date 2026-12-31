import type { DepartureAxis as Axis, DepartureToken, Locale } from '@nextbus/core'
import { t } from '@nextbus/i18n'
import { EtaBadge } from './EtaBadge'
import { RouteChip } from './RouteChip'
import { SavedFlag } from './SavedFlag'

/**
 * One token's vertical room, in CSS pixels — and the number that makes the kernel's guarantee real.
 *
 * `departureAxis` promises every distinct instant at least `AXIS_PACKED / n` per-mille of the axis, so the
 * axis must be tall enough that that share clears a line of text. At `n` tokens the height is `n × 44`, the
 * smallest share is `780 ‰ / n`, and the two multiply out to a flat **34 px** whatever `n` is — which is
 * how three buses sixty seconds apart stay three legible rows instead of one smear. Change this and the
 * legibility floor moves with it; change `AXIS_PACKED` and it moves too, which is why the arithmetic is
 * written down rather than left for someone to rediscover with a ruler.
 */
const SLOT = 44
/** Half a token, top and bottom, so the first and last do not hang out of the box they are centred in. */
const BLEED = 22
/** The tick labels' gutter. Wide enough for "Due" and for a two-digit minute at `text-label`. */
const GUTTER = 34
/** The label's own width inside that gutter — the rest is the gap before the tick stub. */
const LABEL_W = 30

/**
 * **The time axis** — Place detail's headline zone (`proposals/08` Q5, ADR-187).
 *
 * ## It draws a value and computes nothing
 *
 * Every number here arrives on the `DepartureAxis` the kernel built: which buses are on it, in what order,
 * which tick marks exist, and where each of them sits as per-mille of the axis's own height. This file
 * turns per-mille into CSS and picks the type sizes. That split is the reason the axis can be *elastic* at
 * all without two renderers disagreeing about where a bus is — the layout is a rule, not a stylesheet.
 *
 * Even the one multiplication is CSS's rather than JavaScript's (`calc(${at} * 0.1%)`, and a height of
 * `calc(n * 44px)`), which is not pedantry about a gate: a renderer that did the arithmetic itself is a
 * renderer that could round it differently, and `at` is an integer precisely so that three languages agree.
 *
 * ## Why it is honest, which is the whole question ADR-008 raised about it
 *
 * Drawing a bus at a *position* is a continuous claim built from a value we insist is approximate. Three
 * things answer that, and all three are visible on screen rather than argued in a comment:
 *
 *  · **the window is short and says so** — ten minutes, named in the subtitle, so the axis cannot be read
 *    as the complete list it is not;
 *  · **the figure is on the token.** The position is the impression; the reading is the claim. A rider who
 *    wants a number has one, in the same `EtaBadge` every other surface in the app uses;
 *  · **a stretched band admits it.** The layout gives a clump more room than the clock does, so the ticks
 *    that bound such a band are drawn dashed and muted — and carry the words *"not to scale"* for a screen
 *    reader, which is the one place the cue could otherwise vanish entirely.
 *
 * ## The kerb badge is the anti-duplicate, not decoration
 *
 * A bus here is also a row under its boarding point below. What stops the axis being a second copy of that
 * list is the small code on each token: it carries the one fact the list is organised around, so a rider
 * reads a token and walks to the right kerb. The kernel omits it at a one-kerb place, where it would be the
 * same on every token — this file draws whichever it was handed and decides neither.
 */
export function DepartureAxis({
  axis,
  grouped,
  locale,
  onPress,
}: {
  axis: Axis
  /** Whether the place has more than one boarding point — the subtitle's only branch. */
  grouped: boolean
  locale: Locale
  onPress?: (token: DepartureToken) => void
}) {
  return (
    <section className="px-4 pb-1">
      <h2 className="m-0 text-label text-subtle">{t(locale, 'placeLeavingSoon')}</h2>
      <p className="m-0 mb-1 text-caption text-muted">
        {t(locale, grouped ? 'placeAxisWindow' : 'placeAxisWindowFlat', { n: axis.windowMin })}
      </p>

      <div
        className="relative"
        style={{
          // `n × SLOT`, in CSS. See `SLOT` for why that number and not another.
          height: `calc(${axis.tokens.length} * ${SLOT}px)`,
          marginTop: BLEED,
          marginBottom: BLEED,
        }}
      >
        {/* The spine. Inset by the gutter so the tick labels sit outside it, and bled top and bottom so
            it reaches past the first and last token rather than stopping at their centres. */}
        <span
          aria-hidden
          className="absolute w-px bg-border"
          style={{ left: GUTTER, top: -BLEED, bottom: -BLEED }}
        />

        {axis.ticks.map((tick) => (
          <span
            key={tick.minute}
            aria-hidden
            className="-translate-y-1/2 absolute left-0 flex items-center gap-1"
            style={{ top: `calc(${tick.at} * 0.1%)`, width: `calc(${GUTTER}px + 10px)` }}
          >
            <span
              className={`shrink-0 text-right text-label tabular-nums ${
                tick.stretched ? 'text-subtle italic' : 'text-muted'
              }`}
              style={{ width: LABEL_W }}
            >
              {tick.kind === 'due' ? t(locale, 'placeAxisDue') : tick.minute}
            </span>
            {/* A dashed stub where the band above this mark is drawn wider than the clock. A solid one
                everywhere else — the cue has to be rare to mean anything. */}
            <span
              className={`w-2 border-t ${
                tick.stretched ? 'border-subtle border-dashed' : 'border-border'
              }`}
            />
          </span>
        ))}

        {/* The stretch cue, in words, once. A visual dash tells a sighted reader the ruler is elastic and
            tells a screen reader nothing at all — and the elasticity is the one property of this zone a
            rider has to know about to read it correctly. Said once for the axis rather than once per tick,
            because it is a fact about the drawing and not about any particular minute. */}
        {axis.stretched ? <span className="sr-only">{t(locale, 'placeAxisStretched')}</span> : null}

        {axis.tokens.map((token) => (
          <AxisToken key={`${token.routeId}|${token.stopId}`} token={token} onPress={onPress} />
        ))}
      </div>
    </section>
  )
}

/** One bus on the ruler: the node on the line, then the badge, the destination, its kerb and the reading. */
function AxisToken({
  token,
  onPress,
}: {
  token: DepartureToken
  onPress?: (token: DepartureToken) => void
}) {
  const body = (
    <>
      {/* The node, punched out of the spine the way a stop node is punched out of the rail: a filled disc
          with a ring of the page's own colour, so the line appears to pass behind it rather than into it. */}
      <span
        aria-hidden
        className="-translate-x-1/2 absolute h-2.5 w-2.5 rounded-full border-2 border-bg bg-text"
        style={{ left: GUTTER }}
      />
      <span className="flex min-w-0 flex-1 items-center gap-2">
        <RouteChip operator={token.operator} routeNo={token.routeNo} size="sm" />
        {token.saved === true ? <SavedFlag halo="bg" /> : null}
        <span className="min-w-0 flex-1 truncate text-caption text-text">{token.destination}</span>
        {token.kerb === undefined ? null : (
          <span className="shrink-0 rounded-sm bg-surface-2 px-1 py-px text-label text-subtle tabular-nums">
            {token.kerb}
          </span>
        )}
      </span>
      <EtaBadge label={token.label} urgency={token.urgency} />
    </>
  )

  const position = { top: `calc(${token.at} * 0.1%)`, paddingLeft: GUTTER + 14 }
  // A real `<button>` where it navigates and a plain row where it does not — the same split `PlaceRow` and
  // `StopCard` make, so the role and the keyboard focus come from the element rather than from an ARIA
  // attribute, and `content-not-affordance` can hold the two to the identical text.
  return onPress ? (
    <button
      type="button"
      onClick={() => onPress(token)}
      style={position}
      className="-translate-y-1/2 absolute right-0 left-0 flex items-center gap-2 border-0 bg-transparent py-1 pr-0 text-left focus-visible:outline focus-visible:outline-2 focus-visible:outline-focus active:opacity-60"
    >
      {body}
    </button>
  ) : (
    <span
      style={position}
      className="-translate-y-1/2 absolute right-0 left-0 flex items-center gap-2 py-1"
    >
      {body}
    </span>
  )
}

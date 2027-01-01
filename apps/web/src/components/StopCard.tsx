import type { CatchBand, Locale, StopCardName, StopCardRow, StopCardView } from '@nextbus/core'
import { type PlainMessageKey, t } from '@nextbus/i18n'
import { ChevronRight, Hash, MapPin } from 'lucide-react'
import { useHold } from '../hooks/useHold'
import { BearingArrow } from './BearingArrow'
import { EtaBadge } from './EtaBadge'
import { RemarkTag } from './RemarkTag'
import { RouteChip } from './RouteChip'
import { SavedFlag } from './SavedFlag'
import { StopName } from './StopName'

// **This component derives nothing**, and neither does its RN twin (`components/StopRow.tsx`). Both
// receive a `StopCardView` from `stopCardView`/`nearbyView` in `@nextbus/core` and decide only what a
// DOM can decide that a native view cannot, and vice versa: element semantics, hover, focus rings.
//
// That is the WP4-1 claim in one file. If a rule appeared here — a cap, a sort, a string join, a
// threshold — it would be a *second* declaration of something the kernel already owns, and the two
// renderers would agree only until someone edited one of them. `scripts/check-no-derivation.mjs`
// fails the build on the shapes that would signal it.

/**
 * What each catchability band says, and the answer for one of them is **nothing**.
 *
 * The client half of ADR-192 decision 4, and the same shape as `EtaBadge`'s `TONE`: the kernel names the
 * band, this maps the name to what this platform shows for it. What must never live here is the
 * arithmetic that picks the band — that is `arrival − walk`, it happens once, in `homeView`.
 *
 * `comfortable` is deliberately silent. A marker on every catchable row is a marker that says nothing;
 * the one worth printing is the one that changes what a rider does in the next few seconds.
 */
const CATCH_LABEL: Record<CatchBand, PlainMessageKey | null> = {
  comfortable: null,
  tight: 'homeLeaveNow',
}

/**
 * One route's row: chip, "→ destination", and the next-ETA badge.
 *
 * `stop` says where, on a list that is not kept by place; a row under its own place shows its hashtags there.
 * `onHold` is for a saved row only, and comes with a control that shows when a keyboard reaches it, because
 * holding is not something a keyboard or a screen reader can do.
 */
export function RouteRow({
  row,
  stop,
  locale,
  onPress,
  onHold,
}: {
  row: StopCardRow
  stop?: StopCardName
  locale: Locale
  onPress?: ((row: StopCardRow) => void) | undefined
  onHold?: ((row: StopCardRow) => void) | undefined
}) {
  const tag = row.favourite === undefined || onHold === undefined ? undefined : () => onHold(row)
  const hold = useHold(tag)
  // Absent on every screen but Home, where it is absent too unless the bus can only just be made.
  const catchLabel = row.catch === undefined ? null : CATCH_LABEL[row.catch]
  const content = (
    // **`min-w-0` on BOTH flex levels, and the outer one is the whole bug.** `truncate` cannot shrink a
    // flex item whose `min-width` is `auto` — the default — so this row grew to its content width and
    // the card grew with it: a 420 px viewport rendering a 566 px row, with the destination clipped and
    // the ETA pushed clean off the right edge. The inner `min-w-0` was already here and could do nothing,
    // because it was measured against a parent that had already inflated.
    //
    // `PlaceRow` and `Search` both have it on both levels; this file had it on one. Three spellings of one
    // layout, and the one that was wrong is the one used by *two* screens — Nearby and Favourites.
    <div className="flex min-w-0 flex-1 items-center gap-2.5">
      {/* **The saved flag sits on the badge**, which is what `docs/07` has wanted since 2026-05 and what
          the owner asked for directly: "saved" reads as a property of *that route*, and the row's right
          edge belongs to the ETA alone. The halo is `--bg` because a card sits on the page background;
          see `SavedFlag` for why that is the caller's choice.
          `relative` on a wrapper rather than on the chip so `RouteChip` stays a chip — a component that
          grew a positioning context for one caller's decoration is a component with a second job. */}
      <span className="relative shrink-0">
        <RouteChip operator={row.operator} routeNo={row.routeNo} />
        {row.saved ? (
          <>
            <span className="-top-1.5 -right-1.5 absolute">
              <SavedFlag halo="bg" />
            </span>
            {/*
              **The flag is a drawing; this is what a screen reader hears.** `SavedFlag` is `aria-hidden`
              with no text node, deliberately — a projection compares text, and a word inside it would
              appear in every row's projection on one renderer only (ADR-093's bus-token trap). So the
              row announces it instead, which is where the fact belongs: *this route, the one you
              saved*, rather than a nameless graphic beside it.

              `sr-only` rather than an `aria-label` on the row, because the row's name is composed by the
              browser from its contents and a label would **replace** all of it — the number, the
              destination and the time — with one word.
            */}
            <span className="sr-only">{t(locale, 'saved')}</span>
          </>
        ) : null}
      </span>
      <div className="min-w-0 flex-1">
        {row.headline ? (
          <div className="truncate text-body text-text">
            <span className="text-subtle">→ </span>
            {row.headline}
          </div>
        ) : null}
        {row.remark ? <RemarkTag remark={row.remark} /> : null}
        {stop ? (
          <div className="truncate text-caption text-subtle">{stop.label}</div>
        ) : row.tags ? (
          <div className="flex gap-1.5 truncate text-caption text-subtle">
            {row.tags.map((name) => (
              <span key={name}>{`#${name}`}</span>
            ))}
          </div>
        ) : null}
      </div>
    </div>
  )
  const inner = (
    <>
      {content}
      {catchLabel === null ? null : (
        <span className="shrink-0 text-label text-warning">{t(locale, catchLabel)}</span>
      )}
      <EtaBadge label={row.label} urgency={row.urgency} />
    </>
  )
  // A real `<button>` when it navigates, a plain `<div>` when it does not — so keyboard focus and the
  // accessible role come from the element rather than from an ARIA attribute. The RN twin reaches the
  // same place through `Pressable accessibilityRole="button"`; this is the platform half of the line.
  return onPress ? (
    <div className="flex items-center">
      <button
        type="button"
        onClick={() => onPress(row)}
        {...hold}
        className={`flex min-w-0 flex-1 items-center justify-between gap-3 border-0 bg-transparent py-1.5 text-left focus-visible:outline focus-visible:outline-2 focus-visible:outline-focus active:opacity-50 ${
          // Or a long press selects the words under it.
          tag ? 'select-none [-webkit-touch-callout:none]' : ''
        }`}
      >
        {inner}
      </button>
      {tag ? (
        <button
          type="button"
          onClick={tag}
          aria-label={`${t(locale, 'tagEdit')} ${row.routeNo}`}
          className="sr-only border-0 bg-transparent text-muted focus-visible:not-sr-only focus-visible:ml-2 focus-visible:p-1.5 focus-visible:outline focus-visible:outline-2 focus-visible:outline-focus"
        >
          <Hash aria-hidden width={18} height={18} />
        </button>
      ) : null}
    </div>
  ) : (
    <div className="flex items-center justify-between gap-3 py-1.5">{inner}</div>
  )
}

/**
 * A stop card as a flat list section (docs/09: the data is the hero — no floating card chrome). The
 * heading and each route row are *sibling* tap targets, never nested, because a button inside a button
 * is invalid HTML — the same constraint that shaped the RN version, for the same reason.
 */
export function StopCard({
  view,
  locale,
  onPress,
  onRoutePress,
  onRouteHold,
}: {
  view: StopCardView
  /** For the "+N more" phrase, and only that: the kernel supplies the count, the ICU catalogue the
   *  plural rule and the wording (ADR-054). */
  locale: Locale
  onPress?: () => void
  onRoutePress?: (row: StopCardRow) => void
  /** Held down on a saved row: Home's way to its hashtags. */
  onRouteHold?: (row: StopCardRow) => void
}) {
  const heading = (
    <div className="flex items-start justify-between gap-3">
      <div className="min-w-0 flex-1">
        <StopName name={view.name} />
        {view.caption ? (
          <div className="mt-0.5 flex items-center gap-1">
            {/* The compass needle when this is a merged place, else a generic pin. Which glyph is this
                component's business; whether there is a direction to draw is the model's. */}
            {view.bearingDeg != null ? (
              <BearingArrow bearingDeg={view.bearingDeg} />
            ) : (
              <MapPin aria-hidden width={13} height={13} className="shrink-0 text-subtle" />
            )}
            {/* `whitespace-pre-wrap` is load-bearing, not cosmetic. `stopCardCaption` uses two
                separator widths on purpose — `' · '` binds a distance to its own walk time, a wider
                `'  ·  '` separates that pair from the compass direction — and **HTML collapses
                consecutive whitespace**, so without this the web caption reads
                "Southwest-bound · 0m · 1 min walk" where React Native reads
                "Southwest-bound  ·  0m · 1 min walk". Found by test/nearby-projection.test.tsx, which
                is the first thing this second renderer caught that no amount of reading would have. */}
            <span className="whitespace-pre-wrap text-caption text-subtle">{view.caption}</span>
          </div>
        ) : null}
      </div>
      {onPress ? (
        <ChevronRight aria-hidden width={20} height={20} className="shrink-0 text-subtle" />
      ) : null}
    </div>
  )

  return (
    <section className="px-4 py-4">
      {onPress ? (
        <button
          type="button"
          onClick={onPress}
          className="w-full border-0 bg-transparent p-0 text-left focus-visible:outline focus-visible:outline-2 focus-visible:outline-focus active:opacity-60"
        >
          {heading}
        </button>
      ) : (
        heading
      )}
      <div className="mt-2">
        {view.rows.map((row) => (
          <RouteRow
            key={`${row.stopId} ${row.routeId}`}
            row={row}
            locale={locale}
            onPress={onRoutePress}
            onHold={onRouteHold}
          />
        ))}
        {/* **A boarding point that would not answer** (ADR-077). Rendered *below* the rows, because the
            readings that did arrive are true and this is a statement about the ones that are missing —
            and `text-muted` rather than an alert colour, because nothing is wrong with the rider's stop:
            an upstream board refused us. Whether the card is incomplete is `stopCardView`'s answer, not
            this component's — `check-no-derivation.mjs` polices that, and rightly: a renderer testing
            `view.failed?.length` would be a second declaration of the rule, and the two renderers would
            eventually disagree about the empty-array case. */}
        {view.incomplete ? (
          <p className="m-0 py-1.5 text-label text-muted">{t(locale, 'etasUnavailable')}</p>
        ) : null}
        {/* **The count is shown whether or not it can be tapped.** `remaining > 0 && onPress` — which is
            what both renderers had — makes the card silently show 6 of 26 routes for any caller with
            nowhere to navigate, and this app is exactly that caller. Hiding an honest total because the
            affordance is unavailable is the silent filter ADR-008 forbids; the tap is optional, the
            truth is not. Found by putting the same view in front of a second renderer. */}
        {view.remaining > 0 ? (
          onPress ? (
            <button
              type="button"
              onClick={onPress}
              className="flex items-center gap-1 border-0 bg-transparent py-1.5 text-label text-accent focus-visible:outline focus-visible:outline-2 focus-visible:outline-focus active:opacity-50"
            >
              {t(locale, 'moreRoutes', { n: view.remaining })}
              <ChevronRight aria-hidden width={15} height={15} />
            </button>
          ) : (
            <p className="m-0 py-1.5 text-label text-muted">
              {t(locale, 'moreRoutes', { n: view.remaining })}
            </p>
          )
        ) : null}
      </div>
    </section>
  )
}

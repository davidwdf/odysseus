import type { Locale, PlaceRouteRow } from '@nextbus/core'
import { t } from '@nextbus/i18n'
import { CalendarDays, Moon } from 'lucide-react'
import { EtaBadge } from './EtaBadge'
import { RemarkTag } from './RemarkTag'
import { RouteChip } from './RouteChip'
import { SavedFlag } from './SavedFlag'
import { SaveStar } from './SaveStar'

/**
 * One route at one boarding point — the DOM twin of `RouteRowItem` in `apps/mobile/app/stop/[id].tsx`, and
 * the component `packages/contract/ui/place-row.spec.json` declares.
 *
 * **It decides nothing.** Every string in it — the destination, the remark, and the right-hand readout with
 * its three-way fall-back to a published frequency — arrives on the `PlaceRouteRow` the kernel derived
 * (ADR-085). The middle arm is the one a renderer forgets: a route with no live reading but a timetable is
 * not a route with nothing to say, and the spec's nested `oneOf` is what turns that into a failing test
 * rather than a silence.
 *
 * ## The saved-state star, and the comment that used to stand here
 *
 * This file used to say the star was *"absent here and declared **idiom** in the spec"*, on the grounds that
 * favourites were `apps/web`'s at WP6-4. WP6-7b's parity audit found the premise false: WP6-4 ported the
 * screen that *reads* favourites and neither affordance that *writes* one, so `toggleFavoriteRoute` had zero
 * callers and this app could not create a favourite at all. The star is a real control on both renderers now.
 *
 * It is a **sibling** of the row's button and never nested inside it — `sibling-not-nested` (ADR-024) would
 * fail otherwise, and a tap target inside a tap target is ambiguous on every platform. That is also why the
 * row's own button is `flex-1` rather than `w-full`.
 */
export function PlaceRow({
  row,
  locale,
  curate = false,
  onPress,
}: {
  row: PlaceRouteRow
  locale: Locale
  /**
   * True in the zone a rider curates from — Place detail's *"Your routes here"*.
   *
   * It gates the **control**, never the mark. The flag on the badge is drawn wherever the route is saved,
   * so what a rider is *told* is the same in both zones and the published projection is one claim rather
   * than two. What differs is the way **out**: the tappable star is the only un-save affordance on this
   * screen, and it belongs in the zone that lists a rider's own routes rather than repeated down a list
   * of thirty-two they mostly have not saved.
   *
   * The two are separable at all because the star carries no text — which is exactly why
   * `place-row.spec.json` can go on calling it idiom while the flag beside it is a declared slot.
   */
  curate?: boolean
  onPress?: (row: PlaceRouteRow) => void
}) {
  const saved = row.saved === true
  const inner = (
    <>
      <span className="flex min-w-0 flex-1 items-center gap-2.5">
        {/* **The flag sits on the badge, which is what Home does** — the owner's instruction, and the
            right one: "saved" is a property of *that route*, not of the row's right edge, which belongs
            to the arrival alone. `relative` on a wrapper rather than on the chip, so `RouteChip` stays a
            chip: a component that grew a positioning context for one caller's decoration has two jobs. */}
        <span className="relative shrink-0">
          <RouteChip
            operator={row.operator}
            routeNo={row.routeNo}
            outline={row.readout.kind === 'starts'}
          />
          {saved ? (
            <>
              <span className="-top-1.5 -right-1.5 absolute">
                <SavedFlag halo="bg" />
              </span>
              {/* The flag is a drawing and `SavedFlag` is `aria-hidden` with no text node (ADR-093's
                  bus-token trap), so the **row** says the word — `sr-only` rather than an `aria-label`,
                  which would replace the number, the destination and the time with one word (ADR-186). */}
              <span className="sr-only">{t(locale, 'saved')}</span>
            </>
          ) : null}
        </span>
        <span className="min-w-0 flex-1">
          <span className="block truncate text-body text-text">
            <span className="text-subtle">→ </span>
            {row.destination}
          </span>
          {row.remark ? <RemarkTag remark={row.remark} /> : null}
          {row.service ? (
            <span className="mt-0.5 flex items-center gap-1 text-caption text-subtle">
              {row.service.night ? (
                <Moon size={12} className="shrink-0 fill-current" aria-hidden />
              ) : (
                <CalendarDays size={12} className="shrink-0" aria-hidden />
              )}
              <span className="truncate">{row.service.text}</span>
            </span>
          ) : null}
        </span>
      </span>
      {/* The boarding point, on a row that has been lifted out of its group — the saved zone, today. The
          producer decides when there is one to draw; a row under its own kerb heading is handed none,
          because that would be the heading said twice (ADR-187). */}
      {row.kerb === undefined ? null : (
        <span className="shrink-0 rounded-sm bg-surface-2 px-1 py-px text-label text-subtle tabular-nums">
          {row.kerb}
        </span>
      )}
      {row.readout.kind === 'eta' ? (
        <EtaBadge label={row.readout.label} urgency={row.readout.urgency} />
      ) : row.readout.kind === 'starts' ? (
        <span className="shrink-0 text-right">
          <span className="block text-caption text-subtle">{row.readout.day}</span>
          <span className="block text-body text-text tabular-nums">{row.readout.time}</span>
        </span>
      ) : row.readout.kind === 'headway' ? (
        <span className="max-w-[120px] shrink-0 text-right text-caption text-subtle">
          {row.readout.text}
        </span>
      ) : (
        <span className="shrink-0 text-h3 text-subtle">—</span>
      )}
    </>
  )
  // A real `<button>` when it navigates and a plain row when it does not, so the role and keyboard focus
  // come from the element rather than from an ARIA attribute — the same split `StopCard` makes. The
  // `content-not-affordance` check is what holds the two to showing the identical text either way.
  return (
    <div className="flex items-center">
      {onPress ? (
        <button
          type="button"
          onClick={() => onPress(row)}
          className="flex min-w-0 flex-1 items-center justify-between gap-3 border-0 bg-transparent py-1.5 pr-2 pl-4 text-left focus-visible:outline focus-visible:outline-2 focus-visible:outline-focus active:opacity-50"
        >
          {inner}
        </button>
      ) : (
        <div className="flex min-w-0 flex-1 items-center justify-between gap-3 py-1.5 pr-2 pl-4">
          {inner}
        </div>
      )}
      {/* **Only in the curation zone now.** It used to sit on every row, where it was the screen's one
          un-save exit *and* its saved indicator — two jobs in one graphic. The flag on the badge took the
          second one (ADR-188), which frees this to be what it always should have been: a control, in the
          one place a rider goes looking for it. It carries no text node either way, so it changes no
          projection — which is why the spec can go on calling it idiom where the flag is a slot. */}
      {curate ? (
        <SaveStar
          stopId={row.stopId}
          routeIds={row.routeIds}
          size={20}
          hideWhenEmpty
          className="mr-1"
        />
      ) : null}
    </div>
  )
}

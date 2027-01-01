import {
  formatFavoriteRouteKey,
  joyYouEligible,
  type Locale,
  type RouteStopArrival,
  type RouteStopRowView,
  stopFares,
} from '@nextbus/core'
import { t } from '@nextbus/i18n'
import { Baby, MapPin, Star } from 'lucide-react'
import { JoyYouCard } from '../icons'
import { usePreferences } from '../lib/preferences'
import { BottomSheet, SheetAction } from './BottomSheet'
import { ArrivalSlot } from './RouteStopRow'
import { TagPicker } from './Tags'

/**
 * What a tap on a stop row opens — the DOM twin of the action sheet in `apps/mobile/app/route/[id].tsx`,
 * and **the affordance that creates a favourite**.
 *
 * ## Why this is a blocker rather than a nicety
 *
 * `route-detail.spec.json` has declared this interaction non-optionally since WP6-6b — *"a sheet offering to
 * save this route at this stop, or to open the stop's place"*, with a note saying **deliberately not
 * straight to the place**, because the row's primary purpose is saving the route at that pole (ADR-042) and
 * a tap that navigated away would make the common action the harder one. `apps/web` navigated straight to
 * the place anyway, and nothing caught it: `conformStates` asserts text and nesting and **never interaction
 * destinations**, so a declared interaction going somewhere else is invisible to the whole spec apparatus.
 *
 * The consequence was larger than one screen. ADR-032 makes this sheet the app's *only* favourite-creating
 * affordance, so `toggleFavoriteRoute` had zero callers in `apps/web` and its Favourites tab could never be
 * filled by a web-only rider. Found by WP6-7b's parity audit — by four auditors independently, and by none
 * of the gates.
 *
 * ## The container is the shared `BottomSheet` now
 *
 * This file used to carry its own centred `<dialog>` and its own `SheetAction`, arguing that a modal dialog
 * was the web's honest answer where `apps/mobile` slides a panel up from the bottom edge. ADR-100 moves the
 * sheet to the identity side, and `components/BottomSheet.tsx` is the twin — same two-stage entrance, same
 * drag-to-dismiss, and it keeps every accessibility property the old argument was really about, because it
 * is still a `<dialog>` underneath. The content and its order are unchanged.
 *
 * ## What it is *not*, stated because the next reader will look for it
 *
 * The sheet's own content is not a declared state in either renderer's spec. It is an interaction result,
 * and ADR-092's line — a spec cannot hold an interaction, but it can hold what a rider infers from one —
 * says the spec-able part is the *row*, which already declares `saved`. Both suites assert this sheet's
 * words and both its actions directly instead, which is the same division `search.spec.json` makes for a
 * keypad key's `enabled`. Giving it a spec of its own is a follow-up in `docs/07`, and it would have to spec
 * the native sheet at the same time.
 */
export function RouteStopSheet({
  row,
  routeId,
  routeNo,
  destination,
  locale,
  arrivals,
  incomplete,
  loading,
  onClose,
  onViewStop,
}: {
  row: RouteStopRowView
  routeId: string
  routeNo?: string
  destination: string
  locale: Locale
  /**
   * This route's next times **at this stop** — the row's own where it has them, otherwise the board the
   * screen fetched for this pole (ADR-115). Already formatted by `routeStopBoard`, so nothing here decides
   * anything: the sheet and the row behind it read a time the same way because it is the same function.
   */
  arrivals: RouteStopArrival[]
  /** This pole's board did not answer — which is not the same as nothing being due (ADR-077). */
  incomplete: boolean
  /** The board is on its way. Its own arm, because "waiting" must never render as "nothing due". */
  loading: boolean
  onClose: () => void
  onViewStop: () => void
}) {
  const toggle = usePreferences((s) => s.toggleFavoriteRoute)
  const favourite = formatFavoriteRouteKey(row.stopId, routeId)
  // The store and not `row.saved`, which is as it was when the sheet opened: the sheet stays open when the
  // rider saves, so that the hashtags can appear.
  const saved = usePreferences((s) => s.favoriteRoutes.includes(favourite))
  /**
   * This stop's fares — the kernel's answer (`route-detail#stopFares`), which decides whether there is
   * a fare at all, what the adult figure reads as, and which concessions apply **to this route**: an
   * airport route is excluded from the $2 Scheme, so the JoyYou estimate is omitted rather than wrong.
   */
  const fares = stopFares(row.fare, routeNo)

  return (
    <BottomSheet
      titleId={TITLE_ID}
      onClose={onClose}
      header={
        <div className="flex flex-col gap-2 pb-2">
          {/* The tapped stop leads — it is what the rider just touched. The name is the **row's own**, which
              is what stops this sheet and the row it came from disagreeing: on native it used to be a second
              spelling of `displayName` eleven lines away (WP6-6a). */}
          <div className="flex items-center gap-2">
            <MapPin size={18} aria-hidden className="shrink-0 text-text" />
            <h2 id={TITLE_ID} className="m-0 min-w-0 flex-1 text-h3 text-text">
              {row.name.label}
            </h2>
          </div>
          {/* The route context, demoted to a quiet line — the livery chip's shape without its brand colour,
              because the header behind this sheet is already liveried. */}
          <div className="flex items-center gap-2">
            {routeNo ? (
              <span className="shrink-0 rounded-md bg-muted px-1.5 py-0.5 text-caption font-bold text-surface">
                {routeNo}
              </span>
            ) : null}
            <span className="min-w-0 flex-1 truncate text-caption text-muted">
              <span className="text-subtle">→ </span>
              {destination}
            </span>
          </div>
        </div>
      }
    >
      {(close) => (
        <>
          {/*
            **The times for this stop, which on Citybus and GMB are the only ones a rider can get from this
            screen** (ADR-114/115). The four arms are ordered deliberately, and the ordering is the whole
            content of ADR-088's lesson: `loading` first, because a board on its way must never render as
            nothing due; then `incomplete`, because a board that refused us is not an empty one; then the
            readings; and `nothingDue` **last**, as the arm that is only reached when we asked, were
            answered, and the answer was nothing. `docs/07` still carries a 🔴 for exactly this arm being
            reached by a paused fetch on Nearby.
          */}
          {/* `px-3` is **`SheetAction`'s own padding**, not a number chosen to look right. The body is
              `px-2` and every action inside it is `px-3`, which puts their icons — and the header's, and its
              route chip — on a 20 px line; a readout with no padding of its own sat at 8 px and broke the
              one vertical edge the sheet has. Same token as the rows above and below it, so it cannot drift
              from them. */}
          {/* **The times and the adult fare share one row**, because they are the two figures a rider
              came for and neither needs a heading beside the other: times read left, the price reads
              right, and `$` is the only thing on the line that could be a price. The fare block used to
              be five stacked rows under a "From here" heading — a third of the sheet's height for one
              number and two estimates. */}
          <div className="flex min-h-9 items-baseline gap-3 px-3">
            {/* `data-arrivals` is a **test hook with a job**: the sheet's own text now contains the
                digits "3" and "11" (from the "Child (3-11)" concession label), so a suite asserting an
                arrival time against `textContent` would pass with every arrival removed. The attribute
                is what lets that assertion name the element it means. */}
            <span data-arrivals className="flex min-w-0 flex-1 items-baseline gap-3">
              {loading ? (
                <span className="h-5 w-24 animate-pulse rounded-sm bg-surface-2" />
              ) : incomplete ? (
                <span className="text-label text-muted">{t(locale, 'etasUnavailable')}</span>
              ) : arrivals.length > 0 ? (
                arrivals.map((arrival, slot) => (
                  <ArrivalSlot key={arrival.iso} arrival={arrival} first={slot === 0} />
                ))
              ) : (
                <span className="text-label text-muted">{t(locale, 'nothingDue')}</span>
              )}
            </span>
            {fares ? (
              <span className="shrink-0 text-body font-semibold text-text tabular-nums">
                {fares.adult}
              </span>
            ) : null}
          </div>
          {/* The estimates, right-aligned under the figure they are estimates *of*, so the column edge
              is what associates them rather than a repeated label. Icon-and-number only: at this size
              "Child (3–11)" and "JoyYou 60+ / disabled" are four times the width of what they qualify,
              and the words are still there for a screen reader. */}
          {fares && fares.concessions.length > 0 ? (
            <div className="flex flex-wrap justify-end gap-x-4 gap-y-1 px-3 pt-1">
              {fares.concessions.map((figure) => {
                const Glyph = figure.class === 'child' ? Baby : JoyYouCard
                const label = t(locale, figure.class === 'child' ? 'fareChild' : 'fareElderly')
                return (
                  <span key={figure.class} className="flex items-center gap-1.5 text-muted">
                    <Glyph size={15} aria-hidden className="shrink-0" />
                    {/* Not `aria-label` on the wrapper: an `aria-label` on a span with no role is
                        unreliable, and one with `role="img"` would REPLACE the figure it is naming. */}
                    <span className="sr-only">{label}</span>
                    <span className="text-caption tabular-nums">{figure.fare}</span>
                  </span>
                )
              })}
            </div>
          ) : null}
          {/* Only where the Scheme does not reach — an `A`/`NA` airport route — so it costs nothing on
              the routes where it would be noise. An absent line would read as a bug in the app rather
              than a fact about the route, and the rider would board the A21 expecting to pay $2. */}
          {fares && !joyYouEligible(routeNo) ? (
            <p className="m-0 px-3 pt-1 text-caption text-subtle">{t(locale, 'fareNoJoyYou')}</p>
          ) : null}
          {/* **Information above, things you can do below.** The sheet had four kinds of content in one
              undifferentiated stack; the hairline is the cheapest thing that says which half is which,
              and it is the same `border-border` rule `RouteFactSheet` puts above its legend. */}
          <hr className="mx-3 mt-3 mb-1 border-0 border-border border-t" />
          <SheetAction
            icon={Star}
            filled={saved}
            label={t(locale, saved ? 'removeFavorite' : 'addFavorite')}
            onClick={() => {
              toggle(row.stopId, routeId)
              if (saved) close()
            }}
          />
          {saved ? (
            <div className="px-3 pt-1 pb-2">
              <TagPicker favourite={favourite} />
            </div>
          ) : null}
          <SheetAction icon={MapPin} label={t(locale, 'viewStop')} onClick={onViewStop} />
        </>
      )}
    </BottomSheet>
  )
}

/** The heading's id, wired to the dialog's `aria-labelledby`. Static because only one sheet is ever open. */
const TITLE_ID = 'route-stop-sheet-title'

/**
 * ## Where the fare lives, and why it moved twice
 *
 * It began as a figure on the right of every stop row, which printed the same `$6.7` forty times while
 * competing with the stop's name for the one edge the ⋯ button also wants. ADR-158 made it a sticky
 * fare-*stage* header in the list; the owner's verdict was that **sticky text reads as a title** — a
 * section, a date, something you scroll within — and a price is not one, so the association with the
 * stops beneath it never formed. ADR-159 brought it here, where the sheet already names the stop.
 *
 * Its first shape here was five rows under a *"From here"* heading, which was a third of the sheet's
 * height for one number and two estimates. It is now two rows and no heading (ADR-160): the adult fare
 * rides the times row on the right, and the estimates sit under it sharing that column edge.
 */

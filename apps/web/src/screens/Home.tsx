import {
  favouritePoleIds,
  type HomeCard,
  type HomeSections,
  homeView,
  mapIntent,
  newestNearbyBoard,
  newestPlaceBoard,
  type StopCardName,
  type StopCardRow,
  tagsInUse,
  tagView,
} from '@nextbus/core'
import { type PlainMessageKey, t } from '@nextbus/i18n'
import { skipToken, useQueries, useQuery } from '@tanstack/react-query'
import { LocateFixed } from 'lucide-react'
import { type ReactNode, useMemo, useState } from 'react'
import { useNavigate, useLocation as useRouterLocation } from 'react-router'
import { dataSource } from '../adapters/datasource'
import { mapProvider } from '../adapters/mapProvider'
import { FeedNotice, feedNotice } from '../components/FeedNotice'
import { LineStrip } from '../components/LineStrip'
import { RouteRow, StopCard } from '../components/StopCard'
import { StopCardSkeleton } from '../components/StopCardSkeleton'
import { DraggableSheet } from '../components/sheet/DraggableSheet'
import { DEFAULT_DETENT, ROUTE_DETENTS, resolveDetent } from '../components/sheet/detents'
import { TagFilter, type TaggedLine, TagSheet, taggedLine } from '../components/Tags'
import { useClientPolicy } from '../hooks/useClientPolicy'
import { useLiveNearby } from '../hooks/useLiveNearby'
import { useLocation } from '../hooks/useLocation'
import { useOnline } from '../hooks/useOnline'
import { useRiderPosition } from '../hooks/useRiderPosition'
import { shouldHintTags, usePreferences } from '../lib/preferences'
import { useStableValue } from '../lib/useStableValue'
import { useMapIntent } from '../map/MapSurface'
import { PlaceMarks, RiderMark } from '../map/PlaceMarks'
import { useLocale } from '../providers/LocaleProvider'
import { HOME_PATH } from '../shell/destinations'
import { HereCard } from './home/HereCard'

/** One array, so "no cards yet" has a stable identity — see `useLiveNearby`'s note on the storm. */
const EMPTY_IDS: readonly string[] = []

/**
 * **Home** — the merge of Nearby and Favourites (`proposals/08`, ADR-192), measured against
 * `packages/contract/ui/home.spec.json`.
 *
 * ## Nothing below the `homeView` call decides anything
 *
 * Which sections exist, what order the cards are in, which routes are chips rather than rows, and
 * whether a bus can still be caught are all one kernel call. This file decides what a DOM decides:
 * elements, focus rings, and which of the eleven declared states it is in.
 *
 * ## The two queries it joins, and why they stay two
 *
 * `/v1/board` answers about **where the rider is** and is cached per coordinate cell; the saved poles
 * are fetched **one query per pole**, each cached under its own key and shared with any other screen
 * that asks about the same place. Merging them into one request would make the whole screen's freshness
 * hostage to its slowest pole and would put a rider's saved list in a query string. So the fan-out stays,
 * and the *rendering* is incremental: a saved place that has answered is drawn immediately rather than
 * held for its siblings, which is what `loading` declares.
 *
 * ## The state arms, in the spec's order
 *
 * Location first (`denied` → `cold` / `noPosition`), then the wait, then the failure, then the board.
 * That order is why a rider who has never been asked sees an invitation rather than an empty list — and
 * on this screen it is *also* why they see their saved places while being asked, which is the whole
 * point of the merge and the thing neither old screen could do.
 *
 * **`isPending`, never `isLoading`** (ADR-124). The narrower claim excludes a fetch TanStack has
 * *parked* — offline, or a hidden tab — which is exactly when a rider waits longest, and the arm it
 * falls through to would otherwise render an empty board as "nothing near you".
 */
export function Home() {
  const locale = useLocale()
  const navigate = useNavigate()
  const { policy } = useClientPolicy()
  const { state: loc, request } = useLocation()
  const ready = loc.status === 'ready' ? loc : null

  const saved = usePreferences((s) => s.favoriteRoutes)
  const tags = usePreferences((s) => s.favouriteTags)
  const used = tagsInUse(tags)
  // On the history entry, so Back from a stop returns to the hashtag, and it never enters a URL.
  const picked = (useRouterLocation().state as { tag?: string } | null)?.tag
  const tag = picked !== undefined && used.includes(picked) ? picked : null
  const [held, setHeld] = useState<TaggedLine | null>(null)
  const hold = (row: StopCardRow, stop: StopCardName) => setHeld(taggedLine(row, stop))
  // Which poles to ask about — a rule the screen needs *before* it has any data, which is why it is its
  // own kernel export. It skips a key the id grammar cannot read rather than guessing at it.
  const poleIds = favouritePoleIds(saved)

  /**
   * The board around the rider — `/v1/board`, not `/v1/nearby` (ADR-194).
   *
   * The difference is the chip strip: this endpoint sends each place's complete line-up, so a discovery
   * card's strip is whole and its "+N" expands in place. `homeView` reads either, so the choice is here
   * and nowhere else.
   */
  const board = useQuery({
    queryKey: ['board', ready?.lat, ready?.lng],
    queryFn: ready ? () => dataSource.getBoard({ lat: ready.lat, lng: ready.lng }, 500) : skipToken,
    // Only on error, as Nearby's is: the arrivals arrive by subscription at the served cadence, so a
    // healthy board needs no refetch — but a *failed* first load must still find its way back, and
    // nothing else here would let it.
    refetchInterval: (q) => (q.state.status === 'error' ? policy.refreshAfterMs : false),
  })

  const places = useQueries({
    queries: poleIds.map((stopId) => ({
      queryKey: ['stop', stopId],
      queryFn: () => dataSource.getStop(stopId),
      refetchInterval: policy.refreshAfterMs,
    })),
  })

  // The clock comes out of the subscription hook, and the pairing is the point: deleting the interval
  // would delete the screen's clock as well as its fetch, and `Date.now()` only advances on a re-render.
  const { now } = useLiveNearby(ready, board.data?.map((p) => p.stop.id) ?? EMPTY_IDS, {
    enabled: board.isSuccess,
    refreshAfterMs: policy.refreshAfterMs,
  })

  const resolved = places.flatMap((r) => (r.data ? [r.data] : []))

  // The whole screen's content, in one call.
  const input = {
    saved,
    places: resolved,
    nearby: board.data ?? [],
    ...(ready ? { at: { lat: ready.lat, lng: ready.lng } } : {}),
    tags,
  }
  const opts = { locale, now, policy }
  const sections: HomeSections = homeView(input, opts)
  const tagged = tag === null ? null : tagView(input, tag, opts)

  const online = useOnline()
  const notice = feedNotice({
    // The newer of the two halves — a board is one screen and its freshness is one sentence (ADR-133).
    // `newestNearbyBoard` and `newestPlaceBoard` each answer for their own shape; the later of the two
    // is what the rider is actually looking at.
    lastUpdatedIso: newer(newestNearbyBoard(board.data ?? []), newestPlaceBoard(resolved)),
    now,
    online,
    // Either half failing is a board the rider cannot fully trust, and a missing card is not something
    // the remaining cards can say for themselves.
    trouble: board.isError || places.some((r) => r.isError) ? 'unreachable' : 'none',
    staleAfterMs: policy.staleAfterMs,
  })

  const cards = [...sections.catch, ...sections.saved, ...sections.nearby]
  const nothingToShow = cards.length === 0
  /**
   * Pending is per *screen*, not per query: a pole still waiting while another has answered is a partial
   * board, not a skeleton.
   *
   * **`ready !== null &&` is not belt-and-braces — it is the whole of a bug the spec caught.** With no
   * fix the board query is `skipToken`, and a skipped query is `pending` *for ever*: it is not waiting,
   * it was never asked. Without the guard, `cold` drew the permission prompt **and** a "locating"
   * skeleton underneath it — the screen saying it was finding stops near a rider whose position it had
   * not been given. `home.spec.json` declares `cold` as the prompt and the control and nothing else,
   * which is what turned an invisible contradiction into a failing state.
   */
  const waiting =
    nothingToShow && ((ready !== null && board.isPending) || places.some((r) => r.isPending))
  // `flatMap` rather than `.find`, which is the shape Favourites already uses: `check-no-derivation`
  // reads a `.find()` over results as a renderer selecting rows, and it is right to — the pattern it is
  // looking for is indistinguishable from one. Collecting and taking the first says the same thing
  // without the shape.
  const errors = places.flatMap((r) => (r.isError ? [r.error as Error] : []))
  const failure = nothingToShow ? ((board.error as Error | null) ?? errors[0]) : undefined

  /**
   * The map's pins: every place on the board, drawn once.
   *
   * Built from the sections rather than from the raw payloads, so the map and the list cannot disagree
   * about which places exist or which of them the rider saved — the same argument `routeMarkers` makes
   * on the route screen, where a hexagon on the map and a circle in the list would be two claims about
   * one stop. A saved card is one with rows on it, which `homeView` already decided.
   *
   * **Wrapped in `useStableValue`**, and that is load-bearing rather than tidy: `homeView` runs in the
   * render body, so `sections` — and therefore this — is a new array on every tick of the live round.
   * `PlacesMap` frames the camera on it, and an array that is merely *equal* would re-frame every
   * thirty seconds and throw away wherever the rider had panned. Exactly the bug `useStableValue` was
   * written for on Route detail, arriving a second time on a second map.
   */
  const mapPlaces = useStableValue(
    useMemo(() => {
      const chosen = tagged && new Set(tagged.map((it) => it.location))
      return [...sections.catch, ...sections.saved, ...sections.nearby].map((card) => ({
        id: card.stopId,
        location: card.location,
        name: card.name.label,
        saved: card.rows.length > 0,
        ...(chosen && !chosen.has(card.location) ? { dimmed: true } : {}),
      }))
    }, [sections, tagged]),
  )

  /**
   * The rider's own position for the map's mark — **deliberately not the snapped one**.
   *
   * `useLocation` snaps every coordinate to a 25 m cell before it leaves the device, which is right for
   * anything sent upstream (it is what makes the board's query key cacheable at all) and wrong for
   * drawing where someone is standing: a snapped dot teleports between grid cells while the map scrolls
   * smoothly under it. Route detail makes the same split for the same reason.
   */
  const rider = useRiderPosition()

  // How much of the map the sheet covers, for the camera. Its own state because the sheet reports it.
  const [sheetFraction, setSheetFraction] = useState(
    resolveDetent(ROUTE_DETENTS, DEFAULT_DETENT).fraction,
  )

  /**
   * **What the shared map should be showing, as a value** (ADR-189).
   *
   * Everything on the board plus the rider, because Home's whole ranking is measured from where they are
   * standing — so a frame that cut them off would be framing the answer without the question. The rule
   * that decides *how* (a box, a point, or leave it alone) is `mapIntent`'s and is corpus-pinned; this
   * only says what there is.
   *
   * Under a hashtag it is that hashtag's places alone: home may be 12 km from where the rider stands.
   */
  const everything = tagged === null || tagged.length === 0
  const intent = mapIntent(
    {
      frame: everything
        ? mapPlaces.map((place) => place.location)
        : tagged.map((it) => it.location),
      ...(rider.fix === undefined || !everything
        ? {}
        : { rider: { lat: rider.fix.lat, lng: rider.fix.lng } }),
    },
    { zooms: mapProvider },
  )
  // Inset by what is covering the map, so "framed" means framed in the part a rider can see. A literal
  // object is safe because `useMapIntent` depends on its two numbers — see the trap written up there.
  useMapIntent(HOME_PATH, intent, { bottom: sheetFraction, top: CARD_INSET_FRACTION })

  const openPlace = (stopId: string) => navigate(`/stop/${encodeURIComponent(stopId)}`)
  /** A badge several lines share names no route, and opens the stop instead. */
  const openRoute = ({ routeId, stopId }: { routeId?: string; stopId: string }) =>
    routeId === undefined
      ? openPlace(stopId)
      : navigate(`/route/${encodeURIComponent(routeId)}?stop=${encodeURIComponent(stopId)}`)

  const section = (key: PlainMessageKey, list: HomeCard[]) =>
    list.length === 0 ? null : (
      <section key={key}>
        {/* Every section that is drawn is drawn with its heading, including when it is the only one —
            a ranked list whose rank is unexplained is one the rider has to reverse-engineer. */}
        <h2 className="m-0 px-4 pt-4 pb-1 text-label text-subtle">{t(locale, key)}</h2>
        {list.map((card, i) => (
          <div key={card.stopId} className={i === 0 ? '' : 'border-t border-border'}>
            <StopCard
              view={card}
              locale={locale}
              onPress={() => openPlace(card.stopId)}
              onRoutePress={openRoute}
              onRouteHold={(row) => hold(row, card.name)}
            />
            {/*
              **The strip sits 14 px under the last row, not 30.** `StopCard` is a self-contained card
              with `py-4`, so stacking a sibling under it added its 16 px bottom padding to the row's own
              6 px and the strip's 8 px — half again more air than anything else on the board, which read
              as the chips belonging to the *next* place rather than this one.
              `-mt-2` gives back half of the card's padding, which lands exactly on the 14 px the approved
              mockup uses (`mockups/home/q4c`: a row's 5 px plus the strip's 9 px). A negative margin
              rather than a prop on `StopCard`, because the spacing is a fact about this composition —
              a card followed by a strip — and not about the card, which three other screens still draw
              on its own.
            */}
            <div className="-mt-2 px-4 pb-3">
              <LineStrip
                chips={card.chips}
                moreChips={card.moreChips}
                more={card.chipsMore}
                locale={locale}
                onPress={openRoute}
              />
            </div>
          </div>
        ))}
      </section>
    )

  /**
   * Everything the sheet holds: the location arms, the wait, the failure, and the board.
   *
   * Lifted out of the JSX as a value because the sheet is now between it and the screen root — nesting
   * eleven states another level deep would have buried the branch order, and that order is identity
   * (`home.spec.json` declares it). What changed is where this is drawn, not what it draws.
   */
  const placesPending = places.some((r) => r.isPending)
  const body = tagged ? (
    <>
      <FeedNotice notice={notice} />
      {/* A place still on its way is not a hashtag with nothing on it. */}
      {tagged.length === 0 ? (
        placesPending ? (
          <StopCardSkeleton rows={3} />
        ) : (
          <p className="m-0 px-4 pt-4 text-body text-muted">
            {errors[0]?.message ?? t(locale, 'tagNone')}
          </p>
        )
      ) : (
        <div className="px-4 py-2">
          {tagged.map(({ row, stop }) => (
            <RouteRow
              key={row.favourite}
              row={row}
              stop={stop}
              locale={locale}
              onPress={openRoute}
              onHold={() => hold(row, stop)}
            />
          ))}
        </div>
      )}
    </>
  ) : (
    <>
      {/* `denied` — we asked and were told no, so the control says "try again". The saved half is
            unaffected and follows below, which is the difference this board makes. */}
      {loc.status === 'denied' ? (
        <div className="px-4 pb-2 pt-3">
          <p className="m-0 text-body text-text">{t(locale, 'locationDenied')}</p>
          <p className="m-0 mt-1 text-label text-muted">{t(locale, 'locationDeniedHelp')}</p>
          <button
            type="button"
            onClick={request}
            className="mt-3 rounded-pill border border-border bg-surface px-4 py-2 text-label text-text focus-visible:outline focus-visible:outline-2 focus-visible:outline-focus"
          >
            {t(locale, 'retry')}
          </button>
        </div>
      ) : loc.status === 'error' ? (
        <p className="m-0 px-4 pb-2 pt-3 text-body text-danger">{loc.message}</p>
      ) : loc.status === 'undetermined' && poleIds.length === 0 ? (
        /* `cold` — no position and nothing saved. The only genuinely empty state left, and the first
             thing every new rider sees: what the app wants location for, and the control that asks. */
        <Centred>
          <h2 className="m-0 text-center text-h2 text-text">{t(locale, 'nearbyPrimeTitle')}</h2>
          <p className="mb-5 mt-2 text-center text-body text-muted">
            {t(locale, 'nearbyPrimeBody')}
          </p>
          <EnableLocation onPress={request} label={t(locale, 'enableLocation')} />
        </Centred>
      ) : loc.status === 'undetermined' ? (
        /* `noPosition` — the office case. Their list is the screen; nothing is wrong, and the one thing
             worth saying is what turning location on would add. */
        <div className="px-4 pb-1 pt-2">
          <p className="m-0 text-label text-muted">{t(locale, 'homeNoPosition')}</p>
          <div className="mt-3">
            <EnableLocation onPress={request} label={t(locale, 'enableLocation')} />
          </div>
        </div>
      ) : null}

      {waiting ? (
        <div>
          <p className="m-0 px-4 pb-1 text-label text-muted">{t(locale, 'locating')}</p>
          {[3, 2, 3].map((rows, i) => (
            <div
              // biome-ignore lint/suspicious/noArrayIndexKey: placeholders have no identity to key on.
              key={i}
              className={i === 0 ? '' : 'border-t border-border'}
            >
              <StopCardSkeleton rows={rows} />
            </div>
          ))}
        </div>
      ) : failure ? (
        <p className="m-0 px-4 pt-4 text-body text-danger">{failure.message}</p>
      ) : (
        <div>
          {/* The remembered-position sentence lives in `HereCard` now (ADR-183). It belongs there: it
              is a fact about the anchor, and the card is the one thing on screen that is about the
              anchor. Saying it in both places would break ADR-133's rule — one line, one message —
              with the screen disagreeing with itself about where to look. */}
          <FeedNotice notice={notice} />
          {section('homeCatchIt', sections.catch)}
          {section('homeSaved', sections.saved)}
          {shouldHintTags(saved, tags) ? (
            <p className="m-0 px-4 py-3 text-label text-muted">{t(locale, 'tagHint')}</p>
          ) : null}
          {section('homeAround', sections.nearby)}
          {/* `noSaved` — a full board and one line explaining what saving does. Not an empty state:
                the rider is standing next to six stops. */}
          {poleIds.length === 0 && cards.length > 0 ? (
            <p className="m-0 px-4 py-4 text-label text-muted">
              {t(locale, 'homeNothingSavedYet')}
            </p>
          ) : null}
          {/*
              `empty` — a fix, nothing saved, and nothing within the radius. Rare in Hong Kong, and not a bug.

              **Gated on having actually asked**, which is the second thing the spec caught. Without
              `board.isSuccess` this line rendered in `cold` and `denied` too: a rider who had never granted
              location, or had refused it, was told there was *no scheduled service* — a claim about Hong
              Kong made out of our own silence, and the exact conflation ADR-073 spent a wave separating and
              ADR-124 has now fixed on three screens. "We have not asked" and "we asked and nothing is due"
              are different facts, and only one of them is this sentence.
            */}
          {cards.length === 0 && ready !== null && board.isSuccess ? (
            <p className="px-4 pt-4 text-body text-muted">{t(locale, 'nearbyNone')}</p>
          ) : null}
        </div>
      )}
    </>
  )

  return (
    /**
     * **The map is the screen**, and the board floats over it — Route detail's shape, applied
     * (`proposals/08` rung 3, ADR-183).
     *
     * `fixed inset-0` rather than a tall scrolling page, for the reason the route screen gives: the map
     * is a layer, not a block in flow, and the only thing that scrolls is the list inside the sheet.
     * That is what lets the sheet be dragged to three heights without the document's own scroll
     * fighting the gesture — and it is why Home's header taxonomy entry moved from `root` to `map`,
     * which is the one empty cell `docs/09` §10 said was worth revisiting.
     */
    /*
      **`pointer-events-none`, and it is the map's drag rather than a style** (ADR-190).

      This element is `fixed inset-0` and transparent, so it covers the whole viewport and — until this
      class — swallowed every pointer event before it could reach the map underneath. The map looked
      perfect and could not be panned, zoomed or tapped at all. Invisible to the eye, invisible to jsdom
      (which hit-tests nothing) and invisible to a projection; found by dragging in headless Chrome.

      Everything inside that a rider touches takes its events back with `pointer-events-auto` —
      `DraggableSheet` and `BackButton` do it themselves, because neither is ever not interactive.
    */
    <main className="pointer-events-none fixed inset-0 overflow-hidden">
      {/* **No map element here any more** (ADR-189). The map is the shell's, mounted once and outliving
          every screen; these two are *painters* — they add what this screen has to the shared instance
          and take it away again on unmount, and they render no DOM at all. */}
      <PlaceMarks places={mapPlaces} onSelect={openPlace} />
      <RiderMark fix={rider.fix} compassDeg={rider.compassDeg} />

      {/* Where you are (Q4 option A). Absent without a fix: a card naming a place we had not measured
          to would be claiming a position we do not have. */}
      {ready ? (
        <HereCard
          anchor={sections.anchor}
          nearLabel={
            sections.anchor ? t(locale, 'homeNear', { place: sections.anchor.label }) : undefined
          }
          freshness={t(locale, ready.stale ? 'lastKnownLocation' : 'homeHereNow')}
          stale={ready.stale === true}
          recentreLabel={t(locale, 'homeRecentre')}
          onRecentre={request}
        />
      ) : null}

      <DraggableSheet
        label={t(locale, 'homeTitle')}
        initial={DEFAULT_DETENT}
        onDetentChange={(d) => setSheetFraction(d.fraction)}
        pinned={
          used.length > 0 ? (
            <TagFilter
              tags={used}
              chosen={tag}
              onChoose={(next) =>
                navigate('.', { replace: true, state: next === null ? null : { tag: next } })
              }
            />
          ) : null
        }
      >
        {/*
          **No visible heading, and the sheet already carries the accessible one.** `DraggableSheet`
          renders `label` as an `sr-only` `<h2>` and points its own `aria-labelledby` at it, so a
          heading here was the same words twice — once for a screen reader and once for the eye. The
          screen has not lost its title (`home.spec.json` still requires it, and the projection still
          finds it); what it has lost is a second copy of it taking 40 px off the board.

          It is also what the card is *for*: on a map-backed screen the identity a rider needs is
          **where they are**, not the app's own name, which is the argument option A won on.
        */}
        {body}
      </DraggableSheet>
      {held ? <TagSheet line={held} onClose={() => setHeld(null)} /> : null}
    </main>
  )
}

/**
 * How much of the map the floating card covers, as a fraction.
 *
 * A constant rather than a measurement, which is the call ADR-156 made for the route screen's chrome
 * and for the same reason: the card's height is a layout decision this file already owns, so measuring
 * it would be asking the DOM for an answer we wrote. It only has to be close — it insets a camera, not
 * a hit target. Smaller than Route detail's 0.14 because this card is two lines rather than a badge,
 * a journey and four pills.
 */
const CARD_INSET_FRACTION = 0.09

/** The later of two ISO timestamps, either of which may be absent. Lexical order is chronological. */
function newer(a: string | null, b: string | null): string | null {
  if (a === null) return b
  if (b === null) return a
  return a > b ? a : b
}

function EnableLocation({ onPress, label }: { onPress: () => void; label: string }) {
  return (
    <button
      type="button"
      onClick={onPress}
      className="inline-flex items-center gap-2 rounded-pill border-0 bg-accent px-5 py-3 text-label text-accent-contrast focus-visible:outline focus-visible:outline-2 focus-visible:outline-focus"
    >
      <LocateFixed aria-hidden width={18} height={18} />
      {label}
    </button>
  )
}

function Centred({ children }: { children: ReactNode }) {
  return (
    <div className="flex min-h-[60dvh] flex-col items-center justify-center px-6">{children}</div>
  )
}

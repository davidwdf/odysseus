import {
  type DepartureToken,
  mapIntent,
  newestPlaceBoard,
  type PlaceRouteRow,
  placeDetailView,
} from '@nextbus/core'
import { operatorName, poleSideLabel, serviceLabels, t } from '@nextbus/i18n'
import { useQuery } from '@tanstack/react-query'
import { useCallback, useEffect, useMemo, useRef, useState } from 'react'
import { useNavigate, useParams, useSearchParams } from 'react-router'
import { dataSource } from '../adapters/datasource'
import { mapProvider } from '../adapters/mapProvider'
import { BearingArrow } from '../components/BearingArrow'
import { DepartureAxis } from '../components/DepartureAxis'
import { FeedNotice, feedNotice } from '../components/FeedNotice'
import { PlaceRow } from '../components/PlaceRow'
import { DraggableSheet } from '../components/sheet/DraggableSheet'
import { DEFAULT_DETENT, ROUTE_DETENTS, resolveDetent } from '../components/sheet/detents'
import { useClientPolicy } from '../hooks/useClientPolicy'
import { useLiveEtas } from '../hooks/useLiveEtas'
import { useLocation } from '../hooks/useLocation'
import { useOnline } from '../hooks/useOnline'
import { StopSign } from '../icons'
import { usePreferences } from '../lib/preferences'
import { useStableValue } from '../lib/useStableValue'
import { useMapIntent } from '../map/MapSurface'
import { PlaceMarks } from '../map/PlaceMarks'
import { useLocale } from '../providers/LocaleProvider'
import { BackButton } from '../shell/BackButton'
import { PLACE_PATH } from '../shell/destinations'

/**
 * Place detail, rendered by React DOM from the identical kernel function the React Native screen uses
 * (WP6-3b). Put this file beside `apps/mobile/app/stop/[id].tsx` and the difference is elements, classes
 * and motion: `placeDetailView` produces the summary and its two separator widths, every kerb heading and
 * the compass side appended to it, each kerb's walk, the grouping itself, every row's three-way readout, and
 * the map's pins — once, for both.
 *
 * `packages/contract/ui/place-detail.spec.json` declares what it must show in each of thirteen states, and
 * `test/place-detail-states.test.tsx` drives every projected one — as does
 * `apps/mobile/test/place-detail-states.test.tsx`, from the same file and the same corpus fixtures.
 *
 * ## Three places this deliberately differs from the RN screen, all of them declared `idiom`
 *
 *  · **The header is in the document flow, first**, where the RN screen floats a collapsing header over its
 *    scroll content and therefore renders it last. Both put the name at the top of the screen; only this one
 *    puts it first for a keyboard and a screen reader. It is why each driver reads its own chrome first.
 *  · **The map is a plain sticky panel**, not a hero that crops into a picture-in-picture (ADR-045). The
 *    *pins* are not idiom and are not re-derived; where the map goes is.
 *  · **No pull-to-refresh**, for the reason Nearby's spec gives: since WP5-7 the arrivals arrive by
 *    subscription at the served cadence, so a manual refresh is reassurance rather than how a rider gets
 *    fresh data.
 */
export function PlaceDetail() {
  const { id } = useParams<{ id: string }>()
  const [search] = useSearchParams()
  // The member pole the rider arrived from (route → place), if any — its group sorts to the top.
  const arrivedFromPole = search.get('pole') ?? undefined
  const locale = useLocale()
  const navigate = useNavigate()
  const { policy } = useClientPolicy()
  /**
   * The rider's saved keys, straight from the store — and **the screen's only new input** for Q5.
   *
   * The two zones the axis sits above are both derived from it in the kernel, so nothing here filters or
   * orders anything. It is read as the raw array rather than a set because `placeDetailView` builds the
   * set once; two of them would be a second answer to "did they save this" waiting to disagree.
   */
  const saved = usePreferences((s) => s.favoriteRoutes)
  // A silent read: this screen never prompts for location, and shows a distance only if a fix already exists.
  const { state: loc } = useLocation()
  const here = loc.status === 'ready' ? { lat: loc.lat, lng: loc.lng } : null

  const query = useQuery({
    queryKey: ['stop', id],
    enabled: !!id,
    queryFn: () => dataSource.getStop(id as string),
    // Only on error, and the same shape as the RN screen's. The ETAs arrive by subscription, so a healthy
    // screen needs no refetch — but a failed first load must find its way back, and nothing else here would
    // let it: `retry` is 1, `refetchOnWindowFocus` is false, and there is no pull-to-refresh. Dropping it
    // outright is what made a lost first packet a permanently dead screen (ADR-079).
    refetchInterval: (q) => (q.state.status === 'error' ? policy.refreshAfterMs : false),
  })

  // The clock comes back out of the subscription hook: `refetchInterval` was this screen's clock as well as
  // its fetch, so the hook that replaced the fetch hands the clock back. Read `Date.now()` here instead and
  // the readouts silently stop ageing.
  const { now } = useLiveEtas(id, {
    enabled: query.isSuccess,
    refreshAfterMs: policy.refreshAfterMs,
  })

  /**
   * The whole screen's content, in one call. Nothing below this line decides anything.
   *
   * The **words** it composes with are handed in and never imported by the kernel (ADR-054: core owns the
   * rule, the catalogue owns the word), and they are the identical four the RN screen passes — `operatorName`
   * and `poleSideLabel` both live in `@nextbus/i18n` precisely so that this is a second *call* and not a
   * second table.
   */
  const view = query.data
    ? placeDetailView(query.data, {
        locale,
        now,
        policy,
        ...(here === null ? {} : { here }),
        ...(arrivedFromPole === undefined ? {} : { arrivedFromPole }),
        saved,
        labels: {
          operator: (o) => operatorName(o, locale),
          servedBy: t(locale, 'servedBy'),
          routeCount: (n) => `${n} ${t(locale, 'routesLabel')}`,
          side: (octant) => poleSideLabel(octant, locale),
          service: serviceLabels(locale),
        },
      })
    : undefined

  /**
   * The screen's freshness notice (ADR-133, wired here by ADR-150).
   *
   * Read off the **payload** rather than the view, and that is not an oversight: `PlaceDetailView` carries no
   * `lastUpdatedIso` the way `RouteDetailView` does, because a place's boards are one per row and the answer
   * is the same `newestBoard` rule either way — see `newestPlaceBoard`. The subscription writes each round
   * into the query cache (`useLiveEtas`), so these timestamps age when the feed stops, whatever the last
   * fetch did.
   */
  const online = useOnline()
  const notice = feedNotice({
    lastUpdatedIso: newestPlaceBoard(query.data === undefined ? [] : [query.data]),
    now,
    online,
    trouble: query.isError ? 'unreachable' : 'none',
    staleAfterMs: policy.staleAfterMs,
  })

  const openRoute = (row: PlaceRouteRow | DepartureToken) =>
    navigate(`/route/${encodeURIComponent(row.routeId)}?stop=${encodeURIComponent(row.stopId)}`)

  // Scroll-spy: which kerb section is at the top of the list, so its map dot can be emphasised — and the
  // list-side twin, tapping a heading (or a dot) to bring that section up. Both are *geometry*, which is why
  // this is the one part of the file `check-no-derivation` has to be told about by name.
  const sections = useRef(new Map<string, HTMLElement>())
  const [activePole, setActivePole] = useState<string | null>(null)
  const registerSection = useCallback((poleId: string, el: HTMLElement | null) => {
    if (el) sections.current.set(poleId, el)
    else sections.current.delete(poleId)
  }, [])
  // The page scrolls, not an element inside it, so the listener is the window's. An `onScroll` on the
  // `<main>` would never fire — a DOM detail with no analogue in the RN screen, whose `Animated.ScrollView`
  // *is* the scroller.
  //
  // `id` is the dependency and the effect body does not name it, which is deliberate and is the same shape
  // `useLiveNearby` documents: the section registry is a **ref**, so nothing about a new place reaches this
  // effect on its own — and the one thing that has to happen when the place changes is the *initial*
  // highlight, before any scroll. The listener itself reads the registry live and never goes stale.
  /** The sheet's own scroller — the element the spy measures against, since the page no longer scrolls. */
  const scroller = useRef<HTMLElement | null>(null)
  // biome-ignore lint/correctness/useExhaustiveDependencies: `id` is what a new place changes; see above
  useEffect(() => {
    const onScroll = () => {
      // The last section whose heading has reached the line just under the sticky map, else the first — so a
      // dot is always lit. A plain loop rather than a `.reduce`, because the gate's shape rules are about a
      // *renderer deciding something* and a scroll offset is not that.
      //
      // **The line is the card's own bottom edge, and that is the whole of one bug.** It used to be
      // `STICKY_TOP + MAP_HEIGHT` — 206 — while the snap point was 214, so a section scrolled to by a tap
      // landed *below* the line the spy tested and the section above it stayed lit: tapping any kerb
      // highlighted the wrong dot, every time. `apps/mobile` cannot have this bug, because one `listTop`
      // feeds both its reaction and its `scrollToPole`.
      //
      // Measured rather than recomputed, which is the stronger version of the same fix: there is no second
      // expression that can drift from `SECTION_SNAP`, and while the card is still travelling to its dock
      // the line travels with it — which is what "has this heading cleared the map" means at any scroll
      // position. The fallback is for the frame before the card exists.
      // **The line is the sheet's own top edge now** (ADR-189), and the rule is simpler than the one it
      // replaces because the geometry is. There is no docked card to clear: the content scrolls inside the
      // sheet, so a heading is "the one you are reading" exactly when it has reached the top of the
      // scroller. `scrollMarginTop` is zero for the same reason — `scrollIntoView` already lands there.
      //
      // Keeping the note the old rule earned, because the trap is the same one wearing new geometry: the
      // spy's line and the snap point have to be **one expression**. They were two numbers (206 and 214)
      // once, and tapping any kerb lit the dot above the one it scrolled to, every time, on every place
      // with more than one kerb. Measured rather than recomputed is what makes them one.
      const box = scroller.current
      const line = (box === null ? 0 : box.getBoundingClientRect().top) + SPY_TOLERANCE
      let active: string | null = null
      let best = Number.NEGATIVE_INFINITY
      let firstId: string | null = null
      let firstTop = Number.POSITIVE_INFINITY
      for (const [poleId, el] of sections.current) {
        const top = el.getBoundingClientRect().top
        if (top < firstTop) {
          firstTop = top
          firstId = poleId
        }
        if (top <= line && top > best) {
          best = top
          active = poleId
        }
      }
      setActivePole(active ?? firstId)
    }
    onScroll()
    // The **sheet's** scroller, not the window's: `<main>` is `fixed inset-0` now and the document does
    // not scroll at all, so a window listener would never fire. The RN screen's `Animated.ScrollView`
    // always was the scroller; this is the DOM finally agreeing with it.
    const box = scroller.current
    box?.addEventListener('scroll', onScroll, { passive: true })
    return () => box?.removeEventListener('scroll', onScroll)
  }, [id])
  const scrollToPole = (poleId: string) => {
    // `scrollIntoView` rather than a computed offset, so the browser honours `scroll-behavior: smooth` and
    // the rider's reduced-motion setting without this screen owning either decision. Where it lands is
    // `scrollMarginTop: LIST_TOP` on the section, which is the spy's line.
    sections.current.get(poleId)?.scrollIntoView({ block: 'start' })
  }

  /**
   * How tall the bottom-most kerb group is, so the page can be padded with **just enough** room for it to
   * scroll up under the docked map — and not a whole empty screen. `apps/mobile` measures the same thing
   * (`lastGroupH`) for the same reason.
   *
   * Without it the last dot cannot be reached at all: a place whose content is shorter than a viewport
   * stops scrolling before its final heading gets anywhere near the line, so tapping that dot moves nothing
   * and lights nothing. It is also why the map barely docked — there was not enough page to dock against.
   *
   * A React 19 ref callback returning its own cleanup, which is what lets the observer live and die with the
   * element rather than needing a second ref and an effect. `ResizeObserver` is guarded because jsdom has
   * none; there the tail is 0 and the padding falls back to its floor, which is the right answer for an
   * environment that does not lay anything out.
   */
  const [tailH, setTailH] = useState(0)
  const measureTail = useCallback((el: HTMLElement | null) => {
    if (el === null) return
    const apply = () => setTailH(el.getBoundingClientRect().height)
    apply()
    if (typeof ResizeObserver === 'undefined') return
    const observer = new ResizeObserver(apply)
    observer.observe(el)
    return () => observer.disconnect()
  }, [])
  const tailPadding = tailRoom(view?.grouped === true, tailH)

  /** How much of the map the sheet covers, for the camera. Its own state because the sheet reports it. */
  const [sheetFraction, setSheetFraction] = useState(
    resolveDetent(ROUTE_DETENTS, DEFAULT_DETENT).fraction,
  )

  /**
   * **What the shared map should be showing** (ADR-189): this place's boarding points, and the focused
   * kerb when the rider has picked one.
   *
   * No rider in the frame, deliberately, and the contrast with Home is the point — Home's whole board is
   * ranked from where someone is standing, so framing them is framing the question; here a rider eight
   * kilometres away would zoom three kerbs down to a smudge to keep a dot on screen that says nothing.
   * The distance is already on the summary line in words.
   */
  const intent = mapIntent(
    { frame: view?.pins.map((pin) => pin.location) ?? [] },
    {
      zooms: mapProvider,
    },
  )
  useMapIntent(PLACE_PATH, intent, { bottom: sheetFraction })

  /**
   * The place's boarding points, as marks on the shared map — the kernel's `pins`, already folded,
   * labelled and coloured (ADR-086), turned into what a painter places.
   *
   * `useStableValue` for the reason Home's own note gives: the view is rebuilt on every live round, so an
   * array that is merely *equal* would tear down and re-place every marker every thirty seconds.
   */
  const mapPlaces = useStableValue(
    useMemo(
      () =>
        (view?.pins ?? []).map((pin) => ({
          // The first folded pole, which is what `MiniMap`'s dot carried and what `scrollToPole` takes.
          id: pin.ids[0] ?? '',
          location: pin.location,
          name: pin.label ?? view?.name.label ?? '',
          saved: false,
        })),
      [view?.pins, view?.name.label],
    ),
  )

  return (
    /**
     * **The map is the screen, and the place floats over it** — Home's shape, applied (ADR-189).
     *
     * `fixed inset-0` rather than a tall scrolling page: the map is a layer the shell owns, not a block in
     * this document's flow, and the only thing that scrolls is the list inside the sheet. That is the
     * change §0c of `proposals/08` predicted — *"Place detail stops being `collapsing` and becomes
     * `map`"* — and the header taxonomy entry moved with it.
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
      {/* A painter, not a map: the pins go onto the shell's instance and come off again on unmount.
          Tapping one still brings its kerb up, which is the list-side twin of tapping a heading. */}
      <PlaceMarks places={mapPlaces} activeId={activePole} onSelect={scrollToPole} />
      {/* The back control does not wait for the data, deliberately, so a rider can leave a screen that is
          still loading. */}
      <BackButton />

      {/*
        **The skeleton is the fallback arm, and that is a bug fix.** It used to read
        `isLoading ? skeleton : isError ? message : view ? content : null`, and that trailing `null` is
        reachable: `isLoading` is `isPending && isFetching`, so a query that is pending and **not fetching** —
        a paused retry — matched none of the three arms and the screen rendered *nothing at all*, for ever.
        Measured on 2026-08-05 against a 404 on both renderers: `main` had exactly one child, no skeleton and
        no error text. ADR-079 had already fixed the permanently-dead screen for the `error` case; this is the
        same failure arriving through a state that never reaches `error`, so its `refetchInterval` predicate
        never fires either. Ordering the arms so that "we have no answer" is the **default** makes every query
        state draw something, which is what `failed.mustNot` — *"a blank screen"* — asks for. Why the retry
        pauses is not diagnosed and is in `docs/07` with the reproduction.
      */}
      <DraggableSheet
        /* The place's name, drawn by the sheet as its own heading — **one element, both jobs**. It was a
           collapsing header floating over the content until the map moved to the shell; on a map-backed
           screen the sheet is the surface the identity belongs to, and a second heading would have put
           the place's name into the projection twice and said it twice to a screen reader. */
        label={view?.name.label ?? ''}
        fallbackName={t(locale, 'routesAtStop')}
        labelVisible
        labelIcon={StopSign}
        initial={DEFAULT_DETENT}
        onDetentChange={(detent) => setSheetFraction(detent.fraction)}
        scrollerRef={scroller}
      >
        {/* The tail room lives on a wrapper inside the scroller rather than on the scroller itself, so the
          sheet keeps owning its own layout and this screen only says how much room its last kerb needs. */}
        <div style={{ paddingBottom: tailPadding }}>
          {view ? (
            <>
              {/* One string, composed by the kernel — separators, order and omissions and all.
              `whitespace-pre-wrap` is load-bearing rather than cosmetic: the summary uses two separator
              widths on purpose and HTML collapses consecutive whitespace (ADR-069). */}
              <p className="m-0 flex items-center gap-1 px-4 pb-3 text-caption text-muted">
                {view.bearingDeg != null ? (
                  <BearingArrow bearingDeg={view.bearingDeg} size={12} />
                ) : null}
                <span className="whitespace-pre-wrap">{view.summary}</span>
              </p>

              {/* The screen's own freshness line, above the list and below the map — the position Route detail
              and Nearby use, and the one that reads as being about the times rather than about the place.
              It answers a different question from a kerb's own `incomplete` marker: that one says an
              upstream board refused us, this says we have stopped being fed at all (ADR-133). */}
              <FeedNotice notice={notice} />

              {/*
            **The three zones, in the order a rider reads them** (`proposals/08` Q5, ADR-187): glance,
            then decide, then look up. The axis says what is leaving here soon from any boarding point;
            the saved zone says what about the routes you actually take; the grouped list says which kerb
            to stand at and what else goes from it. None is a restatement of another, which is the test
            the first two rounds of mockups failed.

            **A bus can appear in all three, and none of them is dimmed.** That repetition is the accepted
            cost, not an oversight: hiding a row because it is drawn elsewhere is the silent filter ADR-008
            forbids, and a rider who cannot find the bus they just saw on the axis has lost more than one
            who sees it twice. What keeps the axis from being a *duplicate* is the kerb code on each
            token — the one fact the list below is organised around.
          */}
              {view.axis === undefined ? null : (
                <DepartureAxis
                  axis={view.axis}
                  grouped={view.grouped}
                  locale={locale}
                  onPress={openRoute}
                />
              )}

              {view.saved.length === 0 ? null : (
                <section>
                  <p className="m-0 mb-1 px-4 text-label text-subtle">
                    {t(locale, 'placeYourRoutes')}
                  </p>
                  {view.saved.map((row) => (
                    // Keyed on the pair rather than the route: a line the rider starred at both kerbs of a
                    // merged place is two rows here, because it is two buses (WP6-4b).
                    <PlaceRow
                      key={`${row.stopId}|${row.routeId}`}
                      row={row}
                      locale={locale}
                      curate
                      onPress={openRoute}
                    />
                  ))}
                </section>
              )}

              {view.grouped ? (
                view.groups.map((group, groupIndex) => (
                  <section
                    key={group.poleId}
                    /*
                  **The active kerb, reflected into the DOM** — the same shape `SheetScroll` uses for
                  `data-scrolled`, and it is load-bearing rather than a test hook.

                  The spy's answer used to be observable through `MiniMap`'s dots, which rendered in
                  jsdom because they were `<div>`s. Since the map became the shell's (ADR-189) the marks
                  are MapLibre's, there is no WebGL in jsdom, and the one thing tying the list to the map
                  became invisible to every suite. An attribute is what keeps *"scroll to the bottom and
                  the last kerb is the active one"* a claim a test can make — see
                  `place-detail-states.test.tsx`. It is an attribute and not a word, so no projection
                  changes and the spec is untouched.
                */
                    data-active={group.poleId === activePole}
                    ref={(el) => {
                      registerSection(group.poleId, el)
                      // Only the bottom-most group is measured — it is the only one whose height decides how
                      // much tail room the page needs.
                      const stopMeasuring =
                        groupIndex === view.groups.length - 1 ? measureTail(el) : undefined
                      /**
                       * **One cleanup, returned unconditionally — and that is a bug fix.**
                       *
                       * React 19 calls a ref callback's returned cleanup *instead of* calling the callback back
                       * with `null`. This used to `return measureTail(el)` and nothing else, so for the
                       * bottom-most kerb — the only one that gets a `ResizeObserver`, and only where the browser
                       * has one, which is every browser and not jsdom —
                       * `registerSection(group.poleId, null)` never ran. That kerb stayed in the scroll-spy's
                       * registry after its `<section>` left the document, holding the detached node and its rows
                       * alive, and the spy went on measuring it: a detached node reports a **zero** rect, which
                       * clears the spy's line at every offset past the first heading, so it won the "last heading
                       * to clear the line" comparison and the active kerb became one that is not on this place.
                       * `MiniMap` dims every pin as soon as it has an `activeId` and emphasises the one holding
                       * it — so the map dimmed whole and lit nothing.
                       *
                       * The registration and the observer live and die together now, which is the only shape that
                       * cannot go half-done: `test/place-detail-sections.test.tsx` drives a real place → place
                       * navigation and asserts both halves.
                       */
                      return () => {
                        registerSection(group.poleId, null)
                        stopMeasuring?.()
                      }
                    }}
                    // Zero, and stated rather than omitted: the scroller's top edge IS the spy's line, so
                    // `scrollIntoView({block:'start'})` lands exactly on it. The two used to be separate
                    // numbers and disagreed by 8 px, which lit the wrong dot on every tap.
                    style={{ scrollMarginTop: 0 }}
                  >
                    <div className="mx-4 border-border border-t" />
                    {/* Tapping the heading brings its section up and lights its dot — the list-side twin of
                    tapping the dot. Not navigation, which is why the spec's `goes` names a position. */}
                    <button
                      type="button"
                      onClick={() => scrollToPole(group.poleId)}
                      className="flex w-full items-end justify-between gap-3 border-0 bg-transparent px-4 pb-1 pt-4 text-left focus-visible:outline focus-visible:outline-2 focus-visible:outline-focus active:opacity-60"
                    >
                      <span className="min-w-0 shrink">
                        {/* The heading, its published code and — only where two kerbs would otherwise read the
                        same — its compass side, composed by the kernel because the `·` between them IS the
                        composition (ADR-080). */}
                        <span className="block text-label text-subtle">{group.heading}</span>
                        {/* The kerb's own name, where that is what tells it from its sibling (ADR-080 tier 2). */}
                        {group.distinctName !== undefined ? (
                          <span className="block text-label text-muted">{group.distinctName}</span>
                        ) : null}
                        {/* …and where nothing can, the app says so rather than leaving a rider to work out that
                        two identical headings are two different kerbs (tier 3). */}
                        {group.crowded ? (
                          <span className="block text-label text-muted">
                            {t(locale, 'poleTooCloseToTell')}
                          </span>
                        ) : null}
                      </span>
                      {group.walk !== undefined ? (
                        <span className="shrink-0 text-caption text-subtle">{group.walk}</span>
                      ) : null}
                    </button>
                    {group.rows.map((row) => (
                      <PlaceRow key={row.routeId} row={row} locale={locale} onPress={openRoute} />
                    ))}
                  </section>
                ))
              ) : (
                <>
                  <p className="m-0 mb-1 px-4 text-label text-subtle">
                    {t(locale, 'routesAtStop')}
                  </p>
                  {view.rows.map((row) => (
                    <PlaceRow key={row.routeId} row={row} locale={locale} onPress={openRoute} />
                  ))}
                </>
              )}
              {view.notRunning.length > 0 ? (
                <section>
                  <h2 className="m-0 px-4 pt-4 pb-1 font-normal text-label text-subtle">
                    {t(locale, 'notRunningNow')}
                  </h2>
                  {view.notRunning.map((row) => (
                    <PlaceRow
                      key={`${row.stopId}|${row.routeId}`}
                      row={row}
                      locale={locale}
                      onPress={openRoute}
                    />
                  ))}
                </section>
              ) : null}
            </>
          ) : query.isError ? (
            <p className="m-0 px-4 text-body text-danger">{(query.error as Error).message}</p>
          ) : (
            <div className="flex flex-col gap-3 px-4">
              {[0, 1, 2, 3].map((i) => (
                <div key={i} className="h-12 w-full animate-pulse rounded-sm bg-surface-2" />
              ))}
            </div>
          )}
        </div>
      </DraggableSheet>
    </main>
  )
}

/**
 * A pixel of slack on the spy's comparison. A snapped section lands *on* the line, and a
 * `getBoundingClientRect().top` at a fractional device pixel ratio can settle a shade below it — without
 * this the dot would light or not depending on the zoom level.
 */
const SPY_TOLERANCE = 1
/** Tail room for a place with one kerb, where nothing has to scroll anywhere. `apps/mobile`'s 32. */
const TAIL_FLAT = 32
/** …and the floor for a grouped one, so the padding is never negative. `apps/mobile`'s 24. */
const TAIL_MIN = 24

/**
 * The tallest the sheet goes, as a share of the viewport — `ROUTE_DETENTS`' last stop.
 *
 * A number here rather than read from the detents because it has to reach CSS, and it is the *largest*
 * the scroller can be rather than whatever it currently is: pad for the tallest and a shorter sheet
 * simply has more room than it needs, where padding for the current height would have to be recomputed
 * on every frame of a drag.
 */
const SHEET_TALLEST_DVH = 88

/**
 * How much room to leave under the last kerb group, so its heading can reach the top of the scroller —
 * `max(24px, 88dvh − lastGroupHeight)`, which is `apps/mobile`'s
 * `Math.max(24, windowH - listTop - lastGroupH)` measured against the sheet instead of the window.
 *
 * Without it the last dot cannot be reached at all: a place whose content is shorter than the sheet stops
 * scrolling before its final heading gets anywhere near the line, so tapping that dot moves nothing and
 * lights nothing.
 *
 * **Simpler since the map became the shell's** (ADR-189). The old expression subtracted a docked map
 * card, its two hairlines, the collapsed header band and the safe-area inset, because the list scrolled
 * under all of them — five numbers that had to agree with the spy's line. The sheet's scroller has
 * nothing above it: its top edge *is* the line, so the only term left is the sheet's own height.
 *
 * **In CSS rather than JavaScript, and that is a real difference rather than a dodge.** `dvh` tracks a
 * mobile browser's URL bar showing and hiding; `window.innerHeight` read at render time does not, and
 * would need a resize listener to keep up with something the platform already publishes.
 *
 * **Exported because it is the only way to test it.** jsdom's CSSOM rejects a `max()` wrapping a `calc()`
 * outright — it keeps the previously-set value and reports *that* — so a suite reading the wrapper's
 * `paddingBottom` sees the flat tail on a grouped place and would pass a screen with no tail room at all.
 * The expression is what matters; a function is where it can be read.
 */
export function tailRoom(grouped: boolean, lastGroupHeight: number): string {
  if (!grouped) return `${TAIL_FLAT}px`
  return `max(${TAIL_MIN}px, calc(${SHEET_TALLEST_DVH}dvh - ${lastGroupHeight}px))`
}

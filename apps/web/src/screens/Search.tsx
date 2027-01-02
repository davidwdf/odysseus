import { type RouteCategory, type RouteFilter, searchView, toggleSearchChip } from '@nextbus/core'
import { operatorName, type PlainMessageKey, regionName, t } from '@nextbus/i18n'
import { ArrowRight, ChevronRight, RotateCw, Search as SearchIcon, X } from 'lucide-react'
import { useNavigate, useSearchParams } from 'react-router'
import { FilterChips } from '../components/FilterChips'
import { RouteChip } from '../components/RouteChip'
import { RouteKeypad } from '../components/RouteKeypad'
import { StopName } from '../components/StopName'
import { useScrollRestoration } from '../hooks/useScrollRestoration'
import { useSearchIndex } from '../hooks/useSearchIndex'
import { BusRoute, StopSign } from '../icons'
import { usePreferences } from '../lib/preferences'
import { formatFilter, parseFilter } from '../lib/searchParams'
import { useLocale } from '../providers/LocaleProvider'
import { BackButton } from '../shell/BackButton'

/**
 * Search, rendered by React DOM from the identical kernel function the React Native screen uses (WP6-5b).
 * Put this file beside `apps/mobile/app/search.tsx` and the difference is elements, classes and one genuine
 * platform decision: `searchView` produces every chip, the keypad's live keys, both result lists, the recents
 * and which of the three list states applies — once, for both.
 *
 * `packages/contract/ui/search.spec.json` declares what it must show in each of nine states, and
 * `test/search-states.test.tsx` drives every projected one, as does its RN twin from the same file and the
 * same corpus fixtures.
 *
 * ## The one platform decision, and it is the row's interesting question
 *
 * `proposals/04` picked Search for *"interaction-heavy specs"*, and the interaction that differs is the
 * **keypad**. On a phone the OS keyboard is the competition, so the RN screen collapses its pad when the
 * results are scrolled and brings it back on a tap — a gesture idiom. A browser has a real keyboard: this
 * screen therefore leaves the pad in place and **also accepts typing**, which native cannot offer and which
 * makes the pad an accelerator rather than the only way in. Both are declared `idiom`; what the spec holds
 * identical is that a *dimmed key means no route continues that way*, which is the same rule either way.
 */
export function Search() {
  const locale = useLocale()
  const navigate = useNavigate()
  const { index, loading, error } = useSearchIndex()

  /**
   * **The screen's state lives in the URL**, not in `useState` — which is what stops it being thrown away.
   *
   * `apps/mobile` keeps the query because expo-router holds the screen mounted on a stack; react-router
   * unmounts it, so opening a result and coming back used to land a rider on an empty keypad having lost
   * the query, the mode and every chip. That was on the owner's review list.
   *
   * **`replace: true` on every change is the whole of the back-button question**, and the reason a URL is
   * safe here at all: pushing an entry per keystroke would turn Back into a per-character undo, which is the
   * failure mode people mean when they say URL state is messy. Replacing mutates the current entry instead,
   * so Back leaves Search entirely and a *shared* link still restores the query, the mode and the chips.
   *
   * Read straight from the params rather than mirrored into state: one source, so a back/forward that
   * changes the URL changes the screen with no effect to keep them in step.
   */
  const [params, setParams] = useSearchParams()
  const mode: 'routes' | 'stops' = params.get('mode') === 'stops' ? 'stops' : 'routes'
  const routeQuery = params.get('q') ?? ''
  const stopQuery = params.get('q') ?? ''
  const filter: RouteFilter = parseFilter(params.get('ops'), params.get('cats'))

  /** Write one key, dropping it when it is at its default so a resting URL stays `/search`. */
  const setParam = (key: string, value: string) => {
    const next = new URLSearchParams(params)
    if (value === '') next.delete(key)
    else next.set(key, value)
    setParams(next, { replace: true })
  }
  const setMode = (next: 'routes' | 'stops') => setParam('mode', next === 'stops' ? 'stops' : '')
  // The query is shared between the two modes' fields, because a rider switching mode is asking the same
  // question a different way — which is what the RN screen does by keeping both fields' state alive.
  const setRouteQuery = (next: string) => setParam('q', next)
  const setStopQuery = (next: string) => setParam('q', next)
  const setFilter = (next: RouteFilter) => {
    const { ops, cats } = formatFilter(next)
    const params2 = new URLSearchParams(params)
    for (const [key, value] of [
      ['ops', ops],
      ['cats', cats],
    ] as const) {
      if (value === '') params2.delete(key)
      else params2.set(key, value)
    }
    setParams(params2, { replace: true })
  }

  /**
   * Where the rider was in the results, restored when they come back — the last piece of this screen that
   * an unmount used to throw away.
   *
   * ADR-102 put the query, the mode and the chips in the URL for exactly this reason, and left the offset
   * behind: a rider who scrolled a long route list, opened one and pressed Back returned to the right
   * search and the top of it. The list is an *element* scroller rather than the document (see the note on
   * `h-dvh` below), which is why react-router's own `<ScrollRestoration>` is not the answer — it restores
   * `window.scrollY`, and on this screen that is always 0.
   */
  const resultsList = useScrollRestoration<HTMLDivElement>()

  const recentRoutes = usePreferences((s) => s.recentRoutes)
  const recentStops = usePreferences((s) => s.recentStops)
  const pushRecentRoute = usePreferences((s) => s.pushRecentRoute)
  const pushRecentStop = usePreferences((s) => s.pushRecentStop)
  const clearRecentRoutes = usePreferences((s) => s.clearRecentRoutes)
  const clearRecentStops = usePreferences((s) => s.clearRecentStops)

  // The whole screen's content, in one call. Nothing below this line decides anything.
  const view = index
    ? searchView(
        {
          index,
          mode,
          query: mode === 'routes' ? routeQuery : stopQuery,
          filter,
          recentRouteIds: recentRoutes,
          recentStopIds: recentStops,
        },
        {
          locale,
          labels: {
            operator: (op) => operatorName(op, locale),
            category: (c) => t(locale, CATEGORY_LABELS[c]),
            region: (r) => regionName(r, locale),
            via: (place) => t(locale, 'via', { place }),
          },
        },
      )
    : undefined

  // The union narrowed once, above the tree, so neither list is read through an inline cast.
  const routes = view?.list.kind === 'routes' ? view.list.routes : []
  const stops = view?.list.kind === 'stops' ? view.list.stops : []

  // The whole of what this screen does with a chip: hand the key straight back. `searchView` minted it and
  // `toggleSearchChip` reads it, so the key's *format* is known in one place and a renderer never takes one
  // apart (ADR-091). This screen previously held its own table of operators and categories to match against.
  const toggleChip = (key: string) => setFilter(toggleSearchChip(filter, key))

  const openRoute = (id: string) => {
    pushRecentRoute(id)
    navigate(`/route/${encodeURIComponent(id)}`)
  }
  const openStop = (id: string) => {
    pushRecentStop(id)
    navigate(`/stop/${encodeURIComponent(id)}`)
  }

  return (
    /*
      `h-dvh` and not `min-h-dvh` — **the whole of the pinned-keypad fix.**

      A minimum height leaves the flex column's height *indefinite*, so `flex-1` on the results list
      resolved against a container that grew with its content: typing `8` produced a list of routes, the
      page got taller, and the keypad was pushed off the bottom instead of the list scrolling behind it.
      A definite height makes `flex-1 min-h-0 overflow-y-auto` on the list mean what it says.

      `min-h-0` on that list is the other half and is easy to miss: a flex item's default `min-height:auto`
      refuses to shrink below its content, so a scroll container that is a flex child does not scroll
      without it.
    */
    <main className="flex h-dvh flex-col overflow-hidden bg-bg">
      <BackButton />
      <header className="pushed-header flex items-center px-4 pb-1">
        <Segment
          mode={mode}
          onChange={setMode}
          routesLabel={t(locale, 'searchSegRoutes')}
          stopsLabel={t(locale, 'searchSegStops')}
        />
      </header>

      {loading ? (
        <div className="flex flex-col gap-3 px-4 pt-4">
          {[0, 1, 2, 3].map((i) => (
            <div key={i} className="h-12 w-full animate-pulse rounded-sm bg-surface-2" />
          ))}
        </div>
      ) : error || !view ? (
        <p className="m-0 px-4 pt-6 text-center text-body text-danger">
          {error?.message ?? t(locale, 'searchNoResults')}
        </p>
      ) : (
        <>
          {mode === 'routes' ? (
            // **A real text field, not a display box.** The RN screen shows the typed number in a
            // non-editable field because its keypad *is* the input; a browser has a keyboard, so this
            // accepts typing as well and the pad becomes an accelerator. `inputMode="text"` rather than
            // `numeric`: route numbers carry letters (`A10`, `NA37`, `269D`).
            <div className="mx-4 mb-1 mt-1 flex h-12 items-center gap-2 rounded-xl border border-border bg-surface px-4 focus-within:border-accent">
              <BusRoute aria-hidden width={18} height={18} className="shrink-0 text-subtle" />
              <input
                value={routeQuery}
                onChange={(e) => setRouteQuery(e.target.value.toUpperCase())}
                placeholder={t(locale, 'searchRoutePrompt')}
                // biome-ignore lint/a11y/noAutofocus: the rider arrived here to type; the RN twin autofocuses too
                autoFocus
                autoComplete="off"
                spellCheck={false}
                aria-label={t(locale, 'searchRoutePrompt')}
                className="h-full min-w-0 flex-1 border-0 bg-transparent text-h2 font-bold tabular-nums text-text outline-none placeholder:text-label placeholder:font-normal placeholder:text-subtle"
              />
              {routeQuery !== '' ? (
                <ClearButton
                  label={t(locale, 'searchClearRecent')}
                  onClear={() => setRouteQuery('')}
                />
              ) : null}
            </div>
          ) : (
            // A `<label>`, not a `<div>` with an `onClick`: clicking a label focuses its control natively, so
            // tapping the icon or the padding does what the RN screen's `Pressable` wrapper does — without a
            // click handler on a static element, which is both a lint error and a real a11y one (a mouse-only
            // affordance with no role and no keyboard path).
            <label className="mx-4 mb-1 mt-1 flex h-12 items-center gap-2 rounded-xl border border-border bg-surface px-4 focus-within:border-accent">
              <SearchIcon aria-hidden width={18} height={18} className="shrink-0 text-subtle" />
              <input
                value={stopQuery}
                onChange={(e) => setStopQuery(e.target.value)}
                placeholder={t(locale, 'searchStopPlaceholder')}
                // biome-ignore lint/a11y/noAutofocus: as above
                autoFocus
                autoComplete="off"
                spellCheck={false}
                aria-label={t(locale, 'searchStopPlaceholder')}
                className="h-full min-w-0 flex-1 border-0 bg-transparent text-body text-text outline-none placeholder:text-subtle"
              />
              {stopQuery !== '' ? (
                <ClearButton
                  label={t(locale, 'searchClearRecent')}
                  onClear={() => setStopQuery('')}
                />
              ) : null}
            </label>
          )}

          <FilterChips chips={view.chips} onToggle={toggleChip} />

          <div ref={resultsList} className="min-h-0 flex-1 overflow-y-auto">
            {/* Which of the three arms to draw is `view.source`'s answer, never a second reading of the
                query: "nothing matched" and "nothing searched" are different sentences (ADR-091). */}
            {view.source === 'none' ? (
              <p className="m-0 px-4 pt-6 text-center text-body text-muted">
                {t(locale, 'searchNoResults')}
              </p>
            ) : (
              <>
                {view.source === 'recents' && routes.length + stops.length > 0 ? (
                  // **`text-muted`, not `text-subtle`, and that is a contrast fix rather than a taste.**
                  // Both of these are prose a rider reads — a section heading and the label on a control —
                  // and the port dropped them a level from the RN screen's `text-muted`. `--text-subtle` is
                  // 3.90:1 on `--bg` in dark mode, under WCAG AA's 4.5:1 for body text; `--text-muted` is
                  // 7.63:1. The token *values* are the owner's to change; which token a string uses is not.
                  // `test/search-contrast.test.ts` holds the rule for the whole screen.
                  <div className="flex items-center justify-between px-4 pb-1 pt-3">
                    <span className="text-label text-muted">{t(locale, 'searchRecent')}</span>
                    <button
                      type="button"
                      onClick={mode === 'routes' ? clearRecentRoutes : clearRecentStops}
                      className="flex items-center gap-1 border-0 bg-transparent text-label text-muted focus-visible:outline focus-visible:outline-2 focus-visible:outline-focus active:opacity-60"
                    >
                      <X aria-hidden width={14} height={14} />
                      {t(locale, 'searchClearRecent')}
                    </button>
                  </div>
                ) : null}
                {routes.map((route, i) => (
                  <div key={route.id} className={i === 0 ? '' : 'border-t border-border'}>
                    <button
                      type="button"
                      onClick={() => openRoute(route.id)}
                      className="flex w-full items-center gap-3 border-0 bg-transparent px-4 py-3 text-left focus-visible:outline focus-visible:outline-2 focus-visible:outline-focus active:opacity-60"
                    >
                      <RouteChip operator={route.operator} routeNo={route.routeNo} />
                      {/* **Which `1` is this?** — a green minibus number is only unique within its
                          region, so two identical chips were two different routes (ADR-176). The
                          kernel decides whether a row has one and the catalogue supplies the word;
                          this element is the whole of the renderer's share.

                          **Beside the number rather than at the end of the row**, because the region
                          *qualifies the number* — it is part of what the route is called, not a
                          trailing attribute — and because two `1`s are then compared down one column
                          instead of two. `shrink-0` with the journey `flex-1 truncate` beside it, so a
                          long name loses its tail before the tag loses anything; a tag cut to
                          "New Terr…" has lost the only thing it was there to say.

                          `text-muted` rather than `text-subtle`: it is prose a rider reads to choose
                          with, and `--text-subtle` is 3.90:1 on `--bg` in dark mode — under AA.
                          `test/search-contrast.test.ts` holds that rule for this screen. */}
                      {route.region ? (
                        <span className="shrink-0 rounded-sm bg-surface-2 px-1.5 py-0.5 text-label text-muted">
                          {route.region}
                        </span>
                      ) : null}
                      {route.circular ? (
                        <RotateCw
                          role="img"
                          aria-label={t(locale, 'circular')}
                          width={16}
                          height={16}
                          className="shrink-0 text-muted"
                        />
                      ) : (
                        <ArrowRight
                          aria-hidden
                          width={16}
                          height={16}
                          className="shrink-0 text-muted"
                        />
                      )}
                      <span className="min-w-0 flex-1">
                        <span className="line-clamp-2 text-body text-text">
                          {route.destination}
                        </span>
                        {route.origin ? (
                          <span className="block truncate text-caption text-muted">
                            {t(locale, 'searchFrom', { origin: route.origin })}
                          </span>
                        ) : null}
                      </span>
                      <ChevronRight
                        aria-hidden
                        width={20}
                        height={20}
                        className="shrink-0 text-subtle"
                      />
                    </button>
                  </div>
                ))}
                {stops.map((stop, i) => (
                  <div key={stop.id} className={i === 0 ? '' : 'border-t border-border'}>
                    <button
                      type="button"
                      onClick={() => openStop(stop.id)}
                      className="flex w-full items-center justify-between gap-3 border-0 bg-transparent px-4 py-3.5 text-left focus-visible:outline focus-visible:outline-2 focus-visible:outline-focus active:opacity-60"
                    >
                      <StopName name={stop.name} />
                      <ChevronRight
                        aria-hidden
                        width={20}
                        height={20}
                        className="shrink-0 text-subtle"
                      />
                    </button>
                  </div>
                ))}
              </>
            )}
          </div>

          {mode === 'routes' ? (
            // **Always present, where the RN pad collapses on scroll.** A phone competes with the OS
            // keyboard for the bottom of the screen; a browser does not, and a pad that vanished as a rider
            // scrolled a long result list would be a gesture answer to a problem this platform does not
            // have. Declared `idiom` in the spec, with the RN behaviour named beside it.
            <div
              className="shrink-0 border-t border-border pt-3"
              // The bottom safe-area inset: this screen has no tab bar (ADR-037), so nothing else is
              // holding the keypad's last row clear of the iOS home indicator — the RN screen pads its
              // list by `insets.bottom + 12` for the same reason.
              style={{ paddingBottom: 'calc(env(safe-area-inset-bottom, 0px) + 12px)' }}
            >
              <RouteKeypad keypad={view.keypad} value={routeQuery} onChange={setRouteQuery} />
            </div>
          ) : null}
        </>
      )}
    </main>
  )
}

const CATEGORY_LABELS: Record<RouteCategory, PlainMessageKey> = {
  night: 'filterNight',
  airport: 'filterAirport',
  express: 'filterExpress',
}

function ClearButton({ label, onClear }: { label: string; onClear: () => void }) {
  return (
    <button
      type="button"
      aria-label={label}
      onClick={onClear}
      className="shrink-0 border-0 bg-transparent p-0 text-subtle focus-visible:outline focus-visible:outline-2 focus-visible:outline-focus active:opacity-60"
    >
      <X aria-hidden width={18} height={18} />
    </button>
  )
}

/** Routes / Stops, as a two-option toggle. `aria-pressed` so the state is announced, not just filled. */
function Segment({
  mode,
  onChange,
  routesLabel,
  stopsLabel,
}: {
  mode: 'routes' | 'stops'
  onChange: (mode: 'routes' | 'stops') => void
  routesLabel: string
  stopsLabel: string
}) {
  return (
    <div className="flex flex-1 gap-1 rounded-pill bg-surface-2 p-1">
      {(
        [
          ['routes', routesLabel, BusRoute],
          ['stops', stopsLabel, StopSign],
        ] as const
      ).map(([value, label, Glyph]) => (
        <button
          key={value}
          type="button"
          aria-pressed={mode === value}
          onClick={() => onChange(value)}
          // The inactive half is `text-muted`, as on the RN screen: an unselected segment is still a
          // *label a rider reads to choose with*, so it is body text and owes AA. On `bg-surface-2`
          // `--text-subtle` is 3.12:1 in dark mode — the worst pairing in the app. See the note by the
          // recents heading, and `test/search-contrast.test.ts`.
          className={`flex flex-1 items-center justify-center gap-1.5 rounded-pill border-0 py-2 text-label focus-visible:outline focus-visible:outline-2 focus-visible:outline-focus ${
            mode === value ? 'bg-surface font-semibold text-text' : 'bg-transparent text-muted'
          }`}
        >
          <Glyph aria-hidden width={15} height={15} />
          {label}
        </button>
      ))}
    </div>
  )
}

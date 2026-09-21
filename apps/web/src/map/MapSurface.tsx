import type { MapIntent } from '@nextbus/core'
import { t } from '@nextbus/i18n'
import type { Map as MapLibreMap } from 'maplibre-gl'
import {
  createContext,
  type ReactNode,
  useCallback,
  useContext,
  useEffect,
  useMemo,
  useRef,
  useState,
} from 'react'
import { useLocation } from 'react-router'
import { MapControls } from '../components/MapControls'
import { MapView } from '../components/MapView'
import { cameraPadding } from '../components/mapCamera'
import { useLocale } from '../providers/LocaleProvider'
import { MapAttribution } from './MapCredit'

/**
 * **One map for the whole app** — `proposals/07` §7e and H-7b, ADR-189.
 *
 * ## What changed, and why it is not just tidying
 *
 * Until now the map was a screen's child: Route detail rendered `RouteMap`, Place detail rendered
 * `MiniMap` (a hand-composited grid of `<img>` tiles — a different renderer entirely), Home rendered
 * `PlacesMap`. Navigate and the map unmounted: the GL context was thrown away, the tiles were
 * re-requested, the camera started from nothing. Three maps, three answers to *"what does a pole look
 * like"*, and a world that blinked out of existence between screens.
 *
 * One instance is mounted here, above the outlet, and **screens never render a map**. Each declares what
 * the camera should be showing — a `MapIntent`, which is a value — and this reconciles. The Transit-like
 * feel the owner asked for is the direct consequence: Home → Place detail → Route detail is one camera
 * moving, not three maps mounting, and that is not achievable any other way.
 *
 * ## Declarative, which is the load-bearing choice
 *
 * A screen that calls `map.flyTo()` has put a decision in a view — the shape ADR-068/069 and
 * `check-no-derivation` exist to catch. A screen that returns a `MapIntent` has produced a **value**:
 * corpus-pinned in `packages/core`, comparable across renderers, and saying nothing about MapLibre, so a
 * native port consumes it unchanged. Everything imperative lives in this file and in the painters beside
 * it, where it is plumbing rather than policy.
 *
 * ## Five things §7e predicted would bite. Four are handled here; the fifth is filed
 *
 *  1. **View Transitions snapshot the DOM.** A persistent WebGL canvas inside that snapshot gets
 *     cross-faded into an almost-identical picture of itself — expensive, and visually exactly wrong.
 *     `.map-layer` in `index.css` lifts it out into its own transition group and kills that group's
 *     animation. This was prototyped before anything else was built, as §7e insisted.
 *  2. **Who owns the camera when two things want it.** Only the **topmost matched route** declares an
 *     intent; sheets and modals do not. `useMapIntent` takes an `owner`, and a later publisher replaces
 *     an earlier one rather than fighting it.
 *  3. **Cold start.** Home is the PWA's first paint, so the layer renders `null` until a screen has
 *     published something to *look at* — the map is never built for a screen that has no camera yet, and
 *     never flashes a default centre on the way to its first real frame.
 *  4. **Testability.** jsdom has no WebGL, `MapView` catches `GPUInitializationError` and leaves its host
 *     empty, and `onReady` then never fires — so every painter below is already conditional on an
 *     instance that never arrives. No suite needs to know this file exists. The half that *is* measured
 *     is the intent, which is pure data with its own corpus.
 *  5. **A screen over the map must not paint over it.** The three map-backed screens are
 *     `fixed inset-0` with **no background of their own** — `bg-bg` on the `<main>` was right when the
 *     map was a child of it and is an opaque pane over the layer now. Measured in headless Chrome, which
 *     is the only harness here that paints: every screen looked perfect and the world under it was black.
 *     Screens that are *not* about anywhere keep their background, and the layer hides itself behind them
 *     anyway — see `showing`.
 *  6. 🟡 **Back should restore the camera you left.** Not done — see `docs/07`. Today Back re-frames from
 *     scratch, which is exactly what the old per-screen maps did, so nothing regressed; it is simply the
 *     one part of the Transit feel that is still missing.
 */

interface MapSurfaceState {
  map: MapLibreMap | null
  publish: (owner: string, intent: MapIntent, inset: Inset) => void
  withdraw: (owner: string) => void
}

/** How much of the map is covered by something else, as fractions of its height. */
export interface Inset {
  top?: number
  bottom?: number
}

const MapSurfaceContext = createContext<MapSurfaceState | null>(null)

/** The live map instance, for a painter. `null` until it exists, and on any device without WebGL2. */
export function useSharedMap(): MapLibreMap | null {
  return useContext(MapSurfaceContext)?.map ?? null
}

/**
 * Declare what the shared map should be showing, for as long as this screen is mounted.
 *
 * `owner` is the screen's identity. It is what makes rule 2 above true — a second screen publishing
 * replaces the first rather than interleaving with it — and it is also what resets the rider's claim on
 * the camera: a pan on Home is a pan on Home, and arriving at a place is entitled to frame that place.
 */
export function useMapIntent(owner: string, intent: MapIntent, inset: Inset): void {
  const surface = useContext(MapSurfaceContext)
  const publish = surface?.publish
  const withdraw = surface?.withdraw

  // **Read as two numbers, never as the object** — `RouteMap`'s trap 1, and it is worse here than it was
  // there. A caller passes `{ bottom: sheetFraction }` as a literal, so it is a fresh object every
  // render; depending on it would re-frame the camera on every ETA tick and every frame of a sheet drag,
  // snapping the camera back inside one frame. The symptom is not a flickering map, it is a map that
  // **cannot be panned at all**.
  const top = inset.top ?? 0
  const bottom = inset.bottom ?? 0

  // Likewise the intent: `mapIntent` returns a fresh object every render and only its *content* matters.
  const key = JSON.stringify(intent)
  // biome-ignore lint/correctness/useExhaustiveDependencies: `intent` is depended on through `key`, which is its content — see above
  useEffect(() => {
    publish?.(owner, intent, { top, bottom })
  }, [publish, owner, key, top, bottom])

  useEffect(() => {
    return () => withdraw?.(owner)
  }, [withdraw, owner])
}

/**
 * The layer itself, and the state the whole app's camera lives in.
 *
 * Mounted once, in the shell, **above** the outlet in z-order and before it in the tree.
 */
export function MapSurface({
  children,
  className = 'map-layer fixed inset-0 z-0',
}: {
  children: ReactNode
  /**
   * How the layer is placed. The default is the app's: full-bleed and behind everything.
   *
   * It must position the wrapper and nothing else — see the note at the render below for what happens
   * when the positioning lands on the element MapLibre restyles.
   *
   * Overridable for exactly one caller, `/lab`'s map panel, which boxes it — and that panel earns the
   * option rather than being indulged by it. It is the only page that proves MapLibre's **worker** is
   * alive, because a dead worker leaves the basemap perfect and every line silently missing (ADR-155),
   * and after this move the same panel also proves the shared layer and its painters work at all.
   */
  className?: string
}) {
  const locale = useLocale()
  // react-router's history **entry** id, not the URL: the same place reached by a fresh navigation is a
  // new entry and is framed fresh, where Back to the entry you left is the one case that must not be.
  const { key: historyKey } = useLocation()
  const [map, setMap] = useState<MapLibreMap | null>(null)
  const [declared, setDeclared] = useState<{
    owner: string
    intent: MapIntent
    inset: Inset
  } | null>(null)
  /** The first camera worth building a map for — see cold start, rule 3. */
  const [opening, setOpening] = useState<{ lat: number; lng: number; zoom: number } | null>(null)
  /**
   * Whether the rider has taken the camera — the guard that stops an intent re-framing over a pan.
   *
   * Reset per **history entry** rather than per screen, and that is a fix as well as a prerequisite for
   * the restore below: `owner` is the route *pattern*, so panning at one place and tapping through to
   * another used to arrive with the previous screen's claim still standing, and the new place was never
   * framed at all.
   */
  const [moved, setMoved] = useState(false)

  const publish = useCallback((owner: string, intent: MapIntent, inset: Inset) => {
    setDeclared({ owner, intent, inset })
  }, [])

  const withdraw = useCallback((owner: string) => {
    // Only if it is still theirs. React mounts the arriving screen before unmounting the departing one,
    // so a naive withdraw would clear the intent the new screen has just published — which reads as the
    // camera refusing to move on every second navigation.
    setDeclared((current) => (current?.owner === owner ? null : current))
  }, [])

  const value = useMemo<MapSurfaceState>(
    () => ({ map, publish, withdraw }),
    [map, publish, withdraw],
  )

  // The opening camera, captured once from the first intent that names somewhere. Deliberately not a
  // constant: a default centre would be a place the rider has never been, shown for one frame on the way
  // to the real one.
  const intent = declared?.intent
  useEffect(() => {
    if (opening !== null || intent === undefined) return
    if (intent.kind === 'point') setOpening({ ...intent.at, zoom: intent.zoom })
    else if (intent.kind === 'frame')
      setOpening({
        lat: (intent.bounds.north + intent.bounds.south) / 2,
        lng: (intent.bounds.east + intent.bounds.west) / 2,
        zoom: OPENING_ZOOM,
      })
  }, [intent, opening])

  /** A rider-driven gesture, told apart from our own camera work by `originalEvent`. */
  useEffect(() => {
    if (!map) return
    const onMove = (e: { originalEvent?: unknown }) => {
      if (e.originalEvent) setMoved(true)
    }
    map.on('dragstart', onMove)
    map.on('zoomstart', onMove)
    return () => {
      map.off('dragstart', onMove)
      map.off('zoomstart', onMove)
    }
  }, [map])

  /**
   * **Remember the camera against the history entry it belongs to** (ADR-190) — the last of §7e's five,
   * and the one it said would bite.
   *
   * Recorded on every `moveend`, ours and the rider's alike, so the entry a rider leaves always has its
   * last camera on file whether they panned it or the app framed it. Keyed on react-router's `key`, which
   * is the history *entry* rather than the URL: revisiting the same place by a fresh navigation is a new
   * entry and is framed fresh, where Back to the entry you left is the one case that should not re-frame.
   * The same shape ADR-109 uses to restore Search's scroll offset.
   *
   * **Unbounded, deliberately.** Four numbers per entry, cleared with the page; a cap would be a guess
   * about how far a rider browses, plus the arithmetic to enforce it, to save a few kilobytes.
   */
  const cameras = useRef(new Map<string, CameraState>())
  /** The entry the reconciler has already decided ownership for — see its note. */
  const settledFor = useRef<string | null>(null)
  const keyRef = useRef(historyKey)
  keyRef.current = historyKey
  useEffect(() => {
    if (!map) return
    const remember = () => {
      const centre = map.getCenter()
      cameras.current.set(keyRef.current, {
        center: [centre.lng, centre.lat],
        zoom: map.getZoom(),
        bearing: map.getBearing(),
        pitch: map.getPitch(),
      })
    }
    map.on('moveend', remember)
    return () => {
      map.off('moveend', remember)
    }
  }, [map])

  // ── The reconciler: one intent in, one camera move out ──────────────────────────────────────
  const insetTop = declared?.inset.top ?? 0
  const insetBottom = declared?.inset.bottom ?? 0
  const intentKey = JSON.stringify(intent ?? null)
  // biome-ignore lint/correctness/useExhaustiveDependencies: `intent` is depended on through `intentKey` — its content is what matters, not its identity
  useEffect(() => {
    if (!map || intent === undefined) return
    // **`hold` is a real answer**: a screen with nothing to show leaves the camera alone rather than
    // jumping somewhere. See `MapIntent`'s own note — this is the state a shared map creates.
    if (intent.kind === 'hold') return

    /**
     * **Arriving at a history entry decides who owns the camera**, before anything is framed.
     *
     * A remembered camera means the rider is coming **back** to this entry, so they get the view they
     * left rather than a fresh framing of it — §7e's *"Back should restore the camera you left"*, which
     * it warned would be lost on the most common navigation in the app. A new entry means the app frames
     * it, and any claim the previous screen's rider had goes with the entry they left.
     *
     * Decided here rather than in an effect on `key` because effect ordering would decide it: a child
     * screen publishes before this parent runs, so a separate effect would race the reconciler for the
     * same commit. Setting state re-runs this one, and the ref makes the second pass fall through.
     */
    if (settledFor.current !== historyKey) {
      settledFor.current = historyKey
      const left = cameras.current.get(historyKey)
      if (left !== undefined) {
        map.jumpTo(left)
        setMoved(true)
        return
      }
      setMoved(false)
    }

    // Once a rider has moved the camera it is theirs until they hand it back or change entries.
    // `moved` is a guard and not an optimisation: the inset legitimately changes when they drag the
    // sheet, and re-framing then would discard the pan they had just made.
    if (moved) return
    const padding = cameraPadding(map, { top: insetTop, bottom: insetBottom })
    if (intent.kind === 'frame') {
      map.fitBounds(
        [intent.bounds.west, intent.bounds.south, intent.bounds.east, intent.bounds.north],
        { padding, animate: false },
      )
      return
    }
    const camera = {
      center: [intent.at.lng, intent.at.lat] as [number, number],
      zoom: intent.zoom,
      padding,
      // So it still happens under *prefers-reduced-motion*: MapLibre would otherwise skip the
      // animation, which here becomes a jump rather than no motion — and a rider who asked to see a
      // stop should see it either way.
      essential: true,
    }
    if (intent.ease === 'fly') map.flyTo(camera)
    else map.jumpTo(camera)
  }, [map, historyKey, intentKey, insetTop, insetBottom, moved])

  /**
   * Whether a screen currently wants the map **seen**. Not the same as whether one exists.
   *
   * The instance outlives every screen — that is the whole point — but Settings, Search, About and the
   * FAQ are not about anywhere, and a map behind them would be a picture of the last place the rider
   * looked at, with a Lands Department credit over it claiming tiles nothing is using. `visibility`
   * rather than `display: none`, deliberately: a hidden-by-display map is resized to zero by the
   * browser and has to re-layout and re-fetch when it comes back, which is the cost this layer exists
   * to stop paying.
   */
  const showing = declared !== null && opening !== null

  return (
    <MapSurfaceContext.Provider value={value}>
      {opening === null ? null : (
        /*
          **A wrapper, and it is load-bearing rather than tidy.** `maplibre-gl.css` sets
          `.maplibregl-map { position: relative }`, and MapLibre puts that class on whatever container it
          is handed. Tailwind's `fixed` has the same specificity and loses on cascade order, so a
          `fixed inset-0 h-full w-full` **container** computes to `position: relative; height: 0` — a map
          that exists, fires `load`, fetches tiles, places markers and answers every question a suite can
          ask, while being **nought pixels tall**.

          It is the `docs/07` lesson in its purest form: *a healthy basemap once hid a dead MapLibre
          worker*, and here a healthy everything hid a map nobody could see. No jsdom suite could catch
          it (nothing is laid out) and the extension-driven tab could not either (it is `hidden`, so
          MapLibre never even reaches `load`). It took a screenshot from headless Chrome — the map area
          was simply black, on all three screens, and had been since the layer was written.

          Positioning the wrapper and letting the map fill it is the fix that cannot come back: the
          element MapLibre restyles is no longer the element doing the positioning.
        */
        <div
          className={className}
          style={{ visibility: showing ? 'visible' : 'hidden' }}
          // `.map-layer` on the wrapper is also what keeps a View Transition from cross-fading the one
          // element that is supposed to be continuous — see `index.css`, and rule 1 above.
        >
          <MapView
            centre={opening}
            zoom={opening.zoom}
            onReady={setMap}
            className="h-full w-full"
          />
        </div>
      )}
      {/*
        **The licence credit belongs to the layer, and moving it here fixed a live defect.**

        The Lands Department require the logo and the notice **on the map face** wherever their tiles are
        drawn — an obligation, not decoration (ADR-049), which is why it is a required member of the
        `TileSource` port. Only `MiniMap` had ever rendered it. Both MapLibre maps set
        `attributionControl: false` — correctly, because MapLibre's own control is not the licence-bearing
        one — and then nothing replaced it, so **Home and Route detail have been drawing LandsD tiles with
        no credit at all** since each got a map. Verified in headless Chrome, which is the only harness in
        this repo that paints one.

        One map means one credit, which is the whole argument for the layer arriving one level up: the
        obligation attaches to the tiles, and the tiles are now in exactly one place.

        Lifted to sit above whatever is covering the map, for the same reason `MapControls` is: a credit
        behind a sheet is a credit that is not on the map face.
      */}
      {showing ? (
        <div
          className="pointer-events-none fixed right-0 left-0 z-10"
          style={{
            bottom: insetBottom * (map?.getContainer().clientHeight ?? 0),
            transition: 'bottom 500ms cubic-bezier(0.22, 1, 0.36, 1)',
          }}
        >
          <div className="pointer-events-auto relative h-6">
            <MapAttribution />
          </div>
        </div>
      ) : null}

      {/*
        **The recentre control belongs to the layer, not to a screen**, and that is a consequence of the
        move rather than a tidy-up: it exists to undo *the rider's* pan, `moved` is the only place that
        fact is known, and `moved` is now app-wide because the camera is. Three screens each owning a
        button that hands back a camera they do not own would be three answers to one question.

        Only once they have taken it: a control that returns a rider to a view they never left is the
        thing `RouteMap`'s own note records the owner reporting as broken.
      */}
      {moved && map && showing ? (
        <MapControls
          locateLabel={t(locale, 'mapShowMyLocation')}
          onLocate={() => setMoved(false)}
          // In CSS pixels, which is what the control wants — the inset is a fraction of the map, and the
          // map is the viewport here.
          bottom={insetBottom * (map.getContainer().clientHeight ?? 0)}
        />
      ) : null}
      {children}
    </MapSurfaceContext.Provider>
  )
}

/**
 * The zoom the map is *built* at when the first intent is a frame.
 *
 * It is replaced within the same commit by the reconciler's `fitBounds`, so it is never a frame a rider
 * sees — it exists because MapLibre needs a number to construct with. A `frame` intent knows its centre
 * but not its zoom (that is what fitting is for), and computing one here would be a second, worse copy
 * of `fitBounds`'s own arithmetic.
 */
const OPENING_ZOOM = 14

/** What is remembered of a camera — everything MapLibre needs to put a rider back where they were. */
interface CameraState {
  center: [number, number]
  zoom: number
  bearing: number
  pitch: number
}

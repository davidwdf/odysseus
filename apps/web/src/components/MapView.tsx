import { type LatLng, tileZoomPlan } from '@nextbus/core'
import { Map as MapLibreMap, setWorkerUrl } from 'maplibre-gl'
import 'maplibre-gl/dist/maplibre-gl.css'
// The worker as a BUNDLED asset, built by Vite rather than located by MapLibre at runtime.
import maplibreWorkerUrl from 'maplibre-gl/dist/maplibre-gl-worker.mjs?worker&url'
import { useEffect, useRef } from 'react'
import { mapProvider as defaultProvider, type MapProvider } from '../adapters/mapProvider'
import { useAppearance } from '../lib/appearance'
import { useLocale } from '../providers/LocaleProvider'

/**
 * **Tell MapLibre where its worker is, because neither Vite mode can work it out.**
 *
 * Left alone, MapLibre derives the path itself: `new URL("./maplibre-gl-worker.mjs", import.meta.url)`,
 * relative to its own module. That assumption — *my worker is my sibling on disk* — is true in
 * `node_modules` and false everywhere Vite puts the module:
 *
 * - **dev**, it is pre-bundled to `.vite/deps/maplibre-gl.js`, and Vite pre-bundles the entry only, so
 *   the sibling is not there;
 * - **build**, it is rolled into `assets/index-<hash>.js`, and Rollup has no reason to emit a file
 *   nothing imports.
 *
 * Both resolve to a 404. `new Worker()` on a 404 **still constructs** — it fails asynchronously, on the
 * worker's own `error` event, which MapLibre does not surface — so every symptom is a silent absence:
 * `GeoJSONSource._isUpdatingWorker` stays `true` for ever, `isSourceLoaded` stays `false`, and
 * `queryRenderedFeatures` returns nothing. **The raster basemap is unaffected**, because raster tiles are
 * decoded on the main thread — which is the cruel part: the map looks completely healthy and every
 * source that needs geometry is dead. It cost an afternoon; a route line that would not draw over a
 * basemap that would.
 *
 * `?worker&url` makes the bundler responsible instead: Vite builds the worker as its own bundle and
 * hands back its real URL, in both modes. `setWorkerUrl` is MapLibre's supported way to be told, and it
 * is called at module scope because the worker pool is built on the first map and never rebuilt.
 *
 * **`?worker`, not a bare `?url`** — and that distinction cost a second round. `?url` copies *one file*
 * and knows nothing about what it imports, so `dist/` got `maplibre-gl-worker-<hash>.mjs` whose first
 * line is `import … from "./maplibre-gl-shared.mjs"` — a sibling that was never emitted. The same silent
 * death, one level down, and made harder to see by the SPA fallback: a missing asset under a
 * `/* → /index.html` rule is not a 404, it is **200 with HTML in it**, so the worker parsed a web page
 * as JavaScript. `?worker` bundles the graph, which is the whole difference.
 */
setWorkerUrl(maplibreWorkerUrl)

/**
 * Dark mode, as raster paint rather than a CSS filter.
 *
 * `MiniMap` inverted with `.map-tiles-invert` — `invert(1) hue-rotate(180deg) brightness(1.2)` — and
 * could, because its tiles were `<img>` elements with the overlay in separate DOM (it is gone since
 * ADR-189; the recipe stays here because it is why this one is different). Here the basemap and
 * everything drawn over it share **one canvas**, so the same filter would invert the route line with
 * the map and hand back exactly the colour the light theme already rejected. The style spec can
 * express it per source instead: `brightness-min: 1, brightness-max: 0` is the inversion, the hue
 * rotation is its own property, and `contrast` stands in for the brightness lift — which the CSS
 * recipe needs because inverting a cartography drawn for white paper flattens it (`index.css`).
 */
const DARK_RASTER = {
  'raster-brightness-min': 1,
  'raster-brightness-max': 0,
  'raster-hue-rotate': 180,
  'raster-contrast': 0.12,
} as const
const LIGHT_RASTER = {
  'raster-brightness-min': 0,
  'raster-brightness-max': 1,
  'raster-hue-rotate': 0,
  'raster-contrast': 0,
} as const

/**
 * An **interactive** basemap — drag, zoom, and a camera something else can drive (ADR-154).
 *
 * **It is the app's only map now** (ADR-189), mounted once by `MapSurface` and shared by every screen.
 * It arrived as a second renderer beside `MiniMap` — a static, cheap, hand-composited grid of `<img>`
 * tiles that answered *"show me where this place is"* — on the reasoning that the two would coexist
 * until a screen asked for *"let me move around"*. All three did, in the end, and `MiniMap` is deleted:
 * two map renderers is two answers to "what does a pole look like", and the second answer had already
 * cost a licence credit that only one of them drew.
 *
 * ## Why the base and label layers are declared with different `tileSize`s
 *
 * LandsD serves **256 px tiles only** — no `@2x` — so on a DPR-2 screen a tile drawn at 256 CSS px is
 * upscaled and looks soft. MapLibre's `tileSize` is the lever: telling it a source's tiles are 128 px
 * makes it fetch one zoom level deeper and draw them at half size, which is true 2× density.
 *
 * The labels must **not** get the same treatment, because LandsD bakes label size into the raster and
 * a deeper level arrives with a denser, half-size label set — sharper text that is harder to read.
 * `tileZoomPlan` in `@nextbus/core` owns that decision, corpus-pinned, so the rule is stated once for
 * every platform; this component only asks it *whether* to overzoom and configures the engine to
 * match. Splitting the two is only possible because LandsD publishes labels as a separate service,
 * which is the same property ADR-049 relies on for per-locale labels.
 *
 * ## Dark mode inverts the TILES ONLY
 *
 * `invertForDark` is a property of the source, and the filter goes on the map canvas — so anything
 * drawn *over* the map keeps its true colour and needs its own light/dark pair. That is a trap rather
 * than a detail: a near-black route line is excellent on the light map and invisible on the dark one
 * (`docs/proposals/06 §8c`).
 *
 * The inversion is set **twice on purpose**: once in the style the map is built from, so the very first
 * tile is already dark, and once as an effect over the live layers, so a rider who flips theme with the
 * map open is followed. `load` cannot serve the first job — MapLibre fires it after the initial tiles
 * are drawn, which is precisely the flash of white it was meant to prevent.
 */
export function MapView({
  centre,
  zoom = 15,
  provider = defaultProvider,
  interactive = true,
  className,
  style,
  onReady,
}: {
  centre: LatLng
  zoom?: number
  provider?: MapProvider
  /** False for a still frame — the engine still renders, it just does not take gestures. */
  interactive?: boolean
  className?: string
  /** Inline geometry. The lab needs this: a utility class it invents is never generated (ADR-112). */
  style?: React.CSSProperties
  /** Handed the live map so a caller can add sources, layers or a camera policy of its own. */
  onReady?: (map: MapLibreMap) => void
}) {
  const hostRef = useRef<HTMLDivElement | null>(null)
  const mapRef = useRef<MapLibreMap | null>(null)
  const locale = useLocale()
  const mode = useAppearance()

  // The map is created ONCE. `centre`, `zoom`, `mode` and `onReady` are read here as INITIAL values
  // only; everything that changes afterwards is applied to the live instance by the effects below.
  // Listing them would re-create the map on every camera change, dropping the tile cache, the caller's
  // layers and the rider's current view — which is the opposite of what an interactive map is for.
  // biome-ignore lint/correctness/useExhaustiveDependencies: creation-time inputs, applied live below
  useEffect(() => {
    const host = hostRef.current
    if (!host || mapRef.current || provider.kind !== 'raster-xyz') return

    // Ask the kernel whether this screen should overzoom the base, then say so in the engine's own
    // vocabulary. `tileSize` is MapLibre's only lever for it.
    const plan = tileZoomPlan(zoom, window.devicePixelRatio || 1, provider)
    const baseTileSize = plan.base > plan.label ? provider.tileSize / 2 : provider.tileSize

    // **The first frame carries the mode.** The effect below is what keeps a live map in step with a
    // rider who flips theme, but it cannot be what *starts* one dark: MapLibre fires `load` only once
    // the initial tiles have been fetched and drawn, so a filter applied there arrives a second after
    // the rider has already seen a white map. The style is the only place that can be right on frame
    // one. Guarded on `invertForDark` exactly as the effect is, so the two agree by construction.
    const initialPaint = provider.invertForDark && mode === 'dark' ? DARK_RASTER : LIGHT_RASTER

    /**
     * **A map that cannot start must not take the screen with it.**
     *
     * MapLibre throws `GPUInitializationError` when there is no WebGL2 — an old browser, a
     * hardware-blocklisted GPU, a machine with acceleration switched off, and every jsdom suite in this
     * repo. The throw happens inside this effect, so React re-throws it and **the whole screen unmounts**:
     * a rider on such a browser would lose the stop list, the arrival times and the back control, not
     * merely the basemap. Every one of those still works without a map.
     *
     * So the failure is caught and the host stays empty. Nothing downstream needs a guard, because
     * everything else here and in both map components is already conditional on the instance existing —
     * `onReady` never fires, so no markers, no camera, no layers are ever asked for.
     *
     * Logged at `warn` rather than `error`: it is a capability the browser does not have, not a defect
     * in the app, and a suite that treats `console.error` as a failure would go red for an environment
     * doing exactly what it says on the tin.
     */
    let map: MapLibreMap
    try {
      map = new MapLibreMap({
        container: host,
        center: [centre.lng, centre.lat],
        zoom,
        minZoom: provider.minZoom,
        maxZoom: provider.maxZoom,
        interactive,
        attributionControl: false, // ours is a required, licence-bearing control — see below
        style: {
          version: 8,
          sources: {
            base: {
              type: 'raster',
              tiles: [provider.basemap(0, 0, 0).replace(/\/0\/0\/0\.png$/, '/{z}/{x}/{y}.png')],
              tileSize: baseTileSize,
              minzoom: provider.minZoom,
              maxzoom: provider.maxZoom,
              attribution: provider.attribution.notice[locale],
            },
            ...(provider.label
              ? {
                  labels: {
                    type: 'raster' as const,
                    tiles: [
                      provider
                        .label(0, 0, 0, locale)
                        .replace(/\/0\/0\/0\.png$/, '/{z}/{x}/{y}.png'),
                    ],
                    tileSize: provider.tileSize,
                    minzoom: provider.minZoom,
                    maxzoom: provider.maxZoom,
                  },
                }
              : {}),
          },
          layers: [
            { id: 'base', type: 'raster', source: 'base', paint: { ...initialPaint } },
            ...(provider.label
              ? [
                  {
                    id: 'labels',
                    type: 'raster' as const,
                    source: 'labels',
                    paint: { ...initialPaint },
                  },
                ]
              : []),
          ],
        },
      })
    } catch (err) {
      console.warn('[MapView] no map on this device:', (err as Error).message)
      return
    }

    mapRef.current = map
    // MapLibre reports a bad style, an unreachable tile host and a failed source through ONE `error`
    // event, and with no listener attached it is easy to end up with a live canvas that simply never
    // draws. Surfacing it is not debug cruft: a basemap that silently shows nothing is the failure
    // this component is most likely to have in the wild.
    map.on('error', (e) => {
      console.error('[MapView]', (e as { error?: { message?: string } }).error?.message ?? e)
    })
    map.on('load', () => onReady?.(map))
    return () => {
      // **Guarded for the same reason the construction is.** A map whose painter never initialised — no
      // WebGL2 — can still reach this path when the failure arrives after the constructor returned, and
      // `remove()` then dies reaching for a context that was never made. An unmount that throws takes
      // the screen down on the way *out*, which is the same defect as the one above wearing a different
      // hat: a rider who cannot have a map must still be able to leave the screen.
      try {
        map.remove()
      } catch (err) {
        console.warn('[MapView] could not tear the map down:', (err as Error).message)
      }
      mapRef.current = null
    }
  }, [provider, interactive, locale])

  // Appearance goes to the live map's raster layers, not to the canvas — see `DARK_RASTER`. Guarded
  // on the source's own `invertForDark`, because a vector basemap with a real dark style would want
  // this off entirely (ADR-041). This handles CHANGES only; the mode a map opens in is baked into the
  // style above, because `load` is too late to be the first frame.
  useEffect(() => {
    const map = mapRef.current
    if (!map || !provider.invertForDark) return
    const paint = mode === 'dark' ? DARK_RASTER : LIGHT_RASTER
    const apply = () => {
      for (const id of ['base', 'labels']) {
        if (!map.getLayer(id)) continue
        for (const [key, value] of Object.entries(paint)) {
          map.setPaintProperty(id, key as 'raster-hue-rotate', value)
        }
      }
    }
    if (map.isStyleLoaded()) apply()
    else map.once('load', apply)
  }, [mode, provider.invertForDark])

  // Camera changes go to the live map.
  useEffect(() => {
    mapRef.current?.jumpTo({ center: [centre.lng, centre.lat], zoom })
  }, [centre.lat, centre.lng, zoom])

  return <div ref={hostRef} className={className} style={style} data-provider={provider.id} />
}

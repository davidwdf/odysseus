import type { LatLng, MarkerStop, RoutePath } from '@nextbus/core'
import {
  accuracyRadiusM,
  boundsOf,
  locationMark,
  metresPerPixel,
  routeMarkers,
  routePathView,
} from '@nextbus/core'
import { t } from '@nextbus/i18n'
import type { GeoFix } from '@nextbus/ports'
import { MAP_COLOR } from '@nextbus/ui'
import { Marker } from 'maplibre-gl'
import { useEffect, useMemo, useRef } from 'react'
import { useAppearance } from '../lib/appearance'
import { useSharedMap } from '../map/MapSurface'
import { useLocale } from '../providers/LocaleProvider'
import { riderMarkElement } from './riderMarkElement'
import { routeChevronImage } from './routeChevronImage'
import { routeMarkerElement, setMarkerSelected } from './routeMarkerElement'

const SOURCE = 'route-line'
const CASING_LAYER = 'route-line-casing'
const LINE_LAYER = 'route-line-fill'
const CHEVRON_LAYER = 'route-line-direction'
const ACCURACY_SOURCE = 'rider-accuracy'
const ACCURACY_LAYER = 'rider-accuracy-fill'
const CHEVRON_IMAGE = 'route-chevron'
/**
 * Distance between direction marks, in pixels along the rendered line.
 *
 * Round 5 settled *"spaced between stops"*, which a mockup could do because it placed each mark by arc
 * length on an SVG path it owned. MapLibre spaces symbols itself and has no notion of where the stops
 * are, so this is the same intent expressed in the engine's vocabulary.
 *
 * **60, chosen by counting rather than by taste.** The value is in *tile* pixels, not screen pixels, so
 * it does not mean what it appears to: at the zoom a whole route is framed at, 110 put four marks on an
 * 8 km route — technically present and useless as a direction cue. Sampling the drawn symbols at 110 /
 * 60 / 35 / 20 gave roughly 4 / 8 / 10 / 20 marks; 8 is about one per three stops, which reads as a
 * current along the line rather than a row of arrows.
 */
const CHEVRON_SPACING = 60

/**
 * **The map fills whatever it is given.** It was a fixed 220 px strip until the shell landed
 * (`proposals/06 §8`); now it is the screen's base layer and its height is the container's. The
 * placeholder matches, so a route whose geometry is still in flight reserves exactly the space the
 * map will take rather than a guess at it.
 */
const _FILL = 'h-full w-full'

/** Victoria Harbour. The camera of last resort, and never seen in practice — see `centre` below. */
const _HONG_KONG: LatLng = { lat: 22.3193, lng: 114.1694 }

/**
 * A route's geography: the road it follows (ADR-152/154).
 *
 * **What is drawn is a kernel decision, not this component's.** `routePathView` returns one of three
 * answers — the surveyed road, an honest sketch, or nothing — and the reason the third exists is that
 * the obvious fallback lies: hkbus.app joins the ordered stops with straight lines whenever geometry
 * is missing, unmarked, which for KMB 101R draws a bus crossing Victoria Harbour through the water.
 * Under rule 3 (ADR-008) that is the cartographic twin of a fake countdown.
 *
 * So a sketch is **dashed** and says so in words. The dash is the whole point: it is the difference
 * between “this is the road” and “these are the stops, in order”, and it is why nothing else on this
 * map is ever dashed.
 *
 * **`pending` is separate from the answer, and must be.** `routePathView(false, …)` means *asked and
 * told no*, which for a dense urban route is a legitimate `approximate`. Feeding it a query that has
 * not resolved would flash a dashed sketch for every route on the way to its real line — the honest
 * fallback used as a loading state, which is exactly the confidence trick the fallback exists to
 * avoid. So while the answer is in flight this draws a placeholder of the same height and no line.
 *
 * ## Colours come in pairs, and that is not decoration
 *
 * The basemap inverts in dark mode and the overlay does not (`MapView`, ADR-049), so a line dark
 * enough to read on paper is invisible on the inverted map. `MAP_COLOR.route`/`routeInverted` and
 * `routeCasing`/`routeCasingInverted` are that pair; the casing is what separates the line from the
 * tiles in either mode.
 *
 * Markers, direction chevrons and tap-to-focus are **M7**, not this row: `docs/proposals/06 §8d`
 * settles what a tap means, and drawing selectable markers before that is settled would ship an
 * interaction no spec covers.
 */
export function RouteMap({
  path,
  pending,
  stops,
  focusedIndex,
  onSelectStop,
  rider,
  visibleInset,
  onInteract,
  className,
}: {
  /** The edge's answer. `undefined` means it has not arrived — see `pending`. */
  path: RoutePath | undefined
  /** True while the answer is in flight. Not the same as an answer of “no line”. */
  pending: boolean
  /** The route's stops in travel order — the sketch's raw material, and the map's framing. */
  /**
   * The stops, with the **wire's** sequence number alongside what `routeMarkers` needs. Widened here
   * rather than on the kernel's `MarkerStop`, because `routeMarkers` has no use for a `seq` and a
   * kernel type should not carry a field only a renderer reads.
   */
  stops: readonly (MarkerStop & { seq: number })[]
  /** The stop the rider has focused, by index. The camera goes there; the marker grows. */
  focusedIndex?: number | undefined
  /** A marker was tapped. The screen decides what that means — here it is only reported. */
  onSelectStop?: ((index: number) => void) | undefined
  /** The rider's own position, if they have granted it. `undefined` means no mark is drawn. */
  rider?: { fix?: GeoFix; compassDeg?: number } | undefined
  /**
   * How much of the map is **covered by something else**, as fractions of its height — the sheet at
   * the bottom, the floating chrome at the top.
   *
   * Every camera move is inset by it, which is the difference between "centred" and "centred where
   * the rider can see". Without it a full-bleed map frames the route behind the sheet, and a rider
   * looking at the visible half sees the top of their route and nothing else.
   */
  visibleInset?: { top?: number; bottom?: number } | undefined
  /** The rider touched the map. The screen uses it to collapse its chrome; the map itself does not care. */
  onInteract?: (() => void) | undefined
  className?: string
}) {
  const locale = useLocale()
  const mode = useAppearance()
  /**
   * **The shared instance, from the shell** (ADR-189) — this component no longer owns a map.
   *
   * It was `useState` here, and the reason it was state rather than a ref still applies one level up:
   * adding the line is an effect that must re-run when the map arrives, and a ref assignment does not
   * re-render. `useSharedMap` is a context read, so it re-renders on arrival exactly as the state did.
   *
   * `null` before the layer has built one, and for ever on a device with no WebGL2 — every effect below
   * is already guarded on it, which is what made this component a painter with almost no other change.
   */
  const map = useSharedMap()
  /** `focusedIndex` for effects that must *test* it without re-running when it changes. */
  const focusRef = useRef(focusedIndex)
  focusRef.current = focusedIndex
  /** False until the camera has been placed once — see the focus effect. */
  const _flown = useRef(false)
  /** The placed marker elements, so selection can be moved between them without replacing any. */
  const markerElements = useRef<HTMLElement[]>([])
  // The focused stop as a REF as well as a value: the placement effect has to apply the current
  // selection to markers it has just created, and reading it through a ref is what keeps it out of
  // that effect's dependencies — which is the whole point, since depending on it is what used to
  // rebuild all 25 markers on every tap.
  const focusedRef = useRef(focusedIndex)
  focusedRef.current = focusedIndex
  // Destructured so the effects below depend on the two VALUES rather than on the wrapper, which
  // `useRiderPosition` rebuilds every render — depending on the object would tear down and re-place
  // the rider's mark on every arrival tick.
  const riderFix = rider?.fix
  const riderCompass = rider?.compassDeg

  /**
   * A rider touching the map is the screen's cue to get its chrome out of the way — reported rather
   * than acted on, because this component has no opinion about anybody's header.
   *
   * **`originalEvent` is what makes it the rider's**, and leaving it out was a real bug: `fitBounds`
   * fires `zoomstart` too, so the opening frame collapsed the card before anybody had touched
   * anything. MapLibre attaches the DOM event that caused a camera move and attaches nothing when the
   * app caused it, so the guard is exact rather than a heuristic — and it also covers the flight a
   * stop tap starts, which must not count as the rider dismissing the header either.
   */
  useEffect(() => {
    if (!map || !onInteract) return
    const fromRider = (e: { originalEvent?: unknown }) => {
      if (e.originalEvent !== undefined) onInteract()
    }
    map.on('dragstart', fromRider)
    map.on('zoomstart', fromRider)
    return () => {
      map.off('dragstart', fromRider)
      map.off('zoomstart', fromRider)
    }
  }, [map, onInteract])

  const presentation = useMemo(() => {
    if (pending) return undefined
    // The wire carries `number[][]` and the kernel wants `[lng, lat]` pairs. Converted rather than
    // cast: the contract constrains the length with `.length(2)`, which Zod cannot express in the
    // inferred TYPE, so a cast would assert something the compiler is right to doubt. A vertex that
    // is not a pair is dropped rather than drawn — a malformed upstream should shorten the line,
    // never bend it. (This is also the one place the two coordinate orders meet: the wire is GeoJSON
    // `[lng, lat]`, the reverse of `LatLng` everywhere else, which the schema documents.)
    const line = (path?.path ?? []).flatMap((c) =>
      c.length === 2 && typeof c[0] === 'number' && typeof c[1] === 'number'
        ? [[c[0], c[1]] as [number, number]]
        : [],
    )
    return routePathView(
      path?.available ?? false,
      line,
      stops.map((s) => s.location),
    )
  }, [path, pending, stops])

  const drawn = presentation && presentation.kind !== 'none' ? presentation.line : undefined

  /**
   * What glyph each stop gets, **where it is anchored**, and which way it faces — a kernel rule,
   * corpus-pinned (ADR-068).
   *
   * Given the drawn line, so each stop is projected onto it. A stop's published coordinate is beside
   * the road — often 10–20 m off — which is invisible at a whole-route zoom and scatters the markers
   * off the line at street level, where the kerb offset stops meaning anything because there is no
   * kerb under it. Anchoring at the projection is what keeps them on the road at **every** zoom, which
   * is what the mockups did.
   *
   * The screen calls the same rule without a line to shape the rail's sequence nodes: it needs only
   * `kind`, and the fallback answers that identically.
   */
  const markers = useMemo(() => routeMarkers(stops, drawn), [stops, drawn])

  /**
   * **Which markers stand at the same place.** On a circular route the first and last stop are one pole —
   * KMB 284's sequence opens and closes on `6FE6F7EBD604054A` — so `routeMarkers` returns two termini at
   * one coordinate, deliberately (`route-markers.spec.json`,
   * *a-circular-route-marks-both-ends-at-one-place*): the rail needs a node for each row, and the pair
   * being co-located is a fact about the route.
   *
   * Two glyphs at one point is a fact the *map* then has to render, and drawing both is what the owner
   * saw: tapping the first stop scaled it to 2.1× around its unscaled twin — **a square inside a
   * square** — with the twin's blank face over the numeral that had just faded in. The rule here is the
   * one a rider would state: *one glyph per place, and when the rider is looking at one of a pair, it is
   * that one.* So the numeral on screen is always the row that is highlighted in the list, which is the
   * whole reason ADR-162 put a numeral on the focused marker.
   *
   * Grouping by the **anchor** rather than by a stop id, because the anchor is what decides whether two
   * glyphs overlap: these coordinates are the kernel's projections onto the line, and two poles that
   * project to the same point would stack just as badly as one pole listed twice.
   */
  const placeGroups = useMemo(() => groupByPlace(markers), [markers])
  const placeGroupsRef = useRef(placeGroups)
  placeGroupsRef.current = placeGroups

  // The line's extent and its middle, from the kernel. Both are *numbers a renderer would otherwise
  // compute*, which is the thing two renderers do differently (ADR-068) — so `boundsOf`/`centreOf`
  // are corpus-pinned in `@nextbus/core` and this only translates the result into MapLibre's
  // vocabulary. The `.map` is the coordinate-order swap and nothing else: the line is GeoJSON
  // `[lng, lat]`, the kernel's points are `{ lat, lng }`.
  /**
   * The inset as two **numbers**. Every camera effect depends on these rather than on `visibleInset`,
   * because the prop is an object literal built fresh on each render of the screen and a dependency on
   * it re-runs the effect every time anything at all changes. See the framing effect below for what
   * that cost.
   */
  const _insetTop = visibleInset?.top ?? 0
  const _insetBottom = visibleInset?.bottom ?? 0

  const _bounds = useMemo(
    () => (drawn ? boundsOf(drawn.map((c) => ({ lat: c[1], lng: c[0] }))) : undefined),
    [drawn],
  )

  /**
   * **The camera left this file** (ADR-189), and with it two bugs' worth of hard-won comment. What the
   * screen does instead is publish a `MapIntent` — the route's own extent, or the focused stop — which
   * the shell reconciles. Both traps survived the move and are written up where they now live
   * (`MapSurface`): the inset is depended on as **two numbers** rather than as the object literal a
   * caller passes, and `moved` is a guard rather than an optimisation, because the inset legitimately
   * changes when the rider drags the sheet and re-framing then would discard a pan they had just made.
   *
   * The visible symptom, kept because it is the thing to search for if it ever returns: depending on the
   * object re-ran the framing on every render — every ETA tick, every selection, every frame of a drag —
   * so a drag moved the camera and the next render put it back inside one frame. **The map could not be
   * panned at all**, and the recentre control looked broken while being perfectly correct: the camera it
   * was asked to restore had never left.
   */

  // Draw (or redraw) the line. Adding the source once and setting its data afterwards — rather than
  // removing and re-adding layers — is what keeps a redraw from flickering the whole overlay.
  useEffect(() => {
    if (!map) return
    const data = {
      type: 'FeatureCollection' as const,
      features: drawn?.length
        ? [
            {
              type: 'Feature' as const,
              properties: {},
              geometry: {
                type: 'LineString' as const,
                coordinates: drawn.map((c) => [c[0], c[1]]),
              },
            },
          ]
        : [],
    }

    const existing = map.getSource(SOURCE)
    if (existing && 'setData' in existing) {
      ;(existing as { setData: (d: unknown) => void }).setData(data)
      return
    }
    map.addSource(SOURCE, { type: 'geojson', data })
    map.addLayer({
      id: CASING_LAYER,
      type: 'line',
      source: SOURCE,
      layout: { 'line-cap': 'round', 'line-join': 'round' },
      paint: { 'line-width': 8.4, 'line-opacity': 0.9 },
    })
    map.addLayer({
      id: LINE_LAYER,
      type: 'line',
      source: SOURCE,
      layout: { 'line-cap': 'round', 'line-join': 'round' },
      paint: { 'line-width': 5 },
    })
  }, [map, drawn])

  // Colour and dash are properties of the ANSWER and of the appearance, so they are set apart from
  // the geometry: a route whose real line arrives after a sketch was drawn must stop being dashed,
  // and a rider who flips to dark at sunset must not lose the line, without either rebuilding it.
  useEffect(() => {
    if (!map?.getLayer(LINE_LAYER)) return
    const dark = mode === 'dark'
    map.setPaintProperty(
      CASING_LAYER,
      'line-color',
      dark ? MAP_COLOR.routeCasingInverted : MAP_COLOR.routeCasing,
    )
    map.setPaintProperty(LINE_LAYER, 'line-color', dark ? MAP_COLOR.routeInverted : MAP_COLOR.route)
    // `[1]` is MapLibre's way of saying “solid”: a one-entry array is an unbroken dash.
    map.setPaintProperty(
      LINE_LAYER,
      'line-dasharray',
      presentation?.kind === 'approximate' ? [2, 1.6] : [1],
    )
    // No `drawn` here, though the layers it creates are what this paints. React runs a commit's
    // effects in declaration order, so the effect above has already created them by the time this
    // one runs — and on every later change `map` is unchanged, so listing `drawn` would only
    // re-set four properties to the values they already hold.
  }, [map, mode, presentation?.kind])

  /**
   * **Which way the bus goes**, as a repeating mark along the line (§8d).
   *
   * A `symbol-placement: 'line'` layer rather than marks this component positions: MapLibre already
   * knows the line's screen geometry at every zoom, and re-deriving it here to place arrows would be
   * the mockup's `getPointAtLength` machinery rewritten against an engine that does not need it.
   *
   * **The direction is real, and it is `orientToStops` that makes it so** (ADR-152). MapLibre rotates
   * each icon to the local vertex order; the edge has already reversed the surveyed line where it ran
   * against the stop sequence, so vertex order *is* travel order. Without that step this layer would
   * point half the network's routes backwards, and it would look completely deliberate.
   *
   * ⚠️ **Round 5's bend avoidance is not reproduced.** The mockup slid each mark along its slot to the
   * straightest spot it could reach and dropped it if even that was a corner; MapLibre places symbols
   * on its own schedule and exposes no such hook. In practice its own collision handling covers the
   * worst of it — a mark on a tight bend is rotated, not mangled — and the alternative is owning
   * placement, which is the thing this layer exists to avoid. Recorded rather than quietly dropped.
   */
  useEffect(() => {
    if (!map || !drawn?.length) return
    const casing = mode === 'dark' ? MAP_COLOR.routeCasingInverted : MAP_COLOR.routeCasing
    const image = routeChevronImage(casing, window.devicePixelRatio || 1)
    // Re-added rather than recoloured: `icon-color` only applies to SDF images, and an SDF would mean
    // a build step for a two-stroke glyph. Removing first because `addImage` throws on a duplicate id.
    if (map.hasImage(CHEVRON_IMAGE)) map.removeImage(CHEVRON_IMAGE)
    map.addImage(CHEVRON_IMAGE, image, { pixelRatio: window.devicePixelRatio || 1 })
    if (!map.getLayer(CHEVRON_LAYER)) {
      map.addLayer({
        id: CHEVRON_LAYER,
        type: 'symbol',
        source: SOURCE,
        layout: {
          'symbol-placement': 'line',
          'symbol-spacing': CHEVRON_SPACING,
          'icon-image': CHEVRON_IMAGE,
          'icon-rotation-alignment': 'map',
          // Overlap allowed, padding zero: these are a texture along one line, and letting MapLibre
          // drop them for collisions would thin the marks out exactly where the route bends most —
          // which is where a rider most wants to know which way it goes.
          'icon-allow-overlap': true,
          'icon-ignore-placement': true,
        },
      })
    }
    return () => {
      // **The map may already be gone, and on a direction flip it is.** React unmounts children before
      // running a parent's effect cleanups, and the map instance belongs to `MapView` *inside* this
      // component — so `map.remove()` has already run by the time this executes, and `hasImage` reaches
      // through a `style` that is now `undefined`. It threw
      // `Cannot read properties of undefined (reading 'getImage')` straight into react-router's error
      // boundary, which is what a flip did on every route with a line (ADR-162).
      //
      // `_removed` is underscore-prefixed but it is declared on `Map` in MapLibre's published `.d.ts`,
      // and it is the only honest predicate: `getStyle()`, `loaded()` and `hasImage()` all reach for
      // the same missing object to answer.
      if (map._removed) return
      if (map.getLayer(CHEVRON_LAYER)) map.removeLayer(CHEVRON_LAYER)
      if (map.hasImage(CHEVRON_IMAGE)) map.removeImage(CHEVRON_IMAGE)
    }
  }, [map, drawn, mode])

  /**
   * The markers, rebuilt whenever what they say changes.
   *
   * `Marker` owns its own DOM and its own projection, so these are created imperatively and torn down
   * together — cheap at a route's 13–41 stops, and the alternative (diffing 41 markers to move one
   * selection) buys nothing at this size while adding a second place for the selected index to live.
   *
   * Deliberately keyed on `presentation` as well as `markers`: a route whose answer is `none` renders
   * no map at all, so its markers must go with it rather than outliving the map they were anchored to.
   *
   * **`focusedIndex` is deliberately not a dependency**, and it is read through `focusedRef` so that
   * stays true. Listing it would rebuild all 25 markers on every tap, which is what made a selected
   * marker *appear* at its larger size rather than grow into it — the pop this effect's split was made
   * to remove. Selection is the next effect's job; this one only needs to know where selection stands
   * at the moment it creates an element.
   */
  // biome-ignore lint/correctness/useExhaustiveDependencies: `focusedIndex` is read via a ref, on purpose — see above
  useEffect(() => {
    if (!map || presentation?.kind === undefined || presentation.kind === 'none') return
    const dark = mode === 'dark'
    const placed = markers.map((marker) => {
      const stop = stops[marker.index] as MarkerStop & { seq: number }
      const { element, offset } = routeMarkerElement({
        kind: marker.kind,
        bearing: marker.bearing,
        name: stop.name,
        locale,
        dark,
        seq: stop.seq,
        selected: marker.index === focusedIndex,
        onSelect: () => onSelectStop?.(marker.index),
      })
      return (
        new Marker({ element, offset })
          // `marker.at`, not `stop.location` — the kernel has already put this on the line.
          .setLngLat([marker.at.lng, marker.at.lat])
          .addTo(map)
      )
    })
    markerElements.current = placed.map((m) => m.getElement())
    // Markers created while a stop is already focused start selected — otherwise a re-place (a locale
    // change, an appearance flip) would silently drop the rider's selection.
    for (const [index, el] of markerElements.current.entries()) {
      setMarkerSelected(el, index === focusedRef.current)
    }
    showOnePerPlace(placeGroupsRef.current, markerElements.current, focusedRef.current)
    return () => {
      for (const m of placed) m.remove()
      markerElements.current = []
    }
  }, [map, markers, stops, locale, mode, onSelectStop, presentation?.kind])

  /**
   * Move the selection between markers that are already on the map, so CSS can ease the scale.
   *
   * A separate effect from the one that places them, and that separation *is* the fix: placing depends
   * on the geometry and the appearance, selecting depends on which stop the rider tapped, and folding
   * the second into the first made every tap a teardown of the whole set.
   */
  useEffect(() => {
    for (const [index, el] of markerElements.current.entries()) {
      setMarkerSelected(el, index === focusedIndex)
    }
    // Co-located markers swap which of them is the visible one as the focus moves between them — see
    // `placeGroups`. Read through a ref for this effect's own reason: it must not re-run when the
    // markers change, because placement already applies both of these at the end.
    showOnePerPlace(placeGroupsRef.current, markerElements.current, focusedIndex)
  }, [focusedIndex])

  /**
   * **The rider's own position**, and the circle of uncertainty around it (M5, `proposals/06 §6b`).
   *
   * Both are kernel answers: `locationMark` decides dart-or-dot from the two heading sources in their
   * settled precedence, and `accuracyRadiusM` decides whether a circle says anything at all. Neither
   * is re-taken here — this places what it is handed.
   *
   * The mark is a DOM `Marker` for the same reasons the stop markers are: it carries a real accessible
   * name, and a canvas symbol would carry none. The **circle is a layer**, because it is measured in
   * metres and has to grow and shrink with the zoom — a DOM element sized in pixels would claim a
   * different accuracy at every zoom level, which is the opposite of what it is for.
   */
  useEffect(() => {
    if (!map || !riderFix) return
    const mark = locationMark({ compassDeg: riderCompass, courseDeg: riderFix.headingDeg })
    const marker = new Marker({ element: riderMarkElement(mark, locale) })
      .setLngLat([riderFix.lng, riderFix.lat])
      .addTo(map)
    return () => {
      marker.remove()
    }
  }, [map, riderFix, riderCompass, locale])

  useEffect(() => {
    if (!map) return
    const radius = accuracyRadiusM(riderFix?.accuracyM)
    const fix = riderFix
    if (!fix || radius === undefined) {
      if (map.getLayer(ACCURACY_LAYER)) map.removeLayer(ACCURACY_LAYER)
      if (map.getSource(ACCURACY_SOURCE)) map.removeSource(ACCURACY_SOURCE)
      return
    }
    const data = {
      type: 'Feature' as const,
      properties: {},
      geometry: { type: 'Point' as const, coordinates: [fix.lng, fix.lat] },
    }
    const existing = map.getSource(ACCURACY_SOURCE)
    if (existing && 'setData' in existing) {
      ;(existing as { setData: (d: unknown) => void }).setData(data)
    } else {
      map.addSource(ACCURACY_SOURCE, { type: 'geojson', data })
      map.addLayer(
        {
          id: ACCURACY_LAYER,
          type: 'circle',
          source: ACCURACY_SOURCE,
          paint: {
            'circle-color': MAP_COLOR.riderAccuracy,
            'circle-opacity': 0.16,
            'circle-stroke-color': MAP_COLOR.riderAccuracy,
            'circle-stroke-opacity': 0.35,
            'circle-stroke-width': 1,
            'circle-radius': 1,
          },
        },
        // Beneath the route line: the circle is context for the rider's mark, and a translucent disc
        // over the line would tint the one thing the screen is actually about.
        CASING_LAYER,
      )
    }
    // `circle-radius` is PIXELS, so the metres have to be converted at the current zoom and redone
    // whenever it changes — which is the whole reason this is a layer rather than a sized DOM element.
    // `metresPerPixel` is the kernel's, at the fix's own latitude.
    const resize = () => {
      const perPixel = metresPerPixel(fix.lat, map.getZoom())
      map.setPaintProperty(ACCURACY_LAYER, 'circle-radius', radius / perPixel)
    }
    resize()
    map.on('zoom', resize)
    return () => {
      map.off('zoom', resize)
    }
  }, [map, riderFix])

  /**
   * **Nothing to show and nothing coming: nothing painted.** A basemap with no line on it is not a route
   * screen's job. It used to mean *no map element*, because this component owned one; now it means no
   * overlay, and the shell's map is simply not asked for a camera — see `RouteDetail`, which publishes
   * `hold` on this branch so the world the rider arrived from stays where it was.
   */
  if (presentation?.kind === 'none') return null

  return (
    /**
     * **A painter with one piece of DOM left**, and it is the `<figcaption>`.
     *
     * Everything else this element used to hold went to the shell in ADR-189: the map itself, the
     * recentre control, the licence credit. What could not go is the sentence about *this route's* line —
     * a caption belongs to the thing it qualifies, and the shared map is not qualified by it.
     *
     * The skeleton went too, and that is a real change rather than an omission: there is no empty box to
     * fill while the geometry loads, because the map underneath is already drawn and already framed on
     * the route's stops. A rider waiting for a line now waits over a map instead of over a grey
     * rectangle, which is strictly more information.
     */
    <figure className={`${className ?? ''} m-0`} aria-label={t(locale, 'routePathLabel')}>
      {presentation?.kind === 'approximate' ? (
        // Said ONCE, at the screen level — the same shape as the freshness notice (ADR-133/150), and
        // for the same reason: the fact is about the whole line, so a per-segment cue would draw one
        // fact hundreds of times.
        <figcaption className="text-caption text-muted">
          {t(locale, 'routePathApproximate')}
        </figcaption>
      ) : null}
    </figure>
  )
}

/**
 * The markers standing at each place, as lists of marker indices in sequence order.
 *
 * Keyed on the anchor rounded to six decimal places — about 10 cm, which is far below the width of a
 * glyph and far above the floating-point noise two projections of the same coordinate can differ by.
 * Nothing here decides what a rider *sees*: it answers "which of these would overlap", and
 * `showOnePerPlace` decides the rest.
 */
function groupByPlace(markers: readonly { index: number; at: LatLng }[]): number[][] {
  const byPlace = new Map<string, number[]>()
  for (const marker of markers) {
    const key = `${marker.at.lat.toFixed(PLACE_DP)},${marker.at.lng.toFixed(PLACE_DP)}`
    const group = byPlace.get(key)
    if (group === undefined) byPlace.set(key, [marker.index])
    else group.push(marker.index)
  }
  return [...byPlace.values()]
}

/**
 * **One glyph per place, and the rider's own is the one that shows.**
 *
 * A group with a single member is the ordinary case and this shows it, which is why there is no test for
 * the group's size: the rule reads the same for one marker as for two.
 *
 * `display` rather than `visibility` or an opacity, because a hidden twin must leave the accessibility
 * tree too — it is the same pole announced twice, and a screen reader offering both would be the audible
 * version of the square inside a square.
 */
function showOnePerPlace(
  groups: readonly number[][],
  elements: readonly HTMLElement[],
  focused: number | undefined,
): void {
  for (const group of groups) {
    const shown = focused !== undefined && group.includes(focused) ? focused : group[0]
    for (const index of group) {
      const element = elements[index]
      if (element !== undefined) element.style.display = index === shown ? '' : 'none'
    }
  }
}

/** Six decimal places of a degree — about 10 cm at this latitude. */
const PLACE_DP = 6

// What a screen asks of the shared map — `proposals/08` H-7b, ADR-189.
//
// `@spec <module>#<export>` below means: that export's behaviour is pinned by the language-neutral
// corpus in `../spec/map-intent.spec.json`, which the Swift and Kotlin suites read from the same bytes.

import { boundsOf, focusZoom, type LatLngBounds, type ZoomRange } from './mercator'
import type { LatLng } from './types'

/**
 * How the camera gets there.
 *
 * `cut` when the **app** placed it and `fly` when the **rider** asked for it, and the distinction is
 * ADR-045's, hoisted out of `RouteMap`'s `flown` ref where it was written down like this: *"a rider who
 * opened this screen from a stop has not asked to go anywhere — they are already there — so an arc from
 * the default Hong Kong camera would be a two-second swoop over the harbour to arrive where the screen
 * should have opened."* Every later focus is a flight, because then they did ask, and the arc is what
 * connects where they were looking to where they are now.
 */
export type MapEase = 'cut' | 'fly'

/**
 * The camera a screen wants — the whole of what the shared layer is told, and **data rather than a call.**
 *
 * A screen that calls `map.flyTo()` has put a decision in a view, which is the shape
 * [ADR-068/069](../../../docs/08-decision-log.md) and `check-no-derivation` exist to catch. A screen that
 * returns one of these has produced a **value**: corpus-pinned, comparable across renderers, and saying
 * nothing whatever about MapLibre — so a native port consumes it unchanged.
 */
export type MapIntent =
  | { kind: 'frame'; bounds: LatLngBounds; ease: MapEase }
  | { kind: 'point'; at: LatLng; zoom: number; ease: MapEase }
  /**
   * **Leave the camera exactly where it is.**
   *
   * The state a shared map creates and a per-screen map never had. When every screen owned its own map,
   * "I have nothing to show yet" and "I am not on screen" were the same thing — the map was unmounted, so
   * there was no camera to be wrong. With one instance that outlives every screen there is always a
   * camera, and the honest answer while a screen waits for its data is *don't move*: a rider who taps a
   * place and watches the map leap to Victoria Harbour and back has been shown something that was never
   * true. `HONG_KONG` as a fallback centre was correct per-screen and is a bug here.
   */
  | { kind: 'hold' }

/** What a screen has, at the moment it is asked. */
export interface MapIntentInput {
  /**
   * Everything that must end up inside the frame — a place's kerbs, a board's places, a route's stops
   * and its line. Empty is a real answer and means *hold*.
   */
  frame: readonly LatLng[]
  /**
   * The rider's own position, **and only where the screen wants it framed**. Home does: its whole board
   * is ranked from there. Place detail does not — a rider eight kilometres away would zoom the place's
   * three kerbs down to a smudge to keep a dot on screen that tells them nothing they did not know.
   */
  rider?: LatLng
  /** The one point the rider has asked to look at. Outranks the frame; see `MapEase`. */
  focus?: LatLng
}

export interface MapIntentOptions {
  /**
   * The tile source's own range. Not a compiled-in ceiling: LandsD answers 404 above z20 and the map
   * renders as a hole rather than a coarser map (ADR-049).
   */
  zooms: ZoomRange
  /** What the camera is on now, so a focus never zooms a rider *out*. */
  currentZoom?: number
  /**
   * True once this screen's camera has been placed at least once.
   *
   * It is the caller's because it is a fact about the session rather than about the data — the same fact
   * `RouteMap` kept in a `flown` ref. It decides `cut` versus `fly` and nothing else.
   */
  placed?: boolean
}

/**
 * Where a single point puts the camera when there is nothing else to frame.
 *
 * **A frame with no extent is a point, not a box**, and this constant is the other half of that rule. It
 * matters because `fitBounds` on a zero-area box zooms to the source's maximum — so a place with one
 * boarding point, which is most of Hong Kong, would open at maximum zoom on a single kerb with no street
 * around it. Per-screen maps never met this: Place detail drew `MiniMap`, which composited its own tiles
 * and never called `fitBounds` at all. Lifting the map to the shell is what exposed it.
 */
export const SINGLE_POINT_ZOOM = 16

/**
 * What the shared map should be showing, given what this screen has.
 *
 * Four rules, in the order they are applied:
 *
 *  1. **A focus outranks everything.** The rider tapped a stop; the frame is no longer what they asked to
 *     see. It flies if the camera has been placed before and cuts if this is the opening frame.
 *  2. **Otherwise fit everything**, including the rider's own mark where the screen asked for it.
 *  3. **A frame with no extent is a point** at `SINGLE_POINT_ZOOM` — see that constant.
 *  4. **Nothing to frame is `hold`**, never a default centre. See `MapIntent`'s `hold` arm.
 *
 * @spec map-intent#mapIntent
 */
export function mapIntent(input: MapIntentInput, opts: MapIntentOptions): MapIntent {
  const ease: MapEase = opts.placed === true ? 'fly' : 'cut'

  if (input.focus !== undefined)
    return {
      kind: 'point',
      at: input.focus,
      // `focusZoom` never zooms a rider out to focus something — it takes the greater of where they are
      // and the focus zoom, then clamps to what the tiles have.
      zoom: focusZoom(opts.currentZoom ?? 0, opts.zooms),
      ease,
    }

  const points = input.rider === undefined ? input.frame : [...input.frame, input.rider]
  const bounds = boundsOf(points)
  if (bounds === undefined) return { kind: 'hold' }

  // A frame is the app placing the camera rather than the rider asking it to move, so it always cuts —
  // whatever `placed` says. An arc is for answering a tap.
  if (bounds.north === bounds.south && bounds.east === bounds.west)
    return {
      kind: 'point',
      at: { lat: bounds.north, lng: bounds.east },
      zoom: SINGLE_POINT_ZOOM,
      ease: 'cut',
    }

  return { kind: 'frame', bounds, ease: 'cut' }
}

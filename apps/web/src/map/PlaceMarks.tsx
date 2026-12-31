import { type LatLng, locationMark } from '@nextbus/core'
import type { GeoFix } from '@nextbus/ports'
import { MAP_COLOR } from '@nextbus/ui'
import { Marker } from 'maplibre-gl'
import { useEffect } from 'react'
import { riderMarkElement } from '../components/riderMarkElement'
import { useLocale } from '../providers/LocaleProvider'
import { useSharedMap } from './MapSurface'

/** One place on the map: where it is, what it is called, and whether the rider saved something there. */
export interface MapPlace {
  id: string
  location: LatLng
  name: string
  saved: boolean
  /** Not under the hashtag the rider picked. */
  dimmed?: boolean
}

/**
 * **A painter** — places on the shared map, drawn for as long as the screen that asked is mounted.
 *
 * It renders no DOM of its own and returns `null`. That is the shape every painter beside it takes, and
 * it is what lets the map be one instance while what is *on* it belongs to whichever screen is up: the
 * effect adds markers on mount and removes them on unmount, so navigating away cleans the map without
 * the map knowing anything about screens.
 *
 * Lifted out of `PlacesMap`, which was a map **and** its overlay in one component. Splitting them is the
 * whole of H-7b at this end: the instance is the shell's and the overlay is the screen's.
 *
 * ## The markers are DOM, and the rider's mark is the kernel's
 *
 * A DOM `Marker` carries a real accessible name where a canvas symbol carries none — the same reason
 * `RouteMap`'s stop markers are DOM. What each place *is* comes from the kernel; this only places it.
 */
export function PlaceMarks({
  places,
  activeId,
  onSelect,
}: {
  /**
   * **Must be content-stable**, and the caller is what makes it so. A live round rebuilds the board every
   * cadence with the same coordinates in it, so an array that is merely *equal* would tear down and
   * re-place every marker every thirty seconds. `useStableValue` at the call site is what prevents it.
   */
  places: readonly MapPlace[]
  /**
   * The one place the screen is currently *about* — Place detail's active kerb, lit while the rest dim.
   *
   * `MiniMap` did this and it had to survive the move: on a five-kerb interchange the dot that matches
   * the heading you are reading is the only thing tying the list to the map. `null` means no emphasis
   * and every mark draws normally, which is Home's case.
   */
  activeId?: string | null
  onSelect?: ((id: string) => void) | undefined
}) {
  const map = useSharedMap()

  useEffect(() => {
    if (!map) return
    const markers = places.map((place) => {
      // A comparison inside the loop rather than a lookup over the list: which mark is active is the
      // screen's state and not a decision about the data, and `check-no-derivation` is right that a
      // `.find` here would look like one.
      const active = place.id === activeId
      const dimmed = place.dimmed === true || (activeId != null && !active)
      const element = placeMarkElement(place, active)
      if (onSelect) {
        element.addEventListener('click', (event) => {
          // The map is under a sheet; a marker tap must not also be read as a map gesture.
          event.stopPropagation()
          onSelect(place.id)
        })
      }
      // The marker's option and not the element's style, which MapLibre writes over.
      return new Marker({ element, opacity: dimmed ? 0.4 : 1 })
        .setLngLat([place.location.lng, place.location.lat])
        .addTo(map)
    })
    return () => {
      for (const marker of markers) marker.remove()
    }
  }, [map, places, activeId, onSelect])

  return null
}

/**
 * The rider's own mark, on the shared map — a painter like the one above, and the one every screen wants.
 *
 * `locationMark` decides dart-or-dot from the heading sources in their settled precedence (ADR-049,
 * `proposals/06 §6b`); this places what it is handed and re-takes nothing.
 */
export function RiderMark({ fix, compassDeg }: { fix?: GeoFix | undefined; compassDeg?: number }) {
  const map = useSharedMap()
  const locale = useLocale()

  useEffect(() => {
    if (!map || !fix) return
    const mark = locationMark({ compassDeg, courseDeg: fix.headingDeg })
    const marker = new Marker({ element: riderMarkElement(mark, locale) })
      .setLngLat([fix.lng, fix.lat])
      .addTo(map)
    return () => {
      marker.remove()
    }
  }, [map, fix, compassDeg, locale])

  return null
}

/**
 * A place's mark: a disc, punched out of the map rather than resting on it.
 *
 * The same construction `routeMarkerElement` argues for — fill with the casing colour and stroke with
 * the line's, so the mark reads as a hole in the basemap rather than a bead on top of it — and the same
 * heavy stroke, because a hairline reads as a thin ring around a separate object over dense tiles.
 *
 * **A saved place is the accent, not a third colour.** `--accent` is ink on light and paper on dark, so
 * it inverts with the map and stays the one mark on screen that means *yours*. It is drawn larger as
 * well as darker: colour alone is never the carrier (docs/09 §2).
 */
function placeMarkElement(place: MapPlace, active: boolean): HTMLElement {
  const size = place.saved ? 18 : 14
  const host = document.createElement('button')
  host.type = 'button'
  host.className = 'place-marker'
  host.setAttribute('aria-label', place.name)
  host.style.cssText = `width:${size}px;height:${size}px;border-radius:50%;padding:0;cursor:pointer;border:3.2px solid ${
    place.saved ? 'rgb(var(--accent))' : MAP_COLOR.route
  };background:${MAP_COLOR.routeCasing};transform:scale(${
    active ? 1.35 : 1
  });transition:opacity 180ms ease, transform 180ms ease;`
  return host
}

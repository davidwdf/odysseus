import type { ComponentSpec } from '@nextbus/ui-spec'
import { ABOUT_DATA_SPEC } from './about-data'
import { FAQ_SPEC } from './faq'
import { FAVOURITES_SPEC } from './favourites'
import { HOME_SPEC } from './home'
import { NEARBY_SPEC } from './nearby'
import { PLACE_DETAIL_SPEC } from './place-detail'
import { PLACE_ROW_SPEC } from './place-row'
import { ROUTE_DETAIL_SPEC } from './route-detail'
import { SEARCH_SPEC } from './search'
import { SETTINGS_SPEC } from './settings'
import { STOP_ROW_SPEC } from './stop-row'
import { WATCH_CARD_SPEC } from './watch-card'
import { WATCH_PILL_SPEC } from './watch-pill'

/**
 * **NextBus's own component specs** — the instances; `@nextbus/ui-spec` is the format.
 *
 * They live in `packages/contract` rather than beside the components for the reason ADR-075 decision 3
 * gives: a native reader already starts at `packages/contract/README.md`, and a component contract belongs
 * in the same shipment as `openapi.json` and `asyncapi.json`. Each is emitted to `ui/<file>.spec.json`,
 * committed, and drift-gated — `pnpm test` fails on a stale copy, exactly as it does for the other two.
 *
 * The map's keys are the emitted file stems, so adding a spec is one entry and a `ui:emit`.
 */
export const UI_SPECS: Record<string, ComponentSpec> = {
  'about-data': ABOUT_DATA_SPEC,
  faq: FAQ_SPEC,
  favourites: FAVOURITES_SPEC,
  home: HOME_SPEC,
  nearby: NEARBY_SPEC,
  'place-detail': PLACE_DETAIL_SPEC,
  'place-row': PLACE_ROW_SPEC,
  'route-detail': ROUTE_DETAIL_SPEC,
  search: SEARCH_SPEC,
  settings: SETTINGS_SPEC,
  'stop-row': STOP_ROW_SPEC,
  'watch-card': WATCH_CARD_SPEC,
  'watch-pill': WATCH_PILL_SPEC,
}

/**
 * The same specs keyed by their `component` name — what a `component` slot node is resolved through.
 *
 * Derived from `UI_SPECS` rather than written out, so a spec cannot be emitted and yet be unreferenceable:
 * `Nearby` declares itself a list of `StopRow`, and that claim is only checkable if the walker can find it.
 */
export const UI_SPEC_REGISTRY: Record<string, ComponentSpec> = Object.fromEntries(
  Object.values(UI_SPECS).map((spec) => [spec.component, spec]),
)

export {
  ABOUT_DATA_SPEC,
  FAQ_SPEC,
  FAVOURITES_SPEC,
  NEARBY_SPEC,
  PLACE_DETAIL_SPEC,
  PLACE_ROW_SPEC,
  ROUTE_DETAIL_SPEC,
  SEARCH_SPEC,
  SETTINGS_SPEC,
  STOP_ROW_SPEC,
  WATCH_CARD_SPEC,
  WATCH_PILL_SPEC,
}

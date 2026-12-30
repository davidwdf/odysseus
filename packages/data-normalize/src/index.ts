export { fetchCitybusEta } from './citybus'
export * from './dataset'
export { fetchGmbStopEta, type GmbEtaEntry } from './gmb'
export { GMB_REGION_BY_ROUTE_ID } from './gmb-regions.generated'
export { fetchKmbEta, fetchKmbRouteEta, fetchKmbStopEta, type RouteEtaEntry } from './kmb'
export * from './kmb-static'
export * from './normalize'
export * from './shards'

import type { Eta } from '@nextbus/core'
import { fetchCitybusEta } from './citybus'
import { fetchKmbEta } from './kmb'

/** Operator-agnostic ETA fetch used by the edge worker's `/eta` endpoint. */
export async function fetchEta(
  operator: 'KMB' | 'LWB' | 'CTB',
  stopId: string,
  route: string,
  serviceType = '1',
  fetchImpl: typeof fetch = fetch,
): Promise<Eta[]> {
  if (operator === 'CTB') {
    return (await fetchCitybusEta(stopId, route, fetchImpl)).map((call) => call.eta)
  }
  return fetchKmbEta(stopId, route, serviceType, fetchImpl)
}

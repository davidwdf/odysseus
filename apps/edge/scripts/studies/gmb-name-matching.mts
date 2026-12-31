// Which minibus stands share a place with a bus stop, riskiest first, to check by eye after the rule
// or the data moves. Run from the repo root: `pnpm study:gmb-names [rows]`
import { fetchConsolidatedIndex, haversineM, type IndexStop } from '@nextbus/data-normalize'

const rows = Number(process.argv[2] ?? 25)
const index = await fetchConsolidatedIndex()
const isStand = (s: IndexStop) => s.operator === 'GMB'
const stands = index.stops.filter(isStand)
const shared = index.places.filter((p) => p.members.some(isStand) && !p.members.every(isStand))

console.log(`places                       ${index.places.length}`)
console.log(`  with minibus and bus       ${shared.length}`)
console.log(
  `  largest                    ${Math.max(...index.places.map((p) => p.poleIds.length))}`,
)
console.log(`minibus stands               ${stands.length}`)
console.log(
  `  in a place                 ${stands.filter((s) => index.placeByStopId.has(s.id)).length}`,
)

const pairs = shared.flatMap((place) =>
  place.members.filter(isStand).map((stand) => {
    const [nearest] = place.members
      .filter((m) => !isStand(m))
      .map((bus) => ({ bus, d: haversineM(stand.lat, stand.lng, bus.lat, bus.lng) }))
      .sort((a, b) => a.d - b.d)
    if (!nearest) throw new Error(`no bus pole in ${place.id}`)
    return { place, stand, ...nearest }
  }),
)
const text = (s: IndexStop) => `${s.operator} ${s.name.en} / ${s.name['zh-Hant']}`
const show = (title: string, list: typeof pairs) => {
  console.log(`\n${title}`)
  for (const { place, stand, bus, d } of list.slice(0, rows)) {
    console.log(
      `  ${d.toFixed(0)} m, bearings within ${place.bearingSpreadDeg}°, "${place.name.en}"`,
    )
    console.log(`     ${text(stand)}  (${stand.lat}, ${stand.lng})`)
    console.log(`     ${text(bus)}  (${bus.lat}, ${bus.lng})`)
  }
}
show(
  'farthest from a bus pole',
  [...pairs].sort((a, b) => b.d - a.d),
)
show(
  'least agreed on direction',
  [...pairs].sort((a, b) => b.place.bearingSpreadDeg - a.place.bearingSpreadDeg),
)

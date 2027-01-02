# 12 — The Android app

Kotlin and Jetpack Compose, in this repo at `apps/android`. **Home, Search, Stop detail,
Route detail with approximate bus positions, Settings, and a watched stop**. It works without any server of ours.

## Shape

| Module | What it is | May depend on |
|---|---|---|
| `:kernel` | The domain rules, ported from `packages/core`. Pure Kotlin: no Android, no I/O, no implicit clock. | nothing but kotlinx.serialization |
| `:data` | Stops and routes from SQLite, live times from the operators. Plain JVM, so it tests without an emulator. | `:kernel` |
| `:app` | Compose UI, location, preferences. Derives nothing the kernel already decides. | both |

- **Rules are proven, not translated on trust.** `:kernel` tests read `packages/core/spec/*.spec.json` in
  place, so the port cannot pass against a stale copy.
- **Strings and tokens are the generated files**, compiled from `packages/i18n/generated/android` and
  `packages/ui/generated`. Fix the emitter, never the output.
- **Kernel time is `kotlin.time.Instant` or epoch milliseconds, not `java.time`,** so the module can become a
  Multiplatform source set for iOS.

## Static data is on the device

`pnpm dataset:sqlite` builds `nextbus.db` from the same index the Worker's shards come from, and the APK
bundles it. Nearby, stop detail and search never wait for a network. Integer keys join; the text ids are
the public identity. A newer file replaces the old one whole; nothing a rider saves lives in it.

```sql
meta(key TEXT PRIMARY KEY, value TEXT)              -- schema_version, build_hash, source_hash, built_at, holidays
place(pk INTEGER PRIMARY KEY, id TEXT UNIQUE,       -- id = anchor pole id, see below
      name_en, name_tc, name_sc, lat REAL, lng REAL, bearing_deg REAL NULL)
pole(pk INTEGER PRIMARY KEY, id TEXT UNIQUE, operator TEXT, operator_stop_id TEXT,
     name_en, name_tc, name_sc, lat REAL, lng REAL,
     place_pk INTEGER, member_pk INTEGER)           -- member_pk = own pk, unless folded onto another pole
route(pk INTEGER PRIMARY KEY, id TEXT UNIQUE, operator TEXT, route_no TEXT, bound TEXT,
      service_type TEXT, operator_route_id TEXT NULL, region TEXT NULL, sort_key TEXT,
      origin_en, origin_tc, origin_sc, dest_en, dest_tc, dest_sc,
      service_json TEXT NULL, reverse_pk INTEGER NULL, in_search INTEGER,
      survey_id TEXT NULL)                          -- the Transport Department's ROUTE_ID, for the map line
route_stop(route_pk, seq, pole_pk, fare TEXT NULL, PRIMARY KEY(route_pk, seq)) WITHOUT ROWID
-- indexes: pole(lat, lng), pole(place_pk), route_stop(pole_pk), route(sort_key)
```

## Ids are opaque; facts are fields

Applies to every platform, not only Android.

- **A pole id** (`KMB:18492910339410B1`) is the one durable stop identity. A favourite is `poleId|routeId`.
- **A place's id is the id of its anchor pole**: the lowest member pole id by code point. There is no
  `P:a+b` form. Any pole id resolves to whichever place holds that pole today, so regrouping can never
  orphan a saved id.
- **A route id is an opaque string.** Nothing outside the code that mints it, the edge's input validation
  and the old-favourites migration may split one.
- What used to be read out of an id is sent as a field:
  `Stop.poleIds` (every pole the place answers for, folded ones included), `Eta.routeNo` and `Eta.bound`,
  `StopLite.operators`, `Route.operatorRouteId` (the minibus `route_id`, which no longer hides in
  `serviceType`; a minibus `serviceType` is `"1"`).

## Live times come straight from the operators

The phone calls KMB, Citybus and GMB itself, behind `:data`. No Worker, no hop, no cost, and it works
before anything is deployed. The browser app keeps the Worker.

- **Polling, at 30 s, only while a screen is visible or a stop is watched,** with an immediate fetch on opening or resuming.
  No socket: operators publish no push and refresh about every 45–60 s, so our own socket polls them too.
- One request per pole for every operator. Citybus uses
  `https://rt.data.gov.hk/v1/transport/batch/stop-eta/CTB/{stop}?lang=`, not one call per route.
- A whole route: one `route-eta` call for KMB, every pole at once (16 parallel per host) for Citybus and GMB.
  Bus positions come from `inferBusMarkers` over a **complete** round, never a partial one. It compares the whole lists
  of arrivals at two stops in a row: by the first alone, a bus between two that are close together is missed.
- Citybus calls the far half of a loop "inbound"; our stop lists do not. `eta#citybusBound` settles which row it is.
- A pole that did not answer is reported as failed and keeps its last reading (`retainFailedPoles`). A
  failure is never shown as "no buses".
- ETAs are never counted down between readings (ADR-008).

## A watched stop

"Watch", at a stop on the route page, keeps one route at one stop in a notification: a Live Update with a status bar
chip on Android 16 and later, an ordinary ongoing notification before that. `Watch.kt` holds what is watched and
`WatchService.kt` is the foreground service that asks and draws; what it says is the kernel's `watchView`.

- One watch, ended by the rider or 90 minutes after they last opened the app.
- It asks every 30 s, or 60 s with the screen off, holding a wake lock so the time is right when the phone comes out of
  a pocket. One missed round keeps the last times; after 90 s of silence it says it could not ask.

## The map

Our own, bundled as `map.db` (12.6 MB), so it needs no network and takes the app's colours.

`pnpm map:build` makes it in about two minutes; the build date is in its `meta`. Rebuild when you want a fresher map.
It joins three sources, and `MapCredit` names them on the face of every map, which their licences ask for:

- **OpenStreetMap**, from Protomaps' daily build: land, water, woods, buildings, roads and railways.
- **Transport Department** road network: official street names in English and Chinese.
- **Lands Department**: official place names, and every footbridge and subway from the 3D Pedestrian Network.

The government names are English and Traditional Chinese only, so Simplified Chinese shows the Traditional, as stop
names do.

```sql
-- PRAGMA user_version is the schema's version
meta(key, value)
tile(z, x, y, shapes)                               -- zooms 10, 12, 14 and 15; packed lines and areas by MapKind
place(...), street(...), street_line(street_pk, line)   -- names, laid out on screen, never painted into a tile
```

`apps/edge/scripts/build-map.mts` writes it and `MapStore.kt` reads it. The list of kinds is in both, in the same order.

- `Tiles.kt` paints 512 px squares with `MapPaint.kt`, in colours taken from the Material scheme. `MapWords.kt` lays
  out the names, and `TileMap.kt` is the map itself: pan, pinch, fling and double tap. There is no map library.
- A route's line is the Transport Department's survey, matched by `survey_id` and fetched when the route opens;
  failing that a dashed guess that says so, or nothing (`routePathView`).

## One map under every sheet

Home, Stop and Route share one map, which stays put while they come and go. `MainActivity` draws it behind the
navigation, and each screen lays a sheet over it (`Sheet.kt`): full, half, or low with a card left. There are no tabs.

- `Stage.kt` holds the map's camera. A screen says what to look at with `AimMap`; Back returns to the view the rider
  left. Home aims again when the rider reaches another part of town, not at every step.
- Material's `Scaffold` and `Surface` swallow touches, so these screens use `UnderHeader` instead and the map
  beneath still pans.
- Where the window is 600 dp wide or more, an unfolded phone or one on its side, the sheet is a panel to the right of the
  map, under the thumb, with the header over it (`Room.kt`, `LocalRoom`). Search has its keys on the right, and the cover
  of a flip phone does too, with the letters in a row over the digits.
- Home's header is a search bar that grows into the field on the search page. The settings have a button of their own
  beside it, because they do not affect a search.
- Home's map has every stop in Hong Kong as a dot, gathered into numbers where they would touch, and none at all further
  out than a district (`Crowd.kt`). A tap on a dot opens the stop, and on a number moves in on it. The list does not change.
- Home has one row of pills: Near you, Saved, and the rider's hashtags. Near you is `home#nearView`: the next saved bus
  they can still catch, then places by distance, their own lines first. A place never moves because a bus came closer.
  Home asks for times at the saved poles and at the nearest place only.
- A stop's page writes each pole's code on its pin, `ST512` (`MapPin.code`). Citybus and minibus poles have none, nor
  does one KMB pole in eight: those get a plain pin in the company's colour. The pole whose buses are at the top of the
  list is larger on the map.
- The list scrolls at half height, beside its map. Dragging or tapping the handle lifts the sheet.
- A stop's header has the place on one line and its street on the next (`stop-name#splitStopName`), after
  a KMB stop sign (`ic_stop`). That sign means
  a stop wherever there is an icon for one, and a winding line with three stops (`ic_route`) means a route. "Directions"
  opens the way there on foot in the phone's maps app.
- The rider is a blue arrow, over everything else on the map, pointing the way they face, or a dot where the phone cannot
  tell. `MapFoot` draws it.
- Pins that would overlap are spread apart, each with a line to its true spot.
- The star saves a route at a stop; hashtags sort what is saved (ADR-197). Hold a saved route on Home, or its star on the
  route page, to tag it.

## The route page is one drawing

The header says only where the bus goes, as the bus does. So do search results, with a small "from" line only where two
routes have the same number to the same place. A loop has a turning arrow and "via" where it turns back (`loopVia`).

The channel down the list and the line on the map are the same thing, `RouteLine.kt`, laid out two ways. `RouteShape`
cuts the road at the stops, so a place on it is told in stops: 3.5 is halfway from the fourth to the fifth.

- In the list a bus moves down the channel, and takes the stop's shape when it is there.
- On the map it fills the whole stretch between two stops, because that is all we know of where it is. It glides along the
  road only when a reading says it has moved on. In between, a chevron runs ahead of it to show which way it is going.
- At half height, with the map in sight, the list has a slim copy of the map's line in place of the channel.
- A double-decker stands for every bus: the data does not say which are. A minibus has its own drawing.
- A stop's number stands beside the line on the map, on the left of a bus going past, which is the side to wait on. So the
  two directions of a circular route keep apart. A bus at a stop pulls in over its number.
- A favourite wears a star on its stop's number, in the list and on the map, and on its route's chip on a stop's page.

Dragging the sheet down unrolls the line, as far as the finger goes. The map opens on the whole route, then closes in on
the rider's stop. A name too long for the
header slides to its end and back once; a tap shows it again (`Marquee.kt`).

**What floats:** over the map, the header comes apart into pieces and the stop that is picked out sits in a card at the foot. In
the list that card appears only while that stop is off the screen, at the edge it went off.

**One stop is picked out**, at first the one the rider came from. A tap on a stop, in the list or on the map, picks it
instead: its row opens with larger times, the fare, a star and a bell, and the map moves to it. A second tap opens a sheet
with everything for that stop: times, fares, hashtags, and buttons to save, watch and open its page (`StopSheet`).
The stop nearest the rider has a small copy of their arrow on its number in the list (`nearestStop`).

The fare opens a sheet with the price from the picked stop in large type, then one row per price along the route.
Frequency and hours share one pill, which opens the timetable: the interval now, or else when it next sets off, then first
bus to last on one line. Today keeps the colour of the hours under way while another day is read. A public holiday runs
to the Sunday timetable. Both are `route-detail#routeFactSheet`.

## Colours

Material 3 throughout. The rider picks the colours in Settings: their wallpaper's (the default from Android 12), or one
of ours. Ours are grown from the `color.seed` tokens by Material's "vibrant" recipe, and violet is the default on
Android 11. Light or dark follows the phone unless they choose.
Operators' colours stay fixed. Times say how near they are by colour and weight, and the word "Due".

## The app module

One `Activity`; a `ViewModel` per screen in `ViewModels.kt`; live polling in `Live.kt`; location, compass and connectivity in
`Device.kt`; favourites and the look in DataStore (`FavouriteStore.kt`, `Look.kt`); screens under `ui/`. Android 11 is the minimum, because
Android 10 does not trust the root certificate KMB's API uses.

```bash
pnpm dataset:sqlite                              # refresh the bundled data
pnpm map:build                                   # and the bundled map
cd apps/android && ./gradlew :app:assembleRelease   # → app/build/outputs/apk/release/app-release.apk
adb install -r app/build/outputs/apk/release/app-release.apk
```

The release build is signed with this Mac's debug key. Moving to a real key means uninstalling, which clears favourites.
Run one Gradle build at a time in this directory.

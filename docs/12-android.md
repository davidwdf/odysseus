# 12 — The Android app

Kotlin and Jetpack Compose, in this repo at `apps/android`. First version: **Nearby, Favourites, Search,
Stop detail, Route detail with approximate bus positions, maps, and a watched stop**. It works without any server of ours.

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
      name_en, name_tc, name_sc, lat REAL, lng REAL, bearing_deg REAL NULL, route_count INTEGER)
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
  Bus positions come from `inferBusMarkers` over a **complete** round, never a partial one.
- Citybus calls the far half of a loop "inbound"; our stop lists do not. `eta#citybusBound` settles which row it is.
- A pole that did not answer is reported as failed and keeps its last reading (`retainFailedPoles`). A
  failure is never shown as "no buses".
- ETAs are never counted down between readings (ADR-008).

## A watched stop

"Watch this stop" on the route screen keeps one route at one stop in a notification: a Live Update with a status bar
chip on Android 16 and later, an ordinary ongoing notification before that. `Watch.kt` holds what is watched and
`WatchService.kt` is the foreground service that asks and draws; what it says is the kernel's `watchView`.

- One watch, ended by the rider or 90 minutes after they last opened the app.
- It asks every 30 s, or 60 s with the screen off, holding a wake lock so the time is right when the phone comes out of
  a pocket. One missed round keeps the last times; after 90 s of silence it says it could not ask.

## Maps

`TileMap.kt` draws the Lands Department's tiles itself, with the kernel's Mercator: pan, pinch, fling and double tap,
in about 300 lines and with no map library. Move to MapLibre if we ever want vector tiles or rotation.

- `MapSource` (in `:data`) asks the Lands Department and the Transport Department directly and keeps 60 MB on disk, so a
  map seen once still draws offline. Tiles are fetched only for what is on screen; their terms ask for that, and for the
  logo and credit on the face of every map.
- With no tiles, the route and stops still draw and the map says its background is not loading.
- A route's line is the survey's, matched by `survey_id`; failing that a dashed guess that says so, or nothing
  (`routePathView`). Buses are not drawn on it: we know which stops a bus is between, not where on the road it is.

## The app module

One `Activity`; a `ViewModel` per screen in `ViewModels.kt`; live polling in `Live.kt`; location and connectivity in
`Device.kt`; favourites in DataStore (`FavouriteStore.kt`); screens under `ui/`. Android 11 is the minimum, because
Android 10 does not trust the root certificate KMB's API uses.

```bash
pnpm dataset:sqlite                              # refresh the bundled data
cd apps/android && ./gradlew :app:assembleRelease   # → app/build/outputs/apk/release/app-release.apk
adb install -r app/build/outputs/apk/release/app-release.apk
```

The release build is signed with this Mac's debug key. Moving to a real key means uninstalling, which clears favourites.
Run one Gradle build at a time in this directory.

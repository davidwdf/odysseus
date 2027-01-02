# 11 — Status

*2027-01-02. Keep this under a page: replace, do not append. Older history is in
[`archive/`](./archive/11-status-to-2026-09.md).*

**Web** (`apps/web`): the redesign is merged: one map under a sheet, and one home page in place of Nearby and
Favourites. **Not deployed.** Needs a Cloudflare account on the $5 plan (a dataset publish writes about 20,700 KV keys;
the free plan allows 1,000 a day). A `workers.dev` address is enough, a domain is optional. Steps:
[`docs/10`](./10-scaffold-and-running.md). Publish the dataset together with the Worker.

**Android** (`apps/android`): runs on an emulator with live data. The same shape as the web: Home, Stop and Route are
sheets over one map, with no tabs, and a route's list unrolls onto the map as the sheet comes down. Also Search,
Settings, a FAQ, hashtags on saved routes (ADR-197), and one watched stop as a Live Update. The map is our own and bundled.
Unfolded, or on its side, a phone has the map on the left and the list on the right.
Not yet tried on a phone. See [`docs/12`](./12-android.md).

**Shared:** ids are opaque since ADR-179. The Kotlin kernel passes every corpus row Android uses.

## Next

1. Try Android on a phone at real stops, and fix what that finds.
2. The owner is trying designs on Android: Home by distance, a route header with the destination alone, codes on a stop's
   pins, a stop that opens in the route's list, with a sheet behind a second tap, a search bar for Home's header, and every
   stop on Home's map. What stays goes to the web too.
3. Deploy the web app, when the owner wants it. First check the minibus API's request limit
   ([`docs/07`](./07-backlog.md)).

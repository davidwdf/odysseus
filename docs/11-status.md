# 11 — Status

*2026-12-30. Keep this under a page: replace, do not append. Older history is in
[`archive/`](./archive/11-status-to-2026-09.md).*

**Web** (`apps/web`): complete, eight screens. **Not deployed.** Needs a Cloudflare account on the $5 plan (a dataset
publish writes about 20,700 KV keys; the free plan allows 1,000 a day). A `workers.dev` address is enough, a
domain is optional. Steps: [`docs/10`](./10-scaffold-and-running.md). Publish the dataset together with the Worker.

**Android** (`apps/android`): first version runs on an emulator with live data. Nearby, Favourites, Search, Stop
detail, Route detail with bus positions, and one watched stop as a Live Update. Maps too, though checked only with stand-in
tiles: the Lands Department's server was down that day. No settings yet, and not yet tried on a phone. See
[`docs/12`](./12-android.md).

**Shared:** ids are opaque since ADR-179 (`CONTRACT_VERSION` 3.0.0). The Kotlin kernel passes every corpus row
Android uses.

## Next

1. Try Android on a phone at real stops, and fix what that finds.
2. Look at both Android maps again with the Lands Department's own tiles.
3. Choose the look of the route page: rail, colours, and how the times are laid out. The pill round "Due" goes.
4. Deploy the web app, when the owner wants it. First check the minibus API's request limit
   ([`docs/07`](./07-backlog.md)).

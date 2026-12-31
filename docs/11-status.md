# 11 — Status

*2026-12-31. Keep this under a page: replace, do not append. Older history is in
[`archive/`](./archive/11-status-to-2026-09.md).*

**Web** (`apps/web`): complete, eight screens. **Not deployed.** Needs a Cloudflare account on the $5 plan (a dataset
publish writes about 20,700 KV keys; the free plan allows 1,000 a day). A `workers.dev` address is enough, a
domain is optional. Steps: [`docs/10`](./10-scaffold-and-running.md). Publish the dataset together with the Worker.

**Android** (`apps/android`): first version runs on an emulator with live data. Nearby, Favourites, Search, Stop
detail, Route detail whose list unrolls onto the map with its buses, and one watched stop as a Live Update. The map is
our own and bundled. Settings: light or dark, colours, location, language, clear data. Not yet tried on a phone. See
[`docs/12`](./12-android.md).

**Shared:** ids are opaque since ADR-179 (`CONTRACT_VERSION` 3.0.0). The Kotlin kernel passes every corpus row
Android uses.

**Unmerged:** the web app's redesign (one map under a sheet, a home page without tabs, a time axis) is 39 commits on
`type-weight-and-node-stroke`, never opened as a PR. It conflicts with `main` as Android left it.

## Next

1. Try Android on a phone at real stops, and fix what that finds.
2. Merge the web redesign, then bring its home page to Android: `homeView` and its corpus come with it.
3. Deploy the web app, when the owner wants it. First check the minibus API's request limit
   ([`docs/07`](./07-backlog.md)).

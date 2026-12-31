# CLAUDE.md — read this before doing any work

This is the agent onboarding guide for **NextBus HK**, a fast, mobile-first Hong Kong bus
arrival-times app. Its job is to make sure every agent works the same way and we stay on the
same page. **Read this, then skim [`docs/README.md`](./docs/README.md).**

## What this is
A pnpm + Turborepo monorepo. **`apps/web` is the app** — a Vite + plain-React PWA; a Cloudflare Worker
is the edge data layer. HK bus open-data APIs (keyless) are normalized into one model. The Expo app was
deleted once `apps/web` was complete (ADR-157); **native is still the plan** and still prepared for —
`packages/ports` is the porting checklist and `packages/contract/native/` emits Swift and Kotlin
conformance suites from the same corpora.

The **plan is the source of truth** and lives in [`docs/`](./docs/README.md):
- New here? Read `docs/01` (vision) → `docs/03` (architecture) → `docs/08` (decision log) → `docs/10` (run it).
- Theme/design system: `docs/09`. Data sources: `docs/02`.

## Run it (always the same commands, from the repo root)
```bash
pnpm install            # first time
pnpm dev                # EVERYTHING: edge worker + web app, concurrently (the IDE run command)
pnpm dev:edge           # just the Cloudflare Worker  → http://localhost:8787
pnpm dev:web            # just the app → http://localhost:8082
pnpm dev:dom            # the same thing. Kept as an alias because the docs and ADRs cite it, and a
                        # name in a written record should keep working (ADR-157)
pnpm typecheck          # tsc --noEmit across all packages — MUST pass before commit
pnpm test               # vitest in every package that has tests (apps/edge runs inside workerd with
                        # simulated KV/R2) — and then the whole `pnpm boundaries` chain
pnpm boundaries         # the gate chain: layer rules + each check-*.mjs and its --selftest
pnpm lint               # Biome
pnpm format             # Biome --write
                        # …CI runs typecheck · lint · test · `wrangler deploy --dry-run` ·
                        # `git diff --exit-code` on a CLEAN CHECKOUT (.github/workflows/ci.yml)

pnpm --filter @nextbus/contract openapi:emit   # regenerate packages/contract/openapi.json (ADR-052)
pnpm --filter @nextbus/contract asyncapi:emit  # …and asyncapi.json — the /v1/live frames (ADR-056)
pnpm --filter @nextbus/contract ui:emit        # …and ui/<component>.spec.json — the component specs
                        # (ADR-083); each is validated on emit, and a stale copy is a red build
pnpm --filter @nextbus/contract native:emit    # …and README.md + native/{ios,android} — it prints the
                        # path/schema/corpus COUNTS, so it goes stale on any wire or corpus change too
                        # …all FOUR are committed + gated: `pnpm test` fails if any is stale
pnpm check:adr-index:write   # regenerate docs/08's ADR index — the FIFTH emit-and-gate artefact
                        # (ADR-127). `pnpm boundaries` also fails on a Status outside the three-word
                        # vocabulary, a one-sided supersede/amend claim, or an `ADR-NNN` citation or
                        # `#adr-` anchor anywhere in the repo that resolves to nothing
pnpm map:shot <url> [out.png] ["<js>"]   # drive REAL headless Chrome over CDP and look at the map
                        # (ADR-189). The ONLY harness here that paints one: jsdom has no WebGL and the
                        # extension-driven tab is `hidden`, so neither ever reaches MapLibre's `load`.
                        # Needs `pnpm dev` running. Not part of `pnpm test` and should not be — but run it
                        # whenever a change touches the map, because three shipped defects hid from
                        # everything else, including a licence-credit breach and a layer 0 px tall
pnpm dataset:build      # fetch + normalize + cluster the static dataset → apps/edge/.dataset/<hash>/
pnpm dataset:publish    # …then write the shards to KV/R2 and flip `build:current` (ADR-055)
pnpm dataset:publish --local          # …into the Miniflare state `wrangler dev` uses — exercises the KV path
pnpm --filter @nextbus/web build:web      # vite build + the Workbox service worker → apps/web/dist
                        # …the policy is one declaration, in scripts/pwa/ (ADR-082). It served two apps
                        # until ADR-157 and is still shaped that way, which is the right shape for the
                        # native port to inherit
```
Full guide incl. deploy: [`docs/10`](./docs/10-scaffold-and-running.md).

## Repo map
```
apps/web             Vite + plain React DOM — the renderer that REPLACES the Expo PWA (ADR-075).
                     **Since ADR-189 there is ONE map for the whole app**, mounted in the shell
                     (`src/map/MapSurface.tsx`) and shared by Home, Place detail and Route detail. A screen
                     never renders a map: it declares a `MapIntent` and the layer reconciles, and the
                     overlays are *painters* that render no DOM. `MiniMap` is deleted.
                     **Since ADR-196 the front door is `Home`** — Nearby and Favourites merged into one
                     ranked board (ADR-192) served by `/v1/board` (ADR-194), and the floating tab bar
                     retired because its destinations dissolved into it. `Nearby.tsx` and `Favourites.tsx`
                     are still in the tree and still measured against their published specs, deliberately:
                     a native porter vendors those specs, so retiring one is a contract change rather than
                     a tidy-up. They are reachable by no route. Settings and Search are floating lenses.
                     Since WP6-0 it is a whole shell: react-router over a declared destination set
                     (`src/shell/destinations.ts`), a persisted query cache, a locale override, an
                     appearance store, a service worker and an installable manifest (ADR-082).
                     Since **WP6-7 all EIGHT destinations are real screens** — Nearby, Place detail,
                     Favourites, Search, Route detail, Settings, About the data and the FAQ — each
                     rendered from the identical `packages/core` functions and each measured against
                     its published spec. There is no `Placeholder` any more: `screenFor` is an
                     exhaustive switch, so a destination with no screen is a typecheck failure. It
                     derives nothing, and a gate enforces that (ADR-068/069)
apps/edge            Cloudflare Worker (ETA proxy, /v1/nearby and /v1/board — the same places, the second
                     also carrying each one's COMPLETE line-up, and the one the first is meant to grow into
                     (ADR-194) — /v1/etas/:id and /v1/etas?ids=… — the
                     batch one round of a live subscription is fetched in, ADR-079 — /v1/tiles,
                     /v1/health; reads precomputed dataset shards from KV/R2 — ADR-055; and /v1/live,
                     the ETA socket served by the sharded, hibernating `EtaHub` DO — ADR-056)
packages/contract    Zod schemas = the ONE declaration of every wire shape → OpenAPI 3.1 (ADR-052)
                     + the /v1/live frames → AsyncAPI 3.0 (`asyncapi.json`, ADR-056)
                     + `src/ui/` → `ui/<component>.spec.json`, the component specs both renderers are
                     measured against (ADR-083). Emitted, committed, drift-gated like the other two
packages/ui-spec     the component-spec FORMAT (a Zod schema) + the conformance walker. NO NextBus
                     vocabulary — two gates enforce that (`layers.json` gives it `use: []`, and
                     `check-no-domain-vocabulary.mjs` scans for the words an import graph cannot see).
                     The first thing a second app would copy; extracted on demand, not now (ADR-075 d7)
packages/core        canonical types (`z.infer` of contract, `import type` only) · DataSource · ETA helpers
                     · `live.ts` = the live-protocol rules (frame reducer, diff, cadence, shard, socket URL)
                     · `departures.ts` = the time axis on Place detail (ADR-187) — which buses are on it and
                     where each sits, as integer per-mille of the axis height, elastic and self-disclosing
                     · `map-intent.ts` = what a screen asks of the SHARED map (ADR-189) — a frame, a point,
                     or `hold`. Screens never render a map; `apps/web/src/map/MapSurface.tsx` mounts one for
                     the whole app and reconciles whatever the topmost route declares
packages/data-normalize  KMB + Citybus adapters (upstream → canonical)
packages/api-client  EdgeClient (the v1 DataSource) · `watch()` = the live frame protocol over a
                     pluggable transport in `src/live/` (poll emulator = the DEFAULT · memory fake ·
                     WebSocket) · `src/endpoint.ts` = the ONE declaration of where the API is
                     (`DEFAULT_API_URL`), with the socket URL derived from it · the location controller
packages/ports       the 7 type-only platform interfaces — `KeyValueStore` · `LocationProvider` ·
                     `LocaleProvider` · `LinkOpener` · `Clock` · `TileSource` · `LiveTransport` (new
                     in Wave 5). `ls packages/ports/src` IS the iOS/Android porting checklist
                     (ADR-051); the package imports nothing and emits no JS
packages/i18n        en / zh-Hant / zh-Hans UI strings
packages/ui          NativeWind preset + themes + tokens
packages/tsconfig    shared TS configs
scripts/pwa          the Workbox caching policy + the assertions over the emitted `sw.js` — ONE
                     declaration, read by both apps' `build:web` (ADR-082). It is ADR-058 in data,
                     so a second copy could disagree about what a rider sees with no network.
                     Since ADR-130 it also holds `redirects.mjs`, the **host-side** SPA fallback for a
                     shared deep link, emitted into both `dist/` from the same `NAVIGATE_FALLBACK` the
                     worker uses — the same one-declaration rule, one layer down. A first visit to
                     `/route/…` has no service worker, so `navigateFallback` cannot answer it
```

## Golden rules (don't break these)
1. **Internal packages are source-only** (`main → src/index.ts`); there is **no build step**.
   Metro/esbuild transpile the TS. So `typecheck` is just `tsc --noEmit` per package. Import via
   `@nextbus/*`.
2. **All data goes through the `DataSource` seam** (`@nextbus/core` → `@nextbus/api-client`). UI
   and screens NEVER call upstream HK APIs directly. Swapping the v1 client for the v2 socket
   engine must not touch the UI. See `docs/03`, ADR-004. **Two gates enforce this, not one:**
   `pnpm boundaries` checks the import graph, and `check-view-transport-free` checks the *source*
   for a `fetch(`, a `new WebSocket`, a `ws://` literal or a `/v1/` path in a view — because a URL
   literal imports nothing and the import graph cannot see it (ADR-056).
3. **ETAs are approximations — never fake precision** (ADR-008). No client-side per-second
   countdown. Update the value only when fresh data arrives; use tabular figures; show
   "Arriving/Due" under a minute; indicate staleness. Use the helpers in `@nextbus/core/eta`.
4. **Styling = semantic tokens only** — plain Tailwind 3.4 in `apps/web`, consuming the generated
   `@nextbus/ui/preset`, so a token exists once. Use `bg-bg`, `text-text`, `text-muted`, `text-accent`,
   `bg-positive`, etc. — never raw hex in components; `check-no-raw-colours` enforces it. Themes (incl.
   liveries) are value-swaps in `@nextbus/ui` (`docs/09`, ADR-015). The preset is still shaped for
   NativeWind as well as Tailwind — that was for `apps/mobile` and is now for the native port
   (ADR-157). **Radix/shadcn are web-only and we do NOT use them**: a component that cannot cross to
   native is a component the port has to re-solve.
5. **Bilingual is core.** UI strings live in `@nextbus/i18n` (en / zh-Hant / zh-Hans). All bus
   data names are `I18nText` from the canonical model. Never hard-code English labels. Screens read
   the active locale via **`useLocale()`** (device-detected through `expo-localization` +
   `resolveLocale`, with a manual-override hook) — never hard-code a locale constant in a screen.
   **English prose and user-facing `en` strings use British English (Oxford `-ize` spelling)**
   (ADR-031): write `colour`/`centre`/`grey`/`favourite`/`behaviour`/`licence` (noun); keep the
   `-ize`/`-ization` ending (`normalize`, `optimize`, `memoize`) — that's Oxford British, not US, and
   matches `@nextbus/data-normalize`. **Code is exempt:** identifiers, props, CSS/Tailwind keywords
   (`color`, `text-center`, `bg-gray-*`), upstream API fields, and route/file names keep their existing
   spelling (e.g. the `favorites` store key stays — only its UI *label* is "Favourites").
6. **Pin SDK-aligned dependency versions — don't guess.** Expo packages are version-aligned to the
   SDK (e.g. `expo-router@56.x`). For RN-ecosystem libs, read the versions from
   `expo@<ver>/bundledNativeModules.json` (we did this for the scaffold). Tailwind stays on **3.4**
   (NativeWind), TypeScript on **5.9** for shared packages. `esbuild` is pinned repo-wide via
   `pnpm.overrides` — `.npmrc` sets `node-linker=hoisted`, so two versions fight over the single
   hoisted platform binary and `wrangler dev` dies with *"Host version does not match binary version"*.
7. **Docs are the source of truth and must stay in sync.** A commit that stages code without `docs/`
   changes must either update the relevant doc (and add an ADR in `docs/08` for any new cross-cutting
   decision) or — if truly no doc change is needed — include `[docs-ok]` in the commit message. Don't
   reach for `--no-verify`. **Know what enforces it: CI, per commit** (WP5-8, ADR-078).
   `scripts/precommit-docs-check.mjs` holds the rule once and applies it two ways — as a **Claude Code
   `PreToolUse` hook** over the *index* while you work (`.claude/settings.json`; note this is not a git
   hook, so a `git commit` outside Claude Code is unaffected), and as
   `--range <base>..<head>` over every commit in a pull request, which is the step `ci.yml` runs. A range
   naming no commits **fails**, so it cannot pass vacuously. `[docs-ok]` in the *message* is the only
   bypass CI honours — `--no-verify` skips a hook, not a review — and it is permanent and visible in
   `git log`, so use it with the reason in the body. `pnpm test` runs the gate's `--selftest`; check a
   branch by hand with `pnpm check:docs-freshness` (`origin/main..HEAD`).

## Definition of done (for any change)
- [ ] `pnpm typecheck` passes.
- [ ] `pnpm test` passes.
- [ ] `pnpm lint` clean (or justified).
- [ ] If you changed behaviour, you ran it: worker via `curl`, app via `pnpm dev:web`.
- [ ] Docs updated (or `[docs-ok]`); new decisions recorded as an ADR in `docs/08`.
- [ ] No raw hex / no English-only strings / no direct upstream calls from UI.

## How to verify a change
- **Edge:** `pnpm dev:edge`, then `curl "http://localhost:8787/v1/eta/kmb/<stopId>/<route>/1"` or
  `curl "http://localhost:8787/v1/nearby?lat=22.3193&lng=114.1694"` (or `/v1/board`, which adds each
  place's `lines`). `curl .../v1/health` tells you
  which dataset tier you're on — **`"dataset":"kv"` with `datasetBuildsThisIsolate: 0`** is the
  production invariant (ADR-055); `"inline"` means it's building the 8.3 MB dataset per isolate.
- **The live socket:** `pnpm dev:edge`, then open `/v1/live?targets=<percent-encoded canonical id>` with a
  WebSocket client (Node 22 has a global `WebSocket`). **Percent-encode it** — a place id contains `+`, which
  a query string decodes as a space. Expect `snapshot` → `status{live}` → a `delta` only when something
  changed. Note `wrangler dev` will pick **8788** if 8787 is busy.
- **Tests:** `pnpm --filter @nextbus/edge test` runs inside workerd with simulated KV/R2, so the
  coalescer, the shard read path and the Durable Object's caps are exercised for real, not mocked.
- **App:** `pnpm dev:web` and open `http://localhost:8081`.
- **Types/bundle:** `pnpm typecheck`; `pnpm --filter @nextbus/edge exec wrangler deploy --dry-run`.

## `apps/mobile` is gone (ADR-157) — what that does and does not mean

The Expo app was deleted on 2026-08-27, once `apps/web` was complete and the route work had landed
there alone. Four things follow, and the last is the one that catches people:

- **`apps/web` is the app.** `pnpm dev:web` runs it; `dev:dom` is the same command, kept because the
  docs and the decision log cite it.
- **Native is still the plan.** `packages/ports` is the porting checklist and
  `packages/contract/native/` emits Swift and Kotlin conformance suites from the same corpora. Nothing
  about the seams changed.
- **The gates lost their RN paths but not their rules.** Each restates the standing one in place: *a
  path absent from a policed list is the `from` of no rule at all.* A second renderer must add itself
  to `POLICED` in `check-no-derivation.mjs`, `check-no-raw-colours.mjs` and
  `check-view-transport-free.mjs` **in the same commit as its first screen**.
- **The historical prose stays, and is still true.** Comments and ADRs that say "this trap was found in
  the RN token" or "`apps/mobile` did X" are the record of why the code looks as it does. Do not tidy
  them into the present tense; ADR-127's rule about permanent addresses applies to the reasoning around
  a decision as much as to its number.

## Current status
**The living status/handoff doc is [`docs/11`](./docs/11-status.md) — read it to resume.** Summary:
Nearby, Stop detail, Route detail, Favourites and Search are live across KMB/CTB/GMB. The work plan
is [`docs/proposals/03`](./docs/proposals/03-clean-separation-and-phase2-plan.md); **Wave 0 WP0-1…4
are done** — the static dataset is precomputed daily into KV/R2 and the Worker only reads shards
(ADR-055), the basemap is the Lands Department's behind a `TileSource` seam (ADR-049), the PWA has a
service worker and a persisted query cache (ADR-058), and live ETAs are coalesced per pole at a 30 s
TTL (ADR-057). **Waves 1–5 are done**: the wire contract and the id grammar (ADR-051/052/059/060),
the kernel's domain rules under corpus (ADR-062…066), the native artefacts (ADR-067), the second
renderer (ADR-068/069) and — as of 2026-07-30 — the **live protocol** (ADR-056), and **Wave 6 has
started**: its first row **WP6-0 is done** (ADR-082) — `apps/web` is now a plain-React *shell* (router over
a declared destination set, persisted query cache, locale override, appearance, service worker, manifest)
with **one ported screen**, and the Workbox policy is one declaration serving both PWAs. **WP6-1 is done
too** (ADR-083): the first component spec exists as *data* — `packages/ui-spec` is the format and
`packages/contract/ui/stop-row.spec.json` the instance — and **both renderers drive it with neither component
changed**. Five words (`field`/`message`/`literal`/`each`/`oneOf`), `when` as a truthiness path, no expression
language, and every state declaring what enforces it. **WP6-2 is done too** (ADR-084): Nearby has a **screen
spec** — nine states, eight of them with their own declared projection, both renderers driven through every
one — which needed two more format words: a state that declares *what it shows* (a screen's states are
branches over an async status, not fields of a view model) and a slot that *references another spec* (so "a
list of these cards" is checked, not restated). `apps/web`'s Nearby is now the shipping web Nearby, taps and
all. **WP6-3a is done too** (ADR-085): Place detail's composition — nine decisions that lived in the RN screen
as loose expressions — is one kernel function, `placeDetailView`, with 15 corpus cases, and the words it joins
are **injected** rather than imported (ADR-054). **WP6-3b is next:** the spec, the `apps/web` port, and
extending `check-no-derivation` to `apps/mobile`'s Place detail. **WP6-3b is done too** (ADR-087/088),
which closes WP6-3: Place detail has an 18-state spec (plus `place-row.spec.json`), `apps/web` has a real
Place screen **with its own DOM map**, and `check-no-derivation` moved to `scripts/` and polices the RN
screen too — the ADR-069 asymmetry, closed for this screen. The spec-writing found more than it declared:
**a failed fetch rendered nothing at all on both renderers** (`isLoading` is `isPending && isFetching`, so a
paused retry matched no arm — the skeleton is the fallback arm now), and **two arms of the row's three-way
readout were declared and never projected**, which an injected defect proved by passing. Both suites carry a
coverage control now. Three declared states remain `knownDefect` with owners in `docs/07`. **WP6-4 (Favourites) is done too** (ADR-089/090): `favouritesView`, `favouritePoleIds` and the
versioned favourite-key migration are corpus-pinned in `packages/core`, `apps/web`'s store models **all
five** persisted fields so it shares `nextbus.preferences` without erasing a rider's list, and both bugs
the row was measured on are closed — **by fixing the producer, not the card**. The lesson: *a `mustNot` a
component cannot satisfy is a statement about its producer*; `stop-row.spec.json` is now the first spec
with zero `knownDefect`s. **WP6-5 (Search) is done too** (ADR-091/092): `searchView` owns the seven decisions the screen was
making, the keypad and the result list are **one filtered set** (the invariant that makes a dimmed key
honest), Search has been **walked in a browser for the first time**, and its spec answers the row's
question — *a spec cannot hold an interaction, but it can hold what a rider infers from one*. `apps/web`
has **four ported screens**. **WP6-6 (Route detail) is done** (ADR-093/094/095), and **WP6-7 (Settings ·
About · FAQ) is done too** (ADR-096/097) — which makes `apps/web` **complete: eight screens, zero
placeholders**, and meets WP6-8's precondition. Three things that row found are worth knowing before touching
either renderer: the five canonical states for a screen with **no data source** are answered by putting the
whole screen in `slots` so `shows: []` means *everything*; the conformance walker **sees presence, not
visibility**, so a collapsed `<details>` (or any CSS-hidden node) projects its content and is banned on the
FAQ; and **`react-native-web@0.21` drops `accessibilityState` silently**, which had left six controls on the
shipping Expo PWA announcing no state to a screen reader — all six are `aria-*` now. **WP6-7b's parity audit
is done** and so are the four rows after it: Search keeps its place and the rail stops being measured
(ADR-109/110/111), the route watch landed end to end (ADR-112–121, and **the socket is the default engine
now**), and **WP6-8a — the hardening sweep — closed nine open rider-facing defects plus the ADR hygiene job
(ADR-123–131)**. Four things from that sweep change how you should work here:
**(1) a suite that configures away the environment cannot see an environmental defect** — two 🔴 rows filed
months apart were one parked-query bug that jsdom could not reach, and the same shape hid a `ResizeObserver`
leak and a colour regression; **(2) staleness is a **screen-level sentence**, not a mark on a reading** — a fade (Wave 1) and then a muted
`~` (ADR-123) were both built and withdrawn, because a board has one `dataTimestamp` and a per-figure cue
draws that one fact once per row. `feedNotice` in the kernel decides it and `FeedNotice` says it once per
screen, on all four screens of both renderers (ADR-133, ADR-150); never reach for `opacity.etaStale`, which
is retired in place with a warning in the generated native tokens;
**(3) preferences are merged, not overwritten** (ADR-125) — and that fix caused the data loss it was written
to prevent, twice, both times a *sequencing* error around correct arithmetic, so read the ADR before touching
either store; **(4) an ADR number is a permanent address** (ADR-127) — never renumber, and `pnpm boundaries`
now fails on a one-sided supersede claim or a dangling citation.
**WP0-5 (deploy) is deliberately parked pending the owner's go-ahead**, not blocked. `watch()` is a real
frame protocol whose default engine is a poll emulator and whose other engine is a sharded,
hibernating `EtaHub` Durable Object on `/v1/live`. An adversarial review over that finished diff
confirmed **13 findings and all 13 are fixed on the branch** — read ADR-056 decisions 13–19 before
changing live behaviour. **WP5-4, WP5-5 and WP5-6 are done as of 2026-08-03** (ADR-073/074/076):
`coalesce` no longer takes a `fallback`, so an upstream outage is no longer "no buses" on the arrivals
path — `/v1/etas/:id` answers `{ etas, failed }` (**breaking**, `CONTRACT_VERSION` 2.0.0) and one kernel
rule, `retainFailedPoles`, is what both engines apply to it; a shared corpus
(`packages/core/fixtures/live-rounds.json`) drives those rules through the **real** `EtaHub` over a real
socket as well as through the poll emulator; and the socket is selected by
`EXPO_PUBLIC_LIVE_TRANSPORT` / `VITE_LIVE_TRANSPORT`, **default still `poll`**. **WP5-13 followed**
(ADR-077): `/v1/nearby` and `/v1/stop` carry `failed` too, the two kernel merge helpers now *take* the
failure set so a stale list cannot outlive its round, and a card says *"Live times unavailable"* from
`StopCardView.incomplete` in both renderers. **Wave 5 is now closed — all 15 rows, ADRs 073–081, merged as
PR #21:** WP5-7 added the batch `/v1/etas?ids=…` and made both Nearby renderers live subscribers (ADR-079),
WP5-8 made CI enforce rule 7 **per commit over a PR's range** (ADR-078), WP5-12 tells two poles a metre
apart apart — by side, then by the pole's own name, then *"check the sign"* (ADR-080) — and WP5-14 put
`failed` on the frames, so an outage marker survives a live round and a recovery clears it within one
(ADR-081). **WP0-5 (deploy + custom domain) is not done** and needs a real domain plus
Cloudflare credentials — though CI now runs on every PR. Roadmap/backlog: `docs/06`, `docs/07`.
Cloudflare agent skills are installed — prefer the `cloudflare` / `wrangler` / `durable-objects`
skills for edge work.

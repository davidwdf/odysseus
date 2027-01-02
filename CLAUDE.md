# NextBus HK — agent guide

Hong Kong bus arrival times, fast and honest. pnpm + Turborepo monorepo, plus a Gradle build for Android.
Current state and next steps: [`docs/11`](./docs/11-status.md). Everything else: [`docs/README.md`](./docs/README.md).

| Where | What |
|---|---|
| `apps/web` | The web app: Vite + React PWA |
| `apps/android` | The Android app: Kotlin + Compose. Needs no server ([`docs/12`](./docs/12-android.md)) |
| `apps/edge` | Cloudflare Worker serving the web app |
| `packages/core` | Domain rules, pure TypeScript. `spec/*.json` is the corpus every platform is tested against |
| `packages/contract` | Zod wire schemas → OpenAPI/AsyncAPI, plus the component specs |
| `packages/data-normalize` | Operator feeds → our model |
| `packages/api-client`, `packages/ports` | The web `DataSource`; platform interfaces |
| `packages/ui`, `packages/i18n` | Tokens and strings, generated for web, iOS and Android |

## Commands (repo root)

```bash
pnpm dev                 # edge :8787 + web :8082   (dev:edge / dev:web for one)
pnpm typecheck && pnpm lint && pnpm test            # all must pass; test includes the boundary gates
pnpm dataset:sqlite      # build the Android app's bundled database
pnpm map:build           # and its bundled map
cd apps/android && ./gradlew :kernel:test :data:test :app:assembleDebug
```

Generated and committed; a stale copy fails `pnpm test`. Re-emit after changing the source:
`pnpm --filter @nextbus/contract {openapi,asyncapi,ui,native}:emit`, `--filter @nextbus/ui tokens:emit`,
`--filter @nextbus/i18n strings:emit`, `pnpm check:adr-index:write`.

## Rules

1. **Never fake precision.** ETAs change only when a new reading arrives: no per-second countdown. Say when
   data is stale, once per screen. "We could not ask" is never shown as "no buses".
2. **Screens derive nothing and fetch nothing.** Rules live in the kernel, data comes through the data layer.
   Grep the kernel before writing a rule.
3. **A rule changes in the corpus first**, then in TypeScript and Kotlin.
4. **Ids are opaque.** Read the field; do not split the string ([`docs/12`](./docs/12-android.md)). A green
   minibus route *number* is not an identity: it repeats across regions.
5. **Semantic tokens only**, no raw hex in components. No Radix or shadcn.
6. **Three languages, always** (en, zh-Hant, zh-Hans). UI text comes from `packages/i18n`. English is British
   with `-ize`; code identifiers are exempt. One thing is said one way: `check:wording` holds the words to avoid,
   and a route's destination is always `headsign()`.
7. **Internal packages are source-only**, no build step. `esbuild` is pinned repo-wide on purpose.
8. **Fix a generator, never its output.**

## Writing things down

- **Comments:** only what the code cannot say, in a line or two.
- **ADRs** ([`docs/08`](./docs/08-decision-log.md)): only for choices that are expensive to reverse, such as a
  wire shape, an identity scheme, stored rider data or a platform. Half a page at most. Numbers are permanent.
- **Docs:** fix a doc your change makes wrong. Nothing checks this for you.
- **Status:** `docs/11` stays under a page. Replace it, do not append.
- Existing long ADRs and comments are history. Do not read them all, and do not imitate them.

## Before you call it done

Checks above pass, and you ran what you changed: the Worker with `curl`, the web app in a separate browser
window, Android on an emulator or phone.

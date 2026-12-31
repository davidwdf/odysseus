// The compact on-device search index (ADR-037). See the three rules at the top of `primitives.ts`.

import { z } from 'zod'
import { BoundSchema, GmbRegionSchema, I18nTextSchema, OperatorIdSchema } from './primitives'

/**
 * One searchable route, collapsed to a single record per (operator, route number, direction) —
 * riders search by number, not by the operator's service-type variants. `id` is a *representative*
 * canonical route id to navigate to, so it is not necessarily the variant the rider will board.
 */
export const RouteLiteSchema = z
  .object({
    id: z.string(),
    operator: OperatorIdSchema,
    routeNo: z.string(),
    bound: BoundSchema,
    origin: I18nTextSchema,
    destination: I18nTextSchema,
    region: GmbRegionSchema.optional().describe(
      'GMB only, and **optional even there** — the region the public route number is unique within (ADR-176). Two minibus `1`s are two different routes; this is what tells them apart. Absent for KMB/CTB/LWB, whose numbers are already unique, and absent for a GMB route the committed `route_id` → region table has not met yet, because a route the table does not know must be *untagged*, never wrongly tagged.',
    ),
    sortKey: z
      .string()
      .optional()
      .describe(
        'Byte-comparable ordering key for `routeNo`, zero-padded per numeric run: `10A` → `0010A`, so `9` < `10A` < `11`. Sort by this and every platform agrees; `localeCompare(numeric:true)` has no faithful Swift/Kotlin equivalent (ADR-063). Optional per ADR-052 §5: a client that receives none derives the identical value with `routeSortKey` in `@nextbus/core`.',
      ),
  })
  .meta({ id: 'RouteLite' })

/**
 * One searchable stop or same-kerb place; `id` resolves in `/v1/stop/:id`. Same-kerb groups are
 * pre-merged on the edge so they appear once.
 *
 * Note the coordinates are **flat `lat`/`lng` here**, where `Stop` nests them under `location`.
 * Faithful to what ships today; harmless, but do not assume one shape across the wire (ADR-052).
 */
export const StopLiteSchema = z
  .object({
    id: z.string(),
    name: I18nTextSchema,
    otherNames: z
      .array(I18nTextSchema)
      .optional()
      .describe(
        'What the other poles here are called, where that differs from `name`: "Tai Chung Kiu Road, outside Belair Gardens" at "BELAIR GARDEN". Search looks in these too, after `name`. Absent when there are none.',
      ),
    operators: z
      .array(OperatorIdSchema)
      .describe('Every operator with a pole here, each once, in code-point order.'),
    lat: z.number(),
    lng: z.number(),
  })
  .meta({ id: 'StopLite' })

/** The compact static index shipped to the client for on-device search. */
export const SearchIndexSchema = z
  .object({
    version: z
      .string()
      .describe(
        "Content hash of `routes` + `stops` (SHA-256, first 16 hex). Moves exactly when the index moves, and is also served as the endpoint's strong ETag, so a returning client revalidates with `If-None-Match` and pays a 304 (ADR-063).",
      ),
    routes: z.array(RouteLiteSchema),
    stops: z.array(StopLiteSchema),
  })
  .meta({ id: 'SearchIndex' })

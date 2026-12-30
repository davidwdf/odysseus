// Generated from packages/ui/tokens.json by its scripts/generate-tokens.mjs — do not edit.
// Run `pnpm --filter @nextbus/ui tokens:emit`; `pnpm --filter @nextbus/ui test` fails on a stale
// copy, so drifting from the declaration is a red build, not a silent surprise.
//
// Compiled in place by apps/android.
//
// Assumes Jetpack Compose for `Color`, `Dp` and `TextUnit`.

package hk.nextbus.tokens

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

object NextBusTokens {
    /** The two modes of the single Ink theme (ADR-029). */
    enum class Mode { LIGHT, DARK }

    /** The semantic colours in the light mode (docs/09 §2). */
    object LightColor {
        /** Page background. */
        val bg: Color = Color(0xFFFFFFFF)
        /** A raised surface — cards, sheets, rows. */
        val surface: Color = Color(0xFFF8FAFC)
        /**
         * The second lift. On dark this carries the elevation cue that a shadow carries on
         * light (ADR-035).
         */
        val surface2: Color = Color(0xFFF1F5F9)
        /** Hairline divider and the silhouette a dark-mode surface uses instead of a shadow. */
        val border: Color = Color(0xFFE2E8F0)
        /**
         * The route line — **the same colour the map draws it in**, so the stop list's rail
         * and the line on the map read as one object rather than two views that happen to
         * agree. Aliased to `color.map.route`/`routeInverted` rather than given a value of its
         * own: those exist because MapLibre needs both halves of the pair as literals, and a
         * second declaration here is exactly how the rail and the line would drift apart.
         * Semantic because a DOM rail is styled by Tailwind and cannot reach `MAP_COLOR`.
         */
        val route: Color = Color(0xFF2C3343)
        /**
         * The route line **quietened for the rail** — connective tissue, where `route` is the
         * line itself. A SOLID value, and that is the decision rather than a detail: the rail
         * was drawn as `route` at 45 % opacity, which looks right in isolation and betrays
         * itself wherever two of its shapes overlap — a line under a node's stroke, a chevron
         * over a line — because each overlap composites twice and reads as a darker seam.
         * Alpha cannot express *"this quieter colour"*; it expresses *"less of this colour,
         * wherever it happens to land"*. Chosen to match what that blend rendered as over the
         * sheet's own background, so the appearance is unchanged and only the seams go.
         */
        val routeSoft: Color = Color(0xFF9EA5B4)
        /** Body text. ≥ 4.5:1 against `bg` in both modes. */
        val text: Color = Color(0xFF111827)
        /**
         * Secondary text. Also the tab bar's inactive tint — `text-subtle` was too
         * low-contrast to read on glass (docs/09 §Glass legibility, rule 2).
         */
        val textMuted: Color = Color(0xFF475569)
        /** Tertiary text — timestamps, captions. Never essential information. */
        val textSubtle: Color = Color(0xFF64748B)
        /**
         * The monochrome accent — ink on light, paper on dark. Not a colour: operator identity
         * and ETA status carry meaning, so the accent must not compete with them.
         */
        val accent: Color = Color(0xFF111827)
        /** What sits on top of `accent`. */
        val accentContrast: Color = Color(0xFFFFFFFF)
        /** Fills the pill round a bus that is due. Android only so far. */
        val due: Color = Color(0xFF65558F)
        /** What sits on top of `due`. */
        val dueContrast: Color = Color(0xFFFFFFFF)
        /** The quieter tint round a bus that is nearly due. Android only so far. */
        val soon: Color = Color(0xFFE8DEF8)
        /** What sits on top of `soon`. */
        val soonContrast: Color = Color(0xFF4A4458)
        /** Keyboard/web focus ring. Must stay visible in both modes (docs/09 §8). */
        val focus: Color = Color(0xFF111827)
        /** Arriving / good. Always paired with an icon or label — never colour alone. */
        val positive: Color = Color(0xFF16A34A)
        /** A few minutes away / uncertain. */
        val warning: Color = Color(0xFFD97706)
        /** No service / error. */
        val danger: Color = Color(0xFFDC2626)
    }

    /** The semantic colours in the dark mode (docs/09 §2). */
    object DarkColor {
        /** Page background. */
        val bg: Color = Color(0xFF0D111C)
        /** A raised surface — cards, sheets, rows. */
        val surface: Color = Color(0xFF161B29)
        /**
         * The second lift. On dark this carries the elevation cue that a shadow carries on
         * light (ADR-035).
         */
        val surface2: Color = Color(0xFF202636)
        /** Hairline divider and the silhouette a dark-mode surface uses instead of a shadow. */
        val border: Color = Color(0xFF2C3343)
        /**
         * The route line — **the same colour the map draws it in**, so the stop list's rail
         * and the line on the map read as one object rather than two views that happen to
         * agree. Aliased to `color.map.route`/`routeInverted` rather than given a value of its
         * own: those exist because MapLibre needs both halves of the pair as literals, and a
         * second declaration here is exactly how the rail and the line would drift apart.
         * Semantic because a DOM rail is styled by Tailwind and cannot reach `MAP_COLOR`.
         */
        val route: Color = Color(0xFFE2E8F0)
        /**
         * The route line **quietened for the rail** — connective tissue, where `route` is the
         * line itself. A SOLID value, and that is the decision rather than a detail: the rail
         * was drawn as `route` at 45 % opacity, which looks right in isolation and betrays
         * itself wherever two of its shapes overlap — a line under a node's stroke, a chevron
         * over a line — because each overlap composites twice and reads as a darker seam.
         * Alpha cannot express *"this quieter colour"*; it expresses *"less of this colour,
         * wherever it happens to land"*. Chosen to match what that blend rendered as over the
         * sheet's own background, so the appearance is unchanged and only the seams go.
         */
        val routeSoft: Color = Color(0xFF6B7280)
        /** Body text. ≥ 4.5:1 against `bg` in both modes. */
        val text: Color = Color(0xFFF4F6FA)
        /**
         * Secondary text. Also the tab bar's inactive tint — `text-subtle` was too
         * low-contrast to read on glass (docs/09 §Glass legibility, rule 2).
         */
        val textMuted: Color = Color(0xFF9EA5B4)
        /** Tertiary text — timestamps, captions. Never essential information. */
        val textSubtle: Color = Color(0xFF6B7280)
        /**
         * The monochrome accent — ink on light, paper on dark. Not a colour: operator identity
         * and ETA status carry meaning, so the accent must not compete with them.
         */
        val accent: Color = Color(0xFFE2E8F0)
        /** What sits on top of `accent`. */
        val accentContrast: Color = Color(0xFF0D111C)
        /** Fills the pill round a bus that is due. Android only so far. */
        val due: Color = Color(0xFFCFBDFE)
        /** What sits on top of `due`. */
        val dueContrast: Color = Color(0xFF36275D)
        /** The quieter tint round a bus that is nearly due. Android only so far. */
        val soon: Color = Color(0xFF4A4458)
        /** What sits on top of `soon`. */
        val soonContrast: Color = Color(0xFFE8DEF8)
        /** Keyboard/web focus ring. Must stay visible in both modes (docs/09 §8). */
        val focus: Color = Color(0xFFE2E8F0)
        /** Arriving / good. Always paired with an icon or label — never colour alone. */
        val positive: Color = Color(0xFF22C55E)
        /** A few minutes away / uncertain. */
        val warning: Color = Color(0xFFF59E0B)
        /** No service / error. */
        val danger: Color = Color(0xFFEF4444)
    }

    /**
     * Fixed, theme-independent brand values. Not semantic tokens — they do not invert with the
     * appearance.
     */
    object BrandColor {
        /**
         * The app-icon field colour (apps/mobile/assets/icon.svg), the PWA `theme-color`, and
         * a fixed dark glass tint (`bg-ink/55`). Promoted to a token so the icon, the splash,
         * the browser chrome and any brand chrome stay one family.
         */
        val ink: Color = Color(0xFF111827)
    }

    /**
     * Operator brand accents — used sparingly (a route-number chip, a thin route line), never
     * as a background. Unaffected by the appearance so operator identity is constant (docs/09
     * §7).
     */
    object OperatorColor {
        val kmb: Color = Color(0xFFD7282F)
        val lwb: Color = Color(0xFFE8A33D)
        val ctb: Color = Color(0xFFF6C700)
        val gmb: Color = Color(0xFF00845C)
    }

    /**
     * The contrast-safe text colour to sit on each operator accent. The yellow CTB accent
     * always pairs with dark text, never white (docs/09 §2).
     */
    object OperatorTextColor {
        val kmb: Color = Color(0xFFFFFFFF)
        val lwb: Color = Color(0xFFFFFFFF)
        val ctb: Color = Color(0xFF0F172A)
        val gmb: Color = Color(0xFFFFFFFF)
    }

    /**
     * Basemap overlay colours. The tiles are not themed — they are inverted by filter instead
     * (ADR-041/049) — and the filter applies to the TILES ONLY, so anything drawn over the map
     * keeps its true colour. `pin` gets away with one fixed value because rose is
     * mid-luminance and reads either way. A route LINE does not: dark enough to read on paper
     * is invisible on the inverted map, which is why the route entries below come in pairs
     * (ADR-154, `docs/proposals/06 §8c`).
     */
    object MapColor {
        /**
         * Last-resort pin fill for a stop with no known operator. A lone stop is coloured by
         * its operator and each pole of a multi-pole place by its own, so this rose is only
         * the fallback.
         */
        val pin: Color = Color(0xFFE11D48)
        /** The ring that separates a pin from the tiles underneath it. */
        val pinBorder: Color = Color(0xFFFFFFFF)
        /**
         * The route line on the light basemap. Neutral rather than the operator accent: the
         * line answers “where does it go”, and the header badge already answers “who runs it”.
         * CTB’s accent is the same yellow LandsD uses for major roads, so colouring the line
         * by operator makes one operator’s routes disappear.
         */
        val route: Color = Color(0xFF2C3343)
        /**
         * The same line on the inverted (dark) basemap. Its pair, not a tint: the tile filter
         * does not touch the overlay, so without this the line would stay dark on a dark map.
         */
        val routeInverted: Color = Color(0xFFE2E8F0)
        /**
         * The halo that separates the route line from the tiles under it — the thing that
         * makes the line legible over dense cartography rather than the line’s own colour.
         */
        val routeCasing: Color = Color(0xFFFFFFFF)
        /**
         * The casing’s dark-map pair. White separates a line from paper and from nothing at
         * all on an inverted map.
         */
        val routeCasingInverted: Color = Color(0xFF0D111C)
        /**
         * The rider’s own position on a map — the dot, and the dart when a heading is known. A
         * colour of its own, and deliberately NOT the route line’s: the two answer different
         * questions (“where does this go” against “where am I”), and a rider scanning a busy
         * map for themselves finds one colour faster than one shape. Blue because every map a
         * rider has used marks them blue, and a convention that strong is not worth spending
         * novelty on.
         */
        val rider: Color = Color(0xFF2F7DF6)
        /**
         * The ring around the rider’s mark, separating it from whatever is beneath it — the
         * same job `pinBorder` does for a stop pin, and today the same value. A separate entry
         * because the two would diverge the moment either mark is restyled, and sharing one
         * would make that a surprise.
         */
        val riderHalo: Color = Color(0xFFFFFFFF)
        /**
         * The circle of uncertainty around the rider’s mark. The same hue as the mark itself,
         * drawn at low opacity by the renderer — opacity is not a colour — so it reads as that
         * mark’s own uncertainty rather than as a second thing on the map.
         */
        val riderAccuracy: Color = Color(0xFF2F7DF6)
    }

    /**
     * Corner radii (docs/09 §4). Cards `md`/`lg`; bottom sheets `sheet`; chips and pills
     * `full`.
     */
    object Radius {
        val sm: Dp = 6.dp
        val md: Dp = 10.dp
        val lg: Dp = 14.dp
        val xl: Dp = 20.dp
        val full: Dp = 9999.dp
        /**
         * The floating tab bar's rounded-pill corner (ADR-027). Off the sm–xl scale on
         * purpose: the bar is a pill, and its radius tracks its 54px height, not the card
         * scale.
         */
        val pill: Dp = 24.dp
        /**
         * The bottom sheet's top corners. Slightly softer than `xl` because the sheet spans
         * the full width, where 20px reads tight.
         */
        val sheet: Dp = 26.dp
    }

    /**
     * The 4px spacing scale (docs/09 §4). These are the same values Tailwind ships as its
     * default rem-based scale — declared here so the native platforms, which have no Tailwind,
     * read them from the same place. The emitted preset publishes them in rem so the web build
     * keeps honouring the browser's font size. Touch targets stay ≥ 44×44px and adjacent
     * tappables ≥ 8px apart, which is a rule, not a token.
     */
    object Spacing {
        val s1: Dp = 4.dp
        val s2: Dp = 8.dp
        val s3: Dp = 12.dp
        val s4: Dp = 16.dp
        val s5: Dp = 20.dp
        val s6: Dp = 24.dp
        val s8: Dp = 32.dp
        val s10: Dp = 40.dp
        val s12: Dp = 48.dp
    }

    /**
     * Animation durations (docs/09 §5). Micro-interactions stay in the 150–300ms band; all of
     * them collapse to an instant swap under reduced motion. Emitted in milliseconds, the unit
     * Compose `tween` takes.
     */
    object Motion {
        const val fast: Int = 120
        const val base: Int = 200
        const val slow: Int = 320
    }

    object Opacity {
        /**
         * RETIRED — do not apply this to anything, and do not replace it with a per-reading
         * marker either. It was the staleness cue: an ETA reading whose board had aged was
         * faded to 45%. Two treatments have now been withdrawn (ADR-123) — this fade, and a
         * muted `~` before the figure — and the reason is the same for both and is worth a
         * porter's time: staleness is a property of the BOARD, not of each figure. `isStale`
         * reads one `dataTimestamp` per board, so a per-figure cue draws one fact once per
         * reading (78 times on one route screen), and a rider can act on "the screen has
         * stopped updating" but not on "this particular number is two minutes old". The cue
         * belongs at screen level, as one line. If you are implementing a third renderer: do
         * not dim the number, do not mark it — say when the screen was last updated.
         * `check-tokens-current` counts tokens; it cannot see that one has no consumer, so
         * this sentence is the mechanism.
         */
        const val etaStale: Float = 0.45f
    }

    /**
     * Inter is loaded as discrete weight cuts (apps/mobile/app/_layout.tsx). RN's `fontFamily`
     * is single-valued, so a weight maps to its exact registered family name rather than to a
     * numeric weight; CJK glyphs fall back to the OS face.
     */
    object FontCut {
        const val regular: String = "Inter_400Regular"
        const val medium: String = "Inter_500Medium"
        const val semibold: String = "Inter_600SemiBold"
        const val bold: String = "Inter_700Bold"
    }

    /**
     * The stack appended after every cut on web, so CJK and the no-webfont case land on a
     * sensible face. Declared once: the generator composes each cut with it, which is why the
     * tail is not written out four times in the preset. On native `fontFamily` is
     * single-valued and the OS handles CJK fallback, so only the cut is used (ADR-019 — v1
     * bundles no CJK webfont).
     */
    val fontFallback: List<String> = listOf("Noto Sans HK", "Noto Sans SC", "PingFang HK", "system-ui", "sans-serif")

    /**
     * The named type scale (docs/09 §3), mobile-first on a 16px base. Components reference a
     * role, never a raw size, so type stays consistent across every screen; `<Text variant>`
     * is the canonical consumer.
     */
    object TypeScale {
        data class Style(val size: TextUnit, val lineHeight: TextUnit, val cut: String)
        /** The hero ETA numeral. */
        val display = Style(40.sp, 44.sp, "bold")
        /** Screen titles. */
        val h1 = Style(28.sp, 34.sp, "bold")
        /** Section headers. */
        val h2 = Style(22.sp, 28.sp, "semibold")
        /** Card titles and route numbers. */
        val h3 = Style(18.sp, 24.sp, "semibold")
        /** The default, and the minimum size on mobile. */
        val body = Style(16.sp, 24.sp, "regular")
        /** Secondary labels. */
        val label = Style(14.sp, 20.sp, "medium")
        /** Timestamps only — never essential information. */
        val caption = Style(12.sp, 16.sp, "regular")
    }

    /**
     * Elevation recipes (docs/09 §4): `e0` none · `e1` cards · `e2` sticky headers · `e3`
     * sheet/FAB/floating tab bar. Platform-neutral at source — a shadow geometry plus, where
     * the platform wants one instead, Android's Material dp. `blur` carries CSS semantics (a
     * 2σ blur radius), because that is what the DTCG shadow type means; the iOS recipe halves
     * it to get `shadowRadius`, which is σ. Consumers never read a level directly:
     * `elevationStyle(level, Platform.OS)` picks the recipe. On dark, prefer `surface-2` +
     * `border` over any of these — a drop shadow has almost no contrast budget on a near-black
     * field (ADR-035).
     */
    object Elevation {
        data class Shadow(
            val color: Color,
            val opacity: Float,
            /** The CSS blur radius. Compose draws from `dp`; this is for a painter. */
            val blur: Dp,
            val offsetX: Dp,
            val offsetY: Dp,
            /** Material step; null when the platform draws the geometry instead. */
            val dp: Dp?,
        )
        /** Flat on the surface. Every platform recipe collapses to an empty style. */
        val e0 = Shadow(Color(0xFF000000), 0f, 0.dp, 0.dp, 0.dp, 0.dp)
        /** A resting card. */
        val e1 = Shadow(Color(0xFF0F172A), 0.06f, 12.dp, 0.dp, 2.dp, 1.dp)
        /** A sticky header. */
        val e2 = Shadow(Color(0xFF0F172A), 0.1f, 24.dp, 0.dp, 4.dp, 3.dp)
        /** A sheet, a FAB, or the floating tab bar. */
        val e3 = Shadow(Color(0xFF0F172A), 0.16f, 40.dp, 0.dp, 8.dp, 6.dp)
        /**
         * A map pin at rest, lifted off the tiles. Declares no `androidDp` on purpose: a pin
         * is a small overlay on a map, not a Material surface, so Android draws the same
         * shadow geometry as iOS rather than a dp step.
         */
        val pin = Shadow(Color(0xFF000000), 0.35f, 4.dp, 0.dp, 1.dp, null)
        /** The selected map pin — a little more lift so it reads above its neighbours. */
        val pinActive = Shadow(Color(0xFF000000), 0.45f, 6.dp, 0.dp, 2.dp, null)
    }

    /**
     * The cast shadow under floating glass — deliberately NOT an `elevation` level, because
     * glass is a separate elevation channel whose primary depth cue is the refracted backdrop
     * (ADR-035, docs/09 §Glass legibility rule 7). Two stops: a tight contact shadow plus a
     * soft ambient one. Light mode only; on dark a drop shadow is haze, not depth. Web only —
     * native glass lifts via its container's `e3`.
     */
    object GlassShadow {
        val contact = Elevation.Shadow(Color(0xFF0F172A), 0.1f, 3.dp, 0.dp, 1.dp, null)
        val ambient = Elevation.Shadow(Color(0xFF0F172A), 0.13f, 22.dp, 0.dp, 8.dp, null)
    }
}

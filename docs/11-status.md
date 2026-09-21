# 11 — Status & Where to Continue

> **Living handoff doc — update it at the end of each working session.**

## 🟢 Snapshot 2026-09-21 (latest) — One map for the whole app, and five defects nobody could see

> **Shipped:** ADR-188, ADR-189 — `proposals/07`'s **H-7b**, its last open row, at the owner's direction.
> **Every row of that proposal is now closed.**
>
> ### What a rider sees now
>
> **One map, mounted once in the shell, shared by Home, Place detail and Route detail.** Navigating no
> longer tears a map down and builds another: the GL context, the worker and the tile cache are paid for
> once, and Home → Place → Route is one camera moving. Place detail joined the other two as a map-backed
> screen — full-bleed map, content in a draggable sheet, the place's name as the sheet's heading — and
> `MiniMap`, the second tile renderer, is **deleted**. A saved route now wears its star on the route badge
> as it does on Home (ADR-188), with the un-save control kept to the *"Your routes here"* zone.
>
> ### The camera is a value, which is what makes the layer safe
>
> Screens never touch the map. Each declares a **`MapIntent`** — a frame, a point, or `hold` — and the
> shell reconciles. It is corpus-pinned in `packages/core` (12 rows) and says nothing about MapLibre, so a
> native port consumes it unchanged. Two of its four rules are facts the *shared* map created: **a frame
> with no extent is a point** (`fitBounds` on a zero-area box zooms to maximum, which is most of Hong Kong
> at one boarding point), and **nothing to frame means don't move** — a default centre was correct
> per-screen and is a rider watching the world leap to Victoria Harbour and back.
>
> ### 🔴 Three defects had shipped, and every harness we had called them green
>
> The **Lands Department credit was missing from Home and Route detail** — a licence obligation (ADR-049)
> that only `MiniMap` had ever drawn. The **map layer computed to nought pixels tall**, because
> `maplibre-gl.css` sets `position: relative` on its container and Tailwind's `fixed` loses on cascade
> order; the map fired `load`, fetched tiles and placed markers while being invisible. And the screens
> **painted an opaque background over it**.
>
> Read that list again and note what it means: **nobody had ever seen the shared map**, and two of the
> three would have been just as invisible on the old per-screen maps. jsdom lays nothing out; the
> extension-driven browser tab is `hidden`, so it never runs a frame and MapLibre never reaches `load`.
> `docs/07` had carried *"nothing exercises a map's markers or its camera"* for months for exactly this
> reason. **`pnpm map:shot <url> [out.png] ["<js>"]`** is the answer — real headless Chrome over CDP with
> SwiftShader — and that row is closed.
>
> ### Two follow-ons, same day (ADR-190)
>
> The owner reported **the map was no longer draggable**, and it was: making the screens background-less
> so the map could show through left them still covering the viewport for *hit-testing*, so every press
> landed on the screen and none reached the canvas. Transparent to the eye is not transparent to a press.
> The map screens are `pointer-events-none` now and their chrome takes its events back. It caught a second
> surface an hour later — the route-stop action sheet, which **looked** exempt: a modal `<dialog>` is
> promoted to the top layer, but the top layer changes painting and stacking, **not inheritance**, so it
> opened perfectly and registered nothing and favouriting a route was unreachable.
>
> Two failures of one rule in a day is a statement about the approach: *"every interactive descendant
> remembers"* is not a rule anyone can follow. So the taxonomy suite now walks **every** control on each
> map screen up to `<main>` and names any that no ancestor has re-enabled, and `pnpm map:shot` grew
> `__press` — because `el.click()` skips hit-testing and fires through `pointer-events: none`, so it would
> have called the dead sheet healthy.
>
> And **Back now restores the camera you left**, keyed on the history entry rather than the URL — §7e's
> last open item, closed. It fixed a second bug on the way in: `moved` was reset per route *pattern*, so
> panning at one place and tapping through to another left the previous rider's claim standing and the new
> place was **never framed at all**.
>
> `pnpm map:shot` grew a `__drag` binding for this: MapLibre ignores untrusted synthetic events, so
> dragging is the one thing a page can ask for and cannot do to itself. CDP's `Input.dispatchMouseEvent`
> is the only way to answer *"can a rider pan the map"* — and that is now the third question this tool has
> answered that nothing else could.
>
> ### Where to continue
>
> `H-8`'s shared-element transition still waits on the route header component. Save affordances are
> deliberately parked at the owner's direction. The camera restore's only harness is a browser
> (`docs/07`) — the pointer half of the same ADR *is* suite-checked, and that asymmetry is on the record.

## 🟢 Snapshot 2026-09-21 — Place detail gets the time axis: three zones, glance → decide → look up

> **Shipped:** ADR-187 — `proposals/07`'s **H-10**, the last rung-4 row, taken on its own after rungs 1–3
> at the owner's direction. Q5 is answered: the time axis is worth drawing, and it lives on Place detail.
>
> ### What a rider sees now
>
> Place detail has **three zones above its grouped list**, and each answers a different question:
> **Leaving soon** — a ten-minute ruler with every bus at its own position, *from any boarding point*;
> **Your routes here** — the rider's saved routes at this place, soonest first; then the kerb groups
> exactly as before. A bus can be in all three and **none of the three is dimmed** — hiding a row because
> it is drawn elsewhere is the silent filter ADR-008 forbids. What stops the axis being a duplicate is the
> **boarding-point code on each token**, which carries the one fact the list below is organised around.
>
> ### The axis is elastic, and it says so — which is how it survives ADR-008
>
> Drawing a bus at a *position* is a continuous claim built from a value we insist is approximate. 780‰ of
> the axis is shared between the instants something is due at, so three buses sixty seconds apart stay
> three legible rows; the other 220‰ stretches with the clock, so a real gap stays a gap. **A band drawn
> more than 1.35× wider than the clock is marked** — dashed and muted, and the axis carries the words
> *"not to scale"* for a screen reader, which can perceive none of the dashes. Positions are integers in
> per-mille so that three languages compare the same bytes.
>
> ### Two things the format taught us, worth knowing before writing the next spec
>
> `when` is a truthiness path and **`oneOf` needs a string**, so a view model that leaves a renderer to
> derive a discriminant makes the corresponding text *undeclarable*. Two facts moved into the kernel for
> that reason alone — `DepartureTick.kind` (the origin reads *Due*, every other mark a numeral) and
> `DepartureAxis.stretched` — and both are better there anyway. This is ADR-083's five words pushing
> decisions into the kernel by construction rather than a limitation being worked around.
>
> ### Found by running it, not by a test
>
> The saved zone shipped its first draft with **no kerb on its rows**, so at a five-kerb interchange
> *"268X · Due"* told a rider a bus was coming and not where to stand. Caught in a browser on real Mong
> Kok data; the badge follows the row now. Also measured there: a busy hour puts **thirteen** buses in the
> window, so the zone is ~570 px tall and reads as a second list rather than a headline. Correct, nothing
> hidden, and filed in `docs/07` with the adaptive-window option rather than decided unilaterally.
>
> ### Where to continue
>
> **H-7b — lift the map to a shell layer — is the last open row of `proposals/07`, and it is unchanged by
> this one.** Place detail still draws `MiniMap`'s grid of `<img>` tiles beside `PlacesMap`'s real map, and
> its header is still `collapsing` rather than `map`. §7e's argument still holds: derive `MapIntent` from
> what **two** screens ask of it, prototype View Transitions against a persistent WebGL canvas first.
> **H-4b** is the other one — Home shows every route around a rider and offers no way to save any of them.

## 🟢 Snapshot 2026-09-21 — Home: Nearby and Favourites are one screen, and the tab bar is gone

> **Shipped:** ADR-169, 177, 179, 181, 183, 185, 186 — eleven commits, `proposals/07` rungs 1–3.
> The owner asked to revamp Nearby/Favourites and to carry Route detail's design language outward. Four
> rounds of mockups settled the design; the build is done to the end of rung 3.
>
> ### What a rider sees now
>
> `/` is **Home**: one board over a full-bleed map, in a three-detent draggable sheet. Three exclusive
> sections — **Catch it · Saved · Around you** — and **one card shape** throughout: a place, the routes
> you saved *there* with their arrivals, then every other route there as a badge with no time on it.
> A floating card says where you are; Settings and Search are floating lenses. **There is no tab bar.**
> `/favorites` redirects. Nearby and Favourites are unreachable but still in the tree with their specs
> and suites intact — a native porter vendors those specs, so retiring one is a contract change rather
> than a tidy-up (ADR-181 decision 1), and that is the next thing to close once a native client has Home.
>
> ### The finding that settled the merge, and it was not aesthetic
>
> Put `nearby.spec.json` and `favourites.spec.json` side by side and **five of their seventeen states are
> an apology the other screen could have answered** — Nearby's four location branches are a permission
> prompt and grey bars while every saved place sits live on the next tab; Favourites' `empty` is an
> onboarding sentence while six stops the rider is standing next to sit on the previous one. **Four of
> those five are the first thing a new rider ever sees.** `home.spec.json` declares **eleven** states, and
> the six that went are exactly those: `noSaved`, `noPosition` and `denied` are *content* states here,
> each drawn over a full board of the other half, and the suite asserts it rather than describing it.
>
> ### The ranking, in one line
>
> > **Saved outranks near. Due-soon outranks far.**
>
> A saved place is never demoted for being distant — the owner's second occasion (*"check when the next
> bus is coming before leaving the office"*) made structural: the distance is *why* they are asking. Two
> corpus rows are deliberate mirrors, because ordering by distance passes one and fails the other.
> **"Catch it"** is `arrival − walk`, **banded and never printed**: both inputs are approximations, so the
> difference would claim a precision neither has. A bus that can no longer be made has no band and does
> **not** enter the section — a rider is never shown a bus they were told they would catch.
>
> ### Four defects this found that would have shipped
>
> 1. 🔴 **A device with no WebGL2 lost the whole screen, not just the map.** `MapView` constructed MapLibre
>    unguarded, and the throw is inside an effect, so React re-throws it and the screen unmounts — no stop
>    list, no arrival times, no back control, none of which need a map. **Latent on Route detail since the
>    map landed**; it surfaced only because Home's suite mounts in jsdom, where there is never a GPU.
>    *The environment the repo tests in was the one environment reproducing a real-world failure.*
> 2. 🔴 **`partialize` had lost its only guard.** The suite that caught a dropped field
>    (`shell-parity.test.ts`) died with `apps/mobile` and was still cited in **eight live comments, in the
>    present tense**. zustand writes that output as the *whole* blob, so removing `favoriteRoutes` would
>    have typechecked, passed 431 tests, and **erased saved lists in the field**. It is a return type now.
> 3. 🔴 **`/v1/board`'s first draft would have published `lines.length > routeCount`** — it de-duplicated
>    on route *id*, where the shard builder counts `operator|route|bound`, so KMB's service-type variants
>    stayed two. A "+N" badge against that shows a negative remainder or hides routes behind a zero.
> 4. 🔴 **`cold` drew the permission prompt *and* a "locating" skeleton**, and `cold`/`denied` claimed
>    *"No scheduled service"* — a statement about Hong Kong made out of our own silence. Both caught by
>    writing `home.spec.json` before the screen.
>
> ### Three lessons worth carrying
>
> · **A citation reads exactly like a gate** (ADR-185). This repo's comments are load-bearing, so a reader
>   meets *"X.test.ts fails if these disagree"* and stops looking — and nothing in the build tells a
>   sentence about a test from the test. The sweep is two shell commands and is filed in `docs/07`.
> · **An invariant over a fixture is only as strong as the fixture's worst case.** `lines.length ===
>   routeCount` passed with the de-duplication mutated away, because no fixture pole shares a line.
>   Mutation is the only way to find that out. (The live endpoint later confirmed it on real Mong Kok
>   data: 18/18, 16/16, 32/32.)
> · **Where the spec format could not express a condition, the kernel changed rather than the claim being
>   weakened** — `homeView` caps the chips so a slot can say *these chips*; and `oneOf` turned out to take
>   a `when`, so the catchability marker is declared precisely instead of in a unit test standing in for
>   a spec.
>
> ### What is open, in the order I would take it
>
> 1. **No way to save a route from Home** (`proposals/07` H-4b) — the largest rider-facing gap left. The
>    app shows a rider every route around them and the only save affordance is the route schematic's
>    sheet. `docs/07` says it wants designing before code, and it is one piece of work with the "better
>    way to favourite from the stop screen" row.
> 2. **Place detail onto the shared map** — which is also where Q5's approved merge goes (timeline ·
>    saved · grouped by kerb) and which still draws a `MiniMap` of `<img>` tiles. It is the **second
>    consumer** `MapIntent` needs before H-7b can be designed rather than guessed.
> 3. **H-7b, the shell map layer** — deliberately not started; see the row's note.
> 4. **Nothing exercises a map's markers or camera on either screen** — jsdom has no WebGL and a driven
>    Chrome tab is `hidden`, so `load` never fires in either. Wants a headless-Chrome-over-CDP harness.
> 5. **The "when do I leave" wording** — the one derived number deliberately kept out of the kernel.
> 6. **Q4 is settled "for now"** (option A, the owner's words) and worth revisiting after use.

## 🔵 Snapshot 2026-09-09 — the type scale's weights finally reach the web

> **Shipped:** [ADR-164](./08-decision-log.md#adr-164--the-type-scales-weights-reach-the-web-and-h3-stops-shouting).
> Asked whether the app's fonts were too heavy, the honest first answer was *we cannot tell from one
> place, because they are not governed from one place.* `tokens.json` has declared a `weight` per type
> step since the design system existed, and it reached the TS module, Swift and Kotlin — but **not
> `preset.js`**, which emitted `[size, lineHeight]`. Not a bug when written: the canonical consumer was
> the RN `<Text>` primitive, which set the Inter cut itself. **ADR-157 deleted that consumer** and
> nothing replaced it. Measured drift: `label` declared medium against **25 uses rendering at 400**,
> `h2` declared semibold against four writing `font-bold`.
>
> `text-h3` now carries its weight, read out of the cut's own name (`Inter_600SemiBold` → `600`) so the
> number is not declared twice. Overrides still win at any class order — **measured in a browser**, not
> assumed, because two unvariant utilities of equal specificity are decided by emission order and this
> repo has been bitten by that before. Eleven hand-applied weights that merely restated their token are
> gone; the nine that differ are kept and are now deliberate.
>
> **The scale now has a stated rule: *size carries hierarchy, weight compensates for size*.** The larger
> the type, the less weight it needs — which is why `label` (14) is medium while `body` (16) is regular,
> the smaller step being the heavier one on purpose. `h3` was rendered at 600, 500 and 400 and looked at
> each time; **400 won**. It sets every stop name in a 25-row list, and above regular the weight had
> stopped being a signal and become texture — the arrival times were competing with the labels above
> them instead of out-ranking them. `display` and `h1` are still 700, which is **above** the rule and is
> recorded as an open question rather than dressed up as an exception. And the rail node's ring thins to 1.5, whose old justification
> (*"to match the rail line"*) expired the day ADR-163 doubled that line. That also fixed the sequence
> number looking thin: it is 12 px regular inside what was a 2 px ring. **"This text looks thin" is
> often a statement about what is next to it.**

## 🔵 Snapshot 2026-09-09 (later) — a quieter colour is a colour, not an opacity

> **Shipped:** [ADR-163](./08-decision-log.md#adr-163--a-quieter-colour-is-a-colour-not-an-opacity-and-the-rails-chevrons-become-the-maps).
> The rail was drawn as `route` at 45 % opacity, and the owner spotted what that does: **the overlapping
> parts of different shapes stand out.** Alpha does not say *"this quieter colour"*, it says *"less of
> this colour, wherever it lands* — so a line under a node's stroke and a chevron over a line each
> composite twice and read as a darker seam. `route-soft` is a **solid** token whose values are what
> that blend rendered as (`grey-400`/`grey-500`, already in the palette, within three units of the
> computed blend). Appearance unchanged; the seams gone. **The rule generalises and is in `docs/09 §1`:
> an opacity is fine on one shape and wrong across a set of overlapping ones.**
>
> The rail's line is **4 px** now (from 2), and that is what made the double chevron work — *a
> see-through notch can only show as much of its glyph as the line is wide*, so on a thin line a double
> chevron is two nicks. Built at 3 px, compared at 4 px, and 4 px won on the comparison. The chevron is
> the map's own double glyph again, **one per gap**, placed at `calc(50% + NODE_CENTRE)` — the exact
> midpoint between adjacent nodes, no measurement, because the distance between two nodes *is* the row's
> height. It is cut out of the line in the **row's own background**, so a focused row's `bg-surface-2`
> follows; that is why the glyph stays a CSS mask rather than an inline `<svg>`.

## 🔵 Snapshot 2026-09-09 — one focus, and a direction flip that had been crashing

> **Shipped:** [ADR-161](./08-decision-log.md#adr-161--the-rail-is-the-route-line-and-the-chevrons-come-with-it)
> and [ADR-162](./08-decision-log.md#adr-162--one-focus-seeded-by-where-you-came-from-and-a-direction-flip-that-had-been-crashing).
> The stop list's rail is drawn in the **route line's own colour** (a `route` semantic token aliased to
> the map's pair, so there is still one declaration) with the map's direction chevrons threaded down it,
> and the node is the map's marker in CSS. Then ADR-162 dims it — hue ties the two views, strength is
> context — and merges the two highlights that could both be lit at once into **one focus**, seeded by
> the stop you arrived from and owned by whatever you tap. The focused **map marker grows to 2.1× and
> prints its sequence number**: a dot says *"this one"*, a number says *"which one"*, and only the number
> answers once the list is scrolled away.
>
> **⚠️ A direction flip was crashing the screen on `main`, and had been since the map shipped.** The
> chevron layer's cleanup ran after `map.remove()` — React unmounts children before a parent's cleanups,
> and the map belongs to `MapView` *inside* `RouteMap` — so `hasImage` reached through a dead `style` and
> threw into react-router's error boundary. Verified as pre-existing by reproducing it on the merge
> commit before claiming it. Guarded on MapLibre's `_removed`.
>
> **The lesson, in its most expensive form.** Testing the new "flip carries your place" behaviour gave a
> flip that landed on **the same stop it started from** — which looked like success and was three faults
> in series: the crash above, a `scrolled` ref that never reset because a flip does not unmount the
> component, and `keepPreviousData` legitimately holding the old direction's stops so the seed measured
> against the list the rider was already looking at. What settled it was **an independent calculation** —
> the nearest inbound stop to those coordinates, computed outside the app: *index 20, 123 m, Hong Keung
> Court*. The app said seq 5. Without a number to disagree with, all three would have shipped.

## 🔵 Snapshot 2026-08-31 (later) — the $2 Scheme does not reach every route

> **Shipped:** [ADR-160](./08-decision-log.md#adr-160--the-2-scheme-does-not-reach-every-route-and-the-fare-block-earns-its-height).
> The owner asked whether the airport bus is covered by the $2 Scheme. It is not — the Transport
> Department excludes *"'A' and 'NA' routes to the airport, racecourse routes, new long-haul services,
> designated tourist-oriented routes and the routes on a pre-booking and group hire basis"* — and we
> were quoting a JoyYou holder `~$6.9` on the **A21**, which costs **$34.6**. Wrong by twenty-eight
> dollars, on the routes where a concession matters most.
>
> `eta#joyYouEligible` (8 corpus cases) decides it, `concessionFigures` **omits** the figure rather than
> estimating one, and the sheet says why. **`E` and `S` routes stay eligible** — the exclusion names the
> letter, not the destination, and E11/E21/E22 are the cheap airport routes an elderly rider actually
> takes. Two corpus cases pin that beside the A21, because *wrongly withholding a concession keeps
> someone off a bus*, which is worse than a surprise at the farebox. **What the rule cannot see is in
> `docs/07`**, not guessed at: four of the five exclusions are unmarked in every open-data feed.
>
> The fare block is two rows now rather than five under a heading: the adult fare rides the times row on
> the right, the estimates share its column edge as icon-and-number with `sr-only` labels, and a
> hairline separates information from actions.
>
> **The lesson to carry:** adding the "Child (3–11)" label put the strings `3` and `11` into the sheet's
> text, and a test asserted an arrival time with `toContain('3')` against the whole `textContent` — **the
> label alone would have satisfied it**, so that test would have gone on passing with every arrival
> deleted. Scoped to a `data-arrivals` hook now, with a second test asserting the hook still matches.
> *Ask what a new string does to an old assertion.*

## 🔵 Snapshot 2026-08-31 — the fare finds its home, the $2 Scheme's label catches up, and the map can be panned

> **Shipped:** [ADR-159](./08-decision-log.md#adr-159--the-fare-block-moves-into-the-stops-sheet-the-2-schemes-label-catches-up-with-the-law-and-one-object-literal-was-holding-the-camera-still),
> which **amends ADR-158's decisions 1–3 away**. The sticky fare-stage header is gone — the owner's
> verdict was that *sticky text reads as a title*, and a price is not one — and the fare is now a block
> in the **stop's own action sheet**: adult · child · JoyYou, under *"From here"*, two lines below the
> stop's name. `route-detail#stopFares` is the kernel export behind it (6 corpus cases). The
> `fare-stages` module written for ADR-158 is deleted.
>
> **Three defects went with it, two of them shipped:**
> 1. **`visibleInset={{…}}` was an object literal**, so `RouteMap`'s framing effect re-ran on every
>    render and snapped the camera back within a frame — **the map could not be panned at all.** Both
>    camera effects now depend on `insetTop`/`insetBottom`, and the framing one is guarded on `moved`.
> 2. **The $2 Scheme's label said "Elderly 65+"**. The age dropped to **60** on 25 Aug 2024, and the
>    note still called it a flat $2 after the 3 Apr 2026 change to *"$2 or 80 per cent off"*. The
>    *arithmetic* was right all along — only the words were stale, which is the worse half.
> 3. The recentre control's hand-drawn glyph, which the owner read as *"the squiggle in the brackets"*.
>
> **Two things to carry forward.** A `fares` kernel module with `joyYouFare` and 9 corpus cases was
> written, driven green, and **deleted** — `eta#estimateElderlyFare` already existed and handled a case
> mine got wrong (it caps the concession at the adult fare, so a $0 interchange leg is not priced at $2).
> *Grep the kernel and the catalogue for the domain word before writing the function.* And custom icons
> are now `createLucideIcon` in **`apps/web/src/icons/`** — same props, same 24-grid, and they satisfy
> the `LucideIcon` type four props already use. **Never inline an `<svg>` in a component.**

## 🔵 Snapshot 2026-08-28 — the fare becomes a stage, and the map says what it can do

> ⚠️ **Decisions 1–3 of this snapshot were withdrawn the next day — see the snapshot above.**

> **Shipped:** the four rider-facing items ADR-156 left open on Route detail
> ([ADR-158](./08-decision-log.md#adr-158--the-fare-becomes-a-stage-header-the-map-gets-two-controls-and-a-tapped-stop-is-told-apart-from-an-arrived-at-one)).
> The fare is no longer printed on all forty rows: `fare-stages#fareStageStarts` (9 corpus cases) says
> where a stage *begins*, and a `position: sticky` **"From here $6.7"** header pins itself over its
> stage — which hands the row's right edge back to the stop's name. The map grew two controls that
> appear only when they have something to do: *show the whole route* once the rider has panned away,
> *my location* once there is a fix. And a **tapped** stop (leading bar, `aria-current="true"`) is now
> told apart from the one the bus **arrived from** (inner dot, `aria-current="location"`) by shape and
> position rather than colour — with the same inner dot drawn on the map marker, which is what ties the
> list to the line.
>
> **Two things worth carrying forward.** The fare-stage flag rides on the *driven view*, not in
> `routeDetailView` — it is a rule about that function's output, so the conformance driver calls the
> kernel over the view exactly as it already does for `feedNotice`. And **a synthetic
> `pointerdown`/`pointermove` does not make MapLibre fire a drag**: two probes reported the recentre
> control missing when the code was right and the gesture was not. Use real
> `Input.dispatchMouseEvent` over CDP for anything gesture-driven.

## 🔵 Snapshot 2026-08-13 — the freshness notice reaches every screen, and `offline` becomes checkable

> **Shipped:** the debt [ADR-133](./08-decision-log.md#adr-133--a-screen-says-once-that-it-has-stopped-being-fed-and-never-a-fourth-sentence)
> booked and [ADR-123](./08-decision-log.md#adr-123--staleness-is-a-board-level-fact-so-a-per-reading-cue-is-the-wrong-unit)
> created — *"three screens still say nothing"* — paid in full, on **both** renderers, plus the enforcement
> that was missing from all four
> ([ADR-150](./08-decision-log.md#adr-150--the-freshness-notice-reaches-all-four-screens-and-offline-stops-being-a-state-nothing-could-see)).
> Nearby, Place detail, Favourites and Route detail each say once, in `text-muted`, that they have stopped
> being fed — and say nothing at all while they are being fed.
>
> **Four things a maintainer should know before touching this:**
>
> · **`offline` was `unenforced` on all four screens for the same stated reason, and the reason was about
>   the gap rather than the design.** Every spec said *"textually identical to `stale`, so asserting it would
>   be asserting `stale` twice."* True — because the screens had no sentence for *why* they had stopped being
>   fed, so a harness could not tell "your network is gone" from "this data is old" **because a rider could
>   not either**. Giving them different words made four states observable; they are projected now, driven by
>   redefining `navigator.onLine`, which both suites can do because both run under jsdom.
> · **Which field is the board's clock is a kernel decision, not a screen's.** `newestNearbyBoard` and
>   `newestPlaceBoard` take the *payload*, because `dataTimestamp` (the operator's clock) and `observedAt`
>   (ours, restamped on every fetch) are one keystroke apart and only one of them can tell you a feed has
>   stopped. Six call sites, one rule, two corpus rows that fail on the swap.
> · **A `stale` fixture must move the clock, not carry an old board.** Route detail's was a corpus case whose
>   *one* row had an old board — chosen when the state was about that row dimming. Since ADR-123 there is
>   nothing per-row to see, so it would have passed while asserting nothing. Both renderers now run the
>   `content` payload past `staleAfterMs` and build the view from the same clock, so the readings age with
>   the fixture instead of diverging from a golden taken at another moment.
> · **`apps/mobile` is wired too, and `online` is `true` on native by design.** ADR-113 keeps the RN app as
>   the reference and *"the specs still bind it"* — a sentence a rider reads is content, so a projected slot
>   binds both renderers. `navigator.onLine` is a web API: real under `react-native-web`, absent on native,
>   where the hook answers `true` — which is exactly what the field means (`false` is evidence, `true` is the
>   absence of it), so a native build reaches the `unreachable` arm instead. A real signal is probably an
>   **eighth port**; `docs/07` carries it.
>
> **Three things it found:**
>
> 🔴 **A corpus case pinned impossible data and nothing could read it.** `placeDetailView`'s
> `a-served-policy-moves-the-imminence-band` had its arrival re-timed to five minutes out and its board left
> at the capture date **two days earlier** — a feed that published on the 27th predicting a bus on the 29th,
> with `stale: true` beside a live reading. Repaired. The eight other 47-hour-old cases are *coherent*
> snapshots (board and arrival both from the 27th) and are left alone — which is why several Place-detail
> states now project *"Last updated 11:59"*: the screen is right, and the date-less clock is ADR-133's
> recorded limitation, now visible in the goldens.
> 🟠 **Route detail's spec forbade what Route detail does.** Its `stale` state still read *"the readings we
> have, dimmed"* and banned *"a whole-screen staleness banner"* — three days after ADR-133 put exactly that
> banner on that screen. Same class as the drift ADR-134's gallery caught, in the file the gallery does not
> surface.
> 🟠 **A fixture had run for nothing since ADR-123.** `apps/mobile`'s Favourites driver kept a clock-shifted
> `stale` fixture while the spec state was `unenforced`, so the walker skipped it every run. *A projected
> state with no fixture is a loud finding; a fixture with no projected state is a silent one*, and the format
> has no guard in that direction.
>
> **The gallery now shows it, at the owner's request** — `/lab/#gallery` has a **Live samples** section:
> `FeedNotice`, `StopRow` and `PlaceRow` drawn several states at a time at a phone's width, each panel a
> corpus golden or the kernel call the screen makes, with the inputs beside it and a suite that renders every
> one. Two things came out of building it: a *"capped"* panel that was pixel-identical to *"content"* (the
> two corpus cases are the same shape — swapped for the urgency bands, which show three tones at once), and
> 🟠 **the lab has no Tailwind of its own** — `tailwind.config.cjs` scans `./src/**`, not `./lab/**`, so any
> class the app does not already use is silently dead on that page. Lab-only geometry is an inline style now;
> putting `lab/` in the content glob would put lab classes in the shipped CSS.
>
> **Walked in a real browser on live KMB data** (Nelson Street Mong Kok, three kerbs): silent while healthy,
> *"You're offline — showing the last times we had"* the moment the platform reports no network, silent again
> when it returns, and *"Last updated HH:MM"* once the local Worker was killed and the boards aged past the
> served 120 s. The `unreachable` arm — our edge down while the rider's cards are still on screen — cannot be
> a spec state (`trouble` is a property of the last *request*, not of any fixture), so it has its own suite,
> `apps/web/test/feed-notice.test.tsx`, watched failing on an injected `trouble: 'none'`.

## 🔵 Snapshot 2026-08-12 (later) — WP6-8b: the live path stops assuming the network behaves

> **Shipped:** nine reliability fixes from an owner-requested review of the socket system, the CTB/GMB
> per-pole fan-out and the coalescing — one ADR
> ([ADR-135](./08-decision-log.md#adr-135--the-live-path-hardened-against-the-networks-own-failure-modes-wp6-8b),
> which **amends ADR-121**: the socket default now degrades to polling, supervised). The family resemblance
> across all nine: *the code assumed the network behaves*, and every assumption fails in an ordinary way
> that jsdom/workerd tests cannot see.
>
> **The four a maintainer should know before touching the live path:**
>
> · **Upstream calls time out now** — `fetchUpstream` (10 s, measured against all three feeds) in every
>   adapter. A wedged connection used to hold a whole `EtaHub` round and its next alarm hostage.
> · **A cold target's connect snapshot is deferred to the first round** (`Session.snapshotPending`), and
>   the client's listener door drops updates at `seq === 0`. An empty connect snapshot was the
>   ADR-073/087 blanking bug from a third direction; both ends now refuse to present "we have not asked
>   yet" as "no buses due".
> · **The socket checks its own liveness** — two quiet keepalive intervals or an unfinished handshake
>   fail the connection — and **a subscription that never delivers falls back to the poll engine after
>   three fruitless connections** (`SOCKET_FALLBACK_AFTER_FAILURES`). No `auto` spelling; the transport
>   never mutates; the swap is whole-subscription, in `EdgeClient`.
> · **The coalescer's scope is one isolate and every Durable Object is its own** — socket and HTTP
>   traffic do **not** share upstream fetches, whatever older comments implied. Cost arguments must not
>   assume cross-context dedup (`eta-cache.ts` now says so at length).
>
> **Follow-up shipped 2026-08-13
> ([ADR-136](./08-decision-log.md#adr-136--the-batch-endpoint-learns-the-route-question-v1etasroute)):**
> the fallback's own slow path is fixed. A polled route watch used to inherit the ~19× un-narrowed
> fan-out ADR-121 measured (10–20 s per chunk of 12, re-measured live); `/v1/etas?route=` now resolves
> the poles and narrows server-side exactly as the socket's object does, so a fallback round is **one
> request, one upstream call per pole, ~0.5 s** — and the `docs/07` row about the poll path's silent
> route loss closes with it, because all three consequences were the un-narrowed question.
>
> Also: wire error messages are capped at 200 chars and the socket attachment stores no messages
> (the 16 KB cap was reachable); overlapping poll rounds are discarded by watermark instead of
> publishing stale data; `LIVE_ROUTE_RETRY_MS` is 33 s, derived from the coalescer window it used to
> retry uselessly inside; the `ttl − age` retry arm is documented as unwired (`docs/07`, Infra).
> Three stale `.env.example` blocks and four stale docblocks that still called `poll` the default are
> corrected.

## 🔵 Snapshot 2026-08-12 — the bus glyphs, and two lessons about measuring

> **Shipped:** two bus glyphs ([ADR-132](./08-decision-log.md#adr-132--the-bus-glyphs-two-vehicles-and-the-three-rules-that-had-never-been-written-down)) —
> a double-decker and a light bus — with **`routeVehicle` in the kernel** deciding which, because a view may
> not select on data or parse an operator out of an id. Plus readout skeletons on Route detail, and the
> withdrawal of both staleness cues (ADR-123).
>
> **Two things worth carrying forward, both about how to check a drawing:**
>
> · 🟠 **Painted ≠ path, and this cost three errors in one sitting.** Every SVG number in this repo is a
>   *path* value; the painted value is path + 2 wherever a shape is stroked — which is everywhere, including
>   the *filled* tyres and sign box, since they carry a `fill` **and** the shared stroke. "The tyre is 2.4
>   wide" was an attribute; the ink is **4.4**. A fill-only variant labelled "same silhouette" matched in one
>   axis and came out a horizontal pill. A token-size comparison was computed without the stroke. The habit
>   that catches all three: **rasterise the glyph and scan the ink, in both axes.** `docs/09` §8 now carries
>   the distinction as a rule.
> · 🟠 **A lab whose defaults drift is worse than no lab.** A proposed value was set as the component
>   *default*, so every glyph on the page silently adopted it — including cells labelled "settled". The owner
>   spotted it before it went anywhere. Studies pass their values explicitly now.
>
> **And one about design process:** the *rejected* options were the valuable output. Headlights, a bumper
> line, a concentric radius rule, Lucide's stroke wheels and a fill-only pill were all drawn and all
> rejected — and two of them taught rules (`the empty lower face is the reason the pair works`; `the stroke
> is the shape, not padding`). Those live in ADR-132 and §8; the **candidates were deleted** from
> `apps/web/lab/`, because a lab full of dead drawings cannot be told apart from one full of live ones.
>
> ⚠️ **Not walked on a live GMB route** — none appeared in today's dataset near the coordinates tried, and
> the corpus's GMB ids predate the current build. The operator switch rests on the kernel corpus.

## 🔵 Snapshot 2026-08-11 — WP6-8a: the hardening sweep, and one fix that had to be fixed twice

> **What this was.** The owner asked *"anything major outstanding?"*, then asked for the whole open
> rider-facing list to be fixed at once, plus the ADR hygiene job, in one PR. **Deploy (WP0-5) was
> explicitly deprioritised** and is now waiting on the owner's go-ahead rather than on a domain.
> **ADRs 123–131.** Nine defects, the third instance of one of them, a ref leak, and a new gate.
>
> **Read these three first if you are picking this up:**
>
> · 🔴 **A fix for a data-loss bug caused the same data loss, and only an adversarial review caught it**
>   ([ADR-125](./08-decision-log.md#adr-125--preferences-are-merged-not-overwritten-and-the-ancestor-moves-with-the-write)).
>   The two-tab preference clobber was fixed with a three-way merge; the merge's read-modify-write was
>   **unserialised**, so the ancestor could advance past the snapshot a concurrent write held and
>   `mergeSavedKeys` read `base \ theirs` as a remote deletion. **Three manifestations, none needing a
>   second tab:** two stars in one task erased the first; a `storage` event in the same task as a star
>   erased the star; an un-star plus a star **resurrected the un-starred key**. The rule that fixes it —
>   *the ancestor moves only with a write, so the adopt path must not advance it* — is the half a plain
>   "serialise the writes" fix does not have. **`docs/07`'s stated fix ("one `storage` listener per
>   store") was also incomplete**: a bfcached tab is frozen and gets no events at all, so the merge has
>   to sit on the write path.
> · 🔴 **Two 🔴 rows filed months apart against different screens were one defect, and there was a third
>   nobody had filed** ([ADR-124](./08-decision-log.md#adr-124--a-parked-query-is-not-an-answer)).
>   TanStack Query **parks** a fetch — `networkMode: 'online'` never invokes the query function offline,
>   and `isLoading` is `isPending && isFetching`, so a parked query is neither loading nor errored. Nearby
>   fell through to its list and printed *"No scheduled service"*: **our own silence rendered as a claim
>   about Hong Kong**, which is ADR-073's rule broken one screen over from where it was written. The
>   `fetchStatus: 'idle'` that hid the Place-detail half for two waves is what a parked query becomes when
>   its last observer detaches (`cancel({revert: true})` **erases the failure count**). **Favourites was
>   the worst instance:** a rider saw *the title and nothing else*, on the one screen whose contents they
>   curated by hand. Fixed with `networkMode: 'always'` and by branching on `isPending`.
> · 🟠 **The most reusable lesson is about suites, not screens.** `place-detail-states.test.tsx` builds its
>   own `QueryClient` with `retry: false` against a visible jsdom document, so **neither pause gate is
>   reachable in it** — which is exactly why the bug report said "the identical rejection lands on `error`
>   in the test". *A suite that configures away the environment cannot see an environmental defect.* The
>   same shape appeared twice more the same day: jsdom has **no `ResizeObserver`**, so every Place-detail
>   suite ran in the one environment where [ADR-131](./08-decision-log.md#adr-131--a-react-19-ref-callback-that-both-registers-and-observes-must-return-one-cleanup)'s
>   registry leak was impossible; and `conformStates` reads **words**, so it cannot see a colour
>   ([ADR-129](./08-decision-log.md#adr-129--two-things-a-conformance-walker-cannot-see-colour-and-geometry)).
>
> **The stale cue is the owner's own design and it is in** ([ADR-123](./08-decision-log.md#adr-123--staleness-is-a-muted--before-the-figure-not-a-fade)).
> A muted `~` before the figure replaces the 45 % fade on all four readouts, because *a fade is a
> comparative cue with nothing to compare against*. **Verified in a real browser on live KMB 1A, not
> just in a replica:** with the clock shifted 6 minutes, all 78 readouts marked and **every figure's
> inset from its own readout box still exactly 12 px** — the no-shift property, measured rather than
> eyeballed. Light mode 7.58:1. Two things it bought: the mark is the first staleness cue a screen-reader
> rider has ever had (the fade announced nothing, in every locale), and **four specs whose `stale` state
> confessed in writing that "opacity is not text, so this harness cannot see it" now enforce it.**
> ⚠️ **Two things still want the owner:** the accessible wording (shipped provisionally as
> *"Approximate — not updated recently"* / 約數 — 未有最新更新; the Chinese needs a native eye more than the
> English) and the 12 px the gutter costs every readout, always.
>
> **The relative-age half of the staleness rule is deliberately NOT in this batch.**
> `stop-row.spec.json`'s `must` still asks for it, and `docs/07`'s *"last updated, and four different
> reasons"* row — the owner's own request from the same morning — is the next real piece of work.
>
> **The ADR log is indexed, not consolidated** ([ADR-127](./08-decision-log.md#adr-127--an-adr-number-is-an-address-so-the-log-is-indexed-rather-than-consolidated)).
> The owner asked whether ADRs get cleaned up; the answer is **no, and never renumber** — there are 2,068
> `ADR-NNN` references *outside* `docs/08`, so a number is a permanent address. Instead: a generated
> index, a three-word status vocabulary, and `check-adr-index.mjs` in the `boundaries` chain. It found
> **16 of the 20 ADR-to-ADR relations were written on one side only** — including exactly the
> ADR-100/ADR-094 case that let *"it is in an ADR"* pass for *"the owner chose it"* during WP6-7b's parity
> audit — plus 11 broken anchors, and it caught its own author's forward references within minutes.
>
> **Two token-value changes are measured and owed to the owner, and neither was made here:**
> `--text-subtle` fails AA for body text in **five of six** pairings (not the one `docs/07` claimed), and
> light-mode `--positive`/`--warning` are short on the 16 px arrival readouts. `search-contrast.test.ts`
> is a deliberate tripwire that goes red if `--text-subtle` is ever raised, so the rule gets retired
> rather than quietly outlived.
>
> **What did NOT get done, on purpose:** WP0-5 (owner's call), the four-sentence "last updated" taxonomy,
> the ADR-113 inventory of what `apps/mobile` does better, and `apps/mobile`'s own `stop/[id].tsx`
> section registry — which has ADR-131's defect and worse, and retires at WP6-8.

> Snapshot: **2026-08-08**, and the top of this doc is now an **owner review of `apps/web`** rather than a
> work-package report — read [ADR-100](./08-decision-log.md#adr-100--the-apps-signature-motion-and-material-are-identity-platform-conventional-detail-is-idiom)
> before touching either renderer.
> **The line moved:** *the app's signature motion and material are **identity**; platform-conventional
> detail is **idiom**.* ADR-075 put motion, material, gesture and shape on the idiom side wholesale and
> ADR-094 sharpened it into *"the web curve is chosen, not inherited"*; every renderer difference that
> followed was justified by pointing at those words — a flat tab bar, no cross-fade, a `<dialog>` for a
> sheet, a stock Lucide bus, no odometer, no collapsing headers. The owner's verdict is that the result is
> not a platform-idiomatic renderer, it is **less of the app**. ADR-100 amends ADR-075's table, ADR-094,
> ADR-095 decision 8 and the `idiom` lists of five specs; ADR-075's thesis is untouched.
> 🟠 **And the process finding matters more than the design one.** WP6-7b's parity audit told its verifiers
> to reclassify a finding as *intended idiom* when the choice was **written down somewhere** — which made
> documentation self-justifying, because most of it was written by the same agent sessions that made the
> choices and was never reviewed by the owner. Re-read against ADR-100, **at least five findings that audit
> refuted or reclassified are real**, three of them independently on the owner's own list. *"It is in an ADR"
> is not "the owner chose it."*
> **Landed so far against the review:**
> · 🔴 **A fare bug on every platform.** `estimateElderlyFare` was `max($2, 20%)` — treating the $2 Scheme as
>   a floor when it is a **cap** — so a $0 bus-bus-interchange section (49X through the Shing Mun Tunnels)
>   estimated **$2.0**, *more than the adult fare beside it*. Now `min(adult, max($2, 20%))`, which is inert
>   above $2 and binding below; three corpus rows, watched failing.
> · **The floating glass tab bar**, value for value with `apps/mobile`: 54 px tall, radius 24, inset 12 on
>   every side, `bg-surface/60` under `blur(13px) saturate(1.8)`, the light-only `ELEVATION.e3` plus both
>   `GLASS_RIM` insets, and the 54 px circular search lens beside it. The Chromium-only SVG refraction is
>   deliberately **not** ported — the frosted fallback is what most riders already see and it needs no
>   raw-colour exemption. Two guards `apps/mobile` never got: no-`backdrop-filter` and
>   `prefers-reduced-transparency` both go opaque.
> · **A 150 ms linear tab cross-fade** — React Navigation's `FadeSpec` exactly. Driven by
>   `document.startViewTransition` directly, because `react-router@7.18.2` only wires View Transitions inside
>   a *data* router and migrating the shell for a motion feature would be the wrong trade; Firefox falls back
>   to today's cut, and `prefers-reduced-motion` turns it off, which the RN version cannot.
> · **The back control is a floating icon-only glass lens fixed to the top**, 48 px, the RN
>   `GLASS_BUTTON_SIZE`. It used to be a labelled pill in flow that **scrolled away**, leaving a rider on a
>   scrolled page no way back in an installed PWA. Its name is an `aria-label` now, so `shell.test.tsx` reads
>   the accessible name rather than the rendered word — the better assertion of the two.
> · **`env(safe-area-inset-top)` is read for the first time.** `index.html` has opted into
>   `viewport-fit=cover` since WP6-0 and nothing on the web side ever compensated at the top; a control fixed
>   there turned that open amber into a blocker.
> **Route detail, first pass (part 3):** the app's own **`BusGlyph` double-decker** replaces Lucide's stock
> `BusFront` — which was never a decision, `docs/09-theme.md` has named the glyph since Wave 1 — and it
> **bobs**, on the RN token's own constants (±0.5 px at 550 ms, a ±6° lean at 2200 ms, a 6 % squash anchored
> at the wheels), with `prefers-reduced-motion` honoured, which the RN token does not do. The **dividers are
> gone** (the rail is the separator; `min-h-16` keeps the rhythm the border was standing in for), the
> **anchored row is lighter** — it had `bg-transparent` and `bg-surface-2` as two equal-specificity
> utilities, so the winner was whichever Tailwind emitted last and it was the transparent one — the
> **direction glyph is `GitCompareArrows`** rather than `Repeat`, which was already the frequency icon on
> the same screen, and the **saved star has its outline back** (two stars, a `--surface` one behind the
> accent one, `z-10` so a passing bus cannot hide a rider's favourite). Measured on KMB 1A: 34 rows, **0
> dividers**, exactly one anchored row at `--surface-2`, two star layers, three animations running at
> 550/550/2200 ms.
> **The collapsing header (part 4), on both screens at once** — which is the point of it: ADR-033 makes
> `CollapsingHeader` one component with two thin wrappers *"so the two screens feel like one family"*, and
> `apps/web` had neither. `shell/CollapsingHeader.tsx` is the DOM twin, with the RN parameters (route
> `expH` 168 / label top 96, place 118 / 86, badge 1.45× centred, collapsed left edge 90). Route detail's
> badge is the `RouteChip`, top-centre, over a from/to card — **origin muted above, destination below, two
> nodes**, because the spec declares them separately and the RN card draws them that way; a first pass used
> the composed `header.label` and turned 14 states red at index 1. Place detail's badge is the pin.
> **Two differences from the RN version, both deliberate and both written down.** It is a **two-state CSS
> transition** where the RN header scrubs against `scrollY` — an observer fires twice per journey where a
> scroll handler runs per frame on the main thread, and CSS transitions honour `prefers-reduced-motion`
> through one query. `animation-timeline: scroll()` is the true-scrub upgrade the day Firefox ships it;
> today it would leave Firefox stuck expanded. And the label **swaps rather than cross-fading**, because a
> cross-fade needs both in the tree and a projection reads text by presence — the FAQ's lesson, one
> component over.
> 🟠 **Two harness facts this row cost.** `IntersectionObserver` does not exist in jsdom, so the component
> guards for it — and the guard is right on its own terms, since an environment without the API should get
> the header expanded rather than no header. It also means **no suite can see the collapse at all**; both
> states were verified in a browser and nowhere else. And the first `rootMargin: '-96px'` collapsed the
> header immediately, because an element at y=0 is already outside a root whose top edge has been pushed
> to 96 — the sentinel sits 96 px down the page now, with default margins.
> **The arrival odometer (part 5), and the owner extended its scope**: the RN app animates its times in
> exactly one place — `EtaTimes` on the route schematic — and `EtaBadge`, which Nearby, Favourites and
> Place detail all draw, has never moved on either renderer. The instruction was that times should behave
> the same way *wherever* they change, so `apps/web` animates both. **A deliberate divergence, recorded as
> one**: `apps/mobile` is not being back-ported, since it retires at WP6-8.
> The numbers are the RN component's — 260 ms, ease-in-out quad, a rise of `0.85em` (its `size * 0.85`
> expressed relatively, so one CSS rule serves the card's `h2` figure and the schematic's `body` one) — and
> so is the rule that **only the changed characters slide**: `"52 min"` → `"51 min"` moves the `2`→`1` and
> leaves the `5` and the ` min` still. `prefers-reduced-motion` is honoured, which the RN odometer does not
> do.
> 🟠 **The load-bearing property is that at rest it is a single text node**, and it is load-bearing for a
> reason specific to this repo: a projection reads text by presence, so a readout that kept both values
> mounted would make every screen carrying an arrival project **two figures for one bus**, permanently, and
> no state suite would catch it — they mount settled and never change a value. `test/slide-number.test.tsx`
> is the only thing standing there, and it earned its place immediately: the first implementation drew a
> third, invisible copy of the wider value as a sizer, and the test read the mid-flight readout as
> `"5112 min"`. An inline grid sizes the box instead, so mid-flight is the irreducible two.
> **The bottom sheet (part 6)** replaces both `<dialog>`s with one draggable container
> ([ADR-103](./08-decision-log.md#adr-103--the-bottom-sheet-keeps-every-property-the-dialog-was-chosen-for)),
> and the thing worth carrying forward is that **it is not a trade**: the container is still a `<dialog>`
> opened with `showModal()`, just reshaped into a full-viewport transparent box with the panel docked to the
> bottom edge, so the focus trap, `Escape` and inertness that ADR-095 decision 8 argued for all survive. The
> backdrop objection is *answered* rather than suppressed — the dim is a real `<button>` sibling, which has
> keyboard activation by construction. `apps/mobile`'s constants port value for value, the 320 px underlap
> included.
> 🔴 **One defect that only a browser could show, and it is a cascade rule worth knowing.** `.sheet-panel`
> runs its entrance with `animation-fill-mode: both`, so the finished animation *keeps* applying
> `transform: none` — and a filled animation **outranks inline style**. The exit wrote `style.transform` and
> computed to the identity matrix: on a scrim tap or `Escape` the panel sat still for 220 ms and blinked out.
> Only drag-to-dismiss animated, because `onPointerDown` already cancelled. One `dropEntrance()` from both
> paths; the test asserts the mechanism, since jsdom runs no animations.
> **The direction swap (part 6 too)** closes the last of Route detail's seven items
> ([ADR-104](./08-decision-log.md#adr-104--a-url-change-is-not-an-excuse-for-no-motion)). The toggle stays a
> **link** — a URL that names a direction is shareable, which was always the right call — and what was wrong
> was treating a `:id` change as a reason for no animation. react-router keeps the screen mounted across it,
> so ADR-046's three moves run unchanged: the old destination rises into the origin slot and shrinks, the old
> origin slides out, the new destination rises in, 380 ms, with the glyph's 460 ms half-turn and the rows'
> 26 ms cascade behind it.
> 🟠 **Two things a browser found that no suite would have.** The cascade flag has to be **read once at
> mount** (`useState(animateIn)`, the RN row's `useSharedValue` + empty-deps effect): adding an animation
> class to a *mounted* element starts it, so the outbound rows blinked out and back in during the tick before
> the inbound ones arrived. And reduced motion is switched off **in JavaScript** here rather than by the
> media query — a swap puts four lines in the tree at once, so `animation: none` would stack them.
> 🔴 **`check-no-derivation` was blind inside every template literal**
> ([ADR-105](./08-decision-log.md#adr-105--check-no-derivation-was-blind-inside-every-template-literal)) —
> `strip` replaced `` `…` `` wholesale, interpolations and all, so any expression inside `${…}` was invisible
> to all six rules. Found by writing one and noticing the allowed-site count had not moved. Fixing it
> surfaced **two** live sites, one of them in the bottom sheet written the same afternoon; both are geometry
> and are allowlisted by name. Fourth in the family of *"a check that quietly stops seeing things and goes on
> printing a success line"*.
> **Place detail's scroll-spy (part 7) closes the review's last item**
> ([ADR-106](./08-decision-log.md#adr-106--the-scroll-spys-line-is-the-maps-own-edge-and-fixed-chrome-outranks-sticky-content)),
> and the tail padding the owner asked for was sitting on top of two defects rather than one.
> 🔴 **Tapping any kerb lit the one above it.** The spy tested `STICKY_TOP + MAP_HEIGHT` (206) while the snap
> point was a hard-coded `scroll-mt-[214px]`, so a section scrolled to by a tap landed *below* the line the
> spy tested. The line is the **card's own measured bottom edge** now — the stronger version of "make the two
> agree", since there is no second expression that can drift and the line travels with the card while it is
> still on its way to dock.
> 🔴 **The map painted over the collapsed header and hid its label.** Both were `z-10` and the card is later
> in the document. There is a stated stacking order now — sticky content 10, fixed chrome 20, the floating
> back button 30 — and the map docks *below* the 60 px band rather than four pixels inside it.
> 🟢 **The tail** is `max(24px, calc(100dvh − snap − lastGroupHeight))`, the RN expression in CSS so `100dvh`
> tracks a mobile URL bar. Without it the last dot is simply unreachable on a short place.
> 🟠 **None of the three was reachable by any suite**: a snap point is not a word, so `conformStates` is blind
> to it (ADR-098's blind spot, one screen over); jsdom lays nothing out; and **jsdom's CSSOM rejects both
> expressions outright**, reporting the *previously set* value — so a test reading `style.paddingBottom`
> would have seen the flat tail on a grouped place and passed a screen with no tail room at all. `tailRoom()`
> is exported so the expression itself can be asserted.
> ⚪ **A harness fact that cost time twice:** a **hidden** tab produces no frames, so it fires no `scroll`
> events, delivers no `IntersectionObserver` callbacks, and freezes CSS transitions mid-flight — screenshots
> of it are stale. Dispatching `new Event('scroll')` and reading rects with transitions suppressed is how
> these numbers were measured.
>
> **The bouncing bus (part 8)** — the owner reported the tokens looking misaligned
> ([ADR-107](./08-decision-log.md#adr-107--a-bounce-has-to-be-centred-on-the-thing-it-bounces-on)), and the
> interesting part is that **everything static measured exact**: every disc centre on its node to 0.0 px in
> both axes, the glyph's ink on the disc centre to 0.03 px, no drift across 50 s of live refetches. The
> defect was in the motion. Sweeping the animation phase by phase through `getScreenCTM()`, the ink centre
> travelled **−0.47 px to +1.00 px**, mean **+0.27 px** — a whole pixel low at every landing and never a
> whole pixel high.
> 🔴 **The squash is not a pure squeeze.** Its origin is `center bottom` of a box 1.25 px *taller* than the
> glyph's ink, so squeezing about that point also translates the glyph down — and it shares the bob's clock,
> in phase, so on the downstroke the two add. Anchoring at the true wheel line does not help: a squash about
> any point below the centre moves the centre down, which is what squash-and-stretch is. The bob carries the
> correction instead (−0.75 → +0.25), which keeps the travel and the squeeze and re-centres the swing:
> **−0.72 → +0.75, mean 0.015 px.** The bob also moved outside the rock, so the translation is no longer
> itself rotated — a ±0.11 px sideways wobble on something that should only move vertically.
> ⚠️ **The lesson is bigger than one glyph: copying the constants verbatim is not reproducing the motion.**
> The two renderers anchor the same squash to boxes of different sizes around glyphs of different sizes, so
> the amplitude transfers and *where the motion is centred* has to be re-derived. That is ADR-093's static
> lesson — a 52 px rail and a 44 px gutter reaching the same answer from different numbers — applied to
> motion for the first time. `apps/mobile` has the same droop and is not being back-ported, per ADR-100.
> ⚪ **The test recomputes the invariant rather than matching strings**: jsdom runs no animations, so it reads
> the glyph's rects and the keyframes, works out the squash's displacement and asserts the swing's midpoint
> is the node. It scores the old code at 0.237 px against the browser's 0.27 px — agreement to 0.03 px.
>
> 🔴 **The buses really were off their nodes, and part 8 fixed the wrong thing first**
> ([ADR-108](./08-decision-log.md#adr-108--the-rail-overlays-re-measure-never-attached-and-a-hidden-tab-hid-it)).
> The owner sent a screenshot of tokens sitting well below their nodes and confirmed `apps/mobile` renders
> the same route correctly. The sub-pixel bounce asymmetry of part 8 was real but was **not** what they were
> seeing.
> The overlay's `ResizeObserver` had two faults, and the second is the one that mattered: it watched only the
> **list container**, so it was blind to a reflow that leaves the list the same height (one stop gains an
> arrivals line as another loses one) — and **it never attached at all**, because its only dependency was the
> stable `measure` and on first mount the query is loading, so `list.current` was `null` and it returned
> early with nothing left to make it run again. After the initial layout-effect measurement, *nothing
> re-measured for the life of the screen*. `stopCount` in the deps is what fixes that; every row is observed
> now, on its `border-box`, which is the shape `apps/mobile` has always had via per-row `onLayout`.
> ⚠️ **The tooling disguised it, and this is the part to remember.** The automation tab is always
> `visibilityState: "hidden"` and a hidden tab produces no frames, so a `ResizeObserver` there never delivers
> a callback — *not even its initial one*. "The observer never fires" and "there is no observer" look
> identical, and the first was assumed. Three browser measurements had reported the tokens perfectly aligned
> because each was taken moments after load, before any reflow. **A test found it**; the browser only
> confirmed it after patching `window.ResizeObserver` and forcing a *client-side* remount so the patch
> survived.
>
> **Search's results list keeps its place (part 11)**
> ([ADR-109](./08-decision-log.md#adr-109--scrollrestoration-restores-the-window-and-the-list-that-loses-its-place-is-not-the-window)) —
> the last open item from the owner's review of Search. ADR-102 restored the query, the mode and the chips
> from the URL and left the *offset* behind, so a rider who scrolled forty routes down, opened one and pressed
> Back landed at the top.
> 🟠 **`docs/07` named the fix and named the wrong one.** It said `<ScrollRestoration>` was *"the obvious fix"*
> now the shell is a data router — but that component restores `window.scrollY`, and Search does not scroll
> the window: it is `h-dvh` with the results in an inner `overflow-y-auto` box, **because that is what pins
> the keypad**. Its document offset is permanently 0, so wiring it would have restored nothing, convincingly —
> green build, no visible change, item ticked. *When a backlog entry names the fix, check the subject before
> the mechanism.*
> 🟢 **`useScrollRestoration` stores the offset against `useLocation().key`** — the history *entry*, not the
> URL — in `sessionStorage`, saved in a layout-effect cleanup (which runs while the element is still attached
> and therefore still has a `scrollTop`) and on `pagehide` for the two exits React never sees. It gets the
> ADR-102 interaction free: a keystroke's `replace: true` mints a new key, so a changed query is an entry that
> is owed nothing and the list is left alone. A restore **waits** for a render in which the element is
> genuinely scrollable and then happens once; a mount that never gets there must not write its own 0 over the
> saved value, which is also what makes it safe under `<StrictMode>`.
> ⚪ **Nine tests, each watched failing on its own injected defect** — including keying on the path instead of
> the entry, and dropping the never-applied guard. jsdom lays nothing out, so the suite declares a layout by
> stubbing two accessors and uses that stub as its control; the router is `createMemoryRouter` and
> `navigate(-1)` is a real POP, because the whole claim rests on react-router handing back the same key.
>
> **The rail stops being measured (part 12)**
> ([ADR-110](./08-decision-log.md#adr-110--the-rails-resting-place-is-css-only-its-travel-is-measured)) —
> the deeper fix ADR-108 pointed at. A bus token is a positioned sibling of its own row now, at `top: 13px`
> on a node and `calc(50% + 13px)` on the segment into the next one, so the registry, the `ResizeObserver`,
> the layout effect and the arithmetic are all deleted. **Measured: a token's centre sits on its node to
> 0.000 px, and a travel lands to 0.000 px.**
> 🟢 **The travel is FLIP**, because a token that changes row is a *different element* and no CSS transition
> survives that. It is still a measurement, and that is the trade: two numbers read at the instant of a move,
> where a wrong answer is half a second of wrong animation, against a standing registry where a wrong answer
> was a bus in the wrong place for the life of the screen.
> 🔴 **A nested token would have polluted every row's accessible name** — a labelled `role="img"` inside a
> `<button>` is folded into that button's name, so *"Nathan Road · 3 min"* becomes *"Nathan Road · 3 min ·
> Bus approaching Nathan Road"*. The projection reads text nodes and token labels in two separate passes, so
> **no suite here could see it**; the token is the row button's sibling under a `relative` wrapper.
> 🔴 **`.row-rise` used `animation-fill-mode: both`**, which leaves a finished row holding a transform matrix
> rather than `none` — a stacking context, which trapped the saved-stop star's `z-10` inside its row. So
> after any direction flip a passing bus painted over a rider's favourite, which is exactly what ADR-042
> forbids. `backwards` fixes it: 34 of 34 rows cascade, 0 left holding a transform.
> ⚠️ **`keepPreviousData` means the URL changes one commit before the buses do**, so the FLIP's reset is keyed
> on the *payload's* route id. Keyed on `:id` it fires too early and the commit that swaps the directions
> then slides the k-th outbound bus into the k-th inbound one's place. Found in a browser: one token animated
> across a 1A flip before, none after.
> ⚪ **The hidden tab was useful for once.** `document.timeline.currentTime` is 0 there, so a travel sits
> frozen at its first keyframe — which is what makes it *inspectable*: the animation read back
> `translateY(−104px)` against a layout delta of exactly −104. What it cannot show is the feel, and nobody
> has yet watched this move.
>
> **A bus enters and leaves the rail (part 13)**
> ([ADR-111](./08-decision-log.md#adr-111--an-ordinal-is-a-slot-not-a-bus-the-rail-gains-an-entrance-and-an-exit)) —
> the owner watched part 12's travel in the lab and reported that a bus starting the route slides all the way
> up from the bottom, and should pop in at the first stop and pop out after the last.
> 🔴 **They were describing a defect older than either renderer.** An ordinal is a **slot** in `view.buses`,
> not a vehicle: when the lead bus reaches the terminus, every bus behind it shifts up one ordinal, so the
> k-th token is a different bus several stops back — and matched by ordinal it travels the length of the
> schematic the wrong way. **Measured at 1120 px on a 17-stop rail**, and the `transition-[top]` overlay did
> the same for two waves.
> 🟢 **A token carries its place along the route as one ordered number**, and tokens are matched by *that*
> under one physical rule: a bus travels forward, give or take the one node an ETA revision can nudge it
> back. What the rule leaves unmatched **is** the pair of events — a bus that entered the rail and one that
> left it — so nothing extra has to detect them.
> 🟢 **Both are a pop**: 320 ms growing in with the only overshoot easing in the app, 220 ms shrinking away
> easing *in* so a departed bus accelerates off a rail it has left. A deliberate divergence — `apps/mobile`
> uses a plain `FadeIn`/`FadeOut` — recorded rather than matched, and not back-ported per ADR-100.
> The exit is drawn on a **stripped clone** in a layer React renders empty, because the element that carried
> the bus is usually still on screen carrying the *next* one.
> ⚪ **The lab has now paid for itself twice**, and both times for the same reason: every assertion and every
> measurement asked whether the motion was *correct*, and none asked whether it fired on the right
> **occasions**.
>
> **Two standing decisions taken 2026-08-09, and the second changes the plan's order:**
> · **The motion lab stays, as a dev page**
>   ([ADR-112](./08-decision-log.md#adr-112--a-dev-page-lives-in-the-app-and-a-gate-keeps-it-out-of-the-app)) —
>   `apps/web/lab/`, served by `pnpm dev:dom` at `/lab/`, typechecked and linted like everything else and kept
>   out of production by three separate assertions rather than by anyone remembering. It has found two defects
>   in two sittings; what it is *for* is not correctness but **occasions** — which events fire a transition —
>   and a green suite that has only ever seen the settled state is exactly what it catches.
> · **`apps/mobile` is not being retired** ([ADR-113](./08-decision-log.md#adr-113--appsmobile-is-not-retired-at-the-end-of-wave-6-it-becomes-the-reference)).
>   **WP6-8 is deferred and WP6-9 is next.** The RN app becomes the *reference*: the owner has UI/UX decisions
>   in it that were never carried to `apps/web` and wants to work through them later, and keeping it also
>   declines the risk `proposals/04` already flags — that between WP6-8 and WP6-9 exactly one renderer is
>   measured against the spec. **The specs still bind it; idiom does not**, so the not-back-ported list
>   (ADR-100, 107, 108, 110, 111) is now the rule rather than an exception argued each time. The inventory it
>   owes — *what the RN app does that the web never got*, which is **not** the question the parity audit asked
>   — is filed in `docs/07`.
>
> **A Citybus route can say why it has no times (2026-08-09)**
> ([ADR-114](./08-decision-log.md#adr-114--eta-null-on-every-stop-meant-three-different-things-and-the-route-view-could-not-say-which)) —
> the oldest 🔴 in `docs/07`, pinned as a `knownDefect` corpus row since WP6-6a and now closed. `eta: null` on
> every stop meant **three** different things — no bus is due anywhere, the round did not answer, or nobody
> was ever going to ask — and a schematic rendered identically for all three.
> 🔴 **The half nobody would have noticed missing is the KMB one.** Citybus and GMB are the visible symptom,
> but KMB's route feed *does* answer and its failure was swallowed by `.catch(() => [])` — so an upstream
> outage read as a quiet route, for every rider in the app.
> 🟢 **`liveArrivals` on the wire, absent when the round answered** (the convention `failed` set), and
> deliberately **not** the `EtaFailure[]` ADR-077 gave `/v1/nearby`: a route is *one* upstream call, so naming
> 34 poles would invent a granularity the fetch does not have. The kernel turns absence into a named arm
> because a spec's `oneOf` discriminant must be total.
> 🟢 **Two spec states, one sentence, no new string.** `noLiveBoard` and `arrivalsUnavailable` both show the
> `etasUnavailable` line `StopRow` already uses — two states because one is worth retrying and the other never
> will be, so giving either its own words later is an edit to one `shows`. `route-detail.spec.json` now has
> **zero** `knownDefect` states and its corpus zero `knownDefect` rows.
> ⚠️ **The plan for this row was wrong twice and is corrected in place**: it prescribed a `CONTRACT_VERSION`
> minor bump, which ADR-052 §5 and three precedents forbid for an additive-optional field, and it prescribed
> the wrong shape. Worth knowing because the `oasdiff` gate that would have caught a bad bump still does not
> exist.
> ⚪ **Left, named, and the owner's call:** those operators' per-pole boards answer fine, so the times are one
> tap away — "Live times unavailable" is true but implies *try later* about something permanent. One catalogue
> key in three locales and one `shows` edit.
>
> **The owner's review list is now clear.** What is left is the items filed in `docs/07`:
> the *document* scroll position that a pushed screen inherits (which genuinely **is**
> `<ScrollRestoration>`'s job, and is left alone because it changes all eight screens at once), and the RN
> `apps/mobile` back-port question — which ADR-100's odometer note answers with *no*, since that renderer
> retires at WP6-8.
>
> Previously — snapshot **2026-08-07**. **WP6-7 is done** — Settings, About the data and the FAQ are ported, and
> **`apps/web` has zero unported destinations**: `Placeholder.tsx` and `ShellPreferences.tsx` are deleted, no
> destination carries an `owner`, and `screenFor` is an exhaustive switch whose default throws, so a
> destination added without a screen is a *typecheck* failure rather than a blank route.
> **WP6-8's stated precondition is met.** Two ADRs:
> [ADR-096](./08-decision-log.md#adr-096--a-screen-with-no-data-still-has-five-states-and-attribution-is-one-of-them),
> [ADR-097](./08-decision-log.md#adr-097--the-conformance-walker-sees-presence-not-visibility--and-an-aria-state-it-cannot-see-is-one-a-rider-may-not-be-getting-either).
> **`proposals/04` calls this row *"mostly chrome and prose"* and *"Cheap; last"*, and the cheap part was
> wrong for a reason about the format rather than the screens.** These are the only surfaces in the app with
> no `DataSource` call, and the spec format requires all five canonical states — which were designed as
> branches over a fetch. The honest answer inverts the `slots`/`shows` split: **the whole screen goes in
> `slots`, so `shows: []` declares *everything***, and a renderer that drew a heading and filled its list in
> an effect diverges at index 0 rather than passing. `route-detail.spec.json` records the trap this inverts —
> there, `shows: []` and "renders nothing at all" are indistinguishable. Here they are opposites. About and
> FAQ therefore project the **whole page in `loading`**, and both drivers mount with **no query client and no
> `DataSource` in scope**, so a fetch added to either screen breaks the harness rather than weakening the
> claim.
> **A preference screen's content is a choice, and the choice is a rule.** 35 decisions across three files,
> every one a private `const`, two of them already duplicated in the shell scaffolding this row deletes. Two
> are traps: a language is selected by the **override** and never by the resolved locale (both hooks are in
> scope four lines apart, either type-checks, and reading the wrong one lights *two* rows for a rider on an
> English device who has never touched the picker), and an appearance is selected by the **raw** preference
> and never by `resolveMode`'s answer (which looks right on every machine whose theme is light). Both are
> corpus rows now.
> 🔴 **And the walker's blind spot arrived from the other side, which found a live accessibility defect on
> the shipping PWA.** ADR-093 found the walker could not see a *graphic*; this row found it **sees text a
> rider cannot** — `createTreeWalker` consults the DOM and never CSS, so a closed `<details>`, a `hidden`
> node and a `display: none` node are all fully visible to it. That rules out `<details>` for the FAQ (the
> collapsed state would project seven answers), and it caught a `›` character diverging from the RN row's
> SVG. The mirror of it is the defect: **`react-native-web@0.21` forwards `aria-*` and drops
> `accessibilityState` entirely**, so six controls — both Settings pickers, the search chips, the search mode
> segment, the save star and the FAQ disclosure — announced **no state at all** to a screen reader on the
> Expo PWA. Found by writing an assertion that expected to check something and found nothing; confirmed by a
> probe; measured before and after in a live browser (0 `aria-pressed` elements, then 7 with exactly 2 lit).
> 🔴 **The prose audit found worse than the row's own acceptance.** `faqOfflineA` understated offline by two
> ADRs and said live times come "straight from the operators" (they go through our Worker, coalesced) — but
> **`faqMergeA` described ADR-022's cross-operator *pair* merge**, a rule ADR-042 replaced and ADR-072 partly
> reversed, so every clause was wrong and its *question* was widened with it. `faqTimingsA` said everything
> is "shown as published" while the app draws concession fares it works out itself and marks with a `~` —
> the one case where the FAQ contradicted an on-screen honesty label. `faqFreshnessA` promised a grey-out
> that is an opacity. `faqMapA` gains one sentence about the schematic rather than a rewrite. `faqCoverageA`
> audits clean and is untouched.
> 🔴 **Attribution turned out to be the biggest thing on the About screen, and three of six sources were
> missing** — each one closing a decision taken, written down and never actioned: the **basemap** (ADR-049
> decision 5 ends *"This extends the ADR-038 sources list"* and it never did), **green minibus** (a shipped
> operator that `faqCoverageA` names, so the app's own coverage answer contradicted its own attribution
> page), and the **consolidated crawl** every route, stop and fare is normalized from (ADR-021's decision,
> ADR-038's follow-up). There are two licence rows now, not one: the basemap ships under different terms and
> a single sentence about "the Government's terms" was standing for both.
> 🟠 **Two gates were found looking at nothing while this row was built, and both are closed.**
> `packages/core/src/favourites.ts` was never added to `vitest.config.ts`'s hand-spelled coverage `include`,
> so the module holding the rule a rider's curated list survives on sat **outside** the 100 % branch
> threshold for a whole wave while the threshold reported green — adding it revealed **eight untested
> branches**, now covered. And `apps/web/tsconfig.json` included `test/**/*.ts` but not `test/**/*.tsx`, so
> **seven conformance suites were invisible to `pnpm typecheck`**; two real type errors surfaced at once.
> **Eleven injections, and two of them taught the usual lesson before they taught anything else:** one was
> semantically equivalent to the code it replaced (so it proved nothing), and one landed in a **doc comment**
> that quoted the line it meant to break. Re-aimed, all bite — the strongest being the `<details>` shape
> (mount every answer, hide with CSS: **7 tests red**) and reverting one `aria-pressed` (2 red).
> **Verified in a browser on both renderers** (2026-08-07): `apps/web` Settings with *Automatic* and *Auto*
> lit, then the whole UI in 繁體中文 with the language list still reading **English · 繁體中文 · 简体中文** —
> the endonym rule on screen; the FAQ collapsed with **zero answers in the DOM**, then two open at once; About
> with six sources and **eight anchors, every one `target="_blank" rel="noopener noreferrer"`**, terms
> resolving to `data.gov.hk/tc/…` under a Chinese UI. And the Expo PWA's About drawing the same six sources.
> Screenshots: `.context/wave6-screenshots/17`–`20`.
> **WP6-7b — the parity audit — is DONE, and both blockers it found were closed the same day.** `apps/web`
> can now create and delete favourites (ADR-098) and renders in Inter (ADR-099), which were the two things
> standing between it and WP6-8. Eight auditors
> walked it screen by screen against the `apps/mobile` it replaces; a refutation pass judged 25 of their
> claims (**9 refuted as noise, 6 reclassified as intended idiom, 10 confirmed**) and 15 were left unverified
> when the run hit its session limit — those were checked by hand instead. The full list with owners is the
> new **"WP6-8 blockers"** section at the top of `docs/07`.
> ✅ **THE BLOCKER IS CLOSED (2026-08-08): `apps/web` can create and delete a favourite.** Both RN
> affordances are ported — the route schematic's **stop action sheet** (a `<dialog>`, the twin of the RN
> `BottomSheet`: *Add/Remove favourite* and *View stop*) and Place detail's **saved-state star**, a sibling of
> the row's button per ADR-024. The toggle writes under the **payload's** route id rather than the URL
> parameter, so its key can never differ from the one `routeDetailView` computed `saved` from. Nine new
> tests, each watched failing on an injected revert; the round trip walked in a browser on live data
> (KMB 1A → 秀安樓 → 加入收藏 → the Favourites tab draws the card → the place shows one `已收藏` star,
> 27 interactive elements, 0 nested). Screenshots `.context/wave6-screenshots/21`–`22`. **One `apps/web`
> blocker remains: Inter.**
> 🔴 **What the blocker was, kept because of what it says about the gates: a rider could not add or remove a
> favourite on `apps/web`. At all.** Four auditors
> found it independently and it was confirmed by hand: `toggleFavoriteRoute` is defined in the web store and
> has **zero callers**. The two affordances that write it — the route schematic's stop action sheet (ADR-032
> made it the app's *only* save affordance) and Place detail's `SaveStar` — were never ported. So the
> Favourites tab renders a curated list perfectly and offers no way to change it, and WP6-8 would strand
> every one. **Nothing caught it**: `favourites.spec.json` describes what a card *shows* and both renderers
> satisfy it completely; the format has no vocabulary for *how the content got there*, and `conformStates`
> asserts text and nesting but never interaction destinations — so `route-detail.spec.json`'s
> non-optional `stopName` interaction going somewhere else is invisible. **This is the strongest argument yet
> for WP6-9: a second renderer catches what a spec cannot.**
> ✅ **The second blocker is closed too: `apps/web` loads Inter** (ADR-099) — one **48 KB** variable woff2,
> latin subset, self-hosted and precached, aliased by four `@font-face` rules whose names are the *preset's*,
> so native satisfies the shared declaration with four static cuts and the web with one file. ADR-019 stands:
> Chinese still renders in the platform face. What let it survive a parity review is the lesson — `index.css`
> justified its system stack with a comment claiming it matched the RN app's, and every clause was wrong.
> **Both `apps/web` blockers are now closed; WP6-8 is unblocked.** Then three ambers: no `env(safe-area-inset-top)` anywhere despite `viewport-fit=cover` (headers under
> the iOS status bar in an installed PWA), a deep link that will 404 on a first visit until the host has an
> SPA fallback (a **WP0-5 precondition**, not a code defect), and Place detail's last kerb which can never be
> highlighted. Plus four `defect-both` items that retiring `apps/mobile` neither causes nor fixes.
> ⚠️ **And the audit corrected WP6-7's own accessibility fix within the day.** Replacing `accessibilityState`
> with `aria-*` was **half right**: RN 0.85 declares fourteen `aria-*` props and **`aria-pressed` is not among
> them**, so on iOS/Android it is dropped exactly the way `accessibilityState` is dropped on the web — *the
> same defect, one platform over, introduced by the fix for it*, and type-checking in both directions. The
> five toggle sites carry **both** props now.
> 🟡 **A process note, second time now:** 48 agents hit the session limit at the verification stage and 15
> claims came back unjudged. `docs/11`'s own advice is to size a workflow from its widest stage; the widest
> stage here was the fan-out over *findings*, whose count is unknown when the run starts. Cap it.
>
> Previously: **the parity audit (WP6-7b), slipped in ahead of WP6-8 by request** — walk `apps/web` screen by
> screen against the `apps/mobile` it replaces and separate **identity gaps** (something a spec covers and
> web misses) from **capability gaps** (a rider can do something on RN they cannot on web) from **intended
> idiom** (ADR-075 makes that free to differ). The `accessibilityState` finding is the template: it was
> invisible to typecheck, lint, every gate and every existing test.
>
> Previously — snapshot **2026-08-05**. **Waves 0–5 and Wave 6's rows WP6-0 … WP6-5 are all merged to `main`**
> (PRs #11–**#24**; `main` is `4ea563f`), which closed Place detail, Favourites and Search in one PR
> ([ADR-087](./08-decision-log.md#adr-087--the-maps-pins-are-content-and-the-dots-label-is-the-headings-own-code),
> [ADR-088](./08-decision-log.md#adr-088--place-details-spec-its-dom-port-and-the-gate-that-finally-reads-both-renderers),
> [ADR-089](./08-decision-log.md#adr-089--a-favourite-is-a-riders-own-data-so-its-migration-is-a-shared-rule-rather-than-a-stores-private-business),
> [ADR-090](./08-decision-log.md#adr-090--a-mustnot-a-component-cannot-satisfy-is-a-statement-about-its-producer),
> [ADR-091](./08-decision-log.md#adr-091--the-keypad-and-the-result-list-are-one-filtered-set-and-a-chip-set-is-the-indexs-answer),
> [ADR-092](./08-decision-log.md#adr-092--a-spec-cannot-hold-an-interaction-but-it-can-hold-what-a-rider-infers-from-one)),
> so `apps/web` has **five ported screens** — Nearby, Place detail, Favourites, Search and (on this branch)
> Route detail — three destinations still naming the work package that ports them, and `apps/mobile`'s Place detail is policed by
> `check-no-derivation` for the first time: the asymmetry ADR-069 recorded, closed for that screen.
> **WP6-6 (Route detail) is done**, on `wp6-6-route-detail`. **Its hoist half came first**
> ([ADR-093](./08-decision-log.md#adr-093--which-node-a-bus-is-at-is-content-where-that-node-is-on-screen-is-geometry)).
> `proposals/04` calls Place detail *"the most domain rules in the app"*; Place detail had **nine** and this
> screen had **sixteen** — which row is the boarding anchor and that a flip drops it, each row's soonest
> upcoming arrival, which inferred buses earn a token, **where each token sits**, the sectional fare span,
> which rows are saved at that pole, both ends of the route, the header's two label strings, each row's
> display name and readouts, first/last, the route distance, the tapped stop's sheet name, which static facts
> exist, whether a reverse exists at all, and what a bus token is *called*. All sixteen are `routeDetailView`
> now, with 20 corpus cases; `RouteMeta`, `RouteHeader` and `EtaTimes` are projections, and `EtaTimes` lost
> its clock and its policy entirely — it had been the **fourth** place the imminence band was written down.
> **The load-bearing decision is the ADR's title: which node a bus is at is content; where that node is on
> screen is geometry.** `RailBus` is `{kind:'node', index}` or `{kind:'segment', from, to}`, so a 52 px RN
> rail and a DOM list that measures itself cannot disagree about the bus and are free to disagree about the
> pixels.
> 🔴 **And the spec format found a defect by being unable to look at something.** A component spec's
> vocabulary is *text* (ADR-083), so the conformance walker cannot see a disc with a bus glyph in it at all.
> The tempting answer is to declare the tokens `unenforced`; the honest one is that a graphic carrying
> information a rider acts on needs an accessible name — which ADR-075 puts on the **identity** side. `BusToken`
> had none: no `accessibilityLabel`, `pointerEvents: 'none'`, and the screen's signature element silently
> invisible to a screen reader. `RailBus.label` is the kernel's now (`busApproaching` / `busAtStop`), and the
> same edit makes the tokens projectable *and* closes the accessibility hole.
> 🔴 **A second live defect, pinned rather than smuggled: a Citybus or GMB route shows no times anywhere and
> does not say why.** `/v1/route/:id` fetches live arrivals for KMB and LWB only, so every row on a CTB or GMB
> route carries `eta: null` for ever and renders exactly what *"no bus is due right now"* renders. ADR-077
> closed this shape for `/v1/nearby` and `/v1/stop`; `apps/edge/src/stop-route.ts` says in a comment that
> route detail's equivalent *"should come from here"* and WP5-13 shipped without it. Corpus row + `docs/07`.
> **Verified in a browser on live Hong Kong data:** KMB 1A opened from Kwun Tong (Yue Man Square) — 34 rows
> with codes and sectional fares, four fact pills, **seven bus tokens each with its own accessible name**, the
> anchored row highlighted, the action sheet titled with the row's own name (one spelling now, where the
> screen had two eleven lines apart), and a direction flip that swaps the header, the facts strip and the
> whole list. Screenshots: `.context/wave6-screenshots/11-rn-route-detail-after-the-hoist.jpg`,
> `12-rn-route-action-sheet-one-stop-name.jpg`.
> **WP6-6b closed it** ([ADR-094](./08-decision-log.md#adr-094--motion-is-idiom-what-the-motion-is-about-is-not)),
> and the answer to the row's own question is the ADR's title: **motion is idiom; what the motion is about is
> not.** A bus token's slide-in, its tween and its idle bob are curve, duration and physics — `apps/web`
> animates only the position change and does not bob at all, which is the acceptance's *"the web curve is
> chosen, not inherited"*. What is identity is **which node** the token is at, and it is projected in eight
> states through the token's accessible name. The same line settled the two the plan asked about by name: the
> collapsing header is idiom in its *behaviour* and identity in its *content*, and the auto-scroll is idiom in
> the strongest sense — the DOM screen sets `scroll-margin-top` and calls `scrollIntoView`, so it owns no
> offset at all where the RN one owns a measured one behind a reveal gate that `docs/07` records as broken.
> **19 states, 17 projected, both renderers green**, 23 tests each. `apps/web` now has **five ported screens**
> and `/route/:id` was the **last id-parameterised placeholder**.
> 🔴 **Writing the spec found three more defects.** The RN row composed `"22 min"` as **one animated string**,
> so the odometer slid a `min` that cannot change and it diverged from its twin, which styles the figure and
> the unit apart as the model's two fields invite — found by the projection reporting
> *`rendered "22 min" where the spec declares "22"`*. A **bus token that waits for a measurement draws nothing
> when the measurement never arrives**: the overlay skipped any token whose row had not reported its
> `onLayout` offset, which is the same react-native-web gap `MiniMap` carries and meant the conformance suite
> could not reach a single bus state. And a **loop's `collapsedLabel` *is* its `destination`**, so the RN
> driver's value-based filter deleted the destination too — it drops the collapsed marquee as a *node* now.
> 🟡 **Two injections applied and changed nothing**, which is a new variant of WP6-5b's lesson: a slot's
> **name** is load-bearing only where something refers to it, so renaming an unreferenced one leaves every
> suite green. The real ones are a **deletion** (both suites red by 11 tests — the spec pinned from both sides)
> and a rename of a slot an interaction *does* target, which fails at **emit** and prints every slot name.
> **Verified in a browser on live data:** KMB 1A on `apps/web` — the `1A` chip, the four fact pills, 34 rows
> with codes and sectional fares, figure-plus-unit readouts, `Due` green and `1 min` amber, **six named bus
> tokens**, **36 interactive elements and 0 nested**, a reverse link to `/route/KMB%3A1A%3Ainbound%3A1`, and a
> tab title reading the whole journey. And the Citybus defect **on screen**: `962 · Lung Mun Oasis → Causeway
> Bay`, 36 rows, every fare present and **not one arrival time**, with nothing saying why. Screenshots:
> `.context/wave6-screenshots/13-web-route-detail-shipping.jpg`,
> `14-web-route-citybus-no-times-anywhere.jpg`.
> **WP6-6c closed the row** ([ADR-095](./08-decision-log.md#adr-095--the-estimate-mark-is-content-and-so-is-the-separator-between-two-day-names)):
> the four **fact sheets** were the last derivation on this screen — 397 lines — and the reason
> `RouteFactSheets.tsx` was the one route surface `check-no-derivation` did not read. All eight decisions are
> `routeFactSheet`'s now, with 15 corpus cases; the RN component is a projection, `apps/web` has the sheets as
> a **`<dialog>`**, and the file joined `POLICED` **with no new allowlist entries** — which is the cleanest
> signal that nothing derivable was left behind.
> **The two load-bearing decisions are both about a mark:** the `~` on a concession figure is **content**,
> because these are policy estimates rather than route data and ADR-008 forbids presenting an estimate as a
> reading — so the mark is composed where one renderer cannot drop it. And the ` · ` between two day names is
> content too: `dayType: 'other'` means the mask matches none of the four named types, and *which* days, in
> *what* order, with *what* between them was `.map().filter(Boolean).join(' · ')` in a React component — three
> decisions for one answer, and a second renderer would have picked a comma.
> 🟠 **An injection came back green and the fix it reverted was real.** The fare timeline looks its boarding
> stop up by **position** rather than by `seq`, because `fareStages` numbers stages from the array it was
> handed while a row's `seq` is the wire's. Reverting that changed nothing, because **every fixture had
> `seq === index + 1`** — the fix was reasoning rather than a measurement. A case with a sequence starting at 5
> now exists and the same injection turns two tests red. *An injection that comes back green is sometimes a
> statement about the fixtures rather than about the gate.*
> 🔴 **And one more live defect: a route whose per-stop fares are not numbers opens an entirely blank fare
> sheet** while the pill that opened it shows `$13.4` — `fareStages` drops what it cannot parse and `fareRange`
> falls back to `service.fareFull`. Corpus row + `docs/07`, with the fix (fall back to a single stage over the
> whole route).
> **Verified in a browser:** all four sheets on `apps/web` — the fare timeline's four price steps with
> `~$4.1` / `~$2.0` beside each and the *Estimated concessions* legend, the `Mon – Fri` frequency bands, three
> day types of First/Last, and `Stops 34` · `Full journey ~60 min` · `Distance ~13.0km` with a caveat under
> each estimate. Screenshots: `.context/wave6-screenshots/15-web-route-fare-sheet.jpg`,
> `16-web-route-overview-sheet.jpg`.
> **WP6-7 (Settings · About · FAQ) is next**, and it is an **S**: mostly chrome and prose, plus deleting
> `ShellPreferences.tsx` — the scaffolding WP6-0 left with that work package's name on it.
> One process rule came out of #24 and belongs at the top because it cost two CI runs: **run the gate chain
> after committing, not before.** Both things CI caught — a `<div>` with an `onClick`, and rule 7 on the commit
> that fixed it — were checks whose results had been measured before the final edit. *A check whose result you
> are quoting from memory is not a check you ran*, which is the same class as WP6-5b's injections that came
> back green because they never applied.
> **What WP6-3b is, and the honest summary is that the spec was the measurement.** Place detail is the first
> screen whose spec was extracted from a surface *nothing had ever rendered in a test*, and writing it found
> more than it declared:
> 🔴 **a failed fetch rendered nothing at all, on both renderers, for ever** — `isLoading` is
> `isPending && isFetching`, so a query that is pending and **not fetching** matched no arm and the trailing
> `null` won. Measured against a 404 in a real browser on `:8081` and `:8082` alike; fixed by making the
> skeleton the **fallback** arm so no query state can draw a blank, and pinned in both suites as an *element*
> assertion, because "no text" is what a correct loading state and a blank screen have in common. Why the
> retry pauses rather than erroring is **undiagnosed** and is the first row in `docs/07`'s hardening list.
> 🔴 **an injected defect passed, twice** — deleting the published frequency and then the word "Due" from a
> row left both suites green, because no fixture had a `headway` readout and **no corpus case produced a
> `due` reading at all**. Two arms of a three-way `oneOf`, declared and never projected. Fixed with three
> states, one new corpus case and a **coverage control** in both suites that asserts which arms the fixtures
> exercise. Read that before writing the next spec: fixtures have to be audited against branches, not merely
> written.
> 🟠 **three declared states no renderer satisfies**, kept as the sentences they deserve and marked
> `knownDefect` with owners in `docs/07`: the *"live times unavailable"* marker this screen has never drawn
> (ADR-077 gave it the boolean a wave ago), the remembered-fix caveat Nearby prints and this one does not, and
> the place's own printed code, which `displayName` splits off and the header throws away.
> **Two hoists preceded it**, because the port made them unavoidable: the map's **pins** are
> `placeDetailView`'s now — which dots exist, what each is labelled with, which fold together (ADR-087) — and
> `operatorName` moved into `@nextbus/i18n` beside `poleSideLabel`, since the DOM screen needs the same words
> and a second copy of that table is how the previous two came to disagree.
> **`packages/ports`' `LinkOpener` has its first implementation anywhere** (`apps/web/src/adapters/links.ts`);
> `apps/mobile/lib/openExternal.ts` still carries the `Platform.OS` switch its own comment says exists *"only
> because the port did not exist yet"*.
> **Verified in a browser on live Hong Kong data:** Tin Shui Wai Park on `apps/web` draws its folded
> `TN511 · TN510` pin, 14 tiles, the licence credit, both kerb headings with their walks, all three readout
> kinds, **28 interactive elements and 0 nested**, and a row tap resolving to
> `/route/KMB%3A264X%3Aoutbound%3A1?stop=KMB%3AAFB9321F7CD2C2E4`. Rumsey Street shows two kerbs both reading
> *"Another stop a few steps away — check the sign"* and Queen Mary Hospital shows a kerb named by its own
> name: **ADR-080's tiers 3 and 2 on a second renderer for the first time.** Screenshot:
> `.context/wave6-screenshots/6-web-place-detail-shipping.jpg`.
> **Three harness traps, all one shape** — *a harness that looks at the wrong moment, or cannot supply the
> input, is indistinguishable from a renderer that is wrong*: both drivers first mounted the screen without
> its route (no id → disabled query → nothing rendered), the RN driver polled for a `data-testid` nothing
> renders, and reanimated cannot load outside Metro while **its own shipped mock is broken in v4**, so the
> suite died at *import* — which vitest counts as a failed file rather than failed tests.
> **WP6-4 has started, and its hoist half is done**
> ([ADR-089](./08-decision-log.md#adr-089--a-favourite-is-a-riders-own-data-so-its-migration-is-a-shared-rule-rather-than-a-stores-private-business)):
> two things had to move before `apps/web` could draw a Favourites screen at all. The screen's
> composition — grouping resolved poles by their place in save order, intersecting each place's rows with
> the saved keys *at the pole*, assembling the readings — is `favouritesView` now, with `favouritePoleIds`
> beside it because the screen needs to know **which poles to fetch before it has any data**. And the
> **migration** moved: `FAVOURITE_KEY_VERSION` and `migrateFavouriteKeys` are the kernel's, corpus-pinned,
> because once two stores write one blob the hazard is not that they disagree about a display — it is that
> they **stamp different versions on it**, which re-runs a completed step or skips data a step has never
> seen, silently, on the one list a rider curated by hand.
> **The fix for the shared key was to model *more*, not to share less.** `apps/web`'s store now holds all
> five fields and writes `nextbus.preferences`; `recentRoutes` and `recentStops` have no consumer there
> until WP6-5 and are written back unchanged, which is exactly what makes sharing safe — *a field a store
> reads and a field it preserves are different jobs*. `shell-parity.test.ts`'s guard changed shape rather
> than going away: it asserted the two keys **differed** and now asserts they are the **same**, that the
> two `partialize` field sets are equal *by reading both sources*, and that neither re-implements the
> rebasing. Watched failing by dropping the recents from `partialize`.
> **Measured in a browser rather than reasoned about**: handed a **v0** blob written the way the RN app
> writes one, the web store ran the shared migration (one place-keyed favourite became **two** pole-keyed
> ones), stamped it at version 1, and preserved both recents lists. And the rewired RN tab draws the
> owner's own twelve favourites unchanged — three cards, two distinct `Belair Garden` places, and a
> **"+3 more routes"** count that is right because the cap is `stopCardView`'s alone.
> Screenshot: `.context/wave6-screenshots/7-rn-favourites-after-the-hoist.jpg`.
> **WP6-4b closed it** ([ADR-090](./08-decision-log.md#adr-090--a-mustnot-a-component-cannot-satisfy-is-a-statement-about-its-producer)),
> and the two bugs the row is measured on are both gone. The lesson is the ADR's title: **a `mustNot` a
> component cannot satisfy is a statement about its producer.** `StopRow`'s `empty` state has carried
> *"a card with a name and nothing under it"* since WP6-1 and could not be enforced, because the card was
> never where the fix was — the **row was never built**. `favouritesView` emits one per saved route now,
> whose readout is the published timetable (`EtaLabelParts` gained a `headway` arm) else a dash, and the
> state's enforcement is `by: 'etaHeadway'`, a real slot. **`stop-row.spec.json` is the first spec in the
> repo with zero `knownDefect`s, and it got there by fixing a producer rather than softening a sentence.**
> **The kerb label was built, then declined on a measurement.** A per-row code naming the two kerbs is what
> ADR-072 refused and WP5-12 left open; across five Hong Kong neighbourhoods **not one** line published at
> two kerbs of a place had *distinct* printed codes, and it cannot — a place's poles are clustered by
> sharing a name and the code is part of the name. So the field was removed rather than shipped
> always-absent-or-always-equal: a rider gets **both buses instead of one**, and Place detail's ADR-080
> ladder is one tap away.
> 🔴 **A third instance of the blank-screen hole, found by asking the states**: the screen guarded only on
> `isLoading`, so once *every* query had failed it drew its heading and an empty list — a curated list
> looking empty. Both renderers have a `failed` arm now.
> **Two measurements about the harnesses worth carrying forward.** Both drivers compute their expectation by
> calling `favouritesView`, so a broken kernel moves the render and the expectation *together*: injecting
> each bug back turned the **corpus** suite red by 4 and 2 tests and left both conformance suites
> **passing**. That division is right (ADR-084) and it is a gap a reader would not expect, so each driver
> now asserts its own fixtures' shape. And deleting the `headway` arm from `stop-row.spec.json` failed at
> **emit** — `state 'empty' claims to be enforced by slot 'etaHeadway', which does not exist` — which is
> ADR-083's "every state declares what enforces it" making a slot *undeletable*, a payoff its own ADR did
> not predict.
> **Verified in a browser on live data:** `269D → Lek Yuen 10 min` **and** `269D → Lek Yuen every 12 min`
> (two rows for one line saved at two kerbs, the second on its timetable) plus `969C → Kornhill Plaza —`
> (a saved route with no reading, now a row). Screenshot:
> `.context/wave6-screenshots/8-web-favourites-both-bugs-closed.jpg`.
> **WP6-5 (Search) has started, and its hoist half is done**
> ([ADR-091](./08-decision-log.md#adr-091--the-keypad-and-the-result-list-are-one-filtered-set-and-a-chip-set-is-the-indexs-answer)).
> `proposals/04` calls Search *"pure interaction over a spec'd index"*; the screen was in fact deciding
> **seven** things — which operator chips exist at all, which chips a mode offers, which are on, which route
> numbers the keypad keeps live under the filter, which letters its row shows, what a saved recent resolves
> to now the index has been rebuilt, and whether the list is a search or a history. All seven are
> `searchView` now, with 12 corpus cases and five property tests; six `useMemo`s and two duplicate
> components left the screen.
> **The load-bearing decision is that the keypad and the result list are ONE filtered set** — the invariant
> that makes a dimmed key honest, previously true by the coincidence of two `useMemo`s reading the same
> variable. **And it is visible:** with the query `2` and the *Night* chip on, the screen says "No matches"
> and **every** key is dimmed, letter row included, because no night route begins with a 2 — the two agree
> without either knowing about the other.
> **Search was walked in a browser for the first time**, which is the visual pass this doc has owed since
> ADR-037: the resting screen dims only the `0` key, the letter row reads `A B C E H N P R S T W X`, the
> chips read `Citybus GMB KMB · Night Airport Express` — **from the index, sorted**, so a fifth operator
> appears the day its adapter lands — and two saved recents resolve, one of them a GMB minibus route.
> Screenshots: `.context/wave6-screenshots/9-rn-search-first-browser-pass.jpg`,
> `10-rn-search-keypad-and-list-agree.jpg`.
> **WP6-5b closed it** ([ADR-092](./08-decision-log.md#adr-092--a-spec-cannot-hold-an-interaction-but-it-can-hold-what-a-rider-infers-from-one)),
> and the answer to the row's own question is the ADR's title: **a spec cannot hold an interaction, but it can
> hold what a rider infers from one.** A keypad that collapses, a field that focuses, a segment that slides
> are gesture and motion — six `idiom` entries, declared rather than left silent. What *is* identity is that a
> key drawn as live means some route number continues that way, and `filteredToNothing` is the state where
> that bites: ten keys, none pressable.
> **The keypad is purely presentational now.** `SearchKeypad` carries the ten digits in keyboard order with
> their `enabled` flags and only the letters that continue the prefix; both components had held their own
> `DIGIT_ROWS`, so a renderer adopting a phone's 1-2-3 grid would have been a silent divergence in muscle
> memory. **A chip key is minted and read in one place** (`toggleSearchChip`), so no renderer knows its format.
> **`noMatches` turns out to be reachable only in stops mode** — a fact about the keypad, not the state: a
> smart keypad *cannot* type a query that matches nothing, which the driver discovered by pressing `9` five
> times and getting a one-character query.
> 🟠 **Five harness traps, and the fifth was in the injection script.** Two of the five watched-failing
> injections came back green **because they never applied** — a string the formatter had reshaped, and an
> assertion that tripped on the word appearing in `interactions`. *An injection that did not inject is
> indistinguishable from a gate that does not fire.* Re-run with the edit asserted, both go red. Read the ADR
> before trusting an injection pass again.
> 🟡 **And one injection that applied taught something**: folding the journey arrow back into `{origin} →`
> left both suites green, because **React emits an expression and an adjacent literal as separate text
> nodes** — so a projection pins *order*, and markup-level node boundaries are not observable to it.
> **WP6-6 (Route detail) is next** — the L row, the schematic, and the first screen where *"motion is idiom"*
> is a real claim rather than a slogan.
> **Wave 6's earlier rows, for context** — WP6-0, WP6-1, WP6-2 and WP6-3a
> ([ADR-082](./08-decision-log.md#adr-082--the-web-shell-before-the-web-screens-a-router-over-a-declared-destination-set-and-one-pwa-policy-for-two-apps),
> [ADR-083](./08-decision-log.md#adr-083--a-component-spec-is-data-with-five-words-and-the-projection-is-what-pins-it),
> [ADR-084](./08-decision-log.md#adr-084--a-screen-spec-a-state-that-declares-what-it-shows-and-a-slot-that-references-another-spec),
> [ADR-085](./08-decision-log.md#adr-085--the-place-screens-composition-is-a-kernel-function-and-the-words-it-joins-are-injected)):
> **What WP6-3a is:** the **hoist** half of Place detail — the screen `proposals/04` picks third *"because it
> has the most domain rules in the app"*, and it was the proof: **nine decisions lived in it as loose
> expressions**, reachable only by rendering a React tree (the pole heading and its `·`, the per-kerb
> distances, single walk versus a range, the summary line and *its* two separator widths, the grouping under
> boarding points, which poles are shown at all, each row's three-way readout, and whether the place is
> grouped). They are one kernel function now — `placeDetailView`, 15 corpus cases — and the RN screen
> consumes it, ~90 lines of derivation lighter, with both leaf components reduced to projections
> ([ADR-085](./08-decision-log.md#adr-085--the-place-screens-composition-is-a-kernel-function-and-the-words-it-joins-are-injected)).
> **The words it joins are injected, never imported:** the kernel may not import `@nextbus/i18n`, and it
> should not — ADR-054's line is *core owns the rule, the catalogue owns the word*, and what is a rule is the
> **joining**, which is exactly what two renderers get subtly different.
> **Three things the 100 % branch threshold and the property tests caught that review would not have.** An
> **unreachable `?? []`** at the render site, which the threshold refused to let reach 100 % — a `filter` had
> already made the arm impossible, and it is a `flatMap` carrying the rows now. A **property test that was
> wrong about a real state**: "every row in exactly one place" carried a per-case *"and there is at least
> one"*, which went red on a place with no routes — a place with nothing due is real, so the at-least-one
> check moved to the suite. And a **corpus case that pinned nothing**: the served-policy row was recorded
> against a departed reading, whose urgency is `none` under any band, so it passed while exercising nothing —
> and the driver silently dropping `policy` would not have been noticed either. Both fixed.
> **Two live defects found and pinned rather than smuggled:** the English summary prints **"1 routes"** (the
> plural rule is the catalogue's, and taking the noun instead of the phrase is how it happened), and an
> unreadable pole id yields a heading of `" · Southwest side"` with a leading separator. Both are pinned by
> corpus cases with owners; a hoist changes no behaviour (WP4-0's rule).
> ✅ **The rewired RN Place screen has been opened in a browser** (2026-08-04, Tin Shui Wai Park and Argyle
> Centre) **and, since WP6-3b, a suite renders it** — `apps/mobile/test/place-detail-states.test.tsx` is the
> first suite in the repo that mounts this screen at all, which is what the debt below was really about.
> **WP6-3b finished it**, and the gate extension was the part that needed the care: the RN screen's
> `Math.min`/`Math.max` over viewport dimensions, its `.filter`/`.find` over a scroll-offset registry and the
> map's `Math.floor` over tile coordinates are all geometry, so `check-no-derivation` gained the per-site
> `ALLOWLIST` `check-view-transport-free` already uses — each entry naming the **one rule** it exempts, on the
> line every entry has to earn: *geometry is presentation, a list is a decision.*
> **What WP6-2 is:** **Nearby has a screen spec, and `apps/web`'s Nearby is the shipping web Nearby.** Nine
> states — the canonical five plus `content`, `undetermined`, `denied` and `locationError` — eight of them
> with their own declared projection, and **both renderers are driven through every one**. That needed two
> more words in the format, because a screen is not a component: a state may declare **what it shows** (a
> screen's states are branches over an async status that no view model carries, so the driver is asked to
> *enter* the state and the spec says what must be there), and a slot may **reference another spec**, so
> *"this screen is a list of these cards"* is checked rather than restated — a slot added to `StopRow` now
> turns up in Nearby's expected text with no edit to Nearby's spec.
> **The best result fell out of the second decision.** `slots` is what every state shows and `shows` is what
> a state adds — and only the title survives every branch. **The subtitle does not**, because the difference
> between the ordinary content state and `stale` *is* the subtitle: ADR-008's honesty rule applies to the
> rider's **position**, not only to the times, and declaring it per state is what turns *"say so when the fix
> is remembered"* from a sentence into an assertion. Watched failing both ways.
> **The seams are mocked and the query is not**, deliberately: `loading`, `failed` and `content` *are*
> TanStack Query's states, so mocking `useQuery` would assert against a mock of the thing under test. The
> fixtures come from the corpus's own `nearbyView` group, so both suites' goldens are the same bytes.
> **Verified in a browser against live Hong Kong data:** six cards, a heading tap to `/stop/GMB%3A20001553`,
> back to `/` with the tab bar restored, a row tap to `/route/GMB:804:outbound:2010275?stop=GMB:20001553` —
> paths byte-identical to the RN screen's — and **zero nested interactive elements** across the whole
> rendered list, which is the DOM half of `sibling-not-nested` measured outside jsdom. Screenshot:
> `.context/wave6-screenshots/4-web-nearby-shipping-with-taps.jpg`.
> **And `docs/09` §5 and §6 finally carry their superseded banners** — the pass ADR-075 deferred *"until the
> spec format exists"*. §6 (the prose "ETA display spec" whose imminence band was written down four times
> with two different values) points at `etaUrgency` and `stop-row.spec.json`; §5 is *partly* superseded,
> because motion is **idiom** and its curves are `apps/mobile`'s recipe rather than a requirement.
> **The row's cautionary tale is a harness that looked at the wrong moment.** Both drivers' first version
> flushed a fixed number of microtasks after mounting, and two states read their tree while the screen still
> showed "locating" — so the suite reported a divergence for `content` and `failed` rather than the state it
> was asked about. Same class as WP6-0's `remount()` that did not reset the store: **a harness that looks at
> the wrong moment is indistinguishable from a renderer that is wrong.**
> **What WP6-1 is:** the **first component spec exists**, and it is data. `packages/ui-spec` holds the
> format — a Zod schema plus a conformance walker, with **no NextBus vocabulary** — and
> `packages/contract/ui/stop-row.spec.json` is emitted from a typed declaration, validated, committed and
> drift-gated beside `openapi.json` and `asyncapi.json`. **Both renderers now drive it, and neither
> component changed**: `StopRow.tsx` and `StopCard.tsx` are untouched, which is the whole acceptance.
> **The format is five words** — `field` · `message` · `literal` · `each` · `oneOf` — plus `when` as a *path
> tested for truthiness*, and there is deliberately **no expression language**: a spec that needs `> 0` is a
> kernel rule leaking out. Each of the five is there because `StopRow` could not be expressed without it,
> which is the point of retrofitting the format to a component that demonstrably works rather than designing
> it first.
> **Three things it settled that the plan left open.** (a) The check is **exact equality**, and that is what
> makes one shared declaration safe where ADR-069 decision 7 forbade a shared *helper*: the spec is pinned
> from both sides, so an under- or over-specified spec turns both suites red rather than quietly relaxing
> them. The refinement is *the declaration is shared, the reading is not* — each renderer still owns how it
> builds a tree and reads text out of it, and those genuinely differ (`<button>` versus
> `div[role="button"]`). (b) **Every state must declare what enforces it** — `by` a slot, `knownDefect`, or
> `unenforced` with a reason — because a spec full of `mustNot` sentences that nothing checks reads exactly
> like an enforced one. (c) `proposals/04`'s own worked example contained a sentence that **would have failed
> both renderers on day one**: *"a card with a name and nothing under it"*. It is kept as the target and
> marked a `knownDefect` owned by **WP6-4**, rather than softened into something true.
> **ADR-069's bug is now caught mechanically for the first time.** `content-not-affordance` — the same text
> with every handler withheld — is that finding promoted to a universal law, and re-injecting
> `remaining > 0 && onPress` into `StopRow.tsx` fails 18 of 23 cases. Before this it took a second renderer
> and a human noticing.
> **Watched failing, six ways:** the `caption` slot deleted from the spec (19/24 red on web, 20/23 on
> mobile), a slot added that nobody draws (21 and 22 red), the caption line deleted from **only**
> `apps/web`'s component (web red, RN green — the ADR-069 deletion, now caught by a shared declaration), the
> `&& onPress` bug re-injected, the committed JSON hand-edited, and an orphan spec file added. Plus: touching
> `ui/stop-row.spec.json` turns `@nextbus/web:test` from a cache **hit** into a cache **miss**, so ADR-070's
> hole was closed prospectively for once — three `turbo.json` files declare the new artefact as an input.
> **The vocabulary gate found a real leak in its own package on its first working run**, and two earlier
> drafts of it were silently matching nothing: `\bword(?![a-z])` with the `i` flag (which makes the character
> class case-insensitive too, so the lookahead rejected every letter), then a de-pluraliser that *replaced*
> tokens and turned `routes` into `rout`. Its selftest caught both.
> **What WP6-0 is:** `apps/web` — the plain-React renderer that replaces the Expo PWA under
> [ADR-075](./08-decision-log.md#adr-075--three-renderers-one-executable-spec-and-drift-defined-on-the-spec-rather-than-the-pixels) —
> stopped being a one-screen proof and became an app **shell**: a react-router 7 router over a declared
> destination set, `PersistQueryClientProvider` on a synchronous localStorage persister, a `LocaleProvider`
> with a persisted override, an appearance store applied to `<html>` *before* the first render, a Workbox
> service worker, an installable manifest, and `build:web`. **One screen is ported (Nearby)**; the other
> seven destinations render a placeholder that names the work package porting it, because a router listing
> only Nearby would make every other destination read as *broken* rather than *not yet here* — and would
> leave the destination set, which ADR-075 calls identity, undeclared and therefore uncomparable.
> **Three things the plan's row did not anticipate, and they are the useful part.** (a) The acceptance's own
> two halves pull against each other — *"opens offline and switches locale"* versus *"with zero screens
> ported"* — so the shell carries a deliberately minimal locale + appearance control, and **WP6-7 deletes
> that file**. (b) The web preferences store owns a **different storage key** from the RN one, because
> zustand's `persist` writes `partialize`'s output as the *whole* blob: a two-field shell store on
> `nextbus.preferences` would have erased every favourite a rider curated, silently, the first time
> `apps/web` was served from the origin the Expo PWA was installed from. WP6-4 inherits the hoist of
> ADR-062's migration. (c) `react-router` is pinned to **7.18.2, not 8.3.0**, because router 8 wants
> `react >= 19.2.7` and this repo pins React to 19.2.3 to follow the Expo SDK — **the Expo SDK still
> constrains the plain-React app's dependencies until WP6-8**, which is a new, concrete instance of the tax
> ADR-075 itemised.
> **Also: one PWA policy for two apps.** `workbox.config.mjs` moved from `apps/mobile/` to `scripts/pwa/`
> with the five assertions over the emitted `sw.js`, because for the rest of Wave 6 two PWAs ship at once
> and two copies of ADR-058 could disagree about what a rider sees with no network. `apps/web`'s new
> `test/pwa-policy.test.mjs` asserts the policy's shape on every `pnpm test`. The icons and
> `manifest.webmanifest` are emitted from one `gen-icons.mjs` run into both web roots, with the manifest's
> two colours now read from the ink **token** instead of a hand-copied hex.
> **Verified by running:** built `apps/web`'s PWA, served it, chose 繁體中文 and Light, then **killed the
> static server** (nothing on 4173, nothing on 8787) and cold-loaded — `/settings`, `/` and
> `/stop/KMB%3A18492CD3D2C1A6D0` all opened, in Chinese, in light mode, with the id decoded and a working
> back control, and `performance.getEntriesByType('navigation')[0].deliveryType` read **`cache-storage`**
> while a probe to an unknown path threw *Failed to fetch*. `pnpm --filter @nextbus/mobile build:web` still
> emits its worker from the moved config (59 files precached). Screenshots:
> `.context/wave6-screenshots/`.
> **Every one of the 41 new tests was watched failing on an injected defect, and that pass caught two
> assertions that were passing vacuously** — the parity suite resolved `apps/mobile` from
> `import.meta.url`, which is an `http://localhost/…` URL under jsdom, so the file failed at *import* and
> vitest reported a failed **file** rather than failed **tests**; and `remount()` did not reset the
> preference store (module state), so both persistence assertions passed with `partialize` gutted. Neither
> was findable by reading the tests.
> Previously: **Wave 5 was complete bar the
> deployment** on `turbo-cache-inputs-v2` — 25 commits, and the branch was larger than a wave should be
> because an adversarial review and its thirteen fixes landed on the same branch as the feature.
> **Three of Wave 5's own follow-ups are now built on `wave5-followups-v1`** (16 commits above `origin/main`;
> **WP5-10** and **WP5-11**, one ADR between them —
> [ADR-071](./08-decision-log.md#adr-071--what-counts-as-one-boarding-point-and-what-a-rider-is-told-about-two) —
> and then **WP5-9**,
> [ADR-072](./08-decision-log.md#adr-072--an-arrival-is-a-line-at-a-kerb-not-a-line-at-a-place)),
> and the dataset build hash moves to **`1ccad7436a8df480`**, so production needs a publish. **WP5-9 does not
> move it again** — the rebuild after it is byte-identical, which is the proof that it changed nothing in the
> offline pipeline.
> **Why the history looks odd:** WP5-10 was authored on `turbo-cache-inputs-v2` *before* PR #19 merged, and
> **#19 was squash-merged, which orphaned every original commit on that branch** — so those three commits and
> the WP5-11 work were **cherry-picked** onto a branch cut from `origin/main`. Nothing was lost and nothing was
> re-derived; the commit hashes in `.context/wave5/reports/WP5-10.md` simply no longer exist in any branch.
> **What Wave 5 is:** `DataSource.watch()` stopped being a promise. It is now a real frame protocol —
> `snapshot`/`delta`/`status`, declared once in Zod and published as `asyncapi.json` — over a pluggable
> transport, whose **default is a poll emulator** (HTTP polling wearing the frames) and whose other
> implementation is a **sharded, hibernating `EtaHub` Durable Object** behind `/v1/live`, with an adaptive
> 45→60 s alarm ([ADR-056](./08-decision-log.md#adr-056--the-live-protocol-frames-a-sharded-hibernating-etahub-and-what-we-could-not-verify)).
> Four agents, one workspace, sequential, ten commits — **then a review pass of fifteen more.**
> **The plan's own acceptance could not be met as written, twice over, and that is the wave's most useful
> finding:** WP5-2's *"`git diff --stat` shows zero lines changed under `apps/mobile/app/**`"* was zero **by
> construction** — nothing under those paths reached `watch()` at all, which the row itself notes and no work
> package owned — so an unplanned **WP5-0** gave it a real consumer first (`lib/useLiveEtas.ts`, ten lines,
> writing through to the query key `useQuery` already owns so ADR-058 keeps working); and WP5-1's
> *"byte-identical listener output"* is unachievable without a **canonical `(stopId, routeId)` order in the
> kernel**, which the row does not mention. With that order, reversing a transport's own ordering changes
> nothing (17/17 matrix rows still pass) — the negative result is the proof.
> **Two defects that were live on `main` fell out of it, and both survived for the same reason — no test
> spanned two implementations of one rule.** (a) **`Eta.stopId` served the operator's raw id** where its own
> schema declares the identity canonical, so every reader of the pair compared two alphabets and matched
> nothing: at a three-pole Mong Kok place, 8 of 21 rows had a live reading and **0 survived** the first merge
> one second after paint. Found by opening the screen in a browser — no test in this repo could have found
> it, because every fixture, including the kernel's corpus, wrote the spelling the contract asks for. Fixed
> on the server, no wire shape changed. (b) **The socket transport treated any `retryable: false` as
> terminal**, so **one stale favourite silently killed live ETAs for every stop a rider had**, permanently,
> with the socket reporting itself healthy. `state` describes the connection; `error` describes the thing the
> message names.
> **Verified by running, not by reasoning:** real frames from `wrangler dev` against the live KMB feed
> (snapshot → status → delta at +0 s, six readings changing every round at +45 s and +91 s, `pong` on the
> keepalive, canonical pole ids in every reading), an *unchanged* round arranged with the production
> coalescer and observed sending **nothing at all**, the Place screen repainting in Chrome at the cadence,
> `/v1/health` holding `"dataset":"kv"` with `datasetBuildsThisIsolate: 0` throughout, and
> `wrangler deploy --dry-run` resolving `env.ETA_HUB (EtaHub)` as a Durable Object.
> **Three things are unverifiable and say so where a reader meets them:** that workerd *chose* to hibernate
> (only its consequence is provable locally — there is no local knob, and `evictDurableObject` is an explicit
> call), whether a pending future alarm accrues duration charges (Cloudflare's own pages contradict each
> other, and it swings the cost model), and AsyncAPI as a **codegen** input — there is no AsyncAPI→Swift
> generator in existence, Kotlin generation cannot serialise, and `asyncapi diff` calls a removed field
> `unclassified`, so the document is a specification artefact with a validator. Same treatment as the
> never-compiled Swift/Kotlin token artefacts.
> **Also in this wave:** the repo's **first CI workflow** (`.github/workflows/ci.yml` — a clean checkout,
> typecheck · lint · test · `wrangler deploy --dry-run` · `git diff --exit-code`, no credentials needed; the
> deploy job is written out and deliberately inert), **one declaration of where the API is** (`DEFAULT_API_URL`,
> down from four copies under two variable names, with a gate), an `.env.example` inventory at the root plus
> the one `apps/web` never had, and the commented custom-domain block in `wrangler.toml`. Test totals
> **705 → 934** (core 738 · edge 93 · api-client 47 · mobile 36 · web 20, **counted on a clean clone** —
> two reports of this wave quoted 891 and 937, neither counted); `packages/api-client` has a `test`
> script for the first time, having been skipped **silently** by `turbo run test` until now.
> **Then an adversarial review ran over the finished diff, and it is the most useful thing in the wave after
> the seam itself.** Six read-only finders raised 28 candidates; three skeptics — one per area, batched, *not*
> a per-finding fan-out — judged 25 and **confirmed 13**. Every one of the 13 was in code that had already
> passed `typecheck`, `test`, `lint`, `boundaries` and a `--dry-run` bundle, and **three arrived by *removing*
> a line**: the served cadence stopped being in force, a failed first load became permanent, and the freshness
> cue could never fire because `refetchInterval` was the screen's clock as well as its fetch. Nothing here can
> see a deletion whose loss is a behaviour — and the seam-substitution harness least of all, because it pins
> `now` to a constant so two engines can be compared byte for byte, which is exactly why the clock needed a
> test of its own. Five of the 13 were in the shard, where **no rider could be affected because nothing can
> reach the object yet (WP5-6)** — which is equally why five of them shipped green. All 13 are closed; the
> decisions among them are ADR-056 decisions 13–19.
> **One of them was not a bug report but a product decision, and the owner took it:** a rider line is now
> identified by operator + number + direction **at one pole**, so a line boarding at two poles of a merged
> place keeps a row at each. That field is noise for KMB and Citybus and **identity for GMB** — two different
> number-20 services at Tai On Street, both circular so both "outbound", were one row, the second destination
> never shown, and where 20 was a pole's only route **the pole's whole group vanished from the list while its
> dot stayed on the map** (21 poles emptied in the 2026-07-27 build). The corpus had pinned the defect twice
> and argued both ways; one row is renamed and now pins the fix. Two costs were accepted rather than smoothed
> over, and both were carried forward with an owner: WP5-9 and WP5-10 below. **Both are now closed, and
> closing WP5-10 turned out to need two rules rather than one** (ADR-071): most of the pairs wearing identical
> headings were *one physical pole published twice*, which no label can fix. **WP5-9 (ADR-072) finished the
> thought the same night** — a reading is now keyed on the kerb too, so the two units the model was using for
> "an arrival" and "a row" are one unit.
> **Verified by running, in the review pass too:** `pnpm dev:edge` against the real KV state (`/v1/health`
> `"dataset":"kv"`, `datasetBuildsThisIsolate: 0`) with a Node WebSocket probe on `/v1/live` against the live
> HK feeds, showing the corrected re-echo on real data (`KMB:NOPE` accepted by the parser, then re-echoed out
> of the accepted set with `not_found` on the next round); the boarding-point fix measured against live
> upstream (GMB 68K publishing at both poles 11 s apart, and a pair flipping between "Kai Ham" and "Ho
> Chung"); and `wrangler deploy --dry-run` still resolving `EtaHub`. **Tested but not run:** the freshness-cue
> fix (`apps/mobile/test/live-clock.test.tsx`, both cases watched failing against the shipped code, no browser
> pass), the kernel's reconnect schedule and the accepted-set reader (corpus + unit only, and the field is not
> reachable from a screen yet), and the two poll-emulator fixes. **Every one of the 13 fixes was watched
> failing first**, which is the wave's standing rule and the only reason the assertions are worth anything.
> Previously: **Wave 4 — the proof** (PR #17, [ADR-068](./08-decision-log.md) · [ADR-069](./08-decision-log.md)):
> `apps/web` renders one screen from the identical kernel functions, and what it caught in the *first*
> renderer was the return on the wave — see *Next steps*.
> Previously: **Wave 3 is complete** on `wave3-native-enablement-v1` — WP3-1, WP3-2 and WP3-4 built in
> parallel (one agent and one git worktree each) and integrated one merge at a time, then WP3-3 last,
> deliberately, so it published a contract that already included the other three.
> **What Wave 3 is:** the two categories ADR-052 and ADR-060 did not cover — design values and UI strings —
> each got **one declaration generating committed artefacts**, and *the line* between server and client got
> written down and mechanically gated. `packages/ui/tokens.json` (122 DTCG tokens) replaces values that were
> hand-maintained in **four** places, and every one of the 26 CSS custom properties came out
> **byte-identical to `main`**; `packages/i18n`'s ICU catalogue (117 keys × 3 locales) generates
> `.strings`/`.stringsdict`/`strings.xml` and makes a hard-coded English literal a **compile error**
> (`TS2322`), closing the last Wave 1 defect — `1 stop`, not `"1 stops"` — through a plural rule rather than
> an English special case. A served **`ClientPolicy`** ([ADR-053](./08-decision-log.md)) collapses three
> arrival caps and **four** poll cadences into one number the edge owns, and `remarkKind` moved to the edge
> with the rule still declared once. Both codegen decisions are [ADR-054](./08-decision-log.md).
> **The payoff was a bug nobody had reported:** Favourites pre-sliced its ETA list to 4 *before* `StopRow`
> computed "+N more" as `total − shown`, so the sum was `4 − 4` and a place with nine saved routes showed
> four and said nothing about the other five. Deleting the slice fixed the cap and the affordance at once.
> **Three gates were found to be vacuous or nearly so**, each in a different way: `turbo` cached
> `@nextbus/ui:test` while its gate read a file outside the package's hash; `.gitignore` would have excluded
> the generated native artefacts, so the gate would have compared them only on the machine that made them;
> and the new literal rules fired on a stale `dist/` bundle, i.e. on yesterday's source. All three are the
> same failure — *a gate that passes because it is looking at nothing.* **WP3-3** then published the contract
> for a native repo ([ADR-067](./08-decision-log.md)): `packages/contract/README.md` written for someone
> starting an iOS or Android repo tomorrow, XCTest and JUnit conformance templates with the corpus wired in,
> a 7-test unknown-enum decode suite, and a gate that regenerates the README's figures and **rejects a cited
> path that is missing *or* gitignored** — which is how it caught its own near-miss, `packages/contract/native/`
> being silently excluded by the Expo `ios/`/`android/` patterns while present on disk. **Everything we cannot
> verify says so:** the Swift/Kotlin token artefacts and both test templates are **generated but never
> compiled**, and compiling them is the first native repo's job, not an inherited claim.
> Previously: **Wave 2 — domain extraction, WP2-1 … WP2-9**, all nine built in parallel and integrated one
> merge at a time.
> **What Wave 2 is:** the domain rules stopped living in screens. `dedupeRoutes`/`operatorsOf`/the pole
> comparator, the 120 s origin-bus suppression, `upcoming`, terminus-and-circular naming, the stop-name
> rules, Web-Mercator framing and `snapFix` are now `packages/core` modules pinned by corpus — **271
> branches at 100%, from 151** — so a Swift or Kotlin port has data to test against rather than a screen to
> read. Three of the nine were not moves: the favourite key scheme got a **versioned migration** that cannot
> silently lose a star ([ADR-062](./08-decision-log.md)), the search index's **order became data** — a
> precomputed `sortKey`, range scans instead of a trie, a content-hash `version` and an ETag
> ([ADR-063](./08-decision-log.md)) — and every edge error path got a **taxonomy bound to its status code**
> ([ADR-064](./08-decision-log.md)), which fixed a malformed id answering `502` where `400` is right.
> `RouteServiceInfo` is now **two named schemas** so a native client can tell "no timetable" from "wrong
> endpoint" ([ADR-065](./08-decision-log.md)).
> **Verified end-to-end, not just green:** `/v1/stop/NOTANID` → `400 bad_request retryable:false`,
> an absent-but-well-formed id → `404 not_found`, `/v1/index` → `ETag` then a **304 with an empty body**,
> a rebuilt dataset carrying `version: a8495d81…` and byte-sortable keys (`1`→`0001`, `10`→`0010`,
> `N260`→`N0260`), the route tier carrying 3 frequency profiles where the stop tier has no `patterns` key
> at all, and the app walked in a browser — the keypad narrowing `1` to A/M/P/S off range scans, a circular
> GMB route reading *"Circular via MacDonnell Road"*, and a 5-pole place framed with every dot on-screen.
> **One defect found doing it, and fixed** ([ADR-066](./08-decision-log.md)): a dataset flip did not
> invalidate `/v1/index`'s colo cache, so a publish was invisible for six hours and a revalidating client
> got a 304 confirming the stale copy. The cache key carries the build hash now. Every gate had been green —
> only a real rebuild-and-publish against a running Worker found it.
> Previously: **Wave 1 — the contract foundation, WP1-1 … WP1-5**
> ([ADR-051](./08-decision-log.md#adr-051--layered-package-boundaries-packagesports-is-declaration-only-and-imports-nothing) ·
> [ADR-052](./08-decision-log.md#adr-052--the-wire-contract-zod-is-the-single-declaration-types-erase-and-the-schema-stays-additive-safe) ·
> ADR-059 · ADR-060). `packages/contract` is the single declaration of every wire shape and `packages/core`'s
> types are `z.infer` of it through **`import type` only**, so zod never reaches the client's runtime graph;
> `packages/ports` is the porting checklist; the id grammar has one parser and an **empty** ad-hoc-parsing
> allowlist; `layers.json` generates both boundary configs; and a **331-case corpus at 100% branch coverage**
> pins the domain rules that no schema can generate. **Every gate was watched failing on an injected
> violation.** Two shipped bugs fell out of it — a bus could vanish from the route view, and `formatClock` read
> the device timezone. Next: **Wave 4** (the `apps/web` proof), then **WP3-3**;
> WP0-5/deploy is deferred on purpose (see *Next steps*).
> Four things changed, all of them load-bearing for launch. **(1) The dataset left the request path**
> ([ADR-055](./08-decision-log.md#adr-055--content-addressed-precompute-to-kvr2-the-dataset-leaves-the-request-path)): a daily GitHub Action precomputes content-addressed shards into KV + R2 and the
> Worker reads a handful of point keys — cold `/v1/nearby` went **3.97 s → 0.74 s**. `static-index.ts` and the Worker
> cron are **deleted**. **(2) The basemap is the HK Lands Department's** ([ADR-049](./08-decision-log.md#adr-049--the-basemap-is-the-hk-lands-departments-self-cached-with-labels-as-a-per-locale-overlay)),
> proxied and self-cached by our own Worker behind a `TileSource` seam — **no OSM tile anywhere in the app**.
> **(3) The PWA works offline** ([ADR-058](./08-decision-log.md#adr-058--offline-is-a-service-worker-a-persisted-query-cache-and-a-remembered-fix--not-a-new-data-tier)): a Workbox service worker + a persisted TanStack
> Query cache, with live ETAs network-first (never cache-first — ADR-008). **(4) Live ETAs are coalesced per pole**
> on a 30 s TTL ([ADR-057](./08-decision-log.md#adr-057--live-eta-ttl-is-30-s-and-every-upstream-call-is-coalesced-per-pole)), so one pole is fetched once per isolate per window however many
> riders ask. Also: `apps/edge` now has a **vitest suite that runs inside workerd** (18 tests; `apps/mobile` 17;
> root `pnpm test` runs both).
> ⚠️ **WP0-5 — deploy + CI + custom domain — is NOT done.** It needs a real domain and a Cloudflare account, and
> **there is no Cloudflare auth in this environment**: the KV namespace id in `wrangler.toml` is a placeholder and
> the publish pipeline has **never run against real remote KV/R2** (only Miniflare-local, verified end-to-end).
> It is the only thing between here and a live URL, but it is **deliberately not the next job** — owner's call,
> 2026-07-27: we launch after most of the other waves land. The nightly publish is disarmed until then
> ([ADR-061](./08-decision-log.md#adr-061--environments-and-configuration-topology-local--production-ephemeral-previews-and-no-staging-tier)).
> Earlier: **Green Minibus (GMB) — third operator**
> ([ADR-047](./08-decision-log.md#adr-047--green-minibus-gmb-a-third-operator-keyed-on-gtfsid-with-per-arrival-livescheduled-honesty)).
> GMB is now a v1 operator. Static geometry/fares/frequency come free from the consolidated dataset (one line in
> `CO_TO_OPERATOR`); a new `packages/data-normalize/src/gmb.ts` adapter fetches the live **stop board**
> (`data.etagmb.gov.hk/eta/stop/{id}`, one call per pole like KMB). GMB numbers repeat across regions, so routes are
> keyed on the globally-unique `gtfsId` (canonical `GMB:{no}:{bound}:{gtfsId}`); the edge resolves the live board's
> numeric `route_id`+`route_seq` back via a `gmbCanonicalByLive` map. Live-vs-**Scheduled** honesty rides the existing
> remark path (no new `Eta` flag). UI is data-driven — a green accent + `OPERATOR_LABEL` entry were the only UI edits;
> chips/Nearby/fare+frequency sheets lit up automatically. **Verified end-to-end on the edge** (etas, nearby, index);
> the app UI (`pnpm dev:web`) still wants an eyeball. **Gotcha for next time:** the GMB host 403s an empty
> `User-Agent` (Workers-runtime default) — the adapter sends one. Follow-ups in [docs/07](./07-backlog.md): friendlier
> "Minibus" label, a region tag in search, GMB route-level live ETAs (static-only today), GMB stop-merge edge cases.
> Earlier: **Route-detail direction toggle**
> ([ADR-046](./08-decision-log.md#adr-046--route-detail-direction-toggle-server-resolved-reverse-an-in-card-fromto-header-and-a-circular-route-treatment)) —
> a server-resolved `RouteDetail.reverse` (edge picks the opposite bound + service-type variant; absent for circular /
> one-way routes) drives an **in-card from/to header** whose reverse toggle flips direction *in place* (local state +
> `keepPreviousData` + prefetch → no skeleton), with a `GitCompareArrows` glyph, a lyrics-style name swap, a staggered
> list cascade, and bus tokens that slide down from the first stop. **Circular routes** (flagged `(CIRCULAR)` in the
> destination name) show a loop glyph + "Circular via <turnaround>" and no toggle. Verified on web (KMB 1 + KMB 10).
> Earlier: **Core navigation-animation system**
> ([ADR-043](./08-decision-log.md#adr-043--a-core-navigation-animation-system-cross-fade-tabs-slide-and-reveal-stack-web-swipe-back)) —
> rules centralised in **`lib/navTransitions.ts`** (+ the two `_layout`s), reduced-motion aware. **On web:** tab↔tab
> **cross-fade** (flash fixed by painting the theme bg on the tabs wrapper + `sceneStyle`) and a left-edge
> **swipe-back** gesture (`components/WebSwipeBack`). The **slide-in / reveal-on-back is native-only** (an instant cut
> on web for now): a JS stack *did* animate it on web but **broke `Animated.ScrollView` scrolling** inside its cards,
> so it was **tried and reverted** — we're back on the native `<Stack>` (scrolling/chrome/overlays solid). A
> `usePageRevealReady()` hook is wired for the route page's **two-step reveal** (mechanism only). **Known gaps
> (pre-existing / separate):** the route auto-scroll doesn't land on web, and `components/BottomSheet`'s slide-up
> entrance doesn't complete on web — both [docs/07](./07-backlog.md). Earlier: **Stop-detail enrichment**
> ([ADR-041](./08-decision-log.md#adr-041--stop-detail-a-collapsing-header-shared-with-route-a-keyless-static-mini-map-and-an-enriched-summary)) —
> the route header was generalised into a shared **`CollapsingHeader`** so Stop detail now collapses its name into the
> glass pill exactly like Route; a **keyless static `MiniMap`** (standard **OSM** raster tiles laid down as `<Image>`s
> — *the OSM tiles have since been replaced by LandsD, WP0-2/ADR-049; everything else here still stands* —
> **dark mode derived via a CSS `filter`** on the same tiles, white-haloed pin, no map lib/key, tap → platform maps)
> sits at the top; and a **"served by · N routes · distance"** summary + per-row **boarding fares** enrich it.
> *A deliberate first pass — to iterate (interactive MapLibre map, the route-at-stop star).*
> Earlier: **Route-detail design pass**
> (ADR-036 refinement) — the static service facts are now a wrapping **pill** row (fare framed **high → low**,
> frequency, service hours, stop count; **whole-route journey time hidden** — data kept); range dashes spaced
> ("10 – 25", "05:35 – 23:40"); per-stop **fare aligned to the name's top line**, with the **stop code inline**
> at the end of the name (wraps rather than overlapping the fare); `EtaTimes` shows the unit **per slot**
> ("4 min 20 min 32 min"); the **origin
> bus token** only appears ≤2 min before departure; and the consolidated-dataset fetch is repointed to its
> canonical host `https://data.hkbus.app/` (old gh-pages path now 301-redirects). Earlier: **Search is live**
> (**ADR-037**). The
> empty *Routes* tab is gone; search is now its **own page** (`app/search.tsx`, no tab bar) **pushed from a
> glass search button that shares the tab bar's row at the far right** (the bar fills the space to its left) —
> bottom tabs are now Nearby / Favourites / Settings. The route-header back lens is now a shared
> **`GlassIconButton`** (`BackButton`), reused by the search launcher and search's back button.
> A new edge **`/v1/index`** ships a compact route+stop index; the app caches it stale-while-revalidate (the
> first **on-device index**, ADR-007) and queries it locally. *(Since WP0-1 the index is read straight out of
> R2 — `builds/<hash>/search-index.json` — and the service worker gives it a second stale-while-revalidate
> layer, so search paints instantly and works offline.)* Header = back button left of a Routes/Stops
> segment (icon per item): a **smart keypad** (prefix-trie → only valid next keys lit, dead keys dimmed;
> letters in a compact scroll row above the pad) for route numbers, a
> text field for stop/place names (matches any locale), **extensible filter chips** (operator chips
> data-driven from the index so GMB/MTR light up automatically when added; Night/Airport/Express predicates),
> and recents. Earlier: **Fares · frequency · journey time · remarks** (**ADR-036**, proposals P1–P3) — we
> parse the `fares`/`faresHoliday`/`freq`/`jt` the consolidated dataset already gave us (and the `rmk_*` we
> already fetched) and surface them across Nearby/Stop/Route.
> A research dive + proposals also landed in [`docs/research`](./research/README.md) + [`docs/proposals`](./proposals/README.md).
> Earlier: **Nearby polish** (**ADR-034**) —
> route rows now show **`[chip] → destination`** (server-stamped `Eta.destination`), and a single shared
> **`StopName`** title-cases stop names + splits the muted operator code **everywhere** (Nearby, Favourites,
> route schematic, Stop-detail header). Earlier: **route-header refinement** built
> (**ADR-033** — no bar background; title morphs into a pill beside the back lens; frosted-not-lens glass over
> scrolling content). **Favourite route-at-stop** design recorded as **ADR-032** (not yet built).

## TL;DR
Scaffold, **Slice 1 (Nearby)**, the **design system** (fonts/type/elevation/themed nav + single **Ink**
theme, light/dark/auto), **Slice 2 (Stop · Route · Favorites · language picker)**, and **Citybus** are complete and
**verified end-to-end against live HK open data**. Nearby/stop/route are **multi-operator (KMB + CTB + GMB)**,
served **server-side** from **precomputed KV/R2 shards** built daily outside the Worker
([ADR-055](./08-decision-log.md#adr-055--content-addressed-precompute-to-kvr2-the-dataset-leaves-the-request-path); the shards are still derived from the hkbus consolidated dataset — an own crawl
of the operator APIs remains backlog); live ETAs come direct from the official APIs, coalesced per pole
([ADR-057](./08-decision-log.md#adr-057--live-eta-ttl-is-30-s-and-every-upstream-call-is-coalesced-per-pole)). Co-located stops are **merged into one same-kerb place**
([ADR-022](./08-decision-log.md) → [ADR-042](./08-decision-log.md)). The web build is an **installable PWA that
opens offline** ([ADR-058](./08-decision-log.md#adr-058--offline-is-a-service-worker-a-persisted-query-cache-and-a-remembered-fix--not-a-new-data-tier)) on a **LandsD basemap**
([ADR-049](./08-decision-log.md#adr-049--the-basemap-is-the-hk-lands-departments-self-cached-with-labels-as-a-per-locale-overlay)).
**Waves 1–5 of [`proposals/03`](./proposals/03-clean-separation-and-phase2-plan.md) are all complete**, so
the contract, the kernel, the native artefacts, the second renderer and the live protocol are in. Live ETAs
now arrive through `DataSource.watch()` on Place detail, from a poll emulator by default and from a sharded
`EtaHub` Durable Object over `/v1/live` when the socket engine is selected — which is now a single
environment variable, `EXPO_PUBLIC_LIVE_TRANSPORT` / `VITE_LIVE_TRANSPORT`, with the default still `poll`
([ADR-076](./08-decision-log.md#adr-076--the-live-engine-is-selected-by-the-environment-and-the-default-stays-poll), WP5-6). Pick up at **WP0-5**: it is now genuinely the next job rather than a deferral, because
the cheap half (CI on every PR) has landed and the rest is a domain, a Cloudflare account and the settings
that follow — plus the Wave 5 follow-ups (WP5-4 … WP5-13), of which **WP5-4**, **WP5-5**, **WP5-6**,
**WP5-9**, **WP5-10** and **WP5-11** are ✅ **done** — one pole published twice is now one boarding point, two real poles get a compass
side ([ADR-071](./08-decision-log.md#adr-071--what-counts-as-one-boarding-point-and-what-a-rider-is-told-about-two);
the build hash moved to `1ccad7436a8df480`, so production needs a publish), and **an arrival is now identified
by a line at a kerb rather than a line at a place**, so both kerbs' rows carry their own bus
([ADR-072](./08-decision-log.md#adr-072--an-arrival-is-a-line-at-a-kerb-not-a-line-at-a-place)), and — as of
2026-08-03 — **an upstream outage no longer reads as "no buses" on the arrivals path**: `coalesce` has lost
the `fallback` that caused it, `/v1/etas/:id` answers `{ etas, failed }` and both engines apply one kernel
retention rule to it ([ADR-073](./08-decision-log.md#adr-073--a-failed-board-is-not-an-empty-board-per-pole-eta-failure-on-the-wire)), bound by a corpus that drives the real Durable Object over a real
socket ([ADR-074](./08-decision-log.md#adr-074--the-live-rounds-corpus-one-table-two-runtimes-and-the-rule-that-binds-two-engines)), and the socket is selectable from the environment
([ADR-076](./08-decision-log.md#adr-076--the-live-engine-is-selected-by-the-environment-and-the-default-stays-poll)). **WP5-13** then closed the last rider-facing hole those three left: `/v1/nearby` and `/v1/stop` can say
*"we could not ask"* now, so a card during an outage no longer reads as an empty stop
([ADR-077](./08-decision-log.md#adr-077--a-card-can-say-we-could-not-ask-and-a-failure-list-must-not-outlive-its-round)). **WP5-8** followed the same day
([ADR-078](./08-decision-log.md#adr-078--rule-7-is-enforced-per-commit-over-a-range-and-an-empty-range-is-a-failure)):
CLAUDE.md rule 7 is enforced per commit over a PR's range in CI, by the same predicate the `PreToolUse`
hook applies, and a range naming no commits fails rather than passing. **WP5-7** followed
([ADR-079](./08-decision-log.md#adr-079--one-request-per-round-the-batch-eta-endpoint-and-nearby-as-a-live-adopter)):
`/v1/etas?ids=…` answers a whole round in one request, so both Nearby renderers subscribe, and the two
frozen-clock/permanent-error defects that had been sitting on mobile Nearby are fixed with it. That leaves
**WP5-12** (the 2–10 m residual the clustering rules deliberately leave between them) and **WP5-14** —
both now done as well
([ADR-080](./08-decision-log.md#adr-080--what-tells-two-boarding-points-apart-in-the-order-the-data-can-support-it),
[ADR-081](./08-decision-log.md#adr-081--the-frames-carry-failed-and-a-round-whose-failure-set-moved-is-news)),
so **every numbered row of Wave 5 is closed**. **Wave 6 has begun** — [`proposals/04`](./proposals/04-platform-idiomatic-renderers.md),
the three-renderers plan — and its first row **WP6-0** is done: `apps/web` now has a shell (router,
persisted query cache, locale override, appearance, service worker, installable manifest) with **one ported
screen** and a named owner for each of the other seven destinations
([ADR-082](./08-decision-log.md#adr-082--the-web-shell-before-the-web-screens-a-router-over-a-declared-destination-set-and-one-pwa-policy-for-two-apps)).
`pnpm dev:dom` is that app; `pnpm dev:web` is still the Expo PWA, and **WP0-5 still ships the Expo PWA**.
**WP6-1 and WP6-2 followed the same day** ([ADR-083](./08-decision-log.md#adr-083--a-component-spec-is-data-with-five-words-and-the-projection-is-what-pins-it),
[ADR-084](./08-decision-log.md#adr-084--a-screen-spec-a-state-that-declares-what-it-shows-and-a-slot-that-references-another-spec)):
`packages/ui-spec` is the spec **format** (a schema + a conformance walker, no domain vocabulary) and
`packages/contract/ui/` holds the first two instances — `stop-row.spec.json` and a **screen** spec,
`nearby.spec.json`, with nine states of which eight declare what they must show. **Both renderers drive both,
and neither component changed.** `apps/web`'s Nearby is now the shipping web Nearby, taps and all.
**WP6-3, WP6-4 and WP6-5 then landed together as PR #24** (ADRs 087–092): Place detail, Favourites and Search
each have a published spec, a DOM port and conformance drivers on both renderers, so `apps/web` is at **four
ported screens** and `check-no-derivation` reads `apps/mobile`'s Place screen too. Next is **WP6-6**: Route
detail — the schematic, the bus tokens, the collapsing header, the auto-scroll, and the motion contract.
WP0-5 (deploy) is Wave 0 and still needs a domain and
Cloudflare credentials from a human; it remains the launch blocker. **Before writing a test or a gate here, read
[`docs/05`](./05-monorepo-and-tooling.md#writing-a-test-or-a-gate-here-what-the-harnesses-require)** — the
gate chain's shared shape, which script polices which directory, the two `layers.json` facts that decide
where a test can live, and the five things about the workerd suite that will bite (chiefly: `coalesce`
holds a pole for 30 s so a round needs `resetEtaCache()`, and `caches.default` is reset between neither
tests nor files). All of it was established by reading the scripts and watching them fail, twice, because
none of it was written down. WP5-12 now owns two things it did
not: a rider who stars one line at **both** kerbs still sees one Favourites row, and at Fu Kin Street the two
kerbs' *names* differ ("outside" vs "opposite" Sin Sam House) where the printed code does not — a cheaper lead
than any in its own row.

## ✅ Done & verified
- **Monorepo:** pnpm + Turborepo + Biome; 8 packages; internal packages are source-only (no build step).
- **packages:** `core` (canonical types, `DataSource` seam, honest-ETA helpers) · `data-normalize`
  (KMB + Citybus ETA adapters · **multi-operator static index** from the consolidated dataset `dataset.ts` ·
  KMB bulk crawl `kmb-static.ts` kept for the future own-crawl) · `api-client` (`EdgeClient`, `watch()` as a
  real frame protocol over a pluggable transport — poll emulator · memory fake · WebSocket — and the shared
  location controller) · `i18n` (en / 繁 / 简 + `resolveLocale`) · `ui` (NativeWind preset + livery×mode themes + tokens) · `tsconfig`.
- **apps/edge:** `/v1/nearby`, **`/v1/stop/:id`**, **`/v1/route/:id`**, **`/v1/etas/:id`** (canonical),
  `/v1/index`, **`/v1/health`**, **`/v1/tiles/…`**, **`/v1/live`** (the WebSocket upgrade, served by the sharded
  `EtaHub` Durable Object — ADR-056), and the low-level `/v1/eta/:co/:stop/:route` —
  **multi-operator (KMB + CTB + GMB)** read through the **`DatasetSource` seam** (`dataset.ts`: precomputed
  KV/R2 shards in production, an in-isolate build as the dev fallback) + per-pole coalesced ETA fetch +
  edge cache. **No `scheduled` handler and no cron** — the daily build is a GitHub Action (ADR-055).
- **apps/mobile:** tabs shell · `QueryProvider` (**`PersistQueryClientProvider`** + AsyncStorage
  persister — ADR-058) · `LocaleProvider` (device detection + **persisted**
  override) · **Nearby** (live, tappable cards) · **Stop detail** `/stop/[id]` (**collapsing header + keyless static
  mini-map + served-by/route-count/distance summary**, live ETAs with boarding fares, route dedup, flat route rows —
  [ADR-041](./08-decision-log.md#adr-041--stop-detail-a-collapsing-header-shared-with-route-a-keyless-static-mini-map-and-an-enriched-summary)) ·
  **Route detail** `/route/[id]` (**vertical schematic line-strip** with per-stop times + moving
  bus tokens — [ADR-030](./08-decision-log.md#adr-030--route-view-as-a-vertical-schematic-line-strip-with-two-state-bus-tokens)) · **Favorites** tab · **Settings** (language +
  appearance + livery pickers) · components `CollapsingHeader` (shared by `RouteHeader`/`StopHeader`), `MiniMap`,
  `StopCard`, `EtaBadge`, `RouteChip`, `Fare`, `Card`, `Text`, `Skeleton`. *(The stop-level `SaveButton` was removed —
  favourites move to route-at-stop, [ADR-032](./08-decision-log.md#adr-032--favourites-are-route-at-stop-pairs-not-bare-routes).)*
- **Verified:** `pnpm typecheck` 7/7 · live `/v1/nearby` · `/v1/stop` · `/v1/route` · `/v1/etas` return
  real data · **full Slice 2 flow walked in-browser** (Nearby→Stop→Route, save→Favourites, language re-localizes).
- **Design system realized** ([ADR-017](./08-decision-log.md)): **Inter loaded** (weight cuts +
  splash gate); **`<Text variant>`** typography primitive driving the docs/09 §3 scale (+ `text-*`
  utilities in the preset); **elevation** tokens + a **`Card`** primitive (shadow on light / surface-2
  on dark); **themed tab bar** via a new `useTheme()` hook + `themeColor()` resolver; operator-accent
  contrast text tokenized (no more raw hex in `StopCard`). All `apps/mobile` text migrated to `<Text>`.
- **Theme picker live** ([ADR-018](./08-decision-log.md)): **two-axis theme** — `themes[livery][mode]`,
  every livery (Classic/KMB/Citybus/CMB/Dot-Matrix/Split-Flap) in **light + dark**. **Settings screen**
  has an appearance segmented control (auto/light/dark) + livery list. Persisted via **Zustand +
  AsyncStorage**; splash gated on rehydration (no theme flash). **Verified in-browser**: switching
  either axis re-skins tab bar/cards/accents/surface-tint instantly; choice survives reload. Also
  verified `expo export --platform web` (Inter assets emitted) · typecheck 7/7 · Biome clean (only the
  pre-existing `ready!` / `@tailwind` warnings).
- **Slice 2 — Stop/Route/Favorites/Language** ([ADR-020](./08-decision-log.md)): KMB index extended with
  `stopById` + route origin/dest + ordered `routeToStops`; worker `/v1/stop`, `/v1/route`, `/v1/etas`
  (canonical) with a shared memoized index; **`getEtas` mismatch reconciled**. App: tappable Stop detail
  (live ETAs, rider-duplicate routes collapsed, favourite toggle), Route detail (ordered stops), Favourites
  (Zustand store, reuses theme persistence), Settings language picker (persisted, live re-localization).
  Fixed an etabus **3-concurrent-fetch 403** quirk (route fetched solo, then the pair, + backoff retry).
- **Citybus — multi-operator** ([ADR-021](./08-decision-log.md)): static layer for **KMB + CTB** now built
  from the hkbus **consolidated dataset** → `data-normalize/dataset.ts` (originally memoized in-Worker via
  `edge/static-index.ts`; **since WP0-1 that file is deleted** and the derivations are precomputed into KV/R2
  shards by `data-normalize/shards.ts`); `nearby`/`stop`/`route` dispatch ETAs per operator. **Verified in-browser/curl**:
  Central nearby = 4 CTB + 2 KMB with live ETAs; CTB stop/route detail render (yellow Citybus chip); KMB intact.
- **Same-kerb stop-merge** ([ADR-022](./08-decision-log.md)): our own cross-operator clustering
  (`data-normalize/dataset.ts` → `buildPlaces`; 30 m + landmark-name match, ≤1 member/operator) groups a
  shared KMB+CTB kerb into one `Place`. Merged stops reuse the canonical `Stop` (`sources[]` spans both
  operators); place id is self-describing `P:<id>+<id>`. `nearby` collapses, `stop`/`etas` fan out per
  operator. **Verified:** Central's "Jardine House" now one merged card; merged stop detail shows CTB(yellow)
  + KMB(red) routes with live ETAs in-browser; the distinct 10.8 m-apart "Alexandra House"/"The Landmark"
  correctly stay separate; single-stop + Favorites unaffected.
- **Route schematic line-strip** ([ADR-030](./08-decision-log.md#adr-030--route-view-as-a-vertical-schematic-line-strip-with-two-state-bus-tokens)):
  `RouteDetail.stops[]` now carries a per-stop `eta`, filled from KMB **`route-eta`** (every stop in one
  upstream call → `fetchKmbRouteEta`); `/v1/route/:id` moved onto the short live-ETA TTL (8 s then, **30 s
  since ADR-057** — at 8 s the cache hit rate was ~0% because upstream only refreshes ~1/min). The route page is a **vertical
  schematic** — fixed glass header (lens back button + RouteChip title + origin→dest subtext), seq-in-node
  rail, up to 3 upcoming times per stop, **two-state bus tokens** (`inferBusMarkers` in `@nextbus/core`,
  drop-off detection), and **auto-scroll** to the opened-from stop. CTB stays static-only (no bulk
  route-eta). **Verified in-browser** against live route 1: 25/25 stops with ETAs, tokens on arriving
  stops, auto-scroll lands on the origin stop; typecheck 7/7, Biome clean.
- **Design Workbench + app icon** (branch `design-workbench`, uncommitted): a dev-facing
  **`/workbench`** route (`apps/mobile/app/workbench.tsx`) — a live gallery of the type scale, colour
  tokens, radius/elevation, and every component in each state, driven by the real theme store (the
  "mockup system" for revising components + the rules in `docs/09`). **App icon** finalized: a
  road-sign side-profile double-decker, white-on-ink, −8° lean, centred round wheels — master
  `apps/mobile/assets/icon.svg`, assets via `scripts/gen-icons.mjs`, wired in `app.json` (incl. iOS
  light/dark/tinted), `BRAND.ink` token added. Verified: icon rasterizes correctly, web export emits
  the favicon, `expo config` validates. Deferred (needs the name): 巴士 wordmark/splash lockup.
- **Lucide icons** ([ADR-025](./08-decision-log.md)): `lucide-react-native` (+ SDK-pinned `react-native-svg`)
  behind one **`<Icon icon tone>`** primitive (`apps/mobile/components/Icon.tsx`) — `tone` is a semantic
  role resolved via `useTheme().color()`, so icons follow the livery/appearance. In use: **tab-bar icons**
  (MapPin/Route/Star/Settings), optional `Button` icon, stop-heading
  `ChevronRight`; Workbench has an ICONS gallery. **Verified in-browser** (icons re-theme on livery+mode switch).
- **Nearby is a flat list, not cards** ([ADR-026](./08-decision-log.md)): new **`StopRow`** replaces
  `StopCard` (deleted) — full-bleed, hairline dividers, heading = name + `MapPin` + "{distance} · {n} min
  walk" + chevron. Surfaces `NearbyStop.distanceM` (was unused) via new pure `@nextbus/core/geo` helpers
  (`formatDistance`/`walkMinutes`/`formatWalk`, distance rounded — ADR-008 honesty). Nearby sorts by
  distance; Favorites reuses `StopRow` (distance hidden). **Verified in-browser against live data.**
- **Floating tab bar** ([ADR-027](./08-decision-log.md)): the tab bar is now a `position:absolute`
  rounded **pill** (side + bottom margins, full border on dark / `e3` shadow on light) that **content
  scrolls underneath** — a new "layered & immersive" design principle (docs/09 §1). Geometry centralized
  in `apps/mobile/lib/tabBarLayout.ts` (`useTabBarLayout()` → safe-area `bottom` offset + `contentInset`);
  Nearby/Favorites/Settings pad their scroll content by it. Also fixed a label-descender clip (bar padding
  was shrinking the icon+label item). **Verified in mobile-emulation, light + dark.**
- **Liquid-glass material + Ink livery** ([ADR-028](./08-decision-log.md)): new **`GlassView`** primitive
  (`apps/mobile/components/GlassView.tsx`) — a translucent pane whose tint follows the appearance + active
  livery. On **web** it does **true SVG refraction**, **ported from nikdelvin/liquid-glass**
  (`apps/mobile/lib/liquidGlass.ts`): a smooth vector-SVG displacement map (gradients + blurred
  neutral-centre mask → soft rim, no pixelation) in a data-URI filter (3-pass chromatic aberration, `sRGB`)
  applied via `backdrop-filter: blur() url('…#displace') brightness() saturate()`. **Chromium-only**
  (Safari/Firefox → frosted `blur()`); **native** → `expo-blur`. Props: `depth`/`strength`/`blur`/`chroma`;
  `lens` = magnifier vs. subtle panel glass. Backs the **floating tab bar**; shown in the Workbench GLASS
  section. New **Ink** livery (`themes.ts` + `liveryInk`): ink-on-paper (light) / deep ink + indigo accent
  (dark). iOS-26 true Liquid Glass (`expo-glass-effect`) stays a deferred drop-in. **Verified in Chrome
  (Ink, light + dark):** bus chips scroll under the tab bar with a clean frosted transition (the earlier
  "white box"/pixelation is gone); lens magnifies the chips behind it.
- **Theming simplified to one Ink theme** ([ADR-029](./08-decision-log.md)): **retired the multi-livery
  axis** (Classic/KMB/Citybus/CMB/Dot-Matrix/Split-Flap). Now a single **Ink** theme in **light/dark/auto**
  (appearance only) — a monochrome "ink & paper" system: accent = ink on light, **paper on dark** (replaced
  the old indigo-on-deep-slate dark). `themes` is `Record<Mode, ThemeVars>`; `LiveryId`/`LIVERIES`/
  `DISPLAY_LIVERIES` removed; `preferences` drops `livery`; Settings/Workbench livery pickers + i18n
  `livery*`/`settingsTheme` removed; `global.css` resynced. **Verified in Chrome (light + dark).**
- **Route header refinement** ([ADR-033](./08-decision-log.md#adr-033--route-header-no-bar-background-title-morphs-into-a-pill-beside-the-back-lens)):
  `RouteHeader` dropped its full-width glass bar — the chrome now floats over scrolling content. A big
  **centred badge over `A → B`** at the top **morphs** on scroll into a **glass pill beside the back lens**
  (single travelling/scaling badge; the route label cross-fades centred-below → inline; pill glass fades in).
  Back lens + pill use a **frosted, zero-chroma** glass (not the `lens` magnifier) so high-contrast stop text
  scrolling underneath doesn't refract into rainbow fringing. Also fixed a **backdrop-filter isolation** bug —
  the pill's fade opacity had to move off a wrapper onto the `GlassView` root (now an `Animated.View`), or an
  opacity-<1 ancestor isolated the blur and it flickered on/off during scroll. **Verified in-browser**
  (expanded, mid-morph, collapsed at phone width; DOM-confirmed blur present across the fade); typecheck 7/7,
  Biome clean.
- **Fares · frequency · journey time · remarks** ([ADR-036](./08-decision-log.md), proposals P1–P3): the
  consolidated dataset's `fares`/`faresHoliday`/`freq`/`jt` are now parsed (`data-normalize/dataset.ts` →
  `RouteServiceInfo` + sectional `routeFareAtSeq`) and threaded through `/v1/nearby` · `/v1/stop` · `/v1/route`
  (boarding fare per stop, route full-fare/journey/frequency/hours). New `Fare`/`RemarkTag`/`RouteMeta`
  primitives; the parsed-but-unshown `Eta.remark` now renders (`classifyRemark` tints "Scheduled" as
  lower-confidence); Stop detail shows "every N–M min" for no-ETA routes. **Verified against the live worker**
  (route 1 → fare $6.7, ~45 min, every 10–30 min, 05:35–23:40; Nearby/Stop boarding fares); typecheck 7/7, Biome clean.
- **Research + proposals docs** (2026-06-10): a deep dive into all HK bus open data, our feature inventory/gaps,
  competitive analysis, and data-display ideas in [`docs/research`](./research/README.md); fast-win + bigger-bet
  proposals in [`docs/proposals`](./proposals/README.md). Key facts: no live GPS / no GTFS-RT. *(The third
  claim in that list — "no route polylines" — was **false**, and was corrected on 2026-08-24: the Transport
  Department has published surveyed bus-route lines on CSDI since 2021, ~97% of route-directions resolve, and
  they now ship. See [ADR-151](./08-decision-log.md#adr-151--hong-kong-does-publish-bus-route-lines-and-has-since-2021).)*
- **Search — its own page** ([ADR-037](./08-decision-log.md#adr-037--search-on-device-index-a-smart-route-keypad-and-extensible-filter-chips)):
  edge **`/v1/index`** (`apps/edge/src/search-index.ts`) ships a compact `SearchIndex` (2002 routes collapsed to
  one per operator+number+direction, 8126 stops with 1179 same-kerb places pre-merged, ~2 MB) off the shared
  memoized static index. New `DataSource.getSearchIndex()` (`EdgeClient`); the app caches it in AsyncStorage
  stale-while-revalidate (`apps/mobile/lib/searchIndex.ts`) — the first **on-device index** (ADR-007). Pure
  search/keypad logic in **`@nextbus/core/search`** (`buildRouteTrie`/`nextValidChars`/`searchRoutes`/
  `searchStops`/`routeCategories`). UI: a standalone **`app/search.tsx`** (no tab bar) pushed from a **floating
  search button** in `app/(tabs)/_layout.tsx` (Routes tab removed → tabs are Nearby/Favourites/Settings);
  header = back button + Routes/Stops segment; **`RouteKeypad`** (trie-driven valid-next-key lighting; letters
  in a scroll row above the pad), stop text search (any-locale), **`FilterChips`** (operator chips data-driven
  from the index; Night/Airport/Express predicates), recents (`preferences`). **Verified:** live `/v1/index`
  returns 2002/8126; keypad/category logic checked against real numbers (79 night, 93 airport, 137 express;
  `next("")`=digits+start-letters, `next("26")`=`0,1,3,4,5,7,8,9,M,X`). typecheck 7/7, Biome clean.
  *Not yet walked in-browser (visual pass pending).*
- **About section: "About the data" + "FAQ"** ([ADR-038](./08-decision-log.md#adr-038--about-the-data-screen-open-data-attribution--honesty-notes), proposals P10):
  two new no-tab-bar screens (shared `BackButton` glass lens), reached from an **About** section in Settings.
  **`app/about-data.tsx`** — **full-width rows (not cards)**: a **Sources** group of tappable **link rows**
  (DATA.GOV.HK / KMB·LWB / Citybus) that open the source in a **new tab** (`lib/openExternal.ts`) with an
  external-link icon, a **Licence** link row to the locale-aware **data.gov.hk terms**, and the app **version**
  (`expo-constants`) — satisfying the launch-blocking attribution requirement. **`app/faq.tsx`** — an
  **accordion** (collapsed by default, no dividers; tap to expand) owning the **freshness/honesty notes** plus a
  broader rider set: operator coverage, same-kerb merges, offline, no-live-map (no HK GPS — the *polyline* half of
  that answer is now wrong and the FAQ string needs the same correction as the note above, ADR-151), and what
  "Scheduled"/"Last bus" remarks mean. Trilingual strings in `@nextbus/i18n`. typecheck 7/7, Biome clean.
  *(The **offline** answer — `faqOfflineA` — predates ADR-058 and now **understates** what the app does: the
  shell opens offline and the last-seen arrivals replay, labelled stale. Refresh the three locale strings.)*
  **Verified in-browser** (all three screens render; FAQ expand/collapse works; Settings → both rows).
- **Precompute → KV/R2: the dataset leaves the request path** ([ADR-055](./08-decision-log.md#adr-055--content-addressed-precompute-to-kvr2-the-dataset-leaves-the-request-path), WP0-1):
  the Worker no longer builds the 8.3 MB index in-request. A **daily GitHub Action**
  (`.github/workflows/dataset.yml` → `apps/edge/scripts/build-dataset.mts` + `publish-dataset.mts`) does the
  fetch, the normalization and the ADR-042 clustering, then writes **content-addressed** shards — KV
  `place:<hash>:<id>` · `alias:<hash>:<stopId>` · `route:<hash>:<id>` · `geo:<hash>:<cell>`, R2
  `builds/<hash>/search-index.json` + `manifest.json` — and flips the single mutable **`build:current`** key
  **last**, so a half-written crawl is unreachable and a rollback is one key write. Every endpoint reads
  through the new **`DatasetSource`** seam (`apps/edge/src/dataset.ts`), which has a KV implementation and an
  in-isolate fallback so `pnpm dev:edge` still needs no remote state. Shard shapes are pure functions of a
  `StaticIndex` in **`packages/data-normalize/src/shards.ts`**, so the publisher and the fallback agree by
  construction. **`GET /v1/health`** returns `{ok, dataset:'kv'|'inline', buildHash, datasetBuildsThisIsolate}`
  — that counter must be **0** in production, and `apps/edge/test/dataset-kv.test.ts` sweeps every endpoint
  against a seeded build and asserts it. **Measured:** cold `/v1/nearby` **3.97 s → 0.74 s**, warm **6 ms**;
  the build emits **10,118 places · 6,351 aliases · 3,653 routes · 486 cells** (14,072 stops), ≈**20.6k KV
  keys**. **Wire change worth knowing:** `/v1/stop/:id` returns route `service` **without `patterns`**
  (summary tier — `fareFull`/`journeyMin`/`headway`/`hours`); `/v1/route/:id` keeps the full per-day-type
  profiles. Duplicating `patterns` into every place a route touches was **54 MB of an 82 MB build** and
  nothing on the Place screen reads it. **Deleted:** `apps/edge/src/static-index.ts`, the Worker `scheduled`
  handler, and `[triggers] crons`. **New:** `apps/edge/src/{dataset,env,tiles,eta-cache}.ts` + `bindings.d.ts`.
  **Not done:** the shards are still derived from the hkbus consolidated dataset (own crawl = backlog); the KV
  namespace id in `wrangler.toml` is a **placeholder**; the pipeline has **only ever run against
  Miniflare-local KV/R2** (verified end-to-end there), never real remote resources — no Cloudflare auth here.
- **Basemap → HK Lands Department** ([ADR-049](./08-decision-log.md#adr-049--the-basemap-is-the-hk-lands-departments-self-cached-with-labels-as-a-per-locale-overlay), WP0-2 — the decision was recorded 2026-07-26 and is **now implemented**):
  `components/MiniMap.tsx` names **no tile host**. It goes through **`apps/mobile/lib/tileSource.ts`** (a
  `TileSource` interface + `landsdTileSource`) to our own Worker routes **`/v1/tiles/basemap/:z/:x/:y.png`**
  and **`/v1/tiles/label/:lang/:z/:x/:y.png`** (`apps/edge/src/tiles.ts`, 12 h TTL, deliberately overriding
  LandsD's `cache-control: private` so a shared cache can actually work — caching is expressly permitted by
  the CSDI licence). Two raster layers stack: a **language-free basemap** plus a **label overlay chosen by
  `useLocale()`**, so switching language relabels the map with no restyling. Attribution obligations are
  satisfied — a self-hosted `apps/mobile/assets/landsd-logo.png` on the map face plus a **linked** "Map from
  Lands Department" notice (the mistake the old plain-text OSM credit made). The two pre-migration fixes the
  backlog asked for are **moot**: the OSM credit is gone and there is no `TILE_URL`. Dark mode still uses the
  CSS invert filter (`TileSource.invertForDark`) — LandsD's raster service has no dark variant.
  **Verified in the running app** on a multi-pole Mong Kok place.
- **Service worker + offline PWA** ([ADR-058](./08-decision-log.md#adr-058--offline-is-a-service-worker-a-persisted-query-cache-and-a-remembered-fix--not-a-new-data-tier), WP0-3): new
  `apps/mobile/workbox.config.mjs` + `apps/mobile/scripts/build-web.mjs`, run as
  **`pnpm --filter @nextbus/mobile build:web`** (`expo export -p web` then `generateSW` over the output — one
  command, because a precache manifest generated against a different build is worse than none).
  `lib/serviceWorker.ts` registers `/sw.js` on **production web only** — never in dev, where a stale worker
  intercepting Metro is a genuinely nasty bug. Strategies: **precache** the hashed app shell (**59 files,
  ~10.6 MB**); **`/v1/index`** stale-while-revalidate; **live ETA endpoints network-first with a 4 s timeout**
  (never cache-first — a bus that left four minutes ago is worse than no answer, ADR-008); **tiles**
  cache-first and **never prefetched**. `providers/QueryProvider.tsx` is now a **`PersistQueryClientProvider`**
  over an AsyncStorage persister (24 h, **successes only**). `snapFix` (**25 m** grid) — **WP2-6, landed
  early** because the offline acceptance needs a stable query key, and moved into
  **`packages/core/src/geo-snap.ts`** by Wave 2. `lib/useLocation.ts` remembers the last fix and returns `stale: true`
  when it uses it; Nearby then shows the new `lastKnownLocation` string instead of the app name.
  **Verified:** with **both** the static server and the edge Worker killed, a cold load of `/search` opened
  the app and searched from cache, and `/v1/nearby` was replayed from the SW cache **with its original
  `observedAt` intact**. **Not verified:** the Nearby *screen* offline — Chrome's geolocation in this
  environment resolves outside Hong Kong, so the **data path** was verified instead of the screen.
- **Per-pole ETA coalescer + 30 s TTL** ([ADR-057](./08-decision-log.md#adr-057--live-eta-ttl-is-30-s-and-every-upstream-call-is-coalesced-per-pole), WP0-4): new
  **`apps/edge/src/eta-cache.ts`** — an isolate-level cache keyed per *upstream call*, so a pole is fetched
  **once per 30 s per isolate** no matter how many concurrent requests want it, and the second caller awaits
  the first caller's promise rather than opening a connection (the fan-out is throttled by a
  6-simultaneous-connection ceiling, so a duplicate call displaces a real one). **Failures are not cached** —
  the entry is evicted and the caller gets a fallback, so an upstream blip degrades a card instead of erroring
  a screen. **`ETA_TTL_SEC = 30`** replaces the old 8 s (ETAs) and 10 s (nearby): at 8 s the hit rate was ~0%
  because upstream only refreshes ~1/min. The KMB bulk `route-eta` feed is coalesced too.
  **`apps/edge/test/eta-coalescing.test.ts`** proves `/v1/nearby` at a 20-pole coordinate issues *exactly*
  distinct-pole-count upstream calls, and that two concurrent requests issue one set.
- **Tests: there is a suite now.** `apps/edge` runs **`@cloudflare/vitest-pool-workers`** — real workerd with
  simulated KV/R2. As of Wave 2 that is **48 tests** across `dataset-kv` · `eta-cache` · `eta-coalescing` ·
  `tiles` · `search-index` · `wire-conformance`; `packages/core` has **525** (the corpus) and `apps/mobile`
  **12** (the preferences migration — its `stopName` and `geoSnap` suites became corpus rows when those
  modules moved to `core`). Root **`pnpm test`** runs all three, and
  `.github/workflows/dataset.yml` runs typecheck + tests *before* it is allowed to touch KV.
  **Gotcha worth remembering:** root `package.json` now pins `pnpm.overrides.esbuild = "0.27.3"`. `.npmrc`
  sets `node-linker=hoisted`, so wrangler's exact-pinned esbuild and vitest's newer one fought over the single
  hoisted platform binary and `wrangler dev` died with
  `Host version "0.27.3" does not match binary version "0.28.1"`.
- **Upstream data bug found while precomputing every route:** the consolidated dataset declares `serviceType`
  as a string, but a minority of entries carry a **number**, which crashed `localeCompare`.
  `packages/data-normalize/src/dataset.ts` now coerces with `String(...)`. The old per-request path had only
  ever touched the string-typed majority — precomputing *everything* is what surfaced it.
- **The wire contract — WP1-1** ([ADR-052](./08-decision-log.md#adr-052--the-wire-contract-zod-is-the-single-declaration-types-erase-and-the-schema-stays-additive-safe)):
  new **`packages/contract`** holds the Zod schemas that are the **single declaration** of every shape crossing
  the network (`src/wire/{primitives,stop,route,eta,detail,search,responses}.ts`), plus the OpenAPI 3.1
  assembly (`src/openapi.ts` → committed **`openapi.json`**, 6 paths · 28 component schemas). No
  `zod-to-openapi`: OpenAPI 3.1's Schema Object *is* JSON Schema 2020-12, which Zod 4 emits natively.
  `packages/core/src/types.ts` + the three search shapes are now **`z.infer` re-exports imported with
  `import type`**, so `types.js` emits `export {};` and **zod never enters the client bundle** — `core`'s
  runtime dependency list stays empty, which is what keeps it hand-portable to Swift/Kotlin.
  **The one decision that makes the schema adjustable** is `WIRE_JSON_SCHEMA_OPTIONS` in
  `src/json-schema.ts`: it strips `additionalProperties: false` from the emit, so adding an optional field is
  a deploy rather than a migration — otherwise a strict generated decoder on an already-installed phone would
  reject any payload containing a field it didn't know. Closed enums carry `x-unknown-tolerant` so a fourth
  operator can't brick deployed clients. **Three gates, each verified to fail on an injected violation:**
  the type-only boundary check (`packages/core/scripts/check-type-only-contract.mjs`), the response-conformance
  suite (`apps/edge/test/wire-conformance.test.ts` — asserts responses satisfy their schema **and carry no
  undocumented field**), and the OpenAPI staleness check
  (`packages/contract/scripts/check-openapi-current.mjs`). All three run under `pnpm test`.
  **Verified:** typecheck 8/8 · **22 edge + 17 mobile tests + both script gates** · Biome clean (only the 7
  pre-existing findings) · **`apps/mobile` diff vs `main` is empty**, the WP1-1 acceptance criterion.
  **The conformance gate found a real bug on its first run:** `/v1/nearby` used
  `Number(url.searchParams.get('lat'))`, and `Number(null)` is `0` — so a request with *missing* coordinates
  was served as 0, 0 and returned an empty list with a **200** instead of a 400. Fixed.
  **Known-wrong-but-faithful** (left alone deliberately; WP1-1 changes no shapes — see ADR-052): errors are
  `{error}` not `{code, message, retryable}`, and `Route.service` is served at two fidelities under one type.
- **Wave 1 complete — WP1-2 · WP1-3 · WP1-4 · WP1-5** (ADR-051 · ADR-059 · ADR-060), built by four agents in
  parallel worktrees and integrated one at a time:
  - **`packages/ports`** — the six platform seams (`KeyValueStore`, `LocationProvider`, `LocaleProvider`,
    `LinkOpener`, `Clock`, `TileSource`) as **declaration-only** interfaces; `ls packages/ports/src` is the
    iOS/Android porting checklist. Imports nothing, so ports take domain types as *type parameters* —
    `TileSource<LocaleId, ImageAsset>`. `apps/mobile/lib/tileSource.ts` now **binds** the port rather than
    re-declaring it, so the compiler checks the equivalence. **Nothing is wired to the other five yet** — that is
    Wave 2/3, one adapter at a time.
  - **The id grammar** — one parser in `packages/core/src/ids.ts` (not in `contract`, because `core/src/eta.ts`
    needs it and ADR-052's type-only gate forbids that edge at runtime); ABNF + a 60-row corpus in
    `packages/contract/src/ids/`. The plan listed **8** ad-hoc parse sites; a grep found **12**. All drained —
    **the allowlist is empty** — and the gate is keyed on file + snippet, not line numbers, which had already
    drifted.
  - **The boundary engine** — `layers.json` is the single declaration, generating both the dependency-cruiser
    ruleset and `biome.json`'s overrides, with drift gated. **13 injected violations, every gate fires**,
    including the two transitive cases. Two tools because neither suffices: the cruiser sees paths, `import type`
    and reach; Biome is textual and catches platform globals that need no import.
  - **The fixture corpus** — `@spec <module>#<export>` + `scripts/check-spec-coverage.mjs`, **36 rules, 274
    language-neutral JSON cases, 100% branch coverage gated**, both rot directions checked, 18 named boundary
    rows asserted by name. This is the equivalence mechanism for the *hand-ported* half that no schema can cover.
  - **Two real bugs fixed as a result.** `formatClock` used `toLocaleTimeString`, whose output depends on the
    host ICU build *and the device timezone* — a rider abroad saw their own local time on a Hong Kong board; now
    computed arithmetically from a fixed HK offset, and the kernel bans the `toLocale*` pattern. And
    **`inferBusMarkers` could drop a bus entirely** — a stale departed reading acted as its successor's
    predecessor, so a bus one minute away vanished from the route view; departed readings are now discarded
    before the discontinuity scan. Six further defects are recorded as `knownDefect` corpus rows.
  - **Verified:** typecheck 9/9 · 22 edge + 88 mobile + 282 core · 4 script gates · 13 boundary self-tests ·
    100% `core` branch coverage · Biome at the 7 pre-existing findings. WP1-2 also drove the Worker by `curl`
    and walked the PWA in a browser.
- **One pole published twice is one boarding point; two real poles get a compass side** — **WP5-11 + WP5-10**,
  both 2026-07-31 on `wave5-followups-v1`
  ([ADR-071](./08-decision-log.md#adr-071--what-counts-as-one-boarding-point-and-what-a-rider-is-told-about-two)).
  `foldDuplicatePoles` + `SAME_POLE_MAX_SEPARATION_M` = **2 m** (`packages/data-normalize/src/dataset.ts`)
  fold a cluster's poles onto **boarding points** where a rider could not possibly tell them apart — same
  operator, the same name in **all three locales**, complete-linkage separation ≤ 2 m; the other id rides the
  wire as `StopDetailPole.aliasIds` and stays a valid favourite key **for ever**. `poleSideOctants` +
  `POLE_SIDE_MIN_SEPARATION_M` = **10 m** (`packages/core/src/stop-detail.ts`) put a **compass side** on a
  heading — "Citybus · North side" / 「九巴 · ND126 · 東面」 — but **only** where two poles of one place print
  the same text and sit far enough apart for a side to mean something; `core` returns the octant and
  `@nextbus/i18n`'s eight `poleSide*` keys supply the word (ADR-054). `initialBearingDeg` moved out of the
  pipeline into `packages/core/src/geo.ts`, **verified bit-identical over 18 430 real coordinate pairs**
  before the switch, because those bearings feed the clustering spread cap.
  **Effect on the rebuilt build `1ccad7436a8df480`:** 80 poles folded across 75 places, members 6 354 →
  6 274, duplicate pole headings **567 → 496 places**, 226 places gaining a side and 9 892 rendering exactly
  as before — while `placeByStopId` keeps **6 354** keys, so **not one id stopped resolving**. TN507
  (22.88 m), TN581 (19.01 m) and ND126 (35.35 m) provably stay two members. Tests **977** (core 768 · edge
  106 · api-client 47 · mobile 36 · web 20); corpus 86 groups · 726 cases · 3 `knownDefect`; `core` still
  100 % on all four thresholds.
  - **Driven, not merely tested.** `pnpm dataset:build` → `pnpm dataset:publish --local` → `pnpm dev:edge`
    with `/v1/health` reporting `"dataset":"kv"`, `"buildHash":"1ccad7436a8df480"`,
    `datasetBuildsThisIsolate: 0` (the ADR-055 production invariant). Then in a browser against that Worker:
    **Peaksville** two Citybus poles that both read bare "Citybus" now read **North side / South side** and
    the map dots agree; **Cheerful Park** reads **"KMB · ND126 · East side"** (20 routes) and **"· West
    side"** (W3) while "Citybus" and "KMB · ND127" are untouched, and in 繁體中文 「九巴 · ND126 · 東面」/
    「· 西面」; **Tin Shui Wai Park** now prints **three** headings where it printed four, with **269D once**,
    live at 2 min. Locale switched through the app's own Settings picker, never by poking a store; console
    clean.
  - **The favourites proof, stated concretely because it is the requirement that outranked the feature.**
    Read the **real** `localStorage['nextbus.preferences']` (12 genuine favourites present),
    **read-modify-write** appended `KMB:FADDB1E247E62936|KMB:106:inbound:1` — a key on a pole this change
    **merged away** — opened `/favorites`, and the card rendered **A Kung Ngam Road, Chai Wan Road** with
    **`106 → Wong Tai Sin  7 min`** under it. Then removed the two test keys the same way and confirmed the
    rider's **12 favourites are back exactly as found**. Backed at three lower levels too: `allAliases` derived from
    `placeByStopId` (6 354 keys), `apps/edge/test/pole-merge.test.ts` resolving `/v1/stop/<folded id>` for
    **both** ids of the folded pair inside workerd, and `curl` showing 11 of 11 readings matching a row
    (**0** matching none) plus a `/v1/live` delta carrying the folded pole's id.
  - **Tested but not driven:** the four `pole-merge` assertions that pin the id-spelling rule (they run the
    real kernel merge over real Worker responses in workerd, one set of readings off a real `/v1/live`
    socket, and **all four were watched failing** against the pre-fix tree — including the merge returning
    `undefined` for a route boarding only at the folded pole), and the two `poleSideOctants` guards, watched
    failing by building the rule without them.
  - **The measurement is the finding, and it rewrote its own work package.** WP5-11 assumed a distance gap
    between "one pole published twice" and "two genuine berths": **516** same-operator same-name member pairs
    run **continuously 0 → 31 m**, the two-berth stands sit *inside* that continuum, and route-disjointness
    discriminates nothing (**24 of 464 overlap**, 8 of them in the nearest band). So the row's original
    acceptance — *"no place shows two identical headings"* — is unachievable, and it was **reworded with the
    work stopped** rather than quietly failed after shipping.
- **An arrival is a line at a kerb, not a line at a place** — **WP5-9**, 2026-07-31 on `wave5-followups-v1`
  ([ADR-072](./08-decision-log.md#adr-072--an-arrival-is-a-line-at-a-kerb-not-a-line-at-a-place)).
  `dedupeEtas` keys on **`operator|routeNo|bound|stopId`** (`etaBoardingKey` = `etaLineKey` + the pole, both
  exported from `@nextbus/core`), so a line boarding at two poles of a place publishes **one reading per
  pole** on `/v1/etas/:id`, on `/v1/nearby` and in the `EtaHub` frames. Two service-type variants at *one*
  kerb still collapse to the soonest (Citybus 969 is listed three times at one pole) — nobody chooses a
  timetable variant and everybody chooses a kerb, which is one rule seen twice rather than two. `/v1/stop/:id`
  now builds rows with `eta: null` and calls **`applyLiveEtasToStopDetail`**, so the HTTP payload and the live
  merge are **one rule** where there had been two that must agree; a row with no exact `(pole, routeId)` match
  takes the soonest reading for its own line **at its own pole**, and the fallback never crosses a kerb, so
  `row.eta.stopId === row.stopId` is structural rather than a fixture's luck. `stopCardView` collapses back to
  one row per line **before** the cap, because a compact card has no kerb heading and `NearbyStop.routeCount`
  counts rider *lines*. Additive per ADR-052 §5: no field added or removed, only an array's cardinality, plus
  four descriptions that now say so. Tests **1 008** (core 785 · edge 116 · api-client 47 · mobile 38 · web
  22, from 977); corpus 88 groups · 742 cases · 19 named boundary rows; `core` still 100 % on all four
  thresholds. **The build hash does not move** (`1ccad7436a8df480` reproduced byte for byte), so no publish.
  - **Driven in a browser and against live feeds.** **Fu Kin Street** (`/stop/P:GMB:20015724+GMB:20015749`,
    where GMB 68K really does board at both kerbs): **before**, the first kerb's 68K row printed *"every
    7 – 9 min"* — the **static timetable band, i.e. no arrival at all** — while the second kerb read **3 min**;
    **after**, the two rows read **9 min** and **4 min** (*Scheduled*), both real. Post-fix `/v1/etas` carries
    `GMB:68K:outbound:2007762 @ GMB:20015724` **and** `…:2007765 @ GMB:20015749`, and over **all 37** places
    with a two-pole line `/v1/stop` has **0** rows whose reading names another pole (**1 before** — a row at
    `GMB:20001114` holding a reading stamped `GMB:20009421`, Hiram's Highway opposite Marina Cove: a bus shown
    at a kerb it was not coming to *and* nothing at the kerb it was). The compact card was rendered from the
    running worker's `/v1/nearby` and printed `68K → Julimount Garden 3 min` with **"+1 more"** (the hidden
    line being 68S, which had no reading) — truthful in both halves. Favourites was exercised the same way as
    ADR-071's proof: read-modify-write on the **real** `localStorage['nextbus.preferences']` (12 genuine
    favourites), keys appended on **both** kerbs, then the original 777-byte string restored **verbatim** and
    confirmed. Payload measured pre/post against live feeds ~90 s apart with a cache-busting query and a
    `dataTimestamp` fingerprint, the pre-fix tree confirmed live before each pair: **`/v1/etas` unchanged at
    all eight heaviest interchanges** (Victoria Park's 113 lines have no line at two poles), and the growth is
    on `/v1/stop` from the variant fallback — **+942 B on Victoria Park's 58 kB**, **+1.1 %** over 13 places.
    `pnpm dataset:build` reproduced `1ccad7436a8df480`; `/v1/health` held `"dataset":"kv"` with
    `datasetBuildsThisIsolate: 0` throughout (local only, never remote).
  - **Tested but not driven:** the 10 assertions in `apps/edge/test/eta-per-pole.test.ts` (Tin Shui Estate with
    the Marina Cove board on its second pole, through `fetchConsolidatedIndex` → a seeded KV build in workerd →
    `worker.fetch`, its live-merge cases reading off a **real `/v1/live` socket through the real `EtaHub`**) —
    **6 of them watched failing** against the pre-fix tree; the kernel key's 10 new assertions and the fallback
    row, each watched failing; and the new required boundary row, watched failing by renaming the case. The
    card's two rows were **measured in both renderers** rather than argued about, since `apps/web`'s and
    `apps/mobile`'s projection suites replay the group (web 20 → 22, mobile 36 → 38): with the collapse
    removed, the live Fu Kin Street card printed `68K` **twice** and said **"+0 more"** while 68S was hidden,
    and at `maxRows: 2` it was one route number printed twice.
- **Docs:** plan `01–10`, the full ADR set in [`docs/08`](./08-decision-log.md) (Wave 0 adds **055** ·
  **057** · **058** and implements **049**), research + proposals sets, `CLAUDE.md` / `AGENTS.md`,
  pre-commit docs-check skill + hook.

## 🚧 Not done yet / known limitations
- 🟠 **A defect in the conformance walker now relaxes both renderers at once** (WP6-1,
  [ADR-083](./08-decision-log.md#adr-083--a-component-spec-is-data-with-five-words-and-the-projection-is-what-pins-it)).
  `project()` in `packages/ui-spec` is one declaration of what a component must show, replacing an
  `expectedText` that was duplicated on purpose. That trade is deliberate and ADR-069 decision 7's rule is
  *refined, not reversed* — the declaration is shared, the reading is not — but the residual is real: exact
  equality catches a wrong **spec**, and nothing but the walker's own 21 tests catches a wrong **walker**.
  Its fixtures are abstract on purpose so it cannot quietly acquire this app's assumptions.
- 🟡 **`ui/*.spec.json` is one more thing a native repo must vendor, and vendoring is still unsolved.** The
  hole was already the one gap in the corpus-rot story; WP6-1 widens it rather than changing it, and a stale
  copy still yields a **green** suite pinning a rule that has moved. `packages/contract/README.md` §7 says so
  where the reader meets it, and adds the thing a porter would otherwise get wrong: **a state marked
  `knownDefect` is a target neither renderer meets**, not behaviour to copy. **WP6-9 must not start before
  this is answered** — unchanged from ADR-075, with more surface.
- 🟡 **`StopRow`'s spec declares three of its five states `unenforced`, and one a `knownDefect`.** `loading`,
  `stale` and `offline` cannot be observed from one card — a skeleton belongs to the list screen, staleness is
  opacity rather than text, offline is indistinguishable from stale without knowing whose network failed.
  **WP6-2 closed the screen-level half of all three** (Nearby declares and drives `loading` and `stale`;
  `offline` stays `unenforced` there too, honestly, because it is textually identical to `stale`). `empty` is
  still the target sentence both renderers fail (**WP6-4**).
- 🟠 **The RN screen suite needs six mocks, two of which are platform modules rather than seams** (WP6-2).
  `expo-router` cannot load outside Metro, the safe-area context wants an irrelevant provider, and `useLocale`
  reaches `expo-localization` → `expo-modules-core` → `__DEV__`, a Metro global jsdom does not have. Each is
  the smallest replacement the screen uses, and the locale is *pinned* rather than defined away because the
  corpus fixtures are `en`. The cost is real and worth restating: the more of a screen's environment a suite
  replaces, the less of the real screen it measures.
- 🟠 **The native `denied` variant is unobservable in both suites.** A native build offers *"open Settings"*
  where the web offers *"retry"* when the OS will not prompt again, and `Platform.OS` is `web` under both
  `react-native-web` and the DOM. Declared as an invariant on the spec's `retry` slot so it is visible rather
  than discovered; the first suite that could assert it is **WP6-9**'s.
- 🟡 **No spec asserts an a11y *role* per slot**, on either surface. The two renderers reach the same
  accessible role by different means (`<button>` versus `div[role="button"]`), and associating an element with
  a slot name is something the format cannot yet do. What *is* enforced is structural — no nested tap targets
  — and since WP6-2 that is measured in a browser as well as in jsdom. Owner: unassigned, and it wants a
  format change rather than a screen.
- 🟠 **`apps/web` renders seven "coming soon" placeholders, and that is the honest state of Wave 6** (WP6-0,
  [ADR-082](./08-decision-log.md#adr-082--the-web-shell-before-the-web-screens-a-router-over-a-declared-destination-set-and-one-pwa-policy-for-two-apps)).
  Nearby is the **only** ported screen; `/favorites` (WP6-4), `/settings` (WP6-7), `/search` (WP6-5),
  `/stop/:id` (WP6-3), `/route/:id` (WP6-6), `/about-data` and `/faq` (WP6-7) are placeholders that name their
  owner, and a test requires every unported destination to have one. `pnpm dev:web` — the Expo PWA — is
  still the complete app and is still what WP0-5 ships. **A screenshot of `apps/web` will misrepresent the
  project unless it is Nearby.**
- 🟠 **`apps/web/src/shell/ShellPreferences.tsx` is scaffolding held to no spec, and only a name keeps it
  honest.** It exists because WP6-0's acceptance requires *"switches locale"* to be something that was run,
  and the Settings screen belongs to WP6-7. **WP6-7 must delete this file**, not extend it. If WP6-7 slips,
  an unspecified rider-facing surface ships. There is no gate; this row is the mechanism.
- 🟡 **Two of WP6-0's tests read `apps/mobile`'s source, and both die at WP6-8.**
  `apps/web/test/shell-parity.test.ts` is what binds the destination set and ADR-058's four cache numbers
  across the two shells, and it is deliberately temporary — after `apps/mobile` retires, the destination set
  is declared in one place and compared against nothing until WP6-9 gives it a second reader. That is
  ADR-075's own *"between WP6-8 and WP6-9 there is exactly one renderer measured against the spec"* risk,
  arriving early and in the shell rather than in a screen.
- 🟡 **WP6-4 inherits a hoist it does not currently own in the plan:** ADR-062's versioned favourite-key
  migration lives in `apps/mobile/lib/preferences.ts`, and the web shell deliberately does **not** model
  favourites so that it cannot be a second implementation of it. Porting Favourites means moving that
  migration to a home both renderers call — a WP4-0-shaped hoist, its own commit, and the one part of Wave 6
  where getting it wrong loses a rider's curated data rather than a rendering.
- 🟡 **A brief light flash before `apps/web`'s bundle parses.** The appearance class is applied by
  `main.tsx` before the first render, but the stylesheet paints `bg-bg`'s light value while the module is
  still loading. The usual fix — an inline `<script>` in `index.html` reading localStorage — would be a
  second declaration of the storage key and of what `auto` means, in a file no gate reads. Accepted; the
  service worker reduces the window to a frame or two once installed.
- **Not deployed** (WP0-5). **CI now exists** — `.github/workflows/ci.yml` runs typecheck · lint · test ·
  `wrangler deploy --dry-run` · `git diff --exit-code` on a clean checkout for every PR and every push to
  `main`, needing no credentials — but there is still **no Cloudflare Pages deploy and no domain**, so nothing
  is reachable outside a dev machine. It needs a real domain **and** a Cloudflare account, and **this
  environment has no Cloudflare auth at all** — hence the placeholder KV namespace id in `wrangler.toml`, the
  commented `[[routes]]` block beside it, and the fact that `dataset:publish` has only ever been exercised
  against Miniflare-local KV/R2. The workflow's deploy job is written out in full and **inert** until the
  `DEPLOY_ARMED` variable is set, so arming it is a settings change rather than a new file.
- ✅ **Closed 2026-08-03 by WP5-6** ([ADR-076](./08-decision-log.md#adr-076--the-live-engine-is-selected-by-the-environment-and-the-default-stays-poll)), kept for the history:
  *"`/v1/live` is unreachable from a real build"* — the server, the transport and its reconnect policy all
  existed and were tested, and `EXPO_PUBLIC_LIVE_TRANSPORT` / `VITE_LIVE_TRANSPORT` were documented in four
  places and read by **nothing**. Both app shells now select `poll` | `socket` from the environment through
  one shared declaration (`live/select.ts`), with `_LIVE_URL` wired alongside it; **the default is still the
  poll emulator**, so this changes what is *possible* rather than what ships. Two things worth carrying
  forward: selecting `socket` is what un-latches the review's five `eta-hub.ts` findings, and what stands
  behind them now is WP5-5's corpus driving the real Durable Object over a real socket (ADR-076 lists all
  three mitigations); and **`socket` in `apps/web` is inert until WP5-7**, because no screen there
  subscribes. The `.context/wave5/review/VERDICTS-do.md` this bullet used to point at **is not in this
  workspace** — it was written in another worktree — so the durable record is ADR-056 decisions 13–19.
- ✅ **Closed 2026-07-31 by WP5-9** ([ADR-072](./08-decision-log.md#adr-072--an-arrival-is-a-line-at-a-kerb-not-a-line-at-a-place)),
  kept for the history: *"a place publishes at most one reading per line, but now renders a row per pole"* — so
  the second kerb's row read "no reading right now" while a bus was genuinely due there (at Fu Kin Street it
  read the **static timetable band**, *"every 7 – 9 min"*, while a 68K was nine minutes out from that very
  kerb). `dedupeEtas` keys on the pole now, so both rows carry their own bus, and *"which reading belongs to
  which row"* is one kernel rule serving both `/v1/stop` and the live merge instead of two that had to agree.
  **Two residuals it leaves are below**: a rider starring one line at *both* kerbs still sees one Favourites
  row, and `stopCardView`'s collapse now depends on producers sorting soonest-first for *value* as well as
  order.
- ✅ **Closed 2026-08-05 by WP6-4b** ([ADR-090](./08-decision-log.md#adr-090--a-mustnot-a-component-cannot-satisfy-is-a-statement-about-its-producer)),
  kept for the history: *"a rider who stars one line at both kerbs of a place sees one Favourites row"*.
  `favouritesView` builds its own rows now, so the compact card's collapse-to-one-row-per-line — right for a
  card summarising a place, wrong for a list the rider curated — no longer applies to a rider's explicit
  choice. **The per-row kerb label this row asked for was built and then declined on a measurement:** across
  five HK neighbourhoods not one line published at two kerbs of a place had *distinct* printed codes, and it
  cannot, because a place's poles are clustered by sharing a name and the code is part of the name. So the
  rider gets both buses and the kerbs stay unnamed on the card, with ADR-080's ladder one tap away on Place
  detail. Declared as the spec's `bothKerbs` state, measurement included.
- 🟡 **`stopCardView`'s "keep the first" depends on every producer sorting soonest-first, and none is enforced
  to** (pre-existing, sharpened by WP5-9). `/v1/nearby`'s schema says sorted, `stopArrivals` sorts,
  `applyLiveEtasToNearby` sorts, Favourites sorts. The `maxRows` cap already had this dependency, so the
  collapse adds no new risk — but a producer that stopped sorting used to merely reorder rows and would now
  silently show the **later** bus of a line. A comparator in `soonestPerLine` or a gate on the producers would
  fix it. Owner: unassigned, and **WP5-7 has now added that next producer without closing it** — honestly
  rather than by claiming otherwise: `stopEtasBatch` delegates to `stopArrivals`, the one producer that
  sorts, and `apps/edge/test/etas-batch.test.ts` asserts both that an entry is byte-identical to
  `/v1/etas/:id` and that its readings are soonest-first. So the new producer cannot disagree by
  construction, and the *general* rule — a comparator in `soonestPerLine`, or a gate over the producers —
  is still nobody's.
- ✅ **Already closed, and this bullet was stale** — noticed while WP5-4 edited the file. The claim was that
  `apps/edge/test/wire-conformance.test.ts`'s `fetch` stub ended `return realFetch(input, init)` and so could
  leave the sandbox. It does not: the stub **throws** on an unrecognised URL, with a paragraph naming all
  three consequences (the WP5-9 flake, an upstream that answers *plausibly* making the fixtures stop being
  the thing under test, and CI having no HK network path at all). Kept as a correction rather than deleted,
  because a status doc that carried a fixed item for a wave is the same failure as one that omits a broken
  one.
- ✅ **Closed 2026-07-31 by WP5-10 + WP5-11** ([ADR-071](./08-decision-log.md#adr-071--what-counts-as-one-boarding-point-and-what-a-rider-is-told-about-two)),
  kept for the history: *"two poles of one place can wear identical headings"* — Tin Shui Wai Park's two
  members both printed the stop code TN510, so 269D rendered twice under labels that looked the same. Both
  halves shipped: the pairs that are **one pole published twice** are folded onto one boarding point, and the
  rest get a **compass side** where the poles are far enough apart for one to mean something. **The residual
  is real and owned:** 141 pairs across 115 places sit 2–10 m apart — too far to fold, too close for a side
  (**WP5-12** below).
- ✅ **Closed 2026-08-05 by WP6-4b** ([ADR-090](./08-decision-log.md#adr-090--a-mustnot-a-component-cannot-satisfy-is-a-statement-about-its-producer)),
  kept for the history — and the useful part is *why it took a wave*: the sentence lived in `StopRow`'s spec
  as a `mustNot` that the **card could not satisfy**, because the row was never built. `favouritesView` emits
  one per saved route now, with the published timetable or a dash on its right. What follows was the state of
  it (found by WP5-11,
  `favourites.spec.json`'s `a-saved-route-with-no-reading-renders-an-empty-card`, whose `why` records what
  its `expect` becomes when fixed). `favouritesView` keeps only rows carrying an `eta` and drops the rest,
  so a peak-only service shows a card with a name and nothing under it (269D:3 at Tin Shui Wai Park, tested
  at 22:55; the row *was* matched — fare 18.5 present by `curl`). The consequence that matters is
  diagnostic: **an empty card cannot be told from a broken favourite key by eye**, which is why WP5-11's
  favourites proof rests on a route with a live arrival instead. The fix is a change to what a card is built
  **from** — a row per saved route, with the three-way readout `PlaceRouteRow` already has — not a patch at
  the render site, which is why the hoist came first.
- ✅ **Closed by Wave 5, kept here for the history: a raw upstream URL literal in a screen was invisible to
  both tools.** `pnpm boundaries` checks the *import graph*, and `fetch('https://data.etabus.gov.hk/…')`
  imports nothing, so golden rule 2 was encoded only as `view` ✗→ `adapters` — recorded in Wave 1 and owned by
  nobody for four waves. The mechanism, not a promise: `scripts/check-view-transport-free.mjs` in the
  `boundaries` chain, five source patterns over five policed directories, with the live tree as its last
  selftest scenario. Its allowlist matcher was itself one of the review's findings, so the selftest now has
  four allowlist cases including the over-match. Still open in the same family: `packages/ui/preset.js` and
  `global.css` sit outside the policed `src` directories.
- ✅ **Closed 2026-08-03 by WP5-4** ([ADR-073](./08-decision-log.md#adr-073--a-failed-board-is-not-an-empty-board-per-pole-eta-failure-on-the-wire)), kept for the history:
  *"an upstream outage reads as 'no buses', on both the socket and HTTP"* — `coalesce` took a `fallback` and
  every ETA call site passed `[]`, so a **rejected** upstream board resolved to an empty list and the call
  succeeded. `/v1/etas/:id` served `200 []`, and both engines then did the only thing available to them with
  readings that are no longer there: reported every one `gone`. The rule was written down twice, enforced
  twice, and defeated one layer below both copies. `coalesce` has no `fallback` any more; `/v1/etas/:id`
  answers `{ etas, failed }` (a **breaking** wire change, `CONTRACT_VERSION` 2.0.0, taken now because the
  deprecation window is free until WP0-5); and `retainFailedPoles` in the kernel is the one rule both
  engines apply to it. **Residual, and it is real:** `/v1/nearby` and `/v1/stop` still cannot say it, so a
  Nearby card and a Place screen's *first paint* still read as "no buses" during an outage — see the
  🟡 bullet below and **WP5-13**.
- ✅ **Closed 2026-08-03 by WP5-13** ([ADR-077](./08-decision-log.md#adr-077--a-card-can-say-we-could-not-ask-and-a-failure-list-must-not-outlive-its-round)), kept for the history:
  *"`/v1/nearby` and `/v1/stop/:id` cannot say 'we could not ask'"* — so a Nearby card during a KMB outage
  rendered identically to a stop with no buses due. Both payloads carry `failed` now, and the thing that
  made it safe is the fix ADR-073 said it was waiting for: the two kernel merge helpers **take** the
  current failure set and destructure the old one *out* of the spread, so an absent argument clears the
  field rather than letting an HTTP-era list outlive the outage it describes. A card says one thing —
  `StopCardView.incomplete`, a boolean, because a compact card prints no kerb heading — rendered by both
  renderers from the kernel's answer as a muted *"Live times unavailable"* below the rows. Measured with
  the KMB upstream pointed at an unroutable host: the Citybus place in the same response kept its six
  readings and reported nothing, and in a browser a mixed-operator place showed its NLB/Citybus arrivals
  **and** the marker for its refusing KMB kerbs. **Residual:** the live path is coarser than the HTTP one
  — a subscription's `retrying` names no kerb — which is deliberate and recorded in the ADR.
- ✅ **Closed 2026-08-03 by WP5-5** ([ADR-074](./08-decision-log.md#adr-074--the-live-rounds-corpus-one-table-two-runtimes-and-the-rule-that-binds-two-engines)), kept for the history:
  *"nothing binds the two engines' failure semantics"* — the rules were implemented in `live/poll.ts` **and**
  in `eta-hub.ts`, and the scenario matrix compared the poll emulator against a hand-written script, never
  against the shard. Every defect Wave 5 found in its own live code survived exactly this gap, three for
  three. There is now one table of rounds — `packages/core/fixtures/live-rounds.json`, 11 rows — driven by a
  client driver and by an edge driver that opens a **real socket to the real `EtaHub`** inside workerd and
  reduces its frames with the kernel's own `applyLiveFrame`. It asserts what a listener *holds when each
  round settles* rather than a frame transcript, because a stateful server and a poll emulator cannot have
  equal transcripts (ADR-074 decision 3 says why). The corpus found a defect in its own first draft, which
  is the honest way round.
- **`/v1/live` is unprotected**, and the `Origin` check does not change that: a WebSocket upgrade does not
  honour CORS, a missing `Origin` must be allowed (that is what native clients send), so the check is
  browser-only, advisory, and **off by default** because there is no production origin to allowlist yet. What
  would protect it is zone rate limiting, which needs the domain. The DO's five caps bound one connection's
  fan-out, not one script's — and one of them was found in the review to be a lock-out in its own right: a
  shard that had filled up **refused** every subsequent legitimate upgrade with a 500 the browser cannot read.
  It rejects the excess targets now and keeps the rider.
- **Live ETA / nearby data is server-side**; the **search index is on-device** (ADR-037 — first step of
  [ADR-007](./08-decision-log.md)), but it's still **server-computed** and fetched. The static data is now
  precomputed into KV/R2 (ADR-055), but it is still **derived from the hkbus consolidated dataset** — the own
  crawl of the operator APIs is still backlog. KMB + CTB + GMB; other operators (NLB/MTR) are in the
  consolidated set but out of v1 scope — search's operator filter chips are data-driven, so they appear the
  moment those adapters land.
- Same-kerb merge is **conservative** ([ADR-022](./08-decision-log.md)): stops whose landmark strings differ
  (e.g. KMB stop-code-only names) won't merge. Follow-up: token-overlap matching / own-crawl coordinates.
- ETA lists are de-duplicated **once, server-side** ([ADR-023](./08-decision-log.md)): `stopArrivals` (one
  upstream call per route+serviceType, then `dedupeEtas` → one rider line per route+direction) backs both
  `/v1/nearby` and `/v1/etas`. Fixed the "two A41, same time" double-count. Favorites' summary reuses the
  shared `dedupeEtas`; future: store the name in the Favorites store so it reads `/v1/etas` directly.
- **Stop-card navigation** ([ADR-024](./08-decision-log.md)): in `StopCard` the **stop name** → Stop detail
  and **each route row** → `/route/:id?stop=:stopId` are sibling tap targets (not nested). `/route/[id]`
  reads `?stop=` to show an **"arrivals here"** card (the route's next few arrivals at that stop) and
  highlights the current stop. **Verified in-browser**: route-row tap → route view with "Arriving / 9 / 17
  min" + ST141 highlighted; name tap → stop detail; no nested-`<button>` warning.
- **Simplified (zh-Hans) static names fall back to Traditional** (consolidated dataset has en + 繁 only);
  live ETA text still has all three. Backlog: true zh-Hans via own crawl.
- Static layer no longer depends on hkbus **at runtime** (ADR-055) — an outage there means the *build* is
  skipped and the Worker keeps serving the last good `build:current`, i.e. **stale, not broken**. The
  remaining dependency is on their data as a *source*; backlog: own crawl.
- Offline is **shipped** (ADR-058) but the **Nearby screen offline is unverified** — the data path was proved
  instead, because Chrome geolocation in this environment resolves outside Hong Kong. Worth an eyeball on a
  real device. Offline is also **web-only**: native has no service worker, though the persisted query cache
  and last-known-fix work on all three targets.
- **Search** (the `/search` page, ADR-037) ships but **hasn't been walked in-browser** yet (logic + edge
  endpoint verified by curl; visual/interaction pass on the floating button, keypad, chips and result lists is
  pending). Route results navigate to a representative variant id (direction toggle / service-type picker =
  follow-up). Filter chips live only on Search, not yet on Nearby (rest of proposals P8).
- Stop detail's ETA fan-out is **coalesced** per pole (ADR-057) and **bounded** per place
  (`DEFAULT_CTB_BUDGET` in `stop-route.ts` — only CTB needs it; a KMB pole costs one `stop-eta` call for every
  route). Since Wave 5 it refreshes through **`DataSource.watch()`** rather than `refetchInterval` — the same
  frames either way, the poll emulator by default (`/v1/etas/:id` per cadence instead of the whole
  `/v1/stop/:id`, so a refresh costs less than it used to), the socket when selected. **Nearby, Favourites and
  Route detail are still on `refetchInterval`**: Nearby is deliberately not the first adopter, because six
  places would mean six requests per window where the screen issues one, and the fix is a batch
  `/v1/etas?ids=…` first (WP5-7). No **interactive** map (the static `MiniMap` is there) · no push · no native
  build has been run.
- `Skeleton` is static; the number-flip / split-flap ETA animation isn't built; **CJK uses the platform
  face by decision** (no Noto bundled — [ADR-019](./08-decision-log.md)); `font-display` (dot-matrix) face
  not added; display-livery character treatments (LED / flip-tile) are colour-only. (Lucide icons now
  shipped — [ADR-025](./08-decision-log.md).)

## ▶️ How to resume
1. Read [`CLAUDE.md`](../CLAUDE.md) → [`docs/README.md`](./README.md).
2. `pnpm install`, then `pnpm dev` (or `pnpm dev:edge` / `pnpm dev:web`). Verify per [`docs/10`](./10-scaffold-and-running.md).
3. `pnpm test` (**1 563 tests** after WP6-7: core 954 · web 192 · mobile 167 · edge 149 · api-client 71 ·
   **ui-spec 30**; corpus **15** files / **110** groups / **927** cases / 5 `knownDefect`, plus the whole
   `pnpm boundaries` chain. **Measured on this branch, not quoted** — the figures this section carried before
   WP6-7 said 1 255 and were stale by 212 against `main` at `378a43f`, which had 1 467. `pnpm lint` is green
   with 5 pre-existing warnings; `pnpm typecheck` covers `apps/web`'s `.test.tsx` suites for the first time.
   Historic: `main` at `0c97e17` had 1 161. WP6-1's app totals went *down* by two and that was the intended direction — the bespoke "+N more
   with nowhere to tap" case in each suite became `content-not-affordance` running over **every** corpus
   case) and `curl localhost:8787/v1/health` — locally that reports
   `"dataset":"inline"`, which is the expected dev fallback; in production it must read `"kv"` with
   `datasetBuildsThisIsolate: 0`.
4. For the PWA specifically: `pnpm --filter @nextbus/{mobile,web} build:web`, serve that app's `dist/`, then
   kill both the static server and the Worker to check the offline path. **Use different ports for the two
   apps** — a service worker's scope is the origin, so the first navigation after switching apps on one port
   is answered from the *other* app's precache and looks like your build did nothing (one reload fixes it;
   `docs/10`'s third dev-loop trap has the tell and the cleanup).
5. **If you touch `apps/edge/test/eta-hub*.test.ts`, two harness facts cost real time before they were
   understood, and both are in comments where you will hit them.** (a) A promise resolved *inside* the shard's
   I/O context resumes the test in that context, so the next `ws.send` dies with *"Cannot perform I/O on behalf
   of a different Durable Object"* — a gate on a held round has to be **polled from a counter**, and the round
   started by the shard itself (a `subscribe` naming an unpolled stop pulls the alarm to `now`, which is the
   production timing anyway) rather than by `runDurableObjectAlarm`. (b) Any case that leaves **two live
   sockets** on a shard makes a later `evictDurableObject(…, { webSockets: 'hibernate' })` in the same file
   hang — reproduced on the *unfixed* object, so it is the pool and not any change of ours. That is why the cap
   assertions live in their own file. Owner: whoever does WP5-5, which puts the matrix through a real socket
   and will meet both.

## 🔜 Next steps (priority order)

> **New, 2026-08-11 — a Citybus or GMB route shows live times, and the whole of `proposals/05` is done
> except its default engine.** ADRs **116–120**. The oldest 🔴 in `docs/07` is closed: those operators publish
> no bulk route-eta feed (ADR-021), so their route screens read as *"no bus due anywhere"* for two waves —
> ADR-114 made them say why, ADR-115 put one stop's times in the sheet a rider taps, and this row gives them
> **every** stop's times.
>
> · **`/v1/live?route=<id>`** lands on one Durable Object per route (`route-<id>`), which resolves the route's
>   poles server-side from the same document the schematic draws. Every rider on a route therefore shares one
>   round — the property the whole cost argument rests on, and it lives in which object the URL selects.
> · **The round is 41 calls, not 800.** Measuring the first one found that a narrowed read narrowed the
>   *answers* and never the *questions*: an 18-pole round made **350 upstream calls**, 21 s of queued
>   fetching, every 45 s, against a free feed. `boardsFor` (ADR-117) fixed it from the route id's own grammar,
>   and every narrowed read got faster with it — ADR-115's sheet tap used to cost a whole interchange.
> · **It polls on the operator's clock** (ADR-118), which the upstream publishes at a fixed second of the
>   minute, out of phase with the CDN's 45 s TTL. The counter that made that testable also closed `docs/07`'s
>   filed `live-rounds` connect race, and *proved* the fix by making the race deterministic.
> · **The screen merges at render, not into the query cache** (ADR-120) — the opposite of its two sibling
>   hooks, because refetching a Citybus route brings `eta: null` back and would blank every time on screen.
> · **A row says "we could not ask"**, because a live round asks each pole separately and `liveArrivals`
>   cannot say "38 of 41 answered" without being wrong about most of the route.
>
> **Verified in a browser on the real feed:** Citybus **N171 outbound** at 00:20 HK — 31 rows of live times,
> notice gone, one socket. Two defects came out of that walk and **neither was reachable from the layer that
> caused it**: the socket selector copied context fields by hand and silently dropped `route`, so the watch
> connected to nothing (invisible to every unit test, which construct the transport directly); and the hook's
> first version returned an empty *session* from mount, which to a merge means *"nothing is due anywhere"*,
> so every KMB route rendered blank (the conformance suite caught that one).
>
>
> **`proposals/05` is now complete, including its last row: the socket is the default engine** (ADR-121,
> 2026-08-11). The owner opened Citybus 182 on the shipping build, found it slow with queries backing up, and
> the measurement was unambiguous: a `poll` round of that route's 31 poles is **~395 upstream calls / 75.7 s**
> against a 30 s cadence — so rounds overlapped and queued — where the socket's is **31 calls / ~1.2 s**. The
> cause is not the transport but the batch endpoint: `/v1/etas?ids=…` cannot carry a per-id route list, so
> every pole is asked about every route calling there, which is precisely the fan-out ADR-117 removed from the
> socket path. `poll` stays selectable for an environment with no WebSocket path — and there is still no
> `auto`, so that environment must say so, which is the honest cost of the change.


> **New, 2026-08-03 — the renderer decision, and it changes what Phase 3 is.**
> [**ADR-075**](./08-decision-log.md#adr-075--three-renderers-one-executable-spec-and-drift-defined-on-the-spec-rather-than-the-pixels)
> supersedes ADR-002: **web becomes plain React**, iOS and Android become **hand-written** and
> platform-idiomatic, and all three are held to **one executable spec** — so "nothing drifts" changes
> from *the UIs match* (which nothing enforced, and `react-native-web` already failed) to *every
> renderer satisfies the same spec* (a conformance suite). It resolves a contradiction that had been on
> `main` for several waves: `docs/06` Phase 3 said native came from the *same Expo codebase*, while
> `packages/contract/README.md` was addressed to *"someone starting a native repo tomorrow"* and every
> generated native artefact served that second reader.
> **The work plan is [`proposals/04`](./proposals/04-platform-idiomatic-renderers.md) — Wave 6, WP6-0 … WP6-10 —
> and it is written to be walked component by component**; the specs themselves are not written yet.
> **WP6-0 is done as of 2026-08-03** ([ADR-082](./08-decision-log.md#adr-082--the-web-shell-before-the-web-screens-a-router-over-a-declared-destination-set-and-one-pwa-policy-for-two-apps)):
> `apps/web` has the shell, and **WP6-1 and WP6-2 are done too**: `packages/ui-spec` is the format,
> `stop-row.spec.json` and `nearby.spec.json` are the first two instances, both renderers drive both, and
> `apps/web`'s Nearby is the shipping web Nearby with its taps wired.
> **WP6-3, WP6-4 and WP6-5 are done too** (ADRs 087–092, merged as PR #24), so the next row is **WP6-6 —
> Route detail**, the second **L** of the wave: the schematic, the bus tokens, the collapsing header, the
> auto-scroll and the first spec that has to say something about **motion**. Three things it inherits, all in
> writing: `docs/07`'s route auto-scroll bug (`scrollTo` no-ops under reanimated v4 on web, and the RN screen's
> own scroll-to-originating-stop has been broken since ADR-043), the undiagnosed pending-and-idle query state
> that produced three blank screens in WP6-3/4, and `check-no-derivation`'s standing rule that `app/route/`
> joins `POLICED` in the commit that hoists it.
> **The record of how WP6-3 went, kept because each half taught something.** It is an **L** rather than an M
> for a reason its row states: it holds the most domain rules in the app — its hoist half (WP6-3a) came first,
> then **WP6-3b**: the spec, the `apps/web` port, and the gate extension that closes ADR-069's recorded
> asymmetry. Starting with the gate's per-site `ALLOWLIST` was right, because the Place screen has
> presentational arithmetic the shape rules would flag and the exemptions must each name the one rule they
> exempt. **WP6-3b opened with a second
> hoist that the port made unavoidable** ([ADR-087](./08-decision-log.md#adr-087--the-maps-pins-are-content-and-the-dots-label-is-the-headings-own-code)):
> ADR-086 put the pin *fold* in the kernel and left the three decisions **around** it in the renderer — the
> dot's label, its colour, and the lone-stop pin — so `PlaceDetailView` carries `pins` now and `MiniMap`
> draws them. Writing the property down found that a Citybus dot reads **`001992`** while its heading reads
> **`Citybus`**: the label falls back to the raw pole id and the heading has nothing to fall back to. Read
> WP6-0's and WP6-1's
> unanticipated findings in `proposals/04`'s work-package note first; two of them (the destination set as
> identity, the storage-key hazard) change what a later row has to do.
> **WP0-5 still ships the Expo PWA first**, and
> `apps/mobile` stays the reference implementation until each screen's spec passes on both renderers.
> Docs updated with it: `docs/01` (principles 4–5), `docs/04` (superseded banner), `docs/05` (no EAS),
> `docs/06` (Phase 3 rewritten), `docs/10` (deploy targets), `docs/README`. **`docs/09` still needs a
> pass** to mark §5 (motion) and §6 (the prose ETA spec) as superseded by component specs and to label
> its rules identity-vs-idiom — deliberately deferred until the spec format exists.

0. **Favourite routes-at-a-stop** ([ADR-032](./08-decision-log.md#adr-032--favourites-are-route-at-stop-pairs-not-bare-routes) + [ADR-042](./08-decision-log.md#adr-042--direction-aware-same-kerb-clustering-n-member-places-supersedes-adr-022s-pair-merge--invariant), **✅ done 2026-06-15**) —
   the store + tab are on the route-at-stop model (stop-only favourites **removed**, 2026-06-10):
   `favoriteRoutes: string[]` keyed `"${memberStopId}|${routeId}"` with `toggleFavoriteRoute`. **Save UI =
   a bottom sheet** (`components/BottomSheet.tsx` + `SheetAction`): tapping a stop on the **route schematic**
   opens **Favourite / Remove favourite** (this route at the tapped pole) + **View stop**. *(A glass save-star
   in the route header was prototyped then dropped — didn't feel right.)* **Place detail** keeps a per-row
   `SaveStar` as a saved-state **indicator only** (`hideWhenEmpty` — only saved routes show a filled star).
   **Keys on the raw *member* pole id, never the `P:` place id** (place ids churn under clustering and would
   orphan favourites). The **Favourites tab groups by place**: each saved pole resolves via `getStop` (the
   server promotes a member id to its place), grouped by the returned place id, so a multi-pole place shows
   once with its starred routes from every pole. Browser-verified end-to-end. Bare-route favourites deferred.
1. **[`proposals/03`](./proposals/03-clean-separation-and-phase2-plan.md) — Waves 1 … 5 are all ✅ complete**
   (ADR-051 … ADR-054, ADR-059, ADR-060, ADR-062 … ADR-069, **ADR-056** for Wave 5, **ADR-071** for two of
   its follow-ups and **ADR-072** for a third). Wave 3 landed 2026-07-29, Wave 4 the same day, **Wave 5 on
   2026-07-30 — bar the deployment; it merged as PR #19 on 2026-07-31.**
   ← **start at WP0-5**, then the remaining Wave 5 follow-ups below (**WP5-9, WP5-10 and WP5-11 are done**, on
   `wave5-followups-v1`).
   **Why Wave 3 went first, against this doc's own earlier advice:** it was framed here as "the larger, more
   speculative bet … every claim is about a Swift compiler nobody has run". That was true of **one** of its
   four packages. The other three closed drift that was live on `main`: design values written down four
   times, an i18n package with zero tests and prose leaking out of it, and three arrival caps that disagreed.
   Only WP3-3 (publish the contract for a native repo that does not exist) is speculative, which is why it is
   the one still open. Worth remembering as a pattern: *"speculative" attached to a wave when it only applied
   to a quarter of it.*
   **Next, in order:**
   - ✅ **WP4-0 done 2026-07-29 — the derived view is kernel logic now, so WP4-1's acceptance is
     measurable** ([ADR-068](./08-decision-log.md)). **This work package is not in the plan**; WP4-1's row
     needed it and did not say so. Its acceptance is *"lines of new logic outside `.tsx` and adapters:
     zero"*, and six derivations were living inside `apps/mobile`'s components, reachable only by rendering
     a React tree — the list's order, the `maxRows` cap and its "+N more" count, the caption's parts and
     its two different separators, destination-else-remark as the headline, the route number fallback, and
     the stop-name split. A second renderer could only have re-implemented them, and **a
     re-implementation would have passed a byte-identity check while proving the opposite of the thesis.**
     They are `packages/core/src/stop-card.ts` now (`displayName`, `stopCardCaption`, `stopCardView`,
     `nearbyView`) plus `etaUrgency` / `etaReadout` / `remarkView` in `eta.ts`, pinned by a 30-case corpus
     built from the real dataset build `d598893de6add2e4`. `core` is at **100% branches, 315/315** (from
     279), threshold unchanged. `apps/web` is already in `layers.json` and `check-no-raw-colours`, so it
     cannot be born ungated. **The one user-visible change:** the imminence band is the served
     `warnUnderSec` (180 s) instead of `EtaBadge`'s literal `value <= 5` (360 s) — see the ADR; an arrival
     3–6 minutes out is no longer coloured as "run".
   - ✅ **WP4-1 done 2026-07-29 — Wave 4 is complete** ([ADR-069](./08-decision-log.md)).
     `apps/web` is a Vite 8 + React DOM + plain-Tailwind app rendering **one** screen (Nearby) from the
     identical `packages/core` functions: `pnpm dev:dom` → http://localhost:8082. It derives nothing, and
     `scripts/check-no-derivation.mjs` enforces that by policing *shapes* — ordering, capping, selecting,
     string-joining, arithmetic, thresholds — with 8 selftest scenarios and, since WP6-3b, 4 allowlist cases.
     **It sat in `apps/web/scripts/` and policed one renderer until WP6-3b**, which moved it to the repo root
     and pointed it at `apps/mobile`'s Place screen, its map and its five leaf projections. The equivalence
     assertion (`apps/web/test/nearby-projection.test.tsx`) renders **every `stopCardView` corpus case**
     and compares its visible text against a projection of the same view, so the golden is the corpus a
     Swift or Kotlin suite would read.
     **Three things landed along the way, each because two renderers forced the question:**
     the `useLocation` state machine moved to `packages/api-client` (the only layer that may compose
     `kernel` + `ports`) and **`apps/mobile` consumes it too** — each app is now a three-method adapter
     plus the same ten-line hook; `bearingOctant` is shared, because the compass needle and
     `formatBearing`'s word are one rule and `BearingArrow` had its own copy without range
     normalisation; and `packages/ui` gained a **second CSS emit target** whose variables are
     byte-identical to `apps/mobile/global.css` (7 artefacts gated now, was 6). The generated
     NativeWind-flavoured `preset.js` was **verified** to work under plain Tailwind 3.4, not assumed.
     **What the second renderer caught in the first — the point of the wave, concretely:**
     (a) **HTML collapses the caption's deliberate double separator**, so the web card read
     "Southwest-bound · 170m · 2 min walk" where RN read "Southwest-bound  ·  170m · 2 min walk" — the
     same string, rendered differently. Fixed with `whitespace-pre-wrap`. My first test could not see it
     because it normalised whitespace before comparing.
     (b) **The "+N more" count was hidden whenever it could not be tapped** (`remaining > 0 && onPress`),
     so a caller with nowhere to navigate showed 6 of 26 routes and said nothing — the silent filter
     ADR-008 forbids. Every `apps/mobile` caller passes `onPress`, which is why it had never fired.
     Fixed in **both** renderers; regression test watched failing against the old guard.
     ✅ **Both sides are measured now** (closed the same day; ADR-069 addendum). This had been recorded
     as 🟠 *"byte-identical is measured on one side only"*, and the gap was real: deleting the inline
     `<Text>{view.caption}</Text>` from the RN card — so every card silently loses its compass direction
     and distance — passed typecheck, lint **and all 686 tests**. (A narrower correction to the original
     note: a field rendered through a *dedicated imported component* IS caught incidentally by Biome's
     `noUnusedImports`; it is the **inline** fields that nothing guarded.) It is now
     `apps/mobile/test/stoprow-projection.test.tsx` — `react-native` aliased to **`react-native-web`**
     in a new `apps/mobile/vitest.config.ts`, the RN card rendered in jsdom, read back through the *same*
     projection `apps/web`'s suite uses. That is a ship target, not a stand-in: it is how Expo renders the
     PWA. **A cheaper gate was built first and deleted because it did not work** — asserting each field is
     *referenced* in the render path passed the deletion, because the surviving guard
     `{view.caption ? (…)}` still mentions `caption`. "Referenced" is not "rendered", and no textual rule
     separates them: a discriminant is only ever compared, a boolean only ever a condition. Shipping it
     would have added a gate that passes on the exact failure it was built for.
     🟡 **Still not covered: iOS/Android *native* rendering** — `react-test-renderer` would not have
     covered it either. What is covered on all three platforms is a component dropping, duplicating or
     reordering a field, because the tree under test is the source Metro bundles.
     ⚪ **`apps/mobile` resolves TypeScript 6.0.3 while every other package is on 5.9.3** (golden rule 6
     says 5.9 for shared packages). Found incidentally: 6.0 rejected a cast 5.9 had accepted in the web
     suite, where the corpus's JSON `null` was being asserted into `string | undefined`. Both suites now
     convert rather than cast. The version divergence is pre-existing and unaddressed.
     🟡 **`check-no-derivation` policed `apps/web` only until WP6-3b** — `apps/mobile`'s route, search and workbench
     screens still hold rules WP4-0 did not hoist, so the same rules would fire on legitimate code.
     Closes when Place and Route detail get their own WP4-0.
     🟡 **Nothing deploys `apps/web`** (`vite build` → `dist/`, 260 kB JS / 84 kB gzipped). ✅ **CI landed
     2026-07-30** with Wave 5 (`.github/workflows/ci.yml`, no credentials needed); the deploy half is still
     WP0-5.
   - **When a native repo actually appears**, its first jobs are already written down: compile
     `packages/ui/generated/NextBusTokens.{swift,kt}` and `packages/contract/native/{ios,android}/` (all
     four generated, none ever compiled), and solve **corpus vendoring** — see the loose end below. Start
     from `packages/contract/README.md`, which is written for exactly that reader.
   **Loose ends the waves left, in priority order:**
   - ✅ **Fixed 2026-07-28 — a dataset flip now invalidates the cached index**
     ([ADR-066](./08-decision-log.md)). Found while verifying WP2-7, and worth keeping in the record because
     of *how*: `cached()` keyed `caches.default` on the URL alone with a 6 h `max-age`, so for six hours after
     a publish `/v1/index` served the **previous** index while `/v1/health` reported the new `buildHash` — and
     once WP2-7 gave the endpoint an ETag, a revalidating client got a **304 confirming the stale copy**. The
     key now carries the build hash, so a flip is invalidating by construction rather than by anyone
     remembering to purge. The test spans two builds and was **watched failing** against the pre-fix code.
     Every gate had been green; only rebuilding and publishing a real dataset against a running Worker
     exposed it.
   - ✅ **Done 2026-07-28:** five of the six `knownDefect` rows are fixed (`formatDistance` 995–999 m,
     `estimateChildFare('')`, `estimateElderlyFare('')`, `formatServiceHours`' past-midnight wrap,
     `buildRouteTrie('')`), and the corpus format is converged. **One `knownDefect` remains on purpose:**
     `formatStopCount(1, 'en')` → `"1 stops"` needs a plural-aware key and belongs to **WP3-2** (i18n → ICU),
     not a per-platform patch.
   - **Four new `knownDefect` rows Wave 2 pinned rather than fixed** — each is now wrong *identically* on
     every platform, which is the point, and each has a `why` saying what `expect` becomes when it is fixed:
     (a) where one line has two variants both carrying a reading, the **first** wins rather than the
     **sooner**, so Nearby and Place detail can contradict each other (KMB 269D at Tin Shui Wai);
     (b) one route number covering two services at two poles erases the second — **21 poles emptied** in the
     current build, mostly GMB, while their map dots stay; (c) a lone stop frames **one zoom step wider**
     than the multi-pole place next door on any phone ≤394 px — the gap `b084c06` tried to close;
     (d) blank-`en` GMB circulars lose the *"Circular via …"* treatment.
   - ✅ **Fixed 2026-07-29 — `pnpm lint` is green.** It had been red on `main` with 6 errors: Biome did
     not know the `@tailwind` at-rule (two `global.css` files) and one `useTemplate` in
     `scripts/precommit-docs-check.mjs`. A permanently-red gate is a gate nobody reads, and Wave 3
     generates Biome-formatted files in three of its four packages, so it had to go first. The at-rule is
     now **taught, not silenced** — `noUnknownAtRules` keeps firing at `error`, with
     `options.ignore: ["tailwind"]` in `biome.json`, so a genuinely unknown at-rule is still caught.
     Note `biome.json` is **half generated**: `scripts/boundaries/generate.mjs` rewrites only its
     `overrides` block from `layers.json`, so top-level `linter.rules` is safe to hand-edit —
     `pnpm boundaries:check` confirms no drift.
   - ✅ **Fixed 2026-07-29 — turbo tasks now declare what they read** ([ADR-070](./08-decision-log.md)).
     This had stood since Wave 2 as *"turbo replays a cached `@nextbus/mobile:typecheck` across a
     `packages/core` source change; use `--force` until the cache key is fixed"* — a workaround that
     depends on somebody remembering a flag, which is not a fix. Root `typecheck` is now
     `dependsOn: ["^typecheck"]`, so a package's hash includes its dependencies'. **It recurred a third
     time first, and worse:** `@nextbus/contract:test` verifies that the README and the two native
     templates quote current corpus figures, but the corpus is in `packages/core`, which `contract` does
     **not** depend on — so neither the default hash nor `dependsOn` could ever see a corpus change. Wave
     4 added one corpus and grew two, and the gate went red on a clean checkout while replaying green
     locally **from another worktree's run days earlier** (the turbo cache is shared across the agent
     worktrees). Green locally, red in CI, and it merged that way. Fixed with explicit
     `inputs: ["$TURBO_DEFAULT$", "$TURBO_ROOT$/packages/core/spec/*.spec.json"]` in
     `packages/contract`, `apps/mobile` and `apps/web` — declared rather than switched off, so a reader
     learns what the task reads.
   - **The plan's 50 m snap tier does not exist.** WP2-6's row says *"25 m nearby / 50 m elsewhere"*; only
     `SNAP_GRID_M = 25` was ever implemented, and `gridM` is a parameter no caller passes. Not invented
     during a move — the row should lose the clause or gain a follow-up.
   - **`layers.json` is 44% over its line budget** — per the plan's own risk row that is the signal to simplify
     the generator when it next needs to change, not to grow it. Not worth touching working, self-testing code
     for a line count alone.
   - **Wave 3's own loose ends (2026-07-29), highest-consequence first:**
     - 🔴 **Corpus vendoring is unsolved, and it is the one hole in the corpus-rot story.** Both native
       templates tell a porter to copy `packages/core/spec/*.spec.json` in with a script and check
       freshness, but **nothing in this repo can enforce that a native repo's copy is current** — and a
       stale copy produces a *green* suite pinning a rule that has since moved, which is worse than no
       suite at all. Options when a native repo exists: publish the corpus as a versioned package the
       native build fetches; or have the templates assert a content hash committed here. Unowned by any WP
       — the same shape as the WP2-8/WP2-9 gap that only got fixed because someone noticed.
     - ✅ **Closed 2026-07-29 by WP4-0 — a served `dueUnderSec` / `staleAfterMs` override now reaches
       every ETA render path** ([ADR-068](./08-decision-log.md)). It had been served while **no screen
       threaded it in**, and closing it turned up worse than a gap: `etaLabelParts` took no `dueUnderSec`
       parameter at all, and the imminence band was written down **four** times — `EtaBadge`'s
       `parts.value <= 5` and `EtaTimes`' identical literal (both 360 s), the workbench swatch labelled
       "soon (≤5)", against a served `warnUnderSec` of **180**. `etaUrgency` owns the thresholds now and
       each renderer keeps only its colour table. `formatRelative` still defaults, and that is fine — it
       has no callers outside `core`. **This is the one user-visible change in the work package:** an
       arrival 3–6 minutes out is no longer coloured as "run". Verified in the browser on Nearby,
       Favourites, Place detail and the route schematic, in both locales and both appearances.
     - 🟠 **The Swift and Kotlin token artefacts have never been compiled** — no compiler exists in this
       repo. They carry an `UNVERIFIED` banner and are constants-only so a fix is an emitter change.
       Compiling them is **WP3-3's** first job; nothing may claim they work until it has.
     - 🟠 **`displayName`/`code` and the derived fares did not move to the edge** (WP3-4 priorities 4–5,
       deliberately not started rather than half-done). `displayName` must be `I18nText`, not a string, and
       the edge must stamp at **four+** assembly points — `remarkKind`'s first pass stamped one of three ETA
       paths and only a test caught it. Fares first need their two `''` defects fixed, or the move publishes
       a known-wrong value to three platforms.
     - 🟡 **The `LocalizedString` brand does not reach data-derived text.** `Text`'s `children` are not
       branded, so an English word concatenated into a kernel-formatted value (e.g. a `RouteMeta` fact)
       compiles. `packages/core` cannot import the brand without inverting the layer graph — this is the
       residual of ADR-054 decision 6's deferral, not an oversight.
     - 🟡 **`useClientPolicy` returns `source: 'served' | 'defaults'` and nothing displays it.** A policy that
       fails to arrive looks *exactly* like a working app, because the defaults are a complete correct
       policy — that is the design and the trap. A one-line readout on `app/workbench.tsx` is the cheapest
       honest fix and is the highest-value ten minutes left in the wave.
     - 🟡 **`app.json` and the web manifest still hold `#111827` literally** — pinned by WP3-1's gate rather
       than generated, because templating them is an Expo build change unverifiable here. Drift closed,
       duplication not.
     - ⚪ **`QueryProvider`'s `staleTime: 15_000` and Nearby's `radius=500` are still literals.** Both were
       argued and left: `staleTime` governs remount refetch (coherent against a 30 s cadence) and making it
       policy-derived means threading a hook into the provider that builds the `QueryClient`. `radius` is
       arguably the seventh policy knob if anyone wants one.
     - ⚪ **The boundaries `walk()` now skips `dist` and the tool caches.** Recorded because of *how* it
       surfaced: WP3-2's new literal rules fired three times at integration, all inside a stale
       `apps/mobile/dist/**` bundle — i.e. on *yesterday's source*. It was green in the authoring worktree
       (which had never run `build:web`), so the gate was red only for whoever had built recently. A gate
       that reports build output is a gate people learn to ignore.
   - **Wave 5's own loose ends (2026-07-30, extended after the review pass 2026-07-31), highest-consequence
     first** — each is also a numbered row in `docs/proposals/03` now, because this repo has twice had a
     day-one requirement sit in prose that no work package owned (WP2-8, WP2-9) and get done only because
     somebody noticed:
     - ✅ **WP5-4 done 2026-08-03** ([ADR-073](./08-decision-log.md#adr-073--a-failed-board-is-not-an-empty-board-per-pole-eta-failure-on-the-wire)) — the heaviest item a rider
       could feel, and the diagnosis moved one layer from where the row put it. The bug was not that
       `coalesce` *swallowed* a rejection; it was that `coalesce` **took a `fallback` at all**, so a cache
       decided what a failure meant for every one of its callers — one layer below the two places that
       enforce *"a failed round is not a departure"*, which is why the rule was written down twice and
       defeated anyway. The parameter is gone; `/v1/etas/:id` answers `{ etas, failed }` keyed on the
       **pole** (a place is N boarding points and an upstream board call is per point);
       `retainFailedPoles` in `packages/core` is the one rule both engines apply, with 10 corpus rows and
       3 named boundary rows. A **breaking** wire change — `CONTRACT_VERSION` 2.0.0 — taken now because
       ADR-052 §5's deprecation window is genuinely empty until WP0-5 and will not be afterwards.
       **`routes=` filters readings and never failures**, and a partial answer is a 200 rather than a 502.
       Residual: WP5-13 below.
     - ✅ **WP5-5 done 2026-08-03** ([ADR-074](./08-decision-log.md#adr-074--the-live-rounds-corpus-one-table-two-runtimes-and-the-rule-that-binds-two-engines)) — `packages/core/fixtures/live-rounds.json`, 11 rows,
       driven by the poll emulator on one side and by the **real `EtaHub` over a real WebSocket** on the
       other. It could not be a shared module (`layers.json` forbids `server → client`, tests included, and
       `@nextbus/api-client` is not even a dependency of `@nextbus/edge`), so it is a corpus, exactly as
       ADR-060 argues for domain rules. It asserts what a listener holds *when each round settles* — not the
       frame transcript, because a stateful server answers a `subscribe` before it has polled and a poll
       emulator cannot, so no implementation of either could make the two transcripts equal. It carries the
       accepted target set, which the old matrix deliberately did not (ADR-056 decision 17 explains why
       adding it *there* would have asserted the stale echo). The existing matrix stays, with a stated
       division of labour: frame rules there, round rules here.
     - ✅ **WP5-6 done 2026-08-03** ([ADR-076](./08-decision-log.md#adr-076--the-live-engine-is-selected-by-the-environment-and-the-default-stays-poll)) — both app shells select `poll` | `socket` from the
       environment, the read staying per-renderer (the Expo inliner visits only a literal
       `process.env.X`) while the decision is one declaration in `live/select.ts`. The default is still
       `poll`; there is no `auto`; an unrecognised value falls back and warns, naming the value and the two
       legal ones. `_LIVE_URL` is wired too. **This is the line that un-latches the review's five
       `eta-hub.ts` findings** — ADR-076 lists the three things that stand behind them now rather than
       asserting the shard is sound, and the default staying `poll` means nobody is exposed by upgrading.
     - ✅ **WP5-7 done 2026-08-03**
       ([ADR-079](./08-decision-log.md#adr-079--one-request-per-round-the-batch-eta-endpoint-and-nearby-as-a-live-adopter))
       — `/v1/etas?ids=…` answers about a whole round, so the poll emulator makes **one** request per
       cadence for a set instead of one per target, and both Nearby renderers now subscribe. The **id
       parameter repeats rather than carrying a delimiter**, because `,` is a legal `idchar` and a query
       string decodes `%2C` before anything could split on it (verified, not assumed); the answer is
       enveloped per id because a flat list is *undecodable* — the target→pole map lives in the dataset;
       a per-id failure is an entry with a `200`; the cap is 12 on the wire with a `400` over it and the
       client chunks. `narrowEtasToRoutes` became a kernel rule the edge and the transport both call, and
       `liveTargetsKey` is in the kernel because an array in a hook's dependency list is a **request
       storm**. **Two live defects on mobile Nearby fell out of it:** its `Date.now()` could never advance
       (no `refetchInterval` had ever existed in that file) so the staleness cue could not fire *and* the
       arrivals never refreshed at all — 0 requests per window, not 1 — and a failed first load was
       permanent. Both fixed. `CONTRACT_VERSION` unmoved: 7 → 8 paths, 36 → 38 schemas, additive.
     - ✅ **WP5-8 done 2026-08-03**
       ([ADR-078](./08-decision-log.md#adr-078--rule-7-is-enforced-per-commit-over-a-range-and-an-empty-range-is-a-failure))
       — rule 7 is enforced per commit over a PR's range in `ci.yml`. The rule is one function,
       `docsVerdict({ files, bypass })`, and both modes call it: the `PreToolUse` hook over the *index* with
       the bypass off the command line, `--range <base>..<head>` over each commit's `diff-tree` with the
       bypass off its *message* (so `--no-verify` skips a hook, never a review). **An empty range is a
       failure**, `--no-merges` keeps a merge from passing vacuously and drops `pull_request`'s synthetic
       one, `--root` is what makes an initial commit examinable at all, and a **shallow clone fails the
       selftest's live control by name** — `actions/checkout`'s default depth would have had it examine one
       commit and report success, so `fetch-depth: 0` is now load-bearing for two steps. Turned on with no
       grandfathering because it was measured first: **all 51 non-merge commits in this history pass** (44
       touch code, 12 claim `[docs-ok]`). Still **not** a git hook — a `git commit` outside Claude Code gets
       no warning, it gets a red PR, which is the honest division of labour.
     - ✅ **WP5-9 done 2026-07-31** on `wave5-followups-v1`
       ([ADR-072](./08-decision-log.md#adr-072--an-arrival-is-a-line-at-a-kerb-not-a-line-at-a-place)) — the
       model's unit of *an arrival* was (line, place) while its unit of *a row* had become (line, pole), and
       they are now one unit: `dedupeEtas` keys on `operator|routeNo|bound|stopId`, so a line boarding at two
       kerbs publishes a reading at each. Two service-type variants at *one* kerb still collapse, which is the
       same rule rather than an exception — nobody chooses a timetable variant and everybody chooses a kerb.
       **Two defects the row did not know about were found by sweeping real data, not by reading code:**
       `/v1/stop` indexed readings by **route id alone** and so handed a row a reading off the other kerb
       (1 of 37 places, now 0), and **2 of 2 124** readings name a service-type variant no row at their own pole
       lists, so a strict pair match would have blanked a real arrival. Both close by the edge calling
       `applyLiveEtasToStopDetail` — **one rule for the HTTP payload and the live merge**. **Read ADR-072
       decision 4 before porting the merge:** exact `(pole, routeId)` first, then the soonest for that row's own
       line **at its own pole**, and the fallback must never cross a kerb. The payload check inverted the
       expectation: `/v1/etas` is **unchanged at all eight heaviest interchanges** and the growth is +1.1 % on
       `/v1/stop`. **The build hash does not move**, so no publish.
     - ✅ **WP5-10 + WP5-11 done 2026-07-31** on `wave5-followups-v1`
       ([ADR-071](./08-decision-log.md#adr-071--what-counts-as-one-boarding-point-and-what-a-rider-is-told-about-two)) —
       decision 13's accepted display cost, closed from both sides. One physical pole published under two
       upstream ids is now **one member** with the other id in its `aliasIds` (2 m, derived from the ~1.1 m
       coordinate grid and confirmed by the build: 85 qualifying pairs at exactly four separations, nothing
       between the grid diagonal and two steps), and where two poles are genuinely two, `poleSideOctants`
       puts a **compass side** on the heading (10 m floor — a *different* number on purpose: declining to
       name a side is weaker than asserting two poles are one). **Read ADR-071 decision 3 before touching
       any of it:** a reading is stamped with the pole whose board it came off, an alias is an addressable
       pole rather than a spelling to be replaced, and the collapse lives in `dedupeRoutes`' **key** — the
       first design stamped readings with the boarding point and blanked every arrival at a folded pole on
       all three engines. The build hash moved to **`1ccad7436a8df480`**, so production needs a publish.
     - ✅ **WP5-12 done 2026-08-03**
       ([ADR-080](./08-decision-log.md#adr-080--what-tells-two-boarding-points-apart-in-the-order-the-data-can-support-it))
       — and **the row was wrong about its own population, which is the finding.** The band reproduces
       exactly (141 pairs / 115 places over build `ceb33eed99461e04`), and its acceptance's prohibition is
       now a number: one latitude grid step flips the octant in **27 of 141 pairs (19 %)**. Two of its
       three leads are dead, measured — *a code in one locale only* resolves **0 of 141 by construction**
       (the band's own predicate is "identical name in every locale"), and *which pole you are closer to*
       is **34.4 % wrong for a rider standing at one of them**, because `SNAP_GRID_M` is 25 and the snap
       displaces the fix by a mean of 10.07 m, deterministically. The answer was the shape the row did not
       list: **the heading throws away the pole's own name**, and 143 of the 258 declined groups have names
       that differ. `poleDistinctions` answers with at most one of a compass side (byte-identical to
       `poleSideOctants`, asserted as a property), the pole's own name (folded through `poleNameKey` —
       **never bytes**; 21 groups differ only by case or punctuation), or *"Another stop a few steps away —
       check the sign"*. **Units** at the same 10 m — no third threshold — are what make the mixed place
       honest: at Lok Hin Terrace two coincident poles now share a side *and* say they are adjacent while
       the pole 50 m away gets its own side and is not called adjacent, where today all three are told
       nothing. `poleFlagCode` borrows a flag-shaped code across locales (Prince Edward's MK356/MK357),
       gated because 12 of 63 candidates are translated phrases. **No dataset rebuild, no favourite
       moves.** Cost: places carrying a cue 226 → 464 of 10 115. Still open: **54 poles in 22 groups are
       told nothing**, and ADR-072's both-kerbs favourite is explicitly declined here rather than
       smuggled in.
     - ✅ **WP5-14 done 2026-08-03**
       ([ADR-081](./08-decision-log.md#adr-081--the-frames-carry-failed-and-a-round-whose-failure-set-moved-is-news))
       — the live frames carry `failed`, so a card says *"Live times unavailable"* on the **live path** and
       not only at first paint. The decision that makes it correct is one the row could not have
       anticipated: **a round whose failure set moved is news even when no reading did.** Without it the
       delta branch is silent for exactly the round an outage produces — a kerb stops answering,
       `retainFailedPoles` keeps its readings, so nothing changed and nothing is gone — and a recovered
       kerb's marker would outlive the recovery by a cadence. `sameFailures` is that predicate (in the
       kernel, called by both engines, and it deliberately ignores the error *message*), `unionFailures`
       builds the round's set identically on both sides and dedupes by pole. An absent `failed` means
       **empty**, not unchanged; pole ids only, so a whole-target failure stays a `status` frame. **Found on
       a real socket, not reasoned about:** a re-`subscribe` is answered from stored readings, so answering
       it with `failed: []` paired six real readings with a claim that nothing was refusing — the shard now
       carries the set forward for surviving targets. A *reconnect* still starts blank; stated, not fixed.
       ADR-074's corpus grammar gained a `failed=[…]` column and **the real Durable Object reproduces all
       11 rows independently over a real socket**. Verified with the KMB upstream unroutable: the socket
       produced `delta changed=0 gone=0 failed=[3 kerbs]` — the frame that was silence before this row —
       and in the browser the marker was still on the card after the times had advanced.
     - 🟡 **A favourite with no current arrival renders an empty card** — pre-existing, found by WP5-11, and
       **unowned**: `FavoritePlaceRow` drops rows without an `eta`, so an empty card cannot be told from a
       broken favourite key by eye. Wants a row of its own beside WP5-4; see *Not done yet* above.
     - 🟡 **A rider who stars one line at *both* kerbs sees one Favourites row** — left by WP5-9 (ADR-072) and
       verified in a browser. The card's collapse-to-one-row-per-line merges them, which is right for a card
       with no kerb heading and wrong for an explicit choice. **WP5-12 owned this and declined it explicitly**
       ([ADR-080](./08-decision-log.md#adr-080--what-tells-two-boarding-points-apart-in-the-order-the-data-can-support-it)):
       it needs a per-row kerb label on a compact card, which `soonestPerLine` and `StopCardView` refuse
       for the same reason they refuse a per-kerb failure count — so it is **unowned again** rather than
       closed over. The
       alternative is ADR-072's rejected collapse on what the row *prints* (26 of 43 cross-pole lines show
       different destinations at their two kerbs). WP5-12's other cheaper lead from WP5-9 **is** built: at Fu Kin
       Street the two kerbs' **names** differ ("outside" vs "opposite" Sin Sam House, 1.51 m apart) while
       `poleHeading` prints a bare "GMB" for both, because GMB names carry no stop code.
     - 🟡 **`stopCardView`'s "keep the first" relies on producers sorting soonest-first** — pre-existing (the
       cap already did) and now load-bearing for the *value* shown as well as the row order, since a producer
       that stopped sorting would silently show the **later** bus of a line. **Owner: unassigned**, and it
       belongs to whoever adds the next producer — WP5-7's batch `/v1/etas?ids=…`.
     - 🟡 **`apps/edge/test/wire-conformance.test.ts` falls through to the live internet** — its `fetch` stub
       ends `return realFetch(input, init)`. It flaked once during WP5-9 and has not reproduced in ~10 runs, but
       a gate CI runs with a live escape hatch is a red build a re-run turns green. Fix: fail on an unrecognised
       URL. **Owner: unassigned.**
     - 🟡 **`asyncapi.json` has never been validated against the official meta-schema.** Its gate
       *transcribes* the closed field lists rather than validating (`@asyncapi/parser` was not added), and the
       Operation Object's full field list is deliberately **not** transcribed because nothing here has read
       it. Both the script header and `packages/contract/README.md` §7 say so. The gate's denial of numeric
       `exclusiveMinimum`/`exclusiveMaximum` is marked *unsettled* for the same reason — draft-07 §6.2.3
       specifies them as numbers, we emit neither, and the first person who needs a bound settles it with a
       citation.
     - 🟡 **The gates' comment-stripping lexers were quote-blind, and one was measurably wrong.**
       `scripts/check-one-endpoint-declaration.mjs` was written with `check-view-transport-free.mjs`'s lexer
       verbatim and went **blind** on `packages/contract/src/asyncapi.ts`, where the prose
       `'/components/schemas/*'` *inside a string* opened a block comment that never closed. Only the stale
       allowlist entry made it visible — a gate whose allowlist can go stale reports its own false negatives.
       Both skip quoted spans now; measured first, and none of the view gate's 74 files had the shape, so that
       one was latent rather than live. **`scripts/boundaries/check.mjs`'s `bannedSyntax` still does not strip
       comments at all** (it made Wave 5 reword a kernel comment that merely *named* the forbidden
       constructs), and adding a stripper there without a selftest scenario would be worse than the gap.
     - 🟡 **`retrying` is reported for a per-target failure even when it is permanent**, and `seq` is
       monotonic across a re-subscription on the server while the poll emulator resets it. Two divergences the
       matrix does not cover; changing either should change both, and nothing binds them (WP5-5).
     - ⚪ **`SnapshotFrame.at` / `DeltaFrame.at` have no behavioural reader** on the client — the reducer
       ignores them, and that is now the *complete* list: `SnapshotFrame.targets` was on it until the review
       gave the accepted-set echo a reader (ADR-056 decision 18). Same shape as the `observedAt` finding:
       either something reads them or the description should say "diagnostic". And **two comments still assert `observedAt` is the staleness field**
       (`apps/mobile/providers/QueryProvider.tsx:11-13`, `apps/edge/src/eta-cache.ts:15`) — `isStale` reads
       `dataTimestamp` and always has; the schema description was corrected in Wave 5, those comments are the
       residue.
     - ⚪ **Small, argued, left:** `packages/core` should export `canonicalEtas` rather than have the server
       reach it through `diffEtas([], etas).changed`; `LiveEtaController.engine` exists and **no screen reads
       it**, so there is no "live vs polling" label for a rider (it needs an i18n key and a decision about
       what the word promises); `apps/mobile` uses `tsx` in `build:web` without declaring it (the majority
       precedent — `apps/edge` is the exception); and mobile Nearby still has no `refetchInterval` where web
       Nearby does, with the web file's comment claiming they match.
2. **Search polish** (ADR-037 follow-ups) — the content-hash `version` landed with WP2-7; still open is an
   **omnibox** (route + stop in one box); "routes to <place>" reverse search; direction toggle (P11) on the
   landed route.
3. **WP0-5 — deploy + CI + custom domain** (the one thing between here and a live URL, and **deliberately
   deferred until most other waves land** — owner's call, 2026-07-27). Create the real
   resources (`wrangler kv namespace create DATASET`, `wrangler r2 bucket create nextbus-builds`), replace the
   placeholder id in `apps/edge/wrangler.toml`, add the `CLOUDFLARE_API_TOKEN` / `CLOUDFLARE_ACCOUNT_ID`
   secrets and the `EDGE_URL` repo variable the dataset workflow already reads, **rehearse the publish against
   a `--preview` namespace first** — two builds, so the ~20k-key prune runs for real once before it can touch
   production ([ADR-061](./08-decision-log.md) decision 2) — then run `pnpm dataset:publish`
   against **real** KV/R2 for the first time, **then set `DATASET_PUBLISH_ARMED=true`** to re-enable the
   nightly cron (it is skipped until then — see `docs/10` "Configuration & secrets"; a
   `workflow_dispatch` run is the way to test the credentials first), ✅ **`ci.yml` landed with Wave 5** — typecheck · lint · test ·
   `wrangler deploy --dry-run` · `git diff --exit-code`, on a clean checkout, no credentials needed — so what
   is left here is: uncomment `[[routes]]` / `workers_dev = false` in `wrangler.toml` with the real hostname,
   add the `preview_id`, set `DEPLOY_ARMED=true` to wake the already-written deploy job, and write the Pages
   half for `apps/mobile/dist` (deliberately not written: it needs a Pages project **and** the decision about
   which hostname the PWA is built against, because `build:web` bakes it into the service worker's caching
   routes). Confirm `GET /v1/health` reports `"dataset":"kv"` and
   `datasetBuildsThisIsolate: 0`. Also **blocked** on a domain + a Cloudflare account (no auth in this
   environment). *(**Own crawl → KV/R2** is now a separate, smaller job: the KV/R2 pipeline exists — only the
   source needs swapping, in `scripts/build-dataset.mts`. It buys self-reliance and true zh-Hans.)*
4. **Street-level stop photos** ([ADR-050](./08-decision-log.md#adr-050--stop-imagery-google-street-view-deep-link-now-hk-streetscape-360-as-the-inline-target)) —
   the Google Street View **deep link** is hours of work, keyless and free; do it with or before the map work.
   Then **Streetscape 360** inline, once we know whether a coordinate→panorama lookup works without their JS
   SDK (email `3dmap@landsd.gov.hk` for the free key and ask).
5. **Map view** (MapLibre) for Nearby — the tiles are already solved: consume `lib/tileSource.ts` and it
   inherits the LandsD basemap + label overlay that `MiniMap` uses.
6. **Honest-motion slice** — number-flip / split-flap ETA animation, freshness pulse, shimmer skeleton,
   reduced-motion + a11y pass (Reanimated is installed/wired but unused), swipe-to-favourite + haptics.
7. **Departure-board mode** (ADR-026 follow-up) — an alternate Nearby view: one ETA-sorted stream of next
   departures across nearby stops; the natural home for the Split-Flap / Dot-Matrix display liveries.
8. **Direction-aware stop clustering** ([ADR-042](./08-decision-log.md#adr-042--direction-aware-same-kerb-clustering-n-member-places-supersedes-adr-022s-pair-merge--invariant) — study in `.context/stop-merge-study/`).
   **Quick win ✅ done (2026-06-11):** the existing cross-operator pair merge now applies a **direction gate** —
   reject a candidate whose stops' **mean travel bearings** disagree by >45°, unless a co-run KMB+CTB route lists
   both at the same sequence position (`directionAgrees`/`bearingDeg` in `dataset.ts`). **Backend now fully built
   & verified (2026-06-11):** N-member single-linkage clustering (`buildPlaces`) with cluster-level vetoes +
   bearing-spread cap + same-operator members; per-place ETA fetch (KMB `stop-eta` 1 call/pole, CTB per-route to a
   budget, dedupe) returning an honest `routeCount`; `/v1/stop` carries member poles + per-route pole ids; name
   chosen once. Belair → 2 kerb-split places (live + snapshot); ≈2,010 clusters / 5,461 stops. **Place UI now built
   (2026-06-11):** Nearby cards show soonest ≤6 + "+N more routes" (honest `routeCount`); **Place detail** groups
   routes under their pole with a multi-pin `MiniMap`, a walk *range*, and route→stop→place nav (`?pole` anchor).
   **Member-keyed favourites ✅ done (2026-06-15):** per-route saving keyed on the member pole id
   (`${operator}:${eta.stopId}`) — favourite via the route-schematic bottom sheet + a per-row `SaveStar` in Place
   detail; Favourites-tab groups by place (resolve each saved pole → place via `getStop`). See item 0.
   **Direction tag ✅ done (2026-06-15):** a place's `meanBearingDeg` rides on the wire `Stop.bearingDeg`;
   `formatBearing` (`@nextbus/core`) renders a localized 8-point "-bound" label preceded by a `BearingArrow`
   (rotated compass arrow) on the Nearby card + Place summary — Belair now reads "↗ Northeast-bound" vs
   "↙ Southwest-bound" (browser-confirmed). Same pass: operators comma-separate ("Citybus, KMB"); `formatDistance`
   drops the unit space ("200m"). **Confidence + audit ✅ done (2026-06-15):** every `IndexPlace` carries a 0–100
   `confidence` + `bearingSpreadDeg` (`placeConfidence`); high-spread audit cleared the risky tail (22 GOOD / 1
   UNCERTAIN / 0 direction fusions — `.context/stop-merge-study/high-spread-audit.md`).
   **Remaining (ADR-042 "Open follow-ups"):** (a) **circular-route heading** — a "which way round" cue for loop
   routes like KMB 284; (b) **cluster-review UI** — a one-off internal tool to eyeball/accept-split groupings,
   sorted by `confidence` worst-first; (c) optional **18-district gazetteer** to upgrade the direction tag to the
   friendlier "towards {district}" wording (compass ships now; "towards X" isn't otherwise derivable).

## 📍 Key file pointers
- DataSource seam → `packages/core/src/datasource.ts`; EdgeClient → `packages/api-client/src/index.ts`
- Edge logic → `apps/edge/src/{nearby,stop-route,search-index}.ts` (`stop-route.ts` has `resolveMembers`/
  `toMergedStop` for `P:` place ids); multi-op index + same-kerb `buildPlaces` →
  `packages/data-normalize/src/dataset.ts` (KMB own-crawl in `kmb-static.ts`, for the future)
- **Dataset pipeline (ADR-055)** → seam + KV reads `apps/edge/src/dataset.ts`; shard shapes/keys
  `packages/data-normalize/src/shards.ts`; build + publish `apps/edge/scripts/{build-dataset,publish-dataset}.mts`
  (`pnpm dataset:build` / `pnpm dataset:publish`); schedule `.github/workflows/dataset.yml`; bindings
  `apps/edge/wrangler.toml` + `src/{env.ts,bindings.d.ts}`. Health check → `GET /v1/health`
- **ETA coalescing (ADR-057)** → `apps/edge/src/eta-cache.ts` (`coalesce`, `ETA_TTL_SEC`)
- **The live protocol (ADR-056)** → frames `packages/contract/src/wire/live.ts` → `asyncapi.json`; rules
  `packages/core/src/live.ts` + `spec/live.spec.json`; the port `packages/ports/src/live-transport.ts`;
  engines `packages/api-client/src/live/{engine,poll,memory,socket,controller}.ts`; where the API is
  `packages/api-client/src/endpoint.ts`; the shard `apps/edge/src/{live,eta-hub}.ts`; the screen's ten lines
  `apps/mobile/lib/useLiveEtas.ts`; the proofs `apps/mobile/test/seam-substitution.test.tsx` +
  `packages/api-client/test/live-matrix.test.ts` + `apps/edge/test/eta-hub.test.ts`; the gates
  `scripts/check-view-transport-free.mjs` + `scripts/check-one-endpoint-declaration.mjs`
- **CI / config topology** → `.github/workflows/ci.yml` (+ `dataset.yml`); the variable inventory
  `.env.example` at the root, with the loaded files at `apps/{mobile,web}/.env.example`; docs/10
  "Configuration & secrets"
- **Tiles (ADR-049)** → Worker proxy `apps/edge/src/tiles.ts`; client seam `apps/mobile/lib/tileSource.ts`;
  consumer `apps/mobile/components/MiniMap.tsx`; projection maths `packages/core/src/mercator.ts`
- **PWA / offline (ADR-058)** → `apps/mobile/workbox.config.mjs` · `apps/mobile/scripts/build-web.mjs`
  (`pnpm --filter @nextbus/mobile build:web`) · `apps/mobile/lib/serviceWorker.ts` ·
  `apps/mobile/providers/QueryProvider.tsx` · fix snapping `packages/core/src/geo-snap.ts`
- **The domain kernel (Wave 2)** → `packages/core/src/{stop-name,stop-detail,route-detail,mercator,geo-snap}.ts`,
  each pinned by `packages/core/spec/<module>.spec.json` and consumed by `test/<module>.test.ts`
- **The derived client view (WP4-0, ADR-068)** → `packages/core/src/stop-card.ts`: `displayName`,
  `stopCardCaption`, `stopCardView` (one card) and `nearbyView` (the ordered list), plus `etaUrgency`,
  `etaReadout` and `remarkView` in `src/eta.ts`. **`apps/mobile` derives nothing** — `StopRow` takes a
  whole `StopCardView`, `EtaBadge` takes `{label, urgency, stale}`, `RemarkTag` takes a `RemarkView`,
  `StopName` takes a `StopCardName`. Adding a rule to a screen is now the smell: it belongs here, or
  `apps/web` will not see it
- **Error taxonomy (ADR-064)** → table `packages/contract/src/wire/responses.ts` (`ERROR_CODES`); the only
  way to build a failure `apps/edge/src/errors.ts`; client `EdgeRequestError` in `packages/api-client`
- Tests → `apps/edge/test/*.test.ts` (workerd + simulated KV/R2) · `packages/core/test/*.test.ts` (the
  corpus) · `apps/mobile/lib/*.test.ts`; `pnpm test`
- Screens → `apps/mobile/app/(tabs)/index.tsx` (Nearby), `app/stop/[id].tsx`, `app/route/[id].tsx`,
  `app/(tabs)/favorites.tsx`; tab shell + floating bar → `app/(tabs)/_layout.tsx` (geometry in
  `apps/mobile/lib/tabBarLayout.ts`); location → `apps/mobile/lib/useLocation.ts`
- **Design tokens → `packages/ui/tokens.json`** — the one file a human edits (DTCG, WP3-1). Everything
  else is generated by `pnpm --filter @nextbus/ui tokens:emit` and drift-gated: `src/tokens.generated.ts`,
  `preset.js`, `apps/mobile/global.css`, `generated/tokens.json` (resolved, for build scripts),
  `generated/NextBusTokens.{swift,kt}`. Hand-written and *not* generated: `src/themes.ts` (the
  light/dark var maps) and `src/elevation.ts` (`elevationStyle()`, the one iOS/Android/web mapping).
  `src/typography.ts` and `src/tokens.ts` are **deleted** — their values live in `tokens.json`.
  (Spec: [`docs/09`](./09-theme.md))
- Design-system primitives → `apps/mobile/components/Text.tsx`, `Card.tsx`, **`Icon.tsx`** (Lucide),
  **`GlassView.tsx`** (liquid-glass; web SVG refraction via `apps/mobile/lib/liquidGlass.ts`, ported from
  nikdelvin/liquid-glass),
  **`StopRow.tsx`** (flat nearby/favorites item); distance/walk helpers → `packages/core/src/geo.ts`;
  theme resolver → `apps/mobile/lib/useTheme.ts`; fonts/splash → `apps/mobile/app/_layout.tsx`
- Prefs (theme/appearance/locale/**favorites**, Zustand+persist) → `apps/mobile/lib/preferences.ts`;
  Settings (language + appearance) → `apps/mobile/app/(tabs)/settings.tsx`; Ink theme (`themes[mode]`) → `packages/ui/src/themes.ts`
- Decisions → [`docs/08`](./08-decision-log.md)

import type { LucideIcon } from 'lucide-react'
import {
  type ReactNode,
  type RefObject,
  useCallback,
  useEffect,
  useId,
  useRef,
  useState,
} from 'react'
import {
  DEFAULT_DETENT,
  type Detent,
  dragVelocity,
  ROUTE_DETENTS,
  resist,
  resolveDetent,
  settleDetent,
  stepDetent,
} from './detents'
import { SheetScroll } from './SheetScroll'

/**
 * **A sheet that rests at named heights and can be dragged between them** — the round-2 mockup's grab
 * handle, as a component with no NextBus vocabulary in it.
 *
 * It knows about detents, a handle, a drag and a scroll container. It does not know about routes,
 * stops or maps: what it holds is `children`. That is deliberate and is the shape the owner asked for
 * — a screen assembled from parts rather than one file that does everything — and it is what would let
 * this move to a shared component library without a rewrite.
 *
 * ## Height is a fraction, never a pixel
 *
 * Everything in `detents.ts` is a fraction of the container, because a sheet that stores pixels is a
 * sheet that is wrong after a rotation, a keyboard, or a mobile browser's chrome bar sliding away. The
 * pixels only exist for the duration of one drag.
 *
 * ## Why the drag is on the handle and the wheel is not chained
 *
 * The sheet moves by its handle. Scrolling the list inside it scrolls the list, and does **not** raise
 * the sheet first — the Apple-Maps behaviour, which round 3 had as a toggle and which is a real
 * decision rather than a detail: chaining makes every flick of a long list a potential resize, and
 * this list is 40 rows long. `onDetentChange` is reported so a screen can react (collapsing a header,
 * padding a camera); the sheet itself is the only thing that moves it.
 */
export function DraggableSheet({
  children,
  detents = ROUTE_DETENTS,
  initial = DEFAULT_DETENT,
  onDetentChange,
  label,
  labelVisible = false,
  labelIcon: LabelIcon,
  fallbackName,
  onContentScroll,
  pinned,
  scrollerRef,
}: {
  children: ReactNode
  detents?: readonly Detent[]
  /** Which detent to open at, by name. Falls back to the first if the name is not among them. */
  initial?: string
  /** Called whenever the sheet settles, and once on mount. A screen's hook for reacting to the shape. */
  onDetentChange?: (detent: Detent) => void
  /** The sheet's accessible name — it is a region, and an unnamed one is announced as nothing. */
  label: string
  /**
   * Draw the name rather than hiding it, for a sheet whose content is *about* one thing.
   *
   * Home's sheet is a board of many places and its title is carried by the floating card over the map, so
   * a visible heading there was the same words twice — one for the eye and one for a screen reader. Place
   * detail's sheet is one place: the name has to be on screen, and **the same element has to be both**,
   * or the projection grows a duplicate and a screen reader hears the place named twice (ADR-189).
   */
  labelVisible?: boolean
  /** What kind of thing `label` names, drawn before it. */
  labelIcon?: LucideIcon
  /**
   * The region's accessible name for the frames where `label` is empty — a screen whose title is data
   * that has not arrived.
   *
   * It is an `aria-label` and **not a text node**, which is the whole point. A projection compares text
   * (ADR-083), so a placeholder heading would put a generic word into the `loading` state's declared
   * output — and Place detail's spec says, correctly, that the screen has **no name** until the place
   * does: *"borrowing a name from anywhere else would be inventing one."* A region with no accessible
   * name at all is announced as nothing, so the name has to exist somewhere a screen reader can find it
   * and a projection cannot (ADR-189).
   */
  fallbackName?: string
  /**
   * How far the content inside is scrolled, in pixels, whenever that changes.
   *
   * Reported rather than acted on: a sheet has no opinion about anybody's header. The screen uses it
   * to decide whether its chrome is in the way, and *zero* is the value that matters — "back at the
   * top" is a state a rider can reach deliberately, where "scrolled a bit" is not.
   */
  onContentScroll?: (scrollTop: number) => void
  /** Stays above the content while it scrolls. */
  pinned?: ReactNode
  /** The scroll container, for a screen that has to measure it — see `SheetScroll`'s own note. */
  scrollerRef?: RefObject<HTMLElement | null>
}) {
  const resolved = resolveDetent(detents, initial)
  const [detent, setDetent] = useState<Detent>(resolved)
  /** Non-null only while a finger is down. The one place pixels exist. */
  const [dragFraction, setDragFraction] = useState<number | null>(null)
  const host = useRef<HTMLDivElement | null>(null)
  const drag = useRef<{
    startY: number
    startFraction: number
    lastY: number
    lastAt: number
  } | null>(null)
  const headingId = useId()

  const report = useRef(onDetentChange)
  report.current = onDetentChange
  // Once on mount, so a screen never has to guess where the sheet opened.
  // Once, when the sheet opens — so a screen never has to guess where it started. Keyed on the
  // detent's NAME rather than the object: `resolveDetent` builds a fresh one every render, and
  // depending on that would announce the same position on every keystroke of the page.
  useEffect(() => {
    report.current?.(resolveDetent(detents, initial))
  }, [detents, initial])

  const fraction = dragFraction ?? detent.fraction

  const onPointerDown = useCallback(
    (e: React.PointerEvent) => {
      const height = host.current?.parentElement?.clientHeight ?? window.innerHeight
      drag.current = {
        startY: e.clientY,
        startFraction: detent.fraction,
        lastY: e.clientY,
        lastAt: e.timeStamp,
      }
      // Capture so a fast drag that leaves the handle keeps delivering — and so the pointer-up lands
      // here rather than on whatever is underneath. (A hit-test on `pointerup` is what the route
      // mockup needed for its markers; a handle wants the opposite, which is the capture.)
      e.currentTarget.setPointerCapture(e.pointerId)
      setDragFraction(detent.fraction)
      void height
    },
    [detent],
  )

  const onPointerMove = useCallback(
    (e: React.PointerEvent) => {
      const state = drag.current
      if (!state) return
      const height = host.current?.parentElement?.clientHeight ?? window.innerHeight
      // Up is negative in screen space and up means *bigger*, hence the sign.
      const moved = (state.startY - e.clientY) / height
      state.lastY = e.clientY
      state.lastAt = e.timeStamp
      setDragFraction(resist(state.startFraction + moved, detents))
    },
    [detents],
  )

  const onPointerUp = useCallback(
    (e: React.PointerEvent) => {
      const state = drag.current
      if (!state) return
      drag.current = null
      const height = host.current?.parentElement?.clientHeight ?? window.innerHeight
      const velocity = dragVelocity(state.lastY - e.clientY, height, e.timeStamp - state.lastAt)
      const settled = settleDetent(dragFraction ?? detent.fraction, velocity, detents, detent.name)
      setDragFraction(null)
      setDetent(settled)
      report.current?.(settled)
    },
    [detents, detent, dragFraction],
  )

  return (
    <section
      ref={host}
      {...(label ? { 'aria-labelledby': headingId } : { 'aria-label': fallbackName ?? '' })}
      // `pointer-events-auto` because the three map-backed screens make their `<main>` transparent to
      // the pointer so the shared map underneath can be dragged (ADR-190). A sheet is never not
      // interactive, so it takes its events back here rather than at each call site.
      className="pointer-events-auto absolute inset-x-0 bottom-0 z-20 flex flex-col overflow-hidden rounded-t-xl border-border border-t bg-bg"
      style={{
        height: `${fraction * 100}%`,
        // No transition **while dragging** — the sheet must track the finger exactly — and one on
        // release, which is what turns a snap into a settle.
        transition: dragFraction === null ? 'height 260ms cubic-bezier(0.22, 1, 0.36, 1)' : 'none',
      }}
    >
      {/*
        The handle. A `<button>` because it is operable — and operable by keyboard, which a bare drag
        target is not: arrow keys move it a detent at a time, which is the whole of this component's
        keyboard story and is why it is not a `<div>` with a pointer listener.
      */}
      <button
        type="button"
        aria-label={label || (fallbackName ?? '')}
        className="flex w-full shrink-0 cursor-grab touch-none items-center justify-center border-0 bg-transparent py-2 focus-visible:outline focus-visible:outline-2 focus-visible:outline-focus"
        onPointerDown={onPointerDown}
        onPointerMove={onPointerMove}
        onPointerUp={onPointerUp}
        onPointerCancel={onPointerUp}
        onKeyDown={(e) => {
          const step = e.key === 'ArrowUp' ? 1 : e.key === 'ArrowDown' ? -1 : null
          if (step === null) return
          e.preventDefault()
          const next = stepDetent(detents, detent.name, step)
          setDetent(next)
          report.current?.(next)
        }}
      >
        <span aria-hidden="true" className="block h-1 w-9 rounded-pill bg-border" />
      </button>
      {label ? (
        <h2
          id={headingId}
          className={
            labelVisible
              ? 'm-0 flex items-center gap-2 px-4 pb-1 font-semibold text-h3 text-text'
              : 'sr-only'
          }
        >
          {LabelIcon && labelVisible ? (
            <LabelIcon aria-hidden size={22} className="shrink-0 text-accent" />
          ) : null}
          <span className="min-w-0 truncate">{label}</span>
        </h2>
      ) : null}
      {pinned}
      {/* The body fades where its content passes under the handle, and only once it has something above
          it to fade — `SheetScroll` is the scroll container, and the two are one component so that this
          sheet and the modal one cannot disagree about it. */}
      <SheetScroll
        className="min-h-0 flex-1 overflow-y-auto overscroll-contain"
        onScroll={onContentScroll}
        hostRef={scrollerRef}
      >
        {children}
      </SheetScroll>
    </section>
  )
}

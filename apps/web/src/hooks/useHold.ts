import { type MouseEvent, type PointerEvent, useCallback, useEffect, useRef } from 'react'

const HOLD_MS = 500
/** Further than a still finger wanders. */
const SLOP_PX = 10

/**
 * Drops the click that ends a hold. On the window, because by then what the hold opened is under the finger, and
 * the click would land on that and close it. A keyboard's click (`detail` 0) is never the end of a hold.
 */
function swallowRelease() {
  const stop = () => {
    window.removeEventListener('click', swallow, true)
    window.removeEventListener('pointerdown', stop, true)
  }
  const swallow = (e: globalThis.MouseEvent) => {
    if (e.detail === 0) return
    stop()
    e.preventDefault()
    e.stopPropagation()
  }
  window.addEventListener('click', swallow, true)
  window.addEventListener('pointerdown', stop, true)
}

/**
 * Press and hold, by finger or mouse, with a right-click meaning the same.
 *
 * A scroll sends `pointercancel`, which ends the hold. Nothing here reaches a keyboard: give the same action a
 * control.
 */
export function useHold(onHold: (() => void) | undefined) {
  const timer = useRef<ReturnType<typeof setTimeout> | undefined>(undefined)
  const from = useRef({ x: 0, y: 0 })
  const latest = useRef(onHold)
  latest.current = onHold

  const cancel = useCallback(() => clearTimeout(timer.current), [])
  useEffect(() => cancel, [cancel])

  if (onHold === undefined) return {}
  const hold = () => {
    swallowRelease()
    latest.current?.()
  }
  return {
    onPointerDown: (e: PointerEvent) => {
      if (e.button !== 0) return
      from.current = { x: e.clientX, y: e.clientY }
      cancel()
      timer.current = setTimeout(hold, HOLD_MS)
    },
    onPointerMove: (e: PointerEvent) => {
      if (Math.hypot(e.clientX - from.current.x, e.clientY - from.current.y) > SLOP_PX) cancel()
    },
    onPointerUp: cancel,
    onPointerCancel: cancel,
    onPointerLeave: cancel,
    onContextMenu: (e: MouseEvent) => {
      e.preventDefault()
      cancel()
      hold()
    },
  }
}

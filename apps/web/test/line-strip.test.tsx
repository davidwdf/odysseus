// The chip strip's interaction, which no conformance run reaches.
//
// `home.spec.json` declares what the strip *draws* — `each` over the chips the kernel handed it, plus the
// "+N" badge when something is hidden — and the walker checks that against the screen. What it cannot
// check is what happens when a rider taps the badge, because a projection is a still frame. The expansion
// is the owner's own feature ("put +14 in a tappable badge to expand them all"), so the gap between "the
// spec covers the strip" and "the strip works" is exactly the size of this file.
//
// It drives the real component with the real state. Nothing here is mocked: the cap is already applied by
// `homeView` upstream, so the component's whole job is to render what it is given, add one control when
// something is hidden, and add a second when it has expanded.

import type { HomeChip } from '@nextbus/core'
import { t } from '@nextbus/i18n'
import { act } from 'react'
import { createRoot, type Root } from 'react-dom/client'
import { afterEach, beforeEach, describe, expect, it } from 'vitest'
import { LineStrip } from '../src/components/LineStrip'

let container: HTMLElement
let root: Root | null = null

beforeEach(() => {
  container = document.createElement('div')
  document.body.appendChild(container)
  root = createRoot(container)
})
afterEach(() => {
  act(() => root?.unmount())
  root = null
  container.remove()
})

const chip = (n: number): HomeChip => ({
  routeId: `KMB:${n}:outbound:1`,
  stopId: 'KMB:ST311',
  operator: 'KMB',
  routeNo: String(n),
})
const chips = (from: number, to: number) =>
  Array.from({ length: to - from }, (_, i) => chip(from + i))

function render(node: React.ReactNode): void {
  act(() => root?.render(node))
}

/** Every route number currently drawn, in order. */
function drawn(): string[] {
  return [...container.querySelectorAll('span')]
    .filter((el) => el.children.length === 0 && /^[A-Z0-9]+$/.test(el.textContent ?? ''))
    .map((el) => el.textContent ?? '')
}

function press(label: string): void {
  const found = [...container.querySelectorAll('button')].find(
    (b) => b.textContent?.trim() === label || b.getAttribute('aria-label') === label,
  )
  if (!found) throw new Error(`no control labelled "${label}"`)
  act(() => {
    found.dispatchEvent(new MouseEvent('click', { bubbles: true }))
  })
}

describe('the chip strip', () => {
  it('draws exactly what it was given, and no badge when nothing is hidden', () => {
    render(<LineStrip chips={chips(1, 5)} moreChips={[]} more={0} locale="en" />)
    expect(drawn()).toEqual(['1', '2', '3', '4'])
    // **No slice here, and that is the assertion.** The cap is `homeView`'s, which is what lets the
    // published spec say *these chips* rather than "the first six of these" — a claim the conformance
    // format cannot express. A component that re-capped would make the spec wrong about a correct screen.
    expect(container.querySelectorAll('button').length).toBe(0)
  })

  it('reveals the rest when the badge is tapped, and offers a way back', () => {
    render(<LineStrip chips={chips(1, 7)} moreChips={chips(7, 10)} more={3} locale="en" />)
    expect(drawn()).toEqual(['1', '2', '3', '4', '5', '6'])

    press(t('en', 'homeMoreLines', { n: 3 }))
    expect(drawn(), 'expanding shows the hidden chips as well').toEqual([
      '1',
      '2',
      '3',
      '4',
      '5',
      '6',
      '7',
      '8',
      '9',
    ])

    press(t('en', 'homeFewerLines'))
    expect(drawn(), 'collapsing goes back to what the kernel drew').toEqual([
      '1',
      '2',
      '3',
      '4',
      '5',
      '6',
    ])
  })

  it('keeps counting what the wire never sent, even expanded', () => {
    // The `/v1/nearby` case (ADR-194): six drawn, none held back by the cap, and twenty the endpoint
    // could not name. Expanding reveals nothing, so the badge must stay — and must still say twenty.
    render(<LineStrip chips={chips(1, 7)} moreChips={[]} more={20} locale="en" />)
    const badge = t('en', 'homeMoreLines', { n: 20 })
    expect(container.textContent).toContain(badge)
    // No collapse control, because there is nothing to collapse: the badge is a statement here, not an
    // affordance that has been used. A rider who tapped it and saw nothing change would read the strip
    // as broken rather than as complete.
    expect(
      [...container.querySelectorAll('button')].some(
        (b) => b.getAttribute('aria-label') === t('en', 'homeFewerLines'),
      ),
    ).toBe(false)
  })

  it('sums what the cap hid and what the wire missed into one badge', () => {
    // A rider cannot act on the difference, and two badges reading "+3" and "+20" beside each other is
    // arithmetic asked of the wrong person — so `homeView` adds them and this draws the one number.
    render(<LineStrip chips={chips(1, 7)} moreChips={chips(7, 10)} more={23} locale="en" />)
    expect(container.textContent).toContain(t('en', 'homeMoreLines', { n: 23 }))
    press(t('en', 'homeMoreLines', { n: 23 }))
    // Three of the twenty-three were the cap's and are now on screen; twenty remain unnamed.
    expect(container.textContent).toContain(t('en', 'homeMoreLines', { n: 20 }))
  })

  it('draws nothing at all for a place with no other routes', () => {
    render(<LineStrip chips={[]} moreChips={[]} more={0} locale="en" />)
    expect(container.textContent).toBe('')
  })

  it('makes every chip a control only when there is somewhere to go', () => {
    const opened: string[] = []
    render(
      <LineStrip
        chips={chips(1, 4)}
        moreChips={[]}
        more={0}
        locale="en"
        onPress={(line) => opened.push(line.routeId ?? '')}
      />,
    )
    expect(container.querySelectorAll('button').length).toBe(3)
    press('2')
    expect(opened).toEqual(['KMB:2:outbound:1'])

    // Without a handler they are plain badges — a control that does nothing is the one thing on the card
    // a rider cannot act on, and a `<button>` promises otherwise to a keyboard and a screen reader.
    act(() => root?.render(<LineStrip chips={chips(1, 4)} moreChips={[]} more={0} locale="en" />))
    expect(container.querySelectorAll('button').length).toBe(0)
  })
})

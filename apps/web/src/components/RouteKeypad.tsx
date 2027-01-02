import type { SearchKeypad } from '@nextbus/core'
import { t } from '@nextbus/i18n'
import { Delete } from 'lucide-react'
import type { ReactNode } from 'react'
import { useLocale } from '../providers/LocaleProvider'

/**
 * The smart route keypad: the letters that can follow on the left, and a phone's number pad on the right.
 *
 * It decides nothing, not even which keys are live: `searchView.keypad` says. A dimmed key means no route
 * number in the rider's current filter goes on that way. The digits never move, whatever the letters do.
 */
export function RouteKeypad({
  keypad,
  value,
  onChange,
}: {
  keypad: SearchKeypad
  /** The current prefix — what a key appends to, and what backspace removes from. */
  value: string
  onChange: (next: string) => void
}) {
  const locale = useLocale()
  const append = (ch: string) => onChange(value + ch)
  // Never more than twelve letters can follow, so they always fit, and the fewer the larger.
  const columns = Math.ceil(keypad.letters.length / ROWS)

  return (
    <div className="flex h-[212px] gap-3 px-3">
      <div
        className="grid flex-[0.38] auto-rows-fr gap-1.5"
        style={{ gridTemplateColumns: `repeat(${columns}, minmax(0, 1fr))` }}
      >
        {keypad.letters.map((letter) => (
          <Key
            key={letter.char}
            enabled={letter.enabled}
            onPress={() => append(letter.char)}
            label={letter.char}
          >
            <span className="text-h2 font-bold">{letter.char}</span>
          </Key>
        ))}
      </div>
      <div className="grid flex-[0.62] auto-rows-fr grid-cols-3 gap-1.5">
        {keypad.digits.map((digit) => (
          <Key
            key={digit.char}
            enabled={digit.enabled}
            onPress={() => append(digit.char)}
            label={digit.char}
            // Under the 8, as on a phone.
            className={digit.char === '0' ? 'col-start-2' : undefined}
          >
            <span className="text-h2 font-bold tabular-nums">{digit.char}</span>
          </Key>
        ))}
        <Key
          enabled={keypad.backspace}
          onPress={() => onChange(value.slice(0, -1))}
          label={t(locale, 'keypadBackspace')}
        >
          <Delete aria-hidden width={22} height={22} />
        </Key>
      </div>
    </div>
  )
}

/** How many keys stand one above another. */
const ROWS = 4

/**
 * One key. `enabled: false` renders it **present but inert** rather than hidden, which is the honest
 * treatment: a rider learns that this pad has ten digits and that six of them cannot continue their number,
 * where a shrinking grid would move the keys under their thumb between taps.
 */
function Key({
  enabled,
  onPress,
  label,
  className = '',
  children,
}: {
  enabled: boolean
  onPress: () => void
  label: string
  className?: string
  children: ReactNode
}) {
  return (
    <button
      type="button"
      aria-label={label}
      disabled={!enabled}
      onClick={onPress}
      className={`flex min-w-0 items-center justify-center rounded-xl border border-border bg-surface ${
        enabled ? 'text-text active:opacity-60' : 'text-muted opacity-40'
      } focus-visible:outline focus-visible:outline-2 focus-visible:outline-focus ${className}`}
    >
      {children}
    </button>
  )
}

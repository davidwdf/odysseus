import {
  cleanTag,
  type OperatorId,
  type StopCardName,
  type StopCardRow,
  tagsInUse,
  tagsOf,
} from '@nextbus/core'
import { t } from '@nextbus/i18n'
import { type FormEvent, useState } from 'react'
import { offeredTags, usePreferences } from '../lib/preferences'
import { useLocale } from '../providers/LocaleProvider'
import { BottomSheet } from './BottomSheet'
import { RouteChip } from './RouteChip'

/** Everything saved, or what one hashtag is on. */
export function TagFilter({
  tags,
  chosen,
  onChoose,
}: {
  tags: readonly string[]
  chosen: string | null
  onChoose: (tag: string | null) => void
}) {
  const locale = useLocale()
  return (
    <div className="flex shrink-0 gap-2 overflow-x-auto px-4 pt-1 pb-2 [scrollbar-width:none] [&::-webkit-scrollbar]:hidden">
      <Tag label={t(locale, 'tagEverything')} on={chosen === null} onClick={() => onChoose(null)} />
      {tags.map((tag) => (
        <Tag key={tag} label={`#${tag}`} on={tag === chosen} onClick={() => onChoose(tag)} />
      ))}
    </div>
  )
}

/** The hashtags of one saved route, to turn on and off, and a place to write a new one. */
export function TagPicker({ favourite }: { favourite: string }) {
  const locale = useLocale()
  const tags = usePreferences((s) => s.favouriteTags)
  const toggle = usePreferences((s) => s.toggleTag)
  const [typed, setTyped] = useState<string | null>(null)
  const mine = tagsOf(tags, favourite)
  const used = tagsInUse(tags)
  // As they stood at first, with a few to start from: a tag does not move, or go, under the finger that taps it.
  const [order] = useState(() =>
    offeredTags(used, [
      t(locale, 'tagIdeaHome'),
      t(locale, 'tagIdeaWork'),
      t(locale, 'tagIdeaSchool'),
    ]),
  )

  const add = (event: FormEvent) => {
    event.preventDefault()
    const clean = cleanTag(typed ?? '')
    // Already on it: saying so again must not take it off.
    if (clean !== null && !mine.some((tag) => tag.toLowerCase() === clean.toLowerCase()))
      toggle(favourite, clean)
    setTyped(null)
  }

  if (typed !== null)
    return (
      <form onSubmit={add} className="flex items-center gap-2">
        <span className="flex min-h-11 min-w-0 flex-1 items-center rounded-lg border border-border bg-bg px-3 focus-within:outline focus-within:outline-2 focus-within:outline-focus">
          <span aria-hidden className="text-body text-subtle">
            #
          </span>
          <input
            // biome-ignore lint/a11y/noAutofocus: the rider has just asked to type here.
            autoFocus
            aria-label={t(locale, 'tagNew')}
            value={typed}
            onChange={(e) => setTyped(e.target.value)}
            enterKeyHint="done"
            autoCapitalize="none"
            autoComplete="off"
            // 16 px, or iOS zooms the page into the field.
            className="min-w-0 flex-1 border-0 bg-transparent p-0 text-[16px] text-text outline-none"
          />
        </span>
        <button
          type="submit"
          className="min-h-11 shrink-0 rounded-pill border-0 bg-accent px-4 text-label text-accent-contrast focus-visible:outline focus-visible:outline-2 focus-visible:outline-focus"
        >
          {t(locale, 'tagAdd')}
        </button>
      </form>
    )

  return (
    <fieldset className="m-0 flex min-w-0 flex-wrap gap-2 border-0 p-0">
      <legend className="sr-only">{t(locale, 'tagTitle')}</legend>
      {[...new Set([...order, ...used])].map((tag) => (
        <Tag
          key={tag}
          label={`#${tag}`}
          on={mine.includes(tag)}
          onClick={() => toggle(favourite, tag)}
        />
      ))}
      <button
        type="button"
        onClick={() => setTyped('')}
        className="rounded-pill border border-border border-dashed bg-transparent px-3 py-1.5 text-label text-muted focus-visible:outline focus-visible:outline-2 focus-visible:outline-focus active:opacity-60"
      >
        {`+ ${t(locale, 'tagNew')}`}
      </button>
    </fieldset>
  )
}

/** A saved route whose hashtags the rider is changing. */
export interface TaggedLine {
  favourite: string
  operator: OperatorId
  routeNo: string
  headline?: string | undefined
  stop: StopCardName
}

export function taggedLine(row: StopCardRow, stop: StopCardName): TaggedLine | null {
  const { favourite, operator, routeNo, headline } = row
  return favourite === undefined ? null : { favourite, operator, routeNo, headline, stop }
}

/** The hashtags of a route held down on Home. */
export function TagSheet({ line, onClose }: { line: TaggedLine; onClose: () => void }) {
  const locale = useLocale()
  return (
    <BottomSheet
      titleId={TITLE_ID}
      onClose={onClose}
      header={
        <div className="flex items-center gap-3 pb-2">
          <RouteChip operator={line.operator} routeNo={line.routeNo} />
          <div className="min-w-0 flex-1">
            <h2 id={TITLE_ID} className="m-0 truncate text-body text-text">
              {line.headline ?? t(locale, 'tagEdit')}
            </h2>
            <p className="m-0 truncate text-caption text-subtle">{line.stop.label}</p>
          </div>
        </div>
      }
    >
      <div className="px-3 pt-2 pb-3">
        <p aria-hidden className="m-0 mb-2 text-label text-muted">
          {t(locale, 'tagTitle')}
        </p>
        <TagPicker favourite={line.favourite} />
      </div>
    </BottomSheet>
  )
}

/** A toggle, whose state is announced and not only coloured. */
function Tag({ label, on, onClick }: { label: string; on: boolean; onClick: () => void }) {
  return (
    <button
      type="button"
      aria-pressed={on}
      onClick={onClick}
      className={`max-w-full shrink-0 truncate rounded-pill border px-3 py-1.5 text-label focus-visible:outline focus-visible:outline-2 focus-visible:outline-focus ${
        on
          ? 'border-transparent bg-text text-bg'
          : 'border-border bg-surface text-text active:opacity-60'
      }`}
    >
      {label}
    </button>
  )
}

const TITLE_ID = 'tag-sheet-title'

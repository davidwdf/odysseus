import { t } from '@nextbus/i18n'
import { linkOpener } from '../adapters/links'
import { tileSource } from '../adapters/tileSource'
import { useLocale } from '../providers/LocaleProvider'

/**
 * The mandatory Lands Department credit: the logo plus the copyright notice, linked to their disclaimer.
 *
 * Their terms make **both** parts required and **on the map face**, so this is a licence obligation rather
 * than decoration (ADR-049) — which is why it is a required member of the `TileSource` port. The notice is
 * a real link, not plain text: the mistake the old OSM attribution made.
 *
 * ## It belongs to the layer now, and that fixed a live defect (ADR-189)
 *
 * It used to live inside `MiniMap`, which was the only thing that drew it — so when Home and Route detail
 * got MapLibre maps they drew Lands Department tiles with **no credit at all**, for as long as each had
 * had a map. `MapSurface` renders it now, once, for the one map the whole app shares, and
 * `test/map-credit.test.tsx` holds it there. That is a stronger guarantee than the screen-level spec slot
 * it replaces: the slot covered the one screen that was already compliant, and the two that were not
 * passed it by not being it.
 */
export function MapAttribution({ className }: { className?: string }) {
  const locale = useLocale()
  return (
    <div
      className={`absolute bottom-0 right-0 flex items-center gap-1 rounded-tl-md bg-bg/85 py-1 pl-1.5 pr-2 ${className ?? ''}`}
    >
      {tileSource.attribution.logo ? (
        <img
          src={tileSource.attribution.logo}
          alt={t(locale, 'mapAttribution')}
          width={16}
          height={16}
          className="h-4 w-4 object-contain"
        />
      ) : null}
      <button
        type="button"
        aria-label={tileSource.attribution.a11yLabel[locale]}
        onClick={() => linkOpener.open(tileSource.attribution.href)}
        className="border-0 bg-transparent p-0 text-[9px] leading-3 text-subtle focus-visible:outline focus-visible:outline-2 focus-visible:outline-focus"
      >
        {tileSource.attribution.notice[locale]}
      </button>
    </div>
  )
}

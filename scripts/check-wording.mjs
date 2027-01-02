#!/usr/bin/env node
// Gate: one thing is said one way. Each rule here is a mismatch that shipped: the stop page said "(Circular)"
// where search said "via", "Leave now" had two Chinese phrases, and "live" was both 即時 and 實時.
// `--selftest` watches each rule fail.

import { execFileSync } from 'node:child_process'
import { readFileSync } from 'node:fs'
import { dirname, join } from 'node:path'
import { fileURLToPath } from 'node:url'
import { CATALOGUE } from '../packages/i18n/src/catalogue.ts'

const repoRoot = join(dirname(fileURLToPath(import.meta.url)), '..')
const CATALOGUE_FILE = 'packages/i18n/src/catalogue.ts'

/** Words we do not use, and the one we do. Add a pair when a second word for something turns up. */
const AVOID = {
  en: [
    [/\btimetabled\b/i, 'scheduled'],
    [/\breal time\b/i, 'real-time'],
    [/\b(favorite|color|center|canceled|gray|neighborhood)/i, 'the British spelling'],
    [/\.\.\./, '…'],
  ],
  'zh-Hant': [
    [/實時/, '即時'],
    [/線路/, '路線'],
    [/搜索/, '搜尋'],
    [/\.\.\./, '…'],
  ],
  'zh-Hans': [
    [/即时/, '实时'],
    [/线路/, '路线'],
    [/搜寻/, '搜索'],
    [/\.\.\./, '…'],
  ],
}

/** `headsign` and its Kotlin twin. A literal language is an identity, not wording, so it is not matched. */
const HEADSIGN_FILES = /\/(stop-name\.ts|StopName\.kt)$/
const RAW_DESTINATION =
  /\bdestination\)?[?!]*\.?(\[(?!['"]|Locale\.)|get(OrDefault)?\((?!Locale\.))/
/** Words typed into an Android screen. The web's are caught by `check-no-derivation` and the boundary rules. */
const TYPED_COPY =
  /\b(Text\(|(contentDescription|stateDescription|text|title) = )\s*"[^"$]*[A-Za-z]{2}|"[^"]*\p{Script=Han}/u

const isComment = (line) => /^\s*(\/\/|\*|\/\*)/.test(line)

function checkCatalogue(catalogue) {
  const found = []
  const seen = new Map()
  for (const [key, entry] of Object.entries(catalogue)) {
    for (const [locale, pairs] of Object.entries(AVOID))
      for (const [bad, use] of pairs)
        if (bad.test(entry[locale])) found.push(`${key} (${locale}): use ${use}`)
    const first = seen.get(entry.en)
    if (!first) seen.set(entry.en, key)
    else
      for (const locale of ['zh-Hant', 'zh-Hans'])
        if (catalogue[first][locale] !== entry[locale])
          found.push(`${key} and ${first} are the same in English but not in ${locale}`)
  }
  return found
}

function checkSource(file, src) {
  const android = file.startsWith('apps/android/app/src/main/') && file.endsWith('.kt')
  const found = []
  src.split('\n').forEach((line, i) => {
    if (isComment(line)) return
    if (!HEADSIGN_FILES.test(file) && RAW_DESTINATION.test(line))
      found.push(`${file}:${i + 1} reads a destination itself: use headsign()`)
    if (android && TYPED_COPY.test(line))
      found.push(`${file}:${i + 1} has words typed into it: use the catalogue`)
  })
  return found
}

function checkUsed(keys, text) {
  const used = new Set(
    [...text.matchAll(/['"](\w+)['"]|R\.\w+\.(\w+)|@string\/(\w+)/g)].map(
      (m) => m[1] ?? m[2] ?? m[3],
    ),
  )
  return keys.filter((key) => !used.has(key)).map((key) => `${key} is not used anywhere: delete it`)
}

function selftest() {
  const web = 'packages/core/src/x.ts'
  const app = 'apps/android/app/src/main/kotlin/X.kt'
  const say = (en, hant, hans = hant) => ({ en, 'zh-Hant': hant, 'zh-Hans': hans })
  const scenarios = [
    ['a clean catalogue', checkCatalogue({ a: say('Stop', '車站'), b: say('Route', '路線') }), 0],
    [
      'two translations of one phrase',
      checkCatalogue({ a: say('Go', '去', '去'), b: say('Go', '出發', '去') }),
      1,
    ],
    ['a word we do not use', checkCatalogue({ a: say('Live', '實時') }), 1],
    ['headsign', checkSource(web, 'headsign(route.destination, locale)'), 0],
    ['a destination read directly', checkSource(web, 'route.route.destination?.[locale]'), 1],
    ['the same in Kotlin', checkSource('X.kt', 'eta.destination?.get(opts.locale)'), 1],
    ['a destination as an identity', checkSource(web, "eta.destination?.['zh-Hant']"), 0],
    ['copy in an Android screen', checkSource(app, 'Text("No buses")'), 1],
    ['Chinese in an Android screen', checkSource(app, 'val x = "沒有"'), 1],
    ['a catalogue string', checkSource(app, 'Text(stringResource(R.string.noBuses))'), 0],
    ['an unused string', checkUsed(['a', 'b', 'c'], "t(locale, 'a') R.string.b"), 1],
  ]
  const failed = scenarios.filter(([, found, want]) => found.length !== want)
  for (const [name, found, want] of failed) console.error(`✗ ${name}: ${found.length}, not ${want}`)
  if (failed.length > 0) process.exit(1)
  console.log(`✓ check-wording --selftest: ${scenarios.length} scenarios`)
}

if (process.argv.includes('--selftest')) {
  selftest()
  process.exit(0)
}

const files = execFileSync(
  'git',
  ['ls-files', '--cached', '--others', '--exclude-standard', '--', 'apps', 'packages'],
  { cwd: repoRoot, encoding: 'utf8', maxBuffer: 32 * 1024 * 1024 },
)
  .split('\n')
  .filter((file) => /\.(tsx?|kt|xml)$/.test(file))
  .filter((file) => !/\/(generated|test|scripts)\//.test(file) && file !== CATALOGUE_FILE)

const sources = []
for (const file of files) {
  try {
    sources.push([file, readFileSync(join(repoRoot, file), 'utf8')])
  } catch {
    // Deleted but not staged.
  }
}

const found = [
  ...checkCatalogue(CATALOGUE),
  ...sources.flatMap(([file, src]) => checkSource(file, src)),
  ...checkUsed(Object.keys(CATALOGUE), sources.map(([, src]) => src).join('\n')),
]
if (found.length > 0) {
  console.error(`✗ wording\n\n  ${found.join('\n  ')}`)
  process.exit(1)
}
console.log(`✓ wording: ${Object.keys(CATALOGUE).length} strings, ${sources.length} source files`)

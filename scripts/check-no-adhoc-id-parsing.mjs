#!/usr/bin/env node
// Gate: an id is opaque. Every fact inside one is also a field on the wire, so nothing reads it back out —
// not with an inline split (WP1-2), and not through the parser either. Three places may still take an id
// apart: `packages/core/src/ids.ts`, which mints them; the edge and the live protocol, which ask only
// *whether* a string from outside is an id; and the migration of ids saved under the old scheme.
//
// WHY A MECHANICAL CHECK, WHEN THE SITES ARE ALREADY FIXED
// Because the fix does not stay fixed on its own. `id.split(':')[0]` is three seconds of typing, it
// reads as obviously correct, and it *is* correct until the scheme changes: a place id used to begin
// `"P"`, which got cast to `OperatorId` and painted a pin in the fallback colour. Nothing
// threw, no test failed, and the only symptom was a wrong pixel nobody could trace back to a cause. A
// review habit does not catch that reliably; twelve sites accumulated while everyone was reviewing
// carefully. So the property is enforced instead of hoped for.
//
// The allowlist below is **empty, and that is the whole point** — the twelve sites the plan
// enumerated are drained. It stays here, with its format documented, because a temporary exception
// must be possible to record explicitly; the check fails on any finding that is not listed, and also
// on any listed entry that no longer matches, so the list can shrink but never quietly rot.
//
// KEYED ON A CODE SNIPPET, NOT A LINE NUMBER, deliberately: the plan's own list of these sites drifted
// by two lines between being written and being worked on, because someone added a comment above one
// of them. A gate whose allowlist goes stale every time an unrelated line is inserted teaches people
// to regenerate it without reading it, which is worse than having no gate.
//
// Run `node scripts/check-no-adhoc-id-parsing.mjs --selftest` to watch each rule fail on purpose.

import { execFileSync } from 'node:child_process'
import { readFileSync } from 'node:fs'
import { dirname, join, relative, sep } from 'node:path'
import { fileURLToPath } from 'node:url'

const repoRoot = join(dirname(fileURLToPath(import.meta.url)), '..')

/**
 * The shapes of ad-hoc id parsing that have actually appeared in this repository. Each is a way of
 * reading a *structural delimiter* of the id grammar — `:` between fields, `+` between a legacy place
 * id's members, `|` between the halves of a favourite key — without going through the parser.
 *
 * Not covered, and worth knowing about rather than assuming away: id *introspection* that never
 * splits, e.g. `stopId.includes(`${op}:`)`. It is a genuine
 * instance of the same problem (a raw stop id of `CTB99999` under KMB would false-match Citybus),
 * but a pattern general enough to catch it flags plenty of innocent string work, and a gate with a
 * high false-positive rate gets bypassed. Recorded in the WP1-2 report instead of half-caught here.
 */
const PATTERNS = [
  {
    id: 'split-colon',
    re: /\.split\((['"]):\1\)/,
    hint: 'read the field the wire carries (operator, routeNo, bound, operatorRouteId, …)',
  },
  {
    id: 'split-plus',
    re: /\.split\((['"])\+\1\)/,
    hint: 'read `Stop.poleIds`',
  },
  {
    id: 'split-pipe',
    re: /\.split\((['"])\|\1\)/,
    hint: 'use parseFavoriteRouteKey from @nextbus/core',
  },
  {
    id: 'place-prefix-test',
    re: /\.startsWith\((['"])P:\1\)/,
    hint: 'no current id has this form; a saved one goes through migrateFavouriteKeys / migrateRecentStops',
  },
]

/** Functions that take an id apart, and the files that may name them. */
const VALIDATOR_FILES = new Set([
  'apps/edge/src/index.ts',
  'apps/edge/src/stop-route.ts',
  'packages/core/src/live.ts',
])
const MIGRATION_FILES = new Set(['packages/core/src/favourites.ts'])
/** The suites of the parser and of the migration, which have to call what they test. */
const PARSER_TESTS = new Set([
  'packages/core/test/ids.test.ts',
  'packages/core/test/favourites.test.ts',
])

const PARSER = {
  id: 'parser-call',
  re: /\b(parseRouteId|parseStopId)\b/,
  hint:
    'read the field the wire carries. Only a check that input from outside *is* an id may parse one, ' +
    'as `parseStopId(id) === null`, in the files VALIDATOR_FILES names',
}
const LEGACY = {
  id: 'legacy-migration',
  re: /\b(migrateStopId|expandLegacyFavoriteKey)\b/,
  hint: 'call migrateFavouriteKeys / migrateRecentStops, which own the version gate',
}
/** A validity test and nothing else: the parsed parts are never bound, so no fact can be read. */
const NULL_TEST = /\b(?:parseRouteId|parseStopId)\([^()]*\) === null/g

/**
 * Files that are allowed to contain the grammar, because they *are* the grammar. Not exceptions:
 * excluding the parser from a check that bans parsing elsewhere is the check's definition, not a
 * hole in it.
 */
const GRAMMAR_FILES = new Set([
  'packages/core/src/ids.ts', // the parser and formatter
  'scripts/check-no-adhoc-id-parsing.mjs', // this file — the patterns are literals in it
  // `apps/mobile/test/id-grammar.test.ts` was listed here for the same reason — its suite performed
  // the naive `key.split('|')` on a corrupt favourite key to show the parser returns null where the
  // split returns a plausible wrong pair, and a gate whose test may not write the thing being banned
  // cannot prove why it is banned. WP1-5 moved that suite into `packages/core`, where the corpus
  // states the same case as data rather than as code, so the entry had nothing left to exempt.
  // Removed in Wave 2 rather than left pointing at a deleted path: this set is the check's own
  // definition, and a definition that names files which do not exist stops being read.
])

/**
 * Recorded exceptions. **Empty on purpose.** To add one:
 *
 *   { file: 'apps/foo/bar.ts', snippet: "const x = id.split(':')", why: 'one line: why it cannot
 *     use the field yet, and what removes it' }
 *
 * `snippet` is matched against the offending line with whitespace collapsed, so re-indenting or
 * moving the line does not invalidate it, but editing the code does — which is when the exception
 * should be re-justified anyway. CI fails if this list grows without that justification being read
 * by a human, and fails just as loudly if an entry stops matching, so a stale entry cannot sit here
 * pretending to protect something.
 */
const ALLOWLIST = []

/** Whitespace-insensitive form of a source line, for stable snippet matching. */
const normalize = (line) => line.trim().replace(/\s+/g, ' ')

/**
 * Every source file in the working tree. `git ls-files` rather than a directory walk: it respects
 * `.gitignore` for free, so the check never reads `node_modules`, a build artefact or a `.dataset`
 * snapshot. `--others --exclude-standard` includes files that exist but are not committed yet —
 * without it a brand-new file could carry an ad-hoc parse past the check until the moment it was
 * staged, which is precisely when nobody looks again.
 */
function sourceFiles() {
  const out = execFileSync(
    'git',
    [
      'ls-files',
      '-z',
      '--cached',
      '--others',
      '--exclude-standard',
      '--',
      '*.ts',
      '*.tsx',
      '*.mts',
      '*.mjs',
      '*.cjs',
      '*.js',
    ],
    { cwd: repoRoot, encoding: 'utf8', maxBuffer: 32 * 1024 * 1024 },
  )
  return [...new Set(out.split('\0').filter(Boolean))]
}

/** The import statement's names, minus any that is renamed: an alias would hide the calls. */
const withoutImports = (src) =>
  src.replace(/^import\b[^;]*?\bfrom\s*(['"]).*?\1/gms, (statement) =>
    / as /.test(statement) ? statement : statement.replace(/[^\n]/g, ''),
  )

/** Every finding in one file. Pure, so `--selftest` drives the same code as the live run. */
function scan(file, src) {
  if (GRAMMAR_FILES.has(file)) return []
  const found = []
  const eachLine = (text, visit) =>
    text.split('\n').forEach((line, i) => {
      // Whole-line comments are prose, and prose about the grammar is what we *want* people writing.
      if (/^\s*(\/\/|\*|\/\*)/.test(line)) return
      const pattern = visit(line)
      if (pattern) found.push({ file, line: i + 1, code: normalize(line), pattern })
    })

  eachLine(src, (line) => PATTERNS.find((p) => p.re.test(line)))
  if (PARSER_TESTS.has(file)) return found

  const validator = VALIDATOR_FILES.has(file)
  eachLine(validator ? withoutImports(src) : src, (line) =>
    PARSER.re.test(validator ? line.replace(NULL_TEST, '') : line) ? PARSER : undefined,
  )
  if (!MIGRATION_FILES.has(file))
    eachLine(src, (line) => (LEGACY.re.test(line) ? LEGACY : undefined))
  return found
}

// ── --selftest ─────────────────────────────────────────────────────────────────────────────────

const VIEW = 'apps/web/src/screens/Nearby.tsx'
const EDGE = 'apps/edge/src/stop-route.ts'
const KERNEL = 'packages/core/src/live.ts'

const SCENARIOS = [
  ['a clean file (control)', VIEW, 'const no = eta.routeNo', []],
  ['prose about the parser (control)', VIEW, '// parseRouteId(id) used to be here', []],
  ['an inline split', VIEW, "const op = id.split(':')[0]", ['split-colon']],
  ['a legacy place split', VIEW, "id.split('+')", ['split-plus']],
  ['a favourite split', VIEW, "key.split('|')", ['split-pipe']],
  ['a legacy place test', VIEW, "if (id.startsWith('P:')) x()", ['place-prefix-test']],
  [
    'a view importing the parser',
    VIEW,
    "import { parseStopId } from '@nextbus/core'",
    ['parser-call'],
  ],
  [
    'a view parsing, even as a null test',
    VIEW,
    'if (parseStopId(id) === null) x()',
    ['parser-call'],
  ],
  ['a test parsing', 'apps/edge/test/x.test.ts', 'parseRouteId(id)?.routeNo', ['parser-call']],
  [
    'the edge validating input (control)',
    EDGE,
    "import {\n  parseStopId,\n} from '@nextbus/core'\nif (parseStopId(id) === null) throw e",
    [],
  ],
  ['the edge reading a fact', EDGE, 'const op = parseStopId(id)?.operator', ['parser-call']],
  [
    'a fact read beside a null test',
    EDGE,
    'if (parseStopId(a) === null || parseStopId(b).operator) x()',
    ['parser-call'],
  ],
  ['binding the parts', KERNEL, 'const parts = parseRouteId(id)', ['parser-call']],
  [
    'an alias that would hide the calls',
    EDGE,
    "import { parseRouteId as p } from '@nextbus/core'",
    ['parser-call'],
  ],
  ['the migration (control)', 'packages/core/src/favourites.ts', 'migrateStopId(id)', []],
  ['the migration called elsewhere', VIEW, 'migrateStopId(id)', ['legacy-migration']],
]

function selftest() {
  console.log('check-no-adhoc-id-parsing --selftest: watching the gate fail on purpose')
  let failed = 0
  for (const [name, file, src, want] of SCENARIOS) {
    const got = scan(file, src).map((f) => f.pattern.id)
    const ok = got.join() === want.join()
    if (!ok) failed += 1
    console.log(`  ${ok ? '✓' : '✗'} ${name} → ${got.join(', ') || '(no findings)'}`)
  }
  if (failed > 0) {
    console.error(`\n✗ ${failed} selftest scenario(s) did not behave as documented.`)
    process.exit(1)
  }
  console.log(`  ✓ all ${SCENARIOS.length} scenarios behaved as documented.`)
}

if (process.argv.includes('--selftest')) {
  selftest()
  process.exit(0)
}

const files = sourceFiles()
const findings = []
const scanned = new Set()
for (const file of files) {
  const posix = file.split(sep).join('/')
  let src
  try {
    src = readFileSync(join(repoRoot, file), 'utf8')
  } catch {
    continue // listed but absent (a deleted-but-unstaged file) — nothing to check
  }
  scanned.add(posix)
  findings.push(...scan(posix, src))
}

// An exemption for a file that is gone protects nothing and would cover whatever took its name.
const missing = [...VALIDATOR_FILES, ...MIGRATION_FILES, ...PARSER_TESTS, ...GRAMMAR_FILES].filter(
  (file) => !scanned.has(file),
)
if (missing.length > 0) {
  console.error(`✗ exempted file(s) that do not exist: ${missing.join(', ')}`)
  process.exit(1)
}

const allowed = ALLOWLIST.map((entry) => ({ ...entry, snippet: normalize(entry.snippet), hits: 0 }))
const unexpected = []
for (const finding of findings) {
  const match = allowed.find((a) => a.file === finding.file && finding.code.includes(a.snippet))
  if (match) match.hits += 1
  else unexpected.push(finding)
}
const stale = allowed.filter((a) => a.hits === 0)

if (unexpected.length > 0 || stale.length > 0) {
  console.error('✗ an id is being read (ids are opaque)\n')
  if (unexpected.length > 0) {
    console.error(
      `  ${unexpected.length} unallowed site(s). Every fact inside an id is also a field:\n`,
    )
    for (const f of unexpected) {
      console.error(`  · ${f.file}:${f.line}  [${f.pattern.id}]`)
      console.error(`      ${f.code}`)
      console.error(`      → ${f.pattern.hint}`)
    }
    console.error(
      '\n  If a site genuinely cannot use the field yet, add it to ALLOWLIST in this script with a\n' +
        '  reason. The allowlist is currently empty and the goal is that it stays that way.',
    )
  }
  if (stale.length > 0) {
    console.error(`\n  ${stale.length} allowlist entry(ies) no longer match anything — delete:\n`)
    for (const a of stale) console.error(`  · ${a.file}  "${a.snippet}"`)
  }
  console.error(`\n  Grammar: packages/contract/src/ids/id-grammar.abnf`)
  console.error(`  Corpus:  packages/core/spec/ids.spec.json`)
  process.exit(1)
}

// The allowlist size is reported rather than asserted to be zero: the number is the thing worth
// watching, and a gate that lied about it ("allowlist is empty") while holding entries would be
// exactly the kind of trusted-but-wrong signal this whole work package is about.
const remaining =
  ALLOWLIST.length === 0 ? 'allowlist is empty' : `${ALLOWLIST.length} allowed exception(s) left`
console.log(
  `✓ no ad-hoc id parsing — ${PATTERNS.length + 2} patterns over ${files.length} source files, ` +
    `${remaining} (${relative(repoRoot, fileURLToPath(import.meta.url))}).`,
)

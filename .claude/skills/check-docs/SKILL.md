---
name: check-docs
description: Find and fix docs that the current changes made wrong. Use when asked to check, verify or refresh the documentation.
---

# check-docs

1. Read the change: `git diff origin/main...` plus anything uncommitted.
2. Search `CLAUDE.md` and `docs/` (not `docs/archive/`) for statements the change made false, and correct them
   with small edits. Do not add prose where nothing is wrong.
3. Add an ADR to `docs/08-decision-log.md` only for a choice that is expensive to reverse, half a page at most,
   then run `pnpm check:adr-index:write`.
4. If `docs/11-status.md` is out of date, replace the stale part. Keep it under a page.

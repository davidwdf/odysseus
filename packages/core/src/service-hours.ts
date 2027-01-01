// Whether the timetable says a line is running, and which nights or days it keeps to.
//
// The timetable gives departures from the first stop only. So a line counts as running until its last bus
// has had time to finish, and one we have no timetable for is never called "not running".

import type { RouteServiceSummary, ServiceRun } from './types'

export type TimetabledService = Pick<RouteServiceSummary, 'runs' | 'journeyMin'>

const HK_OFFSET_MS = 8 * 60 * 60_000
const DAY_MS = 24 * 60 * 60_000
const DAY_MIN = 24 * 60
/** Long enough to find the next Sunday service past a run of holidays. */
const LOOK_AHEAD_DAYS = 14
/** How long the last bus is given to finish where the dataset has no journey time. */
const JOURNEY_MIN = 90

const EVERY_DAY = '1111111'

/**
 * When a line that is not running now next sets off, in epoch milliseconds. Undefined when it is running,
 * or when we cannot say. Pass every variant the row stands for: one that is running is enough.
 *
 * @spec service-hours#nextServiceStart
 */
export function nextServiceStart(
  services: readonly (TimetabledService | undefined)[],
  now: number,
  holidays: readonly string[] = [],
): number | undefined {
  const local = now + HK_OFFSET_MS
  const today = Math.floor(local / DAY_MS)
  const minute = Math.floor((local - today * DAY_MS) / 60_000)
  const starts: number[] = []
  for (const service of services) {
    if (!service?.runs) return undefined
    const journey = service.journeyMin || JOURNEY_MIN
    for (const run of service.runs) {
      // From yesterday, whose last bus may still be out.
      for (let offset = -1; offset <= LOOK_AHEAD_DAYS; offset++) {
        if (!runsOn(run, today + offset, holidays)) continue
        const from = offset * DAY_MIN + run.from
        if (from > minute) {
          starts.push(from)
          break
        }
        if (minute <= offset * DAY_MIN + run.to + journey) return undefined
      }
    }
  }
  if (starts.length === 0) return undefined
  return today * DAY_MS + Math.min(...starts) * 60_000 - HK_OFFSET_MS
}

/** Whose timetable a day runs to, Sunday being 0. [day] counts from 1 January 1970, which was a Thursday. */
export function timetableDay(day: number, holidays: readonly string[]): number {
  const holiday = holidays.includes(new Date(day * DAY_MS).toISOString().slice(0, 10))
  return holiday ? 0 : (day + 4) % 7
}

function runsOn(run: ServiceRun, day: number, holidays: readonly string[]): boolean {
  return run.days[timetableDay(day, holidays)] === '1'
}

/** What sets a line apart from one that runs all day, every day. */
export interface ServicePattern {
  /** It only sets off at night. */
  night: boolean
  /** Sunday to Saturday, `1` where it runs. Absent when that is every day. */
  days?: string
}

/**
 * Undefined for an ordinary line, and for one with a variant we have no timetable for.
 *
 * Not the `N` in the number alone: about half of the night lines do not have one. It does settle the hour
 * around dawn, when the last night buses and the first day buses overlap.
 *
 * @spec service-hours#servicePattern
 */
export function servicePattern(
  routeNo: string,
  services: readonly (TimetabledService | undefined)[],
): ServicePattern | undefined {
  const runs: ServiceRun[] = []
  for (const service of services) {
    if (!service?.runs) return undefined
    runs.push(...service.runs)
  }
  const latestStart = /^N|N$/.test(routeNo) ? 6.5 * 60 : 5 * 60 - 1
  const night = runs.every(
    (run) => run.from >= 22 * 60 || (run.from <= latestStart && run.to <= 7 * 60),
  )
  const days = [...EVERY_DAY]
    .map((_, day) => (runs.some((run) => run.days[day] === '1') ? '1' : '0'))
    .join('')
  if (!night && days === EVERY_DAY) return undefined
  return { night, ...(days === EVERY_DAY ? {} : { days }) }
}

/** The sets of days the catalogue has a phrase for. */
export type ServiceDays = 'weekday' | 'monSat' | 'weekend' | 'saturday' | 'sunday'

/** By day, Sunday first, `1` for those it runs. */
export const NAMED_DAYS: Record<string, ServiceDays> = {
  '0111110': 'weekday',
  '0111111': 'monSat',
  '1000001': 'weekend',
  '0000001': 'saturday',
  '1000000': 'sunday',
}

/** The words `serviceNote` and a "from 23:20" readout are made of. */
export interface ServiceLabels {
  /** "Nights only". */
  nights: string
  /** "Mon – Fri", "Sat, Sun and holidays". */
  days: (days: ServiceDays) => string
  /** Short day names, Sunday first. */
  dayNames: readonly string[]
  /** "from", before a time within the next day. */
  from: string
}

/**
 * "Nights only · Mon – Sat". A set of days with no phrase of its own is named day by day.
 *
 * @spec service-hours#serviceNote
 */
export function serviceNote(pattern: ServicePattern, labels: ServiceLabels): string {
  const { night, days } = pattern
  const named = days === undefined ? undefined : NAMED_DAYS[days]
  return [
    ...(night ? [labels.nights] : []),
    ...(named === undefined ? [] : [labels.days(named)]),
    ...(days !== undefined && named === undefined
      ? labels.dayNames.filter((_, day) => days[day] === '1')
      : []),
  ].join(' · ')
}

/**
 * "from 23:20" within a day, else "Sat 07:00": the word above the time, and the time.
 *
 * @spec service-hours#serviceStartText
 */
export function serviceStartText(
  start: number,
  now: number,
  labels: ServiceLabels,
): { day: string; time: string } {
  const local = new Date(start + HK_OFFSET_MS)
  const day = start - now < DAY_MS ? labels.from : labels.dayNames[local.getUTCDay()]
  return { day: day as string, time: local.toISOString().slice(11, 16) }
}

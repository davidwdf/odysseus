import { describe, expect, it } from 'vitest'
import corpus from '../spec/service-hours.spec.json'
import {
  nextServiceStart,
  type ServicePattern,
  serviceNote,
  servicePattern,
  serviceStartText,
  type TimetabledService,
} from '../src/service-hours'
import { at, specCases } from './corpus'
import { SERVICE_LABELS } from './service-labels'

const cases = <A, E>(group: string) => specCases<A, E>(corpus, group)

describe('service-hours#nextServiceStart', () => {
  type Args = { services: (TimetabledService | undefined)[]; now: string; holidays: string[] }
  for (const c of cases<Args, string | undefined>('nextServiceStart')) {
    it(c.name, () => {
      const got = nextServiceStart(c.args.services, at(c.args.now), c.args.holidays)
      expect(got).toBe(c.expect ? at(c.expect) : undefined)
    })
  }
})

describe('service-hours#servicePattern', () => {
  type Args = { routeNo: string; services: (TimetabledService | undefined)[] }
  for (const c of cases<Args, ServicePattern | undefined>('servicePattern')) {
    it(c.name, () => {
      expect(servicePattern(c.args.routeNo, c.args.services)).toEqual(c.expect ?? undefined)
    })
  }
})

describe('service-hours#serviceNote', () => {
  for (const c of cases<{ pattern: ServicePattern }, string>('serviceNote')) {
    it(c.name, () => expect(serviceNote(c.args.pattern, SERVICE_LABELS)).toBe(c.expect))
  }
})

describe('service-hours#serviceStartText', () => {
  type Args = { start: string; now: string }
  for (const c of cases<Args, { day: string; time: string }>('serviceStartText')) {
    it(c.name, () => {
      expect(serviceStartText(at(c.args.start), at(c.args.now), SERVICE_LABELS)).toEqual(c.expect)
    })
  }
})

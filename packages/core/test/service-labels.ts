import type { ServiceDays, ServiceLabels } from '../src/service-hours'

/** The words the corpus is written in: a fixture, not the app's catalogue. */
export const SERVICE_LABELS: ServiceLabels = {
  nights: 'Nights only',
  days: (days: ServiceDays) =>
    ({
      weekday: 'Mon – Fri',
      monSat: 'Mon – Sat',
      weekend: 'Sat, Sun and holidays',
      saturday: 'Saturday',
      sunday: 'Sun and holidays',
    })[days],
  dayNames: ['Sun', 'Mon', 'Tue', 'Wed', 'Thu', 'Fri', 'Sat'],
  from: 'from',
}

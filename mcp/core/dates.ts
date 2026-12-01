/** `yyyy-mm-dd` of an instant in a time zone (the id of `stats/{date}`). */
export function dateKey(d: Date, timeZone: string): string {
  return new Intl.DateTimeFormat('en-CA', { timeZone, year: 'numeric', month: '2-digit', day: '2-digit' }).format(d);
}

function offsetMs(instant: number, timeZone: string): number {
  const parts = new Intl.DateTimeFormat('en-US', {
    timeZone, hourCycle: 'h23', year: 'numeric', month: 'numeric', day: 'numeric', hour: 'numeric', minute: 'numeric', second: 'numeric',
  }).formatToParts(new Date(instant));
  const get = (t: string) => Number(parts.find((p) => p.type === t)!.value);
  return Date.UTC(get('year'), get('month') - 1, get('day'), get('hour'), get('minute'), get('second')) - Math.floor(instant / 1000) * 1000;
}

/** The instant a local day starts in a time zone. */
export function startOfDay(key: string, timeZone: string): Date {
  const m = /^(\d{4})-(\d{2})-(\d{2})$/.exec(key);
  if (!m) throw new Error(`"${key}" is not a date like 2026-11-27`);
  const guess = Date.UTC(Number(m[1]), Number(m[2]) - 1, Number(m[3]));
  const first = guess - offsetMs(guess, timeZone);
  // Correct once more in case the guess landed on the other side of a DST change.
  return new Date(guess - offsetMs(first, timeZone));
}

export function addDays(key: string, days: number): string {
  const d = new Date(`${key}T00:00:00Z`);
  d.setUTCDate(d.getUTCDate() + days);
  return d.toISOString().slice(0, 10);
}

/** Monday of the week that contains a `yyyy-mm-dd` day. */
export function weekStart(key: string): string {
  const dow = new Date(`${key}T00:00:00Z`).getUTCDay(); // 0 = Sunday
  return addDays(key, -((dow + 6) % 7));
}

/** Parses a `yyyy-mm-dd` day (local start) or a full ISO time. */
export function parseWhen(s: string, timeZone: string, endOfDay = false): Date {
  if (/^\d{4}-\d{2}-\d{2}$/.test(s)) return startOfDay(endOfDay ? addDays(s, 1) : s, timeZone);
  const d = new Date(s);
  if (Number.isNaN(d.getTime())) throw new Error(`"${s}" is not a date. Use yyyy-mm-dd or an ISO time.`);
  return d;
}

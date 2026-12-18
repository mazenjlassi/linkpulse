import type { DateRange } from '../types';

export const PRESETS = [7, 30, 90] as const;

export function toUtcDateString(date: Date): string {
  return date.toISOString().slice(0, 10);
}

export function todayUtc(now: Date = new Date()): string {
  return toUtcDateString(now);
}

/** Add (or subtract) whole days to an ISO yyyy-MM-dd date without any local-timezone drift. */
export function addDaysUtc(isoDate: string, days: number): string {
  const [year, month, day] = isoDate.split('-').map(Number);
  const date = new Date(Date.UTC(year, month - 1, day + days));
  return toUtcDateString(date);
}

export function rangeForPreset(days: number, today: string = todayUtc()): DateRange {
  const safeDays = Math.max(1, Math.floor(days));
  return { from: addDaysUtc(today, -(safeDays - 1)), to: today };
}

export function daysInclusive(from: string, to: string): number {
  const fromMs = Date.parse(`${from}T00:00:00Z`);
  const toMs = Date.parse(`${to}T00:00:00Z`);
  if (Number.isNaN(fromMs) || Number.isNaN(toMs)) return 0;
  return Math.round((toMs - fromMs) / 86_400_000) + 1;
}

const ISO_DATE = /^\d{4}-\d{2}-\d{2}$/;

export function isValidIsoDate(value: string): boolean {
  if (!ISO_DATE.test(value)) return false;
  const [year, month, day] = value.split('-').map(Number);
  const date = new Date(Date.UTC(year, month - 1, day));
  return (
    date.getUTCFullYear() === year &&
    date.getUTCMonth() === month - 1 &&
    date.getUTCDate() === day
  );
}

/** Returns an error message for an invalid analytics range, or null when the range is valid. */
export function validateRange(from: string, to: string): string | null {
  if (!isValidIsoDate(from) || !isValidIsoDate(to)) {
    return 'Choose a valid start and end date.';
  }
  if (from > to) {
    return 'The start date must be before or equal to the end date.';
  }
  if (daysInclusive(from, to) > 366) {
    return 'Date ranges are limited to 366 days.';
  }
  return null;
}

export function presetCovering(from: string, to: string, today: string = todayUtc()): number | null {
  if (to !== today) return null;
  for (const days of PRESETS) {
    if (addDaysUtc(today, -(days - 1)) === from) return days;
  }
  return null;
}

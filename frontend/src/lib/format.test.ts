import { describe, expect, it } from 'vitest';
import {
  dateTimeLocalToIso,
  formatCompact,
  formatDecimal,
  formatHour,
  formatLongDate,
  formatNumber,
  formatPercent,
  formatRelative,
  formatShortDate,
  formatUptime,
  isoToDateTimeLocal,
  prettyEnum,
  truncate,
} from './format';

describe('format helpers', () => {
  it('formats numbers and percentages gracefully', () => {
    expect(formatNumber(1234567)).toBe('1,234,567');
    expect(formatNumber(Number.NaN)).toBe('0');
    expect(formatCompact(12000)).toBe('12K');
    expect(formatPercent(0.9875)).toBe('98.8%');
    expect(formatPercent(0.5, 0)).toBe('50%');
    expect(formatPercent(Number.NaN)).toBe('—');
    expect(formatDecimal(3.14159, 2)).toBe('3.14');
    expect(formatDecimal(4)).toBe('4');
  });

  it('formats date-only strings in UTC without shifting the day', () => {
    expect(formatShortDate('2026-03-09')).toBe('Mar 9');
    expect(formatLongDate('2026-03-09')).toBe('Mar 9, 2026');
    expect(formatShortDate('bogus')).toBe('bogus');
  });

  it('formats relative times', () => {
    const now = Date.parse('2026-06-15T12:00:00Z');
    expect(formatRelative('2026-06-15T11:59:50Z', now)).toBe('just now');
    expect(formatRelative('2026-06-15T11:55:00Z', now)).toBe('5m ago');
    expect(formatRelative('2026-06-15T09:00:00Z', now)).toBe('3h ago');
    expect(formatRelative('2026-06-10T12:00:00Z', now)).toBe('5d ago');
    expect(formatRelative('not-a-date', now)).toBe('—');
  });

  it('formats uptime in days, hours or minutes', () => {
    expect(formatUptime(45)).toBe('0m');
    expect(formatUptime(90)).toBe('1m');
    expect(formatUptime(3 * 3600 + 25 * 60)).toBe('3h 25m');
    expect(formatUptime(2 * 86400 + 5 * 3600)).toBe('2d 5h');
    expect(formatUptime(null)).toBe('—');
    expect(formatUptime(undefined)).toBe('—');
  });

  it('formats hours, enums and truncation', () => {
    expect(formatHour(0)).toBe('00:00');
    expect(formatHour(9)).toBe('09:00');
    expect(prettyEnum('DESKTOP')).toBe('Desktop');
    expect(prettyEnum('macos')).toBe('macOS');
    expect(prettyEnum('ios')).toBe('iOS');
    expect(prettyEnum('direct')).toBe('Direct');
    expect(prettyEnum('')).toBe('Unknown');
    expect(truncate('short', 10)).toBe('short');
    expect(truncate('abcdefghijklmnopqrstuvwxyz', 10)).toBe('abcdefghi…');
  });

  it('round-trips an ISO instant through datetime-local', () => {
    const iso = '2026-06-15T14:30:00.000Z';
    const local = isoToDateTimeLocal(iso);
    expect(local).toMatch(/^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}$/);
    expect(dateTimeLocalToIso(local)).toBe(iso);
    expect(isoToDateTimeLocal(null)).toBe('');
    expect(isoToDateTimeLocal('nope')).toBe('');
    expect(dateTimeLocalToIso('')).toBeNull();
    expect(dateTimeLocalToIso('nope')).toBeNull();
  });
});

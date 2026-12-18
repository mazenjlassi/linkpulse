import { describe, expect, it } from 'vitest';
import {
  PRESETS,
  addDaysUtc,
  daysInclusive,
  isValidIsoDate,
  presetCovering,
  rangeForPreset,
  todayUtc,
  toUtcDateString,
  validateRange,
} from './dates';

describe('date helpers', () => {
  it('formats UTC dates as yyyy-MM-dd', () => {
    expect(toUtcDateString(new Date('2026-03-09T23:30:00-05:00'))).toBe('2026-03-10');
    expect(todayUtc(new Date('2026-03-09T23:30:00-05:00'))).toBe('2026-03-10');
  });

  it('adds whole days across month, year and leap boundaries without timezone drift', () => {
    expect(addDaysUtc('2026-01-31', 1)).toBe('2026-02-01');
    expect(addDaysUtc('2024-02-28', 1)).toBe('2024-02-29');
    expect(addDaysUtc('2024-02-29', 1)).toBe('2024-03-01');
    expect(addDaysUtc('2026-01-01', -1)).toBe('2025-12-31');
  });

  it('builds inclusive preset ranges ending today', () => {
    expect(rangeForPreset(7, '2026-06-15')).toEqual({ from: '2026-06-09', to: '2026-06-15' });
    expect(rangeForPreset(30, '2026-06-15')).toEqual({ from: '2026-05-17', to: '2026-06-15' });
    expect(rangeForPreset(90, '2026-06-15')).toEqual({ from: '2026-03-18', to: '2026-06-15' });
    expect(PRESETS).toEqual([7, 30, 90]);
  });

  it('counts inclusive days between dates', () => {
    expect(daysInclusive('2026-06-15', '2026-06-15')).toBe(1);
    expect(daysInclusive('2026-06-01', '2026-06-30')).toBe(30);
    expect(daysInclusive('2024-01-01', '2024-12-31')).toBe(366);
    expect(daysInclusive('not-a-date', '2026-06-15')).toBe(0);
  });

  it('validates calendar dates strictly', () => {
    expect(isValidIsoDate('2026-02-28')).toBe(true);
    expect(isValidIsoDate('2024-02-29')).toBe(true);
    expect(isValidIsoDate('2026-02-29')).toBe(false);
    expect(isValidIsoDate('2026-13-01')).toBe(false);
    expect(isValidIsoDate('2026-6-1')).toBe(false);
    expect(isValidIsoDate('')).toBe(false);
  });

  it('validates analytics ranges', () => {
    expect(validateRange('2026-01-01', '2026-01-31')).toBeNull();
    expect(validateRange('2024-01-01', '2024-12-31')).toBeNull();
    expect(validateRange('2026-01-01', '2027-01-02')).toBe('Date ranges are limited to 366 days.');
    expect(validateRange('2026-02-10', '2026-02-01')).toBe(
      'The start date must be before or equal to the end date.',
    );
    expect(validateRange('', '2026-02-01')).toBe('Choose a valid start and end date.');
    expect(validateRange('2026-01-01', '2026-02-30')).toBe('Choose a valid start and end date.');
  });

  it('detects which preset covers a range', () => {
    const today = '2026-06-15';
    expect(presetCovering('2026-06-09', today, today)).toBe(7);
    expect(presetCovering('2026-05-17', today, today)).toBe(30);
    expect(presetCovering('2026-03-18', today, today)).toBe(90);
    expect(presetCovering('2026-06-01', today, today)).toBeNull();
    expect(presetCovering('2026-06-09', '2026-06-14', today)).toBeNull();
  });
});

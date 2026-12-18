import { useEffect, useState } from 'react';
import { CalendarDays } from 'lucide-react';
import type { DateRange } from '../types';
import { PRESETS, presetCovering, rangeForPreset, validateRange } from '../lib/dates';

interface DateRangePickerProps {
  range: DateRange;
  onChange: (range: DateRange) => void;
}

export function DateRangePicker({ range, onChange }: DateRangePickerProps) {
  const [from, setFrom] = useState(range.from);
  const [to, setTo] = useState(range.to);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    setFrom(range.from);
    setTo(range.to);
    setError(null);
  }, [range.from, range.to]);

  const activePreset = presetCovering(range.from, range.to);

  const applyCustom = (nextFrom: string, nextTo: string) => {
    setFrom(nextFrom);
    setTo(nextTo);
    const validation = validateRange(nextFrom, nextTo);
    setError(validation);
    if (!validation && (nextFrom !== range.from || nextTo !== range.to)) {
      onChange({ from: nextFrom, to: nextTo });
    }
  };

  return (
    <div className="date-range">
      <div className="segmented" role="group" aria-label="Preset date ranges">
        {PRESETS.map((days) => (
          <button
            key={days}
            type="button"
            className={`segmented-btn ${activePreset === days ? 'active' : ''}`}
            onClick={() => onChange(rangeForPreset(days))}
            aria-pressed={activePreset === days}
          >
            {days}d
          </button>
        ))}
      </div>
      <div className="date-inputs">
        <CalendarDays size={15} aria-hidden="true" className="date-icon" />
        <label className="sr-only" htmlFor="date-from">
          From date
        </label>
        <input
          id="date-from"
          type="date"
          value={from}
          max={to || undefined}
          onChange={(event) => applyCustom(event.target.value, to)}
        />
        <span className="date-sep" aria-hidden="true">
          →
        </span>
        <label className="sr-only" htmlFor="date-to">
          To date
        </label>
        <input
          id="date-to"
          type="date"
          value={to}
          min={from || undefined}
          onChange={(event) => applyCustom(from, event.target.value)}
        />
      </div>
      {error && (
        <span className="date-error" role="alert">
          {error}
        </span>
      )}
    </div>
  );
}

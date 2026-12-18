import { useId } from 'react';
import {
  Area,
  AreaChart,
  Bar,
  BarChart,
  CartesianGrid,
  ResponsiveContainer,
  Tooltip,
  XAxis,
  YAxis,
} from 'recharts';
import type { DailyClicks, HourlyClicks } from '../types';
import { formatCompact, formatLongDate, formatNumber, formatShortDate } from '../lib/format';

interface TooltipEntry {
  value?: number | string;
  payload?: {
    label?: string;
    fullDate?: string;
    hour?: number;
    clicks?: number;
  };
}

function ClicksTooltip({ active, payload }: { active?: boolean; payload?: TooltipEntry[] }) {
  if (!active || !payload?.length) return null;
  const entry = payload[0];
  const fullDate = entry.payload?.fullDate ?? entry.payload?.label ?? '';
  const clicks = Number(entry.value ?? 0);
  return (
    <div className="chart-tooltip">
      <span className="chart-tooltip-label">{fullDate}</span>
      <span className="chart-tooltip-value">
        <span className="chart-tooltip-dot" aria-hidden="true" />
        {formatNumber(clicks)} {clicks === 1 ? 'click' : 'clicks'}
      </span>
    </div>
  );
}

function HourTooltip({ active, payload }: { active?: boolean; payload?: TooltipEntry[] }) {
  if (!active || !payload?.length) return null;
  const entry = payload[0];
  const hour = entry.payload?.hour ?? 0;
  const clicks = Number(entry.value ?? 0);
  return (
    <div className="chart-tooltip">
      <span className="chart-tooltip-label">{String(hour).padStart(2, '0')}:00 UTC</span>
      <span className="chart-tooltip-value">
        <span className="chart-tooltip-dot chart-tooltip-dot-cyan" aria-hidden="true" />
        {formatNumber(clicks)} {clicks === 1 ? 'click' : 'clicks'}
      </span>
    </div>
  );
}

const AXIS_TICK = { fill: '#8792ad', fontSize: 11.5 };

export function ClicksAreaChart({ data, height = 280 }: { data: DailyClicks[]; height?: number }) {
  const gradientId = useId().replace(/:/g, '');
  const chartData = data.map((day) => ({
    label: formatShortDate(day.date),
    fullDate: formatLongDate(day.date),
    clicks: day.clicks,
  }));

  if (chartData.length === 0) {
    return <div className="chart-empty">No clicks recorded in this period yet.</div>;
  }

  return (
    <div className="chart-box" style={{ height }}>
      <ResponsiveContainer width="100%" height="100%">
        <AreaChart data={chartData} margin={{ top: 12, right: 10, left: -10, bottom: 0 }}>
          <defs>
            <linearGradient id={gradientId} x1="0" y1="0" x2="0" y2="1">
              <stop offset="0%" stopColor="#8b7bff" stopOpacity={0.5} />
              <stop offset="60%" stopColor="#7c5cff" stopOpacity={0.12} />
              <stop offset="100%" stopColor="#22d3ee" stopOpacity={0.02} />
            </linearGradient>
          </defs>
          <CartesianGrid strokeDasharray="3 5" stroke="rgba(255,255,255,0.06)" vertical={false} />
          <XAxis
            dataKey="label"
            tickLine={false}
            axisLine={false}
            tick={AXIS_TICK}
            tickMargin={10}
            minTickGap={28}
            interval="preserveStartEnd"
          />
          <YAxis
            allowDecimals={false}
            tickLine={false}
            axisLine={false}
            tick={AXIS_TICK}
            width={48}
            tickFormatter={(value: number) => formatCompact(value)}
          />
          <Tooltip content={<ClicksTooltip />} cursor={{ stroke: 'rgba(255,255,255,0.14)', strokeWidth: 1 }} />
          <Area
            type="monotone"
            dataKey="clicks"
            stroke="#9488ff"
            strokeWidth={2.4}
            fill={`url(#${gradientId})`}
            activeDot={{ r: 5, fill: '#c4b5fd', stroke: '#0b1020', strokeWidth: 2 }}
            dot={false}
            animationDuration={450}
          />
        </AreaChart>
      </ResponsiveContainer>
    </div>
  );
}

export function HourlyBarChart({ data, height = 220 }: { data: HourlyClicks[]; height?: number }) {
  const gradientId = useId().replace(/:/g, '');
  const chartData = data.map((entry) => ({
    hour: entry.hour,
    label: String(entry.hour).padStart(2, '0'),
    clicks: entry.clicks,
  }));
  const ticks = ['0', '3', '6', '9', '12', '15', '18', '21', '23'];

  if (chartData.length === 0) {
    return <div className="chart-empty">No hourly data for this period yet.</div>;
  }

  return (
    <div className="chart-box" style={{ height }}>
      <ResponsiveContainer width="100%" height="100%">
        <BarChart data={chartData} margin={{ top: 8, right: 8, left: -12, bottom: 0 }} barCategoryGap="22%">
          <defs>
            <linearGradient id={gradientId} x1="0" y1="0" x2="0" y2="1">
              <stop offset="0%" stopColor="#5eead4" stopOpacity={0.95} />
              <stop offset="100%" stopColor="#6d7cff" stopOpacity={0.7} />
            </linearGradient>
          </defs>
          <CartesianGrid strokeDasharray="3 5" stroke="rgba(255,255,255,0.06)" vertical={false} />
          <XAxis
            dataKey="label"
            ticks={ticks}
            tickLine={false}
            axisLine={false}
            tick={AXIS_TICK}
            tickMargin={8}
            interval={0}
          />
          <YAxis
            allowDecimals={false}
            tickLine={false}
            axisLine={false}
            tick={AXIS_TICK}
            width={48}
            tickFormatter={(value: number) => formatCompact(value)}
          />
          <Tooltip content={<HourTooltip />} cursor={{ fill: 'rgba(255,255,255,0.045)' }} />
          <Bar dataKey="clicks" fill={`url(#${gradientId})`} radius={[5, 5, 2, 2]} maxBarSize={26} />
        </BarChart>
      </ResponsiveContainer>
    </div>
  );
}

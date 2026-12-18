import type { LucideIcon } from 'lucide-react';
import type { BreakdownItem } from '../types';
import { formatNumber, formatPercent, prettyEnum } from '../lib/format';

interface BreakdownCardProps {
  title: string;
  icon: LucideIcon;
  items: BreakdownItem[];
  total: number;
  maxItems?: number;
  formatName?: (name: string) => string;
}

const BAR_COLORS = ['#8b7bff', '#22d3ee', '#34d399', '#fbbf24', '#fb7185', '#60a5fa'];

export function BreakdownCard({
  title,
  icon: Icon,
  items,
  total,
  maxItems = 6,
  formatName = prettyEnum,
}: BreakdownCardProps) {
  const sorted = [...items].sort((a, b) => b.clicks - a.clicks);
  let rows = sorted;
  if (sorted.length > maxItems) {
    const head = sorted.slice(0, maxItems - 1);
    const tailClicks = sorted.slice(maxItems - 1).reduce((sum, item) => sum + item.clicks, 0);
    rows = [...head, { name: 'Other', clicks: tailClicks }];
  }
  const denominator = total > 0 ? total : rows.reduce((sum, item) => sum + item.clicks, 0);

  return (
    <section className="card breakdown-card" aria-label={title}>
      <div className="card-head">
        <h3 className="card-title">
          <Icon size={16} aria-hidden="true" />
          {title}
        </h3>
        <span className="card-meta">{formatNumber(denominator)} clicks</span>
      </div>
      {rows.length === 0 ? (
        <p className="mini-empty">No clicks recorded in this range yet.</p>
      ) : (
        <ul className="breakdown-list">
          {rows.map((item, index) => {
            const pct = denominator > 0 ? (item.clicks / denominator) * 100 : 0;
            const color = BAR_COLORS[index % BAR_COLORS.length];
            return (
              <li key={item.name} className="breakdown-row">
                <div className="breakdown-labels">
                  <span className="breakdown-name" title={item.name}>
                    {formatName(item.name)}
                  </span>
                  <span className="breakdown-figures">
                    <strong>{formatNumber(item.clicks)}</strong>
                    <span>{formatPercent(pct / 100)}</span>
                  </span>
                </div>
                <div className="breakdown-track" aria-hidden="true">
                  <div
                    className="breakdown-fill"
                    style={{ width: `${Math.max(pct > 0 ? 2 : 0, Math.min(100, pct))}%`, background: color }}
                  />
                </div>
              </li>
            );
          })}
        </ul>
      )}
    </section>
  );
}

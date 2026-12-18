import { useEffect, useState } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import {
  Activity,
  ArrowUpRight,
  History,
  Link2,
  MousePointerClick,
  Plus,
  TrendingUp,
} from 'lucide-react';
import type { DashboardAnalytics, DateRange } from '../types';
import { apiFetch, errorMessage } from '../lib/api';
import { rangeForPreset } from '../lib/dates';
import { formatLongDate, formatNumber, truncate } from '../lib/format';
import { DateRangePicker } from '../components/DateRangePicker';
import { StatCard } from '../components/StatCard';
import { ClicksAreaChart } from '../components/Charts';
import { RecentClicksTable } from '../components/RecentClicksTable';
import { EmptyState, ErrorPanel } from '../components/States';
import { Skeleton } from '../components/Spinner';

function DashboardSkeleton() {
  return (
    <>
      <div className="stat-grid">
        {[0, 1, 2, 3].map((index) => (
          <div className="stat-card" key={index}>
            <Skeleton width="45%" height={12} />
            <Skeleton width="60%" height={30} />
            <Skeleton width="70%" height={11} />
          </div>
        ))}
      </div>
      <div className="dash-grid">
        <div className="card">
          <Skeleton width="30%" height={16} />
          <div style={{ height: 280, display: 'flex', alignItems: 'flex-end', gap: 10, paddingTop: 24 }}>
            {[35, 55, 45, 70, 60, 85, 75, 95, 80, 100, 88, 92].map((height, index) => (
              <Skeleton key={index} width="100%" height={(height / 100) * 220} radius={8} />
            ))}
          </div>
        </div>
        <div className="card">
          <Skeleton width="40%" height={16} />
          <div className="skeleton-rows">
            {[0, 1, 2, 3, 4].map((index) => (
              <Skeleton key={index} height={44} radius={10} />
            ))}
          </div>
        </div>
      </div>
    </>
  );
}

export function DashboardPage() {
  const navigate = useNavigate();
  const [range, setRange] = useState<DateRange>(() => rangeForPreset(30));
  const [data, setData] = useState<DashboardAnalytics | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [reloadKey, setReloadKey] = useState(0);

  useEffect(() => {
    document.title = 'Dashboard · LinkPulse';
  }, []);

  useEffect(() => {
    let ignore = false;
    setLoading(true);
    setError(null);
    const params = new URLSearchParams({ from: range.from, to: range.to });
    apiFetch<DashboardAnalytics>(`/api/analytics/dashboard?${params.toString()}`)
      .then((result) => {
        if (ignore) return;
        setData(result);
        setLoading(false);
      })
      .catch((err: unknown) => {
        if (ignore) return;
        setError(errorMessage(err));
        setLoading(false);
      });
    return () => {
      ignore = true;
    };
  }, [range, reloadKey]);

  const openCreate = () => navigate('/links', { state: { openCreate: true } });

  return (
    <div className="page-stack">
      <header className="page-head">
        <div>
          <span className="eyebrow">Overview</span>
          <h1>Dashboard</h1>
          <p className="page-subtitle">Redirect performance and click activity across all your short links.</p>
        </div>
        <div className="page-actions">
          <DateRangePicker range={range} onChange={setRange} />
          <button type="button" className="btn btn-primary" onClick={openCreate}>
            <Plus size={17} aria-hidden="true" />
            New link
          </button>
        </div>
      </header>

      {error && <ErrorPanel message={error} onRetry={() => setReloadKey((key) => key + 1)} />}

      {!data && loading && <DashboardSkeleton />}

      {data && (
        <>
          <div className={`stat-grid ${loading ? 'soft-loading' : ''}`}>
            <StatCard
              label="Total links"
              value={formatNumber(data.totalLinks)}
              hint={`${formatNumber(data.activeLinks)} active`}
              icon={Link2}
              accent="violet"
            />
            <StatCard
              label="Clicks in period"
              value={formatNumber(data.clicksInPeriod)}
              hint={`${formatLongDate(data.from)} – ${formatLongDate(data.to)}`}
              icon={MousePointerClick}
              accent="cyan"
            />
            <StatCard
              label="All-time clicks"
              value={formatNumber(data.totalClicks)}
              hint="Denormalised live counter"
              icon={Activity}
              accent="green"
            />
            <StatCard
              label="Average per day"
              value={data.averageClicksPerDay.toLocaleString('en-US', { maximumFractionDigits: 2 })}
              hint="Clicks per day in range"
              icon={TrendingUp}
              accent="amber"
            />
          </div>

          <div className="dash-grid">
            <section className="card chart-card" aria-label="Clicks over time">
              <div className="card-head">
                <div>
                  <h3 className="card-title">
                    <Activity size={16} aria-hidden="true" />
                    Clicks over time
                  </h3>
                  <p className="card-subtitle">
                    {formatLongDate(data.from)} – {formatLongDate(data.to)} · UTC days
                  </p>
                </div>
                <span className="chip">{formatNumber(data.clicksInPeriod)} in period</span>
              </div>
              <ClicksAreaChart data={data.clicksPerDay} />
            </section>

            <section className="card top-links-card" aria-label="Top links">
              <div className="card-head">
                <div>
                  <h3 className="card-title">
                    <TrendingUp size={16} aria-hidden="true" />
                    Top links
                  </h3>
                  <p className="card-subtitle">Most clicked in this period</p>
                </div>
              </div>
              {data.topLinks.length === 0 ? (
                <EmptyState
                  icon={<Link2 size={22} />}
                  title="No clicks yet"
                  description="Create a short link and share it to see your top performers here."
                  action={
                    <button type="button" className="btn btn-primary btn-sm" onClick={openCreate}>
                      <Plus size={15} aria-hidden="true" />
                      Create link
                    </button>
                  }
                />
              ) : (
                <ol className="top-links-list">
                  {data.topLinks.map((item, index) => (
                    <li key={item.id}>
                      <Link to={`/links/${item.id}`} className="top-link-item">
                        <span className="top-rank">{index + 1}</span>
                        <span className="top-link-info">
                          <span className="top-link-code">/{item.shortCode}</span>
                          <span className="top-link-dest" title={item.originalUrl}>
                            {truncate(item.originalUrl, 38)}
                          </span>
                        </span>
                        <span className="top-link-clicks">
                          <strong>{formatNumber(item.clicks)}</strong>
                          <span>clicks</span>
                        </span>
                        <ArrowUpRight size={15} aria-hidden="true" className="top-link-arrow" />
                      </Link>
                    </li>
                  ))}
                </ol>
              )}
            </section>
          </div>

          <section className="card" aria-label="Recent clicks">
            <div className="card-head">
              <div>
                <h3 className="card-title">
                  <History size={16} aria-hidden="true" />
                  Recent clicks
                </h3>
                <p className="card-subtitle">Latest 10 visits across your links</p>
              </div>
            </div>
            <RecentClicksTable clicks={data.recentClicks} showCode />
          </section>
        </>
      )}
    </div>
  );
}

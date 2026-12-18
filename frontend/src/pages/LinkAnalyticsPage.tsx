import { useEffect, useState } from 'react';
import { Link, useParams } from 'react-router-dom';
import {
  Activity,
  ArrowLeft,
  Clock,
  Compass,
  Cpu,
  ExternalLink,
  Globe,
  History,
  Monitor,
  MousePointerClick,
  TrendingUp,
} from 'lucide-react';
import type { DateRange, LinkAnalytics, ShortUrl } from '../types';
import { apiFetch, errorMessage } from '../lib/api';
import { rangeForPreset } from '../lib/dates';
import { formatDecimal, formatHour, formatLongDate, formatNumber } from '../lib/format';
import { useToast } from '../context/ToastContext';
import { CopyButton } from '../components/CopyButton';
import { DateRangePicker } from '../components/DateRangePicker';
import { StatCard } from '../components/StatCard';
import { ClicksAreaChart, HourlyBarChart } from '../components/Charts';
import { BreakdownCard } from '../components/BreakdownCard';
import { RecentClicksTable } from '../components/RecentClicksTable';
import { StatusBadge } from '../components/StatusBadge';
import { ErrorPanel } from '../components/States';
import { Skeleton } from '../components/Spinner';

function AnalyticsSkeleton() {
  return (
    <>
      <div className="stat-grid">
        {[0, 1, 2, 3].map((index) => (
          <div className="stat-card" key={index}>
            <Skeleton width="45%" height={12} />
            <Skeleton width="55%" height={30} />
            <Skeleton width="70%" height={11} />
          </div>
        ))}
      </div>
      <div className="analytics-charts">
        <div className="card">
          <Skeleton width="30%" height={16} />
          <div style={{ height: 260, marginTop: 20 }}>
            <Skeleton height={240} radius={10} />
          </div>
        </div>
        <div className="card">
          <Skeleton width="40%" height={16} />
          <div style={{ height: 260, marginTop: 20 }}>
            <Skeleton height={240} radius={10} />
          </div>
        </div>
      </div>
    </>
  );
}

export function LinkAnalyticsPage() {
  const { id } = useParams<{ id: string }>();
  const linkId = Number(id);
  const validId = Number.isInteger(linkId) && linkId > 0;
  const { showToast } = useToast();

  const [range, setRange] = useState<DateRange>(() => rangeForPreset(30));
  const [link, setLink] = useState<ShortUrl | null>(null);
  const [linkLoading, setLinkLoading] = useState(true);
  const [linkError, setLinkError] = useState<string | null>(null);
  const [analytics, setAnalytics] = useState<LinkAnalytics | null>(null);
  const [analyticsLoading, setAnalyticsLoading] = useState(true);
  const [analyticsError, setAnalyticsError] = useState<string | null>(null);
  const [reloadKey, setReloadKey] = useState(0);

  useEffect(() => {
    document.title = link ? `/${link.shortCode} analytics · LinkPulse` : 'Link analytics · LinkPulse';
  }, [link]);

  useEffect(() => {
    if (!validId) {
      setLinkError('This link does not exist.');
      setLinkLoading(false);
      return;
    }
    let ignore = false;
    setLinkLoading(true);
    setLinkError(null);
    apiFetch<ShortUrl>(`/api/urls/${linkId}`)
      .then((result) => {
        if (ignore) return;
        setLink(result);
        setLinkLoading(false);
      })
      .catch((err: unknown) => {
        if (ignore) return;
        setLinkError(errorMessage(err));
        setLinkLoading(false);
      });
    return () => {
      ignore = true;
    };
  }, [linkId, validId, reloadKey]);

  useEffect(() => {
    if (!validId) return;
    let ignore = false;
    setAnalyticsLoading(true);
    setAnalyticsError(null);
    const params = new URLSearchParams({ from: range.from, to: range.to });
    apiFetch<LinkAnalytics>(`/api/analytics/${linkId}?${params.toString()}`)
      .then((result) => {
        if (ignore) return;
        setAnalytics(result);
        setAnalyticsLoading(false);
      })
      .catch((err: unknown) => {
        if (ignore) return;
        setAnalyticsError(errorMessage(err));
        setAnalyticsLoading(false);
      });
    return () => {
      ignore = true;
    };
  }, [linkId, validId, range, reloadKey]);

  const backLink = (
    <Link to="/links" className="back-link">
      <ArrowLeft size={15} aria-hidden="true" />
      All links
    </Link>
  );

  if (linkLoading && !link) {
    return (
      <div className="page-stack">
        <div>{backLink}</div>
        <header className="page-head">
          <div>
            <Skeleton width={220} height={30} />
            <div style={{ marginTop: 10 }}>
              <Skeleton width={340} height={14} />
            </div>
          </div>
        </header>
        <AnalyticsSkeleton />
      </div>
    );
  }

  if (linkError || !link) {
    return (
      <div className="page-stack">
        <div>{backLink}</div>
        <div className="card">
          <ErrorPanel message={linkError ?? 'This link could not be loaded.'} onRetry={() => setReloadKey((key) => key + 1)} />
        </div>
      </div>
    );
  }

  const peakHour = analytics
    ? analytics.clicksPerHour.reduce(
        (best, current) => (current.clicks > best.clicks ? current : best),
        analytics.clicksPerHour[0] ?? { hour: 0, clicks: 0 },
      )
    : null;

  const isRefreshing = analyticsLoading && Boolean(analytics);

  return (
    <div className="page-stack">
      <div>{backLink}</div>

      <header className="page-head analytics-head">
        <div>
          <div className="title-row">
            <h1>{link.title || `/${link.shortCode}`}</h1>
            <StatusBadge active={link.active} expired={link.expired} />
          </div>
          <p className="page-subtitle link-destination">
            <a href={link.originalUrl} target="_blank" rel="noreferrer noopener" className="dest-link">
              {link.originalUrl}
              <ExternalLink size={12} aria-hidden="true" />
            </a>
          </p>
          <div className="link-meta-row">
            <code className="code-chip code-chip-lg">{link.shortUrl}</code>
            <CopyButton
              text={link.shortUrl}
              label="Copy short link"
              onCopied={() => showToast('Short link copied to clipboard')}
              onFailed={() => showToast('Could not copy to clipboard', 'error')}
            />
          </div>
        </div>
        <div className="page-actions">
          <DateRangePicker range={range} onChange={setRange} />
        </div>
      </header>

      {analyticsError && (
        <ErrorPanel message={analyticsError} onRetry={() => setReloadKey((key) => key + 1)} />
      )}

      {!analytics && analyticsLoading && <AnalyticsSkeleton />}

      {analytics && (
        <>
          <div className={`stat-grid ${isRefreshing ? 'soft-loading' : ''}`}>
            <StatCard
              label="Clicks in period"
              value={formatNumber(analytics.clicksInPeriod)}
              hint={`${formatLongDate(analytics.from)} – ${formatLongDate(analytics.to)}`}
              icon={MousePointerClick}
              accent="cyan"
            />
            <StatCard
              label="Average per day"
              value={formatDecimal(analytics.averageClicksPerDay, 2)}
              hint="Clicks per day in range"
              icon={TrendingUp}
              accent="violet"
            />
            <StatCard
              label="All-time clicks"
              value={formatNumber(analytics.totalClicks)}
              hint="Lifetime total for this link"
              icon={Activity}
              accent="green"
            />
            <StatCard
              label="Peak hour (UTC)"
              value={peakHour && peakHour.clicks > 0 ? formatHour(peakHour.hour) : '—'}
              hint={peakHour && peakHour.clicks > 0 ? `${formatNumber(peakHour.clicks)} clicks in this hour` : 'No clicks in range yet'}
              icon={Clock}
              accent="amber"
            />
          </div>

          <div className={`analytics-charts ${isRefreshing ? 'soft-loading' : ''}`}>
            <section className="card" aria-label="Clicks over time">
              <div className="card-head">
                <div>
                  <h3 className="card-title">
                    <Activity size={16} aria-hidden="true" />
                    Clicks over time
                  </h3>
                  <p className="card-subtitle">Daily clicks in UTC</p>
                </div>
                <span className="chip">{formatNumber(analytics.clicksInPeriod)} total</span>
              </div>
              <ClicksAreaChart data={analytics.clicksPerDay} height={260} />
            </section>

            <section className="card" aria-label="Clicks by hour">
              <div className="card-head">
                <div>
                  <h3 className="card-title">
                    <Clock size={16} aria-hidden="true" />
                    Clicks by hour
                  </h3>
                  <p className="card-subtitle">Hour-of-day distribution (UTC)</p>
                </div>
              </div>
              <HourlyBarChart data={analytics.clicksPerHour} height={260} />
            </section>
          </div>

          <div className={`breakdown-grid ${isRefreshing ? 'soft-loading' : ''}`}>
            <BreakdownCard
              title="Devices"
              icon={Monitor}
              items={analytics.byDevice}
              total={analytics.clicksInPeriod}
            />
            <BreakdownCard
              title="Browsers"
              icon={Compass}
              items={analytics.byBrowser}
              total={analytics.clicksInPeriod}
            />
            <BreakdownCard
              title="Operating systems"
              icon={Cpu}
              items={analytics.byOs}
              total={analytics.clicksInPeriod}
            />
            <BreakdownCard
              title="Referrers"
              icon={Globe}
              items={analytics.byReferrer}
              total={analytics.clicksInPeriod}
              formatName={(name) => (name === 'direct' ? 'Direct' : name)}
            />
          </div>

          <section className={`card ${isRefreshing ? 'soft-loading' : ''}`} aria-label="Recent clicks">
            <div className="card-head">
              <div>
                <h3 className="card-title">
                  <History size={16} aria-hidden="true" />
                  Recent clicks
                </h3>
                <p className="card-subtitle">Latest 10 events on this link (all time)</p>
              </div>
            </div>
            <RecentClicksTable clicks={analytics.recentClicks} />
          </section>
        </>
      )}
    </div>
  );
}

import {
  Activity,
  AlertTriangle,
  BarChart3,
  CalendarDays,
  Database,
  Gauge,
  Link2,
  MousePointerClick,
  Server,
  ShieldCheck,
  Timer,
  TrendingUp,
  Users,
} from 'lucide-react';
import type { AdminStats } from '../types';
import { formatNumber, formatPercent, formatUptime, truncate } from '../lib/format';
import { StatCard } from './StatCard';
import { StatusBadge } from './StatusBadge';

function clampPercent(ratio: number): number {
  if (!Number.isFinite(ratio)) return 0;
  return Math.max(0, Math.min(100, ratio * 100));
}

function MetricTile({
  icon: Icon,
  label,
  value,
  hint,
}: {
  icon: typeof Database;
  label: string;
  value: string;
  hint: string;
}) {
  return (
    <div className="metric-tile">
      <span className="metric-tile-icon" aria-hidden="true">
        <Icon size={16} />
      </span>
      <span className="metric-tile-label">{label}</span>
      <strong className="metric-tile-value">{value}</strong>
      <span className="metric-tile-hint">{hint}</span>
    </div>
  );
}

function MetricRow({
  label,
  value,
  tone,
}: {
  label: string;
  value: string;
  tone?: 'danger' | 'warn';
}) {
  return (
    <div className="metric-row">
      <span className="metric-row-label">{label}</span>
      <strong className={`metric-row-value ${tone ? `tone-${tone}` : ''}`}>{value}</strong>
    </div>
  );
}

export function AdminOverview({ stats }: { stats: AdminStats }) {
  const { redirectCache, analyticsCache, clickPipeline, rateLimiter, redis } = stats;

  return (
    <div className="admin-overview">
      <div className="stat-grid">
        <StatCard
          label="Total users"
          value={formatNumber(stats.totalUsers)}
          hint={`${formatNumber(stats.enabledUsers)} enabled`}
          icon={Users}
          accent="violet"
        />
        <StatCard
          label="Total links"
          value={formatNumber(stats.totalLinks)}
          hint={`${formatNumber(stats.activeLinks)} active`}
          icon={Link2}
          accent="cyan"
        />
        <StatCard
          label="Total clicks"
          value={formatNumber(stats.totalClicks)}
          hint="Across every link"
          icon={MousePointerClick}
          accent="green"
        />
        <StatCard
          label="Clicks today"
          value={formatNumber(stats.clicksToday)}
          hint="UTC day so far"
          icon={CalendarDays}
          accent="amber"
        />
      </div>

      <section className="card cache-highlight" aria-label="Redirect cache">
        <div className="card-head">
          <div>
            <h3 className="card-title">
              <Database size={16} aria-hidden="true" />
              Redirect cache
              <span className="mini-tag">Redis cache-aside</span>
            </h3>
            <p className="card-subtitle">
              Hot short codes are served from Redis first. On a miss, a stampede lock lets only one request
              read PostgreSQL while the others wait for the populated entry.
            </p>
          </div>
          <StatusBadge
            active={redirectCache.enabled}
            activeLabel="Cache enabled"
            inactiveLabel="Cache disabled"
          />
        </div>

        <div className="cache-highlight-body">
          <div className="hit-ratio-block">
            <span className="hit-ratio-value">{formatPercent(redirectCache.hitRatio)}</span>
            <span className="hit-ratio-label">redirect cache hit ratio</span>
            <div className="progress-track" role="presentation">
              <div className="progress-fill" style={{ width: `${clampPercent(redirectCache.hitRatio)}%` }} />
            </div>
            <span className="hit-ratio-sub">
              {formatNumber(redirectCache.hits)} hits · {formatNumber(redirectCache.misses)} misses
            </span>
          </div>

          <div className="metric-tiles">
            <MetricTile
              icon={Database}
              label="DB loads"
              value={formatNumber(redirectCache.dbLoads)}
              hint="PostgreSQL reads"
            />
            <MetricTile
              icon={Timer}
              label="Stampede waits"
              value={formatNumber(redirectCache.stampedeWaits)}
              hint="Waited for lock holder"
            />
            <MetricTile
              icon={ShieldCheck}
              label="Fallbacks"
              value={formatNumber(redirectCache.stampedeFallbacks)}
              hint="Timed-out waiter reads"
            />
            <MetricTile
              icon={AlertTriangle}
              label="Cache errors"
              value={formatNumber(redirectCache.cacheErrors)}
              hint="Redis errors, fail-open"
            />
          </div>
        </div>
      </section>

      <div className="admin-system-grid">
        <section className="card" aria-label="Analytics cache">
          <div className="card-head">
            <h3 className="card-title">
              <BarChart3 size={16} aria-hidden="true" />
              Analytics cache
            </h3>
            <span className="mini-tag">TTL 60s</span>
          </div>
          <p className="card-subtitle">
            Responses are cached per user version; link edits bump the version to invalidate instantly.
          </p>
          <div className="cache-compact-ratio">{formatPercent(analyticsCache.hitRatio)}</div>
          <div className="progress-track" role="presentation">
            <div
              className="progress-fill progress-fill-cyan"
              style={{ width: `${clampPercent(analyticsCache.hitRatio)}%` }}
            />
          </div>
          <div className="metric-row-group">
            <MetricRow label="Hits" value={formatNumber(analyticsCache.hits)} />
            <MetricRow label="Misses" value={formatNumber(analyticsCache.misses)} />
          </div>
        </section>

        <section className="card" aria-label="Click pipeline">
          <div className="card-head">
            <h3 className="card-title">
              <Activity size={16} aria-hidden="true" />
              Click pipeline
            </h3>
            <span className={`badge ${clickPipeline.asyncEnabled ? 'badge-violet' : 'badge-gray'}`}>
              {clickPipeline.asyncEnabled ? 'Async' : 'Sync'}
            </span>
          </div>
          <p className="card-subtitle">
            Clicks are persisted off the redirect thread: raw event, daily rollup and total counter in one
            transaction.
          </p>
          <div className="metric-row-group">
            <MetricRow label="Recorded" value={formatNumber(clickPipeline.recorded)} />
            <MetricRow
              label="Dropped (queue full)"
              value={formatNumber(clickPipeline.dropped)}
              tone={clickPipeline.dropped > 0 ? 'warn' : undefined}
            />
            <MetricRow
              label="Failed"
              value={formatNumber(clickPipeline.failed)}
              tone={clickPipeline.failed > 0 ? 'danger' : undefined}
            />
          </div>
          {clickPipeline.dropped > 0 && (
            <p className="inline-note warn">
              <AlertTriangle size={14} aria-hidden="true" />
              Under overload the bounded queue sheds clicks on purpose to protect redirect latency.
            </p>
          )}
        </section>

        <section className="card" aria-label="Rate limiter">
          <div className="card-head">
            <h3 className="card-title">
              <Gauge size={16} aria-hidden="true" />
              Rate limiter
            </h3>
            <span className="mini-tag">Redis Lua token bucket</span>
          </div>
          <p className="card-subtitle">
            URL creation is throttled per user by an atomic token bucket script using Redis server time.
          </p>
          <div className="metric-row-group">
            <MetricRow
              label="Rejected (429)"
              value={formatNumber(rateLimiter.rejected)}
              tone={rateLimiter.rejected > 0 ? 'warn' : undefined}
            />
            <MetricRow label="Fail-open (Redis unavailable)" value={formatNumber(rateLimiter.failOpen)} />
          </div>
        </section>

        <section className="card" aria-label="Redis server">
          <div className="card-head">
            <h3 className="card-title">
              <Server size={16} aria-hidden="true" />
              Redis server
            </h3>
            <span className="mini-tag">INFO snapshot</span>
          </div>
          <p className="card-subtitle">Live figures reported by the Redis instance behind the cache and limiter.</p>
          <div className="metric-row-group">
            <MetricRow label="Memory used" value={redis.usedMemoryHuman ?? '—'} />
            <MetricRow
              label="Connected clients"
              value={redis.connectedClients != null ? formatNumber(redis.connectedClients) : '—'}
            />
            <MetricRow label="Uptime" value={formatUptime(redis.uptimeSeconds)} />
          </div>
        </section>
      </div>

      <section className="card" aria-label="All-time top links">
        <div className="card-head">
          <div>
            <h3 className="card-title">
              <TrendingUp size={16} aria-hidden="true" />
              All-time top links
            </h3>
            <p className="card-subtitle">Five most clicked short links across all users</p>
          </div>
        </div>
        {stats.topLinks.length === 0 ? (
          <p className="mini-empty">No links have been created yet.</p>
        ) : (
          <ol className="top-links-list">
            {stats.topLinks.map((item, index) => (
              <li key={item.id}>
                <div className="top-link-item static">
                  <span className="top-rank">{index + 1}</span>
                  <span className="top-link-info">
                    <span className="top-link-code">/{item.shortCode}</span>
                    <span className="top-link-dest" title={item.originalUrl}>
                      {truncate(item.originalUrl, 54)}
                    </span>
                  </span>
                  <span className="top-link-clicks">
                    <strong>{formatNumber(item.clicks)}</strong>
                    <span>clicks</span>
                  </span>
                </div>
              </li>
            ))}
          </ol>
        )}
      </section>
    </div>
  );
}

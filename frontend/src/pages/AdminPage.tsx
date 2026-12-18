import { useCallback, useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import {
  ExternalLink,
  RefreshCw,
  ShieldAlert,
  UserCheck,
  UserX,
  Users,
} from 'lucide-react';
import type { AdminStats, AdminUrl, AdminUser, PageResponse } from '../types';
import { apiFetch, errorMessage } from '../lib/api';
import { formatDateTime, formatNumber, formatRelative, truncate } from '../lib/format';
import { useAuth } from '../context/AuthContext';
import { useToast } from '../context/ToastContext';
import { AdminOverview } from '../components/AdminOverview';
import { ConfirmDialog } from '../components/ConfirmDialog';
import { Pagination } from '../components/Pagination';
import { StatusBadge } from '../components/StatusBadge';
import { EmptyState, ErrorPanel } from '../components/States';
import { Skeleton, Spinner } from '../components/Spinner';

type AdminTab = 'overview' | 'users' | 'links';
const PAGE_SIZE = 8;

function AdminPageSkeleton() {
  return (
    <div className="page-stack">
      <div className="stat-grid">
        {[0, 1, 2, 3].map((index) => (
          <div className="stat-card" key={index}>
            <Skeleton width="45%" height={12} />
            <Skeleton width="55%" height={30} />
          </div>
        ))}
      </div>
      <div className="card">
        <Skeleton width="28%" height={18} />
        <div style={{ marginTop: 20 }}>
          <Skeleton height={150} radius={12} />
        </div>
      </div>
    </div>
  );
}

function AdminPage() {
  const { user } = useAuth();

  if (user && user.role !== 'ADMIN') {
    return (
      <div className="forbidden-wrap">
        <div className="card forbidden-card">
          <span className="empty-icon" aria-hidden="true">
            <ShieldAlert size={24} />
          </span>
          <h2>Admins only</h2>
          <p>This area is restricted to administrator accounts. Your links and analytics are still available.</p>
          <Link to="/" className="btn btn-primary">
            Back to dashboard
          </Link>
        </div>
      </div>
    );
  }

  return <AdminConsole />;
}

function AdminConsole() {
  const { user } = useAuth();
  const { showToast } = useToast();

  const [tab, setTab] = useState<AdminTab>('overview');
  const [reloadKey, setReloadKey] = useState(0);

  const [stats, setStats] = useState<AdminStats | null>(null);
  const [statsLoading, setStatsLoading] = useState(true);
  const [statsError, setStatsError] = useState<string | null>(null);

  const [usersPage, setUsersPage] = useState(0);
  const [usersData, setUsersData] = useState<PageResponse<AdminUser> | null>(null);
  const [usersLoading, setUsersLoading] = useState(false);
  const [usersError, setUsersError] = useState<string | null>(null);

  const [linksPage, setLinksPage] = useState(0);
  const [linksData, setLinksData] = useState<PageResponse<AdminUrl> | null>(null);
  const [linksLoading, setLinksLoading] = useState(false);
  const [linksError, setLinksError] = useState<string | null>(null);

  const [pendingUser, setPendingUser] = useState<AdminUser | null>(null);
  const [pendingLink, setPendingLink] = useState<AdminUrl | null>(null);
  const [busyAction, setBusyAction] = useState<string | null>(null);

  useEffect(() => {
    document.title = 'Administration · LinkPulse';
  }, []);

  useEffect(() => {
    let ignore = false;
    setStatsLoading(true);
    setStatsError(null);
    apiFetch<AdminStats>('/api/admin/stats')
      .then((result) => {
        if (ignore) return;
        setStats(result);
        setStatsLoading(false);
      })
      .catch((err: unknown) => {
        if (ignore) return;
        setStatsError(errorMessage(err));
        setStatsLoading(false);
      });
    return () => {
      ignore = true;
    };
  }, [reloadKey]);

  useEffect(() => {
    if (tab !== 'users') return;
    let ignore = false;
    setUsersLoading(true);
    setUsersError(null);
    const params = new URLSearchParams({ page: String(usersPage), size: String(PAGE_SIZE) });
    apiFetch<PageResponse<AdminUser>>(`/api/admin/users?${params.toString()}`)
      .then((result) => {
        if (ignore) return;
        if (result.content.length === 0 && usersPage > 0) {
          setUsersPage((current) => Math.max(0, current - 1));
          return;
        }
        setUsersData(result);
        setUsersLoading(false);
      })
      .catch((err: unknown) => {
        if (ignore) return;
        setUsersError(errorMessage(err));
        setUsersLoading(false);
      });
    return () => {
      ignore = true;
    };
  }, [tab, usersPage, reloadKey]);

  useEffect(() => {
    if (tab !== 'links') return;
    let ignore = false;
    setLinksLoading(true);
    setLinksError(null);
    const params = new URLSearchParams({ page: String(linksPage), size: String(PAGE_SIZE) });
    apiFetch<PageResponse<AdminUrl>>(`/api/admin/urls?${params.toString()}`)
      .then((result) => {
        if (ignore) return;
        if (result.content.length === 0 && linksPage > 0) {
          setLinksPage((current) => Math.max(0, current - 1));
          return;
        }
        setLinksData(result);
        setLinksLoading(false);
      })
      .catch((err: unknown) => {
        if (ignore) return;
        setLinksError(errorMessage(err));
        setLinksLoading(false);
      });
    return () => {
      ignore = true;
    };
  }, [tab, linksPage, reloadKey]);

  const refreshAll = useCallback(() => setReloadKey((key) => key + 1), []);

  const applyUserStatus = async (target: AdminUser, enabled: boolean) => {
    setBusyAction(`user-${target.id}`);
    try {
      await apiFetch<AdminUser>(`/api/admin/users/${target.id}/status`, {
        method: 'PATCH',
        body: { enabled },
      });
      showToast(
        enabled
          ? `${target.email} re-enabled — they can sign in again`
          : `${target.email} disabled — access blocked and refresh tokens revoked`,
      );
      setReloadKey((key) => key + 1);
    } catch (err) {
      showToast(errorMessage(err), 'error');
    } finally {
      setBusyAction(null);
      setPendingUser(null);
    }
  };

  const applyLinkStatus = async (target: AdminUrl, active: boolean) => {
    setBusyAction(`link-${target.id}`);
    try {
      await apiFetch<AdminUrl>(`/api/admin/urls/${target.id}/status`, {
        method: 'PATCH',
        body: { active },
      });
      showToast(
        active
          ? `/${target.shortCode} enabled — redirects are working again`
          : `/${target.shortCode} disabled — redirect cache entry evicted`,
      );
      setReloadKey((key) => key + 1);
    } catch (err) {
      showToast(errorMessage(err), 'error');
    } finally {
      setBusyAction(null);
      setPendingLink(null);
    }
  };

  const isLoading = statsLoading || (tab === 'users' && usersLoading) || (tab === 'links' && linksLoading);

  return (
    <div className="page-stack">
      <header className="page-head">
        <div>
          <span className="eyebrow">System</span>
          <h1>Administration</h1>
          <p className="page-subtitle">Users, all short links, and the live health of the Redis-backed redirect pipeline.</p>
        </div>
        <div className="page-actions">
          <button
            type="button"
            className="btn btn-ghost"
            onClick={refreshAll}
            disabled={isLoading}
          >
            <RefreshCw size={15} className={isLoading ? 'spin' : ''} aria-hidden="true" />
            Refresh
          </button>
        </div>
      </header>

      <div className="admin-tab-row">
        <div className="segmented" role="tablist" aria-label="Administration sections">
          {(
            [
              ['overview', 'Overview'],
              ['users', 'Users'],
              ['links', 'Links'],
            ] as Array<[AdminTab, string]>
          ).map(([value, label]) => (
            <button
              key={value}
              type="button"
              role="tab"
              aria-selected={tab === value}
              className={`segmented-btn ${tab === value ? 'active' : ''}`}
              onClick={() => setTab(value)}
            >
              {label}
            </button>
          ))}
        </div>
      </div>

      {tab === 'overview' && (
        <>
          {statsError && <ErrorPanel message={statsError} onRetry={refreshAll} />}
          {!stats && statsLoading && <AdminPageSkeleton />}
          {stats && (
            <div className={statsLoading ? 'soft-loading' : ''}>
              <AdminOverview stats={stats} />
            </div>
          )}
        </>
      )}

      {tab === 'users' && (
        <>
          {usersError && <ErrorPanel message={usersError} onRetry={refreshAll} />}
          <section className="card table-card" aria-label="Users">
            <div className="card-head card-head-padded">
              <div>
                <h3 className="card-title">
                  <Users size={16} aria-hidden="true" />
                  Registered users
                </h3>
                <p className="card-subtitle">Disabling an account blocks API access immediately and revokes its sessions.</p>
              </div>
              {usersData && <span className="chip">{formatNumber(usersData.totalElements)} users</span>}
            </div>

            {!usersData && usersLoading && (
              <div className="skeleton-rows table-skeleton">
                {[0, 1, 2, 3].map((index) => (
                  <Skeleton key={index} height={52} radius={10} />
                ))}
              </div>
            )}

            {usersData && (
              <>
                {usersData.content.length === 0 ? (
                  <EmptyState icon={<Users size={22} />} title="No users" description="No accounts have been registered yet." />
                ) : (
                  <div className={`table-wrap ${usersLoading ? 'soft-loading' : ''}`}>
                    <table className="data-table">
                      <thead>
                        <tr>
                          <th>User</th>
                          <th>Role</th>
                          <th>Status</th>
                          <th>Joined</th>
                          <th className="actions-col">Actions</th>
                        </tr>
                      </thead>
                      <tbody>
                        {usersData.content.map((account) => {
                          const isSelf = account.id === user?.id;
                          const busy = busyAction === `user-${account.id}`;
                          return (
                            <tr key={account.id}>
                              <td>
                                <div className="user-cell">
                                  <span className="avatar avatar-sm" aria-hidden="true">
                                    {account.email.charAt(0).toUpperCase()}
                                  </span>
                                  <span className="user-cell-email">{account.email}</span>
                                  {isSelf && <span className="mini-tag">You</span>}
                                </div>
                              </td>
                              <td>
                                <span className={`role-tag ${account.role === 'ADMIN' ? 'role-admin' : ''}`}>
                                  {account.role}
                                </span>
                              </td>
                              <td>
                                <StatusBadge
                                  active={account.enabled}
                                  activeLabel="Enabled"
                                  inactiveLabel="Disabled"
                                />
                              </td>
                              <td>
                                <span className="cell-muted" title={formatDateTime(account.createdAt)}>
                                  {formatRelative(account.createdAt)}
                                </span>
                              </td>
                              <td className="actions-col">
                                {account.enabled ? (
                                  <button
                                    type="button"
                                    className="btn btn-danger-ghost btn-sm"
                                    onClick={() => setPendingUser(account)}
                                    disabled={isSelf || busy}
                                    title={isSelf ? "You can't disable your own account" : undefined}
                                  >
                                    {busy ? <Spinner size={14} /> : <UserX size={14} aria-hidden="true" />}
                                    Disable
                                  </button>
                                ) : (
                                  <button
                                    type="button"
                                    className="btn btn-ghost btn-sm"
                                    onClick={() => applyUserStatus(account, true)}
                                    disabled={busy}
                                  >
                                    {busy ? <Spinner size={14} /> : <UserCheck size={14} aria-hidden="true" />}
                                    Enable
                                  </button>
                                )}
                              </td>
                            </tr>
                          );
                        })}
                      </tbody>
                    </table>
                  </div>
                )}
                <Pagination
                  page={usersData.page}
                  totalPages={usersData.totalPages}
                  totalElements={usersData.totalElements}
                  size={usersData.size}
                  onPageChange={setUsersPage}
                />
              </>
            )}
          </section>
        </>
      )}

      {tab === 'links' && (
        <>
          {linksError && <ErrorPanel message={linksError} onRetry={refreshAll} />}
          <section className="card table-card" aria-label="All links">
            <div className="card-head card-head-padded">
              <div>
                <h3 className="card-title">All short links</h3>
                <p className="card-subtitle">
                  Disabling a link evicts its Redis cache entry immediately, so visitors get 410 Gone right away.
                </p>
              </div>
              {linksData && <span className="chip">{formatNumber(linksData.totalElements)} links</span>}
            </div>

            {!linksData && linksLoading && (
              <div className="skeleton-rows table-skeleton">
                {[0, 1, 2, 3].map((index) => (
                  <Skeleton key={index} height={52} radius={10} />
                ))}
              </div>
            )}

            {linksData && (
              <>
                {linksData.content.length === 0 ? (
                  <EmptyState icon={<ShieldAlert size={22} />} title="No links" description="No short links exist yet." />
                ) : (
                  <div className={`table-wrap ${linksLoading ? 'soft-loading' : ''}`}>
                    <table className="data-table">
                      <thead>
                        <tr>
                          <th>Link</th>
                          <th>Destination</th>
                          <th>Owner</th>
                          <th>Status</th>
                          <th className="num">Clicks</th>
                          <th>Created</th>
                          <th className="actions-col">Actions</th>
                        </tr>
                      </thead>
                      <tbody>
                        {linksData.content.map((item) => {
                          const busy = busyAction === `link-${item.id}`;
                          return (
                            <tr key={item.id}>
                              <td>
                                <div className="link-cell">
                                  <div className="link-cell-top">
                                    <span className="cell-strong">{item.title || `/${item.shortCode}`}</span>
                                    {item.title && <code className="code-chip">/{item.shortCode}</code>}
                                  </div>
                                  {!item.title && <span className="cell-note">id #{item.id}</span>}
                                </div>
                              </td>
                              <td>
                                <a
                                  href={item.originalUrl}
                                  target="_blank"
                                  rel="noreferrer noopener"
                                  className="dest-link"
                                  title={item.originalUrl}
                                >
                                  {truncate(item.originalUrl, 38)}
                                  <ExternalLink size={12} aria-hidden="true" />
                                </a>
                              </td>
                              <td>
                                <div className="owner-cell">
                                  <span className="cell-strong">{item.ownerEmail}</span>
                                  <span className="cell-note">owner #{item.ownerId}</span>
                                </div>
                              </td>
                              <td>
                                <StatusBadge active={item.active} expired={item.expired} />
                              </td>
                              <td className="num">
                                <span className="clicks-badge">{formatNumber(item.totalClicks)}</span>
                              </td>
                              <td>
                                <span className="cell-muted" title={formatDateTime(item.createdAt)}>
                                  {formatRelative(item.createdAt)}
                                </span>
                              </td>
                              <td className="actions-col">
                                {item.expired ? (
                                  <span className="cell-note">Expired · 410</span>
                                ) : item.active ? (
                                  <button
                                    type="button"
                                    className="btn btn-danger-ghost btn-sm"
                                    onClick={() => setPendingLink(item)}
                                    disabled={busy}
                                  >
                                    {busy ? <Spinner size={14} /> : <UserX size={14} aria-hidden="true" />}
                                    Disable
                                  </button>
                                ) : (
                                  <button
                                    type="button"
                                    className="btn btn-ghost btn-sm"
                                    onClick={() => applyLinkStatus(item, true)}
                                    disabled={busy}
                                  >
                                    {busy ? <Spinner size={14} /> : <UserCheck size={14} aria-hidden="true" />}
                                    Enable
                                  </button>
                                )}
                              </td>
                            </tr>
                          );
                        })}
                      </tbody>
                    </table>
                  </div>
                )}
                <Pagination
                  page={linksData.page}
                  totalPages={linksData.totalPages}
                  totalElements={linksData.totalElements}
                  size={linksData.size}
                  onPageChange={setLinksPage}
                />
              </>
            )}
          </section>
        </>
      )}

      <ConfirmDialog
        open={Boolean(pendingUser)}
        title="Disable this user?"
        message={
          pendingUser
            ? `${pendingUser.email} will be signed out immediately. Their access tokens stop working, all refresh tokens are revoked, and they can't sign in until re-enabled.`
            : ''
        }
        confirmLabel="Disable user"
        busy={Boolean(pendingUser && busyAction === `user-${pendingUser.id}`)}
        onConfirm={() => {
          if (pendingUser) void applyUserStatus(pendingUser, false);
        }}
        onClose={() => setPendingUser(null)}
      />

      <ConfirmDialog
        open={Boolean(pendingLink)}
        title="Disable this link?"
        message={
          pendingLink
            ? `/${pendingLink.shortCode} will immediately return 410 Gone. Its Redis redirect cache entry is evicted on commit, so nobody is served the old redirect.`
            : ''
        }
        confirmLabel="Disable link"
        busy={Boolean(pendingLink && busyAction === `link-${pendingLink.id}`)}
        onConfirm={() => {
          if (pendingLink) void applyLinkStatus(pendingLink, false);
        }}
        onClose={() => setPendingLink(null)}
      />
    </div>
  );
}

export { AdminPage };

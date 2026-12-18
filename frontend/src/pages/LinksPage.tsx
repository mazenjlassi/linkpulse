import { useCallback, useEffect, useState } from 'react';
import { Link, useLocation, useNavigate } from 'react-router-dom';
import {
  BarChart3,
  ExternalLink,
  Link2,
  Pencil,
  Plus,
  Power,
  PowerOff,
  RefreshCw,
  Trash2,
} from 'lucide-react';
import type { PageResponse, ShortUrl } from '../types';
import { apiFetch, errorMessage } from '../lib/api';
import { formatDateTime, formatNumber, formatRelative, truncate } from '../lib/format';
import { useToast } from '../context/ToastContext';
import { CopyButton } from '../components/CopyButton';
import { LinkFormModal } from '../components/LinkFormModal';
import { ConfirmDialog } from '../components/ConfirmDialog';
import { Pagination } from '../components/Pagination';
import { StatusBadge } from '../components/StatusBadge';
import { EmptyState, ErrorPanel } from '../components/States';
import { Skeleton, Spinner } from '../components/Spinner';

type Filter = 'all' | 'active' | 'inactive';
const PAGE_SIZE = 10;

function LinksTableSkeleton() {
  return (
    <div className="skeleton-rows table-skeleton">
      {[0, 1, 2, 3, 4].map((index) => (
        <Skeleton key={index} height={52} radius={10} />
      ))}
    </div>
  );
}

export function LinksPage() {
  const location = useLocation();
  const navigate = useNavigate();
  const { showToast } = useToast();

  const [page, setPage] = useState(0);
  const [filter, setFilter] = useState<Filter>('all');
  const [data, setData] = useState<PageResponse<ShortUrl> | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [reloadKey, setReloadKey] = useState(0);
  const [modalOpen, setModalOpen] = useState(false);
  const [editingLink, setEditingLink] = useState<ShortUrl | null>(null);
  const [deletingLink, setDeletingLink] = useState<ShortUrl | null>(null);
  const [deleteBusy, setDeleteBusy] = useState(false);
  const [togglingId, setTogglingId] = useState<number | null>(null);

  useEffect(() => {
    document.title = 'Links · LinkPulse';
  }, []);

  // Dashboard "New link" buttons arrive here with router state.
  useEffect(() => {
    const state = location.state as { openCreate?: boolean } | null;
    if (state?.openCreate) {
      setEditingLink(null);
      setModalOpen(true);
      navigate(location.pathname, { replace: true, state: null });
    }
  }, [location.state, location.pathname, navigate]);

  useEffect(() => {
    let ignore = false;
    setLoading(true);
    setError(null);
    const params = new URLSearchParams({ page: String(page), size: String(PAGE_SIZE) });
    if (filter === 'active') params.set('active', 'true');
    if (filter === 'inactive') params.set('active', 'false');
    apiFetch<PageResponse<ShortUrl>>(`/api/urls?${params.toString()}`)
      .then((result) => {
        if (ignore) return;
        if (result.content.length === 0 && page > 0) {
          setPage((current) => Math.max(0, current - 1));
          return;
        }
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
  }, [page, filter, reloadKey]);

  const reload = useCallback(() => setReloadKey((key) => key + 1), []);

  const openCreate = () => {
    setEditingLink(null);
    setModalOpen(true);
  };

  const openEdit = (link: ShortUrl) => {
    setEditingLink(link);
    setModalOpen(true);
  };

  const handleSaved = () => {
    if (!editingLink) {
      setFilter('all');
      setPage(0);
    }
    reload();
  };

  const handleToggle = async (link: ShortUrl) => {
    setTogglingId(link.id);
    try {
      await apiFetch<ShortUrl>(`/api/urls/${link.id}`, {
        method: 'PUT',
        body: {
          originalUrl: link.originalUrl,
          title: link.title,
          expiresAt: link.expiresAt,
          active: !link.active,
        },
      });
      showToast(link.active ? 'Link disabled — redirect cache entry evicted' : 'Link re-enabled');
      reload();
    } catch (err) {
      showToast(errorMessage(err), 'error');
    } finally {
      setTogglingId(null);
    }
  };

  const confirmDelete = async () => {
    if (!deletingLink) return;
    setDeleteBusy(true);
    try {
      await apiFetch<void>(`/api/urls/${deletingLink.id}`, { method: 'DELETE' });
      showToast('Link and its analytics were deleted');
      if (data && data.content.length === 1 && page > 0) {
        setPage((current) => current - 1);
      } else {
        reload();
      }
      setDeletingLink(null);
    } catch (err) {
      showToast(errorMessage(err), 'error');
    } finally {
      setDeleteBusy(false);
    }
  };

  const changeFilter = (next: Filter) => {
    setFilter(next);
    setPage(0);
  };

  return (
    <div className="page-stack">
      <header className="page-head">
        <div>
          <span className="eyebrow">Library</span>
          <h1>Links</h1>
          <p className="page-subtitle">Create, edit and monitor every short link you own.</p>
        </div>
        <div className="page-actions">
          <button type="button" className="btn btn-primary" onClick={openCreate}>
            <Plus size={17} aria-hidden="true" />
            New link
          </button>
        </div>
      </header>

      {error && <ErrorPanel message={error} onRetry={reload} />}

      <section className="card table-card" aria-label="Your short links">
        <div className="table-toolbar">
          <div className="segmented" role="group" aria-label="Filter links by status">
            {(['all', 'active', 'inactive'] as Filter[]).map((option) => (
              <button
                key={option}
                type="button"
                className={`segmented-btn ${filter === option ? 'active' : ''}`}
                onClick={() => changeFilter(option)}
                aria-pressed={filter === option}
              >
                {option === 'all' ? 'All' : option === 'active' ? 'Active' : 'Disabled'}
              </button>
            ))}
          </div>
          <div className="table-toolbar-right">
            {data && (
              <span className="card-meta">
                {formatNumber(data.totalElements)} {data.totalElements === 1 ? 'link' : 'links'}
              </span>
            )}
            <button
              type="button"
              className="icon-btn"
              onClick={reload}
              aria-label="Refresh links"
              title="Refresh"
            >
              <RefreshCw size={16} className={loading ? 'spin' : ''} aria-hidden="true" />
            </button>
          </div>
        </div>

        {!data && loading && <LinksTableSkeleton />}

        {data && (
          <>
            {data.content.length === 0 ? (
              filter === 'all' ? (
                <EmptyState
                  icon={<Link2 size={22} />}
                  title="No links yet"
                  description="Create your first short link — pick a custom alias or let LinkPulse generate a random code."
                  action={
                    <button type="button" className="btn btn-primary" onClick={openCreate}>
                      <Plus size={16} aria-hidden="true" />
                      Create your first link
                    </button>
                  }
                />
              ) : (
                <EmptyState
                  icon={<Link2 size={22} />}
                  title={filter === 'active' ? 'No active links' : 'No disabled links'}
                  description={
                    filter === 'active'
                      ? 'Every link in this workspace is currently disabled or expired.'
                      : 'All of your links are active. Disable one to see it here.'
                  }
                />
              )
            ) : (
              <div className={`table-wrap ${loading ? 'soft-loading' : ''}`}>
                <table className="data-table links-table">
                  <thead>
                    <tr>
                      <th>Link</th>
                      <th>Destination</th>
                      <th>Status</th>
                      <th className="num">Clicks</th>
                      <th>Created</th>
                      <th className="actions-col">Actions</th>
                    </tr>
                  </thead>
                  <tbody>
                    {data.content.map((link) => (
                      <tr key={link.id}>
                        <td>
                          <div className="link-cell">
                            <div className="link-cell-top">
                              <span className="cell-strong" title={link.title ?? link.shortCode}>
                                {link.title || `/${link.shortCode}`}
                              </span>
                              {link.title && <code className="code-chip">/{link.shortCode}</code>}
                            </div>
                            <div className="link-cell-url">
                              <span className="mono-url" title={link.shortUrl}>
                                {truncate(link.shortUrl, 42)}
                              </span>
                              <CopyButton
                                text={link.shortUrl}
                                compact
                                onCopied={() => showToast('Short link copied to clipboard')}
                                onFailed={() => showToast('Could not copy to clipboard', 'error')}
                              />
                            </div>
                          </div>
                        </td>
                        <td>
                          <a
                            href={link.originalUrl}
                            target="_blank"
                            rel="noreferrer noopener"
                            className="dest-link"
                            title={link.originalUrl}
                          >
                            {truncate(link.originalUrl, 42)}
                            <ExternalLink size={12} aria-hidden="true" />
                          </a>
                        </td>
                        <td>
                          <StatusBadge active={link.active} expired={link.expired} />
                          {link.expiresAt && (
                            <div className="cell-note">Ends {formatDateTime(link.expiresAt)}</div>
                          )}
                        </td>
                        <td className="num">
                          <span className="clicks-badge">{formatNumber(link.totalClicks)}</span>
                        </td>
                        <td>
                          <span className="cell-muted" title={formatDateTime(link.createdAt)}>
                            {formatRelative(link.createdAt)}
                          </span>
                        </td>
                        <td className="actions-col">
                          <div className="row-actions">
                            <Link
                              to={`/links/${link.id}`}
                              className="icon-btn"
                              aria-label={`Analytics for ${link.shortCode}`}
                              title="View analytics"
                            >
                              <BarChart3 size={16} aria-hidden="true" />
                            </Link>
                            <button
                              type="button"
                              className="icon-btn"
                              onClick={() => openEdit(link)}
                              aria-label={`Edit ${link.shortCode}`}
                              title="Edit link"
                            >
                              <Pencil size={15} aria-hidden="true" />
                            </button>
                            <button
                              type="button"
                              className="icon-btn"
                              onClick={() => handleToggle(link)}
                              disabled={link.expired || togglingId === link.id}
                              aria-label={link.active ? `Disable ${link.shortCode}` : `Enable ${link.shortCode}`}
                              title={
                                link.expired
                                  ? 'Expired links: edit the expiry date first'
                                  : link.active
                                    ? 'Disable link'
                                    : 'Enable link'
                              }
                            >
                              {togglingId === link.id ? (
                                <Spinner size={15} />
                              ) : link.active ? (
                                <PowerOff size={15} aria-hidden="true" />
                              ) : (
                                <Power size={15} aria-hidden="true" />
                              )}
                            </button>
                            <button
                              type="button"
                              className="icon-btn danger"
                              onClick={() => setDeletingLink(link)}
                              aria-label={`Delete ${link.shortCode}`}
                              title="Delete link"
                            >
                              <Trash2 size={15} aria-hidden="true" />
                            </button>
                          </div>
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            )}
            <Pagination
              page={data.page}
              totalPages={data.totalPages}
              totalElements={data.totalElements}
              size={data.size}
              onPageChange={setPage}
            />
          </>
        )}
      </section>

      <LinkFormModal
        open={modalOpen}
        link={editingLink}
        onClose={() => setModalOpen(false)}
        onSaved={handleSaved}
      />

      <ConfirmDialog
        open={Boolean(deletingLink)}
        title="Delete this link?"
        message={
          deletingLink
            ? `/${deletingLink.shortCode} will stop redirecting immediately and all of its click analytics will be permanently removed.`
            : ''
        }
        confirmLabel="Delete link"
        busy={deleteBusy}
        onConfirm={confirmDelete}
        onClose={() => setDeletingLink(null)}
      />
    </div>
  );
}

import { useEffect, useState, type FormEvent } from 'react';
import { AlertCircle, CalendarClock, Link2 } from 'lucide-react';
import type { ShortUrl } from '../types';
import { ApiError, apiFetch, errorMessage } from '../lib/api';
import { dateTimeLocalToIso, isoToDateTimeLocal } from '../lib/format';
import { Modal } from './Modal';
import { Spinner } from './Spinner';
import { useToast } from '../context/ToastContext';

interface LinkFormModalProps {
  open: boolean;
  link: ShortUrl | null;
  onClose: () => void;
  onSaved: (link: ShortUrl) => void;
}

interface FieldErrors {
  originalUrl?: string;
  customAlias?: string;
  title?: string;
  expiresAt?: string;
}

const ALIAS_PATTERN = /^[A-Za-z0-9_-]{3,32}$/;

function isHttpUrl(value: string): boolean {
  try {
    const url = new URL(value);
    return (url.protocol === 'http:' || url.protocol === 'https:') && Boolean(url.hostname);
  } catch {
    return false;
  }
}

export function LinkFormModal({ open, link, onClose, onSaved }: LinkFormModalProps) {
  const { showToast } = useToast();
  const isEdit = Boolean(link);
  const [originalUrl, setOriginalUrl] = useState('');
  const [customAlias, setCustomAlias] = useState('');
  const [title, setTitle] = useState('');
  const [expiresAtLocal, setExpiresAtLocal] = useState('');
  const [active, setActive] = useState(true);
  const [errors, setErrors] = useState<FieldErrors>({});
  const [formError, setFormError] = useState<string | null>(null);
  const [submitting, setSubmitting] = useState(false);

  useEffect(() => {
    if (!open) return;
    setOriginalUrl(link?.originalUrl ?? '');
    setCustomAlias(link?.shortCode ?? '');
    setTitle(link?.title ?? '');
    setExpiresAtLocal(isoToDateTimeLocal(link?.expiresAt));
    setActive(link?.active ?? true);
    setErrors({});
    setFormError(null);
  }, [open, link]);

  const validate = (): FieldErrors => {
    const next: FieldErrors = {};
    const url = originalUrl.trim();
    if (!url) {
      next.originalUrl = 'Destination URL is required.';
    } else if (url.length > 2048) {
      next.originalUrl = 'URL must be at most 2048 characters.';
    } else if (!isHttpUrl(url)) {
      next.originalUrl = 'Enter a full http:// or https:// URL.';
    }
    if (!isEdit) {
      const alias = customAlias.trim();
      if (alias && !ALIAS_PATTERN.test(alias)) {
        next.customAlias = 'Use 3–32 letters, numbers, underscores or hyphens.';
      }
    }
    if (title.trim().length > 255) {
      next.title = 'Title must be at most 255 characters.';
    }
    const iso = dateTimeLocalToIso(expiresAtLocal);
    if (expiresAtLocal && (!iso || new Date(iso).getTime() <= Date.now())) {
      next.expiresAt = 'Expiry must be in the future (or leave the field empty).';
    }
    return next;
  };

  const handleSubmit = async (event: FormEvent) => {
    event.preventDefault();
    setFormError(null);
    const validation = validate();
    setErrors(validation);
    if (Object.keys(validation).length > 0) return;

    const expiresAtIso = dateTimeLocalToIso(expiresAtLocal);
    setSubmitting(true);
    try {
      let saved: ShortUrl;
      if (isEdit && link) {
        saved = await apiFetch<ShortUrl>(`/api/urls/${link.id}`, {
          method: 'PUT',
          body: {
            originalUrl: originalUrl.trim(),
            title: title.trim() || null,
            expiresAt: expiresAtIso,
            active,
          },
        });
        showToast('Link updated — redirect cache entry evicted');
      } else {
        const body: Record<string, unknown> = { originalUrl: originalUrl.trim() };
        if (customAlias.trim()) body.customAlias = customAlias.trim();
        if (title.trim()) body.title = title.trim();
        if (expiresAtIso) body.expiresAt = expiresAtIso;
        saved = await apiFetch<ShortUrl>('/api/urls', { method: 'POST', body });
        showToast('Short link created');
      }
      onSaved(saved);
      onClose();
    } catch (error) {
      if (error instanceof ApiError && error.status === 400 && error.details) {
        const next: FieldErrors = {};
        for (const key of ['originalUrl', 'customAlias', 'title', 'expiresAt'] as const) {
          if (error.details[key]) next[key] = error.details[key];
        }
        setErrors(next);
        if (Object.keys(next).length === 0) {
          setFormError(error.message);
        }
      } else if (error instanceof ApiError && error.status === 409) {
        setFormError(error.message);
        if (!isEdit) setErrors({ customAlias: 'That alias is already taken.' });
      } else {
        setFormError(errorMessage(error));
      }
    } finally {
      setSubmitting(false);
    }
  };

  return (
    <Modal
      open={open}
      title={isEdit ? 'Edit link' : 'Create a short link'}
      subtitle={
        isEdit
          ? 'Changes evict the Redis redirect cache entry immediately after commit.'
          : 'Pick a memorable alias, or let LinkPulse generate a random Base62 code.'
      }
      onClose={onClose}
      closeDisabled={submitting}
      footer={
        <>
          <button type="button" className="btn btn-ghost" onClick={onClose} disabled={submitting}>
            Cancel
          </button>
          <button type="submit" form="link-form" className="btn btn-primary" disabled={submitting}>
            {submitting ? <Spinner size={16} /> : <Link2 size={16} aria-hidden="true" />}
            {isEdit ? 'Save changes' : 'Create link'}
          </button>
        </>
      }
    >
      <form id="link-form" className="form-stack" onSubmit={handleSubmit} noValidate>
        {formError && (
          <div className="form-alert" role="alert">
            <AlertCircle size={17} aria-hidden="true" />
            <span>{formError}</span>
          </div>
        )}

        <div className="field">
          <label htmlFor="link-original-url">Destination URL</label>
          <input
            id="link-original-url"
            type="url"
            inputMode="url"
            autoComplete="off"
            placeholder="https://example.com/a/really/long/path"
            value={originalUrl}
            onChange={(event) => setOriginalUrl(event.target.value)}
            className={errors.originalUrl ? 'invalid' : ''}
            aria-invalid={Boolean(errors.originalUrl)}
            aria-describedby={errors.originalUrl ? 'link-original-url-error' : undefined}
            disabled={submitting}
          />
          {errors.originalUrl && (
            <span className="field-error" id="link-original-url-error">
              {errors.originalUrl}
            </span>
          )}
        </div>

        <div className="field">
          <label htmlFor="link-title">
            Title <span className="label-optional">optional</span>
          </label>
          <input
            id="link-title"
            type="text"
            maxLength={255}
            placeholder="Q4 campaign landing page"
            value={title}
            onChange={(event) => setTitle(event.target.value)}
            className={errors.title ? 'invalid' : ''}
            aria-invalid={Boolean(errors.title)}
            disabled={submitting}
          />
          {errors.title && <span className="field-error">{errors.title}</span>}
        </div>

        <div className="field">
          <label htmlFor="link-alias">
            Custom alias {!isEdit && <span className="label-optional">optional</span>}
          </label>
          <div className="input-prefix-wrap">
            <span className="input-prefix" aria-hidden="true">
              /
            </span>
            <input
              id="link-alias"
              type="text"
              autoComplete="off"
              autoCapitalize="none"
              spellCheck={false}
              placeholder="launch-2026"
              value={customAlias}
              onChange={(event) => setCustomAlias(event.target.value)}
              className={errors.customAlias ? 'invalid' : ''}
              aria-invalid={Boolean(errors.customAlias)}
              disabled={submitting || isEdit}
              readOnly={isEdit}
            />
          </div>
          {errors.customAlias ? (
            <span className="field-error">{errors.customAlias}</span>
          ) : (
            <span className="field-hint">
              {isEdit
                ? 'Short codes are permanent so links you already shared keep working.'
                : '3–32 letters, digits, _ or -. Leave blank for a random code.'}
            </span>
          )}
        </div>

        <div className="field">
          <label htmlFor="link-expiry">
            Expires at <span className="label-optional">optional</span>
          </label>
          <div className="input-icon-wrap">
            <CalendarClock size={16} aria-hidden="true" />
            <input
              id="link-expiry"
              type="datetime-local"
              value={expiresAtLocal}
              onChange={(event) => setExpiresAtLocal(event.target.value)}
              className={errors.expiresAt ? 'invalid' : ''}
              aria-invalid={Boolean(errors.expiresAt)}
              disabled={submitting}
            />
          </div>
          {errors.expiresAt ? (
            <span className="field-error">{errors.expiresAt}</span>
          ) : (
            <span className="field-hint">Leave empty to keep the link active forever. Shown in your local time.</span>
          )}
        </div>

        {isEdit && (
          <label className="toggle-row">
            <input
              type="checkbox"
              checked={active}
              onChange={(event) => setActive(event.target.checked)}
              disabled={submitting}
            />
            <span className="toggle-track" aria-hidden="true">
              <span className="toggle-thumb" />
            </span>
            <span className="toggle-text">
              <strong>Link enabled</strong>
              <small>Disabled links answer 410 Gone until re-enabled.</small>
            </span>
          </label>
        )}
      </form>
    </Modal>
  );
}

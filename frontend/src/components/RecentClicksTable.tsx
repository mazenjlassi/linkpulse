import { Globe, History } from 'lucide-react';
import type { RecentClick } from '../types';
import { formatDateTime, formatRelative, prettyEnum } from '../lib/format';

interface RecentClicksTableProps {
  clicks: RecentClick[];
  showCode?: boolean;
}

export function RecentClicksTable({ clicks, showCode = false }: RecentClicksTableProps) {
  if (clicks.length === 0) {
    return (
      <div className="recent-empty">
        <History size={20} aria-hidden="true" />
        <div>
          <strong>No clicks yet</strong>
          <p>Open a short link in a browser and visits will show up here within seconds.</p>
        </div>
      </div>
    );
  }

  return (
    <div className="table-wrap">
      <table className="data-table clicks-table">
        <thead>
          <tr>
            <th>When</th>
            {showCode && <th>Link</th>}
            <th>Referrer</th>
            <th>Device</th>
            <th>Browser</th>
            <th>OS</th>
          </tr>
        </thead>
        <tbody>
          {clicks.map((click, index) => (
            <tr key={`${click.clickedAt}-${index}`}>
              <td>
                <span className="cell-strong" title={formatDateTime(click.clickedAt)}>
                  {formatRelative(click.clickedAt)}
                </span>
              </td>
              {showCode && (
                <td>
                  <code className="code-chip">/{click.shortCode}</code>
                </td>
              )}
              <td>
                <span className="referrer-cell">
                  <Globe size={13} aria-hidden="true" />
                  {click.referrer ?? 'direct'}
                </span>
              </td>
              <td>
                <span className={`pill pill-device-${click.deviceType.toLowerCase()}`}>
                  {prettyEnum(click.deviceType)}
                </span>
              </td>
              <td>{prettyEnum(click.browser)}</td>
              <td>{prettyEnum(click.operatingSystem)}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}

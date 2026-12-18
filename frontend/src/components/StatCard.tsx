import type { LucideIcon } from 'lucide-react';
import { Skeleton } from './Spinner';

interface StatCardProps {
  label: string;
  value: string;
  hint?: string;
  icon: LucideIcon;
  accent?: 'violet' | 'cyan' | 'green' | 'amber' | 'rose';
  loading?: boolean;
}

export function StatCard({ label, value, hint, icon: Icon, accent = 'violet', loading = false }: StatCardProps) {
  return (
    <div className={`stat-card accent-${accent}`}>
      <div className="stat-top">
        <span className="stat-label">{label}</span>
        <span className="stat-icon" aria-hidden="true">
          <Icon size={18} />
        </span>
      </div>
      {loading ? (
        <Skeleton width="55%" height={30} radius={8} />
      ) : (
        <span className="stat-value">{value}</span>
      )}
      <span className="stat-hint">{hint ?? '\u00A0'}</span>
    </div>
  );
}

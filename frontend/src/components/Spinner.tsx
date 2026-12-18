import { Loader2 } from 'lucide-react';

export function Spinner({ size = 18, label }: { size?: number; label?: string }) {
  return (
    <span className="spinner-wrap" role={label ? 'status' : undefined} aria-label={label}>
      <Loader2 className="spin" size={size} aria-hidden="true" />
      {label && <span>{label}</span>}
    </span>
  );
}

export function PageLoader({ label = 'Loading workspace…' }: { label?: string }) {
  return (
    <div className="page-loader">
      <Spinner size={26} />
      <span>{label}</span>
    </div>
  );
}

export function Skeleton({ width, height = 16, radius = 8 }: { width?: string | number; height?: number; radius?: number }) {
  return <span className="skeleton" style={{ width: width ?? '100%', height, borderRadius: radius }} aria-hidden="true" />;
}

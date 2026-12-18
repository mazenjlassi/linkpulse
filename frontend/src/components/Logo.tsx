import { Link2 } from 'lucide-react';

export function Logo({ compact = false }: { compact?: boolean }) {
  return (
    <span className="logo">
      <span className="logo-mark" aria-hidden="true">
        <Link2 size={19} strokeWidth={2.6} />
      </span>
      {!compact && (
        <span className="logo-word">
          Link<span>Pulse</span>
        </span>
      )}
    </span>
  );
}

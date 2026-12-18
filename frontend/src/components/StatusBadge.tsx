interface StatusBadgeProps {
  active: boolean;
  expired?: boolean;
  activeLabel?: string;
  inactiveLabel?: string;
}

export function StatusBadge({
  active,
  expired = false,
  activeLabel = 'Active',
  inactiveLabel = 'Disabled',
}: StatusBadgeProps) {
  if (expired) {
    return (
      <span className="badge badge-amber">
        <span className="badge-dot" aria-hidden="true" />
        Expired
      </span>
    );
  }
  if (active) {
    return (
      <span className="badge badge-green">
        <span className="badge-dot" aria-hidden="true" />
        {activeLabel}
      </span>
    );
  }
  return (
    <span className="badge badge-gray">
      <span className="badge-dot" aria-hidden="true" />
      {inactiveLabel}
    </span>
  );
}

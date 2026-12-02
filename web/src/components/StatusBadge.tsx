import { statusLabel } from '../utils';

export function StatusBadge({ status }: { status: string }) {
  return (
    <span className={`badge st-${status}`}>
      <i className="dot" />
      {statusLabel(status)}
    </span>
  );
}
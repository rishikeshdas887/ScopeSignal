import type { RequirementStatus } from '../api/types';

const LABELS: Record<RequirementStatus, { symbol: string; label: string }> = {
  CONFIRMED: { symbol: '✓', label: 'Confirmed' },
  UNCLEAR: { symbol: '?', label: 'Unclear' },
  MISSING: { symbol: '○', label: 'Missing' },
};

export default function StatusBadge({ status }: { status: RequirementStatus }) {
  const meta = LABELS[status];
  return (
    <span className={`badge badge-${status.toLowerCase()}`}>
      <span aria-hidden="true" className="badge-symbol">
        {meta.symbol}
      </span>
      {meta.label}
    </span>
  );
}

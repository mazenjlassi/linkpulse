import { ChevronLeft, ChevronRight } from 'lucide-react';

interface PaginationProps {
  page: number;
  totalPages: number;
  totalElements: number;
  size: number;
  onPageChange: (page: number) => void;
}

export function Pagination({ page, totalPages, totalElements, size, onPageChange }: PaginationProps) {
  if (totalElements === 0) return null;
  const start = page * size + 1;
  const end = Math.min(totalElements, (page + 1) * size);
  const pages = Math.max(1, totalPages);
  return (
    <div className="pagination">
      <span className="pagination-info">
        Showing <strong>{start}</strong>–<strong>{end}</strong> of <strong>{totalElements.toLocaleString('en-US')}</strong>
      </span>
      <div className="pagination-controls">
        <button
          type="button"
          className="btn btn-ghost btn-sm"
          onClick={() => onPageChange(page - 1)}
          disabled={page <= 0}
          aria-label="Previous page"
        >
          <ChevronLeft size={16} aria-hidden="true" />
          Prev
        </button>
        <span className="pagination-page">
          Page {page + 1} of {pages}
        </span>
        <button
          type="button"
          className="btn btn-ghost btn-sm"
          onClick={() => onPageChange(page + 1)}
          disabled={page + 1 >= pages}
          aria-label="Next page"
        >
          Next
          <ChevronRight size={16} aria-hidden="true" />
        </button>
      </div>
    </div>
  );
}

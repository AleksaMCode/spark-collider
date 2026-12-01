import { ChevronLeft, ChevronRight } from 'lucide-react'
import { Button } from '@/components/ui/button'

type PagerProps = {
  page: number
  pages: number
  total: number
  /** What is counted, as one and as several. Simulations, unless said otherwise. */
  unit?: [one: string, several: string]
  onPage: (page: number) => void
}

/** Says which page is shown and how many there are, and goes to the one before or after. */
export function Pager({
  page,
  pages,
  total,
  unit: [one, several] = ['simulation', 'simulations'],
  onPage,
}: PagerProps) {
  return (
    <nav aria-label="Pages" className="flex items-center justify-between gap-4 text-sm">
      <p className="text-muted-foreground">
        {total === 1 ? `1 ${one}` : `${new Intl.NumberFormat().format(total)} ${several}`}
      </p>
      <div className="flex items-center gap-2">
        <span className="text-muted-foreground tabular-nums">
          Page {page} of {Math.max(pages, 1)}
        </span>
        <Button
          variant="outline"
          size="icon-sm"
          aria-label="Previous page"
          disabled={page <= 1}
          onClick={() => onPage(page - 1)}
        >
          <ChevronLeft />
        </Button>
        <Button
          variant="outline"
          size="icon-sm"
          aria-label="Next page"
          disabled={page >= pages}
          onClick={() => onPage(page + 1)}
        >
          <ChevronRight />
        </Button>
      </div>
    </nav>
  )
}

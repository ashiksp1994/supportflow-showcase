import { cn } from '@/lib/utils'

// Monochrome pill with one small coloured dot: the theme stays calm, the meaning stays readable.
const dots: Record<string, string> = {
  NEW: 'bg-sky-500', OPEN: 'bg-amber-500', PENDING: 'bg-violet-500', RESOLVED: 'bg-emerald-500', CLOSED: 'bg-zinc-400',
  URGENT: 'bg-red-500', HIGH: 'bg-orange-500', NORMAL: 'bg-zinc-400', LOW: 'bg-zinc-300',
}

/** A ticket status or priority. */
export function StatusBadge({ value }: { value: string }) {
  return (
    <span className="inline-flex items-center gap-1.5 rounded-full bg-secondary px-2.5 py-0.5 text-xs font-medium">
      <span className={cn('size-1.5 rounded-full', dots[value] ?? 'bg-zinc-400')} />
      {value.charAt(0) + value.slice(1).toLowerCase()}
    </span>
  )
}

import { cn } from '@/lib/utils'

/** The SupportFlow mark: a navy disc with "SF", plus the word mark unless `markOnly`. */
export function Logo({ markOnly = false, className }: { markOnly?: boolean; className?: string }) {
  return (
    <span className={cn('inline-flex items-center gap-2 text-sm font-medium tracking-tight', className)}>
      <span className="grid size-8 place-items-center rounded-full bg-primary text-xs font-bold text-primary-foreground">SF</span>
      {!markOnly && <span>SupportFlow</span>}
    </span>
  )
}

import type { TimerView } from '@/api/supportflow'
import { formatDuration, liveState, type LiveState } from '@/lib/sla'
import { cn } from '@/lib/utils'

const styles: Record<LiveState, { dot: string; text: string }> = {
  ON_TRACK: { dot: 'bg-zinc-400', text: '' },
  AT_RISK: { dot: 'bg-amber-500', text: 'text-amber-700' },
  BREACHED: { dot: 'bg-red-500', text: 'text-red-700' },
  PAUSED: { dot: 'bg-violet-400', text: 'text-muted-foreground' },
  MET: { dot: 'bg-emerald-500', text: 'text-muted-foreground' },
  MET_LATE: { dot: 'bg-orange-400', text: 'text-muted-foreground' },
}

/** SL-2: "2h 15m left", "Overdue 40m", "Paused"… for one timer. */
export function SlaChip({ timer, now }: { timer: TimerView; now: number }) {
  const state = liveState(timer, now)
  const left = Date.parse(timer.dueAt) - now
  const text = {
    ON_TRACK: `${formatDuration(left)} left`,
    AT_RISK: `${formatDuration(left)} left`,
    BREACHED: `Overdue ${formatDuration(left)}`,
    PAUSED: 'Paused',
    MET: 'Met',
    MET_LATE: 'Met late',
  }[state]
  return (
    <span className={cn('inline-flex items-center gap-1.5 whitespace-nowrap text-xs font-medium', styles[state].text)}>
      <span className={cn('size-1.5 rounded-full', styles[state].dot, state === 'BREACHED' && 'animate-pulse')} />
      {text}
    </span>
  )
}

import { useEffect, useState } from 'react'
import type { TimerView } from '@/api/supportflow'

/**
 * The current time, refreshed every `everyMs`. Components that show countdowns call this, and React redraws them
 * when it changes. (A custom hook: a function starting with "use" that combines other hooks.)
 */
export function useNow(everyMs = 30_000): number {
  const [now, setNow] = useState(() => Date.now())
  useEffect(() => {
    const timer = setInterval(() => setNow(Date.now()), everyMs)
    return () => clearInterval(timer)
  }, [everyMs])
  return now
}

export type LiveState = TimerView['state']

/** The server's state, moved on by the clock: a running timer can become at-risk or breached while you watch. */
export function liveState(timer: TimerView, now: number): LiveState {
  if (timer.state !== 'ON_TRACK' && timer.state !== 'AT_RISK') return timer.state
  const due = Date.parse(timer.dueAt)
  if (now >= due) return 'BREACHED'
  return now >= due - timer.targetMinutes * 60_000 * 0.2 ? 'AT_RISK' : 'ON_TRACK'
}

/** The timer that matters most for a ticket: the running one due soonest, else the latest one. */
export function mostUrgent(timers: TimerView[]): TimerView | undefined {
  const running = timers.filter((t) => !t.metAt)
  const pool = running.length > 0 ? running : timers
  return [...pool].sort((a, b) => Date.parse(a.dueAt) - Date.parse(b.dueAt))[0]
}

/** 135 minutes → "2h 15m"; under a minute → "<1m". */
export function formatDuration(ms: number): string {
  const minutes = Math.max(0, Math.round(Math.abs(ms) / 60_000))
  const d = Math.floor(minutes / 1440), h = Math.floor((minutes % 1440) / 60), m = minutes % 60
  if (d > 0) return `${d}d ${h}h`
  if (h > 0) return `${h}h ${m}m`
  return minutes < 1 ? '<1m' : `${m}m`
}

export const kindLabel = (kind: TimerView['kind']) => (kind === 'FIRST_RESPONSE' ? 'First response' : 'Resolution')

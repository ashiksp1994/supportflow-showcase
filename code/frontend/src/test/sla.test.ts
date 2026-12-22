import { describe, expect, it } from 'vitest'
import type { TimerView } from '@/api/supportflow'
import { formatDuration, liveState, mostUrgent } from '@/lib/sla'

const NOW = Date.parse('2026-12-08T12:00:00Z')
const timer = (over: Partial<TimerView>): TimerView => ({
  ticketId: 't1', kind: 'RESOLUTION', state: 'ON_TRACK', targetMinutes: 100, dueAt: '2026-12-08T13:00:00Z',
  tier: 'STANDARD', businessHours: false, ...over,
})

describe('sla helpers', () => {
  it('moves a running clock on with time: on track → at risk (last 20%) → breached', () => {
    expect(liveState(timer({ dueAt: '2026-12-08T13:00:00Z' }), NOW)).toBe('ON_TRACK')   // 60 of 100 min left
    expect(liveState(timer({ dueAt: '2026-12-08T12:10:00Z' }), NOW)).toBe('AT_RISK')    // 10 min left
    expect(liveState(timer({ dueAt: '2026-12-08T11:59:00Z' }), NOW)).toBe('BREACHED')
  })

  it('never moves a paused or met clock', () => {
    expect(liveState(timer({ state: 'PAUSED', dueAt: '2026-12-08T11:00:00Z' }), NOW)).toBe('PAUSED')
    expect(liveState(timer({ state: 'MET', dueAt: '2026-12-08T11:00:00Z' }), NOW)).toBe('MET')
  })

  it('picks the running clock that is due soonest', () => {
    const first = timer({ kind: 'FIRST_RESPONSE', dueAt: '2026-12-08T12:30:00Z', metAt: '2026-12-08T11:00:00Z' })
    const resolution = timer({ kind: 'RESOLUTION', dueAt: '2026-12-08T15:00:00Z' })
    expect(mostUrgent([first, resolution])?.kind).toBe('RESOLUTION')
  })

  it('formats durations', () => {
    expect(formatDuration(135 * 60_000)).toBe('2h 15m')
    expect(formatDuration(-40 * 60_000)).toBe('40m')
    expect(formatDuration(26 * 3_600_000)).toBe('1d 2h')
    expect(formatDuration(20_000)).toBe('<1m')
  })
})

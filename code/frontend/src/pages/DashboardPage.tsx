import { motion } from 'motion/react'
import { useDashboard, type Count } from '@/api/supportflow'
import { StatusBadge } from '@/components/StatusBadge'
import { Card, CardContent, CardHeader, CardTitle } from '@/components/ui/card'

const OPEN = ['NEW', 'OPEN', 'PENDING']
const sum = (counts: Count[], keys?: string[]) => counts.filter((c) => !keys || keys.includes(c.key)).reduce((n, c) => n + c.count, 0)
const percent = (v?: number) => (v == null ? '–' : `${Math.round(v)}%`)

function minutes(m?: number) {
  if (m == null) return '–'
  if (m < 60) return `${Math.round(m)} min`
  if (m < 48 * 60) return `${(m / 60).toFixed(1)} h`
  return `${(m / 1440).toFixed(1)} days`
}

/** RP-1: the supervisor's view of the help desk. Fed by events, so it trails changes by a moment. */
export function DashboardPage() {
  const report = useDashboard({ query: { refetchInterval: 30_000 } })
  const d = report.data

  return (
    <div className="grid gap-6">
      <div>
        <h1 className="text-4xl font-medium tracking-tight">Dashboard</h1>
        <p className="mt-1 text-sm text-muted-foreground">Updates every 30 seconds. Days are UTC.</p>
      </div>
      {report.isPending && <p>Loading…</p>}
      {report.isError && <p className="text-destructive">{report.error.message}</p>}
      {d && (
        <>
          <div className="grid gap-4 sm:grid-cols-2 lg:grid-cols-4">
            <Tile label="Open tickets" value={String(sum(d.byStatus, OPEN))} hint={`${sum(d.byStatus, ['NEW'])} not answered yet`} />
            <Tile label="SLA met, last 7 days" value={percent(d.sla[0]?.percent)}
                  hint={`${d.sla[0]?.met ?? 0} met · ${d.sla[0]?.breached ?? 0} breached · 30 days ${percent(d.sla[1]?.percent)}`} />
            <Tile label="First response, average" value={minutes(d.avgFirstResponseMinutes)} hint="tickets opened in the last 30 days" />
            <Tile label="Satisfaction (CSAT)" value={d.csat30Days.average == null ? '–' : `${d.csat30Days.average.toFixed(1)} / 5`}
                  hint={`${d.csat30Days.responses} ratings in 30 days`} />
          </div>

          <Card>
            <CardHeader><CardTitle className="text-sm">Opened and resolved, last 14 days</CardTitle></CardHeader>
            <CardContent>
              <DayChart days={d.last14Days} />
            </CardContent>
          </Card>

          <div className="grid items-start gap-6 lg:grid-cols-[1fr_19rem]">
            <Card>
              <CardHeader><CardTitle className="text-sm">Workload per agent</CardTitle></CardHeader>
              <CardContent>
                {d.workload.length === 0 ? <p className="text-sm text-muted-foreground">No assigned tickets yet.</p> : (
                  <table className="w-full text-sm">
                    <thead className="text-left text-xs text-muted-foreground">
                      <tr><th className="py-2">Agent</th><th>Open</th><th className="w-1/2" /><th className="text-right">Resolved, 7 days</th></tr>
                    </thead>
                    <tbody>
                      {d.workload.map((a) => (
                        <tr key={a.agentId} className="border-t">
                          <td className="py-2.5">{a.name}</td>
                          <td>{a.open}</td>
                          <td><Bar share={a.open / Math.max(1, ...d.workload.map((w) => w.open))} /></td>
                          <td className="text-right">{a.resolvedLast7Days}</td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                )}
              </CardContent>
            </Card>
            <Card>
              <CardHeader><CardTitle className="text-sm">Tickets by status</CardTitle></CardHeader>
              <CardContent className="grid gap-2 text-sm">
                {['NEW', 'OPEN', 'PENDING', 'RESOLVED', 'CLOSED'].map((s) => (
                  <div key={s} className="flex items-center justify-between"><StatusBadge value={s} /><span>{sum(d.byStatus, [s])}</span></div>
                ))}
                <p className="mt-3 text-xs text-muted-foreground">Open, by priority</p>
                {['URGENT', 'HIGH', 'NORMAL', 'LOW'].map((p) => (
                  <div key={p} className="flex items-center justify-between"><StatusBadge value={p} /><span>{sum(d.openByPriority, [p])}</span></div>
                ))}
              </CardContent>
            </Card>
          </div>
        </>
      )}
    </div>
  )
}

function Tile({ label, value, hint }: { label: string; value: string; hint: string }) {
  return (
    <Card>
      <CardContent className="grid gap-1 pt-2">
        <p className="text-xs text-muted-foreground">{label}</p>
        <p className="text-3xl font-medium tracking-tight">{value}</p>
        <p className="text-xs text-muted-foreground">{hint}</p>
      </CardContent>
    </Card>
  )
}

function Bar({ share }: { share: number }) {
  return (
    <div className="h-1.5 overflow-hidden rounded-full bg-secondary">
      <motion.div className="h-full bg-primary" initial={{ width: 0 }} animate={{ width: `${share * 100}%` }} transition={{ duration: 0.6 }} />
    </div>
  )
}

/** Two bars per day, plain CSS: no chart library for one small chart. */
function DayChart({ days }: { days: { day: string; opened: number; resolved: number }[] }) {
  const max = Math.max(1, ...days.flatMap((d) => [d.opened, d.resolved]))
  const label = (day: string) => new Date(day + 'T00:00:00Z').toLocaleDateString('en', { day: 'numeric', month: 'short', timeZone: 'UTC' })
  return (
    <div className="grid gap-3">
      <div className="flex h-40 items-end gap-2" role="img"
           aria-label={days.map((d) => `${label(d.day)}: ${d.opened} opened, ${d.resolved} resolved`).join('; ')}>
        {days.map((d) => (
          <div key={d.day} className="flex h-full flex-1 items-end justify-center gap-0.5" title={`${label(d.day)}: ${d.opened} opened, ${d.resolved} resolved`}>
            <motion.div className="w-1/3 rounded-t bg-primary" initial={{ height: 0 }} animate={{ height: `${(d.opened / max) * 100}%` }} />
            <motion.div className="w-1/3 rounded-t bg-emerald-500" initial={{ height: 0 }} animate={{ height: `${(d.resolved / max) * 100}%` }} />
          </div>
        ))}
      </div>
      <div className="flex gap-2 text-[10px] text-muted-foreground">
        {days.map((d, i) => <span key={d.day} className="flex-1 text-center">{i % 2 === 1 ? label(d.day) : ''}</span>)}
      </div>
      <div className="flex gap-4 text-xs text-muted-foreground">
        <span className="flex items-center gap-1.5"><span className="size-2 rounded-sm bg-primary" /> Opened</span>
        <span className="flex items-center gap-1.5"><span className="size-2 rounded-sm bg-emerald-500" /> Resolved</span>
      </div>
    </div>
  )
}

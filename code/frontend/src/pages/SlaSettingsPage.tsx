import { useEffect, useState } from 'react'
import { useForm } from 'react-hook-form'
import { zodResolver } from '@hookform/resolvers/zod'
import { z } from 'zod'
import { useQueryClient } from '@tanstack/react-query'
import {
  getGetSlaScheduleQueryKey, getListSlaPoliciesQueryKey, useGetSlaSchedule, useListSlaPolicies, useUpdateSlaPolicies,
  useUpdateSlaSchedule, type PolicyView, type ScheduleUpdate, type ScheduleView,
} from '@/api/supportflow'
import { useSession } from '@/lib/auth'
import { FormError } from '@/components/FormError'
import { StatusBadge } from '@/components/StatusBadge'
import { Button } from '@/components/ui/button'
import { Card, CardContent } from '@/components/ui/card'
import { Input } from '@/components/ui/input'

// Hours in the form, minutes in the API. z.coerce turns the input's text into a number before checking it.
const hours = z.coerce.number<string>().min(0.25, 'At least 15 minutes').max(8760, 'At most a year')
const schema = z.object({
  rows: z.array(z.object({ tier: z.string(), priority: z.string(), firstResponse: hours, resolution: hours, businessHours: z.boolean() })),
})
type Values = z.input<typeof schema>
type Parsed = z.output<typeof schema>

const hoursText = (minutes: number) => String(Math.round((minutes / 60) * 100) / 100) // 90 → "1.5"
const TIER_LABEL = { ENTERPRISE: 'Enterprise', BUSINESS: 'Business', STANDARD: 'Standard' } as const
const DAYS = ['MONDAY', 'TUESDAY', 'WEDNESDAY', 'THURSDAY', 'FRIDAY', 'SATURDAY', 'SUNDAY'] as const

const toForm = (policies: PolicyView[]): Values => ({
  rows: policies.map((p) => ({
    tier: p.tier, priority: p.priority, firstResponse: hoursText(p.firstResponseMinutes),
    resolution: hoursText(p.resolutionMinutes), businessHours: p.businessHours,
  })),
})

/** SL-1: deadlines per client tier and priority. SL-5: which of them count only opening hours, and what those are. */
export function SlaSettingsPage() {
  const canEdit = useSession()?.user.role === 'TENANT_ADMIN'
  return (
    <div className="grid gap-6">
      <div>
        <h1 className="text-4xl font-medium tracking-tight">SLA targets</h1>
        <p className="mt-1 text-sm text-muted-foreground">
          How fast your team promises to answer and to resolve, per client plan and priority. A ticket keeps the plan its
          client had when it was opened. Clocks pause while a ticket waits on the customer.
        </p>
      </div>
      <PolicyGrid canEdit={canEdit} />
      <ScheduleCard canEdit={canEdit} />
    </div>
  )
}

function PolicyGrid({ canEdit }: { canEdit: boolean }) {
  const queryClient = useQueryClient()
  const policies = useListSlaPolicies()
  const [saved, setSaved] = useState(false)
  const { register, handleSubmit, reset, formState: { errors, isDirty } } = useForm<Values, unknown, Parsed>({ resolver: zodResolver(schema) })
  const update = useUpdateSlaPolicies({
    mutation: {
      onSuccess: (fresh) => {
        queryClient.setQueryData(getListSlaPoliciesQueryKey(), fresh)
        reset(toForm(fresh)) // the saved values become the new "clean" state
        setSaved(true)
      },
    },
  })

  // When the policies arrive (or change), load them into the form.
  useEffect(() => {
    if (policies.data) reset(toForm(policies.data))
  }, [policies.data, reset])

  const save = (form: Parsed) => {
    setSaved(false)
    update.mutate({
      data: form.rows.map((r) => ({
        tier: r.tier as PolicyView['tier'],
        priority: r.priority as PolicyView['priority'],
        firstResponseMinutes: Math.round(r.firstResponse * 60),
        resolutionMinutes: Math.round(r.resolution * 60),
        businessHours: r.businessHours,
      })),
    })
  }

  return (
    <Card>
      <CardContent className="pt-2">
        {policies.isPending && <p>Loading…</p>}
        {policies.isError && <p className="text-destructive">{policies.error.message}</p>}
        {policies.data && (
          <form onSubmit={handleSubmit(save)} noValidate className="grid gap-4">
            <table className="w-full text-sm">
              <thead className="text-left text-xs text-muted-foreground">
                <tr>
                  <th className="py-2">Plan</th><th>Priority</th><th>First response (hours)</th><th>Resolution (hours)</th>
                  <th className="pl-4">Opening hours only</th>
                </tr>
              </thead>
              <tbody>
                {policies.data.map((p, i) => {
                  const name = `${TIER_LABEL[p.tier]} ${p.priority}`
                  // A new plan starts a new group: a thicker line and the plan's name, only on its first row.
                  const first = i === 0 || policies.data[i - 1].tier !== p.tier
                  return (
                    <tr key={`${p.tier}-${p.priority}`} className={`align-top ${first ? 'border-t-2' : 'border-t'}`}>
                      <td className="py-3 font-medium">{first && TIER_LABEL[p.tier]}</td>
                      <td className="py-3"><StatusBadge value={p.priority} /></td>
                      <td className="py-2 pr-4">
                        <Input type="number" step="0.25" disabled={!canEdit} aria-label={`${name} first response hours`}
                               {...register(`rows.${i}.firstResponse`)} />
                        <p className="mt-1 text-xs text-destructive">{errors.rows?.[i]?.firstResponse?.message}</p>
                      </td>
                      <td className="py-2">
                        <Input type="number" step="0.25" disabled={!canEdit} aria-label={`${name} resolution hours`}
                               {...register(`rows.${i}.resolution`)} />
                        <p className="mt-1 text-xs text-destructive">{errors.rows?.[i]?.resolution?.message}</p>
                      </td>
                      <td className="py-4 pl-4">
                        <input type="checkbox" className="size-4" disabled={!canEdit} aria-label={`${name} opening hours only`}
                               {...register(`rows.${i}.businessHours`)} />
                      </td>
                    </tr>
                  )
                })}
              </tbody>
            </table>
            {canEdit ? (
              <div className="flex items-center gap-3">
                <Button type="submit" className="h-10 rounded-full px-5" disabled={!isDirty || update.isPending}>Save targets</Button>
                {saved && !isDirty && <span className="text-xs text-muted-foreground">Saved. New tickets use these targets.</span>}
              </div>
            ) : (
              <p className="text-xs text-muted-foreground">Only admins can change targets.</p>
            )}
            <FormError error={update.error} />
          </form>
        )}
      </CardContent>
    </Card>
  )
}

/**
 * The opening hours that "Opening hours only" targets count. A plain form read with FormData on submit: the browser
 * keeps the inputs' state, so no form library is needed for five fields.
 */
function ScheduleCard({ canEdit }: { canEdit: boolean }) {
  const queryClient = useQueryClient()
  const schedule = useGetSlaSchedule()
  const [saved, setSaved] = useState(false)
  const update = useUpdateSlaSchedule({
    mutation: {
      onSuccess: (fresh) => {
        queryClient.setQueryData(getGetSlaScheduleQueryKey(), fresh)
        setSaved(true)
      },
    },
  })

  const save = (event: React.FormEvent<HTMLFormElement>) => {
    event.preventDefault()
    const form = new FormData(event.currentTarget)
    setSaved(false)
    update.mutate({
      data: {
        timeZone: String(form.get('timeZone')),
        days: form.getAll('days') as ScheduleUpdate['days'],
        start: String(form.get('start')),
        end: String(form.get('end')),
      },
    })
  }

  return (
    <Card>
      <CardContent className="grid gap-4 pt-2">
        <div>
          <h2 className="text-lg font-medium">Opening hours</h2>
          <p className="text-sm text-muted-foreground">
            Targets marked "opening hours only" count just this time. Public holidays aren't skipped yet.
          </p>
        </div>
        {schedule.isError && <p className="text-destructive">{schedule.error.message}</p>}
        {schedule.data && <ScheduleForm key={JSON.stringify(schedule.data)} value={schedule.data} canEdit={canEdit} onSubmit={save} />}
        {saved && <span className="text-xs text-muted-foreground">Saved. Clocks started from now on use these hours.</span>}
        <FormError error={update.error} />
      </CardContent>
    </Card>
  )
}

// key={...} above remounts this form when fresh data arrives, so the inputs' defaultValue is read again.
function ScheduleForm({ value, canEdit, onSubmit }: {
  value: ScheduleView, canEdit: boolean, onSubmit: (e: React.FormEvent<HTMLFormElement>) => void
}) {
  return (
    <form onSubmit={onSubmit} className="grid gap-4 sm:grid-cols-[1fr_auto_auto]">
      <fieldset disabled={!canEdit} className="contents">
        <div className="grid gap-1.5">
          <label htmlFor="sla-zone" className="text-sm font-medium">Time zone</label>
          <select id="sla-zone" name="timeZone" defaultValue={value.timeZone} className="h-10 rounded-xl bg-secondary px-3 text-sm">
            {Intl.supportedValuesOf('timeZone').concat('UTC').map((zone) => <option key={zone}>{zone}</option>)}
          </select>
        </div>
        <div className="grid gap-1.5">
          <label htmlFor="sla-start" className="text-sm font-medium">Opens</label>
          <Input id="sla-start" name="start" type="time" required defaultValue={value.start.slice(0, 5)} />
        </div>
        <div className="grid gap-1.5">
          <label htmlFor="sla-end" className="text-sm font-medium">Closes</label>
          <Input id="sla-end" name="end" type="time" required defaultValue={value.end.slice(0, 5)} />
        </div>
        <div className="flex flex-wrap gap-3 sm:col-span-3" role="group" aria-label="Working days">
          {DAYS.map((day) => (
            <label key={day} className="flex items-center gap-1.5 text-sm">
              <input type="checkbox" name="days" value={day} className="size-4" defaultChecked={value.days.includes(day)} />
              {day.charAt(0) + day.slice(1, 3).toLowerCase()}
            </label>
          ))}
        </div>
        {canEdit && (
          <div className="sm:col-span-3">
            <Button type="submit" className="h-10 rounded-full px-5">Save opening hours</Button>
          </div>
        )}
      </fieldset>
    </form>
  )
}

import { useEffect, useState } from 'react'
import { useForm } from 'react-hook-form'
import { zodResolver } from '@hookform/resolvers/zod'
import { z } from 'zod'
import { useQueryClient } from '@tanstack/react-query'
import { getListSlaPoliciesQueryKey, useListSlaPolicies, useUpdateSlaPolicies, type PolicyView } from '@/api/supportflow'
import { useSession } from '@/lib/auth'
import { FormError } from '@/components/FormError'
import { StatusBadge } from '@/components/StatusBadge'
import { Button } from '@/components/ui/button'
import { Card, CardContent } from '@/components/ui/card'
import { Input } from '@/components/ui/input'

// Hours in the form, minutes in the API. z.coerce turns the input's text into a number before checking it.
const hours = z.coerce.number<string>().min(0.25, 'At least 15 minutes').max(8760, 'At most a year')
const schema = z.object({ rows: z.array(z.object({ priority: z.string(), firstResponse: hours, resolution: hours })) })
type Values = z.input<typeof schema>
type Parsed = z.output<typeof schema>

const hoursText = (minutes: number) => String(Math.round((minutes / 60) * 100) / 100) // 90 → "1.5"

const toForm = (policies: PolicyView[]): Values => ({
  rows: policies.map((p) => ({
    priority: p.priority, firstResponse: hoursText(p.firstResponseMinutes), resolution: hoursText(p.resolutionMinutes),
  })),
})

/** SL-1: deadlines per priority. */
export function SlaSettingsPage() {
  const canEdit = useSession()?.user.role === 'TENANT_ADMIN'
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
        priority: r.priority as PolicyView['priority'],
        firstResponseMinutes: Math.round(r.firstResponse * 60),
        resolutionMinutes: Math.round(r.resolution * 60),
      })),
    })
  }

  return (
    <div className="grid gap-6">
      <div>
        <h1 className="text-4xl font-medium tracking-tight">SLA targets</h1>
        <p className="mt-1 text-sm text-muted-foreground">
          How fast your team promises to answer and to resolve, per priority. Clocks run 24/7 and pause while a ticket waits on the customer.
        </p>
      </div>
      <Card>
        <CardContent className="pt-2">
          {policies.isPending && <p>Loading…</p>}
          {policies.isError && <p className="text-destructive">{policies.error.message}</p>}
          {policies.data && (
            <form onSubmit={handleSubmit(save)} noValidate className="grid gap-4">
              <table className="w-full text-sm">
                <thead className="text-left text-xs text-muted-foreground">
                  <tr><th className="py-2">Priority</th><th>First response (hours)</th><th>Resolution (hours)</th></tr>
                </thead>
                <tbody>
                  {policies.data.map((p, i) => (
                    <tr key={p.priority} className="border-t align-top">
                      <td className="py-3"><StatusBadge value={p.priority} /></td>
                      <td className="py-2 pr-4">
                        <Input type="number" step="0.25" disabled={!canEdit} aria-label={`${p.priority} first response hours`}
                               {...register(`rows.${i}.firstResponse`)} />
                        <p className="mt-1 text-xs text-destructive">{errors.rows?.[i]?.firstResponse?.message}</p>
                      </td>
                      <td className="py-2">
                        <Input type="number" step="0.25" disabled={!canEdit} aria-label={`${p.priority} resolution hours`}
                               {...register(`rows.${i}.resolution`)} />
                        <p className="mt-1 text-xs text-destructive">{errors.rows?.[i]?.resolution?.message}</p>
                      </td>
                    </tr>
                  ))}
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
    </div>
  )
}

import { useState } from 'react'
import { useForm } from 'react-hook-form'
import { zodResolver } from '@hookform/resolvers/zod'
import { z } from 'zod'
import { Link, useNavigate } from '@tanstack/react-router'
import { useCreateTicket, useListSlaTimers, useListTickets, type ListTicketsParams, type ListTicketsStatus } from '@/api/supportflow'
import { SlaChip } from '@/components/SlaChip'
import { mostUrgent, useNow } from '@/lib/sla'
import { useSession } from '@/lib/auth'
import { FormField } from '@/components/FormField'
import { FormError } from '@/components/FormError'
import { StatusBadge } from '@/components/StatusBadge'
import { Segmented } from '@/components/Segmented'
import { timeAgo } from '@/lib/time'
import { Button } from '@/components/ui/button'
import { Card, CardContent, CardHeader, CardTitle } from '@/components/ui/card'
import { ArticleSuggestions } from '@/components/ai/ArticleSuggestions'

const STATUSES = ['NEW', 'OPEN', 'PENDING', 'RESOLVED', 'CLOSED'] as const

/** Staff: the queue (TK-3). Customers: "my tickets" plus a form to open one (TK-1). Same page, same API. */
export function TicketsPage() {
  const isStaff = useSession()?.user.role !== 'CUSTOMER'
  // Filters live in state; they are part of the query key, so changing one fetches (and caches) that view.
  const [filters, setFilters] = useState<ListTicketsParams>({ page: 0, size: 25 })
  const tickets = useListTickets(filters)
  // SL-2: one request for the clocks of every ticket on this page. `enabled` holds it back until we have ids
  // (a "dependent query"); refetchInterval keeps it fresh while the queue is open.
  const ids = tickets.data?.items.map((t) => t.id) ?? []
  const timers = useListSlaTimers({ ticketIds: ids }, { query: { enabled: isStaff && ids.length > 0, refetchInterval: 60_000 } })
  const now = useNow()
  const set = (change: Partial<ListTicketsParams>) => setFilters((f) => ({ ...f, page: 0, ...change }))

  return (
    <div className="grid gap-6">
      <div>
        <h1 className="text-4xl font-medium tracking-tight">{isStaff ? 'Ticket queue' : 'My tickets'}</h1>
        <p className="mt-1 text-sm text-muted-foreground">
          {isStaff ? 'Everything your customers are waiting on.' : 'Open a ticket and follow every reply here.'}
        </p>
      </div>
      {!isStaff && <NewTicketCard />}
      <Card>
        <CardHeader className="flex flex-row flex-wrap items-center gap-3">
          <Segmented id="status" label="Status" value={filters.status ?? 'ALL'}
                     options={[{ value: 'ALL', label: 'All' }, ...STATUSES.map((st) => ({ value: st, label: st.charAt(0) + st.slice(1).toLowerCase() }))]}
                     onChange={(v) => set({ status: v === 'ALL' ? undefined : (v as ListTicketsStatus) })} />
          {isStaff && (
            <Segmented id="assignee" label="Assignee" value={filters.assignee ?? 'all'}
                       options={[{ value: 'all', label: "Everyone's" }, { value: 'me', label: 'Mine' }, { value: 'unassigned', label: 'Unassigned' }]}
                       onChange={(v) => set({ assignee: v === 'all' ? undefined : v })} />
          )}
        </CardHeader>
        <CardContent>
          {tickets.isPending && <p>Loading…</p>}
          {tickets.isError && <p className="text-destructive">{tickets.error.message}</p>}
          {tickets.data && tickets.data.items.length === 0 && <p className="text-sm text-muted-foreground">No tickets.</p>}
          {tickets.data && tickets.data.items.length > 0 && (
            <>
              <table className="w-full text-sm">
                <thead className="text-left text-xs text-muted-foreground">
                  <tr>
                    <th className="py-2">#</th><th>Subject</th><th>Status</th><th>Priority</th>
                    {isStaff && <><th>SLA</th><th>Customer</th><th>Assignee</th></>}
                    <th>Updated</th>
                  </tr>
                </thead>
                <tbody>
                  {tickets.data.items.map((t) => (
                    <tr key={t.id} className="border-t transition-colors hover:bg-secondary/60">
                      <td className="py-2 text-muted-foreground">{t.number}</td>
                      <td>
                        <Link to="/tickets/$ticketId" params={{ ticketId: t.id }} className="font-medium hover:underline">
                          {t.subject}
                        </Link>
                      </td>
                      <td><StatusBadge value={t.status} /></td>
                      <td><StatusBadge value={t.priority} /></td>
                      {isStaff && (
                        <>
                          <td>{(() => {
                            const timer = mostUrgent(timers.data?.filter((x) => x.ticketId === t.id) ?? [])
                            return timer ? <SlaChip timer={timer} now={now} /> : <span className="text-muted-foreground">—</span>
                          })()}</td>
                          <td>{t.requesterName}</td><td>{t.assigneeName ?? '—'}</td>
                        </>
                      )}
                      <td className="text-muted-foreground" title={new Date(t.updatedAt).toLocaleString()}>{timeAgo(t.updatedAt)}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
              <div className="mt-4 flex items-center justify-end gap-2 text-sm">
                <span className="text-muted-foreground">
                  Page {tickets.data.page + 1} of {tickets.data.totalPages} · {tickets.data.totalItems} tickets
                </span>
                <Button variant="outline" size="sm" disabled={tickets.data.page === 0}
                        onClick={() => setFilters((f) => ({ ...f, page: (f.page ?? 0) - 1 }))}>Previous</Button>
                <Button variant="outline" size="sm" disabled={tickets.data.page + 1 >= tickets.data.totalPages}
                        onClick={() => setFilters((f) => ({ ...f, page: (f.page ?? 0) + 1 }))}>Next</Button>
              </div>
            </>
          )}
        </CardContent>
      </Card>
    </div>
  )
}

const ticketSchema = z.object({
  subject: z.string().trim().min(1, 'Required').max(200),
  description: z.string().trim().min(1, 'Please describe the problem').max(20000),
})
type TicketForm = z.infer<typeof ticketSchema>

function NewTicketCard() {
  const navigate = useNavigate()
  const { register, handleSubmit, watch, formState: { errors } } = useForm<TicketForm>({ resolver: zodResolver(ticketSchema) })
  const [subject, description] = watch(['subject', 'description'])
  const create = useCreateTicket({
    mutation: { onSuccess: (ticket) => navigate({ to: '/tickets/$ticketId', params: { ticketId: ticket.id } }) },
  })

  return (
    <Card>
      <CardHeader><CardTitle>Open a ticket</CardTitle></CardHeader>
      <CardContent>
        <form className="grid gap-4" noValidate onSubmit={handleSubmit((form) => create.mutate({ data: form }))}>
          <FormField label="Subject" {...register('subject')} error={errors.subject?.message} />
          <div className="grid gap-1.5">
            <label htmlFor="description" className="text-sm font-medium">What's going on?</label>
            <textarea id="description" rows={4} className="rounded-xl bg-secondary p-3 text-sm" {...register('description')} />
            {errors.description && <p className="text-sm text-destructive">{errors.description.message}</p>}
          </div>
          <ArticleSuggestions text={`${subject ?? ''} ${description ?? ''}`} />
          <FormError error={create.error} />
          <Button type="submit" className="h-10 justify-self-start rounded-full px-5" disabled={create.isPending}>Submit ticket</Button>
        </form>
      </CardContent>
    </Card>
  )
}

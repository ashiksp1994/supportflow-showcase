import { useRef, useState } from 'react'
import { motion } from 'motion/react'
import { BookOpen, Paperclip, Sparkles, Upload } from 'lucide-react'
import { useForm } from 'react-hook-form'
import { useMutation, useQueryClient } from '@tanstack/react-query'
import { Link, useParams } from '@tanstack/react-router'
import {
  confirmAttachment, getAttachmentDownload, getGetTicketQueryKey, getListAttachmentsQueryKey, getListMessagesQueryKey,
  prepareAttachment, useAssignTicket, useChangePriority, useChangeStatus, useGetTicket, useListAttachments,
  useGetTicketInsight, useListMessages, useListSlaTimers, useListStaff, usePostMessage,
  getGetReplyDraftQueryKey, useDecideReplyDraft, useGetReplyDraft, useMergeTicket, useRateTicket,
  type ChangePriorityRequestPriority, type ChangeStatusRequestStatus, type TicketDetail,
} from '@/api/supportflow'
import { useSession } from '@/lib/auth'
import { cn } from '@/lib/utils'
import { timeAgo } from '@/lib/time'
import { kindLabel, liveState, useNow } from '@/lib/sla'
import { SlaChip } from '@/components/SlaChip'
import { FormError } from '@/components/FormError'
import { StatusBadge } from '@/components/StatusBadge'
import { Button } from '@/components/ui/button'
import { Card, CardContent, CardHeader, CardTitle } from '@/components/ui/card'
import { AnalysisCard } from '@/components/ai/AnalysisCard'
import { useBranding } from '@/components/brand/CompanyBrand'

/** One ticket: details, staff controls, conversation, attachments (TK-1, TK-2, TK-4, TK-5). */
export function TicketPage() {
  const { ticketId } = useParams({ from: '/app/tickets/$ticketId' })
  const isStaff = useSession()?.user.role !== 'CUSTOMER'
  const ticket = useGetTicket(ticketId)
  const demo = useBranding()?.demo // uploads are off in the demo

  if (ticket.isPending) return <p>Loading…</p>
  if (ticket.isError) return <p className="text-destructive">{ticket.error.message}</p>
  const t = ticket.data

  return (
    <div className="grid gap-6">
      <Link to="/tickets" className="text-xs text-muted-foreground hover:text-foreground">← All tickets</Link>
      <header>
        <div className="flex flex-wrap items-center gap-2">
          <StatusBadge value={t.status} /> <StatusBadge value={t.priority} />
          <span className="text-xs text-muted-foreground">#{t.number}</span>
          {isStaff && t.tier !== 'STANDARD' && <span className="text-xs text-muted-foreground">· {nice(t.tier)} plan</span>}
        </div>
        <h1 className="mt-3 text-4xl font-medium tracking-tight">{t.subject}</h1>
        <p className="mt-1 text-sm text-muted-foreground">
          Opened by {t.requesterName} <span title={new Date(t.createdAt).toLocaleString()}>{timeAgo(t.createdAt)}</span>
          {t.assigneeName && <> · assigned to {t.assigneeName}</>}
        </p>
      </header>
      {t.mergedIntoId && (
        <p role="status" className="rounded-2xl bg-secondary p-4 text-sm">
          This ticket was merged into{' '}
          <Link to="/tickets/$ticketId" params={{ ticketId: t.mergedIntoId }} className="font-medium underline">#{t.mergedIntoNumber}</Link>.
          The conversation continues there.
        </p>
      )}
      <div className="grid items-start gap-6 lg:grid-cols-[1fr_19rem]">
        <div className="grid gap-6">
          {(t.status === 'RESOLVED' || t.rating != null) && <RatingCard ticket={t} canRate={!isStaff && t.status === 'RESOLVED'} />}
          <Conversation ticket={t} isStaff={isStaff} />
        </div>
        <aside className="grid gap-6">
          {isStaff && <AnalysisCard ticketId={t.id} />}
          {isStaff && <InsightCard ticket={t} />}
          {isStaff && <SlaCard ticketId={t.id} />}
          {isStaff && (
            <Card>
              <CardHeader><CardTitle className="text-sm">Details</CardTitle></CardHeader>
              <CardContent><StaffControls ticket={t} /></CardContent>
            </Card>
          )}
          {!demo && <Attachments ticketId={t.id} />}
        </aside>
      </div>
    </div>
  )
}

const STATUSES: ChangeStatusRequestStatus[] = ['NEW', 'OPEN', 'PENDING', 'RESOLVED', 'CLOSED']
const PRIORITIES: ChangePriorityRequestPriority[] = ['LOW', 'NORMAL', 'HIGH', 'URGENT']

function StaffControls({ ticket }: { ticket: TicketDetail }) {
  const session = useSession()
  const queryClient = useQueryClient()
  const staff = useListStaff()
  // Each of these returns the updated ticket. Putting it straight into the cache updates the page
  // without another request; the queue is marked stale so it refetches when we go back to it.
  const onSuccess = (updated: TicketDetail) => {
    queryClient.setQueryData(getGetTicketQueryKey(ticket.id), updated)
    queryClient.invalidateQueries({ queryKey: ['/api/tickets'], exact: false })
  }
  const status = useChangeStatus({ mutation: { onSuccess } })
  const priority = useChangePriority({ mutation: { onSuccess } })
  const assign = useAssignTicket({ mutation: { onSuccess } })
  // Agents may only take a ticket themselves; supervisors and admins can pick anyone on the team.
  const assignable = (staff.data ?? []).filter((u) => session?.user.role !== 'AGENT' || u.id === session.user.id)
  const select = 'h-10 w-full rounded-full bg-secondary px-4 text-sm text-foreground'

  return (
    <div className="grid gap-2">
      <div className="grid gap-4 text-xs text-muted-foreground">
        <label className="grid gap-1">Status
          <select className={select} value={ticket.status}
                  onChange={(e) => status.mutate({ id: ticket.id, data: { status: e.target.value as ChangeStatusRequestStatus } })}>
            {STATUSES.map((s) => <option key={s} value={s}>{nice(s)}</option>)}
          </select>
        </label>
        <label className="grid gap-1">Priority
          <select className={select} value={ticket.priority}
                  onChange={(e) => priority.mutate({ id: ticket.id, data: { priority: e.target.value as ChangePriorityRequestPriority } })}>
            {PRIORITIES.map((p) => <option key={p} value={p}>{nice(p)}</option>)}
          </select>
        </label>
        <label className="grid gap-1">Assignee
          <select className={select} value={ticket.assigneeId ?? ''}
                  onChange={(e) => assign.mutate({ id: ticket.id, data: { assigneeId: e.target.value || undefined } })}>
            <option value="">Unassigned</option>
            {ticket.assigneeId && !assignable.some((u) => u.id === ticket.assigneeId) &&
              <option value={ticket.assigneeId}>{ticket.assigneeName}</option>}
            {assignable.map((u) => <option key={u.id} value={u.id}>{u.name}</option>)}
          </select>
        </label>
      </div>
      <FormError error={status.error ?? priority.error ?? assign.error} />
      {ticket.status !== 'CLOSED' && <MergeForm ticket={ticket} onMerged={onSuccess} />}
    </div>
  )
}

/** TK-8: closes this ticket as a duplicate of another ticket of the same client; a note on that one links back. */
function MergeForm({ ticket, onMerged }: { ticket: TicketDetail; onMerged: (t: TicketDetail) => void }) {
  const [into, setInto] = useState('')
  const merge = useMergeTicket({ mutation: { onSuccess: onMerged } })
  return (
    <form className="mt-2 grid gap-1 border-t pt-4 text-xs text-muted-foreground"
          onSubmit={(e) => {
            e.preventDefault()
            if (confirm(`Close #${ticket.number} as a duplicate of #${into}?`)) merge.mutate({ id: ticket.id, data: { intoNumber: Number(into) } })
          }}>
      <label htmlFor="merge-into">Duplicate of ticket #</label>
      <div className="flex gap-2">
        <input id="merge-into" type="number" min={1} required value={into} onChange={(e) => setInto(e.target.value)}
               className="h-10 w-full min-w-0 rounded-full bg-secondary px-4 text-sm text-foreground" />
        <Button type="submit" variant="secondary" className="h-10 rounded-full" disabled={merge.isPending}>Merge</Button>
      </div>
      <FormError error={merge.error} />
    </form>
  )
}

type ReplyForm = { body: string; internal: boolean }

function Conversation({ ticket, isStaff }: { ticket: TicketDetail; isStaff: boolean }) {
  const queryClient = useQueryClient()
  const messages = useListMessages(ticket.id)
  const { register, handleSubmit, reset, watch, setValue } = useForm<ReplyForm>({ defaultValues: { body: '', internal: false } })
  const post = usePostMessage({
    mutation: {
      onSuccess: () => {
        reset()
        queryClient.invalidateQueries({ queryKey: getListMessagesQueryKey(ticket.id) })
        // A reply can change the status (e.g. NEW → OPEN). The Ticket service does that when the message event
        // reaches it, a moment later (eventual consistency), so refetch the ticket now and once more shortly after.
        queryClient.invalidateQueries({ queryKey: getGetTicketQueryKey(ticket.id) })
        setTimeout(() => queryClient.invalidateQueries({ queryKey: getGetTicketQueryKey(ticket.id) }), 1500)
      },
    },
  })
  const internal = watch('internal') // re-renders on change, so the button label follows the checkbox

  return (
    <Card>
      <CardContent className="grid gap-3 pt-2">
        {/* The description is the customer's first message, so it opens the thread. */}
        <Bubble side="left" name={ticket.requesterName} at={ticket.createdAt}>{ticket.description}</Bubble>
        {messages.isError && <p className="text-destructive">{messages.error.message}</p>}
        {messages.data?.map((m) => (
          <Bubble key={m.id} side={m.fromStaff ? 'right' : 'left'} note={m.internal} name={m.authorName} at={m.createdAt}>
            {m.body}
          </Bubble>
        ))}
        {ticket.status === 'CLOSED' ? (
          <p className="mt-2 text-center text-sm text-muted-foreground">This ticket is closed.</p>
        ) : (
          <form className="mt-3 grid gap-2" onSubmit={handleSubmit((form) => post.mutate({ id: ticket.id, data: form }))}>
            {isStaff && <DraftPanel ticketId={ticket.id} onUse={(text) => setValue('body', text, { shouldDirty: true })} />}
            <textarea rows={3} aria-label="Reply" placeholder={internal ? 'Note for your team only…' : 'Write a reply…'}
                      className={cn('rounded-2xl bg-secondary p-4 text-sm outline-none focus:ring-2 focus:ring-ring/30',
                        internal && 'border border-dashed border-foreground/30 bg-card')}
                      {...register('body', { required: true })} />
            <div className="flex items-center gap-3">
              {isStaff && (
                <label className="flex items-center gap-2 text-xs text-muted-foreground">
                  <input type="checkbox" className="accent-black" {...register('internal')} /> Internal note
                </label>
              )}
              <Button type="submit" className="ml-auto h-10 rounded-full px-5" disabled={post.isPending}>
                {internal ? 'Add note' : 'Send reply'}
              </Button>
            </div>
            <FormError error={post.error} />
          </form>
        )}
      </CardContent>
    </Card>
  )
}

const NO_DRAFT = {
  NO_MATCH: 'No help article matches this question. If it comes up often, write one.',
  NO_ANSWER: 'Related articles exist, but none of them answers this.',
}

/**
 * AI-2: the AI's suggested reply to the customer's latest message, grounded in knowledge-base articles.
 * "Use draft" copies it into the reply box: the agent still edits and sends it. Nothing is sent by the AI.
 */
function DraftPanel({ ticketId, onUse }: { ticketId: string; onUse: (text: string) => void }) {
  const queryClient = useQueryClient()
  // A new draft can arrive any time a customer writes, so poll gently while the ticket is open.
  // retry: false because 404 ("no draft yet") is a normal answer here, not a failure worth retrying.
  const draft = useGetReplyDraft(ticketId, { query: { retry: false, refetchInterval: 5000 } })
  const decide = useDecideReplyDraft({
    mutation: { onSuccess: (fresh) => queryClient.setQueryData(getGetReplyDraftQueryKey(ticketId), fresh) },
  })
  const d = draft.data
  if (!d || d.status !== 'SUGGESTED') return null
  const choose = (decision: 'USED' | 'DISMISSED') => decide.mutate({ ticketId, draftId: d.id, data: { decision } })

  return (
    <div className="grid gap-2 rounded-2xl border border-dashed border-foreground/20 p-3 text-sm">
      <p className="flex items-center gap-1.5 text-xs font-medium">
        <Sparkles className="size-3.5" /> Suggested reply
        <span className="font-normal text-muted-foreground">· written by AI, check it before sending</span>
      </p>
      {d.outcome === 'DRAFTED' ? (
        <>
          <p className="whitespace-pre-line">{d.reply}</p>
          <div className="flex flex-wrap gap-1.5 text-xs">
            {d.citations.map((c) => (
              <Link key={c.n} to="/knowledge" search={{ article: c.articleId }}
                    className="flex items-center gap-1 rounded-full bg-secondary px-2.5 py-1 hover:bg-secondary/70">
                <BookOpen className="size-3" /> [{c.n}] {c.title}{c.heading ? ` › ${c.heading}` : ''}
              </Link>
            ))}
          </div>
        </>
      ) : (
        <p className="text-muted-foreground">{NO_DRAFT[d.outcome]}</p>
      )}
      <div className="flex gap-2">
        {d.outcome === 'DRAFTED' && (
          <Button type="button" size="sm" className="rounded-full" disabled={decide.isPending}
                  onClick={() => { onUse(d.reply ?? ''); choose('USED') }}>Use draft</Button>
        )}
        <Button type="button" variant="secondary" size="sm" className="rounded-full" disabled={decide.isPending}
                onClick={() => choose('DISMISSED')}>Dismiss</Button>
      </div>
      <FormError error={decide.error} />
    </div>
  )
}

function Attachments({ ticketId }: { ticketId: string }) {
  const queryClient = useQueryClient()
  const files = useListAttachments(ticketId)
  const input = useRef<HTMLInputElement>(null) // a handle on the real DOM element, to clear it after upload
  // No generated hook fits a 3-step flow, so we write our own mutation around the generated functions:
  // 1) ask our API for a presigned URL, 2) PUT the bytes straight to storage, 3) tell our API it arrived.
  const upload = useMutation({
    mutationFn: async (file: File) => {
      const slot = await prepareAttachment(ticketId, {
        fileName: file.name, contentType: file.type || 'application/octet-stream', sizeBytes: file.size,
      })
      const put = await fetch(slot.url, { method: 'PUT', headers: slot.requiredHeaders, body: file })
      if (!put.ok) throw new Error(`Upload failed (${put.status})`)
      await confirmAttachment(ticketId, slot.fileId)
    },
    onSuccess: () => {
      if (input.current) input.current.value = ''
      queryClient.invalidateQueries({ queryKey: getListAttachmentsQueryKey(ticketId) })
    },
  })

  async function download(fileId: string) {
    const link = await getAttachmentDownload(ticketId, fileId) // a short-lived URL, fetched only when clicked
    window.location.assign(link.url)
  }

  return (
    <Card>
      <CardHeader><CardTitle className="text-sm">Attachments</CardTitle></CardHeader>
      <CardContent className="grid gap-3 text-sm">
        {files.data?.length === 0 && <p className="text-xs text-muted-foreground">None yet.</p>}
        {files.data?.map((f) => (
          <button key={f.id} type="button" onClick={() => download(f.id)}
                  className="flex items-center gap-2 rounded-xl bg-secondary px-3 py-2 text-left text-xs hover:bg-accent">
            <Paperclip className="size-3.5 shrink-0" /> <span className="truncate">{f.fileName}</span>
            <span className="ml-auto text-muted-foreground">{Math.ceil(f.sizeBytes / 1024)} KB</span>
          </button>
        ))}
        {/* The real <input type="file"> is visually hidden; the label is the button people click. */}
        <label className={cn('flex h-10 cursor-pointer items-center justify-center gap-2 rounded-full border border-dashed border-foreground/25 text-xs font-medium hover:bg-secondary',
          upload.isPending && 'pointer-events-none opacity-60')}>
          <Upload className="size-3.5" /> {upload.isPending ? 'Uploading…' : 'Attach a file'}
          <input ref={input} type="file" className="sr-only" disabled={upload.isPending}
                 onChange={(e) => { const file = e.target.files?.[0]; if (file) upload.mutate(file) }} />
        </label>
        <FormError error={upload.error} />
      </CardContent>
    </Card>
  )
}

const nice = (value: string) => value.charAt(0) + value.slice(1).toLowerCase()

/** One chat bubble. Customers on the left; staff on the right in black; internal notes dashed, never sent. */
function Bubble({ side, note = false, name, at, children }: {
  side: 'left' | 'right'; note?: boolean; name: string; at: string; children: React.ReactNode
}) {
  return (
    <motion.div initial={{ opacity: 0, y: 10 }} animate={{ opacity: 1, y: 0 }} transition={{ duration: 0.35 }}
                className={cn('max-w-[85%] rounded-2xl p-4 text-sm', side === 'right' ? 'ml-auto rounded-br-md' : 'rounded-bl-md',
                  note ? 'border border-dashed border-foreground/30 bg-card'
                    : side === 'right' ? 'bg-primary text-primary-foreground' : 'bg-secondary')}>
      <p className={cn('mb-1 flex gap-2 text-[11px]', side === 'right' && !note ? 'text-white/60' : 'text-muted-foreground')}>
        <span className="font-medium">{name}</span>
        {note && <span>· Internal note</span>}
        <span className="ml-auto pl-4" title={new Date(at).toLocaleString()}>{timeAgo(at)}</span>
      </p>
      <p className="whitespace-pre-wrap">{children}</p>
    </motion.div>
  )
}

/** SL-2 on the ticket: both clocks with how much of the time budget is used. */
function SlaCard({ ticketId }: { ticketId: string }) {
  const timers = useListSlaTimers({ ticketIds: [ticketId] }, { query: { refetchInterval: 30_000 } })
  const now = useNow(15_000)
  if (!timers.data?.length) return null
  return (
    <Card>
      <CardHeader><CardTitle className="text-sm">SLA</CardTitle></CardHeader>
      <CardContent className="grid gap-4">
        {[...timers.data].sort((a) => (a.kind === 'FIRST_RESPONSE' ? -1 : 1)).map((timer) => {
          const budget = timer.targetMinutes * 60_000
          const end = timer.metAt ? Date.parse(timer.metAt) : timer.pausedAt ? Date.parse(timer.pausedAt) : now
          const used = Math.min(1, Math.max(0, 1 - (Date.parse(timer.dueAt) - end) / budget))
          const state = liveState(timer, now)
          return (
            <div key={timer.kind} className="grid gap-1.5">
              <div className="flex items-center justify-between text-xs">
                <span className="text-muted-foreground">{kindLabel(timer.kind)}</span>
                <SlaChip timer={timer} now={now} />
              </div>
              <div className="h-1.5 overflow-hidden rounded-full bg-secondary">
                <motion.div className={cn('h-full rounded-full',
                  state === 'BREACHED' ? 'bg-red-500' : state === 'AT_RISK' ? 'bg-amber-500' : state.startsWith('MET') ? 'bg-emerald-500' : 'bg-primary')}
                            initial={{ width: 0 }} animate={{ width: `${used * 100}%` }} transition={{ duration: 0.8, ease: 'easeOut' }} />
              </div>
            </div>
          )
        })}
      </CardContent>
    </Card>
  )
}

const CATEGORY_LABEL = { BILLING: 'Billing', TECHNICAL: 'Technical', ACCOUNT: 'Account', FEATURE_REQUEST: 'Feature request', OTHER: 'Other' } as const

/** AI-3/AI-4: what the AI suggests. Nothing changes until a person clicks "Apply". */
function InsightCard({ ticket }: { ticket: TicketDetail }) {
  const queryClient = useQueryClient()
  // The AI answers a few seconds after the ticket is created, so the first fetch is often a 404.
  // refetchInterval as a function: poll every 3s while there's no answer, give up after ~1 minute (e.g. AI is off).
  const insight = useGetTicketInsight(ticket.id, {
    query: { retry: false, refetchInterval: (q) => (q.state.data || q.state.errorUpdateCount > 20 ? false : 3000) },
  })
  const apply = useChangePriority({
    mutation: { onSuccess: () => queryClient.invalidateQueries({ queryKey: getGetTicketQueryKey(ticket.id) }) },
  })
  const waiting = !insight.data && insight.errorUpdateCount <= 20
  if (!insight.data && !waiting) return null

  return (
    <Card>
      <CardHeader>
        <CardTitle className="flex items-center gap-1.5 text-sm">
          <Sparkles className="size-3.5" /> AI triage <span className="text-xs font-normal text-muted-foreground">· AI can be wrong</span>
        </CardTitle>
      </CardHeader>
      <CardContent className="grid gap-3 text-sm">
        {!insight.data ? (
          <p className="animate-pulse text-muted-foreground">Reading the ticket…</p>
        ) : (
          <>
            <p>{insight.data.summary}</p>
            <div className="flex flex-wrap items-center gap-2 text-xs">
              <span className="rounded-full bg-secondary px-2.5 py-1">{CATEGORY_LABEL[insight.data.category]}</span>
              <span className="text-muted-foreground">Suggested</span>
              <StatusBadge value={insight.data.suggestedPriority} />
            </div>
            <p className="text-xs text-muted-foreground">{insight.data.reason}</p>
            {insight.data.suggestedPriority !== ticket.priority && (
              <Button variant="secondary" size="sm" className="justify-self-start rounded-full" disabled={apply.isPending}
                      onClick={() => apply.mutate({ id: ticket.id, data: { priority: insight.data!.suggestedPriority } })}>
                Apply {insight.data.suggestedPriority.toLowerCase()} priority
              </Button>
            )}
            <FormError error={apply.error} />
          </>
        )}
      </CardContent>
    </Card>
  )
}

/** RP-3: the client rates a resolved ticket (and may change it until it's closed); staff see the result. */
function RatingCard({ ticket, canRate }: { ticket: TicketDetail; canRate: boolean }) {
  const queryClient = useQueryClient()
  const { register, handleSubmit, setValue, watch } = useForm<{ rating: number; comment: string }>({
    defaultValues: { rating: ticket.rating ?? 0, comment: ticket.ratingComment ?? '' },
  })
  const rate = useRateTicket({ mutation: { onSuccess: (fresh) => queryClient.setQueryData(getGetTicketQueryKey(ticket.id), fresh) } })
  const stars = watch('rating')

  if (!canRate) {
    return (
      <Card>
        <CardContent className="pt-2 text-sm">
          <span className="font-medium">Rated {ticket.rating} / 5</span>
          {ticket.ratingComment && <span className="text-muted-foreground"> · “{ticket.ratingComment}”</span>}
        </CardContent>
      </Card>
    )
  }
  return (
    <Card>
      <CardHeader><CardTitle className="text-sm">{ticket.rating ? 'Thanks for your rating' : 'How did we do?'}</CardTitle></CardHeader>
      <CardContent>
        <form className="grid gap-3" onSubmit={handleSubmit((form) => rate.mutate({ id: ticket.id, data: { rating: form.rating, comment: form.comment || undefined } }))}>
          <div role="radiogroup" aria-label="Rating" className="flex gap-1">
            {[1, 2, 3, 4, 5].map((n) => (
              <button key={n} type="button" role="radio" aria-checked={stars === n} aria-label={`${n} of 5`}
                      onClick={() => setValue('rating', n)}
                      className={cn('size-9 rounded-full text-sm font-medium transition-colors', n <= stars ? 'bg-primary text-primary-foreground' : 'bg-secondary hover:bg-secondary/70')}>
                {n}
              </button>
            ))}
          </div>
          <textarea rows={2} aria-label="Comment (optional)" placeholder="Anything to add? (optional)" maxLength={1000}
                    className="rounded-2xl bg-secondary p-3 text-sm outline-none focus:ring-2 focus:ring-ring/30" {...register('comment')} />
          <Button type="submit" className="h-10 justify-self-start rounded-full px-5" disabled={stars === 0 || rate.isPending}>
            {ticket.rating ? 'Update rating' : 'Send rating'}
          </Button>
          <FormError error={rate.error} />
        </form>
      </CardContent>
    </Card>
  )
}

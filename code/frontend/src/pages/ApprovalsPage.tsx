import { useState } from 'react'
import { useQueryClient } from '@tanstack/react-query'
import { Link } from '@tanstack/react-router'
import { useDecideApproval, useListApprovals, type ApprovalView } from '@/api/supportflow'
import { actionText } from '@/components/ai/AnalysisCard'
import { FormError } from '@/components/FormError'
import { timeAgo } from '@/lib/time'
import { Button } from '@/components/ui/button'
import { Card, CardContent, CardHeader, CardTitle } from '@/components/ui/card'

/** AP-2: actions agents applied that need a supervisor's OK. Approving runs the action at once. */
export function ApprovalsPage() {
  const pending = useListApprovals({ pending: true }, { query: { refetchInterval: 10_000 } })
  const decided = useListApprovals({ pending: false })

  return (
    <div className="grid gap-6">
      <div>
        <h1 className="text-4xl font-medium tracking-tight">Approvals</h1>
        <p className="mt-1 text-sm text-muted-foreground">AI-suggested actions an agent wants to take. Approving carries them out.</p>
      </div>
      <Card>
        <CardHeader><CardTitle>Waiting for you</CardTitle></CardHeader>
        <CardContent className="grid gap-3">
          {pending.isPending && <p>Loading…</p>}
          {pending.data?.length === 0 && <p className="text-sm text-muted-foreground">Nothing to approve.</p>}
          {pending.data?.map((r) => <PendingRow key={r.id} request={r} />)}
        </CardContent>
      </Card>
      <Card>
        <CardHeader><CardTitle>Recent decisions</CardTitle></CardHeader>
        <CardContent className="grid gap-2 text-sm">
          {decided.data?.length === 0 && <p className="text-muted-foreground">None yet.</p>}
          {decided.data?.map((r) => (
            <p key={r.id}>
              <span className={r.status === 'APPROVED' ? 'font-medium' : 'text-muted-foreground'}>{r.status.toLowerCase()}</span>
              {' · '}{actionText(r.action)} on <TicketLink r={r} /> by {r.decidedByName}
              {r.decidedAt && <span className="text-muted-foreground"> {timeAgo(r.decidedAt)}</span>}
              {r.note && <span className="text-muted-foreground">: “{r.note}”</span>}
            </p>
          ))}
        </CardContent>
      </Card>
    </div>
  )
}

function TicketLink({ r }: { r: ApprovalView }) {
  return <Link to="/tickets/$ticketId" params={{ ticketId: r.ticketId }} className="underline">#{r.ticketNumber} {r.ticketSubject}</Link>
}

function PendingRow({ request: r }: { request: ApprovalView }) {
  const queryClient = useQueryClient()
  const [note, setNote] = useState('')
  const decide = useDecideApproval({
    mutation: { onSettled: () => queryClient.invalidateQueries({ queryKey: ['/api/approvals'], exact: false }) },
  })
  const send = (approve: boolean) => decide.mutate({ approvalId: r.id, data: { approve, note: note.trim() || undefined } })

  return (
    <div className="grid gap-2 rounded-2xl border p-4 text-sm">
      <p className="text-base font-medium">{actionText(r.action)}</p>
      <p><TicketLink r={r} /> · asked by {r.requestedByName} {timeAgo(r.requestedAt)}</p>
      <p className="text-muted-foreground">AI's reason: {r.action.reason}</p>
      {r.action.citations.map((c) => (
        <Link key={c.n} to="/knowledge" search={{ article: c.articleId }} className="w-fit text-xs underline">
          Policy: {c.title}{c.heading ? ` › ${c.heading}` : ''}
        </Link>
      ))}
      <input value={note} onChange={(e) => setNote(e.target.value)} maxLength={500} placeholder="Note (optional)"
             className="h-9 rounded-full bg-secondary px-4" aria-label="Note" />
      <div className="flex gap-2">
        <Button size="sm" className="rounded-full" disabled={decide.isPending} onClick={() => send(true)}>Approve</Button>
        <Button size="sm" variant="secondary" className="rounded-full" disabled={decide.isPending} onClick={() => send(false)}>Reject</Button>
      </div>
      <FormError error={decide.error} />
    </div>
  )
}

import { BookOpen, Sparkles } from 'lucide-react'
import { useQueryClient } from '@tanstack/react-query'
import { Link } from '@tanstack/react-router'
import {
  getGetTicketAnalysisQueryKey, getGetTicketQueryKey, useApplyAiAction, useDismissAiAction, useGetTicketAnalysis,
  type ActionView,
} from '@/api/supportflow'
import { timeAgo } from '@/lib/time'
import { FormError } from '@/components/FormError'
import { Button } from '@/components/ui/button'
import { Card, CardContent, CardHeader, CardTitle } from '@/components/ui/card'

/** "15% service credit", "Priority to urgent": what the action would do, in a few words. */
export function actionText(a: ActionView) {
  switch (a.type) {
    case 'SET_PRIORITY': return `Priority to ${a.priority?.toLowerCase()}`
    case 'SERVICE_CREDIT': return `${a.percent}% service credit`
    default: return a.label
  }
}

const STATUS_TEXT: Partial<Record<ActionView['status'], string>> = {
  WAITING_APPROVAL: 'Waiting for a supervisor',
  APPLIED: 'Done',
  REJECTED: 'Rejected',
  DISMISSED: 'Dismissed',
}

/**
 * AI-4 summary + AP-1 proposed actions. Marked as AI-made; nothing happens until someone clicks Apply, and the
 * policy (AP-3) decides whether that runs it or asks a supervisor (AP-2).
 */
export function AnalysisCard({ ticketId }: { ticketId: string }) {
  const queryClient = useQueryClient()
  // A fresh analysis follows every customer message: poll gently; 404 = none yet, a normal answer.
  const analysis = useGetTicketAnalysis(ticketId, { query: { retry: false, refetchInterval: 5000 } })
  const refresh = () => {
    queryClient.invalidateQueries({ queryKey: getGetTicketAnalysisQueryKey(ticketId) })
    queryClient.invalidateQueries({ queryKey: getGetTicketQueryKey(ticketId) }) // priority, status, assignee
  }
  const apply = useApplyAiAction({ mutation: { onSuccess: refresh } })
  const dismiss = useDismissAiAction({ mutation: { onSuccess: refresh } })
  const a = analysis.data
  if (!a) return null
  const busy = apply.isPending || dismiss.isPending

  return (
    <Card>
      <CardHeader>
        <CardTitle className="flex items-center gap-1.5 text-sm">
          <Sparkles className="size-3.5" /> AI summary <span className="text-xs font-normal text-muted-foreground">· AI can be wrong</span>
        </CardTitle>
      </CardHeader>
      <CardContent className="grid gap-3 text-sm">
        <p>{a.summary}</p>
        <p className="text-xs text-muted-foreground">Written by AI {timeAgo(a.createdAt)}. Check before relying on it.</p>
        {a.actions.length > 0 && (
          <div className="grid gap-2">
            <p className="text-xs font-medium">Suggested actions</p>
            {a.actions.map((x) => (
              <div key={x.id} role="group" aria-label={actionText(x)} className="grid gap-1.5 rounded-2xl border border-dashed border-foreground/20 p-3">
                <p className="font-medium">{actionText(x)}</p>
                <p className="text-xs text-muted-foreground">{x.reason}</p>
                {x.citations.map((c) => (
                  <Link key={c.n} to="/knowledge" search={{ article: c.articleId }}
                        className="flex w-fit items-center gap-1 rounded-full bg-secondary px-2.5 py-1 text-xs hover:bg-secondary/70">
                    <BookOpen className="size-3" /> {c.title}{c.heading ? ` › ${c.heading}` : ''}
                  </Link>
                ))}
                {x.status === 'PROPOSED' ? (
                  x.mode === 'OFF' ? (
                    <p className="text-xs text-muted-foreground">Turned off by your admin.</p>
                  ) : (
                    <div className="flex gap-2">
                      <Button size="sm" className="rounded-full" disabled={busy}
                              onClick={() => apply.mutate({ ticketId, actionId: x.id })}>
                        {x.mode === 'APPROVAL' ? 'Ask for approval' : 'Apply'}
                      </Button>
                      <Button size="sm" variant="secondary" className="rounded-full" disabled={busy}
                              onClick={() => dismiss.mutate({ ticketId, actionId: x.id })}>Dismiss</Button>
                    </div>
                  )
                ) : (
                  <p className="text-xs text-muted-foreground">
                    {STATUS_TEXT[x.status]}{x.decidedByName && x.status !== 'WAITING_APPROVAL' ? ` · ${x.decidedByName}` : ''}
                  </p>
                )}
              </div>
            ))}
          </div>
        )}
        <FormError error={apply.error ?? dismiss.error} />
      </CardContent>
    </Card>
  )
}

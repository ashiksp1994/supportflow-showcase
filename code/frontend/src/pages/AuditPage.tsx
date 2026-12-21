import { useState } from 'react'
import { useListAuditEntries } from '@/api/supportflow'
import { Segmented } from '@/components/Segmented'
import { Button } from '@/components/ui/button'
import { Card, CardContent } from '@/components/ui/card'
import { Input } from '@/components/ui/input'
import { Label } from '@/components/ui/label'

type Category = '' | 'auth' | 'user' | 'ticket' | 'sla' | 'ai' | 'platform'
const CATEGORIES: { value: Category; label: string }[] = [
  { value: '', label: 'All' }, { value: 'auth', label: 'Sign-ins' }, { value: 'user', label: 'Accounts' },
  { value: 'ticket', label: 'Tickets' }, { value: 'sla', label: 'SLA' }, { value: 'ai', label: 'AI' }, { value: 'platform', label: 'Platform' },
]
const PAGE = 50

/** RP-2: who did what, newest first. */
export function AuditPage() {
  const [category, setCategory] = useState<Category>('')
  const [from, setFrom] = useState('')
  const [to, setTo] = useState('')
  const [page, setPage] = useState(0)
  const entries = useListAuditEntries({ category: category || undefined, from: from || undefined, to: to || undefined, page, size: PAGE })
  const p = entries.data
  const filter = <T,>(set: (v: T) => void) => (v: T) => { set(v); setPage(0) }

  return (
    <div className="grid gap-6">
      <div>
        <h1 className="text-4xl font-medium tracking-tight">Audit log</h1>
        <p className="mt-1 text-sm text-muted-foreground">Sign-ins, account and ticket changes, SLA breaches and decisions on AI suggestions.</p>
      </div>
      <div className="flex flex-wrap items-end gap-4">
        <Segmented id="audit-category" label="Kind" value={category} options={CATEGORIES} onChange={filter(setCategory)} />
        <div className="grid gap-1"><Label htmlFor="audit-from" className="text-xs">From</Label>
          <Input id="audit-from" type="date" value={from} onChange={(e) => filter(setFrom)(e.target.value)} className="h-9" /></div>
        <div className="grid gap-1"><Label htmlFor="audit-to" className="text-xs">To</Label>
          <Input id="audit-to" type="date" value={to} onChange={(e) => filter(setTo)(e.target.value)} className="h-9" /></div>
      </div>
      <Card>
        <CardContent className="pt-2">
          {entries.isPending && <p>Loading…</p>}
          {entries.isError && <p className="text-destructive">{entries.error.message}</p>}
          {p && (p.items.length === 0 ? <p className="text-sm text-muted-foreground">Nothing matches.</p> : (
            <table className="w-full text-sm">
              <thead className="text-left text-xs text-muted-foreground">
                <tr><th className="py-2">When</th><th>Who</th><th>What</th><th>Details</th></tr>
              </thead>
              <tbody>
                {p.items.map((e, i) => (
                  <tr key={i} className="border-t align-top">
                    <td className="whitespace-nowrap py-2.5 pr-4 text-muted-foreground">{new Date(e.occurredAt).toLocaleString()}</td>
                    <td className="pr-4">{e.actorName ?? <span className="text-muted-foreground">System</span>}</td>
                    <td className="pr-4 font-mono text-xs leading-5">{e.action}</td>
                    <td className="text-muted-foreground">{e.details}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          ))}
        </CardContent>
      </Card>
      {p && p.totalPages > 1 && (
        <div className="flex items-center justify-end gap-3 text-sm">
          <span className="text-muted-foreground">Page {page + 1} of {p.totalPages}</span>
          <Button variant="secondary" disabled={page === 0} onClick={() => setPage(page - 1)}>Newer</Button>
          <Button variant="secondary" disabled={page + 1 >= p.totalPages} onClick={() => setPage(page + 1)}>Older</Button>
        </div>
      )}
    </div>
  )
}

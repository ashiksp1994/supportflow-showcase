import { useState } from 'react'

// Screenshots of the real app with made-up demo data (scripts/demo-seed.mjs), captured by a Playwright script.
// Files live in public/screenshots/; add one here and it shows up.
const SCREENS = [
  { file: 'ticket-ai-draft', caption: 'An agent opens a ticket: the AI has drafted a reply that cites help articles, summarised the ticket and proposed actions. Nothing is sent until the agent decides.' },
  { file: 'queue', caption: 'The agent’s queue with SLA timers, priorities and assignees.' },
  { file: 'approvals', caption: 'Risky AI actions, such as a service credit, wait for a supervisor’s approval.' },
  { file: 'reports', caption: 'The supervisor’s dashboard: volume, first response, SLA results and customer ratings.' },
  { file: 'knowledge', caption: 'Help articles: the only source the AI may answer from.' },
  { file: 'operations', caption: 'The super admin’s operations console: accounts, consumer lag and dead-letter topics per service.' },
  { file: 'landing', caption: 'The sign-in page, branded by the company that runs the installation.' },
  { file: 'account', caption: 'GDPR in the product: every user can download their data or delete their account.' },
] as const

export function Screens() {
  const [open, setOpen] = useState<string | null>(null)
  const current = SCREENS.find((s) => s.file === open)
  return (
    <section className="frame p-6 sm:p-10" aria-labelledby="screens-title">
      <h2 id="screens-title" className="text-xl font-semibold tracking-tight">Screens</h2>
      <p className="mt-1 text-sm text-muted">From the running system with made-up demo data. Click to enlarge.</p>
      <ul className="mt-6 grid gap-6 sm:grid-cols-2">
        {SCREENS.map((s) => (
          <li key={s.file}>
            <button type="button" onClick={() => setOpen(s.file)} className="block w-full overflow-hidden rounded-2xl shadow-sm ring-1 ring-black/5 transition hover:shadow-md">
              <img src={`screenshots/${s.file}.webp`} alt={s.caption} loading="lazy" width={1440} height={900} className="h-auto w-full" />
            </button>
            <p className="mt-2 text-sm text-muted">{s.caption}</p>
          </li>
        ))}
      </ul>
      {current && (
        <div role="dialog" aria-modal="true" aria-label={current.caption} onClick={() => setOpen(null)}
             onKeyDown={(e) => e.key === 'Escape' && setOpen(null)}
             className="fixed inset-0 z-50 grid cursor-zoom-out place-items-center bg-black/70 p-4">
          <img src={`screenshots/${current.file}.webp`} alt={current.caption} className="max-h-full max-w-full rounded-xl" />
          <button type="button" autoFocus onClick={() => setOpen(null)} className="pill absolute right-4 top-4 bg-white text-sm">Close</button>
        </div>
      )}
    </section>
  )
}

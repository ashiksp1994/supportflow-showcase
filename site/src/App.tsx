import { CodeBrowser } from './CodeBrowser'
import { CONTACT, LIVE_URL, OWNER, REPO_URL } from './config'
import { Markdown } from './Markdown'
import { Screens } from './Screens'
import { useHash } from './useHash'

// Vite reads these Markdown files at build time and inlines them as strings (`?raw`).
const docs = import.meta.glob<string>('../../docs/*.md', { query: '?raw', import: 'default', eager: true })
const doc = (name: string) => docs[`../../docs/${name}.md`]

const tabs = [
  { id: 'business', label: 'Business' },
  { id: 'tech', label: 'Tech' },
  { id: 'code', label: 'Code' },
] as const

function LiveDemo() {
  return LIVE_URL ? (
    <a href={LIVE_URL + '/help'} target="_blank" rel="noreferrer" className="pill bg-primary text-white hover:opacity-90">
      Open the live demo ↗
    </a>
  ) : (
    <span className="pill bg-accent text-muted">Live demo coming soon</span>
  )
}

export function App() {
  const hash = useHash()
  const tab = hash.startsWith('code') ? 'code' : hash === 'tech' ? 'tech' : 'business'

  return (
    <div className="mx-auto max-w-6xl px-4 py-6 sm:py-10">
      <header className="mb-6 flex flex-wrap items-center justify-between gap-4">
        <a href="#business" className="inline-flex items-center gap-2 font-medium tracking-tight">
          <span className="grid size-8 place-items-center rounded-full bg-primary text-xs font-bold text-white">SF</span>
          SupportFlow
        </a>
        <nav aria-label="Sections" className="flex gap-1 rounded-full bg-white/70 p-1 shadow-sm">
          {tabs.map((t) => (
            <a key={t.id} href={'#' + t.id} aria-current={tab === t.id ? 'page' : undefined}
               className="pill text-muted hover:text-foreground aria-[current=page]:bg-primary aria-[current=page]:text-white">
              {t.label}
            </a>
          ))}
        </nav>
        <a href={REPO_URL} target="_blank" rel="noreferrer" className="text-sm text-muted hover:text-foreground">GitHub ↗</a>
      </header>

      <main>
        {tab === 'business' && (
          <div className="space-y-6">
            <section className="frame flex flex-wrap items-center justify-between gap-4 p-6 sm:p-8">
              <div>
                <h1 className="text-2xl font-semibold tracking-tight sm:text-3xl">AI that drafts. People decide.</h1>
                <p className="mt-2 max-w-2xl text-muted">
                  A customer-support help desk whose AI answers only from the company's own articles, with citations,
                  and never acts without permission.
                </p>
              </div>
              <LiveDemo />
            </section>
            <Screens />
            <article className="frame p-6 sm:p-10"><Markdown source={doc('business')} /></article>
            <article id="demo" className="frame p-6 sm:p-10"><Markdown source={doc('guided-demo')} /></article>
          </div>
        )}
        {tab === 'tech' && <article className="frame p-6 sm:p-10"><Markdown source={doc('tech')} /></article>}
        {tab === 'code' && <CodeBrowser selected={hash.slice('code/'.length)} />}
      </main>

      <footer className="mt-8 grid gap-1 text-center text-xs text-muted">
        <p>
          Portfolio project by {OWNER}. Not a commercial offering. View only: all rights reserved. Full source available on
          request: <a className="underline" href={`mailto:${CONTACT}`}>{CONTACT}</a>
        </p>
        <p>
          Privacy: this site has no cookies, trackers or analytics. Vercel, which hosts it, logs IP addresses for security
          and operation. The live demo has its own privacy notice.
        </p>
      </footer>
    </div>
  )
}

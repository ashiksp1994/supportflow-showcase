import { useEffect, useMemo, useState } from 'react'
import { REPO_URL } from './config'

type Folder = { folders: Map<string, Folder>; files: string[] }

// ["a/b/C.java", "a/D.java"] → nested folders, so the tree can be drawn with <details> (native open/close).
function toTree(paths: string[]): Folder {
  const root: Folder = { folders: new Map(), files: [] }
  for (const path of paths) {
    const parts = path.split('/')
    let folder = root
    for (const part of parts.slice(0, -1)) {
      if (!folder.folders.has(part)) folder.folders.set(part, { folders: new Map(), files: [] })
      folder = folder.folders.get(part)!
    }
    folder.files.push(path)
  }
  return root
}

function Tree({ folder, selected }: { folder: Folder; selected: string }) {
  return (
    <ul className="pl-3">
      {[...folder.folders].map(([name, child]) => (
        <li key={name}>
          <details open={selected.includes(name + '/')}>
            <summary className="cursor-pointer py-0.5 text-foreground/80 hover:text-foreground">{name}/</summary>
            <Tree folder={child} selected={selected} />
          </details>
        </li>
      ))}
      {folder.files.map((path) => (
        <li key={path}>
          <a
            href={'#code/' + path}
            aria-current={path === selected ? 'page' : undefined}
            className="block truncate rounded-md px-1.5 py-0.5 text-muted hover:bg-accent hover:text-foreground aria-[current=page]:bg-primary aria-[current=page]:text-white"
          >
            {path.split('/').pop()}
          </a>
        </li>
      ))}
    </ul>
  )
}

export function CodeBrowser({ selected }: { selected: string }) {
  const [paths, setPaths] = useState<string[]>([])
  const [html, setHtml] = useState('')

  useEffect(() => {
    fetch('/code-view/index.json').then((r) => r.json()).then(setPaths)
  }, [])

  // Fetch the highlighted file whenever the address changes. `ignore` drops a slow answer that arrives after
  // the visitor already clicked another file.
  useEffect(() => {
    if (!selected) return
    let ignore = false
    fetch(`/code-view/${selected}.html`)
      .then((r) => (r.ok ? r.text() : '<p>File not found.</p>'))
      .then((text) => !ignore && setHtml(text))
    return () => {
      ignore = true
    }
  }, [selected])

  const tree = useMemo(() => toTree(paths), [paths])

  return (
    <div className="grid gap-4 md:grid-cols-[18rem_1fr]">
      <nav aria-label="Files" className="frame max-h-[75vh] overflow-auto p-3 text-sm">
        {paths.length ? <Tree folder={tree} selected={selected} /> : <p className="text-muted">Loading files…</p>}
      </nav>
      <section className="frame min-w-0 overflow-hidden">
        {selected ? (
          <>
            <header className="flex items-center justify-between gap-3 border-b border-line px-4 py-2.5 text-sm">
              <code className="truncate">{selected}</code>
              <a href={`${REPO_URL}/blob/main/code/${selected}`} target="_blank" rel="noreferrer" className="shrink-0 text-muted hover:text-foreground">
                GitHub ↗
              </a>
            </header>
            <div className="code max-h-[70vh] overflow-auto text-[13px]" dangerouslySetInnerHTML={{ __html: html }} />
          </>
        ) : (
          <div className="p-6 text-sm text-muted">
            <p className="mb-3 text-foreground">A curated selection of the source and tests. Good places to start:</p>
            <ul className="list-disc space-y-1 pl-5">
              <li><a className="underline" href="#code/platform/approvals/src/main/java/com/supportflow/approvals/Approvals.java">Approvals.java</a>: an approval decided exactly once with one conditional UPDATE</li>
              <li><a className="underline" href="#code/system-tests/src/test/java/com/supportflow/app/AiActionTests.java">AiActionTests.java</a>: two supervisors approve at once, one wins</li>
              <li><a className="underline" href="#code/services/intelligence/src/intelligence/drafting.py">drafting.py</a>: cited drafts, made-up citations removed</li>
              <li><a className="underline" href="#code/support/sla/src/main/java/com/supportflow/sla/SlaScanner.java">SlaScanner.java</a>: SLA warnings and breaches without locks</li>
              <li><a className="underline" href="#code/services/integration/webhooks.go">webhooks.go</a>: signed webhooks with retries</li>
              <li><a className="underline" href="#code/docs/events.md">events.md</a>: the Kafka contracts</li>
              <li><a className="underline" href="#code/docs/compliance.md">compliance.md</a>: the GDPR and EU AI Act review</li>
            </ul>
          </div>
        )}
      </section>
    </div>
  )
}

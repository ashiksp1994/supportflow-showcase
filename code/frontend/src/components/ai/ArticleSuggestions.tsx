import { useEffect, useState } from 'react'
import { keepPreviousData, useQuery } from '@tanstack/react-query'
import { BookOpen } from 'lucide-react'
import { search, useGetArticle } from '@/api/knowledge'

const MIN_CHARS = 12
const PAUSE_MS = 400
const MIN_SIMILARITY = 0.6 // below this an article is rarely about the same problem

/**
 * AI-5: while a client writes a ticket, show help articles that may already answer it (deflection). Searches only
 * after a pause in typing: every search costs an embedding call, and the gateway limits searches per user.
 */
export function ArticleSuggestions({ text }: { text: string }) {
  const [query, setQuery] = useState('')
  useEffect(() => {
    const timer = setTimeout(() => setQuery(text.trim().slice(0, 500)), PAUSE_MS)
    return () => clearTimeout(timer) // typed again within the pause: this search never starts
  }, [text])

  const hits = useQuery({
    queryKey: ['/api/knowledge/search', query],
    queryFn: ({ signal }) => search({ query, limit: 5 }, { signal }),
    enabled: query.length >= MIN_CHARS,
    placeholderData: keepPreviousData, // keep the old list on screen while the next search runs
    staleTime: 60_000,
  })
  // One entry per article (several sections of one article can match).
  const articles = [...new Map((hits.data ?? []).filter((h) => (h.similarity ?? 0) >= MIN_SIMILARITY)
    .map((h) => [h.articleId, h])).values()].slice(0, 3)
  if (query.length < MIN_CHARS || articles.length === 0) return null

  return (
    <div className="grid gap-2 rounded-2xl bg-secondary/60 p-3 text-sm" aria-live="polite">
      <p className="text-xs font-medium">These articles might already answer it</p>
      {articles.map((a) => <Suggestion key={a.articleId} id={a.articleId} title={a.title} />)}
    </div>
  )
}

function Suggestion({ id, title }: { id: string; title: string }) {
  const [open, setOpen] = useState(false)
  const article = useGetArticle(id, { query: { enabled: open } })
  return (
    <div>
      <button type="button" onClick={() => setOpen(!open)} aria-expanded={open}
              className="flex items-center gap-1.5 text-left underline-offset-2 hover:underline">
        <BookOpen className="size-3.5 shrink-0" /> {title}
      </button>
      {open && (
        <p className="mt-2 max-h-64 overflow-auto whitespace-pre-line rounded-xl bg-background p-3 text-xs">
          {article.data?.body ?? 'Loading…'}
        </p>
      )}
    </div>
  )
}

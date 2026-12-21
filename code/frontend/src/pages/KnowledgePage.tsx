import { useEffect, useState } from 'react'
import { useForm } from 'react-hook-form'
import { zodResolver } from '@hookform/resolvers/zod'
import { z } from 'zod'
import { useQueryClient } from '@tanstack/react-query'
import { useSearch as useRouteSearch } from '@tanstack/react-router'
import {
  getListArticlesQueryKey, useCreateArticle, useDeleteArticle, useListArticles, useSearch, useUpdateArticle,
  type Article,
} from '@/api/knowledge'
import { useSession } from '@/lib/auth'
import { FormError } from '@/components/FormError'
import { Button } from '@/components/ui/button'
import { Card, CardContent } from '@/components/ui/card'
import { Input } from '@/components/ui/input'

const schema = z.object({
  title: z.string().trim().min(1, 'Give it a title').max(200),
  body: z.string().trim().min(1, 'Write the article').max(100_000),
})
type Values = z.infer<typeof schema>
const EMPTY: Values = { title: '', body: '' }

/** AI-1: the help articles the AI cites. Agents read and search; supervisors and admins edit. */
export function KnowledgePage() {
  const role = useSession()?.user.role
  const canEdit = role === 'SUPERVISOR' || role === 'TENANT_ADMIN'
  const queryClient = useQueryClient()
  // While any article is still being embedded, poll every 2 s so its "indexing" label clears by itself.
  const articles = useListArticles({
    query: { refetchInterval: (q) => (q.state.data?.some((a) => a.indexing) ? 2000 : false) },
  })
  // Which article the editor shows: an id, 'new', or nothing.
  const { article } = useRouteSearch({ from: '/app/knowledge' }) // ?article= from a citation link
  const [selected, setSelected] = useState<string | 'new' | null>(article ?? null)
  const current = articles.data?.find((a) => a.id === selected)

  const { register, handleSubmit, reset, formState: { errors, isDirty } } = useForm<Values>({ resolver: zodResolver(schema) })
  // Load the chosen article into the form. Depends on the id, not the object, so a background
  // refetch (the polling above) doesn't wipe what you are typing.
  useEffect(() => {
    reset(current ? { title: current.title, body: current.body } : EMPTY)
  }, [current?.id, reset])

  // After any change, mark the cached list stale; React Query refetches it.
  const refresh = () => queryClient.invalidateQueries({ queryKey: getListArticlesQueryKey() })
  const opened = (a: Article) => { refresh(); setSelected(a.id); reset({ title: a.title, body: a.body }) }
  const create = useCreateArticle({ mutation: { onSuccess: opened } })
  const update = useUpdateArticle({ mutation: { onSuccess: opened } })
  const remove = useDeleteArticle({ mutation: { onSuccess: () => { refresh(); setSelected(null) } } })

  const save = (data: Values) =>
    selected === 'new' || !selected ? create.mutate({ data }) : update.mutate({ articleId: selected, data })

  return (
    <div className="grid gap-6">
      <div className="flex items-end justify-between gap-4">
        <div>
          <h1 className="text-4xl font-medium tracking-tight">Knowledge base</h1>
          <p className="mt-1 text-sm text-muted-foreground">Help articles. AI reply drafts will quote them, with links back here.</p>
        </div>
        {canEdit && <Button className="h-10 rounded-full px-5" onClick={() => setSelected('new')}>New article</Button>}
      </div>

      <SearchBox onOpen={setSelected} />

      <div className="grid gap-6 md:grid-cols-[18rem_1fr]">
        <Card>
          <CardContent className="grid gap-1 pt-2 text-sm">
            {articles.isPending && <p>Loading…</p>}
            {articles.isError && <p className="text-destructive">{articles.error.message}</p>}
            {articles.data?.length === 0 && <p className="text-muted-foreground">No articles yet.</p>}
            {articles.data?.map((a) => (
              <button key={a.id} onClick={() => setSelected(a.id)}
                      className={`rounded-xl px-3 py-2 text-left hover:bg-secondary ${a.id === selected ? 'bg-secondary' : ''}`}>
                <span className="block truncate font-medium">{a.title}</span>
                <span className="text-xs text-muted-foreground">
                  {a.indexing ? 'Indexing…' : `Updated ${new Date(a.updatedAt).toLocaleDateString()}`}
                </span>
              </button>
            ))}
          </CardContent>
        </Card>

        {selected && (
          <Card>
            <CardContent className="pt-2">
              <form onSubmit={handleSubmit(save)} noValidate className="grid gap-3">
                <Input aria-label="Title" placeholder="Title" disabled={!canEdit} {...register('title')} />
                <p className="text-xs text-destructive">{errors.title?.message}</p>
                <textarea aria-label="Article" rows={16} disabled={!canEdit}
                          placeholder={'# Heading\nMarkdown. Each heading starts a new searchable section.'}
                          className="rounded-xl bg-secondary p-3 font-mono text-sm" {...register('body')} />
                <p className="text-xs text-destructive">{errors.body?.message}</p>
                {canEdit && (
                  <div className="flex items-center gap-3">
                    <Button type="submit" className="h-10 rounded-full px-5"
                            disabled={!isDirty || create.isPending || update.isPending}>Save</Button>
                    {current && (
                      <Button type="button" variant="secondary" className="h-10 rounded-full px-5"
                              disabled={remove.isPending}
                              onClick={() => confirm(`Delete "${current.title}"?`) && remove.mutate({ articleId: current.id })}>
                        Delete
                      </Button>
                    )}
                  </div>
                )}
                <FormError error={create.error ?? update.error ?? remove.error} />
              </form>
            </CardContent>
          </Card>
        )}
      </div>
    </div>
  )
}

/** Try what the AI will find: hybrid search (meaning + exact words) over this workspace's articles. */
function SearchBox({ onOpen }: { onOpen: (articleId: string) => void }) {
  const [query, setQuery] = useState('')
  // Search is a POST, so orval makes it a mutation: call mutate() to run it; results land in .data.
  const search = useSearch()
  return (
    <Card>
      <CardContent className="grid gap-3 pt-2">
        <form className="flex gap-2" onSubmit={(e) => { e.preventDefault(); if (query.trim()) search.mutate({ data: { query } }) }}>
          <Input aria-label="Search articles" placeholder="Test a question, e.g. “I lost my phone and can't log in”"
                 value={query} onChange={(e) => setQuery(e.target.value)} />
          <Button type="submit" variant="secondary" className="rounded-full px-5" disabled={search.isPending}>Search</Button>
        </form>
        <FormError error={search.error} />
        {search.data?.length === 0 && <p className="text-sm text-muted-foreground">No matches.</p>}
        {search.data?.map((hit, i) => (
          <button key={i} onClick={() => onOpen(hit.articleId)} className="rounded-xl p-3 text-left text-sm hover:bg-secondary">
            <span className="font-medium">{hit.title}</span>
            {hit.heading && <span className="text-muted-foreground"> › {hit.heading}</span>}
            <span className="mt-1 line-clamp-2 block text-xs text-muted-foreground">{hit.content}</span>
          </button>
        ))}
      </CardContent>
    </Card>
  )
}

import { Marked } from 'marked'

// Links in the docs are written for GitHub (relative paths); on the site they become tab addresses.
function siteHref(href: string) {
  if (href.startsWith('../code/')) {
    const path = href.slice('../code/'.length).replace(/\/$/, '')
    return path ? '#code/' + path : '#code'
  }
  if (/^(guided-demo|business)\.md$/.test(href)) return '#business'
  if (href === 'tech.md') return '#tech'
  return href
}

const marked = new Marked({
  renderer: {
    link({ href, tokens }) {
      const text = this.parser.parseInline(tokens)
      const target = siteHref(href)
      const external = /^https?:/.test(target) ? ' target="_blank" rel="noreferrer"' : ''
      return `<a href="${target}"${external}>${text}</a>`
    },
  },
})

// The Markdown is our own, from this repository, so rendering it as HTML is safe here.
export function Markdown({ source }: { source: string }) {
  return <div className="prose" dangerouslySetInnerHTML={{ __html: marked.parse(source, { async: false }) }} />
}

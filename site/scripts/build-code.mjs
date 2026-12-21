// Runs before `vite build` / `vite dev`. Turns ../code into static files the Code tab fetches:
//   public/code-view/index.json      list of file paths
//   public/code-view/<path>.html     the file, already syntax-highlighted
// Highlighting here (once, at build time) means visitors download finished HTML and run no highlighter.
// Also copies images from ../docs (e.g. architecture.svg) so the Markdown pages can show them.
import { createHighlighter } from 'shiki'
import { cp, mkdir, readdir, readFile, rm, writeFile } from 'node:fs/promises'
import { existsSync } from 'node:fs'
import { dirname, extname, basename, join, relative } from 'node:path'

const site = join(import.meta.dirname, '..')
const codeDir = join(site, '..', 'code')
const docsDir = join(site, '..', 'docs')
const outDir = join(site, 'public', 'code-view')

const byExtension = {
  '.java': 'java', '.kts': 'kotlin', '.py': 'python', '.go': 'go', '.ts': 'ts', '.tsx': 'tsx', '.mjs': 'js',
  '.sql': 'sql', '.yml': 'yaml', '.yaml': 'yaml', '.toml': 'toml', '.json': 'json', '.md': 'markdown',
  '.tf': 'hcl', '.css': 'css', '.html': 'html', '.properties': 'ini',
}
const byName = { Dockerfile: 'docker', Jenkinsfile: 'groovy' }
const languageOf = (path) => byName[basename(path)] ?? byExtension[extname(path)] ?? 'text'

async function filesIn(dir) {
  const entries = await readdir(dir, { withFileTypes: true, recursive: true })
  return entries.filter((e) => e.isFile()).map((e) => relative(dir, join(e.parentPath, e.name))).sort()
}

await rm(outDir, { recursive: true, force: true })
await mkdir(outDir, { recursive: true })

for (const image of existsSync(docsDir) ? await filesIn(docsDir) : []) {
  if (/\.(svg|png|jpe?g|webp)$/.test(image)) await cp(join(docsDir, image), join(site, 'public', image))
}

if (!existsSync(codeDir)) {
  console.warn('build-code: no ../code folder (run showcase/publish.sh, then build in build/showcase/site)')
  await writeFile(join(outDir, 'index.json'), '[]')
  process.exit(0)
}

const paths = await filesIn(codeDir)
const highlighter = await createHighlighter({
  themes: ['github-light'],
  langs: [...new Set(paths.map(languageOf).filter((l) => l !== 'text'))],
})
for (const path of paths) {
  const html = highlighter.codeToHtml(await readFile(join(codeDir, path), 'utf8'), {
    lang: languageOf(path),
    theme: 'github-light',
  })
  await mkdir(dirname(join(outDir, path)), { recursive: true })
  await writeFile(join(outDir, path + '.html'), html)
}
await writeFile(join(outDir, 'index.json'), JSON.stringify(paths))
highlighter.dispose()
console.log(`build-code: ${paths.length} files highlighted`)

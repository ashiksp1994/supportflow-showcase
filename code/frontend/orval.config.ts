import { defineConfig } from 'orval'

// Reads the backend's OpenAPI spec and writes typed functions + TanStack Query hooks into src/api/.
// Regenerate after backend API changes: `npm run api:sync` (backend running) or `npm run api:gen`.
export default defineConfig({
  supportflow: {
    input: './openapi.json',
    output: {
      target: './src/api/supportflow.ts',
      client: 'react-query',
      httpClient: 'fetch',
      override: {
        mutator: { path: './src/lib/http.ts', name: 'http' }, // every call goes through our wrapper
        fetch: { includeHttpResponseReturnType: false },     // hooks return the body, not {data,status}
      },
    },
  },
  // Python Knowledge Service (services/knowledge). Vite sends /api/knowledge to it.
  knowledge: {
    input: './openapi-knowledge.json',
    output: {
      target: './src/api/knowledge.ts',
      client: 'react-query',
      httpClient: 'fetch',
      override: {
        mutator: { path: './src/lib/http.ts', name: 'http' },
        fetch: { includeHttpResponseReturnType: false },
      },
    },
  },
})

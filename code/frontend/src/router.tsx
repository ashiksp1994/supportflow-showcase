import { createRootRoute, createRoute, createRouter, Outlet, redirect } from '@tanstack/react-router'
import type { AuthMode } from '@/components/auth/AuthPanel'
import { auth, refreshSession } from '@/lib/auth'
import { AppLayout } from '@/pages/AppLayout'
import { LandingPage } from '@/pages/LandingPage'
import { TicketsPage } from '@/pages/TicketsPage'
import { TicketPage } from '@/pages/TicketPage'
import { PeoplePage } from '@/pages/PeoplePage'
import { AiUsagePage } from '@/pages/AiUsagePage'
import { SlaSettingsPage } from '@/pages/SlaSettingsPage'
import { KnowledgePage } from '@/pages/KnowledgePage'
import { ResetPasswordPage } from '@/pages/ResetPasswordPage'
import { PlatformPage } from '@/pages/PlatformPage'
import { OperationsPage } from '@/pages/OperationsPage'
import { AdminsPage } from '@/pages/AdminsPage'
import { DashboardPage } from '@/pages/DashboardPage'
import { AuditPage } from '@/pages/AuditPage'
import { ApprovalsPage } from '@/pages/ApprovalsPage'
import { HelpPage } from '@/pages/HelpPage'
import { AccountPage } from '@/pages/AccountPage'
import { LegalNoticePage, PrivacyPage, TermsPage } from '@/pages/LegalPages'

// The URL → page map, as a tree. Children render inside their parent's <Outlet />.
const rootRoute = createRootRoute({ component: Outlet })

const landingRoute = createRoute({
  getParentRoute: () => rootRoute,
  path: '/',
  // validateSearch types the query string: ?mode=forgot&redirect=/tickets/123
  validateSearch: (search: Record<string, unknown>): { mode?: AuthMode; redirect?: string; sso?: 'failed' } => ({
    mode: ['login', 'forgot'].includes(search.mode as string) ? (search.mode as AuthMode) : undefined,
    redirect: typeof search.redirect === 'string' ? search.redirect : undefined,
    sso: search.sso === 'failed' ? 'failed' : undefined, // back from Google/Microsoft without a session (ON-5)
  }),
  component: LandingPage,
})

/** Old addresses keep working: they open the landing page with the right form selected. */
const legacyAuthRoute = (path: string, mode: AuthMode) => createRoute({
  getParentRoute: () => rootRoute,
  path,
  beforeLoad: ({ search }) => {
    throw redirect({ to: '/', search: { mode, redirect: (search as { redirect?: string }).redirect } })
  },
})
const loginRoute = legacyAuthRoute('/login', 'login')
const helpRoute = createRoute({ getParentRoute: () => rootRoute, path: '/help', component: HelpPage })
const privacyRoute = createRoute({ getParentRoute: () => rootRoute, path: '/privacy', component: PrivacyPage })
const termsRoute = createRoute({ getParentRoute: () => rootRoute, path: '/terms', component: TermsPage })
const legalRoute = createRoute({ getParentRoute: () => rootRoute, path: '/legal', component: LegalNoticePage })
const resetPasswordRoute = createRoute({ getParentRoute: () => rootRoute, path: '/reset-password/$token', component: ResetPasswordPage })

/** Layout route without its own URL: everything below it needs a session. */
const appRoute = createRoute({
  getParentRoute: () => rootRoute,
  id: 'app',
  // Runs before the page renders. After a reload the in-memory session is empty, so try the refresh cookie first.
  beforeLoad: async ({ location }) => {
    if (!auth.get() && !(await refreshSession())) {
      throw redirect({ to: '/', search: { mode: 'login', redirect: location.href } })
    }
  },
  component: AppLayout,
})
const ticketsRoute = createRoute({ getParentRoute: () => appRoute, path: '/tickets', component: TicketsPage })
const ticketRoute = createRoute({ getParentRoute: () => appRoute, path: '/tickets/$ticketId', component: TicketPage })
const platformRoute = createRoute({ getParentRoute: () => appRoute, path: '/platform', component: PlatformPage })
const adminsRoute = createRoute({ getParentRoute: () => appRoute, path: '/admins', component: AdminsPage })
const operationsRoute = createRoute({ getParentRoute: () => appRoute, path: '/operations', component: OperationsPage })
const peopleRoute = createRoute({ getParentRoute: () => appRoute, path: '/people', component: PeoplePage })
const aiRoute = createRoute({ getParentRoute: () => appRoute, path: '/settings/ai', component: AiUsagePage })
const dashboardRoute = createRoute({ getParentRoute: () => appRoute, path: '/reports', component: DashboardPage })
const auditRoute = createRoute({ getParentRoute: () => appRoute, path: '/audit', component: AuditPage })
const approvalsRoute = createRoute({ getParentRoute: () => appRoute, path: '/approvals', component: ApprovalsPage })
const accountRoute = createRoute({ getParentRoute: () => appRoute, path: '/account', component: AccountPage })
const slaRoute = createRoute({ getParentRoute: () => appRoute, path: '/settings/sla', component: SlaSettingsPage })
const knowledgeRoute = createRoute({
  getParentRoute: () => appRoute,
  path: '/knowledge',
  // ?article=<id> opens that article (links from AI draft citations)
  validateSearch: (search: Record<string, unknown>): { article?: string } => ({
    article: typeof search.article === 'string' ? search.article : undefined,
  }),
  component: KnowledgePage,
})

const routeTree = rootRoute.addChildren([
  landingRoute,
  loginRoute,
  resetPasswordRoute,
  helpRoute,
  privacyRoute,
  termsRoute,
  legalRoute,
  appRoute.addChildren([accountRoute, adminsRoute, operationsRoute, platformRoute, ticketsRoute, ticketRoute, peopleRoute, knowledgeRoute, slaRoute, aiRoute, dashboardRoute, auditRoute, approvalsRoute]),
])

export const router = createRouter({ routeTree })

// Teaches TypeScript our routes, so <Link to="/tem"> is a compile error, not a broken link.
declare module '@tanstack/react-router' {
  interface Register {
    router: typeof router
  }
}

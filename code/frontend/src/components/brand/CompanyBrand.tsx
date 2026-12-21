import { useGetBranding } from '@/api/supportflow'
import { Logo } from './Logo'

/**
 * The company's name and logo, as the platform admin set them (public: works before sign-in).
 * Branding rarely changes, so it's cached for 5 minutes; the settings page refreshes it after a change.
 */
export function useBranding() {
  return useGetBranding({ query: { staleTime: 5 * 60_000 } }).data
}

/** The company logo if one is uploaded, else the SupportFlow mark; with the company name unless `markOnly`. */
export function CompanyLogo({ markOnly = false }: { markOnly?: boolean }) {
  const branding = useBranding()
  if (!branding?.logoUrl) {
    return markOnly ? <Logo markOnly /> : (
      <span className="inline-flex items-center gap-2 text-sm font-medium tracking-tight">
        <Logo markOnly /> <span>{branding?.companyName ?? 'SupportFlow'}</span>
      </span>
    )
  }
  return (
    <span className="inline-flex items-center gap-2 text-sm font-medium tracking-tight">
      <img src={branding.logoUrl} alt={`${branding.companyName} logo`} className="h-8 max-w-32 object-contain" />
      {!markOnly && <span>{branding.companyName}</span>}
    </span>
  )
}

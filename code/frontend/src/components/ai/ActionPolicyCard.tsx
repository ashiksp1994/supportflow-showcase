import { useQueryClient } from '@tanstack/react-query'
import {
  getGetAiActionPoliciesQueryKey, useGetAiActionPolicies, useSetAiActionPolicy, type ActionPolicyViewMode,
} from '@/api/supportflow'
import { Segmented } from '@/components/Segmented'
import { FormError } from '@/components/FormError'
import { Card, CardContent, CardHeader, CardTitle } from '@/components/ui/card'

const MODE_LABEL: Record<ActionPolicyViewMode, string> = { DIRECT: 'Agents apply', APPROVAL: 'Needs approval', OFF: 'Off' }

/** AP-3: which AI-suggested actions agents may apply themselves, which wait for a supervisor, which are off. */
export function ActionPolicyCard() {
  const queryClient = useQueryClient()
  const policies = useGetAiActionPolicies()
  const save = useSetAiActionPolicy({
    mutation: { onSuccess: (fresh) => queryClient.setQueryData(getGetAiActionPoliciesQueryKey(), fresh) },
  })

  return (
    <Card>
      <CardHeader><CardTitle>AI actions</CardTitle></CardHeader>
      <CardContent className="grid gap-4 text-sm">
        <p className="text-muted-foreground">The AI only suggests. Choose who may carry out each kind of suggestion.</p>
        {policies.data?.map((p) => (
          <div key={p.type} className="flex flex-wrap items-center justify-between gap-2">
            <span>{p.label}</span>
            <Segmented id={`policy-${p.type}`} label={p.label} value={p.mode}
                       options={(['DIRECT', 'APPROVAL', 'OFF'] as const).filter((m) => p.allowedModes.includes(m))
                         .map((m) => ({ value: m, label: MODE_LABEL[m] }))}
                       onChange={(mode) => save.mutate({ type: p.type, data: { mode } })} />
          </div>
        ))}
        <FormError error={save.error} />
      </CardContent>
    </Card>
  )
}

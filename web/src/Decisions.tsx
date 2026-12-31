import { useMutation, useQueryClient } from '@tanstack/react-query'
import { useState } from 'react'
import { Snowflake } from 'lucide-react'
import { send, useData } from './api'
import type { Recommendation } from './Scaling'

const path = '/scaling/freeze'
export function Freeze() {
  const state = useData<{ frozen: boolean }>(path, true)
  const client = useQueryClient()
  const action = useMutation({
    mutationFn: (frozen: boolean) => send(path, { frozen }),
    onSuccess: () => client.invalidateQueries({ queryKey: [path] }),
  })
  return (
    <section className="panel stack">
      {state.error && <p role="alert">{state.error.message}</p>}
      {action.error && <p role="alert">{action.error.message}</p>}
      {state.data && (
        <div className="row flex-wrap justify-between">
          <div>
            <h2>{state.data.frozen ? 'Scaling frozen' : 'Emergency freeze'}</h2>
            <p className="sub">Applies to all workloads in this organisation.</p>
          </div>
          <button
            className="secondary"
            disabled={action.isPending}
            onClick={() => {
              if (!state.data.frozen || window.confirm('Allow scaling again across this organisation?'))
                action.mutate(!state.data.frozen)
            }}
          >
            <Snowflake />
            {state.data.frozen ? 'Resume scaling' : 'Freeze scaling'}
          </button>
        </div>
      )}
    </section>
  )
}

export function Review({ row }: { row: Recommendation }) {
  const freeze = useData<{ frozen: boolean }>(path)
  const [confirm, setConfirm] = useState(false)
  const client = useQueryClient()
  const action = useMutation({
    mutationFn: (decision: 'approve' | 'reject') => send('/recommendations/' + row.id + '/' + decision),
    onSuccess: async () => {
      await client.invalidateQueries({ queryKey: ['/recommendations'] })
      await client.invalidateQueries({ queryKey: ['/audit-logs'] })
    },
  })
  const blocked =
    !row.approvable || !freeze.data || freeze.data.frozen || Date.parse(row.expiresAt) <= Date.now()
  return (
    <>
      {action.error && <p role="alert">{action.error.message}</p>}
      {row.status === 'PENDING' && (
        <div className="row flex-wrap">
          <button
            disabled={blocked || action.isPending}
            onClick={() => (confirm ? action.mutate('approve') : setConfirm(true))}
          >
            {confirm ? 'Confirm scaling to ' + row.desired + ' replicas' : 'Approve'}
          </button>
          {confirm && (
            <button disabled={action.isPending} className="secondary" onClick={() => setConfirm(false)}>
              Cancel
            </button>
          )}
          <button className="secondary" disabled={action.isPending} onClick={() => action.mutate('reject')}>
            Reject
          </button>
        </div>
      )}
    </>
  )
}

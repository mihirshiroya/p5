import { useMutation, useQueryClient } from '@tanstack/react-query'
import { send, type User } from './api'
import { useState } from 'react'
import { useData } from './api'
import { SelectWorkload, useFleet } from './Fleet'

type Finding = {
  at: string
  metric: string
  severity: string
  observed: number
  expected: number
  summary: string
}

export function Anomalies({ user }: { user: User }) {
  const { workload } = useFleet()
  const [severity, setSeverity] = useState('')
  const findings = useData<Finding[]>(workload ? '/anomalies?workloadId=' + workload.id : '')
  const filtered = findings.data?.filter((f) => !severity || f.severity === severity)
  return (
    <>
      <SelectWorkload />
      {workload && (
        <Incidents id={workload.id} key={workload.id} canEdit={['ADMIN', 'SRE'].includes(user.role)} />
      )}
      {workload && (
        <section className="panel stack">
          <div className="row flex-wrap justify-between">
            <h2>Recent findings</h2>
            <div className="row">
              <select
                aria-label="Filter severity"
                value={severity}
                onChange={(e) => setSeverity(e.target.value)}
              >
                <option value="">All severities</option>
                <option value="WARNING">Warning</option>
                <option value="CRITICAL">Critical</option>
              </select>
              <button className="secondary" disabled={findings.isFetching} onClick={() => findings.refetch()}>
                Refresh
              </button>
            </div>
          </div>
          {findings.isPending && <p>Checking recent observations…</p>}
          {findings.error && <p role="alert">{findings.error.message}</p>}
          {filtered?.length === 0 && <p className="sub">No matching findings.</p>}
          {filtered
            ?.slice()
            .reverse()
            .map((f) => (
              <article key={f.at + f.summary} className="border-t border-slate-200 pt-4">
                <div className="row flex-wrap justify-between">
                  <strong className={f.severity === 'CRITICAL' ? 'text-rose-800' : 'text-amber-800'}>
                    {f.severity} · {f.metric}
                  </strong>
                  <time dateTime={f.at}>{new Date(f.at).toLocaleString()}</time>
                </div>
                <p className="mt-2">{f.summary}</p>
                <p className="sub">
                  Observed {f.observed.toFixed(2)} · Expected {f.expected.toFixed(2)}
                </p>
              </article>
            ))}
        </section>
      )}
    </>
  )
}

type Incident = { id: string; summary: string; status: string; at: string }
function Incidents({ id, canEdit }: { id: string; canEdit: boolean }) {
  const path = '/incidents?workloadId=' + id
  const incidents = useData<Incident[]>(path)
  const cache = useQueryClient()
  const change = useMutation({
    mutationFn: (suffix: string) => send('/incidents/' + suffix),
    onSuccess: () => cache.invalidateQueries({ queryKey: [path] }),
  })
  return (
    <section className="panel stack">
      <h2>Incidents</h2>
      {incidents.error && <p role="alert">{incidents.error.message}</p>}
      {change.error && <p role="alert">{change.error.message}</p>}
      {incidents.data?.length === 0 && <p className="sub">No incidents recorded.</p>}
      {incidents.data?.map((row) => (
        <div className="row justify-between flex-wrap" key={row.id}>
          <div>
            <strong>{row.summary}</strong>
            <p className="sub">
              {row.status} · {new Date(row.at).toLocaleString()}
            </p>
          </div>
          {canEdit && row.status !== 'RESOLVED' && (
            <div className="row">
              {row.status !== 'ACKNOWLEDGED' && (
                <button disabled={change.isPending} onClick={() => change.mutate(row.id + '/acknowledge')}>
                  Acknowledge
                </button>
              )}
              <button
                disabled={change.isPending}
                className="secondary"
                onClick={() => change.mutate(row.id + '/resolve')}
              >
                Resolve
              </button>
            </div>
          )}
        </div>
      ))}
    </section>
  )
}

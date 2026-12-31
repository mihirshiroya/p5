import { useState } from 'react'
import { useMutation, useQueries } from '@tanstack/react-query'
import { Download } from 'lucide-react'
import { SelectWorkload, useFleet } from './Fleet'
import { get, send } from './api'

type Result = {
  strategy: string
  replicaHours: number
  minutesAboveTarget: number
  changes: number
  peakReplicas: number
}
type Resource = { namespace: string; replicas: number; cpuRequest: number; memoryRequest: number }

function Scenario({ workloadId }: { workloadId: string }) {
  const [minutes, setMinutes] = useState(15)
  const run = useMutation({
    mutationFn: () => send<Result[]>('/simulations', { workloadId, horizonMinutes: minutes }),
  })
  return (
    <section className="panel stack">
      <div className="row justify-between flex-wrap">
        <h2>Replay workload demand</h2>
        <a className="btn secondary" href={'/api/v1/reports?workloadId=' + workloadId} download>
          <Download /> Download CSV
        </a>
      </div>
      <p className="sub">Compare strategies under the current policy. Replays issue no cluster commands.</p>
      <form
        className="grid-form"
        onSubmit={(e) => {
          e.preventDefault()
          run.mutate()
        }}
      >
        <label>
          Predictive horizon (minutes)
          <input
            type="number"
            min={5}
            max={1440}
            required
            disabled={run.isPending}
            value={minutes || ''}
            onChange={(e) => {
              setMinutes(Number(e.target.value))
              run.reset()
            }}
          />
        </label>
        <button disabled={run.isPending}>{run.isPending ? 'Simulating…' : 'Run simulation'}</button>
      </form>
      {run.error && <p role="alert">{run.error.message}</p>}
      {run.data && (
        <div className="scroll">
          <table aria-label="Strategy comparison">
            <thead>
              <tr>
                <th>Strategy</th>
                <th>Replica-hours</th>
                <th>Minutes above target</th>
                <th>Changes</th>
                <th>Peak replicas</th>
              </tr>
            </thead>
            <tbody>
              {run.data.map((r) => (
                <tr key={r.strategy}>
                  <td>{r.strategy}</td>
                  <td>{r.replicaHours.toFixed(2)}</td>
                  <td>{r.minutesAboveTarget}</td>
                  <td>{r.changes}</td>
                  <td>{r.peakReplicas}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
    </section>
  )
}

export function Simulation() {
  const { workload, clusters } = useFleet()
  const inventory = useQueries({
    queries: (clusters.data || []).map((c) => {
      const path = '/clusters/' + c.id + '/workloads'
      return { queryKey: [path], queryFn: () => get<Resource[]>(path) }
    }),
  })
  return (
    <>
      <SelectWorkload />
      {workload && <Scenario key={workload.id} workloadId={workload.id} />}
      {inventory.length > 0 && (
        <section className="panel stack">
          <h2>Fleet comparison</h2>
          <div className="scroll">
            <table aria-label="Fleet comparison">
              <thead>
                <tr>
                  <th>Cluster</th>
                  <th>Namespaces</th>
                  <th>Workloads</th>
                  <th>Replicas</th>
                  <th>CPU requested</th>
                  <th>Memory requested</th>
                </tr>
              </thead>
              <tbody>
                {inventory.map(({ data, error }, i) => (
                  <tr key={clusters.data![i].id}>
                    <td>{clusters.data![i].name}</td>
                    {data ? (
                      <>
                        <td>{new Set(data.map((w) => w.namespace)).size}</td>
                        <td>{data.length}</td>
                        <td>{data.reduce((a, w) => a + w.replicas, 0)}</td>
                        <td>{data.reduce((a, w) => a + w.cpuRequest * w.replicas, 0).toFixed(2)} cores</td>
                        <td>{data.reduce((a, w) => a + w.memoryRequest * w.replicas, 0).toFixed(1)} MiB</td>
                      </>
                    ) : (
                      <td colSpan={5}>{error?.message || 'Loading…'}</td>
                    )}
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </section>
      )}
    </>
  )
}

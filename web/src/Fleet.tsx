import { useMutation, useQueryClient } from '@tanstack/react-query'
import { ArrowRight, Boxes, CircleCheck, Layers3, Plus, Server } from 'lucide-react'
import { create } from 'zustand'
import { useState } from 'react'
import { send, useData, type User } from './api'

import type { Contract } from './api'
type Cluster = Omit<Contract<'Cluster'>, 'lastSeen'> & { lastSeen: string | null }
type Workload = Omit<Contract<'Spec'>, 'hpaMin' | 'hpaMax'> & {
  id: string
  hpaMin: number | null
  hpaMax: number | null
}

type Choice = { cluster?: string; workload?: string; select: (cluster: string, workload?: string) => void }
const useChoice = create<Choice>((set) => ({ select: (cluster, workload) => set({ cluster, workload }) }))

export function useFleet() {
  const clusters = useData<Cluster[]>('/clusters', true)
  const choice = useChoice()
  const cluster = clusters.data?.find((c) => c.id === choice.cluster) ?? clusters.data?.[0]
  const workloads = useData<Workload[]>(cluster ? '/clusters/' + cluster.id + '/workloads' : '', true)
  const workload = workloads.data?.find((w) => w.id === choice.workload) ?? workloads.data?.[0]
  return { clusters, cluster, workloads, workload, select: choice.select }
}

export function SelectWorkload() {
  const { clusters, cluster, workloads, workload, select } = useFleet()
  if (clusters.error || workloads.error)
    return <p role="alert">{(clusters.error || workloads.error)?.message}</p>
  if (clusters.isPending) return <p>Loading clusters…</p>
  if (!cluster) return <p>Connect a cluster in Infrastructure to get started.</p>
  return (
    <div className="row flex-wrap">
      <label className="picker">
        <Server />
        <select aria-label="Cluster" value={cluster.id} onChange={(e) => select(e.target.value)}>
          {clusters.data?.map((c) => (
            <option key={c.id} value={c.id}>
              {c.name}
              {c.demo && ' · Demo'}
            </option>
          ))}
        </select>
      </label>
      {workload ? (
        <label className="picker">
          <Boxes />
          <select
            aria-label="Workload"
            value={workload.id}
            onChange={(e) => select(cluster.id, e.target.value)}
          >
            {workloads.data?.map((w) => (
              <option key={w.id} value={w.id}>
                {w.namespace} / {w.name}
              </option>
            ))}
          </select>
        </label>
      ) : (
        <p className="sub">{workloads.isPending ? 'Loading workloads…' : 'Waiting for workloads'}</p>
      )}
    </div>
  )
}

function Create({ demo = false }: { demo?: boolean }) {
  const cache = useQueryClient()
  const select = useChoice((s) => s.select)
  const [name, setName] = useState('')
  const action = useMutation({
    mutationFn: () =>
      send<{ id: string; command?: string; token?: string }>(
        demo ? '/demo' : '/clusters',
        demo ? {} : { name },
      ),
    onSuccess: (data) => {
      if (data?.id) select(data.id)
      setName('')
      return cache.invalidateQueries({ queryKey: ['/clusters'] })
    },
  })
  return (
    <div className="stack">
      {demo ? (
        <button className="secondary" disabled={action.isPending} onClick={() => action.mutate()}>
          Load sample cluster <ArrowRight />
        </button>
      ) : (
        <form
          className="grid-form"
          onSubmit={(e) => {
            e.preventDefault()
            action.mutate()
          }}
        >
          <label>
            Cluster name
            <input
              required
              placeholder="production-east"
              value={name}
              onChange={(e) => setName(e.target.value)}
            />
          </label>
          <button disabled={action.isPending}>
            <Plus /> Register cluster
          </button>
        </form>
      )}
      {action.error && <p role="alert">{action.error.message}</p>}
      {action.data?.command && (
        <>
          <p>
            Save the one-time token below to /secure/token outside your checkout. It expires after 15 minutes.
          </p>

          {action.data.token && !action.data.command.includes(action.data.token) && (
            <code>{action.data.token}</code>
          )}
          <p>
            Confirm your kubectl context. Replace file paths with your CA, client certificate and PKCS#8 client
            key. Create the namespace if needed, then the secret.
          </p>
          <code>
            {
              'kubectl create namespace cloudscale\nkubectl -n cloudscale create secret generic cloudscale-agent --from-file=token=/secure/token --from-file=ca.crt=/secure/ca.crt --from-file=tls.crt=/secure/client.crt --from-file=tls.key=/secure/client.key'
            }
          </code>
          <p>
            Replace https://control.example with the HTTPS control plane origin and https://prometheus.example
            with your trusted Prometheus origin. From the repository root, run Helm and check for a heartbeat
            and workloads below.
          </p>
          <code>{action.data.command} --set-string prometheus=https://prometheus.example</code>
          <button className="secondary" onClick={() => action.reset()}>
            Hide instructions
          </button>
        </>
      )}
    </div>
  )
}

export function Fleet({ user }: { user: User }) {
  const { clusters, cluster, workloads, workload, select } = useFleet()
  const [show, setShow] = useState(false)
  const inventory = useData<Record<string, { name: string; namespace?: string }[]>>(
    cluster && !cluster.demo && user.scope === '*' ? '/clusters/' + cluster.id + '/inventory' : '',
    true,
  )
  const admin = user.role === 'ADMIN'
  return (
    <>
      {admin && (
        <section className="panel stack">
          <div className="row flex-wrap justify-between">
            <div>
              <h2>Connect a cluster</h2>
              <p className="sub">Install the read-only agent to discover your workloads.</p>
            </div>
            <button onClick={() => setShow(!show)}>
              {show ? (
                'Close'
              ) : (
                <>
                  <Plus /> Add cluster
                </>
              )}
            </button>
          </div>
          {show && <Create />}
          {!clusters.data?.some((c) => c.demo) && <Create demo />}
        </section>
      )}
      <SelectWorkload />
      {cluster && (
        <section className="panel stack">
          <div className="row flex-wrap justify-between">
            <h2 className="row">
              <Layers3 size={20} />
              {cluster.name}
            </h2>
            <span className="sub">
              {cluster.demo
                ? 'Sample data'
                : cluster.lastSeen
                  ? 'Last seen ' + new Date(cluster.lastSeen).toLocaleString()
                  : 'Awaiting agent heartbeat'}
            </span>
          </div>
          <div className="scroll">
            <table aria-label="Workloads">
              <thead>
                <tr>
                  <th>Workload</th>
                  <th>Kind</th>
                  <th>Namespace</th>
                  <th>Replicas</th>
                  <th>CPU request</th>
                  <th>Memory request</th>
                  <th>HPA bounds</th>
                </tr>
              </thead>
              <tbody>
                {workloads.data?.map((w) => (
                  <tr key={w.id}>
                    <td>
                      <button className="link" onClick={() => select(cluster.id, w.id)}>
                        {w.id === workload?.id && <CircleCheck />}
                        {w.name}
                      </button>
                    </td>
                    <td>{w.kind}</td>
                    <td>{w.namespace}</td>
                    <td>{w.replicas}</td>
                    <td>{w.cpuRequest} cores</td>
                    <td>{w.memoryRequest} MiB</td>
                    <td>{w.hpaMax ? (w.hpaMin ?? 1) + ' – ' + w.hpaMax : 'None'}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </section>
      )}
      {inventory.error && <p role="alert">{inventory.error.message}</p>}
      {Object.entries(inventory.data ?? {}).map(
        ([kind, rows]) =>
          Array.isArray(rows) && (
            <details key={kind} className="panel">
              <summary className="cursor-pointer capitalize">
                {kind} ({rows.length})
              </summary>
              <div className="scroll">
                <table aria-label={kind}>
                  <thead>
                    <tr>
                      <th>Name</th>
                      <th>Namespace</th>
                    </tr>
                  </thead>
                  <tbody>
                    {rows.map((r) => (
                      <tr key={r.namespace + '/' + r.name}>
                        <td>{r.name}</td>
                        <td>{r.namespace || '—'}</td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            </details>
          ),
      )}
    </>
  )
}

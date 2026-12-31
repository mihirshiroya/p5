import { lazy, Suspense, useState } from 'react'
import { Link } from 'react-router-dom'
import { Cpu, MemoryStick, Network, Boxes, ArrowUpRight, Radio, Layers3 } from 'lucide-react'
import { SelectWorkload, useFleet } from './Fleet'
import { Range, useSamples, type Sample } from './Telemetry'
const Plot = lazy(() => import('./Plot'))

const signals = [
  { key: 'cpu', name: 'CPU usage', color: '#684ce6', unit: 'cores', icon: Cpu },
  { key: 'memory', name: 'Memory', color: '#098c81', unit: 'MiB', icon: MemoryStick },
  { key: 'rps', name: 'Request rate', color: '#3975de', unit: 'req/s', icon: Network },
  { key: 'replicas', name: 'Replicas', color: '#c36c11', unit: 'pods', icon: Boxes },
] as const

function Spark({ id, values, color }: { id: string; values: number[]; color: string }) {
  if (values.length < 2) return null
  const min = Math.min(...values),
    max = Math.max(...values)
  const path = values
    .map(
      (v, i) =>
        (i ? 'L' : 'M') +
        (i * 100) / (values.length - 1 || 1) +
        ' ' +
        (28 - (24 * (v - min)) / (max - min || 1)),
    )
    .join(' ')
  return (
    <svg className="spark" aria-hidden="true" viewBox="0 0 100 38" preserveAspectRatio="none">
      <defs>
        <linearGradient id={id} x2="0%" y2="100%">
          <stop offset="0" stopColor={color} stopOpacity=".24" />
          <stop offset="1" stopColor={color} stopOpacity=".01" />
        </linearGradient>
      </defs>
      <path d={path + ' L100 38 H0Z'} fill={'url(#' + id + ')'} />
      <path d={path} stroke={color} fill="none" strokeWidth={2} vectorEffect="non-scaling-stroke" />
    </svg>
  )
}

function Monitoring({ data }: { data: Sample[] }) {
  const [index, setIndex] = useState(0)
  const { workload } = useFleet()
  const signal = signals[index]
  const last = data[data.length - 1]
  if (!workload) return null
  return (
    <>
      <section className="stats" aria-label="Latest metrics">
        {signals.map(({ key, name, color, icon: Icon, unit }, i) => (
          <button key={key} aria-pressed={i === index} className="panel stat" onClick={() => setIndex(i)}>
            <span className="row">
              <span className="glyph" style={{ color, background: color + '12' }}>
                <Icon />
              </span>
              {name}
            </span>
            <span className="row justify-between">
              <span>
                <strong>{last[key]?.toLocaleString(undefined, { maximumFractionDigits: 2 }) ?? '—'}</strong>{' '}
                {unit}
              </span>
              <Spark
                id={key}
                values={data
                  .slice(-28)
                  .map((v) => v[key])
                  .filter((v) => v !== null)}
                color={color}
              />
            </span>
          </button>
        ))}
      </section>
      <div className="overview-grid">
        <section className="panel stack">
          <div className="row justify-between flex-wrap">
            <h2>{signal.name}</h2>
            <Range />
          </div>
          <Suspense fallback={<p>Loading chart…</p>}>
            <Plot
              unit={signal.unit}
              series={[
                {
                  label: signal.name + ' (' + signal.unit + ')',
                  color: signal.color,
                  points: data.flatMap((v) =>
                    v[signal.key] === null ? [] : [[Date.parse(v.at), v[signal.key]!]],
                  ),
                },
              ]}
            />
          </Suspense>
        </section>
        <section className="panel summary">
          <h2>Workload details</h2>
          <div className="row mt-5">
            <span className="glyph">
              <Layers3 size={18} />
            </span>
            <div className="min-w-0 break-all">
              <strong>{workload.name}</strong>
              <p className="sub">{workload.kind}</p>
            </div>
          </div>
          <dl>
            <div>
              <dt>Namespace</dt>
              <dd>{workload.namespace}</dd>
            </div>
            <div>
              <dt>CPU request</dt>
              <dd>{workload.cpuRequest} cores</dd>
            </div>
            <div>
              <dt>Memory request</dt>
              <dd>{workload.memoryRequest} MiB</dd>
            </div>
            <div>
              <dt>HPA bounds</dt>
              <dd>{workload.hpaMax ? (workload.hpaMin ?? 1) + ' – ' + workload.hpaMax : 'None'}</dd>
            </div>
          </dl>
          <Link className="link row" to="/infrastructure">
            View infrastructure <ArrowUpRight size={16} />
          </Link>
        </section>
      </div>
      <section className="panel stack">
        <div className="row justify-between">
          <h2>Latest samples</h2>
          <Link className="link" to="/telemetry">
            View telemetry
          </Link>
        </div>
        <div className="scroll">
          <table aria-label="Latest metric samples">
            <thead>
              <tr>
                <th>Time</th>
                <th>CPU</th>
                <th>Memory</th>
                <th>Request rate</th>
                <th>Replicas</th>
              </tr>
            </thead>
            <tbody>
              {data
                .slice(-5)
                .reverse()
                .map((d) => (
                  <tr key={d.at}>
                    <td>{new Date(d.at).toLocaleString()}</td>
                    <td>{d.cpu.toFixed(2)} cores</td>
                    <td>{d.memory.toFixed(1)} MiB</td>
                    <td>{d.rps?.toFixed(1) ?? '—'} req/s</td>
                    <td>{d.replicas}</td>
                  </tr>
                ))}
            </tbody>
          </table>
        </div>
      </section>
    </>
  )
}

export function Overview() {
  const { clusters } = useFleet()
  const samples = useSamples()
  if (clusters.data?.length === 0)
    return (
      <section className="panel text-center">
        <img src="/fleet.svg" alt="" className="w-72 mx-auto" />
        <h2>Connect your first cluster</h2>
        <p className="sub">Ask an admin to install the agent or load sample data to explore your workspace.</p>
        <Link className="btn mt-6" to="/infrastructure">
          Infrastructure <ArrowUpRight />
        </Link>
      </section>
    )
  return (
    <>
      <div className="row flex-wrap justify-between">
        <SelectWorkload />
        {samples.data && (
          <span className="row text-sm text-slate-600">
            <Radio size={16} color="#078267" /> Refreshed {new Date(samples.dataUpdatedAt).toLocaleTimeString()}
          </span>
        )}
      </div>
      {samples.error && <p role="alert">{samples.error.message}</p>}
      {samples.data?.length ? (
        <Monitoring data={samples.data} />
      ) : (
        samples.isEnabled && (
          <section className="panel row justify-between">
            {samples.isPending ? 'Loading telemetry…' : 'No samples in range.'}
            <Range />
          </section>
        )
      )}
    </>
  )
}

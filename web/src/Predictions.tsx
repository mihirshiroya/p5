import { DriftPanel } from './Copilot'
import { lazy, Suspense, useState } from 'react'
import { useMutation } from '@tanstack/react-query'
import { Parameters, type Target } from './Benchmark'
import { SelectWorkload, useFleet } from './Fleet'
import { useSamples } from './Telemetry'
import { send, useData } from './api'
const Plot = lazy(() => import('./Plot'))

import type { Contract } from './api'
type Forecast = Contract<'Forecast'> & { target: Target }

function ForecastView({ f }: { f: Forecast }) {
  const samples = useSamples()
  const key = { CPU: 'cpu', MEMORY: 'memory', RPS: 'rps' } as const
  const time = Date.parse(f.asOf)
  const end = time + f.horizonMinutes * 60000
  const history =
    samples.data
      ?.filter((s) => Date.parse(s.at) <= time && s[key[f.target]] !== null)
      .map((s) => [Date.parse(s.at), s[key[f.target]]!]) ?? []
  const last = history.at(-1)
  return (
    <section className="panel stack">
      <h2>Demand at {new Date(end).toLocaleString()}</h2>
      <div className="grid-form">
        <div>
          <span className="sub">Median · P50</span>
          <h2>
            {f.p50.toFixed(2)} {f.unit}
          </h2>
        </div>
        <div>
          <span className="sub">Upper · P90</span>
          <h2>
            {f.p90.toFixed(2)} {f.unit}
          </h2>
        </div>
        <div>
          <span className="sub">P90 coverage</span>
          <h2>{f.windows ? (f.coverage * 100).toFixed(1) + '%' : 'Insufficient history'}</h2>
        </div>
      </div>
      {f.coldStart && (
        <p>Cold start · Only recommendations are available until sufficient history is collected.</p>
      )}
      {last && (
        <Suspense fallback={<p>Loading chart…</p>}>
          <Plot
            unit={f.unit}
            series={[
              { label: 'Actual', color: '#6349e8', points: history },
              { label: 'P50', color: '#098c81', points: [last, [end, f.p50]], dashed: true },
              { label: 'P90', color: '#c36c11', points: [last, [end, f.p90]], dashed: true },
            ]}
          />
        </Suspense>
      )}
      {samples.error && <p role="alert">{samples.error.message}</p>}
      <p className="sub">
        Forecast made as of {new Date(f.asOf).toLocaleString()}. Dashed lines connect the latest observation to
        each horizon estimate.
      </p>
      <p className="sub break-all">
        {f.modelVersion} · Schema {f.featureSchema} · Dataset {f.datasetVersion}
      </p>
    </section>
  )
}

function Generate({ id }: { id: string }) {
  const [target, setTarget] = useState<Target>('CPU')
  const [horizon, setHorizon] = useState(15)
  const query = useMutation({
    mutationFn: () => send<Forecast>('/workloads/' + id + '/forecasts', { target, horizonMinutes: horizon }),
  })
  return (
    <>
      <section className="panel stack">
        <h2>Forecast demand</h2>
        <div className="grid-form">
          <Parameters
            target={target}
            horizon={horizon}
            change={(t, h) => {
              setTarget(t)
              setHorizon(h)
              query.reset()
            }}
          />
          <button disabled={query.isPending} onClick={() => query.mutate()}>
            {query.isPending ? 'Forecasting…' : 'Run forecast'}
          </button>
        </div>
        {query.error && <p role="alert">{query.error.message}</p>}
      </section>
      {query.data && <ForecastView f={query.data} />}
    </>
  )
}

export function Predictions() {
  const { workload } = useFleet()
  return (
    <>
      <SelectWorkload />
      {workload && <Generate key={workload.id} id={workload.id} />}
    </>
  )
}

export function Models() {
  const models = useData<{ name: string; status: string; description: string }[]>('/models')
  return (
    <>
      <DriftPanel />
      {models.isPending && <p>Loading models…</p>}
      {models.error && <p role="alert">{models.error.message}</p>}
      {models.data?.map((m) => (
        <section key={m.name} className="panel">
          <h2>
            {m.name} · {m.status}
          </h2>
          <p className="sub">{m.description}</p>
        </section>
      ))}
      {models.data?.length === 0 && <p>No models registered yet.</p>}
    </>
  )
}

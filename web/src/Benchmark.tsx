import { useState } from 'react'
import { SelectWorkload, useFleet } from './Fleet'
import { useData } from './api'

type Score = {
  windows: number
  mae: number
  rmse: number
  wape: number | null
  pinball: number
  coverage: number
}
type Backtest = { datasetVersion: string; seasonalNaive: Score; holtWinters: Score }
export type Target = 'CPU' | 'MEMORY' | 'RPS'

export function Parameters({
  target,
  horizon,
  change,
}: {
  target: Target
  horizon: number
  change: (target: Target, horizon: number) => void
}) {
  return (
    <>
      <label>
        Signal
        <select value={target} onChange={(e) => change(e.target.value as Target, horizon)}>
          <option>CPU</option>
          <option value="MEMORY">Memory</option>
          <option value="RPS">Request rate</option>
        </select>
      </label>
      <label>
        Horizon
        <select value={horizon} onChange={(e) => change(target, Number(e.target.value))}>
          {[5, 15, 30, 60, 120, 360, 720, 1440].map((n) => (
            <option key={n} value={n}>
              {n < 60 ? n + ' min' : n / 60 + ' h'}
            </option>
          ))}
        </select>
      </label>
    </>
  )
}

export function Benchmark() {
  const { workload } = useFleet()
  const [target, setTarget] = useState<Target>('CPU')
  const [horizon, setHorizon] = useState(15)
  const report = useData<Backtest>(
    workload ? '/workloads/' + workload.id + '/backtest?target=' + target + '&horizonMinutes=' + horizon : '',
  )
  return (
    <>
      <SelectWorkload />
      {workload && (
        <section className="panel stack">
          <h2>Rolling backtest</h2>
          <div className="grid-form">
            <Parameters
              target={target}
              horizon={horizon}
              change={(t, h) => {
                setTarget(t)
                setHorizon(h)
              }}
            />
          </div>
          {report.isPending && <p role="status">Evaluating baseline models…</p>}
          {report.error && <p role="alert">{report.error.message}</p>}
          {report.data && (
            <>
              <p className="sub break-all">Dataset · {report.data.datasetVersion}</p>
              <div className="scroll">
                <table aria-label="Baseline accuracy">
                  <thead>
                    <tr>
                      <th>Model</th>
                      <th>Windows</th>
                      <th>MAE</th>
                      <th>RMSE</th>
                      <th>WAPE</th>
                      <th>Pinball loss</th>
                      <th>P90 coverage</th>
                    </tr>
                  </thead>
                  <tbody>
                    {(
                      [
                        ['Seasonal naive', report.data.seasonalNaive],
                        ['Holt-Winters', report.data.holtWinters],
                      ] as const
                    ).map(([name, s]) => (
                      <tr key={name}>
                        <td>{name}</td>
                        <td>{s.windows}</td>
                        {s.windows > 0 ? (
                          <>
                            <td>{s.mae.toFixed(3)}</td>
                            <td>{s.rmse.toFixed(3)}</td>
                            <td>{s.wape == null ? '—' : (s.wape * 100).toFixed(1) + '%'}</td>
                            <td>{s.pinball.toFixed(3)}</td>
                            <td>{(s.coverage * 100).toFixed(1)}%</td>
                          </>
                        ) : (
                          <td colSpan={5}>More history needed</td>
                        )}
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
              <p className="sub">
                Lower error and pinball loss indicate more accurate forecasts. P90 coverage measures the share
                of actual observations at or below the upper forecast.
              </p>
            </>
          )}
        </section>
      )}
    </>
  )
}

import { create } from 'zustand'
import { useData } from './api'
import { SelectWorkload, useFleet } from './Fleet'

import type { Contract } from './api'
export type Sample = Omit<Contract<'Point'>, 'rps'> & { rps: number | null }
export const useRange = create<{ minutes: number; change: (minutes: number) => void }>((set) => ({
  minutes: Number(localStorage.getItem('range')) || 60,
  change: (minutes) => {
    localStorage.setItem('range', String(minutes))
    set({ minutes })
  },
}))

export function useSamples() {
  const { workload } = useFleet()
  const { minutes } = useRange()
  return useData<Sample[]>(
    workload ? '/metrics/query?workloadId=' + workload.id + '&minutes=' + minutes : '',
    true,
  )
}

export function Range() {
  const { minutes, change } = useRange()
  return (
    <label className="w-auto">
      <select aria-label="Time range" value={minutes} onChange={(e) => change(Number(e.target.value))}>
        {[15, 60, 360, 1440].map((n) => (
          <option key={n} value={n}>
            Last {n < 60 ? n + ' minutes' : n === 60 ? 'hour' : n / 60 + ' hours'}
          </option>
        ))}
      </select>
    </label>
  )
}

export function Telemetry() {
  const samples = useSamples()
  const data = samples.data || []
  const last = data.at(-1)
  const deltas = data.slice(1).map((d, i) => (Date.parse(d.at) - Date.parse(data[i].at)) / 1000)
  return (
    <>
      <div className="row flex-wrap justify-between">
        <SelectWorkload />
        <Range />
      </div>
      {samples.error && <p role="alert">{samples.error.message}</p>}
      {samples.isEnabled && (
        <section className="panel stack">
          <h2>Collection quality</h2>
          {last ? (
            <>
              <div className="grid-form">
                <p>
                  <strong>{data.length}</strong> samples returned
                </p>
                <p>
                  <strong>{Math.max(0, ...deltas).toLocaleString()} s</strong> longest interval
                </p>
                <p>
                  Latest <strong>{new Date(last.at).toLocaleString()}</strong>
                </p>
              </div>
              <p className="sub">
                Intervals are calculated from displayed samples and may reflect downsampling.
              </p>
              <div className="scroll">
                <table aria-label="Most recent 100 metric samples">
                  <thead>
                    <tr>
                      <th>Time</th>
                      <th>CPU (cores)</th>
                      <th>Memory (MiB)</th>
                      <th>Requests/s</th>
                      <th>Replicas</th>
                    </tr>
                  </thead>
                  <tbody>
                    {data
                      .slice(-100)
                      .reverse()
                      .map((d) => (
                        <tr key={d.at}>
                          <td>{new Date(d.at).toLocaleString()}</td>
                          <td>{d.cpu.toFixed(3)}</td>
                          <td>{d.memory.toFixed(1)}</td>
                          <td>{d.rps?.toFixed(2) ?? '—'}</td>
                          <td>{d.replicas}</td>
                        </tr>
                      ))}
                  </tbody>
                </table>
              </div>
            </>
          ) : (
            <p>{samples.isPending ? 'Loading…' : 'No samples in this time range.'}</p>
          )}
        </section>
      )}
    </>
  )
}

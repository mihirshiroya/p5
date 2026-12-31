import { useState } from 'react'
import { useMutation } from '@tanstack/react-query'
import { SelectWorkload, useFleet } from './Fleet'
import { send, useData } from './api'

type Reply = { answer: string; sources: string[] }
type Drift = {
  fingerprint: string
  referenceMinutes: number
  recentMinutes: number
  meanShift: number
  standardizedShift: number
  retrainSuggested: boolean
}

function Ask({ workloadId }: { workloadId: string }) {
  const [text, setText] = useState('')
  const ask = useMutation({
    mutationFn: (question: string) => send<Reply>('/copilot', { question, workloadId }),
  })
  return (
    <section className="panel stack">
      <h2>Read-only assistant</h2>
      <form
        className="stack"
        onSubmit={(e) => {
          e.preventDefault()
          ask.mutate(text.trim())
        }}
      >
        <label>
          Question
          <textarea
            rows={3}
            value={text}
            onChange={(e) => setText(e.target.value)}
            maxLength={500}
            required
            placeholder="What is driving the cost of this workload?"
          />
        </label>
        <div>
          <button disabled={ask.isPending || !text.trim()}>
            {ask.isPending ? 'Checking sources…' : 'Ask copilot'}
          </button>
        </div>
      </form>
      {ask.error && <p role="alert">{ask.error.message}</p>}
      {ask.data && (
        <div className="stack" role="status">
          <strong>{ask.variables}</strong>
          <p className="whitespace-pre-wrap">{ask.data.answer}</p>
          <details open>
            <summary>Sources</summary>
            <ul>
              {ask.data.sources.map((s, i) => (
                <li key={i} className="sub">
                  {s}
                </li>
              ))}
            </ul>
          </details>
        </div>
      )}
    </section>
  )
}

export function Copilot() {
  const { workload } = useFleet()
  return (
    <>
      <SelectWorkload />
      {workload && <Ask workloadId={workload.id} key={workload.id} />}
    </>
  )
}

export function DriftPanel() {
  const { workload } = useFleet()
  const [target, setTarget] = useState('CPU')
  const { data, error } = useData<Drift>(
    workload ? '/workloads/' + workload.id + '/drift?target=' + target : '',
  )
  return (
    <>
      <SelectWorkload />
      {workload && (
        <section className="panel stack">
          <div className="row justify-between flex-wrap">
            <h2>Distribution drift</h2>
            <label>
              <select value={target} aria-label="Signal" onChange={(e) => setTarget(e.target.value)}>
                <option>CPU</option>
                <option>MEMORY</option>
                <option>RPS</option>
              </select>
            </label>
          </div>
          {error && <p role="alert">{error.message}</p>}
          {data && (
            <>
              <strong>
                {data.fingerprint} ·{' '}
                {data.retrainSuggested ? 'Retraining suggested' : 'No retraining suggested'}
              </strong>
              <p className="sub">
                Recent {data.recentMinutes} minutes compared with a {data.referenceMinutes} minute reference.
              </p>
              <p>
                Mean shift {data.meanShift.toFixed(3)} · Standardised shift {data.standardizedShift.toFixed(3)}
              </p>
            </>
          )}
        </section>
      )}
    </>
  )
}

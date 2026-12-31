import { Freeze, Review } from './Decisions'
import { useForm } from 'react-hook-form'
import { useMutation, useQueryClient } from '@tanstack/react-query'
import { z } from 'zod'
import { SelectWorkload, useFleet } from './Fleet'
import { send, useData, type User } from './api'

const schema = z
  .object({
    min: z.number().int().positive(),
    max: z.number().int().positive(),
    target: z.number().positive().max(1),
    cpuRequest: z.number().positive(),
    safeRps: z.number().positive(),
    cooldownMinutes: z.number().int().nonnegative(),
    stepUp: z.number().int().min(1).max(4),
    mode: z.enum(['OBSERVE', 'RECOMMEND']),
  })
  .refine((value) => value.min <= value.max, 'Minimum cannot exceed maximum')
type Policy = z.infer<typeof schema>
export type Recommendation = {
  id: string
  workloadId: string
  desired: number
  action: string
  approvable: boolean
  reasons: string[]
  expiresAt: string
  status: string
  at: string
}

function Edit({ policy, path, canEdit }: { policy: Policy; path: string; canEdit: boolean }) {
  const client = useQueryClient()
  const { register, handleSubmit } = useForm<Policy>({ defaultValues: policy })
  const update = useMutation({
    mutationFn: (data: Policy) => send(path, schema.parse(data), 'PUT'),
    onSuccess: () => client.invalidateQueries({ queryKey: [path] }),
  })
  return (
    <form
      className="stack"
      onSubmit={handleSubmit((data) => update.mutate(data))}
      onChange={() => {
        if (update.isSuccess) update.reset()
      }}
    >
      <fieldset className="grid-form" disabled={!canEdit || update.isPending}>
        <label>
          Mode
          <select {...register('mode')}>
            <option value="OBSERVE">Observe</option>
            <option value="RECOMMEND">Recommend</option>
          </select>
        </label>
        {(
          [
            ['min', 'Minimum pods', 1, 1],
            ['max', 'Maximum pods', 1, 1],
            ['target', 'CPU target (0–1)', 0.001, 0.001, 1],
            ['cpuRequest', 'CPU cores per pod', 0.001, 0.001],
            ['safeRps', 'Safe requests/s per pod', 0.001, 0.001],
            ['cooldownMinutes', 'Cooldown (min)', 0, 1],
            ['stepUp', 'Step limit', 1, 1, 4],
          ] as const
        ).map(([name, label, min, step, max]) => (
          <label key={name}>
            {label}
            <input
              required
              type="number"
              min={min}
              max={max}
              step={step}
              {...register(name, { valueAsNumber: true })}
            />
          </label>
        ))}
      </fieldset>
      {update.error && <p role="alert">{update.error.message}</p>}
      {canEdit && (
        <div className="row">
          <button disabled={update.isPending}>Save policy</button>
          {update.isSuccess && <span role="status">Policy saved</span>}
        </div>
      )}
    </form>
  )
}

function Rules({ id, canEdit, canEvaluate }: { id: string; canEdit: boolean; canEvaluate: boolean }) {
  const client = useQueryClient()
  const path = '/workloads/' + id + '/policy'
  const policy = useData<Policy>(path)
  const queue = useData<Recommendation[]>('/recommendations', true)
  const rows = queue.data?.filter((r) => r.workloadId === id)
  const evaluate = useMutation({
    mutationFn: () => send('/workloads/' + id + '/recommendations'),
    onSuccess: () => client.invalidateQueries({ queryKey: ['/recommendations'] }),
  })
  return (
    <>
      <section className="panel stack">
        <h2>Scaling policy</h2>
        {policy.error && <p role="alert">{policy.error.message}</p>}
        {policy.data && <Edit policy={policy.data} path={path} canEdit={canEdit} />}
      </section>
      <div className="row justify-between flex-wrap">
        <h2>Recommendations</h2>
        {canEvaluate && (
          <button onClick={() => evaluate.mutate()} disabled={evaluate.isPending}>
            Evaluate policy
          </button>
        )}
      </div>
      {evaluate.error && <p role="alert">{evaluate.error.message}</p>}
      {queue.error && <p role="alert">{queue.error.message}</p>}
      {rows?.length === 0 && <p className="sub">No recommendations yet for this workload.</p>}
      {rows?.map((row) => (
        <article className="panel stack" key={row.id}>
          <div className="row justify-between flex-wrap">
            <h2>
              {row.action} · {row.desired} replicas
            </h2>
            <strong>{row.status}</strong>
          </div>
          <ul>
            {row.reasons.map((reason, i) => (
              <li key={i}>{reason}</li>
            ))}
          </ul>
          <p className="sub">
            Created {new Date(row.at).toLocaleString()} · Expires {new Date(row.expiresAt).toLocaleString()}
          </p>
          {canEdit && <Review row={row} />}
        </article>
      ))}
    </>
  )
}

export function Scaling({ user }: { user: User }) {
  const { workload } = useFleet()
  const canEdit = ['ADMIN', 'SRE'].includes(user.role)
  return (
    <>
      {canEdit && user.scope === '*' && <Freeze />}
      <SelectWorkload />
      {workload && (
        <Rules
          key={workload.id}
          id={workload.id}
          canEdit={canEdit}
          canEvaluate={canEdit || user.role === 'DEVELOPER'}
        />
      )}
    </>
  )
}

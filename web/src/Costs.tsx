import { useForm } from 'react-hook-form'
import { useMutation, useQueryClient } from '@tanstack/react-query'
import { SelectWorkload, useFleet } from './Fleet'
import { send, useData, type User } from './api'

type Estimate = {
  hours: number
  cpuCost: number
  memoryCost: number
  total: number
  estimatedSavings: number
  suggestedCpu: number
  suggestedMemoryMiB: number
  confidence: string
  assumptions: string
}
type Pricing = { cpuHourPrice: number; gibHourPrice: number; budget: number }
const usd = new Intl.NumberFormat('en-US', { style: 'currency', currency: 'USD', maximumFractionDigits: 4 })

function PriceBook({ initial, canEdit }: { initial: Pricing; canEdit: boolean }) {
  const { register, handleSubmit } = useForm({ defaultValues: initial })
  const client = useQueryClient()
  const save = useMutation({
    mutationFn: (data: Pricing) => send('/pricing', data, 'PUT'),
    onSuccess: () =>
      client.invalidateQueries({
        predicate: (q) => q.queryKey[0] === '/pricing' || String(q.queryKey[0]).startsWith('/costs?'),
      }),
  })
  return (
    <form
      className="panel stack"
      onSubmit={handleSubmit((data) => save.mutate(data))}
      onChange={() => {
        if (save.isSuccess) save.reset()
      }}
    >
      <h2>Organisation price book · USD</h2>
      <fieldset disabled={!canEdit || save.isPending} className="grid-form">
        {(
          [
            ['cpuHourPrice', 'Per CPU core-hour'],
            ['gibHourPrice', 'Per GiB-hour'],
            ['budget', 'Monthly budget'],
          ] as const
        ).map(([field, label]) => (
          <label key={field}>
            {label}
            <input required type="number" min="0" step="any" {...register(field, { valueAsNumber: true })} />
          </label>
        ))}
        {canEdit && <button>Save prices</button>}
      </fieldset>
      {save.error && <p role="alert">{save.error.message}</p>}
      {save.isSuccess && <p role="status">Price book updated</p>}
    </form>
  )
}

export function Costs({ user }: { user: User }) {
  const { workload } = useFleet()
  const estimate = useData<Estimate>(workload ? '/costs?workloadId=' + workload.id : '')
  const pricing = useData<Pricing>('/pricing')
  const e = estimate.data
  return (
    <>
      <SelectWorkload />
      {estimate.error && <p role="alert">{estimate.error.message}</p>}
      {workload && estimate.isPending && <p>Calculating costs…</p>}
      {e && (
        <>
          <section className="panel stack">
            <h2>Estimated spend · {e.hours.toLocaleString()} replica-hours</h2>
            <div className="grid-form">
              {(
                [
                  ['CPU', e.cpuCost],
                  ['Memory', e.memoryCost],
                  ['Total cost', e.total],
                  ['Potential savings', e.estimatedSavings],
                ] as const
              ).map(([label, value]) => (
                <div key={label}>
                  <p className="sub">{label}</p>
                  <strong className="text-2xl">{usd.format(value)}</strong>
                </div>
              ))}
            </div>
            <div aria-hidden="true" className="h-3 rounded-full bg-teal-600 overflow-hidden">
              <div
                className="h-full bg-violet-600"
                style={{ width: (e.total ? (e.cpuCost / e.total) * 100 : 0) + '%' }}
              />
            </div>
            <div className="row">
              <span className="text-violet-800">● CPU</span>
              <span className="text-teal-800">● Memory</span>
            </div>
          </section>
          <section className="panel stack">
            <h2>Suggested requests per pod</h2>
            <p>
              {e.suggestedCpu.toFixed(3)} CPU cores · {e.suggestedMemoryMiB} MiB memory · Confidence{' '}
              {e.confidence}
            </p>
            <p className="sub">{e.assumptions}</p>
          </section>
        </>
      )}
      {pricing.error && <p role="alert">{pricing.error.message}</p>}
      {pricing.data && <PriceBook initial={pricing.data} canEdit={['ADMIN', 'FINOPS'].includes(user.role)} />}
    </>
  )
}

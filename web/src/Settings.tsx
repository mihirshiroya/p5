import { useState } from 'react'
import { useMutation } from '@tanstack/react-query'
import { send, useData, type User } from './api'

export function Settings({ user }: { user: User }) {
  const members = useData<User[]>('/members')
  return (
    <>
      <section className="panel">
        <h2>Members</h2>
        {members.error ? (
          <p role="alert">{members.error.message}</p>
        ) : (
          <div className="scroll">
            <table aria-label="Members">
              <thead>
                <tr>
                  <th>Name</th>
                  <th>Email</th>
                  <th>Role</th>
                </tr>
              </thead>
              <tbody>
                {members.data?.map((m) => (
                  <tr key={m.email}>
                    <td>{m.name}</td>
                    <td>{m.email}</td>
                    <td>{m.role}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </section>
      {user.role === 'ADMIN' && (
        <>
          <Issue invite />
          <Issue />
        </>
      )}
    </>
  )
}

function Issue({ invite = false }) {
  const action = useMutation({
    mutationFn: (form: HTMLFormElement) =>
      send<{ token: string }>(invite ? '/invitations' : '/keys', Object.fromEntries(new FormData(form))),
  })
  return (
    <section className="panel stack">
      <h2>{invite ? 'Invite a member' : 'Rotate read-only API key'}</h2>
      {!invite && <p>Generating a key replaces any existing key for this scope. The new key lasts 30 days.</p>}
      <form
        className="grid-form"
        onSubmit={(e) => {
          e.preventDefault()
          action.mutate(e.currentTarget)
        }}
      >
        {invite && (
          <>
            <label>
              Email
              <input required type="email" name="email" />
            </label>
            <label>
              Role
              <select name="role">
                {['VIEWER', 'DEVELOPER', 'AUDITOR', 'SRE', 'FINOPS', 'ADMIN'].map((role) => (
                  <option key={role}>{role}</option>
                ))}
              </select>
            </label>
          </>
        )}
        <label>
          Scope
          <input required name="scope" defaultValue="*" />
        </label>
        <button disabled={action.isPending}>{invite ? 'Create invitation' : 'Generate key'}</button>
      </form>
      {action.error && <p role="alert">{action.error.message}</p>}
      {action.data && (
        <div className="stack">
          <p>Save this token securely. It will only be shown once.</p>
          <code>{action.data.token}</code>
          <button className="secondary" onClick={() => action.reset()}>
            Hide token
          </button>
        </div>
      )}
    </section>
  )
}

type Entry = { at: string; actor: string; action: string; detail: string }
export function Audit() {
  const log = useData<Entry[]>('/audit-logs', true)
  const [term, setTerm] = useState('')
  const rows =
    log.data?.filter((row) => Object.values(row).join(' ').toLowerCase().includes(term.toLowerCase())) ?? []
  return (
    <section className="panel stack">
      <div className="row">
        <input
          aria-label="Search audit log"
          placeholder="Search audit log"
          type="search"
          value={term}
          onChange={(e) => setTerm(e.target.value)}
        />
        <a
          download="audit.json"
          className="btn secondary"
          href={'data:application/json;charset=utf-8,' + encodeURIComponent(JSON.stringify(rows))}
        >
          Export
        </a>
      </div>
      {log.error ? (
        <p role="alert">{log.error.message}</p>
      ) : !rows.length ? (
        <p>{log.isPending ? 'Loading…' : 'No matching activity'}</p>
      ) : (
        <div className="scroll">
          <table aria-label="Audit log">
            <thead>
              <tr>
                <th>Time</th>
                <th>Actor</th>
                <th>Action</th>
                <th>Details</th>
              </tr>
            </thead>
            <tbody>
              {rows.map((r, i) => (
                <tr key={i}>
                  <td>{new Date(r.at).toLocaleString()}</td>
                  <td>{r.actor}</td>
                  <td>{r.action}</td>
                  <td>{r.detail}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
    </section>
  )
}

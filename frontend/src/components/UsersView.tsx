import { useRef, useState, type FormEvent } from 'react'
import { users, type Me, type Role, type User } from '../api'
import { ago, errorText, initial, time } from '../format'
import { usePoll } from '../hooks'
import { Confirm, Modal, type Notify } from './ui'

/** Admins: every account, its role and whether it may sign in. */
export default function UsersView({ me, notify }: { me: Me; notify: Notify }) {
  const list = usePoll(users.list, [])
  const [adding, setAdding] = useState(false)
  const [resetting, setResetting] = useState<User | null>(null)
  const [removing, setRemoving] = useState<User | null>(null)
  const [pending, setPending] = useState(false)

  async function act(action: () => Promise<unknown>, message: string) {
    setPending(true)
    try {
      await action()
      notify(message)
    } catch (e) {
      notify(errorText(e), 'bad')
    } finally {
      await list.refresh()
      setPending(false)
    }
  }

  return (
    <div className="page">
      <div className="card list">
        <div className="list-head">
          <span className="list-title">Accounts</span>
          <span className="muted small">{list.data ? `${list.data.length} total` : ''}</span>
          <div className="spacer" />
          <button className="primary" onClick={() => setAdding(true)}>
            + Add account
          </button>
        </div>
        {list.error && <div className="banner bad">{list.error}</div>}
        <div className="table-wrap">
          <table className="data-table">
            <thead>
              <tr>
                <th>Name</th>
                <th>Username</th>
                <th>Email</th>
                <th>Role</th>
                <th>Status</th>
                <th>Last sign-in</th>
                <th>Created</th>
                <th />
              </tr>
            </thead>
            <tbody>
              {list.data?.map((u) => {
                const self = u.id === me.id
                return (
                  <tr key={u.id}>
                    <td>
                      <span className="avatar small" style={{ marginRight: 10 }}>
                        {initial(u.displayName)}
                      </span>
                      <b>{u.displayName}</b>
                      {self && <span className="faint"> (you)</span>}
                    </td>
                    <td>
                      <code>{u.username}</code>
                    </td>
                    <td className="muted">{u.email}</td>
                    <td>
                      <select className="status-select" value={u.role} disabled={pending} aria-label={`Role of ${u.username}`} onChange={(e) => act(() => users.setRole(u.id, e.target.value as Role), `${u.username} is now ${e.target.value.toLowerCase()}`)}>
                        <option value="USER">user</option>
                        <option value="ADMIN">admin</option>
                      </select>
                    </td>
                    <td>{!u.enabled ? <span className="badge bad">disabled</span> : u.locked ? <span className="badge warn">locked</span> : <span className="badge ok">active</span>}</td>
                    <td className="when">{ago(u.lastLoginAt)}</td>
                    <td className="when">{time(u.createdAt)}</td>
                    <td style={{ textAlign: 'right', whiteSpace: 'nowrap' }}>
                      {!self && (
                        <button className="tiny" disabled={pending} onClick={() => act(() => users.setEnabled(u.id, !u.enabled || u.locked), u.enabled && !u.locked ? `${u.username} disabled and signed out` : `${u.username} can sign in again`)}>
                          {u.enabled && !u.locked ? 'Disable' : u.locked && u.enabled ? 'Unlock' : 'Enable'}
                        </button>
                      )}{' '}
                      <button className="tiny" onClick={() => setResetting(u)}>
                        Reset password
                      </button>{' '}
                      {!self && (
                        <button className="tiny danger" onClick={() => setRemoving(u)}>
                          Delete
                        </button>
                      )}
                    </td>
                  </tr>
                )
              })}
            </tbody>
          </table>
        </div>
        <div className="status-line">The account id (not the username) is the "sub" apps receive. Disabling signs the person out of Heimdall at once; apps keep their own sessions until their tokens expire.</div>
      </div>

      {adding && <AddUser onClose={() => setAdding(false)} onDone={async (name) => { await list.refresh(); notify(`Added ${name}`) }} />}
      {resetting && <ResetPassword user={resetting} onClose={() => setResetting(null)} onDone={() => notify(`Password of ${resetting.username} changed`)} />}
      {removing && (
        <Confirm
          title={`Delete ${removing.username}?`}
          action="Delete account"
          typeToConfirm={removing.username}
          onClose={() => setRemoving(null)}
          onConfirm={async () => {
            await users.remove(removing.id)
            await list.refresh()
            notify(`Deleted ${removing.username}`)
          }}
        >
          <p>The account, its consents and tokens go, and so do the apps it registered.</p>
        </Confirm>
      )}
    </div>
  )
}

function AddUser({ onClose, onDone }: { onClose: () => void; onDone: (name: string) => Promise<void> }) {
  const [username, setUsername] = useState('')
  const [email, setEmail] = useState('')
  const [displayName, setDisplayName] = useState('')
  const [role, setRole] = useState<Role>('USER')
  const ref = useRef<HTMLInputElement>(null)
  const [error, setError] = useState('')
  const [pending, setPending] = useState(false)

  async function submit(e: FormEvent) {
    e.preventDefault()
    const pw = ref.current?.value ?? ''
    if (ref.current) ref.current.value = ''
    setPending(true)
    setError('')
    try {
      await users.create(username.trim(), email.trim(), displayName.trim(), pw, role)
      await onDone(username.trim())
      onClose()
    } catch (err) {
      setError(errorText(err))
      setPending(false)
    }
  }

  return (
    <Modal title="Add account" onClose={onClose}>
      <form className="modal-form" onSubmit={submit}>
        <label className="field">
          Name
          <input autoFocus value={displayName} onChange={(e) => setDisplayName(e.target.value)} required maxLength={100} disabled={pending} />
        </label>
        <div className="field-row">
          <label className="field">
            Username
            <input value={username} onChange={(e) => setUsername(e.target.value.toLowerCase())} required pattern="[a-z0-9][a-z0-9._\-]{2,39}" spellCheck={false} disabled={pending} />
          </label>
          <label className="field">
            Role
            <select value={role} onChange={(e) => setRole(e.target.value as Role)} disabled={pending}>
              <option value="USER">user</option>
              <option value="ADMIN">admin</option>
            </select>
          </label>
        </div>
        <label className="field">
          Email
          <input type="email" value={email} onChange={(e) => setEmail(e.target.value)} required disabled={pending} />
        </label>
        <label className="field">
          Password <span className="hint">at least 10 characters</span>
          <input type="password" ref={ref} required minLength={10} autoComplete="new-password" disabled={pending} />
        </label>
        {error && <div className="banner bad">{error}</div>}
        <div className="modal-actions">
          <button type="button" onClick={onClose}>
            Cancel
          </button>
          <button className="primary" type="submit" disabled={pending}>
            {pending ? 'Adding…' : 'Add account'}
          </button>
        </div>
      </form>
    </Modal>
  )
}

function ResetPassword({ user, onClose, onDone }: { user: User; onClose: () => void; onDone: () => void }) {
  const ref = useRef<HTMLInputElement>(null)
  const [error, setError] = useState('')
  const [pending, setPending] = useState(false)
  async function submit(e: FormEvent) {
    e.preventDefault()
    const pw = ref.current?.value ?? ''
    if (ref.current) ref.current.value = ''
    setPending(true)
    try {
      await users.setPassword(user.id, pw)
      onDone()
      onClose()
    } catch (err) {
      setError(errorText(err))
      setPending(false)
    }
  }
  return (
    <Modal title={`New password for ${user.username}`} sub="Also lifts a lock after wrong passwords" onClose={onClose}>
      <form className="modal-form" onSubmit={submit}>
        <label className="field">
          New password <span className="hint">at least 10 characters</span>
          <input type="password" ref={ref} autoFocus required minLength={10} autoComplete="new-password" disabled={pending} />
        </label>
        {error && <div className="banner bad">{error}</div>}
        <div className="modal-actions">
          <button type="button" onClick={onClose}>
            Cancel
          </button>
          <button className="primary" type="submit" disabled={pending}>
            Set password
          </button>
        </div>
      </form>
    </Modal>
  )
}

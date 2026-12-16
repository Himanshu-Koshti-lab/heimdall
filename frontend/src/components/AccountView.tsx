import { useRef, useState, type FormEvent } from 'react'
import { account, type Me } from '../api'
import { ago, errorText, initial, time } from '../format'
import { usePoll } from '../hooks'
import { Confirm, type Notify } from './ui'

export function AccountView({ me, onMe, notify }: { me: Me; onMe: (m: Me) => void; notify: Notify }) {
  const [displayName, setDisplayName] = useState(me.displayName)
  const [email, setEmail] = useState(me.email)
  const [saving, setSaving] = useState(false)
  const currentRef = useRef<HTMLInputElement>(null)
  const nextRef = useRef<HTMLInputElement>(null)
  const [pwError, setPwError] = useState('')
  const [pwPending, setPwPending] = useState(false)

  async function saveProfile(e: FormEvent) {
    e.preventDefault()
    setSaving(true)
    try {
      onMe(await account.update(displayName.trim(), email.trim()))
      notify('Profile saved. Apps see the change at your next sign-in to them.')
    } catch (err) {
      notify(errorText(err), 'bad')
    } finally {
      setSaving(false)
    }
  }

  async function changePassword(e: FormEvent) {
    e.preventDefault()
    const current = currentRef.current?.value ?? ''
    const next = nextRef.current?.value ?? ''
    if (currentRef.current) currentRef.current.value = ''
    if (nextRef.current) nextRef.current.value = ''
    setPwPending(true)
    setPwError('')
    try {
      await account.changePassword(current, next)
      notify('Password changed')
    } catch (err) {
      setPwError(errorText(err))
    } finally {
      setPwPending(false)
    }
  }

  return (
    <div className="page">
      <div className="card profile-head">
        <span className="avatar big">{initial(me.displayName)}</span>
        <div>
          <div className="profile-name">{me.displayName}</div>
          <div className="muted">
            {me.username} · {me.email}
          </div>
          <div className="faint small">
            Member since {time(me.createdAt)} · last sign-in {ago(me.lastLoginAt)}
          </div>
        </div>
      </div>
      <div className="grid-2 even">
        <form className="card" onSubmit={saveProfile}>
          <div className="card-head">
            <span className="card-title">Profile</span>
            <span className="card-sub">what apps see with the profile and email scopes</span>
          </div>
          <div className="card-body modal-form">
            <label className="field">
              Name
              <input value={displayName} onChange={(e) => setDisplayName(e.target.value)} required maxLength={100} disabled={saving} />
            </label>
            <label className="field">
              Email
              <input type="email" value={email} onChange={(e) => setEmail(e.target.value)} required disabled={saving} />
            </label>
            <label className="field">
              Username <span className="hint">cannot change</span>
              <input value={me.username} disabled />
            </label>
            <div className="form-actions">
              <button className="primary" type="submit" disabled={saving || (displayName === me.displayName && email === me.email)}>
                {saving ? 'Saving…' : 'Save profile'}
              </button>
            </div>
          </div>
        </form>
        <form className="card" onSubmit={changePassword}>
          <div className="card-head">
            <span className="card-title">Password</span>
            <span className="card-sub">sent encrypted, stored as a bcrypt hash</span>
          </div>
          <div className="card-body modal-form">
            <label className="field">
              Current password
              <input type="password" ref={currentRef} required autoComplete="current-password" disabled={pwPending} />
            </label>
            <label className="field">
              New password <span className="hint">at least 10 characters</span>
              <input type="password" ref={nextRef} required minLength={10} autoComplete="new-password" disabled={pwPending} />
            </label>
            {pwError && <div className="banner bad">{pwError}</div>}
            <div className="form-actions">
              <button className="primary" type="submit" disabled={pwPending}>
                {pwPending ? 'Changing…' : 'Change password'}
              </button>
            </div>
          </div>
        </form>
      </div>
    </div>
  )
}

export function ConnectedView({ notify }: { notify: Notify }) {
  const list = usePoll(account.apps, [])
  const [revoking, setRevoking] = useState<{ clientId: string; name: string; consented: boolean } | null>(null)
  return (
    <div className="page">
      {list.error && <div className="banner bad">{list.error}</div>}
      {list.data?.length === 0 && (
        <div className="card empty">
          No apps yet. When you use "Sign in with Heimdall" to sign in to an app, it shows up here, and you can take the access back.
        </div>
      )}
      <div className="app-grid">
        {list.data?.map((a) => (
          <div key={a.clientId} className="card app-card">
            <div className="app-card-head">
              <span className="avatar">{initial(a.name)}</span>
              <div className="app-card-title">
                <b>{a.name}</b>
                <div className="faint small">
                  <code>{a.clientId}</code>
                </div>
              </div>
            </div>
            <div className="muted small">Can see:</div>
            <div className="chips">
              {a.scopes.map((s) => (
                <span key={s} className="chip">
                  {s}
                </span>
              ))}
            </div>
            <div className="faint small">Last sign-in {ago(a.lastSignIn)}</div>
            {!a.consented && (
              <div className="faint small" title="Its owner set it not to ask for consent, as for an organisation's own apps">
                <span className="tag">trusted</span> signs you in without a consent page
              </div>
            )}
            <div className="app-card-actions">
              {a.homepage && (
                <a className="button-link" href={a.homepage} target="_blank" rel="noreferrer">
                  Open ↗
                </a>
              )}
              <button className="danger" onClick={() => setRevoking({ clientId: a.clientId, name: a.name, consented: a.consented })}>
                Remove access
              </button>
            </div>
          </div>
        ))}
      </div>
      {revoking && (
        <Confirm
          title={`Remove ${revoking.name}'s access?`}
          action="Remove access"
          onClose={() => setRevoking(null)}
          onConfirm={async () => {
            await account.revoke(revoking.clientId)
            await list.refresh()
            notify(revoking.consented ? `${revoking.name} can no longer use your account; it asks again at your next sign-in` : `${revoking.name} is signed out of your account`)
          }}
        >
          <p>
            Its refresh tokens stop working now. Access tokens it already holds run out within minutes.{' '}
            {revoking.consented
              ? `Next time you sign in to ${revoking.name}, Heimdall asks for your consent again.`
              : `${revoking.name} does not ask for consent, so signing in to it again connects it again without asking.`}
          </p>
        </Confirm>
      )}
    </div>
  )
}

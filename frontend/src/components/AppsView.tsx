import { useState, type FormEvent } from 'react'
import { clients, type Client, type ClientSpec, type Me } from '../api'
import { errorText, initial, time } from '../format'
import { usePoll } from '../hooks'
import { Confirm, Modal, type Notify } from './ui'

/** Registered apps: yours, or all of them for admins. */
export default function AppsView({ me, notify }: { me: Me; notify: Notify }) {
  const admin = me.role === 'ADMIN'
  const list = usePoll(clients.list, [])
  const [editing, setEditing] = useState<Client | 'new' | null>(null)
  const [secret, setSecret] = useState<Client | null>(null)
  const [removing, setRemoving] = useState<Client | null>(null)
  const [rotating, setRotating] = useState<Client | null>(null)

  return (
    <div className="page">
      <div className="card list">
        <div className="list-head">
          <span className="list-title">{admin ? 'All apps' : 'Your apps'}</span>
          <span className="muted small">{list.data ? `${list.data.length} registered` : ''}</span>
          <div className="spacer" />
          <button className="primary" onClick={() => setEditing('new')}>
            + Register app
          </button>
        </div>
        {list.error && <div className="banner bad">{list.error}</div>}
        <div className="table-wrap">
          <table className="data-table">
            <thead>
              <tr>
                <th>App</th>
                <th>Client id</th>
                <th>Type</th>
                <th>Scopes</th>
                <th>Users</th>
                {admin && <th>Owner</th>}
                <th>Created</th>
                <th />
              </tr>
            </thead>
            <tbody>
              {list.data?.map((c) => (
                <tr key={c.id} className="row clickable" onClick={() => setEditing(c)}>
                  <td>
                    <span className="avatar small" style={{ marginRight: 10 }}>
                      {initial(c.name)}
                    </span>
                    <b>{c.name}</b>
                    {c.builtIn && <span className="tag" style={{ marginLeft: 8 }}>built in</span>}
                  </td>
                  <td>
                    <code>{c.clientId}</code>
                  </td>
                  <td>
                    <span className={`tag ${c.type === 'confidential' ? 'accent' : ''}`} title={c.type === 'confidential' ? 'Server-side app with a client secret' : 'Browser or mobile app: no secret, PKCE'}>
                      {c.type}
                    </span>
                    {c.grantTypes.includes('client_credentials') && <span className="tag" style={{ marginLeft: 6 }}>m2m</span>}
                  </td>
                  <td className="muted">{c.scopes.join(' ')}</td>
                  <td>{c.connectedUsers}</td>
                  {admin && <td className="muted">{c.ownerUsername ?? 'Heimdall'}</td>}
                  <td className="when">{time(c.createdAt)}</td>
                  <td style={{ textAlign: 'right', whiteSpace: 'nowrap' }} onClick={(e) => e.stopPropagation()}>
                    {c.type === 'confidential' && (
                      <button className="tiny" onClick={() => setRotating(c)}>
                        New secret
                      </button>
                    )}{' '}
                    {!c.builtIn && (
                      <button className="tiny danger" onClick={() => setRemoving(c)}>
                        Delete
                      </button>
                    )}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
          {list.data?.length === 0 && <div className="empty">No apps yet. Register one to get a client id (and a secret for server-side apps).</div>}
        </div>
        <div className="status-line">Secrets are shown once and stored as bcrypt hashes. Public apps (SPA, mobile) get no secret and must use PKCE.</div>
      </div>

      {editing && (
        <AppDialog
          app={editing === 'new' ? null : editing}
          onClose={() => setEditing(null)}
          onSaved={async (c, created) => {
            await list.refresh()
            if (created && c.secret) setSecret(c)
            else notify(created ? `Registered ${c.name}: client id ${c.clientId}` : `Saved ${c.name}`)
          }}
        />
      )}
      {secret && <SecretDialog app={secret} onClose={() => setSecret(null)} />}
      {rotating && (
        <Confirm
          title={`New secret for ${rotating.name}?`}
          action="Make a new secret"
          onClose={() => setRotating(null)}
          onConfirm={async () => {
            setSecret(await clients.rotate(rotating.id))
          }}
        >
          <p>The current secret stops working at once: update the app's configuration right after.</p>
        </Confirm>
      )}
      {removing && (
        <Confirm
          title={`Delete ${removing.name}?`}
          action="Delete app"
          typeToConfirm={removing.clientId}
          onClose={() => setRemoving(null)}
          onConfirm={async () => {
            await clients.remove(removing.id)
            await list.refresh()
            notify(`Deleted ${removing.name}`)
          }}
        >
          <p>
            Nobody can sign in to it with Heimdall any more; every consent and token it holds ({removing.connectedUsers} user{removing.connectedUsers === 1 ? '' : 's'}) goes too.
          </p>
        </Confirm>
      )}
    </div>
  )
}

const lines = (s: string) =>
  s
    .split(/[\n,]/)
    .map((x) => x.trim())
    .filter(Boolean)

function AppDialog({ app, onClose, onSaved }: { app: Client | null; onClose: () => void; onSaved: (c: Client, created: boolean) => Promise<void> }) {
  const [name, setName] = useState(app?.name ?? '')
  const [clientId, setClientId] = useState(app?.clientId ?? '')
  const [description, setDescription] = useState(app?.description ?? '')
  const [homepage, setHomepage] = useState(app?.homepage ?? '')
  const [type, setType] = useState<ClientSpec['type']>(app?.type ?? 'confidential')
  const [redirects, setRedirects] = useState((app?.redirectUris ?? []).join('\n'))
  const [logouts, setLogouts] = useState((app?.postLogoutRedirectUris ?? []).join('\n'))
  const [profile, setProfile] = useState(app ? app.scopes.includes('profile') : true)
  const [email, setEmail] = useState(app ? app.scopes.includes('email') : true)
  const [custom, setCustom] = useState((app?.scopes ?? []).filter((s) => !['openid', 'profile', 'email'].includes(s)).join(' '))
  const [consent, setConsent] = useState(app?.requireConsent ?? true)
  const [m2m, setM2m] = useState(app?.grantTypes.includes('client_credentials') ?? false)
  const [error, setError] = useState('')
  const [pending, setPending] = useState(false)
  const readOnly = app?.builtIn ?? false

  async function submit(e: FormEvent) {
    e.preventDefault()
    const spec: ClientSpec = {
      name: name.trim(),
      clientId: clientId.trim() || undefined,
      description,
      homepage: homepage.trim(),
      type,
      redirectUris: lines(redirects),
      postLogoutRedirectUris: lines(logouts),
      scopes: [...(profile ? ['profile'] : []), ...(email ? ['email'] : []), ...custom.split(/\s+/).filter(Boolean)],
      requireConsent: consent,
      clientCredentials: type === 'confidential' && m2m,
    }
    setPending(true)
    setError('')
    try {
      const saved = app ? await clients.update(app.id, spec) : await clients.create(spec)
      await onSaved(saved, !app)
      onClose()
    } catch (err) {
      setError(errorText(err))
      setPending(false)
    }
  }

  return (
    <Modal title={app ? app.name : 'Register an app'} sub={app ? <code>{app.clientId}</code> : 'Anything that should offer "Sign in with Heimdall"'} onClose={onClose} wide>
      <form className="modal-form" onSubmit={submit}>
        {readOnly && <div className="banner warn">The Playground is built in: it is set up at each start from HEIMDALL_PLAYGROUND_ORIGINS.</div>}
        <div className="field-row">
          <label className="field">
            Name <span className="hint">shown on the consent page</span>
            <input autoFocus value={name} onChange={(e) => setName(e.target.value)} required maxLength={100} disabled={pending || readOnly} />
          </label>
          <label className="field">
            Client id <span className="hint">{app ? 'cannot change' : 'empty: made from the name'}</span>
            <input value={clientId} onChange={(e) => setClientId(e.target.value.toLowerCase())} pattern="[a-z0-9][a-z0-9._\-]{2,63}" disabled={!!app || pending} placeholder="falcon" spellCheck={false} />
          </label>
        </div>
        <label className="field">
          Type
          <div className="segmented">
            <button type="button" className={type === 'confidential' ? 'active' : ''} disabled={!!app || pending} onClick={() => setType('confidential')}>
              Confidential: server-side, with secret
            </button>
            <button type="button" className={type === 'public' ? 'active' : ''} disabled={!!app || pending} onClick={() => setType('public')}>
              Public: SPA / mobile, PKCE
            </button>
          </div>
        </label>
        <label className="field">
          Redirect URIs <span className="hint">one per line, exact match; http only for localhost</span>
          <textarea rows={3} value={redirects} onChange={(e) => setRedirects(e.target.value)} placeholder="http://localhost:8099/login/oauth2/code/heimdall" required disabled={pending || readOnly} spellCheck={false} />
        </label>
        <label className="field">
          Post-logout redirect URIs <span className="hint">optional, for /connect/logout</span>
          <textarea rows={2} value={logouts} onChange={(e) => setLogouts(e.target.value)} placeholder="http://localhost:8099/" disabled={pending || readOnly} spellCheck={false} />
        </label>
        <div className="field">
          Scopes <span className="hint">openid is always on</span>
          <div className="checks">
            <label>
              <input type="checkbox" checked disabled /> openid
            </label>
            <label>
              <input type="checkbox" checked={profile} onChange={(e) => setProfile(e.target.checked)} disabled={pending || readOnly} /> profile
            </label>
            <label>
              <input type="checkbox" checked={email} onChange={(e) => setEmail(e.target.checked)} disabled={pending || readOnly} /> email
            </label>
            <input className="grow" value={custom} onChange={(e) => setCustom(e.target.value)} placeholder="own scopes, e.g. orders:read" disabled={pending || readOnly} spellCheck={false} />
          </div>
        </div>
        <div className="checks">
          <label>
            <input type="checkbox" checked={consent} onChange={(e) => setConsent(e.target.checked)} disabled={pending || readOnly} /> Ask users for consent
          </label>
          {type === 'confidential' && (
            <label title="Machine-to-machine tokens for the app itself (no user)">
              <input type="checkbox" checked={m2m} onChange={(e) => setM2m(e.target.checked)} disabled={pending || readOnly} /> Allow client credentials (m2m)
            </label>
          )}
        </div>
        <div className="field-row">
          <label className="field">
            Homepage <span className="hint">optional</span>
            <input value={homepage} onChange={(e) => setHomepage(e.target.value)} placeholder="https://falcon.example" disabled={pending || readOnly} />
          </label>
          <label className="field">
            Description <span className="hint">optional, on the consent page</span>
            <input value={description} onChange={(e) => setDescription(e.target.value)} maxLength={300} disabled={pending || readOnly} />
          </label>
        </div>
        {error && <div className="banner bad">{error}</div>}
        <div className="modal-actions">
          <button type="button" onClick={onClose}>
            {readOnly ? 'Close' : 'Cancel'}
          </button>
          {!readOnly && (
            <button className="primary" type="submit" disabled={pending}>
              {pending ? 'Saving…' : app ? 'Save' : 'Register'}
            </button>
          )}
        </div>
      </form>
    </Modal>
  )
}

function SecretDialog({ app, onClose }: { app: Client; onClose: () => void }) {
  const [copied, setCopied] = useState('')
  const copy = (label: string, value: string) => {
    void navigator.clipboard?.writeText(value)
    setCopied(label)
  }
  return (
    <Modal title={`${app.name}: client credentials`} sub="Copy the secret now: Heimdall cannot show it again" onClose={onClose}>
      <div className="modal-form">
        <div className="secret-box">
          <span className="muted small">Client id</span>
          <code>{app.clientId}</code>
          <button className="tiny" onClick={() => copy('id', app.clientId)}>
            {copied === 'id' ? 'Copied' : 'Copy'}
          </button>
        </div>
        <div className="secret-box">
          <span className="muted small">Client secret</span>
          <code>{app.secret}</code>
          <button className="tiny" onClick={() => copy('secret', app.secret ?? '')}>
            {copied === 'secret' ? 'Copied' : 'Copy'}
          </button>
        </div>
        <div className="banner warn">Keep it on the server (a Kubernetes Secret, vault-manager), never in a browser app or in git.</div>
        <div className="modal-actions">
          <button className="primary" onClick={onClose}>
            I stored it
          </button>
        </div>
      </div>
    </Modal>
  )
}

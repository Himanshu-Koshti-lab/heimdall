export type Role = 'USER' | 'ADMIN'

export interface Me {
  id: string
  username: string
  email: string
  displayName: string
  role: Role
  enabled: boolean
  locked: boolean
  createdAt: string
  lastLoginAt: string | null
}

export type User = Me

export interface Client {
  id: string
  clientId: string
  name: string
  description: string
  homepage: string
  type: 'confidential' | 'public'
  redirectUris: string[]
  postLogoutRedirectUris: string[]
  scopes: string[]
  grantTypes: string[]
  requireConsent: boolean
  createdAt: string
  ownerId: string | null
  ownerUsername: string | null
  connectedUsers: number
  builtIn: boolean
  /** Only in the answer to create and rotate: shown once. */
  secret: string | null
}

export interface ClientSpec {
  name: string
  clientId?: string
  description: string
  homepage: string
  type: 'confidential' | 'public'
  redirectUris: string[]
  postLogoutRedirectUris: string[]
  scopes: string[]
  requireConsent: boolean
  clientCredentials: boolean
}

export interface Connected {
  clientId: string
  name: string
  homepage: string
  scopes: string[]
  lastSignIn: string | null
  /** false: the app does not ask for consent (a first-party app); it is listed because you signed in to it. */
  consented: boolean
}

/** The app on the account chooser page. */
export interface ChooserInfo {
  clientId: string
  clientName: string
  homepage: string
}

export interface ConsentInfo {
  clientId: string
  clientName: string
  description: string
  homepage: string
  registeredBy: string
  scopes: { scope: string; description: string; alreadyGranted: boolean }[]
}

export interface DevAccount {
  username: string
  role: string
  password: string
}

/** Fired when the API says the session is gone; the app then shows the sign-in page. */
export const SIGNED_OUT = 'heimdall:signed-out'

/** The double-submit CSRF token: the server sets the XSRF-TOKEN cookie, every change echoes it back. */
async function csrfToken(): Promise<string> {
  const read = () => document.cookie.split('; ').find((c) => c.startsWith('XSRF-TOKEN='))?.slice('XSRF-TOKEN='.length)
  let token = read()
  if (!token) {
    await fetch('/api/auth/csrf', { cache: 'no-store' })
    token = read()
  }
  return decodeURIComponent(token ?? '')
}

/** Calls the API. Changes carry the CSRF header; a 401 outside /api/auth signs the UI out. */
async function request<T>(method: string, path: string, json?: unknown): Promise<T> {
  const headers: Record<string, string> = {}
  if (json !== undefined) headers['Content-Type'] = 'application/json'
  if (method !== 'GET') headers['X-XSRF-TOKEN'] = await csrfToken()
  const res = await fetch(path, { method, headers, cache: 'no-store', body: json === undefined ? undefined : JSON.stringify(json) })
  if (!res.ok) {
    if (res.status === 401 && !path.startsWith('/api/auth/')) window.dispatchEvent(new Event(SIGNED_OUT))
    let msg = `${res.status} ${res.statusText}`
    try {
      const body = await res.json()
      if (body?.message) msg = body.message
    } catch {
      /* not JSON */
    }
    throw new Error(msg)
  }
  return (res.status === 204 ? null : await res.json()) as T
}

/**
 * Fetches a fresh single-use nonce and Heimdall's RSA public key and returns an encrypter for `nonce + "\n" + password`
 * (RSA-OAEP, SHA-256). Requests then carry only ciphertext, which only Heimdall can decrypt and which can't be
 * replayed. Passwords never leave the browser in plain text.
 */
async function challenge(): Promise<(password: string) => Promise<string>> {
  if (!window.crypto?.subtle) {
    throw new Error('Secure sign-in needs HTTPS (or localhost): the browser disables Web Crypto on plain HTTP.')
  }
  const { publicKey, nonce } = await request<{ publicKey: string; nonce: string }>('GET', '/api/auth/challenge')
  const key = await crypto.subtle.importKey('spki', Uint8Array.from(atob(publicKey), (c) => c.charCodeAt(0)), { name: 'RSA-OAEP', hash: 'SHA-256' }, false, ['encrypt'])
  return async (password: string) => {
    const cipher = await crypto.subtle.encrypt({ name: 'RSA-OAEP' }, key, new TextEncoder().encode(`${nonce}\n${password}`))
    let bin = ''
    for (const b of new Uint8Array(cipher)) bin += String.fromCharCode(b)
    return btoa(bin)
  }
}

export const auth = {
  me: () => request<Me>('GET', '/api/auth/me'),
  config: () => request<{ signupEnabled: boolean; devLogin: boolean }>('GET', '/api/auth/config'),
  /** Answers where the browser goes next: an app's pending sign-in, else "/". */
  login: async (login: string, password: string) => {
    const encrypt = await challenge()
    return request<{ next: string }>('POST', '/api/auth/login', { login, credential: await encrypt(password) })
  },
  signup: async (username: string, email: string, displayName: string, password: string) => {
    const encrypt = await challenge()
    return request<{ next: string }>('POST', '/api/auth/signup', { username, email, displayName, credential: await encrypt(password) })
  },
  logout: () => request<void>('POST', '/api/auth/logout'),
  devAccounts: () => request<DevAccount[]>('GET', '/api/auth/dev-accounts').catch(() => [] as DevAccount[]),
}

export const account = {
  update: (displayName: string, email: string) => request<Me>('PUT', '/api/me', { displayName, email }),
  changePassword: async (current: string, next: string) => {
    const encrypt = await challenge()
    return request<void>('POST', '/api/me/password', { current: await encrypt(current), next: await encrypt(next) })
  },
  apps: () => request<Connected[]>('GET', '/api/me/apps'),
  revoke: (clientId: string) => request<void>('DELETE', `/api/me/apps/${encodeURIComponent(clientId)}`),
  chooser: (next: string) => request<ChooserInfo>('GET', `/api/choose?continue=${encodeURIComponent(next)}`),
  /** Continue as the signed-in person; answers the app's sign-in request to go back to. */
  choose: (next: string) => request<{ next: string }>('POST', '/api/choose', { next }),
  /** Sign out of Heimdall and go back to the app's request, which then shows the sign-in page. */
  chooseOther: (next: string) => request<{ next: string }>('POST', '/api/choose/other', { next }),
  consent: (clientId: string, scope: string) => request<ConsentInfo>('GET', `/api/consent?client_id=${encodeURIComponent(clientId)}&scope=${encodeURIComponent(scope)}`),
}

export const clients = {
  list: () => request<Client[]>('GET', '/api/clients'),
  create: (spec: ClientSpec) => request<Client>('POST', '/api/clients', spec),
  update: (id: string, spec: ClientSpec) => request<Client>('PUT', `/api/clients/${id}`, spec),
  rotate: (id: string) => request<Client>('POST', `/api/clients/${id}/secret`),
  remove: (id: string) => request<void>('DELETE', `/api/clients/${id}`),
}

export const users = {
  list: () => request<User[]>('GET', '/api/admin/users'),
  create: async (username: string, email: string, displayName: string, password: string, role: Role) => {
    const encrypt = await challenge()
    return request<User>('POST', '/api/admin/users', { username, email, displayName, credential: await encrypt(password), role })
  },
  setRole: (id: string, role: Role) => request<void>('PUT', `/api/admin/users/${id}/role`, { role }),
  setEnabled: (id: string, enabled: boolean) => request<void>('PUT', `/api/admin/users/${id}/enabled`, { enabled }),
  setPassword: async (id: string, password: string) => {
    const encrypt = await challenge()
    return request<void>('PUT', `/api/admin/users/${id}/password`, { credential: await encrypt(password) })
  },
  remove: (id: string) => request<void>('DELETE', `/api/admin/users/${id}`),
}

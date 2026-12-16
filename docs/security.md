# Security notes

## In place

- Passwords: bcrypt. They cross the network only RSA-OAEP encrypted, with a single-use nonce, so a captured request cannot be replayed.
- Lockout: 5 wrong passwords in a row lock an account for 15 minutes. An unknown username takes as long to check as a wrong password, and the error messages never say which one was wrong.
- Session: HttpOnly, SameSite=Lax cookie. The session id is changed at sign-in. CSRF uses a double-submit cookie (`XSRF-TOKEN`) for the UI's API. The authorization server's endpoints rely on `state`, PKCE and client authentication instead.
- Each request re-reads the signed-in user, so a disabled or deleted account loses its Heimdall session at once, and a role change applies without signing out.
- Client secrets: random 256-bit values, shown once, stored as bcrypt.
- Public clients must use PKCE S256. Redirect URIs must match exactly, and http is accepted only on localhost.
- Refresh tokens rotate on every use. Revoking an app (Connected apps) deletes the consent and every authorization, so refresh tokens stop working at once. Access tokens are self-contained JWTs and stay valid until they expire (15 minutes).
- The token signing key is in PostgreSQL (one key for all replicas, survives restarts). Apps read it from `/oauth2/jwks`.

## Not done yet

- Email verification (`email_verified` is always false), password reset by email.
- MFA (TOTP / WebAuthn).
- Encrypting the signing key at rest, and signing-key rotation from the UI (the code already publishes retired keys).
- Sessions shared across replicas (Spring Session JDBC). Until then, run one replica.
- Rate limiting by IP. An audit log of sign-ins and consents.

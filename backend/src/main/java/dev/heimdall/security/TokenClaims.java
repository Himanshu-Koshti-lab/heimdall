package dev.heimdall.security;

import java.util.Set;

import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.oauth2.core.oidc.endpoint.OidcParameterNames;
import org.springframework.security.oauth2.server.authorization.OAuth2TokenType;
import org.springframework.security.oauth2.server.authorization.token.JwtEncodingContext;
import org.springframework.security.oauth2.server.authorization.token.OAuth2TokenCustomizer;

import dev.heimdall.user.UserAccount;
import dev.heimdall.user.UserStore;

/**
 * What tokens say about the person, by the scopes they agreed to. "sub" is always the account id.
 * <ul>
 * <li>profile: name, preferred_username (no updated_at: the stored authorization only round-trips allowlisted
 * claim types, and a Long is not one)</li>
 * <li>email: email, email_verified (false: Heimdall does not verify addresses yet)</li>
 * </ul>
 * The ID token carries them, so /userinfo (which reads the ID token's claims) returns them too. Access tokens get
 * preferred_username with the profile scope, for APIs that log who called.
 */
class TokenClaims implements OAuth2TokenCustomizer<JwtEncodingContext> {

	private final UserStore users;

	TokenClaims(UserStore users) {
		this.users = users;
	}

	@Override
	public void customize(JwtEncodingContext context) {
		// Signed-in people only: a client_credentials token has the app itself as principal.
		if (!(context.getPrincipal() instanceof UsernamePasswordAuthenticationToken principal)) {
			return;
		}
		var found = users.byId(principal.getName());
		if (found.isEmpty()) {
			return;
		}
		UserAccount user = found.get();
		Set<String> scopes = context.getAuthorizedScopes();
		var claims = context.getClaims();
		if (OidcParameterNames.ID_TOKEN.equals(context.getTokenType().getValue())) {
			if (scopes.contains("profile")) {
				claims.claim("name", user.displayName());
				claims.claim("preferred_username", user.username());
			}
			if (scopes.contains("email")) {
				claims.claim("email", user.email());
				claims.claim("email_verified", false);
			}
		}
		else if (OAuth2TokenType.ACCESS_TOKEN.equals(context.getTokenType()) && scopes.contains("profile")) {
			claims.claim("preferred_username", user.username());
		}
	}
}

package dev.heimdall.security;

import java.net.URI;
import java.util.List;
import java.util.function.Consumer;

import org.springframework.security.authentication.AuthenticationProvider;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2AuthorizationCodeRequestAuthenticationContext;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2AuthorizationCodeRequestAuthenticationException;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2AuthorizationCodeRequestAuthenticationProvider;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2AuthorizationCodeRequestAuthenticationToken;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2AuthorizationCodeRequestAuthenticationValidator;

/**
 * Spring's authorization server refuses redirect URIs on "localhost" (OAuth 2.1 prefers 127.0.0.1). All our apps run
 * on localhost in development, so a localhost redirect URI is accepted when it matches a registered one exactly.
 * Every other check is Spring's own.
 */
final class LocalhostRedirects {

	private LocalhostRedirects() {
	}

	static final Consumer<OAuth2AuthorizationCodeRequestAuthenticationContext> REDIRECT_URI = context -> {
		try {
			OAuth2AuthorizationCodeRequestAuthenticationValidator.DEFAULT_REDIRECT_URI_VALIDATOR.accept(context);
		}
		catch (OAuth2AuthorizationCodeRequestAuthenticationException e) {
			OAuth2AuthorizationCodeRequestAuthenticationToken request = context.getAuthentication();
			String uri = request.getRedirectUri();
			if (uri == null || !"localhost".equals(host(uri))
					|| !context.getRegisteredClient().getRedirectUris().contains(uri)) {
				throw e;
			}
		}
	};

	static final Consumer<OAuth2AuthorizationCodeRequestAuthenticationContext> VALIDATOR = OAuth2AuthorizationCodeRequestAuthenticationValidator.DEFAULT_AUTHORIZATION_GRANT_TYPE_VALIDATOR
		.andThen(REDIRECT_URI)
		.andThen(OAuth2AuthorizationCodeRequestAuthenticationValidator.DEFAULT_SCOPE_VALIDATOR)
		.andThen(OAuth2AuthorizationCodeRequestAuthenticationValidator.DEFAULT_CODE_CHALLENGE_VALIDATOR)
		.andThen(OAuth2AuthorizationCodeRequestAuthenticationValidator.DEFAULT_PROMPT_VALIDATOR);

	static void apply(List<AuthenticationProvider> providers) {
		for (AuthenticationProvider p : providers) {
			if (p instanceof OAuth2AuthorizationCodeRequestAuthenticationProvider provider) {
				provider.setAuthenticationValidator(VALIDATOR);
			}
		}
	}

	private static String host(String uri) {
		try {
			return URI.create(uri).getHost();
		}
		catch (IllegalArgumentException e) {
			return null;
		}
	}
}

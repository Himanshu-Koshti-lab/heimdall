package dev.heimdall.security;

import java.io.IOException;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.server.authorization.JdbcOAuth2AuthorizationConsentService;
import org.springframework.security.oauth2.server.authorization.JdbcOAuth2AuthorizationService;
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationConsentService;
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationService;
import org.springframework.security.oauth2.server.authorization.client.JdbcRegisteredClientRepository;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClientRepository;
import org.springframework.security.oauth2.server.authorization.settings.AuthorizationServerSettings;
import org.springframework.security.oauth2.server.authorization.token.JwtEncodingContext;
import org.springframework.security.oauth2.server.authorization.token.OAuth2TokenCustomizer;
import org.springframework.security.config.annotation.web.configuration.OAuth2AuthorizationServerConfiguration;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.LoginUrlAuthenticationEntryPoint;
import org.springframework.security.web.context.SecurityContextHolderFilter;
import org.springframework.security.web.savedrequest.NullRequestCache;
import org.springframework.security.web.util.matcher.MediaTypeRequestMatcher;

import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import com.nimbusds.jose.jwk.source.JWKSource;
import com.nimbusds.jose.proc.SecurityContext;

import dev.heimdall.config.HeimdallProperties;
import dev.heimdall.user.CurrentUserFilter;
import dev.heimdall.user.SessionLogin;
import dev.heimdall.user.UserStore;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Two filter chains.
 * <ol>
 * <li>The authorization server's endpoints (OAuth 2.1 + OpenID Connect): /oauth2/authorize, /oauth2/token,
 * /oauth2/jwks, /oauth2/revoke, /oauth2/introspect, /.well-known/openid-configuration, /userinfo, /connect/logout. A
 * browser that is not signed in is sent to the React sign-in page (/login); one that is goes to the account chooser
 * (/choose, see {@link AccountChooser}); consent is the React page /consent.</li>
 * <li>Everything else: Heimdall's UI and its /api, on the same browser session. CSRF by double-submit cookie.</li>
 * </ol>
 */
@Configuration
public class SecurityConfig {

	@Bean
	@Order(1)
	SecurityFilterChain authorizationServer(HttpSecurity http, UserStore users, SessionLogin login) throws Exception {
		http.oauth2AuthorizationServer(as -> {
			http.securityMatcher(as.getEndpointsMatcher());
			as.oidc(Customizer.withDefaults())
				.authorizationEndpoint(a -> a.consentPage("/consent").authenticationProviders(LocalhostRedirects::apply));
		})
			.authorizeHttpRequests(a -> a.anyRequest().authenticated())
			// /userinfo is called with the access token.
			.oauth2ResourceServer(r -> r.jwt(Customizer.withDefaults()))
			.exceptionHandling(e -> e.defaultAuthenticationEntryPointFor(new LoginUrlAuthenticationEntryPoint("/login"),
					new MediaTypeRequestMatcher(MediaType.TEXT_HTML)))
			.addFilterAfter(new CurrentUserFilter(users, login), SecurityContextHolderFilter.class)
			// Signed in already: "Choose an account" before an app gets you (after the account check above).
			.addFilterAfter(new AccountChooser(login), CurrentUserFilter.class);
		return http.build();
	}

	@Bean
	@Order(2)
	SecurityFilterChain ui(HttpSecurity http, UserStore users, SessionLogin login) throws Exception {
		http.csrf(c -> c.spa())
			.formLogin(AbstractHttpConfigurer::disable)
			.httpBasic(AbstractHttpConfigurer::disable)
			.logout(AbstractHttpConfigurer::disable)
			// Only the authorization server saves requests (so sign-in can return to the app).
			.requestCache(c -> c.requestCache(new NullRequestCache()))
			.exceptionHandling(e -> e
				.authenticationEntryPoint((req, res, ex) -> json(res, HttpServletResponse.SC_UNAUTHORIZED, "Sign in first"))
				.accessDeniedHandler((req, res, ex) -> json(res, HttpServletResponse.SC_FORBIDDEN,
						req.getUserPrincipal() != null && req.getRequestURI().startsWith("/api/admin/")
								? "Only Heimdall admins can do this"
								: "Forbidden (reload the page if it was open for a long time)")))
			.authorizeHttpRequests(a -> a.requestMatchers("/api/auth/**")
				.permitAll()
				.requestMatchers("/actuator/health", "/actuator/health/**")
				.permitAll()
				.requestMatchers("/api/admin/**", "/actuator/**")
				.hasRole("ADMIN")
				.requestMatchers("/api/**")
				.authenticated()
				.anyRequest()
				.permitAll())
			.addFilterAfter(new CurrentUserFilter(users, login), SecurityContextHolderFilter.class);
		return http.build();
	}

	/** bcrypt, with the {id} prefix so the algorithm can change later. Hashes user passwords and client secrets. */
	@Bean
	PasswordEncoder passwordEncoder() {
		return PasswordEncoderFactories.createDelegatingPasswordEncoder();
	}

	@Bean
	RegisteredClientRepository registeredClientRepository(JdbcTemplate jdbc) {
		return new JdbcRegisteredClientRepository(jdbc);
	}

	@Bean
	OAuth2AuthorizationService authorizationService(JdbcTemplate jdbc, RegisteredClientRepository clients) {
		return new JdbcOAuth2AuthorizationService(jdbc, clients);
	}

	@Bean
	OAuth2AuthorizationConsentService authorizationConsentService(JdbcTemplate jdbc,
			RegisteredClientRepository clients) {
		return new JdbcOAuth2AuthorizationConsentService(jdbc, clients);
	}

	@Bean
	JWKSource<SecurityContext> jwkSource(SigningKeys keys) {
		return new ImmutableJWKSet<>(new JWKSet(keys.load()));
	}

	@Bean
	JwtDecoder jwtDecoder(JWKSource<SecurityContext> jwkSource) {
		return OAuth2AuthorizationServerConfiguration.jwtDecoder(jwkSource);
	}

	@Bean
	OAuth2TokenCustomizer<JwtEncodingContext> tokenClaims(UserStore users) {
		return new TokenClaims(users);
	}

	@Bean
	AuthorizationServerSettings authorizationServerSettings(HeimdallProperties props) {
		var settings = AuthorizationServerSettings.builder();
		if (props.issuer() != null && !props.issuer().isBlank()) {
			settings.issuer(props.issuer().replaceAll("/+$", ""));
		}
		return settings.build();
	}

	private static void json(HttpServletResponse res, int status, String message) throws IOException {
		res.setStatus(status);
		res.setContentType(MediaType.APPLICATION_JSON_VALUE);
		res.getWriter().write("{\"message\":\"" + message.replace("\"", "'") + "\"}");
	}
}

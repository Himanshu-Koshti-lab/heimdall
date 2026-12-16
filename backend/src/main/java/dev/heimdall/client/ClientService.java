package dev.heimdall.client;

import java.net.URI;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClient;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClientRepository;
import org.springframework.security.oauth2.server.authorization.settings.ClientSettings;
import org.springframework.security.oauth2.server.authorization.settings.TokenSettings;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import dev.heimdall.config.HeimdallProperties;
import dev.heimdall.web.HttpProblem;

/**
 * Apps that offer "Sign in with Heimdall" (OAuth clients). Anyone signed in can register apps and manage their own;
 * admins manage every app. Stored in Spring's oauth2_registered_client table, plus who owns it in client_owner.
 */
@Service
public class ClientService {

	public static final String PLAYGROUND = "heimdall-playground";

	private static final Pattern CLIENT_ID = Pattern.compile("[a-z0-9][a-z0-9._-]{2,63}");

	private final RegisteredClientRepository clients;
	private final JdbcClient jdbc;
	private final PasswordEncoder encoder;
	private final HeimdallProperties props;
	private final Clock clock;
	private final SecureRandom random = new SecureRandom();

	public ClientService(RegisteredClientRepository clients, JdbcClient jdbc, PasswordEncoder encoder,
			HeimdallProperties props, Clock clock) {
		this.clients = clients;
		this.jdbc = jdbc;
		this.encoder = encoder;
		this.props = props;
		this.clock = clock;
	}

	/** Every app (admin) or the caller's own. */
	public List<ClientView> list(String userId, boolean admin) {
		List<String> ids = jdbc.sql(admin ? "SELECT id FROM oauth2_registered_client ORDER BY client_id_issued_at"
				: """
						SELECT c.id FROM oauth2_registered_client c JOIN client_owner o ON o.registered_client_id = c.id
						WHERE o.owner_id = ?::uuid ORDER BY c.client_id_issued_at""")
			.params(admin ? List.of() : List.of(userId))
			.query(String.class)
			.list();
		return ids.stream().map(clients::findById).map(this::view).toList();
	}

	public ClientView get(String id, String userId, boolean admin) {
		return view(owned(id, userId, admin));
	}

	@Transactional
	public ClientView create(ClientSpec spec, String userId) {
		String clientId = spec.clientId() == null || spec.clientId().isBlank() ? generateClientId(spec.name())
				: spec.clientId().trim().toLowerCase(Locale.ROOT);
		if (!CLIENT_ID.matcher(clientId).matches()) {
			throw HttpProblem.badRequest("Client id: 3-64 lowercase letters, digits, dot, dash or underscore");
		}
		if (clients.findByClientId(clientId) != null) {
			throw HttpProblem.conflict("Client id '" + clientId + "' is taken");
		}
		boolean confidential = confidential(spec.type());
		String secret = confidential ? newSecret() : null;
		RegisteredClient client = build(RegisteredClient.withId(UUID.randomUUID().toString())
			.clientId(clientId)
			.clientIdIssuedAt(clock.instant()), spec, confidential, secret == null ? null : encoder.encode(secret));
		clients.save(client);
		jdbc.sql("INSERT INTO client_owner (registered_client_id, owner_id, description, homepage) VALUES (?, ?::uuid, ?, ?)")
			.param(client.getId())
			.param(userId)
			.param(text(spec.description(), 300))
			.param(homepage(spec.homepage()))
			.update();
		return view(client).withSecret(secret);
	}

	/** Changes everything but the client id and the type (a public app cannot gain a secret, nor the other way). */
	@Transactional
	public ClientView update(String id, ClientSpec spec, String userId, boolean admin) {
		RegisteredClient current = owned(id, userId, admin);
		boolean confidential = current.getClientSecret() != null;
		RegisteredClient changed = build(RegisteredClient.from(current)
			.clientAuthenticationMethods(Set::clear)
			.authorizationGrantTypes(Set::clear)
			.redirectUris(Set::clear)
			.postLogoutRedirectUris(Set::clear)
			.scopes(Set::clear), spec, confidential, current.getClientSecret());
		clients.save(changed);
		jdbc.sql("UPDATE client_owner SET description = ?, homepage = ? WHERE registered_client_id = ?")
			.param(text(spec.description(), 300))
			.param(homepage(spec.homepage()))
			.param(id)
			.update();
		return view(changed);
	}

	/** A new secret; the old one stops working at once. */
	@Transactional
	public ClientView rotateSecret(String id, String userId, boolean admin) {
		RegisteredClient current = owned(id, userId, admin);
		if (current.getClientSecret() == null) {
			throw HttpProblem.badRequest("A public app has no secret");
		}
		String secret = newSecret();
		RegisteredClient changed = RegisteredClient.from(current).clientSecret(encoder.encode(secret)).build();
		clients.save(changed);
		return view(changed).withSecret(secret);
	}

	/** Removes the app, everyone's consent for it, and every token it holds. */
	@Transactional
	public void delete(String id, String userId, boolean admin) {
		RegisteredClient client = owned(id, userId, admin);
		if (PLAYGROUND.equals(client.getClientId())) {
			throw HttpProblem.badRequest("The Playground is built in: it comes back at the next start");
		}
		jdbc.sql("DELETE FROM oauth2_authorization WHERE registered_client_id = ?").param(id).update();
		jdbc.sql("DELETE FROM oauth2_authorization_consent WHERE registered_client_id = ?").param(id).update();
		jdbc.sql("DELETE FROM client_owner WHERE registered_client_id = ?").param(id).update();
		jdbc.sql("DELETE FROM oauth2_registered_client WHERE id = ?").param(id).update();
	}

	public Optional<RegisteredClient> byClientId(String clientId) {
		return Optional.ofNullable(clients.findByClientId(clientId));
	}

	public Optional<Owner> owner(String registeredClientId) {
		return jdbc.sql("""
				SELECT o.description, o.homepage, u.username FROM client_owner o JOIN users u ON u.id = o.owner_id
				WHERE o.registered_client_id = ?""")
			.param(registeredClientId)
			.query((rs, n) -> new Owner(rs.getString("username"), rs.getString("description"), rs.getString("homepage")))
			.optional();
	}

	public record Owner(String username, String description, String homepage) {
	}

	// ---- building and checking ----

	RegisteredClient build(RegisteredClient.Builder b, ClientSpec spec, boolean confidential, String secretHash) {
		String name = text(spec.name(), 100);
		if (name.isEmpty()) {
			throw HttpProblem.badRequest("Name the app: people see it on the consent page");
		}
		List<String> redirects = uris(spec.redirectUris(), "Redirect URI");
		if (redirects.isEmpty()) {
			throw HttpProblem.badRequest("Add at least one redirect URI: where Heimdall sends people back after sign-in");
		}
		List<String> logouts = uris(spec.postLogoutRedirectUris(), "Post-logout redirect URI");
		Set<String> scopes = new LinkedHashSet<>();
		scopes.add(Scopes.OPENID);
		for (String s : spec.scopes() == null ? List.<String>of() : spec.scopes()) {
			String scope = s == null ? "" : s.trim();
			if (scope.isEmpty()) {
				continue;
			}
			if (!Scopes.valid(scope)) {
				throw HttpProblem.badRequest("Scope '" + scope + "': lowercase letters, digits and : . _ -");
			}
			scopes.add(scope);
		}
		if (confidential) {
			b.clientSecret(secretHash)
				.clientAuthenticationMethod(ClientAuthenticationMethod.CLIENT_SECRET_BASIC)
				.clientAuthenticationMethod(ClientAuthenticationMethod.CLIENT_SECRET_POST)
				.authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
				.authorizationGrantType(AuthorizationGrantType.REFRESH_TOKEN);
			if (Boolean.TRUE.equals(spec.clientCredentials())) {
				b.authorizationGrantType(AuthorizationGrantType.CLIENT_CREDENTIALS);
			}
		}
		else {
			if (Boolean.TRUE.equals(spec.clientCredentials())) {
				throw HttpProblem.badRequest("Client credentials need a confidential app (one with a secret)");
			}
			b.clientSecret(null)
				.clientAuthenticationMethod(ClientAuthenticationMethod.NONE)
				.authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE);
		}
		return b.clientName(name)
			.redirectUris(set -> set.addAll(redirects))
			.postLogoutRedirectUris(set -> set.addAll(logouts))
			.scopes(set -> set.addAll(scopes))
			.clientSettings(ClientSettings.builder()
				.requireAuthorizationConsent(!Boolean.FALSE.equals(spec.requireConsent()))
				// PKCE: required for public apps (they have no secret), optional for confidential ones.
				.requireProofKey(!confidential)
				.build())
			.tokenSettings(tokenSettings())
			.build();
	}

	TokenSettings tokenSettings() {
		return TokenSettings.builder()
			.accessTokenTimeToLive(Duration.ofMinutes(props.accessTokenMinutes()))
			.refreshTokenTimeToLive(Duration.ofDays(props.refreshTokenDays()))
			// Every refresh hands out a new refresh token; the old one stops working (rotation).
			.reuseRefreshTokens(false)
			.build();
	}

	private RegisteredClient owned(String id, String userId, boolean admin) {
		RegisteredClient client = clients.findById(id);
		if (client == null) {
			throw HttpProblem.notFound("No such app");
		}
		if (!admin) {
			boolean mine = jdbc.sql("SELECT count(*) FROM client_owner WHERE registered_client_id = ? AND owner_id = ?::uuid")
				.param(id)
				.param(userId)
				.query(Long.class)
				.single() > 0;
			if (!mine) {
				throw HttpProblem.notFound("No such app");
			}
		}
		return client;
	}

	ClientView view(RegisteredClient c) {
		Optional<Owner> owner = owner(c.getId());
		String ownerId = jdbc.sql("SELECT owner_id::text FROM client_owner WHERE registered_client_id = ?")
			.param(c.getId())
			.query(String.class)
			.optional()
			.orElse(null);
		// People connected: a consent, or a completed sign-in (apps that do not ask for consent have only these).
		long connected = jdbc.sql("""
				SELECT count(*) FROM (
				  SELECT principal_name FROM oauth2_authorization_consent WHERE registered_client_id = :id
				  UNION
				  SELECT principal_name FROM oauth2_authorization
				  WHERE registered_client_id = :id AND authorization_grant_type <> 'client_credentials'
				    AND access_token_value IS NOT NULL) p""")
			.param("id", c.getId())
			.query(Long.class)
			.single();
		return new ClientView(c.getId(), c.getClientId(), c.getClientName(),
				owner.map(Owner::description).orElse(""), owner.map(Owner::homepage).orElse(""),
				c.getClientSecret() != null ? "confidential" : "public", List.copyOf(c.getRedirectUris()),
				List.copyOf(c.getPostLogoutRedirectUris()), List.copyOf(c.getScopes()),
				c.getAuthorizationGrantTypes().stream().map(AuthorizationGrantType::getValue).sorted().toList(),
				c.getClientSettings().isRequireAuthorizationConsent(), c.getClientIdIssuedAt(), ownerId,
				owner.map(Owner::username).orElse(null), connected, PLAYGROUND.equals(c.getClientId()), null);
	}

	private static boolean confidential(String type) {
		if (type == null || type.equals("confidential")) {
			return true;
		}
		if (type.equals("public")) {
			return false;
		}
		throw HttpProblem.badRequest("type: confidential or public");
	}

	/**
	 * Absolute URIs without a fragment. http is accepted only for localhost and 127.0.0.1 (development); everything
	 * else needs https or an app scheme (com.example.app:/callback).
	 */
	static List<String> uris(List<String> values, String what) {
		List<String> out = new ArrayList<>();
		for (String v : values == null ? List.<String>of() : values) {
			String s = v == null ? "" : v.trim();
			if (s.isEmpty()) {
				continue;
			}
			URI uri;
			try {
				uri = URI.create(s);
			}
			catch (IllegalArgumentException e) {
				throw HttpProblem.badRequest(what + " '" + s + "' is not a valid URI");
			}
			if (!uri.isAbsolute() || uri.getFragment() != null) {
				throw HttpProblem.badRequest(what + " '" + s + "' must be absolute and have no #fragment");
			}
			if ("http".equals(uri.getScheme()) && !("localhost".equals(uri.getHost()) || "127.0.0.1".equals(uri.getHost()))) {
				throw HttpProblem.badRequest(what + " '" + s + "': use https (http only for localhost)");
			}
			if (s.length() > 300) {
				throw HttpProblem.badRequest(what + " '" + s + "' is too long");
			}
			if (!out.contains(s)) {
				out.add(s);
			}
		}
		return out;
	}

	private String generateClientId(String name) {
		String base = (name == null ? "" : name).toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-").replaceAll("^-|-$", "");
		if (base.length() < 3) {
			base = "app";
		}
		if (base.length() > 40) {
			base = base.substring(0, 40);
		}
		for (int i = 0; i < 20; i++) {
			String candidate = base + "-" + Integer.toHexString(random.nextInt(0x10000, 0x100000));
			if (clients.findByClientId(candidate) == null) {
				return candidate;
			}
		}
		throw HttpProblem.conflict("Could not find a free client id: give one");
	}

	private String newSecret() {
		byte[] bytes = new byte[32];
		random.nextBytes(bytes);
		return "hms_" + Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
	}

	private static String text(String s, int max) {
		String t = s == null ? "" : s.trim();
		if (t.length() > max) {
			throw HttpProblem.badRequest("At most " + max + " characters");
		}
		return t;
	}

	private static String homepage(String s) {
		String t = text(s, 300);
		if (!t.isEmpty() && !(t.startsWith("https://") || t.startsWith("http://"))) {
			throw HttpProblem.badRequest("Homepage: an http(s) address");
		}
		return t;
	}
}

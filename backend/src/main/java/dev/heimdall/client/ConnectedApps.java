package dev.heimdall.client;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import dev.heimdall.web.HttpProblem;

/**
 * The apps one person signed in to with Heimdall, like Google's "Third-party apps with account access": those they
 * allowed on the consent page, and those that do not ask for consent (first-party apps such as Falcon) but hold a
 * completed sign-in. An app with neither is not listed.
 */
@Service
public class ConnectedApps {

	/**
	 * @param consented whether the person allowed it on the consent page; false for apps that do not ask, which can
	 *        sign them in again without asking after their access is removed
	 */
	public record Connected(String clientId, String name, String homepage, List<String> scopes, Instant lastSignIn,
			boolean consented) {
	}

	/** A completed sign-in: the code was exchanged for an access token (a pending or cancelled one has none). */
	static final String SIGNED_IN = """
			EXISTS (SELECT 1 FROM oauth2_authorization z
			        WHERE z.registered_client_id = c.id AND z.principal_name = :user
			          AND z.authorization_grant_type <> 'client_credentials' AND z.access_token_value IS NOT NULL)""";

	private final JdbcClient jdbc;

	public ConnectedApps(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	public List<Connected> of(String userId) {
		return jdbc.sql("""
				SELECT c.client_id, c.client_name, coalesce(o.homepage, '') AS homepage, a.authorities,
				       (SELECT z.authorized_scopes FROM oauth2_authorization z
				         WHERE z.registered_client_id = c.id AND z.principal_name = :user AND z.access_token_value IS NOT NULL
				         ORDER BY z.access_token_issued_at DESC NULLS LAST LIMIT 1) AS granted,
				       (SELECT max(access_token_issued_at) FROM oauth2_authorization z
				         WHERE z.registered_client_id = c.id AND z.principal_name = :user) AS last_sign_in
				FROM oauth2_registered_client c
				LEFT JOIN oauth2_authorization_consent a ON a.registered_client_id = c.id AND a.principal_name = :user
				LEFT JOIN client_owner o ON o.registered_client_id = c.id
				WHERE a.principal_name IS NOT NULL OR\s""" + SIGNED_IN + """

				ORDER BY c.client_name""")
			.param("user", userId)
			.query((rs, n) -> {
				Timestamp last = rs.getTimestamp("last_sign_in");
				String authorities = rs.getString("authorities");
				boolean consented = authorities != null;
				List<String> scopes = consented
						? Arrays.stream(authorities.split(","))
							.filter(s -> s.startsWith("SCOPE_"))
							.map(s -> s.substring("SCOPE_".length()))
							.toList()
						: split(rs.getString("granted"));
				return new Connected(rs.getString("client_id"), rs.getString("client_name"), rs.getString("homepage"),
						scopes, last == null ? null : last.toInstant(), consented);
			})
			.list();
	}

	private static List<String> split(String csv) {
		return csv == null || csv.isBlank() ? List.of() : Arrays.stream(csv.split(",")).map(String::trim).sorted().toList();
	}

	@Transactional
	public void revoke(String userId, String clientId) {
		String id = jdbc.sql("SELECT id FROM oauth2_registered_client WHERE client_id = ?")
			.param(clientId)
			.query(String.class)
			.optional()
			.orElseThrow(() -> HttpProblem.notFound("Unknown app"));
		int consents = jdbc.sql("DELETE FROM oauth2_authorization_consent WHERE registered_client_id = ? AND principal_name = ?")
			.param(id)
			.param(userId)
			.update();
		int tokens = jdbc.sql("DELETE FROM oauth2_authorization WHERE registered_client_id = ? AND principal_name = ?")
			.param(id)
			.param(userId)
			.update();
		if (consents == 0 && tokens == 0) {
			throw HttpProblem.notFound("You have not connected that app");
		}
	}
}

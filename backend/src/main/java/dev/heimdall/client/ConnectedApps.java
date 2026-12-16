package dev.heimdall.client;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import dev.heimdall.web.HttpProblem;

/** The apps one person let in (their consents), like Google's "Third-party apps with account access". */
@Service
public class ConnectedApps {

	public record Connected(String clientId, String name, String homepage, List<String> scopes, Instant lastSignIn) {
	}

	private final JdbcClient jdbc;

	public ConnectedApps(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	public List<Connected> of(String userId) {
		return jdbc.sql("""
				SELECT c.client_id, c.client_name, coalesce(o.homepage, '') AS homepage, a.authorities,
				       (SELECT max(access_token_issued_at) FROM oauth2_authorization z
				         WHERE z.registered_client_id = c.id AND z.principal_name = a.principal_name) AS last_sign_in
				FROM oauth2_authorization_consent a
				JOIN oauth2_registered_client c ON c.id = a.registered_client_id
				LEFT JOIN client_owner o ON o.registered_client_id = c.id
				WHERE a.principal_name = ?
				ORDER BY c.client_name""")
			.param(userId)
			.query((rs, n) -> {
				Timestamp last = rs.getTimestamp("last_sign_in");
				List<String> scopes = Arrays.stream(rs.getString("authorities").split(","))
					.filter(s -> s.startsWith("SCOPE_"))
					.map(s -> s.substring("SCOPE_".length()))
					.toList();
				return new Connected(rs.getString("client_id"), rs.getString("client_name"), rs.getString("homepage"),
						scopes, last == null ? null : last.toInstant());
			})
			.list();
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
		jdbc.sql("DELETE FROM oauth2_authorization WHERE registered_client_id = ? AND principal_name = ?")
			.param(id)
			.param(userId)
			.update();
		if (consents == 0) {
			throw HttpProblem.notFound("You have not connected that app");
		}
	}
}

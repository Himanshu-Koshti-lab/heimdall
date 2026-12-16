package dev.heimdall.user;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import dev.heimdall.web.HttpProblem;

/** People who sign in: create, look up, check passwords and lock after repeated failures. */
@Service
public class UserStore {

	public static final int MAX_FAILURES = 5;
	public static final Duration LOCK = Duration.ofMinutes(15);
	public static final int MIN_PASSWORD = 10;

	private static final Pattern USERNAME = Pattern.compile("[a-z0-9][a-z0-9._-]{2,39}");
	private static final Pattern EMAIL = Pattern.compile("[^@\\s]+@[^@\\s]+\\.[^@\\s]+");

	private final JdbcClient jdbc;
	private final PasswordEncoder encoder;
	private final Clock clock;
	/** Compared against when the login is unknown, so a wrong username costs as long as a wrong password. */
	private final String dummyHash;

	public UserStore(JdbcClient jdbc, PasswordEncoder encoder, Clock clock) {
		this.jdbc = jdbc;
		this.encoder = encoder;
		this.clock = clock;
		this.dummyHash = encoder.encode("not-a-real-password-" + UUID.randomUUID());
	}

	public Optional<UserAccount> byId(UUID id) {
		return jdbc.sql("SELECT * FROM users WHERE id = ?").param(id).query(UserStore::row).optional();
	}

	public Optional<UserAccount> byId(String id) {
		try {
			return byId(UUID.fromString(id));
		}
		catch (IllegalArgumentException e) {
			return Optional.empty();
		}
	}

	/** By username or email, case ignored. */
	public Optional<UserAccount> byLogin(String login) {
		String key = login == null ? "" : login.trim().toLowerCase(Locale.ROOT);
		return jdbc.sql("SELECT * FROM users WHERE lower(username) = ? OR lower(email) = ?")
			.param(key)
			.param(key)
			.query(UserStore::row)
			.optional();
	}

	public List<UserAccount> all() {
		return jdbc.sql("SELECT * FROM users ORDER BY created_at").query(UserStore::row).list();
	}

	public boolean anyAdmin() {
		return jdbc.sql("SELECT count(*) FROM users WHERE role = 'ADMIN'").query(Long.class).single() > 0;
	}

	/**
	 * Checks a sign-in. Wrong passwords count up; the fifth in a row locks the account for {@link #LOCK}. Messages
	 * never say whether the username exists. Not one transaction: the failure count must stay when this throws.
	 */
	public UserAccount authenticate(String login, String password) {
		var found = byLogin(login);
		if (found.isEmpty()) {
			encoder.matches(password, dummyHash);
			throw HttpProblem.unauthorized("Wrong username or password");
		}
		UserAccount user = found.get();
		Instant now = clock.instant();
		if (user.lockedAt(now)) {
			throw HttpProblem.unauthorized("Too many wrong passwords: this account is locked for a few minutes");
		}
		if (!encoder.matches(password, user.passwordHash())) {
			int failures = user.failedLogins() + 1;
			boolean lock = failures >= MAX_FAILURES;
			jdbc.sql("UPDATE users SET failed_logins = ?, locked_until = ? WHERE id = ?")
				.param(lock ? 0 : failures)
				.param(lock ? Timestamp.from(now.plus(LOCK)) : null)
				.param(user.id())
				.update();
			throw HttpProblem.unauthorized(lock ? "Too many wrong passwords: this account is locked for 15 minutes"
					: "Wrong username or password");
		}
		if (!user.enabled()) {
			throw HttpProblem.unauthorized("This account is disabled: ask a Heimdall admin");
		}
		jdbc.sql("UPDATE users SET failed_logins = 0, locked_until = NULL, last_login_at = ? WHERE id = ?")
			.param(Timestamp.from(now))
			.param(user.id())
			.update();
		return user;
	}

	@Transactional
	public UserAccount create(String username, String email, String displayName, String password, Role role) {
		String name = username == null ? "" : username.trim().toLowerCase(Locale.ROOT);
		if (!USERNAME.matcher(name).matches()) {
			throw HttpProblem.badRequest(
					"Username: 3-40 characters, lowercase letters, digits, dot, dash or underscore, starting with a letter or digit");
		}
		String mail = checkEmail(email);
		checkPassword(password);
		String display = displayName == null || displayName.isBlank() ? name : displayName.trim();
		if (display.length() > 100) {
			throw HttpProblem.badRequest("Name: at most 100 characters");
		}
		if (byLogin(name).isPresent() || byLogin(mail).isPresent()) {
			throw HttpProblem.conflict("That username or email is already taken");
		}
		UUID id = UUID.randomUUID();
		jdbc.sql("""
				INSERT INTO users (id, username, email, display_name, password_hash, role)
				VALUES (?, ?, ?, ?, ?, ?)""")
			.param(id)
			.param(name)
			.param(mail)
			.param(display)
			.param(encoder.encode(password))
			.param(role.name())
			.update();
		return byId(id).orElseThrow();
	}

	@Transactional
	public UserAccount updateProfile(UUID id, String displayName, String email) {
		String display = displayName == null ? "" : displayName.trim();
		if (display.isEmpty() || display.length() > 100) {
			throw HttpProblem.badRequest("Name: 1-100 characters");
		}
		String mail = checkEmail(email);
		byLogin(mail).filter(u -> !u.id().equals(id)).ifPresent(u -> {
			throw HttpProblem.conflict("That email is already used by another account");
		});
		jdbc.sql("UPDATE users SET display_name = ?, email = ?, updated_at = now() WHERE id = ?")
			.param(display)
			.param(mail)
			.param(id)
			.update();
		return byId(id).orElseThrow();
	}

	public void changePassword(UUID id, String current, String next) {
		UserAccount user = byId(id).orElseThrow(() -> HttpProblem.notFound("No such user"));
		if (!encoder.matches(current, user.passwordHash())) {
			throw HttpProblem.badRequest("The current password is wrong");
		}
		setPassword(id, next);
	}

	public void setPassword(UUID id, String password) {
		checkPassword(password);
		jdbc.sql("UPDATE users SET password_hash = ?, failed_logins = 0, locked_until = NULL, updated_at = now() WHERE id = ?")
			.param(encoder.encode(password))
			.param(id)
			.update();
	}

	/** True when the stored password still is this one (for the dev quick login, which offers only valid ones). */
	public boolean passwordIs(UUID id, String password) {
		return byId(id).map(u -> encoder.matches(password, u.passwordHash())).orElse(false);
	}

	@Transactional
	public void setRole(UUID id, Role role) {
		UserAccount user = byId(id).orElseThrow(() -> HttpProblem.notFound("No such user"));
		if (user.role() == Role.ADMIN && role != Role.ADMIN && admins() <= 1) {
			throw HttpProblem.conflict("Heimdall needs at least one admin");
		}
		jdbc.sql("UPDATE users SET role = ?, updated_at = now() WHERE id = ?").param(role.name()).param(id).update();
	}

	@Transactional
	public void setEnabled(UUID id, boolean enabled) {
		UserAccount user = byId(id).orElseThrow(() -> HttpProblem.notFound("No such user"));
		if (!enabled && user.role() == Role.ADMIN && admins() <= 1) {
			throw HttpProblem.conflict("Heimdall needs at least one enabled admin");
		}
		jdbc.sql("UPDATE users SET enabled = ?, failed_logins = 0, locked_until = NULL, updated_at = now() WHERE id = ?")
			.param(enabled)
			.param(id)
			.update();
	}

	@Transactional
	public void delete(UUID id) {
		UserAccount user = byId(id).orElseThrow(() -> HttpProblem.notFound("No such user"));
		if (user.role() == Role.ADMIN && admins() <= 1) {
			throw HttpProblem.conflict("Heimdall needs at least one admin");
		}
		// The apps they registered go, with everyone's consents and tokens for them; then their own sign-ins at apps.
		String owned = "SELECT registered_client_id FROM client_owner WHERE owner_id = ?";
		jdbc.sql("DELETE FROM oauth2_authorization WHERE registered_client_id IN (" + owned + ")").param(id).update();
		jdbc.sql("DELETE FROM oauth2_authorization_consent WHERE registered_client_id IN (" + owned + ")").param(id).update();
		jdbc.sql("DELETE FROM oauth2_registered_client WHERE id IN (" + owned + ")").param(id).update();
		jdbc.sql("DELETE FROM oauth2_authorization WHERE principal_name = ?").param(id.toString()).update();
		jdbc.sql("DELETE FROM oauth2_authorization_consent WHERE principal_name = ?").param(id.toString()).update();
		jdbc.sql("DELETE FROM users WHERE id = ?").param(id).update();
	}

	private long admins() {
		return jdbc.sql("SELECT count(*) FROM users WHERE role = 'ADMIN' AND enabled").query(Long.class).single();
	}

	private static String checkEmail(String email) {
		String mail = email == null ? "" : email.trim().toLowerCase(Locale.ROOT);
		if (mail.length() > 254 || !EMAIL.matcher(mail).matches()) {
			throw HttpProblem.badRequest("Enter a valid email address");
		}
		return mail;
	}

	static void checkPassword(String password) {
		if (password == null || password.length() < MIN_PASSWORD) {
			throw HttpProblem.badRequest("Password: at least " + MIN_PASSWORD + " characters");
		}
		if (password.length() > 128) {
			throw HttpProblem.badRequest("Password: at most 128 characters");
		}
	}

	private static UserAccount row(ResultSet rs, int n) throws SQLException {
		return new UserAccount(rs.getObject("id", UUID.class), rs.getString("username"), rs.getString("email"),
				rs.getString("display_name"), rs.getString("password_hash"), Role.valueOf(rs.getString("role")),
				rs.getBoolean("enabled"), rs.getInt("failed_logins"), instant(rs, "locked_until"),
				instant(rs, "created_at"), instant(rs, "updated_at"), instant(rs, "last_login_at"));
	}

	private static Instant instant(ResultSet rs, String column) throws SQLException {
		Timestamp t = rs.getTimestamp(column);
		return t == null ? null : t.toInstant();
	}
}

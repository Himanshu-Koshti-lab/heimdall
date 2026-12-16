package dev.heimdall.user;

import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import dev.heimdall.config.HeimdallProperties;
import dev.heimdall.web.HttpProblem;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Sign-in, sign-up and sign-out at Heimdall. Passwords arrive only encrypted (see {@link LoginCrypto}). A sign-in that
 * started at an app ("Sign in with Heimdall") answers with that app's pending authorization request as {@code next},
 * so the browser continues to the consent page or straight back to the app.
 */
@RestController
@RequestMapping("/api/auth")
public class AuthController {

	public record Login(String login, String credential) {
	}

	public record Signup(String username, String email, String displayName, String credential) {
	}

	public record Next(String next) {
	}

	public record DevAccount(String username, String role, String password) {
	}

	private final UserStore users;
	private final LoginCrypto crypto;
	private final SessionLogin session;
	private final HeimdallProperties props;
	private final Clock clock;

	public AuthController(UserStore users, LoginCrypto crypto, SessionLogin session, HeimdallProperties props,
			Clock clock) {
		this.users = users;
		this.crypto = crypto;
		this.session = session;
		this.props = props;
		this.clock = clock;
	}

	/** Sets the XSRF-TOKEN cookie (reading the token makes Spring write it). */
	@GetMapping("/csrf")
	Map<String, String> csrf(CsrfToken token) {
		return Map.of("header", token.getHeaderName());
	}

	@GetMapping("/challenge")
	LoginCrypto.Challenge challenge() {
		return crypto.challenge();
	}

	/** What the sign-in page needs before anyone signs in. */
	@GetMapping("/config")
	Map<String, Object> config() {
		return Map.of("signupEnabled", props.signupEnabled(), "devLogin", props.devLogin());
	}

	@PostMapping("/login")
	Next login(@RequestBody Login body, HttpServletRequest request, HttpServletResponse response) {
		String password = crypto.open(body.credential()).getFirst();
		UserAccount user = users.authenticate(body.login(), password);
		return new Next(session.signIn(user, request, response));
	}

	@PostMapping("/signup")
	@ResponseStatus(HttpStatus.CREATED)
	Next signup(@RequestBody Signup body, HttpServletRequest request, HttpServletResponse response) {
		if (!props.signupEnabled()) {
			throw HttpProblem.forbidden("Sign-up is off: ask a Heimdall admin for an account");
		}
		String password = crypto.open(body.credential()).getFirst();
		UserAccount user = users.create(body.username(), body.email(), body.displayName(), password, Role.USER);
		return new Next(session.signIn(user, request, response));
	}

	@PostMapping("/logout")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void logout(HttpServletRequest request) {
		session.signOut(request);
	}

	/** The signed-in user, or 401. */
	@GetMapping("/me")
	UserView me(Authentication auth) {
		if (auth == null) {
			throw HttpProblem.unauthorized("Sign in first");
		}
		return users.byId(auth.getName())
			.map(u -> UserView.of(u, clock.instant()))
			.orElseThrow(() -> HttpProblem.unauthorized("Sign in first"));
	}

	/** Development only: the seeded logins whose password is still the configured one. 404 when dev login is off. */
	@GetMapping("/dev-accounts")
	List<DevAccount> devAccounts() {
		if (!props.devLogin()) {
			throw HttpProblem.notFound("Dev login is off");
		}
		List<DevAccount> out = new ArrayList<>();
		add(out, props.adminUsername(), props.adminPassword());
		add(out, props.demoUsername(), props.demoPassword());
		return out;
	}

	private void add(List<DevAccount> out, String username, String password) {
		if (password == null || password.isBlank()) {
			return;
		}
		users.byLogin(username)
			.filter(u -> users.passwordIs(u.id(), password))
			.ifPresent(u -> out.add(new DevAccount(u.username(), u.role().name().toLowerCase(), password)));
	}
}

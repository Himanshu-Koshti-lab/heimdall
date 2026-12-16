package dev.heimdall.user;

import java.time.Clock;
import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import dev.heimdall.client.ConnectedApps;

/** The signed-in user's own account: profile, password, and the apps they let in (with a revoke button). */
@RestController
@RequestMapping("/api/me")
public class AccountController {

	public record Profile(String displayName, String email) {
	}

	public record PasswordChange(String current, String next) {
	}

	private final UserStore users;
	private final LoginCrypto crypto;
	private final ConnectedApps apps;
	private final Clock clock;

	public AccountController(UserStore users, LoginCrypto crypto, ConnectedApps apps, Clock clock) {
		this.users = users;
		this.crypto = crypto;
		this.apps = apps;
		this.clock = clock;
	}

	@PutMapping
	UserView update(@RequestBody Profile body, Authentication auth) {
		return UserView.of(users.updateProfile(id(auth), body.displayName(), body.email()), clock.instant());
	}

	/** Both passwords are encrypted under one single-use challenge. */
	@PostMapping("/password")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void password(@RequestBody PasswordChange body, Authentication auth) {
		List<String> plain = crypto.open(body.current(), body.next());
		users.changePassword(id(auth), plain.get(0), plain.get(1));
	}

	@GetMapping("/apps")
	List<ConnectedApps.Connected> connected(Authentication auth) {
		return apps.of(auth.getName());
	}

	/** Takes back the consent and ends the app's tokens (refresh tokens stop working at once). */
	@DeleteMapping("/apps/{clientId}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void revoke(@PathVariable String clientId, Authentication auth) {
		apps.revoke(auth.getName(), clientId);
	}

	private static UUID id(Authentication auth) {
		return UUID.fromString(auth.getName());
	}
}
